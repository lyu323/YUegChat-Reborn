package com.yuegchat.app.yec;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.0.56 · 深度 root 探测（YEC 检测系统 / YU盾 环境结论共同数据源）。
 *
 * 1.0.55 已解决「LKM/越狱模式完全检不出」，但把「检出 root 管理应用」直接判成
 * 「高危环境 root」，用户实测指出：**装了管理器 ≠ 已提权**。
 * 本版把结论分三级，判定只认「已提权/已注入」的强证据：
 *
 *   LV_HIGH（红色 高危环境 root）：内核符号/模块、进程注入、SELinux permissive、
 *       su 可执行文件、守护进程、解锁属性等强证据 ≥ 40 分
 *   LV_WARN（黄色 设备环境可能有 root 环境）：仅 root 管理器包名、残留路径、
 *       或强证据未达阈值 —— 只预警，不判 root、不判设备环境异常
 *   LV_NONE：无信号
 *
 * 探测路径沿用 1.0.55 八路信号，全部只读系统公开文件与 PackageManager 查询；
 * 不执行 su、不提权、不加载模块、不调用隐藏 API。检测是启发式的，可能被更强的
 * 隐藏绕过，也可能误报；结论仅为「预警/高危」两级提示，不构成安全保证。
 */
public final class YecRootProbe {

    /** 结论分级：0 无 / 1 黄色预警 / 2 高危环境 root */
    public static final int LV_NONE = 0, LV_WARN = 1, LV_HIGH = 2;
    /** 强证据达到该分值才允许判「已 root」；低于阈值一律只给黄色预警 */
    public static final int STRONG_MIN = 40;
    /** 1.0.57：检测规则版本（随检测能力升级，随环境共享报文一起给对端） */
    public static final String SIGNATURE = "root-probe/1.0.58";
    /** 1.0.57：组合证据阈值 —— 多管理器 + 越狱模式特征 + 调试态达到即判 LKM 越狱已激活 */
    public static final int COMBO_MIN = 60;
    public static int comboThreshold() { return COMBO_MIN; }

    public static final class Result {
        public final boolean rooted;
        public final int level;
        public final int score;
        public final int strong;
        /** 1.0.57：组合证据分（多方案管理器 + 越狱特征 + 调试态） */
        public final int combo;
        public final List<String> evidence = new ArrayList<String>();
        public final long at;
        Result(boolean r, int lv, int s, int st, int cb, List<String> e, long t) {
            rooted = r; level = lv; score = s; strong = st; combo = cb;
            evidence.addAll(e); at = t;
        }
        public String detail() {
            StringBuilder b = new StringBuilder();
            for (String s : evidence) {
                if (b.length() > 0) b.append(" / ");
                b.append(s);
            }
            return b.toString();
        }
    }

    private static final YecRootProbe I = new YecRootProbe();
    public static YecRootProbe get() { return I; }

    private volatile Result last =
            new Result(false, LV_NONE, 0, 0, 0, new ArrayList<String>(), 0L);
    private volatile boolean started = false;

    private YecRootProbe() {}

    /** 由 YecRuntime 安装：只触发后台线程，绝不在 Application 主线程做 IO */
    public static synchronized void init(Context c) {
        if (c == null || I.started) return;
        I.started = true;
        final Context app = c.getApplicationContext();
        try {
            com.yuegchat.app.core.AppExecutors.io(new Runnable() {
                @Override public void run() {
                    try { I.probe(app); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    /** 重新探测（YU盾 手动刷新 / 会话页回前台 / 自检页），后台线程 */
    public static void rescan(Context c) {
        if (c == null) return;
        final Context app = c.getApplicationContext();
        try {
            com.yuegchat.app.core.AppExecutors.io(new Runnable() {
                @Override public void run() { try { I.probe(app); } catch (Throwable ignored) {} }
            });
        } catch (Throwable ignored) {}
    }

    public static Result result() { return I.last; }
    public static boolean warning() { return I.last.level == LV_WARN; }
    public static String levelName(int lv) {
        return lv == LV_HIGH ? "高危环境 root"
                : lv == LV_WARN ? "黄色预警 · 设备环境可能有 root 环境" : "未检出 root 信号";
    }

    private synchronized Result probe(Context c) {
        List<String> ev = new ArrayList<String>();
        int strong = 0, warnScore = 0;
        boolean manager = false;
        int managerCount = 0, jailbreak = 0, combo = 0;
        // ① 包可见性恢复后的 root 管理器 / 配套工具（QUERY_ALL_PACKAGES）
        //    1.0.56：只算**黄色预警**，安装管理器不代表设备已提权
        try {
            PackageManager pm = c.getPackageManager();
            List<PackageInfo> ps = pm.getInstalledPackages(0);
            String[] keys = {"kernelsu", "ksunext", "ksu", "sukisu", "resukisu",
                    "magisk", "apatch", "supicker", "superuser", "supersu",
                    "zygisk", "lsposed", "shamiko", "riru", "suhide", "df.root",
                    "dirtyfrag", "resukisu", "baka", "kowsu", "kernelsu.next"};
            int hits = 0;
            for (PackageInfo pi : ps) {
                String n = pi.packageName == null ? "" : pi.packageName.toLowerCase(Locale.US);
                for (String k : keys) {
                    if (n.contains(k)) {
                        if (add(ev, "root 管理应用 " + pi.packageName + "（仅预警）")) {
                            warnScore += 8; hits++; managerCount++;
                        }
                        manager = true; break;
                    }
                }
                if (hits >= 6) break;
            }
        } catch (Throwable ignored) {}
        // ② 内核符号表：LKM 模式（越狱模式）加载的模块符号会进 kallsyms，
        //    这是普通 app 唯一能观察到的「内核里真的插了东西」的全局只读证据
        strong += scanFileForKeys("/proc/kallsyms", new String[]{
                "kernelsu", "ksud", "ksu_", "sukisu", "apatch", "magisk",
                "zygisk", "ksu_supercall", "ksu_handle"}, 45, "内核符号", ev, 2);
        // ③ 已加载模块 / sysfs 模块目录
        strong += scanFileForKeys("/proc/modules", new String[]{
                "kernelsu", "ksu", "sukisu", "magisk", "apatch", "zygisk"},
                45, "内核模块", ev, 2);
        strong += scanModuleDir(new String[]{"/sys/module"}, new String[]{
                "kernelsu", "ksu", "sukisu", "magisk", "apatch", "zygisk"}, ev);
        // ④ 系统只读属性：LKM/越狱常伴随解锁、debuggable、ADB root 或 KSU 属性
        String[] propFiles = {"/system/build.prop", "/vendor/build.prop",
                "/product/build.prop", "/default.prop", "/proc/cmdline", "/proc/bootconfig"};
        String[] propKeys = {"kernelsu", "ksud", "ksu=", "magisk", "apatch",
                "androidboot.verifiedbootstate=orange", "ro.boot.verifiedbootstate=orange",
                "ro.boot.flash.locked=0", "ro.debuggable=1", "ro.secure=0",
                "service.adb.root=1", "persist.sys.root", "ro.boot.vbmeta.device_state=unlocked"};
        for (String f : propFiles)
            strong += scanFileForKeys(f, propKeys, 25, "系统属性 " + f, ev, 2);
        // ⑤ 只读 getprop（执行的是系统自带只读命令，绝不调用 su / 不提权）
        strong += scanGetprop(ev);
        // ⑥ SELinux permissive（KSU/DFRoot 类方案常置 0），可读即查
        try {
            String v = readOneLine("/sys/fs/selinux/enforce");
            if ("0".equals(v)) { add(ev, "SELinux 处于 permissive"); strong += 30; }
        } catch (Throwable ignored) {}
        // ⑦ 挂载表 / 设备节点 / 扩展痕迹
        strong += scanFileForKeys("/proc/self/mountinfo", new String[]{
                "kernelsu", "ksu", "sukisu", "magisk", "apatch", "debug_ramdisk",
                "worker", "magisk_tmp"}, 12, "挂载特征", ev, 3);
        String[] dev = {"/dev/ksu", "/dev/kernelsu", "/dev/.ksu", "/dev/su",
                "/dev/magisk", "/data/adb/ksu", "/data/adb/ksud", "/data/adb/apatch",
                "/data/adb/magisk", "/data/adb/modules", "/debug_ramdisk",
                "/system/bin/su", "/system/xbin/su", "/system/bin/ksud"};
        for (String p : dev) {
            try { if (new File(p).exists()) {
                if (add(ev, "root 设备/路径 " + p)) strong += 20;
                // 1.0.57：debug_ramdisk / 模块目录是 KernelSU-LKM 越狱模式的典型挂载点
                if (p.contains("debug_ramdisk") || p.contains("/data/adb/modules")
                        || p.contains("ksud") || p.contains("ksu")) jailbreak++;
            } } catch (Throwable ignored) {}
        }
        // 1.0.57 新信号：挂载表越狱模式特征（/proc/self/mounts 与 mountinfo 双读）
        strong += scanMountJailbreak(ev);
        // ⑧ 进程列表（Android 会隐藏部分，命中即强信号）
        try {
            File[] procs = new File("/proc").listFiles();
            if (procs != null) {
                int n = 0;
                for (File d : procs) {
                    if (!d.getName().matches("\\d+")) continue;
                    String cmd = readOneLine(d.getAbsolutePath() + "/cmdline");
                    String low = cmd == null ? "" : cmd.toLowerCase(Locale.US);
                    if (low.contains("ksud") || low.contains("magiskd")
                            || low.contains("kernelsu") || low.contains("apd")
                            || low.contains("dirtyfrag") || low.contains("dfroot")
                            || low.contains("splicehelper")) {
                        add(ev, "root 守护进程 " + low.replace('\0', ' ').trim());
                        strong += 35; n++;
                    }
                    if (n >= 2) break;
                }
            }
        } catch (Throwable ignored) {}
        // 1.0.58：内核/驱动面深度探测（DFRoot / DirtyFrag / CVE-2026-43284 / KSU-LKM）
        // 只在 IO 线程随本 probe 一起跑；结论同时给 YU盾 报告与对端环境共享
        try {
            YecKernelProbe.scan(c);
            strong += YecKernelProbe.strongBoost(ev);
        } catch (Throwable ignored) {}

        int score = strong + warnScore;
        if (score > 100) score = 100;
        // 1.0.57 组合证据：真机 KernelSU「工作中[越狱模式] LKM」往往不暴露 kallsyms
        // 模块符号，但会同时留下「多个不同 root 方案管理器 + debug_ramdisk/ksud 挂载 +
        // 调试态提示」。单看每一项都只是弱信号，组合起来足以判定越狱模式已激活。
        // 分级仍守住用户上一轮的要求：**只装一个管理器、无组合证据 → 只给黄色预警**。
        combo = Math.min(100, managerCount * 18 + jailbreak * 14
                + (strong > 0 ? 12 : 0) + (warnScore > 0 ? 6 : 0)
                + (debugHints(c) ? 6 : 0));
        boolean comboHigh = managerCount >= 2 && (jailbreak > 0 || strong >= 20)
                && combo >= COMBO_MIN;
        if (comboHigh) {
            ev.add("LKM/越狱模式组合证据（" + managerCount + " 套管理器 / "
                    + jailbreak + " 处越狱特征 / 组合 " + combo + " 分）");
        }
        // 分级核心：强证据达标 或 组合证据达标 → 红色高危；否则只黄色预警
        int level = (strong >= STRONG_MIN || comboHigh) ? LV_HIGH
                : (manager || warnScore > 0 || strong > 0 ? LV_WARN : LV_NONE);
        boolean rooted = level == LV_HIGH;
        last = new Result(rooted, level, score, strong, combo, ev,
                System.currentTimeMillis());
        try {
            com.yuegchat.app.core.AppLog.d("YecRootProbe " + SIGNATURE + " 命中 " + ev.size()
                    + " 项 · 强证据 " + strong + " / 分 " + score
                    + " / 组合 " + combo + " · " + levelName(level)
                + " · " + YecKernelProbe.status());
        } catch (Throwable ignored) {}
        // 1.0.56：结论变化先用缓存重算 YU盾 报告（不触发 rescan，杜绝递归），
        // 再发版本号刷新页面；避免「分级已更新但报告仍显示上一轮红色高危」
        try { com.yuegchat.app.yushield.YuShield.get().scanCached(c); }
        catch (Throwable ignored) {}
        try { com.yuegchat.app.core.RefreshBus.emit(com.yuegchat.app.core.RefreshBus.PROFILE); }
        catch (Throwable ignored) {}
        return last;
    }

    /** 1.0.57：挂载表中的越狱模式特征（KernelSU-LKM/Magisk 的 debug_ramdisk 挂载） */
    private static int scanMountJailbreak(List<String> ev) {
        int hits = 0, weight = 0;
        String[] files = {"/proc/self/mounts", "/proc/self/mountinfo"};
        String[] keys = {"debug_ramdisk", "magisk", "worker", "ksu", "sukisu", "apatch"};
        for (String f : files) {
            java.io.BufferedReader r = null;
            try {
                java.io.File x = new java.io.File(f);
                if (!x.exists() || !x.canRead()) continue;
                r = new java.io.BufferedReader(new java.io.FileReader(x), 8192);
                String l;
                while ((l = r.readLine()) != null && hits < 4) {
                    String low = l.toLowerCase(java.util.Locale.US);
                    for (String k : keys) if (low.contains(k)) {
                        if (add(ev, "越狱模式挂载 " + k + "（" + f + "）")) { hits++; weight += 12; }
                        break;
                    }
                }
            } catch (Throwable ignored) {
            } finally { if (r != null) try { r.close(); } catch (Throwable ignored) {} }
        }
        return weight;
    }

    /** 1.0.57：调试/开发态组合提示（只读 Settings，不执行任何命令） */
    private static boolean debugHints(Context c) {
        try {
            if (android.provider.Settings.Global.getInt(c.getContentResolver(),
                    android.provider.Settings.Global.ADB_ENABLED, 0) != 0) return true;
            String tags = android.os.Build.TAGS;
            if (tags != null && tags.contains("test-keys")) return true;
            if (android.provider.Settings.Secure.getInt(c.getContentResolver(),
                    android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 0) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    /** 把结论喂给 YecDeviceEnv（同包，复用其 mark/风险等级口径） */
    static int applyTo(YecDeviceEnv env) {
        Result r = I.last;
        if (r.at <= 0L) return 0;
        if (r.level == LV_HIGH) {
            env.markRootProbe(r.detail(), r.score, r.combo);
            return YecDeviceEnv.RISK_HIGH;
        }
        if (r.level == LV_WARN) {
            env.markRootWarn(r.detail(), r.score, r.strong);
            return YecDeviceEnv.RISK_NOTICE;
        }
        return 0;
    }

    private static int scanFileForKeys(String path, String[] keys, int weight,
                                      String label, List<String> ev, int max) {
        BufferedReader r = null;
        int hits = 0;
        try {
            File f = new File(path);
            if (!f.exists() || !f.canRead()) return 0;
            r = new BufferedReader(new FileReader(f), 8192);
            String l;
            while ((l = r.readLine()) != null && hits < max) {
                String low = l.toLowerCase(Locale.US);
                for (String k : keys) {
                    if (low.contains(k)) {
                        if (add(ev, label + " → " + k)) hits++;
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally { if (r != null) try { r.close(); } catch (Throwable ignored) {} }
        return hits * weight;
    }

    private static int scanModuleDir(String[] dirs, String[] keys, List<String> ev) {
        int hits = 0;
        for (String d : dirs) try {
            File[] fs = new File(d).listFiles();
            if (fs == null) continue;
            for (File x : fs) {
                String n = x.getName().toLowerCase(Locale.US);
                for (String k : keys) if (n.contains(k)) {
                    if (add(ev, "sysfs 模块 " + n)) hits += 45;
                    break;
                }
                if (hits >= 90) return hits;
            }
        } catch (Throwable ignored) {}
        return hits;
    }

    /** 只读系统属性命令：不执行 su、不提权、不改系统状态；失败静默 */
    private static int scanGetprop(List<String> ev) {
        java.lang.Process p = null;
        BufferedReader r = null;
        int hits = 0;
        try {
            p = new ProcessBuilder("/system/bin/getprop").redirectErrorStream(true).start();
            r = new BufferedReader(new java.io.InputStreamReader(p.getInputStream(), "UTF-8"), 8192);
            String l;
            String[] keys = {"kernelsu", "ksud", "ksu.", "magisk", "apatch",
                    "service.adb.root", "ro.debuggable", "ro.secure",
                    "ro.boot.verifiedbootstate", "ro.boot.flash.locked", "init.svc.ksud"};
            String[] bad = {": 1", ": orange", ": 0", ": unlocked"};
            while ((l = r.readLine()) != null && hits < 4) {
                String low = l.toLowerCase(Locale.US);
                for (String k : keys) {
                    if (!low.contains(k)) continue;
                    boolean strong = false;
                    for (String b : bad) if (low.contains(b)) strong = true;
                    if (strong && add(ev, "getprop " + k)) hits++;
                    break;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (r != null) try { r.close(); } catch (Throwable ignored) {}
            if (p != null) try {
                try { p.waitFor(); } catch (InterruptedException ignored) {}
                p.destroy();
            } catch (Throwable ignored) {}
        }
        return hits * 30;
    }

    private static String readOneLine(String path) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(path), 512);
            return r.readLine();
        } catch (Throwable t) { return ""; }
        finally { if (r != null) try { r.close(); } catch (Throwable ignored) {} }
    }

    private static boolean add(List<String> ev, String s) {
        if (ev.contains(s)) return false;
        ev.add(s); return true;
    }

    public static String status() {
        Result r = I.last;
        return "YEC 深度 root 探测 · " + (r.at <= 0L ? "探测中" : "已完成")
                + " · 命中 " + r.evidence.size() + " 项 / 分 " + r.score
                + " / 强证据 " + r.strong + " / 组合 " + r.combo
                + " · 规则 " + SIGNATURE
                + " · " + YecKernelProbe.SIGNATURE
                + " · 结论 " + levelName(r.level)
                + (r.at > 0L && !r.evidence.isEmpty() ? " · " + r.detail() : "");
    }

    /** 自检：纯契约，不做 IO、不读设备、不依赖运行时探测结果 */
    public static boolean selfTest() {
        return status().contains("深度 root 探测")
                && LV_NONE == 0 && LV_WARN == 1 && LV_HIGH == 2 && STRONG_MIN > 0
                && levelName(LV_WARN).contains("设备环境可能有 root 环境")
                && levelName(LV_HIGH).equals("高危环境 root")
                && SIGNATURE.startsWith("root-probe/") && COMBO_MIN > STRONG_MIN
                && com.yuegchat.app.yec.YecKernelProbe.selfTest()
                && comboThreshold() == COMBO_MIN
                && new Result(false, LV_WARN, 12, 0, 0,
                        new ArrayList<String>(), 1L).detail().isEmpty()
                && YecDeviceEnv.RISK_HIGH == 2;
    }
}
