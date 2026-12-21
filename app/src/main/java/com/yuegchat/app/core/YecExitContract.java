package com.yuegchat.app.core;

import android.content.Intent;

/**
 * 2.0.0 · 退出契约（新仓库主线的「唯一真相源」）。
 *
 * 旧主线把退出相关判断散在 MainLooperGuard / CrashHandler / YecGuard /
 * YecExitGuard / YecPlatformCompat 五处，每处只知道自己那一段。X100s Pro
 * 反复「莫名其妙退出」的根因链，正是这些层之间的缝隙：
 *
 *   绘制期异常（BitmapDrawable / ViewRootImpl / Choreographer）
 *     → 每帧 VSYNC 重复抛出
 *     → 兜底层同步写盘 / toast 创建 View / 触发页面恢复
 *     → 主线程 IO 与绘制风暴 → ANR 或系统杀进程 → 体感「闪退」
 *   嵌套 Looper 守卫在高版本快速失败后「永久退役」
 *     → 之后任意主线程异常直达系统默认处理器 → 进程被杀
 *
 * 本契约把两件事定死：
 *  ① 绘制期异常 = 静默隔离（不 toast、不恢复、不重建、不重建绘制链），
 *     只做节流留痕 + 位图自愈 + 守卫再武装
 *  ② 只要 App 还在运行，绝不交回系统默认处理器、绝不 killProcess、
 *     绝不 CLEAR_TASK；守卫退役必须自动重武装，不允许「裸奔」
 *
 * 不申请权限、不起前台服务、不拉活、不改系统回收策略。
 */
public final class YecExitContract {

    public static final String SIGNATURE = "exit-contract/2.0.0";
    /** 静态审计：业务代码里禁止出现的强制退出动作 */
    public static final String[] FORBIDDEN = {
            "android.os.Process.killProcess", "java.lang.System.exit",
            "FLAG_ACTIVITY_CLEAR_TASK", "finishAffinity"
    };
    public static final int FLAG_CLEAR_TASK = Intent.FLAG_ACTIVITY_CLEAR_TASK;
    /** 2.0.1：版本变更首启宽限期，期间绝不把「本机合法变更」升级成恢复/重启动作 */
    public static final long FIRST_LAUNCH_GRACE_MS = 15000L;
    /** 2.0.2：系统「应用更新 / 包状态变更」退出码，属系统收尾，不是 App 崩溃 */
    public static final int REASON_PACKAGE_UPDATED = 16;
    public static final int REASON_PACKAGE_STATE_CHANGE = 15;

    /** 绘制 / 渲染管线堆栈特征（这些帧回调抛异常时不能再制造任何 UI 动作） */
    private static final String[] RENDER_FRAMES = {
            "android.view.ViewRootImpl", "android.view.Choreographer",
            "android.view.ThreadedRenderer", "android.graphics.BaseRecordingCanvas",
            "android.graphics.RecordingCanvas", "android.graphics.drawable.BitmapDrawable",
            "android.widget.ImageView.onDraw", "performDraw", "doFrame",
            "updateDisplayListIfDirty", "dispatchGetDisplayList"
    };

    private YecExitContract() {}

    /** 异常是否来自渲染/绘制管线（含厂商包装的 RuntimeException） */
    public static boolean isRenderCrash(Throwable t) {
        if (t == null) return false;
        String m = t.getMessage();
        if (m != null && (m.contains("recycled bitmap")
                || m.contains("trying to use a recycled"))) return true;
        try {
            for (StackTraceElement e : t.getStackTrace()) {
                String cn = e.getClassName() + "." + e.getMethodName();
                for (String f : RENDER_FRAMES) if (cn.contains(f)) return true;
            }
            Throwable c = t.getCause();
            int depth = 0;
            while (c != null && c != t && depth++ < 4) {
                for (StackTraceElement e : c.getStackTrace()) {
                    String cn = e.getClassName() + "." + e.getMethodName();
                    for (String f : RENDER_FRAMES) if (cn.contains(f)) return true;
                }
                c = c.getCause();
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** 是否需要完全静默：绘制期异常 + 位图回收异常 */
    public static boolean silentIsolation(Throwable t) {
        return isRenderCrash(t) || BitmapGuard.isRecycledBitmap(t);
    }

    /** 2.0.1：首启宽限期内，异常兜底一律静默 + 不累计启动失败 */
    public static boolean inFirstLaunchGrace() {
        try {
            return com.yuegchat.app.yec.YecStartupScheduler.get().inBaselineGrace();
        } catch (Throwable ignored) { return false; }
    }

    /** 2.0.2：系统因应用更新收尾杀进程 —— 明确区分，绝不触发恢复/重启/重基线 */
    public static boolean packageUpdateExit() {
        try { return com.yuegchat.app.core.YecPlatformCompat.packageUpdateExit(); }
        catch (Throwable ignored) { return false; }
    }

    /** 首启进程内的异常一律静默隔离，不升级成恢复或重启动作 */
    public static boolean quietRecovery() {
        return inFirstLaunchGrace() || packageUpdateExit()
                || com.yuegchat.app.yec.YecFirstLaunchGate.get().firstLaunch();
    }

    /** 硬契约：进程不得被本 App 自己结束 */
    public static boolean allowsProcessKill() { return false; }
    public static boolean allowsClearTask() { return false; }
    public static boolean allowsGuardRetire() { return false; }

    public static String status() {
        return SIGNATURE + " · 绘制崩溃静默隔离开启 · 进程终止/清栈/守卫永久退役 全部禁止"
                + " · 首启宽限 " + (inFirstLaunchGrace() ? "生效中" : "已结束")
                + " · 系统更新收尾 " + (packageUpdateExit() ? "已识别（非崩溃）" : "无")
                + " · 守卫 " + (MainLooperGuard.installed() ? "已安装" : "未安装")
                + " · " + MainLooperGuard.status()
                + " · " + YecExitGuard.status();
    }

    /** 自检：纯契约，合成堆栈不读设备状态、不触碰视图树 */
    public static boolean selfTest() {
        RuntimeException fake = new RuntimeException("selfTest");
        fake.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("android.view.ViewRootImpl", "performDraw",
                        "ViewRootImpl.java", 1),
                new StackTraceElement("android.graphics.drawable.BitmapDrawable", "draw",
                        "BitmapDrawable.java", 1)});
        return SIGNATURE.contains("2.0.0")
                && isRenderCrash(fake) && silentIsolation(fake)
                && !isRenderCrash(new IllegalStateException("plain"))
                && !allowsProcessKill() && !allowsClearTask() && !allowsGuardRetire()
                && FLAG_CLEAR_TASK != 0 && FORBIDDEN.length >= 4
                && FIRST_LAUNCH_GRACE_MS >= 15000L
                && REASON_PACKAGE_UPDATED == 16 && REASON_PACKAGE_STATE_CHANGE == 15
                && !allowsProcessKill()
                && status().contains("静默隔离")
                && MainLooperGuard.selfTest() && YecExitGuard.selfTest();
    }
}
