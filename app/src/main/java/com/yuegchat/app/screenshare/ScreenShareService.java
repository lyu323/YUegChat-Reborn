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
 * 2.0.7 · 屏幕采集前台服务（真屏幕共享）。
 *
 * 与视频通话完全无关：这里用 MediaProjection 的 VirtualDisplay 把**整块屏幕**
 * 镜像到 ImageReader，逐帧降采样加密后 UDP 发给对端；
 * 不打开 Camera、不拉起 VoipCallActivity、不占用音视频通话端口。
 *
 * Android 14+ 要求 MediaProjection 必须在 foregroundServiceType=mediaProjection
 * 的前台服务内调用 getMediaProjection，所以 startForeground 必须先于采集初始化。
 */
public final class ScreenShareService extends Service {

    private static final String CHANNEL = "yec_screen_share";
    private static final int NOTIFY_ID = 7301;
    public static final String ACTION_STOP = "yec.screen.stop";

    private volatile boolean running = false;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread captureThread;
    private DatagramSocket socket;
    private InetAddress target;
    private SecretKeySpec key;
    private long frameSeq = 0, lastFrameAt = 0;

    /** 由 YecScreenShare 在收到 ACCEPT 后调用（用户授权动作链内启动） */
    public static void start(Context c, String peerIp, String peerPub) {
        if (c == null) return;
        try {
            Intent i = new Intent(c, ScreenShareService.class);
            i.putExtra("ip", peerIp);
            i.putExtra("pub", peerPub);
            i.putExtra("peer", YecScreenShare.peer());
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable t) { AppLog.e("ScreenShareService.start", t); }
    }

    public static void stop(Context c) {
        if (c == null) return;
        try { c.stopService(new Intent(c, ScreenShareService.class)); }
        catch (Throwable t) { AppLog.e("ScreenShareService.stop", t); }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        try { foregroundNotification(); } catch (Throwable t) { AppLog.e("ScreenShareService.fg", t); }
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
        if (i != null && ACTION_STOP.equals(i.getAction())) { stopAll(); return START_NOT_STICKY; }
        if (running) return START_STICKY;
        try {
            String ip = i == null ? "" : i.getStringExtra("ip");
            String pub = i == null ? "" : i.getStringExtra("pub");
            String peer = i == null ? "" : i.getStringExtra("peer");
            if (ip == null) ip = "";
            if (ip.contains(":")) ip = ip.substring(0, ip.lastIndexOf(':'));
            if (ip.isEmpty() || "0.0.0.0".equals(ip)) { stopAll(); return START_NOT_STICKY; }
            key = YecScreenShare.key(this, peer, pub);
            if (key == null) {
                AppLog.e("ScreenShareService", "帧密钥不可用，拒绝明文共享");
                stopAll(); return START_NOT_STICKY;
            }
            target = InetAddress.getByName(ip);
            socket = new DatagramSocket();
            socket.setSendBufferSize(256 * 1024);
            beginCapture();
            running = true;
        } catch (Throwable t) {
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
        // 采集分辨率限制在内，避免 2K/3K 屏每帧几十 MB 造成 OOM 崩溃
        float scale = Math.min(1f, (float) YecScreenShare.MAX_WIDTH / Math.max(w, h));
        int cw = Math.max(320, Math.round(w * scale));
        int ch = Math.max(240, Math.round(h * scale));
        reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 3);
        captureThread = new HandlerThread("yec-screen-capture");
        captureThread.start();
        reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            @Override public void onImageAvailable(ImageReader r) { onFrame(r); }
        }, new android.os.Handler(captureThread.getLooper()));
        display = projection.createVirtualDisplay("yec-screen", cw, ch, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, null);
        try {
            AppLog.d("ScreenShareService 采集整屏 " + cw + "x" + ch + " → " + target);
        } catch (Throwable ignored) {}
    }

    /** 采集线程：限帧 → RGBA 转位图 → JPEG → GCM 加密 → UDP。绝不碰主线程/UI */
    private void onFrame(ImageReader r) {
        if (!running) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastFrameAt < 1000L / YecScreenShare.MAX_FPS) {
            drop(r); return;
        }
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
            if (bw > image.getWidth()) {
                scaled = Bitmap.createBitmap(bmp, 0, 0, image.getWidth(), image.getHeight());
            } else scaled = bmp;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 62, out);
            byte[] jpeg = out.toByteArray();
            byte[] frame = YecScreenShare.sealFrame(jpeg, key, ++frameSeq);
            if (frame != null && socket != null && target != null) {
                socket.send(new DatagramPacket(frame, frame.length, target,
                        YecScreenShare.SCREEN_PORT));
                YecScreenShare.noteSent();
            }
        } catch (Throwable t) {
            if (running) try { AppLog.e("ScreenShareService.frame", t); } catch (Throwable ignored) {}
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
        try { if (display != null) display.release(); } catch (Throwable ignored) {}
        try { if (reader != null) reader.close(); } catch (Throwable ignored) {}
        try { if (projection != null) projection.stop(); } catch (Throwable ignored) {}
        try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        try { if (captureThread != null) captureThread.quitSafely(); } catch (Throwable ignored) {}
        display = null; reader = null; projection = null; socket = null; captureThread = null;
        try { stopForeground(true); } catch (Throwable ignored) {}
        try { stopSelf(); } catch (Throwable ignored) {}
    }

    @Override public void onDestroy() { stopAll(); super.onDestroy(); }
}
