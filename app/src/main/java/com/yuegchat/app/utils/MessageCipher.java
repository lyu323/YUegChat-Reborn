package com.yuegchat.app.utils;

import android.util.Base64;

import com.yuegchat.app.core.RustCore;

import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * SECURE3 端到端认证加密（1.0.22）：在 AES-256-GCM 上补齐上下文绑定与防重放。
 *
 * 旧 SECURE2 只做 GCM 认证，密文可被「原样重放」或改掉收发双方标识；
 * SECURE3 把规范化会话标识（双方账号字典序）与时间戳放进 GCM 的 AAD，
 * 任一字段被改动即 AEADBadTagException；再由 Rust 核心的 256 槽滑动窗口
 * 在 5 分钟时间窗内对「会话|时间戳|密文摘要」去重，重放包直接拒绝。
 *
 * 包格式：SECURE3: + Base64(版本1B | salt16B | iv12B | ts8B | 密文+tag)
 * 密钥每条消息独立派生：HKDF(会话密钥, salt, "yuegchat/seal/v3")
 * 与 SECURE2 / SECURE1 / YG2 明文历史完全兼容，旧消息照常可读。
 */
public final class MessageCipher {

    public static final String PREFIX = "SECURE3:";
    private static final String AES_GCM = "AES/GCM/NoPadding";
    private static final String AAD_TAG = "YUegChat/1.0.22/SEAL|";
    private static final String INFO = "yuegchat/seal/v3";
    private static final int SALT = 16, IV = 12, TAG_BITS = 128;
    private static final long WINDOW_MS = 300000L;
    private static final byte VERSION = 3;

    private MessageCipher() {}

    /** 方向无关的规范化会话上下文：收发两端构造出相同 AAD */
    public static String canonical(String a, String b) { return RustCore.canonical(a, b); }

    /** 1.0.34：YEC/1 自研信封（epoch 棘轮 + 头部 AAD 认证 + 四道防重放） */
    public static final String YEC_PREFIX = com.yuegchat.app.yec.YecCipher.PREFIX;

    public static String sealYec(String plain, String sessionKey, String from, String to,
                                 long epoch, long seq) throws Exception {
        return com.yuegchat.app.yec.YecCipher.seal(sessionKey, from, to, epoch, seq, 0, plain);
    }

    public static String openYec(String cipher, String sessionKey, String from, String to) throws Exception {
        return com.yuegchat.app.yec.YecCipher.open(cipher, sessionKey, from, to).plain;
    }

    private static byte[] aad(String from, String to, long ts) {
        try { return (AAD_TAG + canonical(from, to) + "|" + ts).getBytes("UTF-8"); }
        catch (Throwable t) { return (AAD_TAG + "|" + ts).getBytes(); }
    }

    /** 加密并封装；异常上抛由调用方决定降级策略，绝不静默发明文 */
    public static String seal(String plain, String sessionKey, String from, String to) throws Exception {
        if (plain == null) plain = "";
        if (sessionKey == null || sessionKey.isEmpty()) throw new Exception("会话密钥未导入");
        long ts = System.currentTimeMillis();
        SecureRandom rnd = new SecureRandom();
        byte[] salt = new byte[SALT]; rnd.nextBytes(salt);
        byte[] iv = new byte[IV]; rnd.nextBytes(iv);
        Cipher c = Cipher.getInstance(AES_GCM);
        c.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(CryptoUtils.deriveKey(sessionKey, salt, INFO), "AES"),
                new GCMParameterSpec(TAG_BITS, iv));
        c.updateAAD(aad(from, to, ts));
        byte[] ct = c.doFinal(plain.getBytes("UTF-8"));
        byte[] out = new byte[1 + SALT + IV + 8 + ct.length];
        out[0] = VERSION;
        System.arraycopy(salt, 0, out, 1, SALT);
        System.arraycopy(iv, 0, out, 1 + SALT, IV);
        for (int i = 0; i < 8; i++) out[1 + SALT + IV + i] = (byte) (ts >>> (56 - 8 * i));
        System.arraycopy(ct, 0, out, 1 + SALT + IV + 8, ct.length);
        return PREFIX + Base64.encodeToString(out, Base64.NO_WRAP);
    }

    /**
     * 解封：版本/长度/时间窗/Rust 防重放/AAD 认证五道校验。
     * @param from 发送方账号，@param to 接收方账号（顺序无关）
     */
    public static String open(String cipher, String sessionKey, String from, String to) throws Exception {
        if (cipher == null || !cipher.startsWith(PREFIX)) throw new Exception("非 SECURE3 密文");
        byte[] all = Base64.decode(cipher.substring(PREFIX.length()), Base64.NO_WRAP);
        if (all.length < 1 + SALT + IV + 8 + 16) throw new Exception("密文过短");
        if (all[0] != VERSION) throw new Exception("未知密文版本");
        byte[] salt = new byte[SALT], iv = new byte[IV];
        System.arraycopy(all, 1, salt, 0, SALT);
        System.arraycopy(all, 1 + SALT, iv, 0, IV);
        long ts = 0;
        for (int i = 0; i < 8; i++) ts = (ts << 8) | (all[1 + SALT + IV + i] & 0xFFL);
        long now = System.currentTimeMillis();
        if (Math.abs(now - ts) > WINDOW_MS) throw new Exception("密文超出 5 分钟有效窗口");

        int n = all.length - (1 + SALT + IV + 8);
        byte[] ct = new byte[n];
        System.arraycopy(all, 1 + SALT + IV + 8, ct, 0, n);
        // 防重放：规范化会话 + 时间戳 + 密文前 16 字节摘要
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(16, n); i++) sb.append(String.format("%02x", ct[i]));
        String tag = canonical(from, to) + "|" + ts + "|" + sb;
        if (!RustCore.sealCheck(tag, ts)) throw new Exception("重放消息已拦截");

        Cipher c = Cipher.getInstance(AES_GCM);
        c.init(Cipher.DECRYPT_MODE,
                new SecretKeySpec(CryptoUtils.deriveKey(sessionKey, salt, INFO), "AES"),
                new GCMParameterSpec(TAG_BITS, iv));
        c.updateAAD(aad(from, to, ts));
        return new String(c.doFinal(ct), "UTF-8");
    }
}
