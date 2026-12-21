package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 2.0.1 · 首启分期调度器（YEC 第 22 组件）。
 *
 * 用户现象：「每次安装新版本后打开，过一会就自动退出 App，但后面继续打开
 * 基本都不会有」。这是**版本变更后首次冷启动**特有的路径，不是随机的绘制崩溃：
 *
 *  ① 升级首启时，本地库基线仍是旧版本签的；新版本初始化会改动关键作用域
 *     → YecDbGuard.verify 判「被篡改」→ restoreFromSnapshot 在**主线程**同步
 *     db.delete + 全表 INSERT + rebaseline + RefreshBus.emit(MESSAGE)
 *     → 主线程长阻塞 → 系统启动超时/ANR 回收进程 → 体感「过一会退出」
 *  ② 同一窗口还挤着：YecKeyVault 首次 generateKeyPair(RSA-2048)、
 *     YecDbGuard.scopes 逐行摘要 14 张表、TransportHub 首次绑端口、
 *     MessageReliability 首次上线握手、ART dexopt / 权限弹窗等系统开销
 *  ③ StartupGuard 看门狗装在 YEC 21 组件之后，这段最重的窗口完全没被保护
 *  ④ 复原/基线重建完成后，第二次启动全部命中快路径 → 不再退出
 *
 * 本组件把「版本变更」变成一等公民：
 *  · 识别首启（versionCode 比对 SP，AGP 不生成 BuildConfig 也能用）
 *  · 首启宽限：延迟任务 1.8s → 6s，并把重活分两批投 IO 线程
 *  · 首启期本地库走「合法变更重基线」，不判篡改、不删表、不发全局刷新
 *  · 全部状态进 YEC status 与 YU盾 报告，自检页可核对
 *
 * 不申请权限、不拉活、不起前台服务、不改系统回收策略。
 */
public final class YecStartupScheduler {

    public static final String SIGNATURE = "startup-scheduler/2.0.1";
    private static final String PREF = "yec_startup_v1";
    private static final String K_VER = "ver", K_FIRST_AT = "first_at", K_COUNT = "count";

    /** 首启宽限：等 dexopt / 权限弹窗 / 系统首启开销过去再跑可选重活 */
    public static final long FIRST_LAUNCH_DELAY_MS = 6000L;
    public static final long NORMAL_DELAY_MS = 1800L;
    /** 首启第二批与第一批的间隔，避免同帧扎堆 */
    public static final long PHASE_TWO_DELAY_MS = 2500L;
    /** 首启期间「本机合法变更」的基线宽限窗口 */
    public static final long BASELINE_GRACE_MS = 15000L;

    private static final YecStartupScheduler I = new YecStartupScheduler();
    public static YecStartupScheduler get() { return I; }

    /**
     * 2.0.8：单线程串行执行器。
     * 旧版 defer() 直接投 AppExecutors.io 的「无界 cachedThreadPool」，且
     * delayMs()/phaseTwoDelayMs() 定义了却从未使用 —— 注释声称「首启延迟 6s、
     * 重活分两批」，实际是 gate.release()（首启约 20s）放行瞬间把 10 个延后组件
     * + 每个组件内部再投的 IO 任务一次性全部并发拉起：14 张表逐行摘要、6 张表
     * 逐行 HMAC 链、整个 db 文件 SHA256、设备环境 /proc 扫描、生产自检……
     * 形成线程与 IO/CPU 风暴，约 30s~1min 被系统 ANR/LMK 回收，即用户所说的
     * 「一开始异常，过一会闪退，重开后显示通过」。
     * 现在：延迟投递 + 单线程队列顺序执行，任一时刻最多一个重活，杜绝风暴。
     */
    private static final java.util.concurrent.ExecutorService SERIAL =
            java.util.concurrent.Executors.newSingleThreadExecutor(
                    new java.util.concurrent.ThreadFactory() {
                        @Override public Thread newThread(Runnable r) {
                            Thread t = new Thread(r, "yuegchat-startup-serial");
                            t.setDaemon(true);
                            return t;
                        }
                    });

    private volatile boolean firstLaunch = false;
    private volatile boolean initialized = false;
    private volatile long firstAt = 0L, versionCode = -1L;
    private volatile int launches = 0, deferredTasks = 0, serialTasks = 0, peakQueued = 0;

    private YecStartupScheduler() {}

    /** 由 YecRuntime 最早安装：只做一次轻量 SP 读，不跑任何重活 */
    public static synchronized void init(Context c) {
        if (c == null || I.initialized) return;
        I.initialized = true;
        try {
            Context app = c.getApplicationContext();
            SharedPreferences sp = app.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            long cur = currentVersion(app);
            long last = sp.getLong(K_VER, -1L);
            I.versionCode = cur;
            I.firstLaunch = cur > 0 && cur != last;
            I.launches = sp.getInt(K_COUNT, 0) + 1;
            if (I.firstLaunch) I.firstAt = System.currentTimeMillis();
            else I.firstAt = sp.getLong(K_FIRST_AT, 0L);
            sp.edit().putLong(K_VER, cur).putInt(K_COUNT, I.launches)
                    .putLong(K_FIRST_AT, I.firstAt).apply();
        } catch (Throwable t) {
            I.firstLaunch = false;
            try { com.yuegchat.app.core.AppLog.e("YecStartupScheduler.init", t); }
            catch (Throwable ignored) {}
        }
    }

    private static long currentVersion(Context c) {
        try {
            return (long) c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (Throwable t) { return -1L; }
    }

    public boolean firstLaunch() { return firstLaunch; }
    public long firstLaunchAt() { return firstAt; }
    public int launches() { return launches; }
    public long versionCode() { return versionCode; }

    /** 首启宽限期内：本地库差异一律视为本机合法变更 */
    public boolean inBaselineGrace() {
        return firstLaunch && firstAt > 0L
                && System.currentTimeMillis() - firstAt < BASELINE_GRACE_MS;
    }

    public long delayMs() { return firstLaunch ? FIRST_LAUNCH_DELAY_MS : NORMAL_DELAY_MS; }
    public long phaseTwoDelayMs() { return PHASE_TWO_DELAY_MS; }

    /** 可选重活：延迟 delayMs() 后投串行队列；主线程只做投递，不跑重活 */
    public void defer(final Runnable r) {
        deferSerial(r, delayMs());
    }

    /** 延迟指定毫秒后投串行队列（分批补装用），绝不投无界池 */
    public void deferSerial(final Runnable r, long ms) {
        if (r == null) return;
        deferredTasks++;
        try {
            com.yuegchat.app.core.AppExecutors.mainDelayed(new Runnable() {
                @Override public void run() { serial(r); }
            }, Math.max(0L, ms));
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecStartupScheduler.defer.post", t); }
            catch (Throwable ignored) {}
        }
    }

    /** 立即投串行队列：任何时刻只有一个重活在执行，队列长度可观测 */
    public void serial(final Runnable r) {
        if (r == null) return;
        try { com.yuegchat.app.yec.YecLifecycleContract.noteBurst("startup.serial"); }
        catch (Throwable ignored) {}
        try {
            SERIAL.execute(new Runnable() {
                @Override public void run() {
                    serialTasks++;
                    try { r.run(); } catch (Throwable t) {
                        try { com.yuegchat.app.core.AppLog.e("YecStartupScheduler.serial", t); }
                        catch (Throwable ignored) {}
                    }
                }
            });
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecStartupScheduler.serial.post", t); }
            catch (Throwable ignored) {}
        }
    }

    public int serialTaskCount() { return serialTasks; }
    public int queuedCount() {
        try { return ((java.util.concurrent.ThreadPoolExecutor) SERIAL).getQueue().size(); }
        catch (Throwable t) { return 0; }
    }
    public static boolean serialAlive() { return !SERIAL.isShutdown(); }

    public String phase() {
        return firstLaunch ? "版本变更首启（宽限分期）" : "常规冷启动";
    }

    public String status() {
        return SIGNATURE + " · " + phase()
                + " · 延迟 " + delayMs() + "ms / 第二批 +" + phaseTwoDelayMs() + "ms"
                + " · 串行队列 " + serialTasks + " 已执行 / " + queuedCount() + " 排队"
                + " · 基线宽限 " + (inBaselineGrace() ? "生效中" : "已结束")
                + " · IO 分期任务 " + deferredTasks + " · 累计启动 " + launches
                + " 次 / 版本 " + versionCode;
    }

    /** 自检：纯契约，不读设备状态、不触发 IO */
    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.1")
                && FIRST_LAUNCH_DELAY_MS > NORMAL_DELAY_MS
                && PHASE_TWO_DELAY_MS > 0 && BASELINE_GRACE_MS >= FIRST_LAUNCH_DELAY_MS
                && SERIAL != null && serialAlive()
                && I.status().contains("startup-scheduler")
                && I.phase() != null && !I.phase().isEmpty();
    }
}
