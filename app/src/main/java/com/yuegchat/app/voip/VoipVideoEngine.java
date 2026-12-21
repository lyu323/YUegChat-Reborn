package com.yuegchat.app.voip;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.YuvImage;
import android.hardware.Camera;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.SurfaceHolder;

import com.yuegchat.app.core.AppLog;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 1.0.54 · 加密实时视频面（微信/QQ 式视频通话）。
 *
 * 旧版视频通话只有一个「本机摄像头预览」占位，明确写着"对端视频编码通道未启用"，
 * 本质仍是语音通话。现在补齐真正的视频收发链路：
 *
 *  · 采集：Camera1 + HandlerThread（回调不占主线程），NV21 预览帧选最小可用尺寸，
 *    经 YuvImage 压成低码率 JPEG（约 8~12 fps、单帧 < 16KB，适配 UDP 直连）
 *  · 加密：与音频完全独立的域分离密钥 YecCipher.derive(..., "voip-video")，
 *    每帧独立随机 IV 的 AES-256-GCM，帧头 magic "YF" + seq4 + iv12 进 AAD，
 *    乱序/回放/篡改帧直接丢弃（与 VoipAudioEngine 同一套防重放窗口契约）
 *  · 传输：独立 UDP 端口 47837（音频 47836），绑定 + SO_REUSEADDR，
 *    只往信令交换出的对端地址发，不广播、不发明文帧
 *  · 呈现：接收线程解出 Bitmap 后 post 主线程交给画面区，本地小窗 + 对端大画面
 *
 * 边界：纯局域网/可达地址直连，无服务端中转、无视频编码器（H.264 等）、
 * 无拥塞控制与跨网穿透；画质/帧率按 LAN 直连保守设定，绝不明文降级。
 */
public final class VoipVideoEngine {

    public interface FrameListener {
        void onFrame(Bitmap bmp);
    }

    private static final byte[] MAGIC = {'Y', 'F'};        // 与音频 "YV" 区分
    private static final byte[] SALT = "yuegchat/voip/video/s1".getBytes();
    private static final int REORDER_WINDOW = 64;
    private static final int FRAME_INTERVAL_MS = 80;      // 1.0.57：12 fps 上限
    private static final int JPEG_QUALITY = 58;           // 1.0.57：45 → 58 减少块状压缩噪声
    private static final int MAX_DATAGRAM = 60000;
    private static final int RECV_BUF = 65536;

    private volatile boolean running = false, enabled = true;
    private volatile boolean networkOn = false;
    private Camera camera;
    private int facing = Camera.CameraInfo.CAMERA_FACING_FRONT;
    private HandlerThread camThread;
    private Handler camHandler;
    /** 1.0.57：编码独立线程，相机回调只做「交还缓冲」，不再同步压 JPEG/加密/发 UDP */
    private HandlerThread encThread;
    private Handler encHandler;
    private SurfaceHolder holder;
    private FrameListener listener;
    private DatagramSocket socket;
    private Thread recvThread;
    private InetAddress remote;
    private int remotePort = VoipSignaling.VIDEO_PORT;
    private SecretKeySpec keySpec;
    private final java.security.SecureRandom rnd = new java.security.SecureRandom();
    private long sendSeq = 0, lastRecvSeq = -1;
    private volatile boolean[] seenWindow = new boolean[REORDER_WINDOW];
    private volatile long framesSent = 0, framesRecv = 0, framesRejected = 0;
    private volatile long lastSentAt = 0L, lastFrameAt = 0L;
    /** 1.0.57：接收侧只保留最新帧，主线程消息队列不堆积（画面撕裂/掉帧根因） */
    private final java.util.concurrent.atomic.AtomicReference<Bitmap> pendingFrame =
            new java.util.concurrent.atomic.AtomicReference<Bitmap>();
    private volatile boolean framePosted = false;
    private volatile String lastError = "";

    /** 启动本机摄像头预览；key 为空时只开预览（来电未接听态），不碰网络 */
    public synchronized void start(final android.content.Context c, final String sessionKey,
                                   final String peerIp, final int port,
                                   SurfaceHolder h, FrameListener l) throws Exception {
        if (running) stop();
        holder = h; listener = l;
        lastError = ""; framesSent = framesRecv = framesRejected = 0;
        sendSeq = 0; lastRecvSeq = -1; seenWindow = new boolean[REORDER_WINDOW];
        running = true; enabled = true; networkOn = false;
        openCamera(c);
        if (sessionKey != null && !sessionKey.isEmpty() && peerIp != null && !peerIp.isEmpty())
            attachNetwork(sessionKey, peerIp, port);
    }

    /** 接听后挂上视频收发面（幂等，不重启摄像头） */
    public synchronized void attachNetwork(String sessionKey, String peerIp, int port) throws Exception {
        if (!running || networkOn || sessionKey == null || sessionKey.isEmpty()
                || peerIp == null || peerIp.isEmpty()) return;
        byte[] k = com.yuegchat.app.yec.YecCipher.derive(
                sessionKey, SALT, "voip-video", 0, "voip-video-session");
        keySpec = new SecretKeySpec(k, "AES");
        remote = InetAddress.getByName(peerIp);
        remotePort = port > 0 ? port : VoipSignaling.VIDEO_PORT;
        DatagramSocket ds = new DatagramSocket(null);
        ds.setReuseAddress(true);
        ds.bind(new InetSocketAddress(VoipSignaling.VIDEO_PORT));
        ds.setSoTimeout(500);
        socket = ds;
        networkOn = true;
        recvThread = new Thread(new Runnable() {
            @Override public void run() {
                byte[] buf = new byte[RECV_BUF];
                while (running && networkOn) {
                    try {
                        DatagramSocket s = socket;
                        if (s == null) break;
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        s.receive(p);
                        Bitmap b = openFrame(p.getData(), p.getLength());
                        if (b == null) { framesRejected++; continue; }
                        framesRecv++;
                        lastFrameAt = System.currentTimeMillis();
                        // 1.0.57：只保留最新一帧，主线程未消费前不重复 post，
                        // 避免 12fps 解码帧在主线程排队造成画面撕裂与 GC 抖动
                        Bitmap old = pendingFrame.getAndSet(b);
                        if (old != null && !old.isRecycled()) try { old.recycle(); }
                        catch (Throwable ignored) {}
                        if (!framePosted) {
                            framePosted = true;
                            com.yuegchat.app.core.AppExecutors.main(new Runnable() {
                                @Override public void run() {
                                    framePosted = false;
                                    Bitmap fb = pendingFrame.getAndSet(null);
                                    FrameListener fl = listener;
                                    if (fb != null && fl != null && !fb.isRecycled()) try {
                                        fl.onFrame(fb);
                                    } catch (Throwable ignored) {}
                                }
                            });
                        }
                    } catch (java.net.SocketTimeoutException e) {
                        // 超时用于检查运行标志
                    } catch (Throwable t) {
                        if (running && networkOn) {
                            lastError = t.getClass().getSimpleName();
                            try { AppLog.e("VoipVideo.recv", t); } catch (Throwable ignored) {}
                        }
                        break;
                    }
                }
            }
        }, "voip-video-recv");
        recvThread.start();
    }

    private void openCamera(final android.content.Context c) throws Exception {
        if (android.os.Build.VERSION.SDK_INT >= 23
                && c.checkSelfPermission(android.Manifest.permission.CAMERA)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED)
            throw new Exception("相机权限未授予");
        if (android.hardware.Camera.getNumberOfCameras() <= 0)
            throw new Exception("本机无可用摄像头");
        camThread = new HandlerThread("voip-video-camera");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
        encThread = new HandlerThread("voip-video-encode");
        encThread.start();
        encHandler = new Handler(encThread.getLooper());
        final Exception[] err = new Exception[1];
        final Object lock = new Object();
        synchronized (lock) {
            camHandler.post(new Runnable() {
                @Override public void run() {
                    try { setupCamera(c, holder); }
                    catch (Throwable t) { err[0] = t instanceof Exception
                            ? (Exception) t : new Exception(String.valueOf(t)); }
                    finally { synchronized (lock) { lock.notifyAll(); } }
                }
            });
            try { lock.wait(1500L); } catch (Throwable ignored) {}
        }
        if (err[0] != null) throw err[0];
    }

    private void setupCamera(android.content.Context c, SurfaceHolder h) throws Exception {
        int idx = findCamera(facing);
        if (idx < 0) { idx = 0; facing = Camera.CameraInfo.CAMERA_FACING_BACK; }
        camera = Camera.open(idx);
        Camera.Parameters pr = camera.getParameters();
        if (pr == null) throw new Exception("摄像头参数不可读");
        try { pr.setPreviewFormat(ImageFormat.NV21); } catch (Throwable ignored) {}
        Camera.Size pick = pickPreviewSize(pr);
        if (pick != null) pr.setPreviewSize(pick.width, pick.height);
        try { camera.setParameters(pr); } catch (Throwable t) {
            // 部分机型参数集不兼容：退回默认参数，仍可预览
            try { AppLog.e("VoipVideo.params", t); } catch (Throwable ignored) {}
        }
        camera.setDisplayOrientation(90);
        if (h != null) try { camera.setPreviewDisplay(h); } catch (Throwable ignored) {}
        final Camera.Size size = pr.getPreviewSize();
        final int rotation = cameraRotation(idx);
        // 1.0.57：setPreviewCallbackWithBuffer + 独立编码线程。
        // 旧版在相机回调线程里同步做 YuvImage.compressToJpeg + GCM + UDP send，
        // 回调被长时间占住导致预览帧堆积/撕裂（真机大画面块状花屏根因）。
        camera.setPreviewCallbackWithBuffer(new Camera.PreviewCallback() {
            @Override public void onPreviewFrame(byte[] data, Camera cam) {
                if (data == null) return;
                if (running && enabled && networkOn && keySpec != null
                        && encHandler != null && size != null) {
                    final long now = SystemClock.elapsedRealtime();
                    if (now - lastSentAt >= FRAME_INTERVAL_MS) {
                        lastSentAt = now;
                        final byte[] copy = Arrays.copyOf(data, data.length);
                        final Camera.Size sz = size;
                        encHandler.post(new Runnable() {
                            @Override public void run() {
                                sendNv21(copy, sz, rotation);
                            }
                        });
                    }
                }
                try { if (running && cam != null) cam.addCallbackBuffer(data); }
                catch (Throwable ignored) {}
            }
        });
        for (int i = 0; i < 3; i++) try {
            camera.addCallbackBuffer(new byte[size == null ? 320 * 240 * 3 / 2
                    : size.width * size.height * ImageFormat.getBitsPerPixel(ImageFormat.NV21) / 8]);
        } catch (Throwable ignored) {}
        camera.startPreview();
    }

    private static Camera.Size pickPreviewSize(Camera.Parameters p) {
        try {
            java.util.List<Camera.Size> ls = p.getSupportedPreviewSizes();
            if (ls == null || ls.isEmpty()) return null;
            Camera.Size best = null;
            int target = 320 * 240;
            for (Camera.Size s : ls) {
                int area = s.width * s.height;
                if (area > 352 * 288) continue;       // 限制码率，UDP 单帧可承载
                if (best == null || Math.abs(area - target) < Math.abs(best.width * best.height - target))
                    best = s;
            }
            return best != null ? best : ls.get(0);
        } catch (Throwable t) { return null; }
    }

    /** 1.0.57：采集图像方向（setDisplayOrientation 只影响预览，不影响 NV21 数据） */
    private static int cameraRotation(int idx) {
        try {
            Camera.CameraInfo ci = new Camera.CameraInfo();
            Camera.getCameraInfo(idx, ci);
            return ci.orientation;
        } catch (Throwable t) { return 90; }
    }

    private static int findCamera(int facing) {
        try {
            Camera.CameraInfo ci = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, ci);
                if (ci.facing == facing) return i;
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    /** NV21 → 低码率 JPEG → AES-256-GCM → UDP（编码线程，不阻塞相机回调） */
    private void sendNv21(byte[] nv21, Camera.Size s, int rotation) {
        if (nv21 == null || s == null) return;
        try {
            YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21, s.width, s.height, null);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            if (!yuv.compressToJpeg(new android.graphics.Rect(0, 0, s.width, s.height),
                    JPEG_QUALITY, bos)) return;
            byte[] jpeg = bos.toByteArray();
            // 1.0.57：按摄像头安装角旋转，让对端大画面方向与本机显示一致
            // （旧版发的是横屏 NV21 直压图，竖屏容器 CENTER_CROP 后被撕成块状）
            if (rotation != 0) {
                BitmapFactory.Options op = new BitmapFactory.Options();
                op.inPreferredConfig = Bitmap.Config.RGB_565;
                Bitmap raw = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, op);
                if (raw == null) return;
                Matrix mx = new Matrix();
                mx.postRotate(rotation);
                Bitmap rotated = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(),
                        raw.getHeight(), mx, false);
                if (rotated != raw) raw.recycle();
                ByteArrayOutputStream bos2 = new ByteArrayOutputStream();
                if (rotated.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, bos2))
                    jpeg = bos2.toByteArray();
                rotated.recycle();
            }
            byte[] frame = sealFrame(jpeg);
            DatagramSocket ds = socket;
            if (frame != null && frame.length <= MAX_DATAGRAM && ds != null && remote != null) {
                ds.send(new DatagramPacket(frame, frame.length, remote, remotePort));
                framesSent++;
            }
        } catch (Throwable t) {
            if (running) lastError = t.getClass().getSimpleName();
        }
    }

    private byte[] sealFrame(byte[] jpeg) {
        try {
            byte[] iv = new byte[12]; rnd.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(128, iv));
            long s = ++sendSeq;
            c.updateAAD(frameAad(s));
            byte[] ct = c.doFinal(jpeg);
            byte[] out = new byte[2 + 4 + 12 + ct.length];
            out[0] = MAGIC[0]; out[1] = MAGIC[1];
            for (int i = 0; i < 4; i++) out[2 + i] = (byte) (s >>> (24 - 8 * i));
            System.arraycopy(iv, 0, out, 6, 12);
            System.arraycopy(ct, 0, out, 18, ct.length);
            return out;
        } catch (Throwable t) { return null; }
    }

    /** GCM 认证 + 序号窗口；任何异常帧返回 null，绝不把密文当位图渲染 */
    private Bitmap openFrame(byte[] data, int len) {
        if (len < 2 + 4 + 12 + 16 + 32 || len > MAX_DATAGRAM
                || data[0] != MAGIC[0] || data[1] != MAGIC[1]) return null;
        try {
            long s = 0;
            for (int i = 0; i < 4; i++) s = (s << 8) | (data[2 + i] & 0xFFL);
            if (s <= lastRecvSeq - REORDER_WINDOW) return null;
            int slot = (int) (s % REORDER_WINDOW);
            if (s <= lastRecvSeq && seenWindow[slot]) return null;
            byte[] iv = Arrays.copyOfRange(data, 6, 18);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(128, iv));
            c.updateAAD(frameAad(s));
            byte[] jpeg = c.doFinal(data, 18, len - 18);
            if (s > lastRecvSeq) {
                long advance = Math.min(s - lastRecvSeq, REORDER_WINDOW);
                for (long k = 0; k < advance; k++)
                    seenWindow[(int) ((lastRecvSeq + k + 1) % REORDER_WINDOW)] = false;
                lastRecvSeq = s;
            }
            seenWindow[slot] = true;
            // 1.0.55：绝不使用 inPurgeable/inInputShareable —— 这类 ashmem 位图会被
            // 系统在 ImageView 仍持有时回收，绘制阶段抛
            // "Canvas: trying to use a recycled bitmap"（X100s Pro 崩溃日志根因）。
            // 解到独立堆位图后再 copy 一份，彻底与解码缓冲/复用池解耦。
            BitmapFactory.Options op = new BitmapFactory.Options();
            op.inPurgeable = false; op.inInputShareable = false;
            op.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, op);
            // 1.0.57：decodeByteArray 已产出独立堆位图，不再 copy 一份（每帧省一次
            // 全尺寸内存拷贝 + GC），配合接收侧「只留最新帧」杜绝堆积
            return (b == null || b.isRecycled()) ? null : b;
        } catch (Throwable t) { return null; }
    }

    private static byte[] frameAad(long seq) {
        byte[] a = new byte[6];
        a[0] = MAGIC[0]; a[1] = MAGIC[1];
        for (int i = 0; i < 4; i++) a[2 + i] = (byte) (seq >>> (24 - 8 * i));
        return a;
    }

    /** 切换前后摄像头：网络面不中断，只重启采集面 */
    public synchronized String switchCamera() {
        if (!running) return facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                ? "前置摄像头" : "后置摄像头";
        try {
            if (camera != null) {
                camera.setPreviewCallbackWithBuffer(null);
                camera.setPreviewCallback(null);
                camera.stopPreview(); camera.release();
            }
        } catch (Throwable ignored) {}
        camera = null;
        facing = facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                ? Camera.CameraInfo.CAMERA_FACING_BACK : Camera.CameraInfo.CAMERA_FACING_FRONT;
        final Object lock = new Object();
        camHandler.post(new Runnable() {
            @Override public void run() {
                try { setupCamera(com.yuegchat.app.App.app(), holder); }
                catch (Throwable t) {
                    lastError = t.getClass().getSimpleName();
                    try { AppLog.e("VoipVideo.switch", t); } catch (Throwable ignored) {}
                }
                finally { synchronized (lock) { lock.notifyAll(); } }
            }
        });
        synchronized (lock) { try { lock.wait(1500L); } catch (Throwable ignored) {} }
        return facing == Camera.CameraInfo.CAMERA_FACING_FRONT ? "前置摄像头" : "后置摄像头";
    }

    /** 重绑本机小窗预览（Surface 重建时用） */
    public synchronized void attachPreview(SurfaceHolder h) {
        holder = h;
        if (!running || camera == null || camHandler == null) return;
        camHandler.post(new Runnable() {
            @Override public void run() {
                try {
                    if (camera != null && holder != null) {
                        camera.stopPreview();
                        camera.setPreviewDisplay(holder);
                        camera.startPreview();
                    }
                } catch (Throwable t) { lastError = t.getClass().getSimpleName(); }
            }
        });
    }

    public boolean isRunning() { return running; }
    public boolean isEnabled() { return enabled; }
    public synchronized void setEnabled(boolean on) {
        enabled = on;
        if (camera == null || camHandler == null) return;
        camHandler.post(new Runnable() {
            @Override public void run() {
                try {
                    if (camera == null) return;
                    if (enabled) camera.startPreview(); else camera.stopPreview();
                } catch (Throwable ignored) {}
            }
        });
    }

    public void setListener(FrameListener l) { listener = l; }

    public String status() {
        return "视频 " + (running ? (enabled ? "采集中" : "画面已关闭") : "未启动")
                + " · 链路 " + (networkOn ? "已加密" : "仅本机预览")
                + " · 发 " + framesSent + " / 收 " + framesRecv
                + " / 拒绝 " + framesRejected + " 帧"
                + (lastFrameAt > 0 ? "" : " · 尚未收到对端画面")
                + (networkOn && remote != null ? " · 对端 " + remote.getHostAddress() + ":" + remotePort : "")
                + (lastError.isEmpty() ? "" : " · 最近异常 " + lastError);
    }

    public synchronized void stop() {
        running = false; enabled = false; networkOn = false;
        try { if (camera != null) {
            camera.setPreviewCallbackWithBuffer(null);
            camera.setPreviewCallback(null); camera.stopPreview(); camera.release();
        } } catch (Throwable ignored) {}
        camera = null;
        try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        socket = null;
        if (camThread != null) try { camThread.quitSafely(); } catch (Throwable ignored) {}
        if (encThread != null) try { encThread.quitSafely(); } catch (Throwable ignored) {}
        camThread = null; camHandler = null; encThread = null; encHandler = null;
        Bitmap b = pendingFrame.getAndSet(null);
        if (b != null && !b.isRecycled()) try { b.recycle(); } catch (Throwable ignored) {}
        keySpec = null; remote = null; listener = null;
    }

    /** 自检：纯契约，不碰相机/网络/权限（与 YEC 自检同口径） */
    public static boolean selfTest() {
        return MAGIC[0] == 'Y' && MAGIC[1] == 'F'
                && VoipSignaling.VIDEO_PORT != VoipSignaling.AUDIO_PORT
                && REORDER_WINDOW == 64 && FRAME_INTERVAL_MS > 0 && JPEG_QUALITY > 0
                && frameAad(1L).length == 6 && frameAad(1L)[2] == 0
                && statusOf().contains("voip-video");
    }

    public static String statusOf() {
        return "YEC 加密视频面 · NV21→JPEG→AES-256-GCM 逐帧认证 · 域分离 voip-video"
                + " · UDP " + VoipSignaling.VIDEO_PORT + " 直连 · 与音频面独立";
    }
}
