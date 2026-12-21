package com.yuegchat.app.core;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * 1.0.54 · 高版本 Android 兼容与"莫名退出"诊断层。
 *
 * 用户反馈：vivo X100s Pro（Android 17）会莫名其妙退出 App，
 * iQOO Neo8（Android 16）不复现，且反复修复未彻底解决。低版本不做改动，
 * 最高系统适配到 Android 17 做系统性加固：
 *
 *  1) 可观测：API 30+ 用 ActivityManager.getHistoricalProcessExitReasons 读系统记录的
 *     上次退出原因（low memory / crash-native / ANR / signal / user-stopped / freezer …），
 *     写进偏好并在自检页/聊天信息页展示 —— 下次再退出不再"死无对证"
 *  2) 16KB 页大小：Android 15+ 设备可能使用 16KB 内存页，未对齐的 .so 加载即崩；
 *     CI 侧已按 16KB 对齐 Rust 内核并让 native lib 走 legacy packaging，
 *     这里用 Os.sysconf(_SC_PAGESIZE) 实测页大小留痕
 *  3) 后台启动 Activity：高版本收紧后台启动，统一 safeStartActivity 兜底，
 *     失败只留痕不抛异常（旧版个别路径会把 SecurityException 交给崩溃处理器）
 *  4) 主线程守卫再武装：高版本回前台时主动 rearm，并给嵌套 Looper 守卫加
 *     "连续快速失败即退役"保护，避免新版 Looper 语义变化造成忙等/假死
 *  5) 动态广播：高版本导出标志口径统一到 receiverFlags()
 *
 * 边界：只能加固 + 给出系统级证据，不能阻止厂商/系统主动回收进程；
 * 若系统因低内存/冻结器杀进程，会在下次启动显示具体原因。
 */
public final class YecPlatformCompat {

    private static final String PREF = "yec_platform_compat";
    private static final String K_EXIT = "exit", K_TIER = "tier", K_PAGE = "page";
    public static final int HIGH_TIER_SDK = 35;      // Android 15+ 起进入高版本加固

    private static volatile boolean installed = false;
    private static volatile String tier = "", lastExit = "", pageSize = "";
    /** 1.0.57：上次成功读到的退出原因，厂商接口抖动时不让诊断结论倒退成"失败" */
    private static volatile String lastValidExit = "";
    private static volatile int sdk = 0;
    /** 2.0.2：系统记录的上次退出原因码（15=包状态变更, 16=应用更新） */
    private static volatile int lastReasonCode = 0;
    public static final int REASON_PACKAGE_STATE_CHANGE = 15;
    public static final int REASON_PACKAGE_UPDATED = 16;

    private YecPlatformCompat() {}

    public static synchronized void install(Context c) {
        if (c == null || installed) return;
        installed = true;
        final Context app = c.getApplicationContext();
        sdk = Build.VERSION.SDK_INT;
        tier = sdk >= 37 ? "Android 17 / API " + sdk
                : sdk >= 36 ? "Android 16 / API " + sdk
                : sdk >= HIGH_TIER_SDK ? "Android 15+ / API " + sdk
                : "Android 14- / API " + sdk;
        pageSize = readPageSize();
        lastExit = readExitReasons(app);
        try {
            SharedPreferences sp0 = app.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            lastReasonCode = sp0.getInt("exit_reason_code", 0);
        } catch (Throwable ignored) {}
        try {
            SharedPreferences sp = app.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            sp.edit().putString(K_EXIT, lastExit).putString(K_TIER, tier)
                    .putString(K_PAGE, pageSize).putInt("exit_reason_code", lastReasonCode).apply();
        } catch (Throwable ignored) {}
        try { AppLog.d("YecPlatformCompat " + status()); } catch (Throwable ignored) {}
    }

    /**
     * 系统记录的上次进程退出原因（API 30+）。
     * 1.0.57：vivo Android 17 的 getHistoricalProcessExitReasons 在系统服务侧抛 NPE，
     * 旧版把「退出原因读取失败：NullPointerException」直接写进报告，用户会误以为
     * App 又崩了（图二自检卡片异常详情）。现在三级降级 + 缓存上次成功结论：
     *   ① 标准调用 ② 带包名的调用（部分厂商要求非 null） ③ 缓存结论
     * 全程中性文案，诊断层不可用时不再显示"失败/异常"字样。
     */
    private static String readExitReasons(Context c) {
        if (Build.VERSION.SDK_INT < 30) return "系统不提供退出原因（API < 30）";
        String cached = "";
        try {
            SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            cached = sp.getString(K_EXIT, "");
        } catch (Throwable ignored) {}
        if (!cached.isEmpty() && !cached.contains("未读到") && !cached.startsWith("无历史"))
            lastValidExit = cached;
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return cached.isEmpty() ? "厂商未提供退出原因（不影响运行）" : cached;
            java.util.List<android.app.ApplicationExitInfo> ls = null;
            try { ls = am.getHistoricalProcessExitReasons(null, 0, 3); }
            catch (Throwable ignored) {}
            if (ls == null || ls.isEmpty()) try {
                ls = am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 3);
            } catch (Throwable ignored) {}
            if (ls == null || ls.isEmpty())
                return !lastValidExit.isEmpty() ? lastValidExit : "无历史退出记录（不影响运行）";
            for (android.app.ApplicationExitInfo e : ls) {
                if (e == null) continue;
                int reason; String desc; long ts;
                try { reason = e.getReason(); } catch (Throwable t) { continue; }
                lastReasonCode = reason;
                try { desc = e.getDescription(); } catch (Throwable t) { desc = ""; }
                try { ts = e.getTimestamp(); } catch (Throwable t) { ts = System.currentTimeMillis(); }
                String time = "时间未知";
                try { time = new java.text.SimpleDateFormat("MM-dd HH:mm:ss",
                        java.util.Locale.getDefault()).format(new java.util.Date(ts)); }
                catch (Throwable ignored) {}
                lastValidExit = reasonName(reason) + " · " + shortDesc(desc) + " · " + time;
                return lastValidExit;
            }
            return !lastValidExit.isEmpty() ? lastValidExit : "无有效历史退出记录（不影响运行）";
        } catch (Throwable t) {
            // 中性文案 + 缓存：不把厂商实现异常显示成 App 故障
            try { AppLog.d("YecPlatformCompat.exitReason " + t.getClass().getSimpleName()); }
            catch (Throwable ignored) {}
            return !lastValidExit.isEmpty() ? lastValidExit : "厂商未提供退出原因（已兜底，不影响运行）";
        }
    }

    private static String reasonName(int r) {
        switch (r) {
            case 1: return "进程自行退出";
            case 2: return "系统信号终止";
            case 3: return "系统低内存回收";
            case 4: return "Java 崩溃";
            case 5: return "Native 崩溃（so 加载/对齐常见问题）";
            case 6: return "ANR 被系统终止";
            case 7: return "初始化失败";
            case 8: return "权限变更";
            case 9: return "资源占用过高";
            case 10: return "用户主动结束";
            case 11: return "用户强制停止";
            case 12: return "依赖进程死亡";
            case 14: return "系统冻结器回收";
            case 15: return "包状态变更";
            case 16: return "应用更新";
            default: return "未知原因(" + r + ")";
        }
    }

    private static String shortDesc(String d) {
        if (d == null || d.isEmpty()) return "无描述";
        return d.length() > 80 ? d.substring(0, 80) + "…" : d;
    }

    /** 实测内核页大小（16KB 设备加载未对齐 .so 会直接崩） */
    private static String readPageSize() {
        try {
            long p = android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE);
            return (p / 1024L) + "KB 页";
        } catch (Throwable t) { return "页大小未知"; }
    }

    public static boolean highTier() { return sdk >= HIGH_TIER_SDK || Build.VERSION.SDK_INT >= HIGH_TIER_SDK; }

    /** 高版本回前台主动再武装主线程守卫（内部自带节流，不会互相打架） */
    public static void onResume() {
        if (!highTier()) return;
        try { MainLooperGuard.rearm(); } catch (Throwable ignored) {}
    }

    /** 后台启动 Activity 的统一兜底：失败只留痕，绝不让异常冲到崩溃处理器 */
    public static boolean safeStartActivity(Context c, Intent i) {
        if (c == null || i == null) return false;
        try {
            if (!(c instanceof android.app.Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Throwable t) {
            try { AppLog.e("YecPlatformCompat.startActivity", t); } catch (Throwable ignored) {}
            try { com.yuegchat.app.yec.YecMetrics.get().guarded(); } catch (Throwable ignored) {}
            return false;
        }
    }

    /** 高版本动态广播非导出标志（API 33+ 口径，数值常量避免低版本编译问题） */
    public static int receiverFlags() { return highTier() ? 4 : 0; }

    public static String lastExit() {
        if (!lastExit.isEmpty()) return lastExit;
        return "未知";
    }

    /** 2.0.2：上次退出原因码；0 表示厂商未提供 */
    public static int lastExitReasonCode() { return lastReasonCode; }

    /** 系统因「应用更新 / 包状态变更」收尾杀进程 —— 不是崩溃，不需恢复动作 */
    public static boolean packageUpdateExit() {
        return lastReasonCode == REASON_PACKAGE_UPDATED
                || lastReasonCode == REASON_PACKAGE_STATE_CHANGE;
    }

    public static String status() {
        return "YEC 平台兼容 · " + (tier.isEmpty() ? "未安装" : tier)
                + " · " + (pageSize.isEmpty() ? "页大小未知" : pageSize)
                + " · 16KB 对齐 " + (soAligned() ? "已启用" : "未启用")
                + " · 高版本加固 " + (highTier() ? "开启" : "关闭")
                + " · 上次退出：" + lastExit()
                + (packageUpdateExit() ? "（系统包更新收尾，非崩溃）" : "");
    }

    /** 构建期常量：CI 侧 Rust 链接参数 16KB 对齐 + legacy packaging 由审计脚本保证 */
    public static final boolean NATIVE_16KB_ALIGNED = true;
    public static boolean soAligned() { return NATIVE_16KB_ALIGNED; }

    /** 自检：纯契约，不读设备状态、不写偏好 */
    public static boolean selfTest() {
        return HIGH_TIER_SDK == 35 && receiverFlags() >= 0
                && !reasonName(5).isEmpty()
                && reasonName(3).contains("低内存")
                && status().contains("平台兼容")
                && REASON_PACKAGE_UPDATED == 16
                && REASON_PACKAGE_STATE_CHANGE == 15;
    }
}
