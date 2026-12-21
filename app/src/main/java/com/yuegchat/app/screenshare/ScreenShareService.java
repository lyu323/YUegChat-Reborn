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
import android.os.Handler;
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
 * 2.0.10 · 屏幕采集前台服务（真·完整实时屏幕共享）。
 *
 * 2.0.9 修好了 0 帧与黑屏，但用户真机反馈「一直卡在发起共享那个界面，
 * 另一台手机打开别的应用看不见」：帧数在涨、分片在涨，画面内容却不变。
 * 这是 MediaProjection + VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR 在部分 ROM 上的
 * **镜像冻结**——VirtualDisplay 输出停在授权时刻的快照，切应用不刷新。
 * 另外 2.0.9 把 VirtualDisplay 也缩到 720p，某些 ROM 在非真实 display 尺寸上
 * 只做一次性缩放快照，进一步放大该现象。
 *
 * 本版三层保障：
 *  ① VirtualDisplay 用**真实屏幕尺寸**，由 ImageReader 的 surface 承担降采样，
 *     保证「完整屏幕 + 完整比例」，不再在 VirtualDisplay 层缩放
 *  ② 帧内容摘要：连续 STALE_LIMIT 帧完全相同 → 判定镜像冻结 → 自动重建 VirtualDisplay
 *  ③ 看门狗：4 秒无新帧 → 重建（必要时重取 MediaProjection），覆盖 ROM 直接停投屏
 *  重建全部在采集线程、有限次数、复用同一 reader/surface，不新建服务、不碰 UI 线程。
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
    private Handler captureHandler;
    private DatagramSocket socket;
    private InetAddress target;
    private SecretKeySpec key;
    private long frameSeq = 0, lastFrameAt = 0, lastHash = 0;
    private int beatTick = 0;
    /** 2.0.13：PartyScreen 式 PLI 关键帧请求（MyCast 动态码率 / 关键帧请求口径） */
    private static volatile boolean keyFrameRequested = false;
    public static void requestKeyFrame() { keyFrameRequested = true; }
    public static boolean consumeKeyFrame() {
        boolean v = keyFrameRequested;
        keyFrameRequested = false;
        return v;
    }
    private int staleFrames = 0, rebuilds = 0, noFrameTicks = 0;
    private long watchdogLastSeq = 0;
    private int realW = 0, realH = 0, realDpi = 0;
    private final Object displayLock = new Object();
    /** 复用对象：每帧不再新建大对象，避免 GC/LMK（2.0.9 成果保留） */
    private final ByteArrayOutputStream jpegOut = new ByteArrayOutputStream(64 * 1024);
    private DatagramPacket reusablePacket;

    /** 授权结果回来时在前台 Activity 里调用，启动 FGS 但不采集 */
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

    /** ACCEPT 到达后送入对端地址，开始采集 + 伴随语音 */
    public static void session(Context c, String peerIp, String peerPub, String peer) {
        if (c == null) return;
        try {
            Intent i = new Intent(c, ScreenShareService.class);
            i.setAction(ACTION_SESSION);
            i.putExtra("ip", peerIp);
            i.putExtra("pub", peerPub);
            i.putExtra("peer", peer);
            c.startService(i);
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
        catch (Throwable ignored) {}
        // 2.0.12：悬浮小窗由 onStartCommand/看门狗/页面 onResume 多处 ensure 重试，
        // onCreate 只做一次，不再因「授权发生在服务启动之后」而永久不显示
        try { YecScreenShareOverlay.ensure(this, YecScreenShare.peer(), "host"); }
        catch (Throwable t) {
            YecScreenShare.noteError("悬浮窗初始化失败：" + t.getClass().getSimpleName());
            AppLog.e("ScreenShareService.overlay", t);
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
                .setContentText("YEC 加密屏幕共享 · 点击返回 / 可随时停止")
                .setOngoing(true);
        // 2.0.11：悬浮窗未授权时，通知栏承担「一键回共享界面」降级路径
        try { b.setContentIntent(YecScreenShareOverlay.backIntent(
                this, YecScreenShare.peer(), "host")); } catch (Throwable ignored) {}
        Notification n = b.build();
        if (Build.VERSION.SDK_INT >= 29) {
            try { startForeground(NOTIFY_ID, n,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION); }
            catch (Throwable t) { startForeground(NOTIFY_ID, n); }
        } else startForeground(NOTIFY_ID, n);
    }

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        String act = i == null ? "" : i.getAction();
        // 2.0.12：每次 startService 都是一次「权限可能已变化」的重试点
        try { YecScreenShareOverlay.ensure(this, YecScreenShare.peer(), "host"); }
        catch (Throwable ignored) {}
        if (ACTION_STOP.equals(act)) { stopAll(); return START_NOT_STICKY; }
        if (ACTION_PREPARE.equals(act)) return START_STICKY;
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
            // 2.0.13：真实采集就绪才置位（不再由 startSession 提前谎报）
            YecScreenShare.noteCaptureStarted();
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
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = dm.widthPixels, h = dm.heightPixels;
        if (w <= 0 || h <= 0) { w = 1080; h = 1920; }
        realW = w; realH = h; realDpi = dm.densityDpi > 0 ? dm.densityDpi : 480;
        // 2.0.11：按画质档采集宽度（流畅 720 / 高清 960 / 超清 1080）
        float scale = Math.min(1f, (float) YecScreenShare.captureWidth() / Math.max(w, h));
        int cw = Math.max(320, Math.round(w * scale));
        int ch = Math.max(240, Math.round(h * scale));
        cw &= ~1; ch &= ~1;
        reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 3);
        captureThread = new HandlerThread("yec-screen-capture");
        captureThread.start();
        captureHandler = new Handler(captureThread.getLooper());
        reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            @Override public void onImageAvailable(ImageReader r) { onFrame(r); }
        }, captureHandler);
        running = true;
        createProjection();
        createDisplay();
        startWatchdog();
        try { AppLog.d("ScreenShareService 完整采集 " + realW + "x" + realH
                + " → " + cw + "x" + ch + " · " + target); }
        catch (Throwable ignored) {}
    }

    private void createProjection() {
        Intent data = YecScreenShare.hostData();
        if (data == null) throw new IllegalStateException("MediaProjection 授权结果缺失");
        MediaProjectionManager mpm = (MediaProjectionManager)
                getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = mpm.getMediaProjection(YecScreenShare.hostResultCode(), data);
        if (projection == null) throw new IllegalStateException("MediaProjection 不可用");
    }

    /** 2.0.10：VirtualDisplay 用真实屏幕尺寸，reader surface 承担降采样 → 完整屏幕 */
    private void createDisplay() {
        synchronized (displayLock) {
            if (projection == null || reader == null) return;
            try { if (display != null) display.release(); } catch (Throwable ignored) {}
            display = projection.createVirtualDisplay("yec-screen",
                    realW, realH, realDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.getSurface(), null, null);
            if (display == null) throw new IllegalStateException("VirtualDisplay 创建失败");
        }
    }

    /** 冻结/无帧重建：先只重建 display，仍不行则重取 projection；限次防风暴 */
    private void rebuildDisplay(boolean reproject) {
        if (!running || rebuilds > 12) return;
        rebuilds++;
        try {
            if (reproject) {
                try { if (projection != null) projection.stop(); } catch (Throwable ignored) {}
                createProjection();
            }
            createDisplay();
            staleFrames = 0; noFrameTicks = 0;
            watchdogLastSeq = frameSeq;
            YecScreenShare.noteStaleRebuild();
            YecScreenShare.noteError("");   // 重建完成即清除诊断异常
            try { AppLog.d("ScreenShareService 重建采集画面 #" + rebuilds
                    + (reproject ? "（含重取 MediaProjection）" : "")); }
            catch (Throwable ignored) {}
        } catch (Throwable t) {
            YecScreenShare.noteError("采集画面重建失败：" + t.getClass().getSimpleName());
            try { AppLog.e("ScreenShareService.rebuild", t); } catch (Throwable ignored) {}
        }
    }

    /** 看门狗跑在采集线程：2s 检查一次，4s 无新帧即重建，绝不新建线程 */
    private void startWatchdog() {
        if (captureHandler == null) return;
        captureHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (!running) return;
                beatTick++;
                if (beatTick % 2 == 0) {
                    try { YecScreenShare.send(ScreenShareService.this,
                            YecScreenShare.peer(), YecScreenShare.S_BEAT, ""); }
                    catch (Throwable ignored) {}
                }
                if (frameSeq == watchdogLastSeq) {
                    noFrameTicks++;
                    if (noFrameTicks >= 2) rebuildDisplay(noFrameTicks >= 4);
                } else { noFrameTicks = 0; watchdogLastSeq = frameSeq; }
                // 2.0.13：LocalCast 自动重连 / Echoshare 自动恢复 —— 信令重发泵
                try { YecScreenShare.pump(ScreenShareService.this); } catch (Throwable ignored) {}
                // 2.0.12：Echoshare 心跳 + DroidLink 4s 保活 + 悬浮窗权限变化重试
                try { YecScreenShareOverlay.ensure(ScreenShareService.this,
                        YecScreenShare.peer(), "host"); } catch (Throwable ignored) {}
                captureHandler.postDelayed(this, 2000L);
            }
        }, 2000L);
    }

    /** 采集线程：限帧 → RGBA 转位图 → JPEG → GCM → 分片 UDP。绝不碰主线程/UI */
    private void onFrame(ImageReader r) {
        if (!running) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastFrameAt < 1000L / YecScreenShare.frameRate()) { drop(r); return; }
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
            // 2.0.13：PartyScreen/MyCast 按链路状况自适应画质与关键帧请求
            if (consumeKeyFrame()) {
                // JPEG 链路等价响应 PLI：抬回质量偏移，下一帧即清晰关键帧
                try { com.yuegchat.app.yec.YecCodecProfile.onFrameFrags(1);
                      com.yuegchat.app.yec.YecShareMetrics.onPli(); }
                catch (Throwable ignored) {}
            }
            jpegOut.reset();
            int q = com.yuegchat.app.yec.YecCodecProfile.effectiveQuality();
            scaled.compress(Bitmap.CompressFormat.JPEG, q, jpegOut);
            // 2.0.11 自适应降质（借鉴 Lumen「丢弃陈旧帧而非堆积延迟」）：
            // 单帧分片预算 420 片，超预算先降质重压一次，仍超则丢该帧，绝不堆积陈旧帧
            int budget = 420 * YecScreenShare.FRAG_PAYLOAD;
            if (jpegOut.size() > budget) {
                jpegOut.reset();
                scaled.compress(Bitmap.CompressFormat.JPEG, Math.max(38, q - 22), jpegOut);
            }
            if (jpegOut.size() > YecScreenShare.MAX_FRAME - 4096) {
                YecScreenShare.noteStaleDrop();
                return;
            }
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
            YecScreenShare.noteFrameSent(frame.length);
            try {
                com.yuegchat.app.yec.YecCodecProfile.onFrameFrags(frags.length);
                com.yuegchat.app.yec.YecShareMetrics.onTx(frame.length);
            } catch (Throwable ignored) {}
            // 2.0.10：画面内容冻结检测（用户「切应用看不见」的核心修复）
            long h = YecScreenShare.frameHash(jpeg);
            if (h == lastHash) staleFrames++;
            else { staleFrames = 0; YecScreenShare.noteChanged(); }
            lastHash = h;
            if (staleFrames >= YecScreenShare.STALE_LIMIT)
                rebuildDisplay(staleFrames >= YecScreenShare.STALE_LIMIT * 2);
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
        try { YecScreenShare.noteCaptureStopped(); } catch (Throwable ignored) {}
        try { YecScreenShareOverlay.detach(); } catch (Throwable ignored) {}
        try { ScreenShareAudio.stop(); } catch (Throwable ignored) {}
        synchronized (displayLock) {
            try { if (display != null) display.release(); } catch (Throwable ignored) {}
            display = null;
        }
        try { if (reader != null) reader.close(); } catch (Throwable ignored) {}
        try { if (projection != null) projection.stop(); } catch (Throwable ignored) {}
        try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        try { if (captureHandler != null) captureHandler.removeCallbacksAndMessages(null); }
        catch (Throwable ignored) {}
        try { if (captureThread != null) captureThread.quitSafely(); } catch (Throwable ignored) {}
        reader = null; projection = null; socket = null;
        captureThread = null; captureHandler = null; reusablePacket = null;
        try { stopForeground(true); } catch (Throwable ignored) {}
        try { stopSelf(); } catch (Throwable ignored) {}
    }

    @Override public void onDestroy() { stopAll(); super.onDestroy(); }
}
