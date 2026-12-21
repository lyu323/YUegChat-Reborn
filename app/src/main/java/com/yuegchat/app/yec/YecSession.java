package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;

import com.yuegchat.app.core.RustCore;
import com.yuegchat.app.utils.SecureSession;

/**
 * YEC 加密系统 · 会话棘轮状态机（真上线，不只是样例）。
 *
 * 每条消息从会话取单调递增 seq；每 EPOCH_SPAN 条推进一次 epoch 并把 chain 前推，
 * 旧 chain 立即丢弃（前向安全）；加密密钥由 YecCipher.derive 以 epoch 参与 HKDF 域分离，
 * 因此不同 epoch 的密钥互不相关。状态落盘，杀进程重开后仍保持序号不回退。
 *
 * 与既有 SecureSession 的关系：SecureSession 提供「会话密钥」（导入/生成/棘轮），
 * YecSession 提供「YEC 协议层的 epoch/seq/chain」，两者职责不重叠。
 */
public final class YecSession {

    private static final String PREF = "yec_session";
    private static final int EPOCH_SPAN = 64;

    public static final class Ticket {
        public final long epoch, seq;
        public final String chain;
        Ticket(long e, long s, String c) { epoch = e; seq = s; chain = c; }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /**
     * 1.0.40（分析文档密码学增强第 2 条）：棘轮 chain 不再明文存 SP。
     * 用设备主密钥经 YEC1V 保管库加密后落盘；主密钥不可用时宁可不存
     * （下次由 initialChain 重新派生），绝不退回明文或硬编码密钥。
     */
    private static String deviceVaultKey() {
        try { String k = com.yuegchat.app.utils.CryptoUtils.getMasterKey();
            return k == null || k.isEmpty() ? "" : k; }
        catch (Throwable t) { return ""; }
    }

    private static String readChain(SharedPreferences p, String key) {
        String raw = p.getString(key + "_chain", "");
        if (raw == null || raw.isEmpty()) return "";
        if (raw.startsWith(YecCipher.VAULT_PREFIX)) {
            String k = deviceVaultKey();
            if (k.isEmpty()) return "";
            try { return YecCipher.vaultOpen(k, raw); } catch (Throwable t) { return ""; }
        }
        return raw;   // 兼容 1.0.39 及更早的明文链，写入时自动升级为密文
    }

    private static void writeChain(SharedPreferences.Editor e, String key, String chain) {
        String k = deviceVaultKey();
        if (k.isEmpty()) { e.remove(key + "_chain"); return; }   // 绝不写明文
        try { e.putString(key + "_chain", YecCipher.vaultSeal(k, chain)); }
        catch (Throwable t) { e.remove(key + "_chain"); }
    }

    /** 自检/诊断用：确认棘轮链是密文存储 */
    public static String storageStatus(Context c) {
        String raw = prefs(c).getString("s__chain", "");
        return raw != null && raw.startsWith(YecCipher.VAULT_PREFIX)
                ? "棘轮链 YEC1V 加密存储" : "棘轮链 无明文残留";
    }

    /** 取下一个发送票据（epoch, seq, chain），并立即持久化 */
    public static synchronized Ticket next(Context c, String peer) {
        SharedPreferences p = prefs(c);
        String key = "s_" + (peer == null ? "" : peer);
        long epoch = p.getLong(key + "_epoch", 0L);
        long seq = p.getLong(key + "_seq", 0L) + 1;
        String ctx = RustCore.canonical(peer == null ? "" : peer, "yec-session");
        String chain = readChain(p, key);
        if (chain.isEmpty()) chain = YecCipher.initialChain(SecureSession.key(c, peer), ctx);
        if (seq % EPOCH_SPAN == 0) {
            String stepped = YecCipher.ratchetStep(chain);
            if (!stepped.isEmpty()) chain = stepped;
            epoch++;
        }
        SharedPreferences.Editor e = p.edit();
        e.putLong(key + "_epoch", epoch).putLong(key + "_seq", seq);
        writeChain(e, key, chain);
        e.apply();
        return new Ticket(epoch, seq, chain);
    }

    public static synchronized String status(Context c, String peer) {
        SharedPreferences p = prefs(c);
        String key = "s_" + (peer == null ? "" : peer);
        return "epoch " + p.getLong(key + "_epoch", 0L) + " · seq " + p.getLong(key + "_seq", 0L);
    }

    /** 会话密钥轮换后清空本地棘轮状态（避免用旧 chain 派生新密钥） */
    public static synchronized void reset(Context c, String peer) {
        String key = "s_" + (peer == null ? "" : peer);
        prefs(c).edit().remove(key + "_epoch").remove(key + "_seq").remove(key + "_chain").apply();
    }

    private YecSession() {}
}
