package com.yuegchat.app.core;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

/**
 * 1.0.57 · 退出防护统一治理层（X100s Pro / Android 17「莫名其妙退出」继续加固）。
 *
 * 此前退出防护散落在 MainLooperGuard（主线程消息）、CrashHandler（未捕获异常）、
 * YecGuard（恢复判定）、YecPlatformCompat（系统退出原因）、App 生命周期回调五处，
 * 彼此只知道自己的一段。本类把「前台轨迹 / 系统回收压力 / 守卫再武装」收口成
 * 一条可观测链路：
 *
 *  · 每页回前台：主动再武装主线程守卫 + 记录前台页，避免嵌套 loop 退役后失去兜底
 *  · onTrimMemory / onLowMemory：记录系统回收压力级别，下次启动可对照退出原因
 *  · 后台/前台切换：区分「系统回收」与「本 App 异常」，避免把厂商清理误判成崩溃
 *  · 不申请权限、不拉活、不起前台服务、不改变系统回收策略（只观测与加固）
 *
 * 边界：系统因低内存/冻结器主动回收进程时，App 无法阻止；本层保证
 * 「退出有证据、回前台守卫在线、异常不杀进程」，配合 MainLooperGuard 与 CrashHandler。
 */
public final class YecExitGuard {

    private static final String PREF = "yec_exit_guard_v1";
    private static final String K_TRIM = "trim", K_TRIM_AT = "trim_at",
            K_PAGE = "page", K_RESUME = "resume", K_REARM = "rearm", K_BG = "bg", K_BHEAL = "bheal", K_RISO = "riso";
    /** 与 MainLooperGuard 的重复落盘节流同口径 */
    public static final long REARM_THROTTLE_MS = 400L;

    private static volatile boolean installed = false;
    private static volatile String lastPage = "", lastTrim = "无";
    private static volatile long lastTrimAt = 0L, foregroundSince = 0L;
    private static volatile int resumeCount = 0, rearmCount = 0, backgroundCount = 0;
    /** 1.0.58：位图绘制崩溃自愈次数（X100 闪退治理可观测） */
    private static volatile int bitmapHeals = 0;
    /** 2.0.0：绘制期异常静默隔离次数（X100 逐帧崩溃放大器计数） */
    private static volatile int renderIsolations = 0;

    private YecExitGuard() {}

    public static synchronized void install(Context c) {
        if (installed || c == null) return;
        installed = true;
        try {
            SharedPreferences sp = c.getApplicationContext()
                    .getSharedPreferences(PREF, Context.MODE_PRIVATE);
            lastTrim = sp.getString(K_TRIM, "无");
            lastTrimAt = sp.getLong(K_TRIM_AT, 0L);
            lastPage = sp.getString(K_PAGE, "");
            resumeCount = sp.getInt(K_RESUME, 0);
            bitmapHeals = sp.getInt(K_BHEAL, 0);
            renderIsolations = sp.getInt(K_RISO, 0);
            rearmCount = sp.getInt(K_REARM, 0);
            backgroundCount = sp.getInt(K_BG, 0);
        } catch (Throwable ignored) {}
    }

    /** 由 App 的 ActivityLifecycleCallbacks.onActivityResumed 调用 */
    public static void onActivityResumed(Context c, Activity a) {
        if (a == null) return;
        install(c);
        resumeCount++;
        foregroundSince = System.currentTimeMillis();
        lastPage = a.getClass().getSimpleName();
        // 1.0.57：高版本回前台立刻再武装，杜绝「长时间后台后守卫已退役」的隐形退出
        try { MainLooperGuard.rearm(); rearmCount++; } catch (Throwable ignored) {}
        persist(c);
    }

    public static void onActivityPaused(Context c) {
        if (foregroundSince > 0L) { backgroundCount++; foregroundSince = 0L; }
        persist(c);
    }

    /** Application.onTrimMemory / onLowMemory 转发 */
    public static void onTrimMemory(Context c, int level) {
        install(c);
        lastTrim = trimName(level);
        lastTrimAt = System.currentTimeMillis();
        try { AppLog.d("YecExitGuard trim=" + level + " " + lastTrim); } catch (Throwable ignored) {}
        persist(c);
    }

    public static void onLowMemory(Context c) { onTrimMemory(c, 80); }

    private static String trimName(int level) {
        switch (level) {
            case 5: return "TRIM_MEMORY_RUNNING_MODERATE";
            case 10: return "TRIM_MEMORY_RUNNING_LOW";
            case 15: return "TRIM_MEMORY_RUNNING_CRITICAL(即将被回收)";
            case 20: return "TRIM_MEMORY_BACKGROUND";
            case 40: return "TRIM_MEMORY_MODERATE";
            case 60: return "TRIM_MEMORY_COMPLETE(回收候选)";
            case 80: return "onLowMemory(系统内存告急)";
            default: return "level=" + level;
        }
    }

    private static void persist(Context c) {
        if (c == null) return;
        try {
            SharedPreferences sp = c.getApplicationContext()
                    .getSharedPreferences(PREF, Context.MODE_PRIVATE);
            sp.edit().putString(K_TRIM, lastTrim).putLong(K_TRIM_AT, lastTrimAt)
                    .putString(K_PAGE, lastPage).putInt(K_RESUME, resumeCount)
                    .putInt(K_REARM, rearmCount).putInt(K_BG, backgroundCount)
                    .putInt(K_BHEAL, bitmapHeals)
                    .putInt(K_RISO, renderIsolations).apply();
        } catch (Throwable ignored) {}
    }

    /** 1.0.58：绘制崩溃自愈计数（MainLooperGuard 调用） */
    public static void noteBitmapHeal() { bitmapHeals++; }
    /** 2.0.0：绘制期异常静默隔离（MainLooperGuard 调用） */
    public static void noteRenderIsolation() { renderIsolations++; }

    public static String lastPage() { return lastPage; }
    public static String lastTrim() { return lastTrim; }
    public static int rearmCount() { return rearmCount; }

    public static String status() {
        return "YEC 退出防护 · 回前台 " + resumeCount + " 次 / 守卫再武装 " + rearmCount
                + " 次 / 退后台 " + backgroundCount + " 次"
                + " · 最近页面 " + (lastPage.isEmpty() ? "无" : lastPage)
                + " · 回收压力 " + lastTrim
                + (lastTrimAt > 0L ? "（" + new java.text.SimpleDateFormat("MM-dd HH:mm",
                        java.util.Locale.getDefault()).format(new java.util.Date(lastTrimAt)) + "）" : "")
                + " · 绘制静默隔离 " + renderIsolations + " 次"
                + " · 位图自愈 " + bitmapHeals + " 次"
                + " · " + YecExitContract.SIGNATURE
                + " · " + com.yuegchat.app.core.BitmapGuard.status()
                + " · 主线程守卫 " + (MainLooperGuard.installed() ? "已安装" : "未安装");
    }

    /** 自检：纯契约，不读偏好、不触发 IO */
    public static boolean selfTest() {
        return REARM_THROTTLE_MS >= 400L
                && trimName(15).contains("即将被回收")
                && trimName(80).contains("内存告急")
                && status().contains("退出防护")
                && com.yuegchat.app.core.BitmapGuard.selfTest()
                && YecExitContract.SIGNATURE.contains("2.0.0")
                && !YecExitContract.allowsProcessKill();
    }
}
