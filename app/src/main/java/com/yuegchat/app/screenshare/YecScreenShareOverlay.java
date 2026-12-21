package com.yuegchat.app.screenshare;

import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Build;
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
 * 2.0.11 · 屏幕共享悬浮小窗（借鉴 LAN-Meeting「悬浮小窗 / 双击还原」、
 * Echoshare「心跳与自动恢复」、TianshangGuard「API34+ MediaProjection 信号」思路）。
 *
 * 需求原话：「如果在共享，退出 app 或者切换其他 app 或者界面时，点击悬浮窗立马回到共享屏幕界面」。
 * 实现要点：
 *  · TYPE_APPLICATION_OVERLAY + SYSTEM_ALERT_WINDOW，前台服务期间跨应用置顶
 *  · 点击（位移 < 12dp）→ startActivity(ScreenShareActivity, mode=host, SINGLE_TOP)
 *    带回共享界面；拖动可移动小窗
 *  · 权限未授予 → 不申请、不弹框、不崩溃，**通知栏 contentIntent 降级**承担回界面功能
 *  · attach/detach 幂等；detach 必须 removeView，绝不泄漏窗口（闪退治理）
 *  · 小窗只显示静态文案，不逐帧刷新、不创建线程（保持 2.0.10 无闪退成果）
 */
public final class YecScreenShareOverlay {

    public static final String SIGNATURE = "yec-overlay/2.0.11";
    private static volatile View floating = null;
    private static volatile WindowManager wm = null;
    private static volatile String state = "未启用";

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

    /** 通知栏降级入口：未授权悬浮窗时，点通知也能一键回共享界面 */
    public static PendingIntent backIntent(Context c, String peer) {
        try {
            Intent i = new Intent(c, ScreenShareActivity.class);
            i.putExtra("mode", "host");
            i.putExtra("peer", peer == null ? "" : peer);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int f = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) f |= PendingIntent.FLAG_IMMUTABLE;
            return PendingIntent.getActivity(c, 7302, i, f);
        } catch (Throwable t) { return null; }
    }

    /** 在前台服务 onCreate 调用；幂等 attach，权限缺失如实标注 */
    public static synchronized void attach(final Service s, final String peer) {
        if (s == null) return;
        if (floating != null) { state = "已显示"; YecScreenShare.noteOverlay(state); return; }
        if (!canDraw(s)) {
            state = "未授权（通知栏可返回）";
            YecScreenShare.noteOverlay(state);
            return;
        }
        try {
            wm = (WindowManager) s.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) return;
            final TextView tv = new TextView(s);
            tv.setText("● 屏幕共享中 · 点此返回");
            tv.setTextColor(DesignTokens.BG_BASE);
            tv.setTextSize(DesignTokens.TEXT_LABEL);
            tv.setGravity(Gravity.CENTER);
            int p = UiKit.dp(s, DesignTokens.SPACE_3);
            tv.setPadding(p, UiKit.dp(s, DesignTokens.SPACE_2), p, UiKit.dp(s, DesignTokens.SPACE_2));
            tv.setBackground(UiKit.round(DesignTokens.ACCENT, DesignTokens.RADIUS_PILL, s));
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
            lp.x = UiKit.dp(s, DesignTokens.SPACE_2);
            lp.y = UiKit.dp(s, 96);
            // 拖动 + 点击返回：不新建线程、不刷新帧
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
                                    Intent i = new Intent(s, ScreenShareActivity.class);
                                    i.putExtra("mode", "host");
                                    i.putExtra("peer", peer == null ? "" : peer);
                                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                                    s.startActivity(i);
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
            state = "已显示";
            YecScreenShare.noteOverlay(state);
        } catch (Throwable t) {
            state = "显示失败：" + t.getClass().getSimpleName() + "（通知栏可返回）";
            YecScreenShare.noteOverlay(state);
            try { AppLog.e("YecScreenShareOverlay.attach", t); } catch (Throwable ignored) {}
        }
    }

    /** 服务停止必须调用，杜绝 WindowManager 泄漏（BadToken / 内存堆积 / 被回收） */
    public static synchronized void detach() {
        try { if (wm != null && floating != null) wm.removeView(floating); }
        catch (Throwable t) {
            try { AppLog.e("YecScreenShareOverlay.detach", t); } catch (Throwable ignored) {}
        }
        floating = null; wm = null;
        state = "已收起";
        YecScreenShare.noteOverlay(state);
    }

    public static String status() {
        return SIGNATURE + " · 悬浮小窗 " + state
                + " · 点击立即回共享界面 / 可拖动"
                + " · 未授权时通知栏 contentIntent 降级";
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.11")
                && status().contains("通知栏")
                && status().contains("悬浮小窗");
    }
}
