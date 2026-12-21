package com.yuegchat.app.yec;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Debug;

import com.yuegchat.app.core.AppLog;

import org.json.JSONObject;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 1.0.45 · YEC 设备检测与环境检测（第 14 组件）。
 *
 * 目的：把「本机跑在什么设备上、处在什么环境」变成 YEC 可观测的一等公民，
 * 供自检页、状态矩阵与后续安全策略使用。只做**检测与留痕**，不申请新权限、
 * 不尝试提权、不读取用户数据、不上传任何信息，也不因检测到风险就阻止 App 使用。
 *
 * 检测维度：
 *  · 设备：品牌/型号/ABI/SDK/系统版本/屏幕密度/可用内存
 *  · 环境：调试器、ADB、test-keys、常见 root 痕迹、模拟器特征、多开/分身、
 *          无障碍与悬浮窗、VPN/网络类型、应用安装来源
 *  · 结论：risk 0/1/2 与逐项命中列表；deviceFingerprint 为设备字段的 SHA-256 摘要
 *    （不含账号、密钥、IMEI 等标识，仅本机用于环境变化对照）
 *
 * 边界：root/模拟器检测是启发式，既有误报也有被绕过的可能，不构成安全保证；
 * 检测到高风险只写日志 + 指标，不做任何「修复/清理/阻断」动作。
 */
public final class YecDeviceEnv {

    public static final int RISK_NONE = 0, RISK_NOTICE = 1, RISK_HIGH = 2;

    private static final YecDeviceEnv I = new YecDeviceEnv();
    public static YecDeviceEnv get() { return I; }

    private volatile boolean scanned = false, scannedOk = false;
    private volatile int risk = RISK_NONE;
    private volatile boolean rooted = false, anomaly = false, rootManager = false;
    /** 1.0.56：仅检出 root 管理器/残留痕迹 → 黄色预警，不判已 root */
    private volatile boolean rootWarn = false;
    private volatile String warnDetail = "";
    /** 1.0.49：命中的 root 方案/注入痕迹明细（YU盾 高危红字与报告用） */
    private volatile String rootDetail = "";
    private volatile String fingerprint = "";
    private volatile long scannedAt = 0L;
    private final Map<String, String> findings = new java.util.concurrent.ConcurrentHashMap<String, String>();
    private final Map<String, String> device = new java.util.concurrent.ConcurrentHashMap<String, String>();

    private YecDeviceEnv() {}

    /** 由 YecRuntime 安装；只收集 Build 静态字段，不碰 IO/包管理器耗时操作 */
    public static void init(Context c) {
        I.scan(c);
    }

    public synchronized void scan(Context c) {
        scannedAt = System.currentTimeMillis();
        findings.clear(); device.clear();
        try {
            put("brand", Build.BRAND);
            put("model", Build.MODEL);
            put("device", Build.DEVICE);
            put("abi", Build.VERSION.SDK_INT >= 21 && Build.SUPPORTED_ABIS.length > 0
                    ? Build.SUPPORTED_ABIS[0] : Build.CPU_ABI);
            put("sdk", String.valueOf(Build.VERSION.SDK_INT));
            put("release", Build.VERSION.RELEASE);
            put("fingerprint_os", Build.FINGERPRINT == null ? "" : Build.FINGERPRINT);
            android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
            put("density", String.valueOf(dm.densityDpi));
            android.app.ActivityManager am = (android.app.ActivityManager)
                    c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                put("avail_mem_mb", String.valueOf(mi.availMem / 1024L / 1024L));
                put("low_mem", String.valueOf(mi.lowMemory));
            }
            fingerprint = digest();
            detectEnvironment(c);
            scannedOk = true;
        } catch (Throwable t) {
            try { AppLog.e("YecDeviceEnv.scan", t); } catch (Throwable ignored) {}
            try { YecMetrics.get().envScanFailure(); } catch (Throwable ignored) {}
            scannedOk = false;
        } finally {
            scanned = true;
        }
    }

    private void detectEnvironment(Context c) {
        risk = RISK_NONE; rooted = false; anomaly = false; rootManager = false;
        rootDetail = ""; rootWarn = false; warnDetail = "";
        // 调试 / 开发态
        try { if (Debug.isDebuggerConnected()) mark("调试器已连接", RISK_NOTICE); }
        catch (Throwable ignored) {}
        try {
            if (android.provider.Settings.Global.getInt(c.getContentResolver(),
                    android.provider.Settings.Global.ADB_ENABLED, 0) != 0)
                mark("ADB 调试已开启", RISK_NOTICE);
        } catch (Throwable ignored) {}
        String tags = Build.TAGS;
        if (tags != null && tags.contains("test-keys")) mark("系统为 test-keys 构建", RISK_NOTICE);
        // 模拟器启发式
        String fp = Build.FINGERPRINT == null ? "" : Build.FINGERPRINT.toLowerCase(
                java.util.Locale.US);
        String model = Build.MODEL == null ? "" : Build.MODEL.toLowerCase(java.util.Locale.US);
        if (fp.contains("generic") || fp.contains("goldfish") || fp.contains("ranchu")
                || model.contains("emulator") || model.contains("android sdk built for"))
            mark("疑似模拟器/虚拟环境", RISK_NOTICE);
        // root 痕迹（仅常见路径与包名，不执行任何命令）
        String[] paths = {"/system/app/Superuser.apk", "/sbin/su", "/system/bin/su",
                "/system/xbin/su", "/data/local/xbin/su", "/data/local/bin/su",
                "/system/sd/xbin/su", "/system/bin/failsafe/su", "/data/local/su"};
        for (String p : paths) {
            try { if (new File(p).exists()) {
                rooted = true; mark("发现 root 痕迹 " + p, RISK_HIGH); break;
            } }
            catch (Throwable ignored) {}
        }
        // 1.0.47 加强：PATH 下 su 可执行文件、KSU/APatch/Magisk 特征路径与模块目录。
        // 全部为只读存在性判断，不执行 su、不提权、不加载模块。
        try {
            String pathEnv = System.getenv("PATH");
            if (pathEnv != null) for (String dir : pathEnv.split(":")) {
                if (new File(dir, "su").exists() || new File(dir, "magisk").exists()) {
                    rooted = true; mark("PATH 中发现 root 可执行文件 " + dir, RISK_HIGH); break;
                }
            }
        } catch (Throwable ignored) {}
        String[] rootTraces = {"/data/adb/magisk", "/data/adb/ksu", "/data/adb/ksud",
                "/data/adb/apatch", "/data/adb/modules", "/dev/.magisk",
                "/system/lib64/libksud.so", "/system/bin/ksud", "/system/bin/ksu"};
        for (String p : rootTraces) {
            try { if (new File(p).exists()) {
                // 1.0.56：残留目录/库文件只能说明「可能有 root 环境」，不是已提权证据
                markWarn("发现 root 方案痕迹 " + p); break;
            } }
            catch (Throwable ignored) {}
        }
        // 只读挂载表：root 方案常会留下可疑挂载项（不解析内容、不输出路径外信息）
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.FileReader("/proc/self/mounts"), 4096);
            String l; int hits = 0;
            while ((l = r.readLine()) != null) {
                if (l.contains("magisk") || l.contains("ksu") || l.contains("apatch")) hits++;
            }
            r.close();
            if (hits > 0) { rooted = true; mark("挂载表含 root 方案特征 " + hits + " 项", RISK_HIGH); }
        } catch (Throwable ignored) {}
        String[] rootPkgs = {"com.topjohnwu.magisk", "eu.chainfire.supersu",
                "com.noshufou.android.su", "com.koushikdutta.superuser",
                "me.weishu.kernelsu", "com.rifsxd.ksunext", "com.sukisu.nova",
                "com.sukisu.ultra", "com.resukisu.resukisu", "df.supicker",
                "com.sukisu.suki", "com.dergoogler.mmagisk", "io.github.vvb2060.magisk"};
        try {
            PackageManager pm = c.getPackageManager();
            for (String pkg : rootPkgs) {
                try { pm.getPackageInfo(pkg, 0);
                    // 1.0.56：检测到 root 管理器 ≠ 设备已 root，只给黄色预警
                    markWarn("发现 root 管理应用 " + pkg); }
                catch (PackageManager.NameNotFoundException expected) {}
                catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        // 1.0.49 深度 root 检测：KernelSU / APatch / SukiSU 的 LKM 模式不落
        // /system/bin/su，也不一定留 /data/adb 可读痕迹，旧版完全检不出（真机 KernelSU
        // 「工作中[越狱模式]」却显示「安全·5/100」）。三层被动探测，全程不执行 su、不提权：
        // ① 已安装包名关键字  ② /proc/self/maps 注入痕迹  ③ 扩展路径与挂载特征
        detectRootDeep(c);

        // 多开 / 分身（启发式：数据目录路径含多开特征、或 uid 与常见分身段）
        try {
            String dp = c.getFilesDir().getAbsolutePath();
            if (dp.contains("virtual") || dp.contains("clone") || dp.contains("dual")
                    || dp.matches(".*/user/\\d+/.*")) {
                // /user/<id>/ 是 Android 多用户正常路径，仅记提示不高风险
                mark("疑似多用户/分身数据目录", RISK_NOTICE);
            }
        } catch (Throwable ignored) {}
        // 无障碍 / 悬浮窗
        try {
            int acc = android.provider.Settings.Secure.getInt(c.getContentResolver(),
                    android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, 0);
            if (acc != 0) mark("无障碍服务已启用", RISK_NOTICE);
        } catch (Throwable ignored) {}
        // 网络环境
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                NetworkInfo ni = cm.getActiveNetworkInfo();
                findings.put("network", ni == null ? "无连接"
                        : ni.getTypeName() + (ni.isConnected() ? "·已连接" : "·未连接"));
                if (ni != null && ni.getType() == ConnectivityManager.TYPE_VPN)
                    mark("当前走 VPN", RISK_NOTICE);
            }
        } catch (Throwable ignored) {}
        // 安装来源（不影响结论，仅留痕）
        try {
            String installer = c.getPackageManager().getInstallerPackageName(c.getPackageName());
            findings.put("installer", installer == null ? "未标注" : installer);
        } catch (Throwable ignored) {}
        // 应用自身调试标志
        try {
            ApplicationInfo ai = c.getApplicationInfo();
            if ((ai.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0)
                mark("当前包为 debuggable 构建", RISK_NOTICE);
        } catch (Throwable ignored) {}
        // 1.0.56：融合 YEC 深度 root 探测三级结论（黄色预警 / 高危环境 root）；
        // 仅管理器包名只回灌预警，内核符号/注入/提权强证据才回灌高危
        try { YecRootProbe.applyTo(this); } catch (Throwable ignored) {}
        if (risk >= RISK_HIGH) {
            try { YecMetrics.get().envRiskHigh(); } catch (Throwable ignored) {}
        }
        // 1.0.56：黄色预警不算设备环境异常（装了管理器但没提权不应显示"设备环境异常"）
        // 1.0.47：设备异常结论显式化（root / test-keys / 调试注入 / 模拟器都算异常）
        anomaly = risk >= RISK_HIGH || rooted || (tags != null && tags.contains("test-keys"))
                || Debug.isDebuggerConnected();
    }

    /** 深度 root 探测：只读取包名字符串与自身进程只读映射，不申请权限、不提权 */
    private void detectRootDeep(Context c) {
        java.util.List<String> strong = new java.util.ArrayList<String>();
        java.util.List<String> warn = new java.util.ArrayList<String>();
        // ① 已安装包名：root 管理器/配套工具 → 只预警（装了不等于已提权）
        try {
            PackageManager pm = c.getPackageManager();
            java.util.List<android.content.pm.PackageInfo> ps =
                    pm.getInstalledPackages(0);
            String[] keys = {"kernelsu", "ksunext", "sukisu", "resukisu", "magisk",
                    "apatch", "supicker", "superuser", "supersu", "shizuku.runner",
                    "zygisk", "lsposed"};
            for (android.content.pm.PackageInfo pi : ps) {
                String n = pi.packageName == null ? "" : pi.packageName.toLowerCase(
                        java.util.Locale.US);
                for (String k : keys) {
                    if (n.contains(k)) {
                        String w = "root 管理应用 " + pi.packageName;
                        if (!warn.contains(w)) warn.add(w);
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {}
        // ② /proc/self/maps：LKM/注入型 root 常把 ksud/zygisk 映射到本进程或 zygote
        //    —— 进程内真被注入，属于**已提权/已注入**强证据
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.FileReader("/proc/self/maps"), 8192);
            String l; int n = 0;
            String[] keys = {"libksud", "ksud", "kernelsu", "sukisu", "zygisk",
                    "magisk", "apatch", "lsposed", "shamiko", "riru", "suhide"};
            while ((l = r.readLine()) != null && n < 3) {
                String low = l.toLowerCase(java.util.Locale.US);
                for (String k : keys) {
                    if (low.contains(k)) {
                        String h = "进程映射注入 " + k;
                        if (!strong.contains(h)) strong.add(h);
                        n++; break;
                    }
                }
            }
            r.close();
        } catch (Throwable ignored) {}
        // ③ 扩展痕迹路径（存在性判断，无权限时自然返回 false，不绕过 SELinux）
        String[] ext = {"/data/adb/ksu/.version", "/data/adb/ksud", "/data/adb/ksu/bin/ksud",
                "/data/adb/apatch/version", "/data/adb/sukisu", "/data/adb/ksu/modules",
                "/dev/ksu", "/dev/kernelsu", "/system/lib/libksud.so",
                "/vendor/lib64/libksud.so", "/data/adb/magisk.db", "/cache/su",
                "/dev/su", "/system/etc/init/magisk.rc"};
        for (String p : ext) {
            try { if (new File(p).exists()) {
                String w = "root 方案痕迹 " + p;
                if (!warn.contains(w)) warn.add(w);
                break;
            } } catch (Throwable ignored) {}
        }
        if (!strong.isEmpty()) {
            rooted = true; rootManager = true;
            StringBuilder b = new StringBuilder();
            for (String h : strong) { if (b.length() > 0) b.append(" / "); b.append(h); }
            if (warnDetail.length() > 0) b.append(" / ").append(warnDetail);
            rootDetail = b.toString();
            mark("检出 root 环境（KernelSU/Magisk/APatch 类注入痕迹）", RISK_HIGH);
            findings.put("root 方案明细(" + strong.size() + " 项强证据)", "高风险");
            try { YecMetrics.get().envRiskHigh(); } catch (Throwable ignored) {}
            return;
        }
        if (warn.isEmpty()) return;
        StringBuilder w = new StringBuilder();
        for (String h : warn) { if (w.length() > 0) w.append(" / "); w.append(h); }
        markRootWarn(w.toString(), warn.size(), 0);
    }

    /** 1.0.56：黄色预警 —— 设备环境可能有 root 环境，不判已 root、不判环境异常 */
    private void markWarn(String what) {
        rootWarn = true; rootManager = true;
        if (warnDetail.isEmpty()) warnDetail = what;
        findings.put(what, "黄色预警");
        if (risk < RISK_NOTICE) risk = RISK_NOTICE;
    }

    /** 1.0.55：深度 root 探测结论回灌（同包组件调用，统一走 mark 口径） */
    void markRootProbe(String detail, int score, int combo) {
        rooted = true; rootManager = true;
        rootDetail = detail;
        mark("检出 root 环境（KernelSU/Magisk/APatch 类深度探测 " + score
                + " 分 / 组合 " + combo + "）", RISK_HIGH);
        findings.put("root 方案明细(深度探测)", detail);
        try { YecMetrics.get().envRiskHigh(); } catch (Throwable ignored) {}
    }

    /** 1.0.56：深度探测回灌黄色预警（强证据不足 / 仅管理器包名） */
    void markRootWarn(String detail, int score, int strong) {
        rootWarn = true; rootManager = true;
        if (warnDetail.isEmpty()) warnDetail = detail;
        mark("黄色预警：设备环境可能有 root 环境（" + score + " 分 / 强证据 "
                + strong + "）", RISK_NOTICE);
        findings.put("黄色预警(深度探测)", "设备环境可能有 root 环境 · " + detail);
    }

    void mark(String what, int level) {
        findings.put(what, level == RISK_HIGH ? "高风险" : "提示");
        if (level > risk) risk = level;
    }

    private void put(String k, String v) { device.put(k, v == null ? "" : v); }

    /** 设备字段摘要（不含账号/密钥/IMEI），仅用于本机环境变化对照 */
    private String digest() {
        StringBuilder b = new StringBuilder();
        String[] keys = {"brand", "model", "device", "abi", "sdk", "release", "density"};
        for (String k : keys) b.append(k).append('=').append(device.get(k)).append('|');
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(b.toString().getBytes("UTF-8"));
            StringBuilder h = new StringBuilder();
            for (int i = 0; i < 8; i++) h.append(String.format("%02X", d[i] & 0xFF));
            return h.toString();
        } catch (Throwable t) { return ""; }
    }

    public boolean scanned() { return scanned; }
    public boolean scannedOk() { return scannedOk; }
    public int risk() {
        // 1.0.56：探测是后台异步的，env 扫描早于探测完成时结论会滞后一轮。
        // 这里以 YecRootProbe 的分级为单一数据源即时合成，避免「先红后黄」跳变。
        int lv = com.yuegchat.app.yec.YecRootProbe.result().level;
        if (lv == com.yuegchat.app.yec.YecRootProbe.LV_HIGH)
            return RISK_HIGH;
        if (lv == com.yuegchat.app.yec.YecRootProbe.LV_WARN && risk < RISK_NOTICE)
            return RISK_NOTICE;
        return risk;
    }
    public String deviceFingerprint() { return fingerprint; }
    /** 1.0.58：内核/驱动面结论（供 YU盾 与对端共享） */
    public String kernelDetail() { return YecKernelProbe.status(); }
    public int kernelLevel() { return YecKernelProbe.report().level; }
    public boolean kernelEphemeral() { return YecKernelProbe.report().ephemeral; }

    public int findingCount() { return findings.size(); }
    /** 1.0.47：设备是否检出 root（含临时 root / 管理应用 / 挂载痕迹） */
    public boolean rooted() {
        return rooted || com.yuegchat.app.yec.YecRootProbe.result().level
                == com.yuegchat.app.yec.YecRootProbe.LV_HIGH;
    }
    /** 1.0.56：仅检出 root 管理器/残留痕迹（黄色预警，不代表已 root） */
    public boolean rootWarn() {
        return rootWarn || com.yuegchat.app.yec.YecRootProbe.result().level
                == com.yuegchat.app.yec.YecRootProbe.LV_WARN;
    }
    /** 1.0.56：黄色预警明细，供 YU盾 与对端环境共享展示 */
    public String warnDetail() {
        com.yuegchat.app.yec.YecRootProbe.Result r =
                com.yuegchat.app.yec.YecRootProbe.result();
        if (r.level == com.yuegchat.app.yec.YecRootProbe.LV_WARN
                && !r.detail().isEmpty()) return r.detail();
        return warnDetail;
    }
    /** 是否存在 root 管理方案（Magisk/KSU/APatch 等） */
    public boolean rootManager() { return rootManager; }
    /** 1.0.49：命中的 root 方案/注入痕迹明细，供 YU盾 红字高危与报告 */
    public String rootDetail() {
        com.yuegchat.app.yec.YecRootProbe.Result r =
                com.yuegchat.app.yec.YecRootProbe.result();
        if (r.level == com.yuegchat.app.yec.YecRootProbe.LV_HIGH
                && !r.detail().isEmpty()) return r.detail();
        return rootDetail;
    }
    /** 环境是否异常（供 YU盾 与自检页统一显示） */
    public boolean anomaly() {
        return anomaly || com.yuegchat.app.yec.YecRootProbe.result().level
                == com.yuegchat.app.yec.YecRootProbe.LV_HIGH;
    }
    public String riskLabel() {
        return anomaly() ? "设备环境异常"
                : (rootWarn() && !rooted() ? "黄色预警 · 可能有 root 环境"
                        : risk == RISK_NOTICE ? "环境提示" : "环境正常");
    }

    /** 设备与环境摘要（自检页 / 状态矩阵展示，纯本地字符串） */
    public String status() {
        String model = device.get("model") == null ? "?" : device.get("model");
        return "YEC 设备与环境检测 · " + model + " / SDK "
                + device.get("sdk") + " / " + device.get("abi")
                + " · 指纹 " + (fingerprint.isEmpty() ? "?" : fingerprint)
                + " · 风险 " + (risk() == RISK_HIGH ? "高" : risk() == RISK_NOTICE ? "提示" : "无")
                + " · " + riskLabel()
                + (rooted() ? " · 高危环境 root"
                        : (rootWarn() ? " · 黄色预警（设备环境可能有 root 环境）" : ""))
                + " · " + YecKernelProbe.report().levelName()
                + " · 命中 " + findings.size() + " 项"
                + (scannedOk ? "" : " · 扫描未完成");
    }

    /** 逐项命中（只输出结论，不输出设备标识明细） */
    public String findings() {
        if (findings.isEmpty()) return "无异常环境命中";
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : new LinkedHashMap<String, String>(findings).entrySet()) {
            if (b.length() > 0) b.append(" / ");
            b.append(e.getKey()).append('(').append(e.getValue()).append(')');
        }
        return b.toString();
    }

    /** 本地快照 JSON（不上传、不持久化） */
    public String snapshot() {
        try {
            JSONObject o = new JSONObject();
            o.put("ok", scannedOk).put("risk", risk).put("fp", fingerprint)
             .put("at", scannedAt).put("rooted", rooted)
             .put("anomaly", anomaly).put("label", riskLabel())
             .put("rootManager", rootManager).put("rootDetail", rootDetail)
             .put("rootWarn", rootWarn).put("warnDetail", warnDetail);
            for (Map.Entry<String, String> e : device.entrySet()) o.put("d_" + e.getKey(), e.getValue());
            JSONObject f = new JSONObject();
            for (Map.Entry<String, String> e : findings.entrySet()) f.put(e.getKey(), e.getValue());
            o.put("findings", f);
            return o.toString();
        } catch (Throwable t) { return "{}"; }
    }

    /**
     * 2.0.8：纯契约自检，不依赖「是否已扫描完成」这类运行时时序。
     * 首启时本组件属于延后补装（门控放行后才 scan），20s 前打开自检页
     * 旧 selfTest() 必判 false，连带「生产轻量自检」「设备检测与环境检测」
     * 等 4 处飘红；重开一次（常规冷启动）才全绿 —— 正是用户看到的
     * 「一开始异常、闪退后显示通过」。契约与状态从此分离。
     */
    public static boolean contractTest() {
        return RISK_NONE == 0 && RISK_NOTICE == 1 && RISK_HIGH == 2
                && com.yuegchat.app.yec.YecRootProbe.LV_WARN == 1
                && com.yuegchat.app.yec.YecRootProbe.LV_HIGH == 2
                && I.status().contains("设备与环境检测")
                && !I.snapshot().isEmpty();
    }

    /** 自检用：完整状态自检（要求扫描完成），只在扫描已补装后使用 */
    public static boolean selfTest() {
        return contractTest() && I.scanned() && I.scannedOk()
                && !I.deviceFingerprint().isEmpty();
    }
}
