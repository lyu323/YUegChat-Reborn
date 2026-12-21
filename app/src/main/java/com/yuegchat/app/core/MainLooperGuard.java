package com.yuegchat.app.core;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.yuegchat.app.ui.UiKit;

/**
 * 主线程消息循环守卫（1.0.22）：让「点击某个功能/UI 就退出 App」不再发生。
 *
 * 根因：Android 主线程的所有点击、生命周期、绘制、刷新回调都是主线程 Looper 派发的消息；
 * 任何一条消息里抛出未捕获异常，都会冲出 ActivityThread.main 里的 Looper.loop()，
 * 触发系统默认 UncaughtExceptionHandler → 进程被杀 → 用户看到 App 突然消失。
 * 旧版虽然装了 CrashHandler，但它仍会 killProcess 重启，体感依然是「莫名其妙退出」。
 *
 * 做法（经典 Cockroach 思路，只用公开 API、无反射、无隐藏 API）：
 * 在主线程 post 一个 Runnable，内部循环调用 Looper.loop()，由内层循环消费队列消息；
 * 某条消息抛异常时异常从内层 loop() 抛出被捕获，记录日志后继续下一次 loop()，
 * 主线程不死亡、Activity 栈保持、App 不退出。
 *
 * 生命周期类异常（页面创建/恢复阶段）会让 framework 状态机半初始化，
 * 这类异常额外尝试回主页；普通点击/刷新异常只做提示并留在当前页。
 * 同一异常短时间内重复出现会节流提示，避免刷屏。
 */
public final class MainLooperGuard {

    private static volatile boolean installed = false;
    private static volatile String lastSig = "";
    private static volatile long lastSigAt = 0L;
    private static volatile long lastToastAt = 0L;
    private static volatile int intercepted = 0;
    private static volatile int rearmed = 0;
    /** 2.0.0：守卫退役自动重武装次数（不允许永久裸奔） */
    private static volatile int retired = 0;
    /** 2.0.0：绘制期异常静默隔离次数 */
    private static volatile int renderIsolated = 0;
    /** 1.0.56：同一异常 5s 内只落盘一次，避免绘制期逐帧抛异常写爆日志拖死主线程 */
    private static final long DUP_LOG_MS = 5000L;

    private MainLooperGuard() {}

    private static volatile Context appCtx;
    private static volatile boolean quitting = false;
    private static volatile long lastRearmAt = 0L;

    public static void install(final Context app) {
        if (installed) return;
        installed = true;
        appCtx = app == null ? null : app.getApplicationContext();
        arm();
    }

    /** 重新武装：Looper.loop 异常返回 / 守卫退役后，恢复对主线程消息的兜底 */
    public static void rearm() {
        if (!installed || quitting) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRearmAt < 400L) return;   // 防风暴
        lastRearmAt = now;
        rearmed++;
        arm();
    }

    /** 绕过节流：内层 loop 已明确退役，必须立即恢复兜底 */
    private static void forceRearm() {
        if (!installed || quitting) return;
        lastRearmAt = android.os.SystemClock.elapsedRealtime();
        rearmed++;
        arm();
    }

    private static void arm() {
        try {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override public void run() {
                    // 1.0.54：Android 15+/16/17 上若 Looper 语义收紧导致嵌套 loop() 立即抛错，
                    // 旧版 while(true) 会变成忙等刷日志，表现为「卡死/莫名退出」。
                    // 连续 4 次 200ms 内快速失败即退役，交给 rearm()/resumeLoop() 按节奏恢复。
                    int fast = 0;
                    long window = android.os.SystemClock.elapsedRealtime();
                    while (true) {
                        long t0 = android.os.SystemClock.elapsedRealtime();
                        try {
                            Looper.loop();   // 阻塞消费主线程消息队列（嵌套于 framework 的 loop 之内）
                            // loop 正常返回只可能是队列已 quit：记录并退出内层循环，
                            // 但由 rearm() 在下次异常/恢复路径上重新武装，避免永久失去兜底
                            try { AppLog.e("MainLooperGuard", new IllegalStateException("主线程队列已退出")); }
                            catch (Throwable ignored) {}
                            // 1.0.34：旧版内层 loop 正常返回后守卫永久退役，之后任意一条
                            // 主线程消息抛异常就会直达系统默认处理器杀进程 ——
                            // 「长时间用着突然退出」的隐藏路径。现在自动重新武装。
                            try { forceRearm(); } catch (Throwable ignored) {}
                            return;
                        } catch (Throwable t) {
                            handle(appCtx, t);
                            long now = android.os.SystemClock.elapsedRealtime();
                            if (now - window > 200L) { window = now; fast = 0; }
                            if (now - t0 < 20L && ++fast >= 4) {
                                try { AppLog.e("MainLooperGuard", new IllegalStateException(
                                        "嵌套 Looper 连续快速失败，本轮降级并自动重武装")); }
                                catch (Throwable ignored) {}
                                // 2.0.0：旧版直接 return = 守卫永久退役，
                                // 之后任意主线程异常直达系统默认处理器杀进程，
                                // 正是 X100 长时间使用后「莫名退出」的残留路径。
                                // 现在退役也必须自动重武装，installed 保持 true，
                                // CrashHandler 因此绝不交回系统。
                                scheduleRearm();
                                return;
                            }
                        }
                    }
                }
            });
        } catch (Throwable t) {
            AppLog.e("MainLooperGuard.arm", t);
        }
    }

    /** 2.0.0：降级后自动重武装（指数退避上限，不永久退役、不忙等） */
    private static void scheduleRearm() {
        retired++;
        try {
            AppExecutors.mainDelayed(new Runnable() {
                @Override public void run() {
                    try { rearm(); } catch (Throwable ignored) {}
                }
            }, 1200L);
        } catch (Throwable ignored) {}
    }

    public static int retired() { return retired; }
    public static int renderIsolated() { return renderIsolated; }

    public static String status() {
        return "主线程守卫 · 拦截 " + intercepted + " 次 / 重武装 " + rearmed
                + " 次 / 降级重武装 " + retired + " 次 / 绘制静默隔离 " + renderIsolated + " 次";
    }

    /**
     * 1.0.36：CrashHandler 主线程兜底专用。
     * 异常若冲出 framework 的 Looper.loop() 到达 UncaughtExceptionHandler，
     * 仅 post 一个新 Runnable 是没用的 —— 消息队列已经没人消费，App 先卡死再被系统杀掉，
     * 表现就是「用着用着突然退出」。这里就地重新进入 loop，把主线程消息循环接回来。
     */
    public static void resumeLoop() {
        if (!installed || quitting) return;
        try {
            int fast = 0;
            long window = android.os.SystemClock.elapsedRealtime();
            while (true) {
                long t0 = android.os.SystemClock.elapsedRealtime();
                try {
                    Looper.loop();
                    forceRearm();
                    return;
                } catch (Throwable t) {
                    handle(appCtx, t);
                    // 1.0.54：同样防止高版本 Looper 语义变化造成忙等
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (now - window > 200L) { window = now; fast = 0; }
                    if (now - t0 < 20L && ++fast >= 4) { scheduleRearm(); return; }
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * 1.0.57 修复：旧版用 !lifecycleCrash(new RuntimeException()) 做契约检查，
     * 但异常堆栈是从「当前调用链」生成的 —— 在 Activity.onCreate 里跑自检时堆栈
     * 必然含 ActivityThread.performLaunchActivity，lifecycleCrash() 返回 true，
     * selfTest() 就恒为 false：自检页「退出防护」卡片异常 + YEC 85/87 红字根因。
     * 改为纯常量/合成堆栈断言，与调用位置完全无关。
     */
    public static boolean selfTest() {
        Throwable fake = new RuntimeException("selfTest");
        fake.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("android.app.ActivityThread", "performLaunchActivity",
                        "ActivityThread.java", 1),
                new StackTraceElement("com.yuegchat.app.core.MainLooperGuard", "selfTest",
                        "MainLooperGuard.java", 1)});
        return DUP_LOG_MS >= 1000L && lifecycleCrash(fake)
                && !signature(new IllegalStateException("selfTest")).isEmpty()
                && DUP_LOG_MS == 5000L
                && com.yuegchat.app.core.BitmapGuard.selfTest()
                && YecExitContract.SIGNATURE.contains("2.0.0")
                && !YecExitContract.allowsGuardRetire()
                && status().contains("重武装");
    }

    public static boolean installed() { return installed; }
    public static int intercepted() { return intercepted; }
    public static int rearmed() { return rearmed; }

    private static void handle(final Context app, Throwable t) {
        intercepted++;
        final Context c = app == null ? com.yuegchat.app.App.app() : app.getApplicationContext();
        String sig = signature(t);
        long now = android.os.SystemClock.elapsedRealtime();
        boolean same = sig.equals(lastSig) && now - lastSigAt < DUP_LOG_MS;
        lastSig = sig; lastSigAt = now;
        // 2.0.0：落盘改走 IO 线程。旧版在主线程同步写 CrashLog，绘制期异常
        // 逐帧抛出时主线程 IO 堆积 → ANR / 系统杀进程，这是「闪退」的放大器。
        if (!same) {
            try {
                AppExecutors.io(new Runnable() {
                    @Override public void run() {
                        try { CrashLog.write(c, "main-looper", t); } catch (Throwable ignored) {}
                    }
                });
            } catch (Throwable ignored) {}
            try { AppLog.e("MainLooperGuard", t); } catch (Throwable ignored) {}
        }

        // 2.0.0 硬契约：绘制/渲染管线异常一律静默隔离。
        // 不 toast（toast 会创建 View 触发新一轮绘制）、不恢复页面、
        // 不重建 Activity、不交回系统处理器 —— 只自愈位图、留痕、重武装守卫。
        // 用户日志里同一 recycled bitmap 在 main-looper / yec-guard 同秒重复 4 次，
        // 旧版每条都弹 toast + 尝试恢复，正是把「一次绘制异常」放大成「退出」的环。
        if (YecExitContract.silentIsolation(t)) {
            renderIsolated++;
            try { BitmapGuard.heal(); } catch (Throwable ignored) {}
            try { YecExitGuard.noteRenderIsolation(); } catch (Throwable ignored) {}
            try { rearm(); } catch (Throwable ignored) {}
            return;
        }

        // 1.0.34：恢复判断统一收口到 YecGuard（只在前台且允许恢复时回主页）。
        // 旧版用 foreground()==null 判定，会把「App 在后台」误判成「需要恢复」，
        // 从 Application 用 NEW_TASK 把 App 自己拉回前台，看着像莫名跳变。
        try { com.yuegchat.app.yec.YecGuard.get().recoverIfForeground(c, t); }
        catch (Throwable ignored) {}
        if (!same && now - lastToastAt > 3000L && c != null) {
            lastToastAt = now;
            final String msg = "已拦截界面异常，页面保持可用：" + CrashLog.shortCause(t);
            AppExecutors.main(new Runnable() {
                @Override public void run() {
                    try { UiKit.toast(c, msg); } catch (Throwable ignored) {}
                }
            });
        }
    }

    private static String signature(Throwable t) {
        try {
            StackTraceElement[] s = t.getStackTrace();
            String top = s.length > 0 ? s[0].toString() : t.getClass().getName();
            return t.getClass().getName() + "|" + top;
        } catch (Throwable x) { return "unknown"; }
    }

    /** 判断异常是否发生在 Activity 创建/恢复等 framework 回调里 */
    public static boolean lifecycleCrash(Throwable t) {
        try {
            for (StackTraceElement e : t.getStackTrace()) {
                String n = e.getClassName();
                String m = e.getMethodName();
                if (n.startsWith("android.app.ActivityThread") &&
                        (m.contains("performLaunch") || m.contains("performResume")
                                || m.contains("handleResume") || m.contains("handleLaunch"))) return true;
                if (n.equals("android.app.Activity") &&
                        (m.equals("performCreate") || m.equals("performResume") || m.equals("performStart"))) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
