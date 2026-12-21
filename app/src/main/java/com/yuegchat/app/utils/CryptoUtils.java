package com.yuegchat.app.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.yuegchat.app.core.RustCore;

import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 加密核心（1.0.18 升级）：AES-256-GCM 认证加密 + HKDF-SHA256 密钥派生。
 *
 * 旧版问题：硬编码 masterKey、AES-CBC 无认证（可篡改 / padding oracle）、
 * SHA-256(口令) 当 KDF 无盐无迭代、会话密钥明文存 SharedPreferences。
 * 现在：
 *   · 设备主密钥由 SecureRandom 生成 32 字节，只存本机 prefs，不再硬编码
 *   · 每条消息随机 12B IV + 16B salt，密钥 = HKDF(主密钥, salt, 上下文)
 *   · GCM 128bit 认证标签 + AAD 版本域，密文被改动立即解密失败
 *   · 包格式 "YG2:" + Base64(版本1B | salt16B | iv12B | 密文+tag)
 *   · 兼容旧 AES-CBC 密文与明文，覆盖安装后历史消息仍可读
 */
public class CryptoUtils {
    private static final String AES_CBC = "AES/CBC/PKCS5Padding";
    private static final String AES_GCM = "AES/GCM/NoPadding";
    private static final int IV_SIZE = 16;          // 旧 CBC
    private static final int GCM_IV = 12;
    private static final int SALT = 16;
    private static final int TAG_BITS = 128;
    private static final byte[] AAD = "YUegChat/1.0.18/GCM".getBytes();
    public static final String PREFIX = "YG2:";

    /** 1.0.44：硬编码兼容密钥与明文 SP 主密钥一并删除（P0-1），Keystore 不可用即拒绝降级 */
    private static volatile String masterKey;       // 仅内存，落盘密文由 YecKeyVault 保管

    /** 登录派生/备份恢复替换主密钥：同步重封装进 Keystore，避免重启后口径不一致 */
    public static void setMasterKey(String str) {
        if (str == null || str.isEmpty()) { masterKey = ""; return; }
        masterKey = str;
        try {
            if (!com.yuegchat.app.yec.YecKeyVault.reseal(com.yuegchat.app.App.app(), str)) {
                com.yuegchat.app.core.AppLog.e("CryptoUtils.setMasterKey",
                        new IllegalStateException("主密钥封装失败，拒绝使用内存临时密钥"));
                masterKey = "";
            }
        } catch (Throwable t) { masterKey = ""; }
    }

    /** 设备主密钥：Android Keystore 保管，失败返回空串，调用方必须拒绝降级 */
    public static String getMasterKey() { return ensureMaster(); }

    private static String ensureMaster() {
        String m = masterKey;
        if (m != null && !m.isEmpty()) return m;
        synchronized (CryptoUtils.class) {
            if (masterKey != null && !masterKey.isEmpty()) return masterKey;
            String got = com.yuegchat.app.yec.YecKeyVault.master(com.yuegchat.app.App.app());
            masterKey = got == null ? "" : got;
            return masterKey;
        }
    }

    /** 供认证加密层复用的 HKDF-SHA256 派生（Rust 核心优先，so 缺失时 SHA-256 兜底） */
    public static byte[] deriveKey(String key, byte[] salt, String info) { return derive(key, salt, info); }

    private static byte[] derive(String key, byte[] salt, String info) {
        String hex = RustCore.hkdfHex(key, toHex(salt), info);
        byte[] k = unhex(hex);
        if (k.length < 32) {   // Rust 核心未加载时退化为 SHA-256(key|salt|info)
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                md.update(key.getBytes("UTF-8")); md.update(salt); md.update(info.getBytes("UTF-8"));
                return md.digest();
            } catch (Throwable t) { return new byte[32]; }
        }
        byte[] out = new byte[32];
        System.arraycopy(k, 0, out, 0, 32);
        return out;
    }

    public static String encrypt(String str) throws Exception {
        String k = ensureMaster();
        if (k.isEmpty()) throw new Exception("设备主密钥不可用（Keystore 拒绝降级）");
        return encryptWith(str, k);
    }

    /** 新版：AES-256-GCM，随机 salt + IV，带 AAD 认证 */
    private static String encryptWith(String str, String key) throws Exception {
        if (str == null) str = "";
        SecureRandom rnd = new SecureRandom();
        byte[] salt = new byte[SALT]; rnd.nextBytes(salt);
        byte[] iv = new byte[GCM_IV]; rnd.nextBytes(iv);
        Cipher c = Cipher.getInstance(AES_GCM);
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(derive(key, salt, "yuegchat/msg/v2"), "AES"),
                new GCMParameterSpec(TAG_BITS, iv));
        c.updateAAD(AAD);
        byte[] ct = c.doFinal(str.getBytes("UTF-8"));
        byte[] out = new byte[1 + SALT + GCM_IV + ct.length];
        out[0] = 2;
        System.arraycopy(salt, 0, out, 1, SALT);
        System.arraycopy(iv, 0, out, 1 + SALT, GCM_IV);
        System.arraycopy(ct, 0, out, 1 + SALT + GCM_IV, ct.length);
        return PREFIX + Base64.encodeToString(out, Base64.NO_WRAP);
    }

    public static String decrypt(String str) throws Exception {
        String k = ensureMaster();
        if (k.isEmpty()) throw new Exception("设备主密钥不可用（Keystore 拒绝降级）");
        return decryptWith(str, k);
    }

    private static String decryptWith(String str, String key) throws Exception {
        if (str == null) return "";
        if (str.startsWith(PREFIX)) return decryptGcm(str.substring(PREFIX.length()), key);
        // 1.0.44：删除硬编码兼容密钥降级分支。旧 CBC 历史密文无法用当前密钥解开时，
        // 由 MessageCodec 统一显示「🔒 加密消息」，不拿共享常量去尝试解密。
        return decryptLegacy(str, key);
    }

    private static String decryptGcm(String body, String key) throws Exception {
        byte[] all = Base64.decode(body, Base64.NO_WRAP);
        if (all.length < 1 + SALT + GCM_IV + 16) throw new Exception("cipher too short");
        byte[] salt = new byte[SALT], iv = new byte[GCM_IV];
        System.arraycopy(all, 1, salt, 0, SALT);
        System.arraycopy(all, 1 + SALT, iv, 0, GCM_IV);
        int n = all.length - 1 - SALT - GCM_IV;
        byte[] ct = new byte[n];
        System.arraycopy(all, 1 + SALT + GCM_IV, ct, 0, n);
        Cipher c = Cipher.getInstance(AES_GCM);
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(derive(key, salt, "yuegchat/msg/v2"), "AES"),
                new GCMParameterSpec(TAG_BITS, iv));
        c.updateAAD(AAD);
        return new String(c.doFinal(ct), "UTF-8");    // tag 不符直接抛 AEADBadTagException
    }

    /** 兼容覆盖安装前的 AES-CBC 历史消息 */
    private static String decryptLegacy(String str, String key) throws Exception {
        byte[] decode = Base64.decode(str, Base64.NO_WRAP);
        if (decode.length < 17) throw new Exception("cipher too short");
        byte[] iv = new byte[IV_SIZE], ct = new byte[decode.length - IV_SIZE];
        System.arraycopy(decode, 0, iv, 0, IV_SIZE);
        System.arraycopy(decode, IV_SIZE, ct, 0, ct.length);
        Cipher c = Cipher.getInstance(AES_CBC);
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(deriveLegacy(key), "AES"), new IvParameterSpec(iv));
        return new String(c.doFinal(ct), "UTF-8");
    }

    private static byte[] deriveLegacy(String key) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(key.getBytes("UTF-8"));
        byte[] out = new byte[32]; System.arraycopy(d, 0, out, 0, 32); return out;
    }

    public static String sha256(String str) {
        if (str == null) return "";
        return RustCore.sha256Hex(str);
    }

    /** 口令派生（PBKDF2-HMAC-SHA256，Rust 核心实现；供未来口令型密钥使用） */
    public static String pbkdf2(String pass, String salt, int rounds) {
        return RustCore.pbkdf2Hex(pass, salt, rounds);
    }

    public static String encryptMessage(String str, String key) throws Exception { return encryptWith(str, key); }
    public static String decryptMessage(String str, String key) throws Exception { return decryptWith(str, key); }

    /** 常数时间比较（经 Rust 核心层） */
    public static boolean constantTimeEquals(String a, String b) { return RustCore.ctEq(a, b); }

    public static String generateVerificationCode() {
        return String.valueOf(new SecureRandom().nextInt(900000) + 100000);
    }

    private static String toHex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    private static byte[] unhex(String s) {
        if (s == null) return new byte[0];
        int n = s.length() / 2;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            int v = Character.digit(s.charAt(i * 2), 16) * 16 + Character.digit(s.charAt(i * 2 + 1), 16);
            out[i] = (byte) v;
        }
        return out;
    }
}
