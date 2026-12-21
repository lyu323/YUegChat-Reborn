package com.yuegchat.app.voip;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.YuvImage;
import android.hardware.Camera;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.yec.YecH264Codec;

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
 * 1.0.54 · 加密实时视频面（微信/QQ 式视频通话）；2.0.3 画质分档与单次压缩重构。
 *
 * 2.0.3 之前画面模糊的三个确定性原因：
 *  ① pickPreviewSize 硬上限 352×288（目标 320×240），大屏 CENTER_CROP 放大即糊
 *  ② JPEG_QUALITY 58，压缩块状噪声明显
 *  ③ 旋转走「压 JPEG → 解码 Bitmap → 旋转 → 再压 JPEG」**两次有损压缩**，
 *     画质再掉一档且多一次全尺寸编解码
 * 本版：三档画幅/质量/帧率 + 自适应档；NV21 域内旋转后**只压一次 JPEG**；
 * 接收侧改 ARGB_8888；按 UDP 预算自动降质不丢帧。加密与防重放契约不变。
 *
 *  · 采集：Camera1 + HandlerThread，setPreviewCallbackWithBuffer 交独立编码线程
 *  · 加密：与音频域分离密钥 YecCipher.derive(..., "voip-video")，
 *    每帧独立随机 IV 的 AES-256-GCM，帧头 magic "YF" + seq4 + iv12 进 AAD
 *  · 传输：独立 UDP 端口 47837（音频 47836），绑定 + SO_REUSEADDR
 *  · 呈现：接收线程只保留最新帧，post 主线程交给画面区，本机小窗 + 对端大画面
 *
 * 边界：纯局域网/可达地址直连，无服务端中转、无 H.264 编码器、无跨网穿透；
 * 画质按 UDP 单包预算自适应，绝不明文降级。
 */
public final class VoipVideoEngine {

    public interface FrameListener {
        void onFrame(Bitmap bmp);
    }

    /** 2.0.3 画质档位：流畅 / 高清 / 超清 / 自适应 */
    public static final int QUALITY_SMOOTH = 0, QUALITY_HD = 1,
            QUALITY_ULTRA = 2, QUALITY_AUTO = 3;
    private static final String[] QUALITY_NAMES = {"流畅", "高清", "超清", "自适应"};
    public static int qualityCount() { return QUALITY_NAMES.length; }
    public static String qualityName(int q) {
        return q >= 0 && q < QUALITY_NAMES.length ? QUALITY_NAMES[q] : QUALITY_NAMES[QUALITY_HD];
    }

    /** 每档：最大采集面积、JPEG 质量、帧间隔(ms) */
    private static final int[] MAX_AREA = {352 * 288, 640 * 480, 1280 * 720, 640 * 480};
    private static final int[] JPEG_Q = {62, 80, 88, 80};
    private static final int[] FRAME_MS = {80, 67, 50, 67};

    private static final byte[] MAGIC = {'Y', 'F'};        // 与音频 "YV" 区分
    private static final byte[] SALT = "yuegchat/voip/video/s1".getBytes();
    private static final int REORDER_WINDOW = 64;
    private static final int JPEG_QUALITY = 80;           // 默认档（高清）
    private static final int FRAME_INTERVAL_MS = 67;      // 默认档 ≈15fps
    private static final int MAX_DATAGRAM = 64000;
    private static final int FRAG_PAYLOAD_UNUSED = 1200;
    private static final int RECV_BUF = 65536;

    private volatile boolean running = false, enabled = true;
    private volatile boolean networkOn = false;
    private Camera camera;
    private int facing = Camera.CameraInfo.CAMERA_FACING_FRONT;
    private HandlerThread camThread;
    private Handler camHandler;
    /** 编码独立线程，相机回调只做「交还缓冲」，不压 JPEG/加密/发 UDP */
    private HandlerThread encThread;
    private Handler encHandler;
    private android.view.SurfaceHolder holder;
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
    private final java.util.concurrent.atomic.AtomicReference<Bitmap> pendingFrame =
            new java.util.concurrent.atomic.AtomicReference<Bitmap>();
    private volatile boolean framePosted = false;
    private volatile String lastError = "";

    /** 2.0.3 画质状态与自适应统计 */
    /** 2.0.4：编码链路（JPEG 逐帧 / H264 硬件），由 VoipControl 控制面协商 */
    private volatile int codec = VoipControl.CODEC_JPEG;
    private YecH264Codec.Encoder h264Encoder;
    private YecH264Codec.Decoder h264Decoder;
    private YecH264Codec.Reassembler reassembler;
    private android.view.Surface remoteSurface;
    /** 2.0.5：已绑定的解码面，防止每秒诊断刷新反复 configure MediaCodec */
    private volatile android.view.Surface boundSurface = null;
    private volatile long h264FramesOut = 0, h264FramesIn = 0;
    private volatile long h264FrameId = 0;
    private volatile int quality = QUALITY_HD;
    private volatile int autoLevel = QUALITY_HD;
    private volatile int oversize = 0, goodStreak = 0;
    private volatile long lastAdaptAt = 0L;
    private volatile long avgFrameBytes = 0L;

    /** 启动本机摄像头预览；key 为空时只开预览（来电未接听态），不碰网络 */
    public synchronized void start(final android.content.Context c, final String sessionKey,
                                   final String peerIp, final int port,
                                   android.view.SurfaceHolder h, FrameListener l) throws Exception {
        if (running) stop();
        holder = h; listener = l;
        lastError = ""; framesSent = framesRecv = framesRejected = 0;
        sendSeq = 0; lastRecvSeq = -1; seenWindow = new boolean[REORDER_WINDOW];
        running = true; enabled = true; networkOn = false;
        oversize = 0; goodStreak = 0; avgFrameBytes = 0L;
        h264FramesOut = 0; h264FramesIn = 0; h264FrameId = 0;
        openCamera(c);
        initH264IfNeeded();
        if (sessionKey != null && !sessionKey.isEmpty() && peerIp != null && !peerIp.isEmpty())
            attachNetwork(sessionKey, peerIp, port);
    }

    /** 接听后挂上视频收发面（幂等，不重启摄像头） */
    public synchronized void attachNetwork(String sessionKey, String peerIp, int port) throws Exception {
        if (!running || networkOn || sessionKey == null || sessionKey.isEmpty()
                || peerIp == null || peerIp.isEmpty()) return;
        h264SessionKey = sessionKey;
        byte[] k = com.yuegchat.app.yec.YecCipher.derive(
                sessionKey, SALT, "voip-video", 0, "voip-video-session");
        keySpec = new SecretKeySpec(k, "AES");
        try { reassembler = new YecH264Codec.Reassembler(sessionKey); }
        catch (Throwable ignored) {}
        initH264IfNeeded();
        remote = InetAddress.getByName(peerIp);
        remotePort = port > 0 ? port : VoipSignaling.VIDEO_PORT;
        DatagramSocket ds = new DatagramSocket(null);
        ds.setReuseAddress(true);
        ds.bind(new InetSocketAddress(VoipSignaling.VIDEO_PORT));
        ds.setSoTimeout(500);
        try { ds.setReceiveBufferSize(VoipAudioEngine.SOCKET_RCVBUF); }
        catch (Throwable ignored) {}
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
                        // 2.0.4：H264 加密分片走独立组装/渲染路径，不进 Bitmap 队列
                        if (codec == VoipControl.CODEC_H264
                                && acceptH264(p.getData(), p.getLength())) continue;
                        Bitmap b = openFrame(p.getData(), p.getLength());
                        if (b == null) { framesRejected++; continue; }
                        framesRecv++;
                        lastFrameAt = System.currentTimeMillis();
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

    private void setupCamera(android.content.Context c, android.view.SurfaceHolder h) throws Exception {
        int idx = findCamera(facing);
        if (idx < 0) { idx = 0; facing = Camera.CameraInfo.CAMERA_FACING_BACK; }
        camera = Camera.open(idx);
        Camera.Parameters pr = camera.getParameters();
        if (pr == null) throw new Exception("摄像头参数不可读");
        try { pr.setPreviewFormat(ImageFormat.NV21); } catch (Throwable ignored) {}
        Camera.Size pick = pickPreviewSize(pr, MAX_AREA[tier()]);
        if (pick != null) pr.setPreviewSize(pick.width, pick.height);
        try { camera.setParameters(pr); } catch (Throwable t) {
            try { AppLog.e("VoipVideo.params", t); } catch (Throwable ignored) {}
        }
        camera.setDisplayOrientation(90);
        if (h != null) try { camera.setPreviewDisplay(h); } catch (Throwable ignored) {}
        final Camera.Size size = pr.getPreviewSize();
        final int rotation = cameraRotation(idx);
        camera.setPreviewCallbackWithBuffer(new Camera.PreviewCallback() {
            @Override public void onPreviewFrame(byte[] data, Camera cam) {
                if (data == null) return;
                if (running && enabled && networkOn && keySpec != null
                        && encHandler != null && size != null) {
                    final long now = SystemClock.elapsedRealtime();
                    if (now - lastSentAt >= FRAME_MS[tier()]) {
                        lastSentAt = now;
                        final byte[] copy = Arrays.copyOf(data, data.length);
                        final Camera.Size sz = size;
                        final int rot = rotation;
                        final int t = tier();
                        encHandler.post(new Runnable() {
                            @Override public void run() { sendNv21(copy, sz, rot, t); }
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

    /** 2.0.3：按档位上限挑最接近目标的采集尺寸（旧版恒 ≤352×288 = 画面模糊主因） */
    private static Camera.Size pickPreviewSize(Camera.Parameters p, int maxArea) {
        try {
            java.util.List<Camera.Size> ls = p.getSupportedPreviewSizes();
            if (ls == null || ls.isEmpty()) return null;
            Camera.Size best = null;
            for (Camera.Size s : ls) {
                int area = s.width * s.height;
                if (area > maxArea) continue;
                if (best == null || area > best.width * best.height) best = s;
            }
            return best != null ? best : ls.get(0);
        } catch (Throwable t) { return null; }
    }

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

    /** 2.0.3：NV21 域内旋转（Y + 交织 VU 平面），避免「解码→旋转→再压」双次有损 */
    private static byte[] rotateNv21(byte[] src, int w, int h, int deg) {
        if (src == null || w <= 0 || h <= 0) return src;
        int rounds = ((deg / 90) % 4 + 4) % 4;
        if (rounds == 0) return src;
        boolean swap = (rounds & 1) == 1;
        int ow = swap ? h : w, oh = swap ? w : h;
        byte[] out = new byte[src.length];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int nx, ny;
            if (rounds == 1) { nx = h - 1 - y; ny = x; }
            else if (rounds == 2) { nx = w - 1 - x; ny = h - 1 - y; }
            else { nx = y; ny = w - 1 - x; }
            int d = ny * ow + nx, sidx = y * w + x;
            if (d >= 0 && d < ow * oh && sidx < src.length) out[d] = src[sidx];
        }
        int uw = w / 2, uh = h / 2, nouw = ow / 2, nouh = oh / 2, off = w * h, noff = ow * oh;
        for (int y = 0; y < uh; y++) for (int x = 0; x < uw; x++) {
            int nx, ny;
            if (rounds == 1) { nx = uh - 1 - y; ny = x; }
            else if (rounds == 2) { nx = uw - 1 - x; ny = uh - 1 - y; }
            else { nx = y; ny = uw - 1 - x; }
            int sidx = off + (y * uw + x) * 2;
            int d = noff + (ny * nouw + nx) * 2;
            if (sidx + 1 < src.length && d + 1 < out.length) {
                out[d] = src[sidx]; out[d + 1] = src[sidx + 1];
            }
        }
        return out;
    }

    /** NV21 →（域内旋转）→ H264 或单次 JPEG → AES-256-GCM → UDP（编码线程） */
    private void sendNv21(byte[] nv21, Camera.Size s, int rotation, int t) {
        if (nv21 == null || s == null) return;
        try {
            int w = s.width, h = s.height;
            byte[] src = rotateNv21(nv21, w, h, rotation);
            int rot = ((rotation / 90) & 1) == 1 ? 1 : 0;
            // 2.0.4：H264 链路——硬件编码出 NAL，分片独立 GCM 认证后逐片发送
            if (codec == VoipControl.CODEC_H264 && h264Encoder != null) {
                java.util.List<byte[]> nals = h264Encoder.encode(src);
                DatagramSocket ds0 = socket;
                if (ds0 != null && remote != null) for (byte[] nal : nals) {
                    byte[][] frags = YecH264Codec.seal(sessionKeyOf(), ++h264FrameId, nal);
                    for (byte[] frag : frags) {
                        ds0.send(new DatagramPacket(frag, frag.length, remote, remotePort));
                        framesSent++;
                    }
                    h264FramesOut++;
                }
                return;
            }
            if (rot == 1) { int tmp = w; w = h; h = tmp; }
            int q = JPEG_Q[t];
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            YuvImage yuv = new YuvImage(src, ImageFormat.NV21, w, h, null);
            if (!yuv.compressToJpeg(new android.graphics.Rect(0, 0, w, h), q, bos)) return;
            byte[] jpeg = bos.toByteArray();
            // 2.0.3：UDP 单包预算内自动降质，不直接丢帧（超清档在弱链路上自动收敛）
            while (jpeg.length + 34 > MAX_DATAGRAM && q > 40) {
                q -= 12; bos.reset();
                if (!yuv.compressToJpeg(new android.graphics.Rect(0, 0, w, h), q, bos)) return;
                jpeg = bos.toByteArray();
            }
            if (jpeg.length + 34 > MAX_DATAGRAM) { noteOversize(); return; }
            avgFrameBytes = avgFrameBytes == 0 ? jpeg.length : (avgFrameBytes * 7 + jpeg.length) / 8;
            noteGood();
            byte[] frame = sealFrame(jpeg);
            DatagramSocket ds = socket;
            if (frame != null && frame.length <= MAX_DATAGRAM && ds != null && remote != null) {
                ds.send(new DatagramPacket(frame, frame.length, remote, remotePort));
                framesSent++;
            }
        } catch (Throwable t2) {
            if (running) lastError = t2.getClass().getSimpleName();
        }
    }

    private void noteOversize() {
        oversize++; goodStreak = 0;
        if (oversize >= 4 && quality == QUALITY_AUTO && autoLevel > QUALITY_SMOOTH) {
            autoLevel--; oversize = 0;
            applyQualityCamera();
        }
    }

    private void noteGood() {
        goodStreak++;
        if (goodStreak > 150 && quality == QUALITY_AUTO && autoLevel < QUALITY_ULTRA
                && SystemClock.elapsedRealtime() - lastAdaptAt > 8000L) {
            lastAdaptAt = SystemClock.elapsedRealtime();
            autoLevel++; goodStreak = 0;
            applyQualityCamera();
        }
    }

    /** 当前实际生效档位（自适应档映射到内部级别） */
    private int tier() { return quality == QUALITY_AUTO ? autoLevel : quality; }

    public int quality() { return quality; }

    /** 2.0.4：会话密钥（H264 分片密封用，与 attachNetwork 同源） */
    private volatile String h264SessionKey = "";
    private String sessionKeyOf() { return h264SessionKey; }

    private void initH264IfNeeded() {
        if (codec != VoipControl.CODEC_H264 || !YecH264Codec.available()) return;
        try {
            if (h264Encoder == null) h264Encoder = new YecH264Codec.Encoder();
            Camera.Size sz = camera == null ? null : camera.getParameters().getPreviewSize();
            int w = sz == null ? 640 : sz.width, h = sz == null ? 480 : sz.height;
            if (!h264Encoder.start(w, h, 15, 900000)) h264Encoder = null;
            if (h264Decoder == null) h264Decoder = new YecH264Codec.Decoder();
            if (remoteSurface != null && remoteSurface.isValid())
                h264Decoder.start(w, h, remoteSurface);
        } catch (Throwable t) { lastError = "H264:" + t.getClass().getSimpleName(); }
    }

    /** 由通话页把对端全屏 SurfaceView 的 Surface 交给 H264 解码器 */
    public synchronized void setRemoteSurface(android.view.Surface sf) {
        remoteSurface = sf;
        // 2.0.5 确定性根因修复：旧版每秒被 renderDiag() 调一次，每次都
        // h264Decoder.start() → stop/release/create MediaCodec。长时间通话
        // 累计几十次硬编解码器重建，真机资源耗尽/系统回收即「过久一点闪退」。
        // 现在只有 Surface 真正变化或编码链路切换后才重新 configure。
        if (codec != VoipControl.CODEC_H264 || sf == null || !sf.isValid()) return;
        if (boundSurface == sf && h264Decoder != null) return;
        try {
            if (h264Decoder == null) h264Decoder = new YecH264Codec.Decoder();
            Camera.Size sz = camera == null ? null : camera.getParameters().getPreviewSize();
            if (h264Decoder.start(sz == null ? 640 : sz.width,
                    sz == null ? 480 : sz.height, sf)) boundSurface = sf;
        } catch (Throwable ignored) {}
    }

    /** H264 分片接收：认证重组 → 喂硬件解码器 → 渲染到对端 Surface */
    private boolean acceptH264(byte[] data, int len) {
        if (reassembler == null || len < YecH264Codec.HEADER + 16 + 1
                || data[0] != 'Y' || data[1] != 'H') return false;
        try {
            byte[] nal = reassembler.accept(data, len);
            if (nal != null && h264Decoder != null) {
                h264Decoder.feed(nal);
                h264FramesIn++;
                framesRecv++;
                lastFrameAt = System.currentTimeMillis();
            }
        } catch (Throwable ignored) {}
        return true;
    }

    public int codec() { return codec; }
    public void setCodec(int c) {
        int next = c == VoipControl.CODEC_H264 && YecH264Codec.available()
                ? VoipControl.CODEC_H264 : VoipControl.CODEC_JPEG;
        if (next == codec) return;
        codec = next;
        if (next == VoipControl.CODEC_H264) initH264IfNeeded();
        else {
            try { if (h264Decoder != null) h264Decoder.release(); } catch (Throwable ignored) {}
            try { if (h264Encoder != null) h264Encoder.release(); } catch (Throwable ignored) {}
            h264Decoder = null; h264Encoder = null; boundSurface = null;
        }
    }

    /** 2.0.4：对端协商期望的画质档（控制面驱动，不再各自为政） */
    public synchronized void setQuality(int q) {
        if (q < QUALITY_SMOOTH || q > QUALITY_AUTO || q == quality) return;
        quality = q;
        if (quality == QUALITY_AUTO) autoLevel = QUALITY_HD;
        applyQualityCamera();
        if (codec == VoipControl.CODEC_H264) initH264IfNeeded();
    }

    /** 2.0.3：通话页顶部按钮循环切档；改变采集尺寸时只重启采集面，网络面不动 */
    public synchronized String cycleQuality() {
        quality = (quality + 1) % qualityCount();
        if (quality == QUALITY_AUTO) autoLevel = QUALITY_HD;
        applyQualityCamera();
        if (codec == VoipControl.CODEC_H264) initH264IfNeeded();
        // 2.0.4：本机切档同时通知对端「请按此档发给我」，解决「我看别人模糊」
        try { VoipManager.get().publishControl(null); } catch (Throwable ignored) {}
        return qualityName(quality);
    }

    private void applyQualityCamera() {
        if (!running || camHandler == null) return;
        camHandler.post(new Runnable() {
            @Override public void run() {
                try {
                    if (camera == null || camHandler == null) return;
                    camera.setPreviewCallbackWithBuffer(null);
                    camera.setPreviewCallback(null);
                    camera.stopPreview(); camera.release();
                    camera = null;
                    setupCamera(com.yuegchat.app.App.app(), holder);
                } catch (Throwable t) {
                    lastError = t.getClass().getSimpleName();
                    try { AppLog.e("VoipVideo.quality", t); } catch (Throwable ignored) {}
                }
            }
        });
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
            // 绝不使用 inPurgeable/inInputShareable（recycled bitmap 崩溃根因）
            BitmapFactory.Options op = new BitmapFactory.Options();
            op.inPurgeable = false; op.inInputShareable = false;
            // 2.0.3：ARGB_8888 取代 RGB_565，去掉色彩带状伪影
            op.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, op);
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
        facing = facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                ? Camera.CameraInfo.CAMERA_FACING_BACK : Camera.CameraInfo.CAMERA_FACING_FRONT;
        applyQualityCamera();
        return facing == Camera.CameraInfo.CAMERA_FACING_FRONT ? "前置摄像头" : "后置摄像头";
    }

    /** 重绑本机小窗预览（Surface 重建时用） */
    public synchronized void attachPreview(android.view.SurfaceHolder h) {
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
                + " · " + VoipControl.codecName(codec)
                + (codec == VoipControl.CODEC_H264 ? "(" + h264FramesOut + "/" + h264FramesIn + ")" : "")
                + " · " + qualityName(quality) + (quality == QUALITY_AUTO
                        ? "(" + qualityName(autoLevel) + ")" : "")
                + " · 链路 " + (networkOn ? "已加密" : "仅本机预览")
                + " · 发 " + framesSent + " / 收 " + framesRecv
                + " / 拒绝 " + framesRejected + " 帧"
                + (avgFrameBytes > 0 ? " · 均帧 " + avgFrameBytes + "B" : "")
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
        try { if (h264Encoder != null) h264Encoder.release(); } catch (Throwable ignored) {}
        try { if (h264Decoder != null) h264Decoder.release(); } catch (Throwable ignored) {}
        h264Encoder = null; h264Decoder = null; reassembler = null;
        remoteSurface = null; boundSurface = null; h264SessionKey = "";
        keySpec = null; remote = null; listener = null;
    }

    /** 自检：纯契约，不碰相机/网络/权限 */
    public static boolean selfTest() {
        return MAGIC[0] == 'Y' && MAGIC[1] == 'F'
                && VoipSignaling.VIDEO_PORT != VoipSignaling.AUDIO_PORT
                && REORDER_WINDOW == 64 && FRAME_INTERVAL_MS > 0 && JPEG_QUALITY > 0
                && qualityCount() == 4
                && qualityName(QUALITY_ULTRA).equals("超清")
                && MAX_AREA[QUALITY_ULTRA] > MAX_AREA[QUALITY_SMOOTH]
                && JPEG_Q[QUALITY_HD] > JPEG_Q[QUALITY_SMOOTH]
                && FRAME_MS[QUALITY_ULTRA] < FRAME_MS[QUALITY_SMOOTH]
                && MAX_DATAGRAM > FRAG_PAYLOAD_UNUSED
                && statusOf().contains("H264")
                && com.yuegchat.app.yec.YecH264Codec.selfTest()
                && VoipControl.selfTest();
    }

    public static String statusOf() {
        return "YEC 加密视频面 · 画质分档 4 档(流畅/高清/超清/自适应) · NV21域内旋转单次JPEG"
                + " → AES-256-GCM 逐帧认证 · 域分离 voip-video"
                + " · H264 解码面绑定幂等(长时运行防护) · 画质档双端同步"
                + " · UDP " + VoipSignaling.VIDEO_PORT + " 直连 · 与音频面独立";
    }
}
