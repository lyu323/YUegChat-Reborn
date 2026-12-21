package com.yuegchat.app.screenshare;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;

import com.yuegchat.app.R;
import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.yec.YecScreenShare;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;

import javax.crypto.spec.SecretKeySpec;

/**
 * 2.0.9 · 屏幕采集前台服务（真屏幕共享，微信/QQ 式）。
 *
 * 与 2.0.7 的架构差别（0 帧根因）：
 *  · prepare() **由前台 Activity 在授权回调里立即调用**，startForeground 先就绪；
 *    不再等网络线程收到 ACCEPT 才 startForegroundService（后台启动限制会抛异常）
 *  · session() 在 ACCEPT 到达后用普通 startService 送入对端地址，此时服务已在前台，
 *    getMediaProjection 在 type=mediaProjection 的 FGS 内调用，Android 14+ 合法
 *  · 采集帧加密后**分片**发送，规避 MTU/IP 分片丢失
 *  · 复用 ByteArrayOutputStream / DatagramPacket / SecureRandom，8fps 下低分配（闪退治理）
 */
public final class ScreenShareService extends Service {

    private static final String CHANNEL = "yec_screen_share";
    private static final int NOTIFY_ID = 7301;
    public static final String ACTION_STOP = "yec.screen.stop";
    public static final String ACTION_PREPARE = "yec.screen.prepare";
    public static final String ACTION_SESSION = "yec.screen.session";

    private volatile boolean running = false;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread captureThread;
    private DatagramSocket socket;
    private InetAddress target;
    private SecretKeySpec key;
    private long frameSeq = 0, lastFrameAt = 0;
    /** 复用对象：每帧不再新建大对象，避免 30~60s GC/LMK */
    private final ByteArrayOutputStream jpegOut = new ByteArrayOutputStream(64 * 1024);
    private DatagramPacket reusablePacket;

    /** 2.0.9：授权结果回来时在前台 Activity 里调用，启动 FGS 但不采集 */
    public static void prepare(Context c) {
        if (c == null) return;
        try {
            Intent i = new Intent(c, ScreenShareService.class);
            i.setAction(ACTION_PREPARE);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
            YecScreenShare.noteService("前台服务启动中");
        } catch (Throwable t) {
            YecScreenShare.noteError("前台服务启动失败：" + t.getClass().getSimpleName()
                    + "（需在 App 前台发起屏幕共享）");
            AppLog.e("ScreenShareService.prepare", t);
        }
    }

    /** 2.0.9：ACCEPT 到达后送入对端地址，开始采集 + 伴随语音 */
    public static void session(Context c, String peerIp, String peerPub, String peer) {
        if (c == null) return;
        try {
            Intent i = new Intent(c, ScreenShareService.class);
            i.setAction(ACTION_SESSION);
            i.putExtra("ip", peerIp);
            i.putExtra("pub", peerPub);
            i.putExtra("peer", peer);
            c.startService(i);   // 服务已在前台，不受后台启动限制
        } catch (Throwable t) {
            YecScreenShare.noteError("开启采集会话失败：" + t.getClass().getSimpleName());
            AppLog.e("ScreenShareService.session", t);
        }
    }

    public static void stop(Context c) {
        if (c == null) return;
        try { c.stopService(new Intent(c, ScreenShareService.class)); }
        catch (Throwable t) { AppLog.e("ScreenShareService.stop", t); }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        try { foregroundNotification(); YecScreenShare.noteService("前台服务已就绪"); }
        catch (Throwable t) {
            YecScreenShare.noteError("前台通知失败：" + t.getClass().getSimpleName());
            AppLog.e("ScreenShareService.fg", t);
        }
    }

    private void foregroundNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "屏幕共享",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("YEC 加密屏幕共享采集");
            try { nm.createNotificationChannel(ch); } catch (Throwable ignored) {}
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("正在共享屏幕")
                .setContentText("YEC 加密屏幕共享 · 可随时停止")
                .setOngoing(true);
        Notification n = b.build();
        if (Build.VERSION.SDK_INT >= 29) {
            try { startForeground(NOTIFY_ID, n,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION); }
            catch (Throwable t) { startForeground(NOTIFY_ID, n); }
        } else startForeground(NOTIFY_ID, n);
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        String act = i == null ? "" : i.getAction();
        if (ACTION_STOP.equals(act)) { stopAll(); return START_NOT_STICKY; }
        if (ACTION_PREPARE.equals(act)) return START_STICKY;   // 只就绪，等 session
        if (!ACTION_SESSION.equals(act)) return START_STICKY;
        if (running) return START_STICKY;
        try {
            String ip = i == null ? "" : i.getStringExtra("ip");
            String pub = i == null ? "" : i.getStringExtra("pub");
            String peer = i == null ? "" : i.getStringExtra("peer");
            if (ip == null) ip = "";
            if (ip.contains(":")) ip = ip.substring(0, ip.lastIndexOf(':'));
            if (ip.isEmpty() || "0.0.0.0".equals(ip)) {
                YecScreenShare.noteError("对端地址未知，无法发送屏幕帧");
                return START_STICKY;
            }
            key = YecScreenShare.key(this, peer, pub);
            if (key == null) {
                YecScreenShare.noteError("帧密钥不可用，拒绝明文共享");
                return START_STICKY;
            }
            target = InetAddress.getByName(ip);
            socket = new DatagramSocket();
            try { socket.setSendBufferSize(256 * 1024); } catch (Throwable ignored) {}
            reusablePacket = new DatagramPacket(new byte[1], 1, target,
                    YecScreenShare.SCREEN_PORT);
            beginCapture();
            running = true;
            YecScreenShare.noteService("采集中 · 对端 " + ip);
            // 伴随语音：共享方也能说话（微信/QQ 式共享）
            ScreenShareAudio.start(getApplicationContext(), ip, key);
        } catch (Throwable t) {
            YecScreenShare.noteError("采集启动失败：" + t.getClass().getSimpleName()
                    + " " + (t.getMessage() == null ? "" : t.getMessage()));
            AppLog.e("ScreenShareService.onStart", t);
            stopAll();
        }
        return START_STICKY;
    }

    private void beginCapture() {
        Intent data = YecScreenShare.hostData();
        if (data == null) throw new IllegalStateException("MediaProjection 授权结果缺失");
        MediaProjectionManager mpm = (MediaProjectionManager)
                getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = mpm.getMediaProjection(YecScreenShare.hostResultCode(), data);
        if (projection == null) throw new IllegalStateException("MediaProjection 不可用");

        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = dm.widthPixels, h = dm.heightPixels;
        if (w <= 0 || h <= 0) { w = 1080; h = 1920; }
        float scale = Math.min(1f, (float) YecScreenShare.MAX_WIDTH / Math.max(w, h));
        int cw = Math.max(320, Math.round(w * scale));
        int ch = Math.max(240, Math.round(h * scale));
        // 偶数尺寸：部分 ImageReader/JPEG 实现对奇数宽高不产帧
        cw &= ~1; ch &= ~1;
        reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 3);
        captureThread = new HandlerThread("yec-screen-capture");
        captureThread.start();
        reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            @Override public void onImageAvailable(ImageReader r) { onFrame(r); }
        }, new android.os.Handler(captureThread.getLooper()));
        running = true;   // 2.0.9：先置位，避免最初几帧被 onFrame 丢弃
        display = projection.createVirtualDisplay("yec-screen", cw, ch, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, null);
        if (display == null) throw new IllegalStateException("VirtualDisplay 创建失败");
        try { AppLog.d("ScreenShareService 采集整屏 " + cw + "x" + ch + " → " + target); }
        catch (Throwable ignored) {}
    }

    /** 采集线程：限帧 → RGBA 转位图 → JPEG → GCM → 分片 UDP。绝不碰主线程/UI */
    private void onFrame(ImageReader r) {
        if (!running) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastFrameAt < 1000L / YecScreenShare.MAX_FPS) { drop(r); return; }
        lastFrameAt = now;
        Image image = null;
        Bitmap bmp = null, scaled = null;
        try {
            image = r.acquireLatestImage();
            if (image == null) return;
            Image.Plane[] planes = image.getPlanes();
            if (planes == null || planes.length == 0) return;
            ByteBuffer buf = planes[0].getBuffer();
            int pixelStride = planes[0].getPixelStride();
            int rowStride = planes[0].getRowStride();
            int rowPadding = rowStride - pixelStride * image.getWidth();
            int bw = image.getWidth() + rowPadding / pixelStride;
            bmp = Bitmap.createBitmap(bw, image.getHeight(), Bitmap.Config.ARGB_8888);
            bmp.copyPixelsFromBuffer(buf);
            if (bw > image.getWidth())
                scaled = Bitmap.createBitmap(bmp, 0, 0, image.getWidth(), image.getHeight());
            else scaled = bmp;
            jpegOut.reset();
            // 2.0.9：质量自适应，优先保证单帧可分片、不撑爆缓冲
            int q = 55;
            scaled.compress(Bitmap.CompressFormat.JPEG, q, jpegOut);
            if (jpegOut.size() > YecScreenShare.MAX_FRAME - 4096) {
                jpegOut.reset();
                scaled.compress(Bitmap.CompressFormat.JPEG, 35, jpegOut);
            }
            if (jpegOut.size() > YecScreenShare.MAX_FRAME - 4096) return;
            byte[] jpeg = jpegOut.toByteArray();
            byte[] frame = YecScreenShare.sealFrame(jpeg, key, ++frameSeq);
            if (frame == null) return;
            byte[][] frags = YecScreenShare.fragment(frame);
            if (frags == null || socket == null || target == null) return;
            for (byte[] p : frags) {
                reusablePacket.setData(p);
                reusablePacket.setAddress(target);
                reusablePacket.setPort(YecScreenShare.SCREEN_PORT);
                socket.send(reusablePacket);
            }
            YecScreenShare.noteFrags(frags.length);
            YecScreenShare.noteSent();
        } catch (Throwable t) {
            if (running) {
                YecScreenShare.noteError("采集帧异常：" + t.getClass().getSimpleName());
                try { AppLog.e("ScreenShareService.frame", t); } catch (Throwable ignored) {}
            }
        } finally {
            try { if (image != null) image.close(); } catch (Throwable ignored) {}
            try { if (scaled != null && scaled != bmp) scaled.recycle(); } catch (Throwable ignored) {}
            try { if (bmp != null) bmp.recycle(); } catch (Throwable ignored) {}
        }
    }

    private void drop(ImageReader r) {
        try { Image im = r.acquireLatestImage(); if (im != null) im.close(); }
        catch (Throwable ignored) {}
    }

    private void stopAll() {
        running = false;
        try { ScreenShareAudio.stop(); } catch (Throwable ignored) {}
        try { if (display != null) display.release(); } catch (Throwable ignored) {}
        try { if (reader != null) reader.close(); } catch (Throwable ignored) {}
        try { if (projection != null) projection.stop(); } catch (Throwable ignored) {}
        try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        try { if (captureThread != null) captureThread.quitSafely(); } catch (Throwable ignored) {}
        display = null; reader = null; projection = null; socket = null;
        captureThread = null; reusablePacket = null;
        try { stopForeground(true); } catch (Throwable ignored) {}
        try { stopSelf(); } catch (Throwable ignored) {}
    }

    @Override public void onDestroy() { stopAll(); super.onDestroy(); }
}
