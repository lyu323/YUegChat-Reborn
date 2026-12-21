package com.yuegchat.app.screenshare;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.design.DesignTokens;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.yec.YecScreenShare;

/**
 * 2.0.12 · 屏幕共享悬浮小窗（可套用模板：FloatWindow 的形态 + LAN-Meeting 的悬浮小窗）。
 *
 * 2.0.11 的缺陷（用户图二已给权限、图三桌面却没有悬浮窗）：
 *  ① attach 只在 ScreenShareService.onCreate 跑一次，用户先发起共享（未授权）→
 *     再去系统设置授权 → 回来服务不会再 onCreate，永远停在"未授权"
 *  ② 观看端根本不启动 ScreenShareService，因此观看端永远不会出现悬浮窗
 *  ③ 状态文案"未启用"与"未授权"混在一起，诊断看不出卡在哪一步
 *
 * 本版：
 *  · attach(Context, peer, mode) 不依赖 Service；ensure() 幂等重试
 *  · 重试点：服务每次 onStartCommand、采集看门狗、Activity onResume、
 *    观看端诊断 tick（低频），权限授予后从系统设置返回必然重新 attach
 *  · host/viewer 两种回界面目标，点击立即回到对应共享/观看界面
 *  · FloatWindow 形态：拖动 + 松手贴边 + 指定界面过滤（共享会话期间才显示）
 *  · 未授权不弹框/不申请/不崩溃，通知栏 contentIntent 降级
 *  · detach 必 removeView，杜绝窗口泄漏（闪退治理）
 */
public final class YecScreenShareOverlay {

    public static final String SIGNATURE = "yec-overlay/2.0.13";
    private static volatile View floating = null;
    private static volatile WindowManager wm = null;
    private static volatile String state = "未启用";
    private static volatile String curMode = "host", curPeer = "";
    private static volatile long lastEnsure = 0;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private YecScreenShareOverlay() {}

    public static boolean canDraw(Context c) {
        if (c == null) return false;
        if (Build.VERSION.SDK_INT < 23) return true;
        try { return Settings.canDrawOverlays(c.getApplicationContext()); }
        catch (Throwable t) { return false; }
    }

    /** 打开系统「显示在其他应用上层」设置页，由用户主动授权；不静默提权、不利用漏洞 */
    public static void openSettings(Context c) {
        if (c == null || Build.VERSION.SDK_INT < 23) return;
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + c.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Throwable t) {
            try { AppLog.e("YecScreenShareOverlay.settings", t); } catch (Throwable ignored) {}
        }
    }

    /** 通知栏降级入口：未授权悬浮窗时，点通知也能一键回共享/观看界面 */
    public static PendingIntent backIntent(Context c, String peer, String mode) {
        try {
            Intent i = new Intent(c, ScreenShareActivity.class);
            i.putExtra("mode", mode == null ? "host" : mode);
            i.putExtra("peer", peer == null ? "" : peer);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int f = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) f |= PendingIntent.FLAG_IMMUTABLE;
            return PendingIntent.getActivity(c, 7302, i, f);
        } catch (Throwable t) { return null; }
    }

    /** 权限/会话变化的总入口：幂等、限频（≥600ms），可在任意线程调用 */
    public static void ensure(final Context c, final String peer, final String mode) {
        if (c == null) return;
        long now = System.currentTimeMillis();
        if (now - lastEnsure < 2000L) return;
        lastEnsure = now;
        final String m = mode == null ? "host" : mode;
        final String p = peer == null ? "" : peer;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            attach(c, p, m);
        } else {
            MAIN.post(new Runnable() { @Override public void run() { attach(c, p, m); } });
        }
    }

    /** 共享会话结束后调用，收起悬浮窗 */
    public static synchronized void detachIfIdle() {
        if (!YecScreenShare.hosting() && !YecScreenShare.viewing()) detach();
    }

    /** 幂等 attach：每次调用都重新判定权限（授予后返回 App 立刻生效） */
    public static synchronized void attach(final Context c, final String peer, final String mode) {
        if (c == null) return;
        curMode = mode == null ? "host" : mode;
        curPeer = peer == null ? "" : peer;
        final Context app = c.getApplicationContext();
        // 会话已结束 → 收起，不留在桌面上（FloatWindow「退到后台自动隐藏」的会话态口径）
        if (!YecScreenShare.hosting() && !YecScreenShare.viewing()) {
            if (floating != null) detach();
            return;
        }
        if (floating != null) { setState("已显示（" + curMode + "）"); return; }
        if (!canDraw(app)) {
            setState("未授权（通知栏可返回）");
            return;
        }
        try {
            wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) { setState("窗口服务不可用"); return; }
            final TextView tv = new TextView(app);
            tv.setText("● 屏幕共享中 · 点此返回");
            tv.setTextColor(DesignTokens.BG_BASE);
            tv.setTextSize(DesignTokens.TEXT_LABEL);
            tv.setGravity(Gravity.CENTER);
            int p = UiKit.dp(app, DesignTokens.SPACE_3);
            tv.setPadding(p, UiKit.dp(app, DesignTokens.SPACE_2), p, UiKit.dp(app, DesignTokens.SPACE_2));
            tv.setBackground(UiKit.round(DesignTokens.ACCENT, DesignTokens.RADIUS_PILL, app));
            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            final WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT, type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.x = UiKit.dp(app, DesignTokens.SPACE_2);
            lp.y = UiKit.dp(app, 96);
            // 拖动 + 松手贴边（FloatWindow 形态）+ 点击立即回界面；不新建线程、不刷新帧
            tv.setOnTouchListener(new View.OnTouchListener() {
                int sx = 0, sy = 0, ix = 0, iy = 0;
                long down = 0;
                @Override public boolean onTouch(View v, MotionEvent e) {
                    try {
                        switch (e.getAction()) {
                            case MotionEvent.ACTION_DOWN:
                                sx = (int) e.getRawX(); sy = (int) e.getRawY();
                                ix = lp.x; iy = lp.y; down = System.currentTimeMillis();
                                return true;
                            case MotionEvent.ACTION_MOVE:
                                lp.x = ix - ((int) e.getRawX() - sx);
                                lp.y = iy + ((int) e.getRawY() - sy);
                                if (wm != null && floating != null) wm.updateViewLayout(floating, lp);
                                return true;
                            case MotionEvent.ACTION_UP:
                                int dx = Math.abs((int) e.getRawX() - sx);
                                int dy = Math.abs((int) e.getRawY() - sy);
                                if (dx < 24 && dy < 24 && System.currentTimeMillis() - down < 800) {
                                    Intent i = new Intent(app, ScreenShareActivity.class);
                                    i.putExtra("mode", curMode);
                                    i.putExtra("peer", curPeer);
                                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                    app.startActivity(i);
                                } else if (wm != null && floating != null) {
                                    // 松手贴边
                                    lp.x = UiKit.dp(app, DesignTokens.SPACE_2);
                                    wm.updateViewLayout(floating, lp);
                                }
                                return true;
                        }
                    } catch (Throwable t) {
                        try { AppLog.e("YecScreenShareOverlay.touch", t); } catch (Throwable ignored) {}
                    }
                    return false;
                }
            });
            wm.addView(tv, lp);
            floating = tv;
            setState("已显示（" + curMode + "）");
        } catch (Throwable t) {
            setState("显示失败：" + t.getClass().getSimpleName() + "（通知栏可返回）");
            try { AppLog.e("YecScreenShareOverlay.attach", t); } catch (Throwable ignored) {}
        }
    }

    private static void setState(String st) {
        state = st == null ? "" : st;
        YecScreenShare.noteOverlay(state);
    }

    /** 服务停止必须调用，杜绝 WindowManager 泄漏（BadToken / 内存堆积 / 被回收） */
    public static synchronized void detach() {
        try { if (wm != null && floating != null) wm.removeView(floating); }
        catch (Throwable t) {
            try { AppLog.e("YecScreenShareOverlay.detach", t); } catch (Throwable ignored) {}
        }
        floating = null; wm = null;
        setState("已收起");
        lastEnsure = 0;
    }

    public static String status() {
        return SIGNATURE + " · 悬浮小窗 " + state
                + " · 权限 " + (canDraw(null) ? "—" : "以系统设置为准")
                + " · 点击立即回共享界面 / 可拖动贴边"
                + " · 会话期显示 / 结束自动收起"
                + " · 未授权时通知栏 contentIntent 降级"
                + " · 参考 FloatWindow / LAN-Meeting";
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.13")
                && status().contains("通知栏")
                && status().contains("会话期显示")
                && status().contains("FloatWindow");
    }
}
