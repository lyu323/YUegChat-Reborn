package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;

import com.yuegchat.app.core.RustCore;

/**
 * YEC 1.0.36 · 加密系统高阶门面。
 *
 * 在 YecCipher（协议层）之上补齐三块「此前只有概念、没有统一入口」的能力：
 *  1) 身份域 identity：设备账号与主密钥的绑定指纹、身份信封（YEC1I:）
 *  2) 近场域 near：发现/发送报文的认证信封（YEC1N:），账号绑定 + 30 秒窗口
 *  3) IM 域 im：跨通道消息统一信封与会话密钥轮换
 *
 * 所有信封共用 YEC1 头部格式与 HKDF 域分离，只是 purpose 不同：
 * 同一根密钥在 msg / vault / pay / voip / identity / near / im / arch 下派生出
 * 完全无关的密钥，任何跨用途重放、密钥复用、改头部字段都过不了 GCM 认证。
 */
public final class YecCrypto {

    public static final String PURPOSE_IDENTITY = "identity", PURPOSE_NEAR = "near",
            PURPOSE_IM = "im", PURPOSE_ARCH = "arch";

    private static final long NEAR_WINDOW_MS = YecConstants.NEAR_WINDOW_MS;
    /** 1.0.40：近场接收侧序号水位改为持久化（分析文档高优先级第 3 条）。
     *  旧版只在内存且上限 256，进程重启后可重放同一近场报文冒充在线。 */
    private static final java.util.Map<String, Long> NEAR_SEQ =
            java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, Long>(64, 0.75f, true) {
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Long> e) {
                    return size() > YecConstants.SEQ_CACHE_MAX;
                }
            });
    /** 1.0.42：identity 域接收水位（单 key，与发送侧 owner 一致） */
    private static final java.util.Map<String, Long> IDENT_SEQ =
            java.util.Collections.synchronizedMap(new java.util.HashMap<String, Long>());
    private static volatile SharedPreferences nearPrefs;
    private static volatile long nearAccepted = 0, nearRejected = 0, identityAccepted = 0;

    private YecCrypto() {}

    /** 由 YecRuntime 安装时调用：恢复持久化的近场序号水位与发送序号 */
    public static void init(Context c) {
        if (c == null) return;
        try {
            SharedPreferences p = c.getApplicationContext().getSharedPreferences(
                    YecConstants.NEAR_SEQ_PREF, Context.MODE_PRIVATE);
            synchronized (NEAR_SEQ) {
                nearPrefs = p;
                NEAR_SEQ.clear();
                for (java.util.Map.Entry<String, ?> e : p.getAll().entrySet()) {
                    if (e.getValue() instanceof Long && e.getKey().startsWith("near|"))
                        NEAR_SEQ.put(e.getKey().substring(5), (Long) e.getValue());
                }
            }
            synchronized (SEQ) {
                for (java.util.Map.Entry<String, ?> e : p.getAll().entrySet()) {
                    if (e.getValue() instanceof Long && e.getKey().startsWith("send|"))
                        SEQ.put(e.getKey().substring(5),
                                new java.util.concurrent.atomic.AtomicLong((Long) e.getValue()));
                    if (e.getValue() instanceof Long && e.getKey().equals("ids|identity"))
                        IDENT_SEQ.put("identity", (Long) e.getValue());
                }
            }
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecCrypto.init", t); } catch (Throwable ignored) {}
        }
    }

    private static void persistSeq(String prefix, String owner, long seq) {
        SharedPreferences p = nearPrefs;
        if (p == null) return;
        try { p.edit().putLong(prefix + "|" + owner, seq).apply(); }
        catch (Throwable t) { try { com.yuegchat.app.core.AppLog.e("YecCrypto.persistSeq", t); }
            catch (Throwable ignored) {} }
    }

    /** 供自检与诊断：确认近场防重放已落盘 */
    public static String nearSeqStatus() {
        return "YEC 近场序号 · 持久化" + (nearPrefs == null ? "未启用" : "已启用")
                + " · 会话 " + NEAR_SEQ.size() + " / 发送域 " + SEQ.size()
                + " / 身份水位 " + (IDENT_SEQ.isEmpty() ? 0 : 1);
    }

    /** 设备账号指纹：两台设备互报账号时用于确认身份，不暴露主密钥 */
    public static String accountFingerprint(String masterKey, String account) {
        return YecCipher.accountFingerprint(masterKey, account);
    }

    /**
     * 身份信封：把「账号 + 展示名 + 通道能力」封进 YEC1I，AAD 与 purpose 都绑定 identity。
     * 近场/联网互报身份时用它，避免明文 id 被任意伪造。
     */
    public static String identitySeal(String masterKey, String account, String payload)
            throws YecCipher.YecException {
        String body = account + "|" + (payload == null ? "" : payload);
        String raw = YecCipher.sealWithPurpose(masterKey, "device", "identity", 0,
                nextSeq("identity"), 0, body, PURPOSE_IDENTITY);
        return YecCipher.IDENTITY_PREFIX + raw.substring(YecCipher.PREFIX.length());
    }

    /** 解身份信封：校验账号一致、时间窗、防重放，失败一律抛异常 */
    public static String identityOpen(String masterKey, String account, String raw)
            throws YecCipher.YecException {
        if (raw == null || !raw.startsWith(YecCipher.IDENTITY_PREFIX))
            throw new YecCipher.YecException("非 YEC1I 身份信封");
        YecCipher.Open o = YecCipher.openWithPurpose(
                YecCipher.PREFIX + raw.substring(YecCipher.IDENTITY_PREFIX.length()),
                masterKey, "identity", "device", PURPOSE_IDENTITY);
        long now = System.currentTimeMillis();
        if (Math.abs(now - o.ts) > YecCipher.replayWindowMs())
            throw new YecCipher.YecException("身份信封超出有效窗口");
        int i = o.plain.indexOf('|');
        String acc = i < 0 ? "" : o.plain.substring(0, i);
        if (account != null && !account.equals(acc))
            throw new YecCipher.YecException("身份信封账号不匹配");
        // 1.0.42：接收侧身份信封序号水位持久化。
        // 旧版只校验时间窗，同一封身份信封在窗口内可无限重放；near 域已有
        // 持久水位，identity 域补齐同一口径（与发送侧 nextSeq("identity") 对齐）。
        synchronized (NEAR_SEQ) {
            Long last = IDENT_SEQ.get("identity");
            if (last != null && o.seq <= last)
                throw new YecCipher.YecException("身份信封序号重放");
            IDENT_SEQ.clear();
            IDENT_SEQ.put("identity", o.seq);
            persistSeq("ids", "identity", o.seq);
        }
        identityAccepted++;
        return i < 0 ? "" : o.plain.substring(i + 1);
    }

    /**
     * 1.0.43：媒体分块一致性标签（media 用途域）。
     * 密钥由双方共知的 SHA-256 指纹经 YEC HKDF 域分离派生，绑定 chunk 序号与指纹：
     * 乱序、重复、截断、拼接、串行注入都会在接收侧被拒。
     * 边界：这是分块完整性/顺序校验，不是端到端身份认证（现有传输层无会话密钥），
     * 最终仍以整文件 SHA-256 与结构化消息体里的指纹比对为准。
     */
    public static String chunkMac(String sha, long seq, byte[] chunk) {
        if (sha == null || sha.length() < 16 || chunk == null) return "";
        try {
            byte[] key = YecCipher.derive(sha, sha.getBytes("UTF-8"),
                    YecConstants.PURPOSE_MEDIA, seq, "chunk");
            javax.crypto.Mac m = javax.crypto.Mac.getInstance("HmacSHA256");
            m.init(new javax.crypto.spec.SecretKeySpec(key, "HmacSHA256"));
            return hex(m.doFinal(chunk));
        } catch (Throwable t) { return ""; }
    }

    public static boolean verifyChunkMac(String sha, long seq, byte[] chunk, String mac) {
        if (mac == null || mac.isEmpty()) return false;
        String want = chunkMac(sha, seq, chunk);
        return !want.isEmpty() && want.equalsIgnoreCase(mac);
    }

    /** 自检用：MAC 域分离、序号绑定、篡改拒绝 */
    public static boolean chunkMacSelfTest() {
        try {
            String sha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
            byte[] d = "yec-chunk-data".getBytes("UTF-8");
            String a = chunkMac(sha, 0L, d), b = chunkMac(sha, 1L, d);
            byte[] tampered = d.clone(); tampered[0] ^= 1;
            return !a.isEmpty() && !a.equals(b)
                    && verifyChunkMac(sha, 0L, d, a)
                    && !verifyChunkMac(sha, 1L, d, a)
                    && !verifyChunkMac(sha, 0L, tampered, a)
                    && !verifyChunkMac(sha, 0L, d, "deadbeef");
        } catch (Throwable t) { return false; }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 0xFF));
        return s.toString();
    }

    /** 近场认证报文：账号绑定 + 30 秒窗口 + 单调序号，防止旧报文被回放冒充在线 */
    public static String nearSeal(String masterKey, String account, String text)
            throws YecCipher.YecException {
        String body = account + "|" + (text == null ? "" : text);
        String raw = YecCipher.sealWithPurpose(masterKey, account, "near", 0,
                nextSeq(account), 0, body, PURPOSE_NEAR);
        return YecCipher.NEAR_PREFIX + raw.substring(YecCipher.PREFIX.length());
    }

    /** 带显式账号的近场解封（推荐：JSON 里的 acc 与信封账号双重校验） */
    public static String[] nearOpen(String masterKey, String account, String raw) {
        if (raw == null || !raw.startsWith(YecCipher.NEAR_PREFIX)) return null;
        try {
            String inner = YecCipher.PREFIX + raw.substring(YecCipher.NEAR_PREFIX.length());
            YecCipher.Open o = YecCipher.openWithPurpose(inner, masterKey, account, "near", PURPOSE_NEAR);
            long now = System.currentTimeMillis();
            if (Math.abs(now - o.ts) > NEAR_WINDOW_MS) return null;
            synchronized (NEAR_SEQ) {
                Long last = NEAR_SEQ.get(account);
                if (last != null && o.seq <= last) return null;
                NEAR_SEQ.put(account, o.seq);
                persistSeq("near", account, o.seq);
            }
            int i = o.plain.indexOf('|');
            if (i < 0 || !account.equals(o.plain.substring(0, i))) return null;
            nearAccepted++;
            return new String[]{account, o.plain.substring(i + 1)};
        } catch (Throwable t) { nearRejected++; return null; }
    }

    /** IM 统一信封：跨局域网/蓝牙/联网通道复用同一密文格式（purpose=im） */
    public static String imSeal(String sessionKey, String from, String to, long epoch,
                                long seq, String text) throws YecCipher.YecException {
        return YecCipher.sealWithPurpose(sessionKey, from, to, epoch, seq, 0, text, PURPOSE_IM);
    }

    public static YecCipher.Open imOpen(String sessionKey, String from, String to, String raw)
            throws YecCipher.YecException {
        return YecCipher.openWithPurpose(raw, sessionKey, to, from, PURPOSE_IM);
    }

    /** 会话密钥轮换：旧链单向推进，旧密钥无法推出新链（前向保密） */
    public static String rotate(String chainHex) { return YecCipher.ratchetStep(chainHex); }

    public static String initialChain(String secret, String ctx) {
        return YecCipher.initialChain(secret, ctx);
    }

    private static long nextSeq(String owner) {
        java.util.concurrent.atomic.AtomicLong a;
        synchronized (SEQ) {
            a = SEQ.get(owner);
            if (a == null) {
                a = new java.util.concurrent.atomic.AtomicLong(
                        System.currentTimeMillis() / 1000L & 0x7FFFFFFFL);
                SEQ.put(owner, a);
            }
        }
        long v = a.incrementAndGet();
        persistSeq("send", owner, v);
        return v;
    }

    private static final java.util.Map<String, java.util.concurrent.atomic.AtomicLong> SEQ =
            java.util.Collections.synchronizedMap(
                    new java.util.HashMap<String, java.util.concurrent.atomic.AtomicLong>());

    public static String metrics() {
        return "YEC 加密门面 · 身份 " + identityAccepted + " · 近场认证 " + nearAccepted
                + " / 拒绝 " + nearRejected + " · 域 "
                + "msg/ratchet/vault/pay/voip/meta/identity/near/im/arch";
    }
}
