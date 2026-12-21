package com.yuegchat.app.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * 启动稳定性守卫（1.0.23）：解决「刚进 App 卡一下就退出到桌面」。
 *
 * 三类问题一起处理：
 *  1) 主线程阻塞看门狗：守护线程每 1.5 秒往主线程 post 一个心跳，若 4 秒没被执行，
 *     说明主线程被同步重活卡住（数据库迁移、大 UI 构建、动画每帧重绘），写日志并置降级标志，
 *     让启动页跳过重动画、让可选初始化延后，避免 ANR / 启动超时被系统回收。
 *  2) 启动阶段标记：从 Application 到首页 onResume 期间视为「启动中」，此阶段异常不改旗标、
 *     只做最小恢复；首页起来后 markReady()。
 *  3) 安全模式：60 秒内连续 3 次启动未完成（崩溃回桌面），下次启动自动跳过
 *     局域网/蓝牙自动拉起、图标水印、启动动画等可选负担，先让主界面稳稳起来。
 */
public final class StartupGuard {

    public static final String PREF = "yuegchat_startup";
    private static final long WATCH_MS = 1500L;
    private static final long BLOCK_MS = 4000L;
    private static final long WINDOW_MS = 60000L;

    private static volatile boolean starting = true;
    private static volatile boolean degraded = false;
    private static volatile boolean safeMode = false;
    private static volatile long lastTick = 0L;
    private static volatile long startAt = 0L;
    private static volatile int homeRecoveries = 0;
    private static volatile Context app;

    private StartupGuard() {}

    public static synchronized void install(final Context c) {
        if (c == null || app != null) return;
        app = c.getApplicationContext();
        startAt = SystemClock.elapsedRealtime();
        lastTick = startAt;
        safeMode = failCount(app) >= 3;
        degraded = safeMode;
        final Handler main = new Handler(Looper.getMainLooper());
        AppExecutors.loop("startup-watchdog", new Runnable() {
            @Override public void run() {
                while (app != null) {
                    try { Thread.sleep(WATCH_MS); } catch (Throwable t) { return; }
                    final long postAt = SystemClock.elapsedRealtime();
                    main.post(new Runnable() {
                        @Override public void run() {
                            lastTick = SystemClock.elapsedRealtime();
                            if (starting && lastTick - postAt > BLOCK_MS) {
                                degraded = true;
                                CrashLog.write(app, "startup/blocked-main-thread",
                                        new IllegalStateException("主线程阻塞超过 " + BLOCK_MS + "ms"));
                            }
                        }
                    });
                    if (starting && SystemClock.elapsedRealtime() - lastTick > BLOCK_MS) {
                        degraded = true;
                    }
                    if (!starting) return;   // 首页已就绪，看门狗功成身退
                }
            }
        });
        // 记录本次启动尝试：只有 markReady() 才清零，崩溃回桌面会留下计数
        bumpAttempt(app);
    }

    /** 首页 onResume 后调用：结束启动阶段、清零失败计数、关闭降级 */
    public static void markReady(Context c) {
        starting = false;
        degraded = false;
        try {
            SharedPreferences sp = (c == null ? app : c.getApplicationContext())
                    .getSharedPreferences(PREF, Context.MODE_PRIVATE);
            sp.edit().putInt("fail_count", 0).putLong("last_ready", System.currentTimeMillis()).commit();
        } catch (Throwable ignored) {}
    }

    public static boolean starting() { return starting; }
    public static boolean degraded() { return degraded || safeMode; }
    public static boolean safeMode() { return safeMode; }
    public static long startupMillis() { return SystemClock.elapsedRealtime() - startAt; }

    /** 主线程守卫在启动阶段做恢复的次数上限，避免连环重启像「反复退桌面」 */
    public static boolean allowHomeRecovery() {
        if (homeRecoveries >= 2) return false;
        homeRecoveries++;
        return true;
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static int failCount(Context c) {
        try {
            SharedPreferences p = sp(c);
            long w = p.getLong("window_start", 0L);
            int n = p.getInt("fail_count", 0);
            if (System.currentTimeMillis() - w > WINDOW_MS) return 0;
            return n;
        } catch (Throwable t) { return 0; }
    }

    private static void bumpAttempt(Context c) {
        try {
            SharedPreferences p = sp(c);
            long now = System.currentTimeMillis();
            long w = p.getLong("window_start", 0L);
            int n = p.getInt("fail_count", 0);
            if (now - w > WINDOW_MS) { n = 0; w = now; }
            p.edit().putLong("window_start", w).putInt("fail_count", n + 1).commit();
        } catch (Throwable ignored) {}
    }

    /** 诊断展示文本 */
    public static String describe() {
        return "启动阶段：" + (starting ? "进行中" : "已完成") + " · 耗时 " + startupMillis() + "ms\n"
                + "降级：" + (degraded ? "已启用（跳过重动画/可选初始化）" : "正常")
                + " · 安全模式：" + (safeMode ? "已启用（连续启动失败触发）" : "关闭");
    }
}
