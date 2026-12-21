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
 * 1.0.58 · 内核 / 驱动面深度探测（YEC × YU盾 两系统共用）。
 *
 * 情报来源：CVE-2026-43284 page-cache ephemeral root（DirtyFrag / DirtyFragX）
 * 与 KernelSU LKM「越狱模式」。这类方案重启即消失，且不一定暴露 kallsyms 模块符号，
 * 旧版 YecRootProbe 只看「管理器包名 + 通用挂载痕迹」会给出偏保守的结论。
 *
 * 攻击链留痕（全部为普通 app 可读的只读面，绝不执行 insmod / su / 不提权）：
 *   · 内核模块：dfroot.ko 经 insmod 加载 → /proc/modules、/sys/module
 *   · 内核符号：dfroot / ksu_ / sukisu / kprobe 相关 → /proc/kallsyms
 *   · 一次性 mutex：/dev/df（shellcode 在 init 里创建，防重入）
 *   · 桥接进程：splicehelper → crash_dump64，用于写 vendor_file 标签的 .ko
 *   · IPsec/XFRM：UdpEncapsulationSocket + SPI + AES-CBC ESP transform
 *     → /proc/net/xfrm_stat、/proc/net/pfkey
 *   · libc++ page-cache hook：/proc/self/maps 里 libksud.so / dfroot 注入痕迹
 *   · SELinux：dfroot.ko init 置 permissive → /sys/fs/selinux/enforce
 *   · 临时 root 残留：/data/adb/ksu、ksud、/data/adb/KernelSU
 *
 * 分级：0 未检出 / 1 驱动面提示（XFRM 等弱信号）/ 2 内核驱动异常（模块/符号/设备节点）。
 * ephemeral=true 时结论明确标注「瞬时 root · 重启即消失」，不误导为持久化提权。
 */
public final class YecKernelProbe {

    public static final String SIGNATURE = "kernel-probe/1.0.58";
    public static final int LV_NONE = 0, LV_HINT = 1, LV_DRIVER = 2;
    /** 内核驱动异常并入 YecRootProbe 强证据的分值（不足单独判高危，需组合） */
    public static final int ROOT_STRONG_BOOST = 25;

    public static final class Report {
        public final int hits, score, level;
        public final boolean ephemeral;
        public final String detail, signature;
        public final long at;
        Report(int h, int s, int l, boolean e, String d, String sig, long t) {
            hits = h; score = s; level = l; ephemeral = e; detail = d;
            signature = sig; at = t;
        }
        public String levelName() {
            return level == LV_DRIVER ? "内核驱动面异常"
                    : level == LV_HINT ? "内核驱动面提示" : "内核驱动面未检出异常";
        }
        public String status() {
            return SIGNATURE + " · " + levelName()
                    + " · 命中 " + hits + " 项 / " + score + " 分"
                    + (ephemeral ? " · 瞬时 root（重启即消失）" : "")
                    + (detail.isEmpty() ? "" : " · " + detail);
        }
    }

    private static volatile Report last =
            new Report(0, 0, LV_NONE, false, "", SIGNATURE, 0L);

    private YecKernelProbe() {}

    public static Report report() { return last; }

    /** 同步扫描；只由 YecRootProbe.probe 在 IO 线程调用，限量读取不碰主线程 */
    public static synchronized Report scan(Context c) {
        List<String> ev = new ArrayList<String>();
        int score = 0, hits = 0;
        boolean driver = false, ephemeral = false;
        try {
            // ① 已加载内核模块（dfroot.ko / KSU-LKM / APatch 等）
            int h = scanFile("/proc/modules", new String[]{
                    "dfroot", "dirtyfrag", "kernelsu", "ksu", "sukisu", "apatch",
                    "magisk", "zygisk"}, 30, "内核模块", ev);
            hits += h; score += h * 30;
            h = scanModuleDir(new String[]{"dfroot", "dirtyfrag", "kernelsu",
                    "ksu", "sukisu", "apatch", "zygisk"}, ev);
            hits += h; score += h * 24;
            // ② 内核符号表（kallsyms 常被隐藏，命中即强信号）
            h = scanFile("/proc/kallsyms", new String[]{
                    "dfroot", "dirtyfrag", "ksu_supercall", "ksu_handle", "ksud",
                    "sukisu", "apatch"}, 28, "内核符号", ev);
            hits += h; score += h * 28;
            // ③ 驱动设备节点 / 一次性 mutex / .ko 落地点
            String[] nodes = {"/dev/df", "/dev/ksu", "/dev/kernelsu", "/dev/magisk",
                    "/dev/apatch", "/data/local/tmp/dfroot.ko", "/data/adb/dfroot.ko",
                    "/data/adb/ksud", "/data/adb/KernelSU"};
            for (String p : nodes) {
                try {
                    if (!new File(p).exists()) continue;
                    add(ev, "内核驱动节点/残留 " + p);
                    hits++; score += 24;
                    if (p.contains("/dev/df") || p.contains("dfroot")
                            || p.contains("ksud") || p.contains("KernelSU")) ephemeral = true;
                } catch (Throwable ignored) {}
            }
            // ④ 页缓存 exploit 的桥接进程（splicehelper / crash_dump64 注入链）
            h = scanProcs(new String[]{"splicehelper", "dfroot", "dirtyfrag",
                    "crash_dump64", "ksud", "libksud"}, ev);
            hits += h; score += h * 20;
            // 桥接进程链是 DirtyFrag page-cache exploit 的专有特征
            if (h > 0) ephemeral = true;
            // ⑤ IPsec/XFRM 面：UdpEncapsulationSocket + SPI（弱信号，仅提示）
            try {
                File x = new File("/proc/net/xfrm_stat");
                if (x.exists() && x.canRead()) { add(ev, "XFRM/IPsec 状态面可读（弱信号）"); hits++; score += 4; }
                if (new File("/proc/net/pfkey").exists()) {
                    add(ev, "PF_KEY 套接字面可读（弱信号）"); hits++; score += 4;
                }
            } catch (Throwable ignored) {}
            // ⑥ /proc/self/maps 里 libksud.so / dfroot 注入痕迹
            h = scanFile("/proc/self/maps", new String[]{
                    "libksud.so", "dfroot", "dirtyfrag"}, 18, "进程映射注入", ev);
            hits += h; score += h * 18;
            // ⑦ SELinux permissive（dfroot.ko init 常置 0），与 YecRootProbe 双读互证
            try {
                String v = readOneLine("/sys/fs/selinux/enforce");
                if ("0".equals(v)) { add(ev, "内核 SELinux permissive"); hits++; score += 20; driver = true; }
            } catch (Throwable ignored) {}
            // ⑧ 临时 root 管理器包（DirtyFragX = df.root；BakaSU / KowSU / KSU-Next）
            try {
                PackageManager pm = c.getPackageManager();
                List<PackageInfo> ps = pm.getInstalledPackages(0);
                String[] keys = {"df.root", "dirtyfrag", "resukisu", "baka", "kowsu",
                        "kernelsu.next", "kernelsu-next"};
                for (PackageInfo pi : ps) {
                    String n = pi.packageName == null ? "" : pi.packageName.toLowerCase(Locale.US);
                    for (String k : keys) if (n.contains(k)) {
                        if (add(ev, "临时 root / 管理器 " + pi.packageName)) { hits++; score += 8; }
                        if (k.equals("df.root") || k.equals("dirtyfrag")) ephemeral = true;
                        break;
                    }
                }
            } catch (Throwable ignored) {}

            for (String s : ev) {
                String low = s.toLowerCase(Locale.US);
                if (low.contains("dfroot") || low.contains("dirtyfrag") || low.contains("/dev/df")
                        || low.contains("内核模块") || low.contains("内核符号")) driver = true;
            }
            if (score > 100) score = 100;
            int lv = driver ? LV_DRIVER : (hits > 0 ? LV_HINT : LV_NONE);
            String detail = brief(ev);
            last = new Report(hits, score, lv, ephemeral, detail, SIGNATURE,
                    System.currentTimeMillis());
            try {
                com.yuegchat.app.core.AppLog.d("YecKernelProbe " + last.status());
            } catch (Throwable ignored) {}
        } catch (Throwable t) {
            last = new Report(0, 0, LV_NONE, false, "", SIGNATURE, System.currentTimeMillis());
        }
        return last;
    }

    /** 把结论喂给 YecRootProbe：仅「内核驱动异常」才计入强证据 */
    public static int strongBoost(List<String> ev) {
        Report r = last;
        if (r.level != LV_DRIVER || r.detail.isEmpty()) return 0;
        add(ev, "内核驱动面：" + r.levelName() + "（" + r.hits + " 项）"
                + (r.ephemeral ? " · 瞬时 root，重启即消失" : ""));
        return ROOT_STRONG_BOOST;
    }

    public static String status() { return last.status(); }

    private static int scanFile(String path, String[] keys, int weight,
                                String label, List<String> ev) {
        int hits = 0;
        BufferedReader r = null;
        try {
            File f = new File(path);
            if (!f.exists() || !f.canRead()) return 0;
            r = new BufferedReader(new FileReader(f), 8192);
            String line;
            int lines = 0;
            while ((line = r.readLine()) != null && lines++ < 20000 && hits < 4) {
                String low = line.toLowerCase(Locale.US);
                for (String k : keys) if (low.contains(k)) {
                    if (add(ev, label + " " + k + "（" + path + "）")) hits++;
                    break;
                }
            }
        } catch (Throwable ignored) {
        } finally { if (r != null) try { r.close(); } catch (Throwable ignored) {} }
        return hits;
    }

    private static int scanModuleDir(String[] keys, List<String> ev) {
        int hits = 0;
        try {
            File[] ds = new File("/sys/module").listFiles();
            if (ds == null) return 0;
            for (File d : ds) {
                if (hits >= 4) break;
                String n = d.getName().toLowerCase(Locale.US);
                for (String k : keys) if (n.contains(k)) {
                    if (add(ev, "sysfs 模块目录 " + d.getName())) hits++;
                    break;
                }
            }
        } catch (Throwable ignored) {}
        return hits;
    }

    private static int scanProcs(String[] keys, List<String> ev) {
        int hits = 0;
        try {
            File[] ps = new File("/proc").listFiles();
            if (ps == null) return 0;
            for (File d : ps) {
                if (hits >= 3) break;
                if (!d.getName().matches("\\d+")) continue;
                String cmd = readOneLine(d.getAbsolutePath() + "/cmdline");
                if (cmd == null) continue;
                String low = cmd.toLowerCase(Locale.US);
                for (String k : keys) if (low.contains(k)) {
                    if (add(ev, "内核利用链进程 " + k)) hits++;
                    break;
                }
            }
        } catch (Throwable ignored) {}
        return hits;
    }

    private static String readOneLine(String path) {
        BufferedReader r = null;
        try {
            File f = new File(path);
            if (!f.exists() || !f.canRead()) return "";
            r = new BufferedReader(new FileReader(f), 512);
            String s = r.readLine();
            return s == null ? "" : s.replace('\0', ' ').trim();
        } catch (Throwable t) { return ""; }
        finally { if (r != null) try { r.close(); } catch (Throwable ignored) {} }
    }

    private static boolean add(List<String> ev, String s) {
        if (ev.size() >= 24 || ev.contains(s)) return false;
        ev.add(s); return true;
    }

    private static String brief(List<String> ev) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < ev.size() && i < 5; i++) {
            if (b.length() > 0) b.append(" / ");
            b.append(ev.get(i));
        }
        return b.toString();
    }

    /** 自检：纯契约，不读 /proc、不碰包管理器 */
    public static boolean selfTest() {
        return SIGNATURE.startsWith("kernel-probe/") && LV_DRIVER > LV_HINT && LV_HINT > LV_NONE
                && ROOT_STRONG_BOOST > 0
                && new Report(1, 30, LV_DRIVER, true, "dfroot", SIGNATURE, 1L)
                        .status().contains("瞬时 root")
                && status().contains("kernel-probe")
                && new Report(0, 0, LV_NONE, false, "", SIGNATURE, 1L)
                        .levelName().equals("内核驱动面未检出异常");
    }
}
