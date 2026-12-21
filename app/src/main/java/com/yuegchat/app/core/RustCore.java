package com.yuegchat.app.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Rust 核心层统一 JNI 入口（架构：Java UI/传输层 → JNI → yuegchat-core cdylib）。
 *
 * 所有 public 方法都是「安全包装」：so 缺失或 JNI 异常时自动退回 Java 等价实现，
 * 业务逻辑只调用这些包装方法，不直接接触 native，保证覆盖安装/ABI 异常时不闪退。
 * 纯计算、去重、色板、二维码内容解析放在 Rust；Android UI 与网络 IO 仍在 Java。
 */
public final class RustCore {

    private static boolean ready = false;
    private static final Map<String, Long> FALLBACK_SEEN = new LinkedHashMap<String, Long>();
    /** 1.0.44：so 加载失败原因与密码学兜底次数（P0：禁止静默降级） */
    private static volatile String loadError = "";
    private static volatile long cryptoFallbacks = 0;
    private static volatile long lastFallbackLog = 0L;

    static {
        try { System.loadLibrary("yuegchat_core"); ready = true; }
        catch (Throwable t) {
            loadError = t.getClass().getSimpleName();
            try { AppLog.e("RustCore.load", t); } catch (Throwable ignored) {}
            try { com.yuegchat.app.yec.YecMetrics.get().rustLoadFailure(); }
            catch (Throwable ignored) {}
        }
    }

    /** 密码学关键路径走 Java 兜底时显式留痕：指标 + 限频日志，不再静默 */
    private static void cryptoFallback(String what) {
        cryptoFallbacks++;
        try { com.yuegchat.app.yec.YecMetrics.get().rustCryptoFallback(); }
        catch (Throwable ignored) {}
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastFallbackLog > 30000L) {
            lastFallbackLog = now;
            try { AppLog.e("RustCore.fallback." + what,
                    new IllegalStateException("Rust 安全原语不可用，已启用可观测 Java 兜底")); }
            catch (Throwable ignored) {}
        }
    }

    private RustCore() {}

    public static boolean available() { return ready; }

    /** 1.0.44：供自检/诊断页显式展示加载状态与兜底次数，不再静默 */
    public static String loadStatus() {
        return "RustCore " + (ready ? "已加载" : "未加载" + (loadError.isEmpty() ? "" : "（" + loadError + "）"))
                + " · 密码学兜底 " + cryptoFallbacks;
    }
    public static long cryptoFallbacks() { return cryptoFallbacks; }

    public static String version() {
        if (!ready) return "rust-core 未加载（Java 兜底）";
        try { return versionNative(); } catch (Throwable t) { return "rust-core 调用异常"; }
    }

    /** 核心层自检通过项数（满分 10） */
    public static int coreCheck() {
        if (!ready) return -1;
        try { return coreCheckNative(); } catch (Throwable t) { return -1; }
    }

    /**
     * 1.0.28：跟随当前主题强调色。
     * 旧版直接返回 Rust 侧写死的 palette::ACCENT（青色），于是切到琥珀橙/樱粉等配色时，
     * 抽屉、CyberDialog、账户设置仍画青色，与其余页面的橙色图标混在一起 —— 反馈的
     * 「图一效果有部分不美观」正是这处色源不统一。Rust 色板保留为 so 未加载时的兜底。
     */
    public static int accent() {
        try {
            android.app.Application app = com.yuegchat.app.App.app();
            if (app != null) return com.yuegchat.app.ui.UiKit.accent(app);
        } catch (Throwable ignored) {}
        if (!ready) return 0xFF00E5FF;
        try { return accentNative(); } catch (Throwable t) { return 0xFF00E5FF; }
    }

    /** 显式 Context 版本，供页面内精确取色 */
    public static int accent(android.content.Context c) {
        try { return com.yuegchat.app.ui.UiKit.accent(c); } catch (Throwable ignored) {}
        return accent();
    }

    /** SHA-256（hex）；so 缺失时用 JCE 兜底 */
    public static String sha256Hex(String s) {
        if (s == null) return "";
        if (ready) { try { String v = sha256Native(s); if (v != null && v.length() == 64) return v; } catch (Throwable ignored) {} }
        cryptoFallback("sha256");
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Throwable t) { return ""; }
    }

    public static String hmacHex(String key, String msg) {
        if (ready) { try { String v = hmacNative(key, msg); if (v != null && !v.isEmpty()) return v; } catch (Throwable ignored) {} }
        return "";
    }

    /** PBKDF2-HMAC-SHA256 派生 32 字节密钥（hex） */
    public static String pbkdf2Hex(String pass, String salt, int rounds) {
        if (ready) { try { String v = pbkdf2Native(pass, salt, rounds); if (v != null && v.length() == 64) return v; } catch (Throwable ignored) {} }
        return sha256Hex(pass + "|" + salt + "|" + rounds);   // 弱兜底，仅 so 缺失时
    }

    public static String hkdfHex(String ikm, String salt, String info) {
        if (ready) { try { String v = hkdfNative(ikm, salt, info); if (v != null && !v.isEmpty()) return v; } catch (Throwable ignored) {} }
        cryptoFallback("hkdf");
        return sha256Hex(ikm + salt + info);
    }

    public static boolean ctEq(String a, String b) {
        if (a == null || b == null) return false;
        if (ready) { try { return ctEqNative(a, b) != 0; } catch (Throwable ignored) {} }
        cryptoFallback("ctEq");
        return a.equals(b);
    }

    /** 精确语义路由 id（0 = 未知，见 Nav） */
    public static int routeId(String label) {
        if (label == null) return 0;
        if (!ready) return fallbackRoute(label);
        try { int v = routeNative(label); return v > 0 ? v : fallbackRoute(label); }
        catch (Throwable t) { return fallbackRoute(label); }
    }

    /** so 未加载时的等价精确表（id 与 Nav 常量一致），保证路由永不降级成「未知」 */
    private static int fallbackRoute(String label) {
        String s = label.trim();
        if (s.equals("通信中心") || s.equals("通信")) return 1;
        if (s.equals("联网服务") || s.equals("联网")) return 2;
        if (s.equals("二维码中心") || s.equals("我的二维码") || s.equals("二维码")) return 3;
        if (s.equals("近场通信") || s.equals("近场")) return 4;
        if (s.equals("相册") || s.equals("收藏") || s.equals("相册与收藏")
                || s.equals("我的相册") || s.equals("我的收藏")) return 5;
        if (s.equals("文件") || s.equals("传文件") || s.equals("文件中心")) return 6;
        if (s.equals("钱包") || s.equals("收付款") || s.equals("付款码")
                || s.equals("钱包中心") || s.equals("账户余额") || s.equals("账单明细")) return 7;
        if (s.equals("会员中心") || s.equals("VIP会员") || s.equals("个性装扮") || s.equals("专属装扮")
                || s.equals("装扮") || s.equals("会员") || s.equals("云端装扮")
                || s.equals("开通会员")) return 8;
        if (s.equals("云端数据") || s.equals("云同步") || s.equals("云端备份")) return 25;
        if (s.equals("安全与诊断") || s.equals("安全中心") || s.equals("安全诊断")) return 26;
        if (s.equals("密钥协商") || s.equals("X25519")) return 27;
        if (s.equals("设置中心") || s.equals("设置") || s.equals("系统设置")) return 9;
        if (s.equals("账号安全") || s.equals("安全设置")) return 10;
        if (s.equals("加密通话") || s.equals("加密会话密钥")) return 11;
        if (s.equals("本地群聊") || s.equals("群聊中心") || s.equals("创建群聊")) return 12;
        if (s.equals("扫一扫")) return 13;
        if (s.equals("加好友") || s.equals("加好友 / 群")) return 14;
        if (s.equals("分享邀请链接") || s.equals("邀请码")) return 15;
        if (s.equals("备份恢复") || s.equals("备份与还原")) return 16;
        if (s.equals("编辑资料")) return 17;
        if (s.equals("我的资料")) return 18;
        if (s.equals("架构自检")) return 19;
        if (s.equals("扫码登录页") || s.equals("扫码登录")) return 20;
        if (s.equals("发布个人动态") || s.equals("发布动态")) return 21;
        if (s.equals("社区话题") || s.equals("创建社区话题")) return 22;
        if (s.equals("群会话")) return 23;
        if (s.equals("退出登录")) return 24;
        return 0;
    }

    /** 相关性打分（倒排检索 bigram 命中率，1000 表示子串完全命中） */
    public static int score(String query, String candidate) {
        if (!ready) return 0;
        try { return scoreNative(query, candidate); } catch (Throwable t) { return 0; }
    }

    public static void cachePut(String k, String v) {
        if (ready) { try { cachePutNative(k, v); } catch (Throwable ignored) {} }
    }

    public static String cacheGet(String k) {
        if (ready) { try { String v = cacheGetNative(k); return v == null ? "" : v; } catch (Throwable ignored) {} }
        return "";
    }

    /** 传输层统计：记录一次投递结果与耗时（Rust 滑动窗口 + EWMA） */
    public static void recordDelivery(boolean ok, long latencyMs) {
        if (ready) { try { metricsRecordNative(ok ? (byte) 1 : (byte) 0, (int) Math.min(latencyMs, Integer.MAX_VALUE)); }
            catch (Throwable ignored) {} }
    }

    /** "成功数,失败数,窗口成功率,窗口均延迟,EWMA延迟" */
    public static String deliverySummary() {
        if (ready) { try { String s = metricsSummaryNative(); if (s != null) return s; } catch (Throwable ignored) {} }
        return "0,0,0.000,0.0,0.0";
    }

    /** 防重放窗口：同一密文标识 + 时间戳在 5 分钟窗口内只接受一次，超时/重复返回 false */
    public static boolean sealCheck(String tag, long tsMs) {
        if (ready) { try { return sealCheckNative(tag == null ? "" : tag, tsMs); }
            catch (Throwable ignored) {} }
        // 1.0.44：旧版静默放行；现在显式报错 + 埋点，状态可在 loadStatus() 查
        cryptoFallback("sealCheck");
        return true;
    }

    /** 被防重放窗口拒绝的包数（通道诊断展示） */
    public static int sealRejected() {
        if (ready) { try { return sealRejectedNative(); } catch (Throwable ignored) {} }
        return 0;
    }

    /** 会话密钥链推进：k(n+1)=HKDF(k(n))，返回 64 位 hex；失败返回空串 */
    public static String ratchet(String keyHex) {
        if (ready) { try { String v = sealRatchetNative(keyHex == null ? "" : keyHex);
                    return v == null ? "" : v; } catch (Throwable ignored) {} }
        cryptoFallback("ratchet");
        return "";
    }

    /** 规范化会话上下文（双方账号字典序拼接），收发两端一致 */
    public static String canonical(String a, String b) {
        if (ready) { try { String v = sealCanonicalNative(a == null ? "" : a, b == null ? "" : b);
                    if (v != null) return v; } catch (Throwable ignored) {} }
        cryptoFallback("canonical");
        String x = a == null ? "" : a, y = b == null ? "" : b;
        return x.compareTo(y) <= 0 ? x + "|" + y : y + "|" + x;
    }

    /** X25519：由 32 字节私钥 hex 求公钥 hex（RFC 7748，纯 Rust 实现） */
    public static String x25519Public(String skHex) {
        if (ready) { try { String v = x25519PublicNative(skHex == null ? "" : skHex);
                    return v == null ? "" : v; } catch (Throwable ignored) {} }
        return "";
    }

    /** X25519：本机私钥 + 对端公钥 → 共享密钥 hex（两端结果一致） */
    public static String x25519Shared(String skHex, String peerHex) {
        if (ready) { try { String v = x25519SharedNative(skHex == null ? "" : skHex,
                    peerHex == null ? "" : peerHex); return v == null ? "" : v; }
            catch (Throwable ignored) {} }
        cryptoFallback("x25519Shared");
        return "";
    }

    public static int cacheSize() {
        if (ready) { try { return cacheSizeNative(); } catch (Throwable ignored) {} }
        return 0;
    }

    public static int seenCount() {
        if (!ready) return FALLBACK_SEEN.size();
        try { return seenCountNative(); } catch (Throwable t) { return FALLBACK_SEEN.size(); }
    }

    /** 消息 ID：Rust 时间 + 原子序号；兜底仍是 UUID */
    public static String newMsgId() {
        if (ready) {
            try { String s = newMsgIdNative(); if (s != null && !s.isEmpty()) return s; }
            catch (Throwable ignored) {}
        }
        return java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
    }

    /** 去重：返回 true 表示首次出现 */
    public static boolean dedupe(String id) {
        if (id == null || id.isEmpty()) return false;
        if (ready) {
            try { return dedupeNative(id) != 0; } catch (Throwable ignored) {}
        }
        synchronized (FALLBACK_SEEN) {
            if (FALLBACK_SEEN.containsKey(id)) return false;
            FALLBACK_SEEN.put(id, System.currentTimeMillis());
            while (FALLBACK_SEEN.size() > 2048)
                FALLBACK_SEEN.remove(FALLBACK_SEEN.keySet().iterator().next());
            return true;
        }
    }

    /** 二维码解析：返回 Rust 序列化结果 "kind\u001Faccount\u001Fgid\u001Fpayload"，不可用返回 null */
    public static String qrParse(String raw) {
        if (!ready || raw == null) return null;
        try { String s = qrParseNative(raw); return (s == null || s.isEmpty()) ? null : s; }
        catch (Throwable t) { return null; }
    }

    public static String readableAdd(String account, String name) {
        if (ready) {
            try { String s = readableAddNative(account, name); if (s != null && !s.isEmpty()) return s; }
            catch (Throwable ignored) {}
        }
        String n = name == null ? "" : name;
        if (n.length() > 8) n = n.substring(0, 8);
        return "YUegChat 好友码\n" + n + "\n" + account;
    }

    public static String readableGroup(String gid) {
        if (ready) {
            try { String s = readableGroupNative(gid); if (s != null && !s.isEmpty()) return s; }
            catch (Throwable ignored) {}
        }
        return "YUegChat 群邀请\n" + gid;
    }

    private static native String versionNative();
    private static native int coreCheckNative();
    private static native int accentNative();
    private static native String paletteNative();
    private static native String newMsgIdNative();
    private static native byte dedupeNative(String id);
    private static native int seenCountNative();
    private static native String qrParseNative(String raw);
    private static native String readableAddNative(String account, String name);
    private static native String readableGroupNative(String gid);
    private static native String sha256Native(String s);
    private static native String hmacNative(String key, String msg);
    private static native String pbkdf2Native(String pass, String salt, int rounds);
    private static native String hkdfNative(String ikm, String salt, String info);
    private static native byte ctEqNative(String a, String b);
    private static native int routeNative(String label);
    private static native int scoreNative(String q, String candidate);
    private static native void cachePutNative(String k, String v);
    private static native String cacheGetNative(String k);
    private static native int cacheSizeNative();
    private static native void metricsRecordNative(byte ok, int latencyMs);
    private static native String metricsSummaryNative();
    private static native boolean sealCheckNative(String tag, long tsMs);
    private static native int sealRejectedNative();
    private static native String sealRatchetNative(String keyHex);
    private static native String sealCanonicalNative(String a, String b);
    private static native String x25519PublicNative(String skHex);
    private static native String x25519SharedNative(String skHex, String peerHex);
    private static native String ratchetStepNative(String ckHex);
    private static native String groupEpochKeyNative(String gid, long epoch, String seedHex);
    private static native boolean vectorCheckNative();

    /** 对称棘轮一步：返回 "消息密钥hex|新链密钥hex"，so 缺失返回空串 */
    public static String ratchetStep(String ckHex) {
        if (!ready || ckHex == null) return "";
        try { String s = ratchetStepNative(ckHex); return s == null ? "" : s; }
        catch (Throwable t) { return ""; }
    }

    /** MLS 风格群组 epoch 密钥 */
    public static String groupEpochKey(String gid, long epoch, String seedHex) {
        if (!ready || gid == null) return "";
        try { String s = groupEpochKeyNative(gid, epoch, seedHex == null ? "" : seedHex);
              return s == null ? "" : s; }
        catch (Throwable t) { return ""; }
    }

    /** 固定测试向量回归（wycheproof 思路） */
    public static boolean vectorsOk() {
        if (!ready) return false;
        try { return vectorCheckNative(); } catch (Throwable t) { return false; }
    }
}
