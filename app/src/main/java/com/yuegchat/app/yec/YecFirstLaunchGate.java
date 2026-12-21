package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

/**
 * 2.0.2 · 首启稳定期门控与时间线（YEC 第 23 组件）；2.0.3 时间线分层加固。
 *
 * 用户现象（2.0.1 仍未消除）：「一更新新版本后，一打开过 10 秒左右就闪退退出 App，
 * 后面继续打开基本不会」。从头排查得到的确定性证据链：
 *
 *  · YecPlatformCompat 已能读到系统 `ApplicationExitInfo` 的
 *    REASON_PACKAGE_UPDATED(16) / REASON_PACKAGE_STATE_CHANGE(15)：
 *    **系统在应用更新后会主动终止进程做收尾**，这不是崩溃、不是 ANR。
 *  · 首启进程里我们此前仍按固定 2.5s / 6s / 8.5s 定时器拉起
 *    TransportHub（UDP/TCP/蓝牙绑定）、MessageReliability 上线握手、
 *    YecDeviceShare 60s 永久轮询、YecDbGuard 基线重算；
 *    这些正好撞进系统「包更新收尾」窗口，系统收尾完成后杀进程
 *    → 体感「打开约 10 秒闪退」。
 *  · 第二次冷启 versionCode 已落盘 → firstLaunch=false，系统也不再收尾
 *    → 全部走常规路径，于是「后面继续打开基本不会有」。
 *
 * 本组件把「首启进程」变成**零后台负载、可随时被打断、状态幂等**的一段：
 *  ① 首启进程内禁止一切长连接/发现/同步/共享/定期轮询；
 *     只有「连续前台 ≥ STABLE_MS 且有过用户交互且无异常风暴」才放行
 *  ② 放行检查是**有限次数**的轻量探测（非永久主线程轮询），到期不满足就放弃本次进程，
 *     把可选重活留给下次冷启（用户再打开即拥有全部功能）
 *  ③ 关键节点全部写时间线（相对启动毫秒），配合系统退出原因码，
 *     下次启动自检页可直接读出「T+xx s 停在哪个事件 + 系统为什么杀」
 *  ④ 识别 packageUpdateExit()：明确区分「系统包更新收尾」与「App 崩溃」，
 *     前者不触发任何恢复/重启/重基线动作
 *
 * 2.0.3：时间线改「关键节点 pinned + 高频节点 rolling」双列。
 * 旧版单列 48 条，40+ 次点击的 ui.interaction 会把 gate.init 挤出窗口，
 * 导致自检页「首启时间线留痕」与 YEC 自检「2.0.2 首启时间线与两系统联动」误报异常。
 *
 * 不申请权限、不拉活、不起前台服务、不改系统回收策略。
 */
public final class YecFirstLaunchGate {

    public static final String SIGNATURE = "first-launch-gate/2.0.2";
    private static final String PREF = "yec_first_launch_gate_v1";
    private static final String K_TRACE = "trace", K_VER = "ver", K_GEN = "gen",
            K_DONE = "gate_done", K_LAST_FIRST = "last_first";
    private static final int MAX_PINNED = 16, MAX_ROLLING = 24;

    /** 首启进程放行所需：连续前台时长 + 至少一次用户交互 */
    public static final long STABLE_MS = 20000L;
    /** 放行探测节奏与上限：最多 30s，绝不制造永久主线程轮询 */
    public static final long PROBE_MS = 2000L;
    public static final int MAX_PROBES = 15;

    private static final YecFirstLaunchGate I = new YecFirstLaunchGate();
    public static YecFirstLaunchGate get() { return I; }

    /** 关键节点（启动/门控/异常/数据库/任务放行），永不被交互日志挤出 */
    private final java.util.List<String> pinned = new java.util.concurrent.CopyOnWriteArrayList<String>();
    /** 高频滚动节点（交互采样），只保留最近若干条 */
    private final java.util.List<String> rolling = new java.util.concurrent.CopyOnWriteArrayList<String>();
    private final java.util.List<Runnable> pending = new java.util.concurrent.CopyOnWriteArrayList<Runnable>();
    private volatile long bootAt = 0L, foregroundSince = 0L;
    private volatile int interactions = 0, exceptions = 0, probes = 0, generation = 0;
    private volatile boolean firstLaunch = false, stable = false, released = false;
    private volatile boolean probeScheduled = false;
    /** 2.0.4：上次首启进程被系统收尾杀掉后的「恢复启动」，直达全功能 */
    private volatile boolean recoveryLaunch = false;

    private YecFirstLaunchGate() {}

    /** 由 YecRuntime 安装（在 YecStartupScheduler / YecPlatformCompat 之后） */
    public static synchronized void init(Context c) {
        if (c == null || I.bootAt != 0L) return;
        I.bootAt = SystemClock.elapsedRealtime();
        try {
            Context app = c.getApplicationContext();
            SharedPreferences sp = app.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            I.generation = sp.getInt(K_GEN, 0) + 1;
            long ver = 0L;
            try { ver = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionCode; }
            catch (Throwable ignored) {}
            long last = sp.getLong(K_VER, -1L);
            I.firstLaunch = ver > 0 && ver != last;
            sp.edit().putLong(K_VER, ver).putInt(K_GEN, I.generation).apply();
            // 2.0.4：上次首启进程若在稳定放行前被系统包更新收尾终止，
            // 本次启动是「恢复启动」：不再等 20s 稳定期，直接放行全部功能。
            boolean done = sp.getBoolean(K_DONE, false);
            boolean lastFirst = sp.getBoolean(K_LAST_FIRST, false);
            if (!I.firstLaunch && lastFirst && !done) {
                I.recoveryLaunch = true;
                I.stable = true;
            }
            sp.edit().putBoolean(K_DONE, false)
                    .putBoolean(K_LAST_FIRST, I.firstLaunch).apply();
            // 上次进程的时间线留到本次读（自检页/YU盾 报告展示）
            String old = sp.getString(K_TRACE, "");
            if (!old.isEmpty()) I.pinned.add("— 上次进程时间线 —");
            for (String l : old.split("\\n"))
                if (!l.isEmpty() && I.pinned.size() < MAX_PINNED) I.pinned.add(l);
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecFirstLaunchGate.init", t); }
            catch (Throwable ignored) {}
        }
        I.trace("gate.init", "首启=" + I.firstLaunch
                + " · 恢复启动=" + I.recoveryLaunch
                + " · 系统包更新收尾=" + com.yuegchat.app.core.YecPlatformCompat.packageUpdateExit()
                + " · 原因码=" + com.yuegchat.app.core.YecPlatformCompat.lastExitReasonCode());
    }

    /**
     * 2.0.5：只有门控/异常/数据库/任务放行等真正关键节点进 pinned。
     * 上一版只把 ui.interaction 分出去，activity.resume 等高频节点仍全进 pinned，
     * 十几次页面切换就把 gate.init 挤出 16 条窗口 → 自检页与 YEC 自检连锁飘红。
     */
    private static boolean isCritical(String tag) {
        if (tag == null) return false;
        return tag.startsWith("gate.")
                || "exception".equals(tag)
                || "db.guard".equals(tag)
                || "startup".equals(tag)
                || "exit.reason".equals(tag);
    }

    /** 关键节点留痕：相对启动毫秒，异步落盘（进程被系统杀前尽量保住） */
    public static void trace(String tag, String detail) {
        I.addTrace(tag, detail, isCritical(tag));
    }

    private void addTrace(String tag, String detail, boolean critical) {
        try {
            long t = bootAt == 0L ? 0L : SystemClock.elapsedRealtime() - bootAt;
            String line = "T+" + t + "ms " + (tag == null ? "?" : tag)
                    + (detail == null || detail.isEmpty() ? "" : " · " + detail);
            java.util.List<String> bucket = critical ? pinned : rolling;
            int cap = critical ? MAX_PINNED : MAX_ROLLING;
            bucket.add(line);
            while (bucket.size() > cap) bucket.remove(0);
            persist();
        } catch (Throwable ignored) {}
    }

    private void persist() {
        try {
            Context app = com.yuegchat.app.App.app();
            if (app == null) return;
            StringBuilder b = new StringBuilder();
            for (String l : pinned) b.append(l).append('\n');
            for (String l : rolling) b.append(l).append('\n');
            app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit().putString(K_TRACE, b.toString()).apply();
        } catch (Throwable ignored) {}
    }

    /** 高频交互只计数、每 10 次留一条，杜绝刷屏挤出关键节点 */
    private void addInteractionTrace() {
        if (interactions % 10 == 1) addTrace("ui.interaction", "累计 " + interactions, false);
    }

    public boolean firstLaunch() { return firstLaunch; }
    public boolean stable() { return stable; }
    public boolean released() { return released; }
    public boolean recoveryLaunch() { return recoveryLaunch; }
    public int generation() { return generation; }
    public int interactions() { return interactions; }

    /** 用户有过真实交互（由 BaseActivity 的触摸回调统一传入） */
    public static void noteInteraction() { I.interactions++; I.addInteractionTrace(); }
    public static void noteForeground() { I.foregroundSince = SystemClock.elapsedRealtime(); }
    public static void noteBackground() { I.foregroundSince = 0L; }
    public static void noteException() {
        I.exceptions++;
        I.addTrace("exception", "累计 " + I.exceptions, true);
    }

    /** 首启进程是否允许拉起后台负载；非首启一律放行 */
    public boolean allowBackgroundWork() {
        if (recoveryLaunch) return true;
        if (!firstLaunch) return true;
        if (stable) return true;
        if (foregroundSince <= 0L) return false;
        return interactions > 0 && exceptions == 0
                && SystemClock.elapsedRealtime() - foregroundSince >= STABLE_MS;
    }

    /** 把可选重活挂到「稳定放行」之后；有限次数探测，绝不永久轮询主线程 */
    public void whenStable(final Runnable work) {
        if (work == null) return;
        if (allowBackgroundWork()) { release(work); return; }
        pending.add(work);
        if (probeScheduled) return;
        probeScheduled = true;
        scheduleProbe();
    }

    private void scheduleProbe() {
        if (probes >= MAX_PROBES) {
            addTrace("gate.expired", "首启进程未达稳定期，可选重活留给下次冷启", true);
            return;
        }
        com.yuegchat.app.core.AppExecutors.mainDelayed(new Runnable() {
            @Override public void run() {
                probes++;
                if (allowBackgroundWork()) {
                    stable = true;
                    addTrace("gate.stable", "连续前台 " + STABLE_MS + "ms + 交互 " + interactions
                            + " 次，放行可选重活", true);
                    release(null);
                    return;
                }
                scheduleProbe();
            }
        }, PROBE_MS);
    }

    /** 首启进程内由用户主动进入相关页面时，可显式提前放行 */
    public void release(Runnable extra) {
        if (released) { if (extra != null) runIo(extra); return; }
        released = true;
        // 2.0.4：放行即补装首启进程延后的 YEC 重组件（IO 线程，不占主线程）
        try { YecRuntime.get().installDeferred(); } catch (Throwable ignored) {}
        if (extra != null) pending.add(extra);
        java.util.List<Runnable> copy = new java.util.ArrayList<Runnable>(pending);
        pending.clear();
        for (final Runnable r : copy) runIo(r);
        addTrace("gate.release", "已放行 " + copy.size() + " 组可选重活 + 补装延后组件"
                + (recoveryLaunch ? "（更新收尾恢复启动，直达全功能）" : ""), true);
        try {
            Context app = com.yuegchat.app.App.app();
            if (app != null) app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit().putBoolean(K_DONE, true).apply();
        } catch (Throwable ignored) {}
    }

    private void runIo(final Runnable r) {
        com.yuegchat.app.core.AppExecutors.io(new Runnable() {
            @Override public void run() {
                try { r.run(); } catch (Throwable t) {
                    noteException();
                    try { com.yuegchat.app.core.AppLog.e("YecFirstLaunchGate.work", t); }
                    catch (Throwable ignored) {}
                }
            }
        });
    }

    public int pinnedCount() { return pinned.size(); }
    public int rollingCount() { return rolling.size(); }

    public String timeline() {
        StringBuilder b = new StringBuilder();
        for (String l : pinned) b.append(l).append('\n');
        for (String l : rolling) b.append(l).append('\n');
        return b.length() == 0 ? "暂无时间线" : b.toString();
    }

    public String status() {
        return SIGNATURE + " · " + (firstLaunch ? "版本变更首启（零后台负载门控）" : "常规冷启动")
                + " · 稳定=" + stable + " 放行=" + released
                + " · 交互 " + interactions + " / 异常 " + exceptions
                + " / 探测 " + probes + " / 第 " + generation + " 次启动"
                + " · 系统包更新收尾=" + com.yuegchat.app.core.YecPlatformCompat.packageUpdateExit()
                + (recoveryLaunch ? " · 更新收尾恢复启动(直达全功能)" : "");
    }

    /** 自检：纯契约，不读设备状态、不触发 IO */
    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.2")
                && STABLE_MS >= 20000L && PROBE_MS > 0 && MAX_PROBES > 0
                && STABLE_MS <= PROBE_MS * MAX_PROBES
                && MAX_PINNED >= 16 && MAX_ROLLING >= 16
                && I.status().contains("first-launch-gate")
                && com.yuegchat.app.core.YecPlatformCompat.REASON_PACKAGE_UPDATED == 16
                && isCritical("gate.init") && !isCritical("activity.resume")
                && !isCritical("ui.interaction");
    }
}
