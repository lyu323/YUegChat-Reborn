package com.yuegchat.app.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import com.yuegchat.app.core.RustCore;

import java.security.SecureRandom;

/**
 * X25519 密钥协商（1.0.23）：双方只交换「公钥」，各自用私钥算同一共享密钥，
 * 再经 HKDF-SHA256 与规范化会话上下文派生会话密钥，交给 SECURE3 认证密文使用。
 *
 * 相比旧版「二维码直接传会话密钥」：
 *   · 传输中不再出现密钥本身，截获公钥无法推导共享密钥
 *   · 双方 SAS 短认证串人工比对，防中间人替换公钥
 *   · 私钥仅在本机，以设备主密钥 YG2 加密落盘
 *   · 仍可配合 SecureSession.rotate() 做 HKDF 密钥链前向保密
 */
public final class YuegKeyExchange {

    public static final String PREFIX = "YUEGXPK:";
    private static final String PREF = "yuegchat_x25519";
    private static final String K_SK = "sk_sealed";
    private static final String K_PK = "pk_hex";
    private static final String INFO = "yuegchat/x25519/v4";

    private YuegKeyExchange() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 32 字节私钥 hex（解密后）；首次调用自动生成并加密落盘 */
    public static String secretHex(Context c) {
        String sealed = prefs(c).getString(K_SK, "");
        if (sealed != null && sealed.startsWith(CryptoUtils.PREFIX)) {
            try { return CryptoUtils.decrypt(sealed); } catch (Throwable ignored) {}
        }
        if (sealed != null && sealed.length() == 64) return sealed;   // 极旧数据兼容
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        StringBuilder h = new StringBuilder(64);
        for (byte x : b) h.append(String.format("%02x", x & 0xff));
        String hex = h.toString();
        // 1.0.44：加密失败绝不把 32 字节私钥明文写进 SP（P0「明文 SP 存储」）
        try { sealed = CryptoUtils.encrypt(hex); } catch (Throwable t) { return ""; }
        if (sealed == null || !sealed.startsWith(CryptoUtils.PREFIX)) return "";
        prefs(c).edit().putString(K_SK, sealed).commit();
        return hex;
    }

    /** 本机公钥 hex（64 位） */
    public static String publicHex(Context c) {
        String pk = prefs(c).getString(K_PK, "");
        if (pk != null && pk.length() == 64 && isHex(pk)) return pk;
        pk = RustCore.x25519Public(secretHex(c));
        if (pk.length() == 64) prefs(c).edit().putString(K_PK, pk).commit();
        return pk;
    }

    /** 交换载荷：YUEGXPK:账号:公钥hex（可二维码/复制，不含密钥） */
    public static String payload(Context c, String account) {
        return PREFIX + (account == null ? "" : account) + ":" + publicHex(c);
    }

    /**
     * 1.0.45：由本机 X25519 私钥 + 对端公钥算共享密钥（hex），供 VoIP 呼叫
     * 自动派生独立通话密钥；不导入 SecureSession，不影响既有消息会话密钥。
     */
    public static String sharedWith(Context c, String peerPub) {
        if (peerPub == null || peerPub.length() != 64 || !isHex(peerPub)) return "";
        String sk = secretHex(c);
        if (sk.length() != 64) return "";
        return RustCore.x25519Shared(sk, peerPub);
    }

    public static class Result {
        public String peer = "", sessionKey = "", sas = "", fingerprint = "", error = "";
        public boolean valid() { return error.isEmpty() && !peer.isEmpty() && !sessionKey.isEmpty(); }
    }

    /** 导入对端公钥并派生会话密钥；任何字段异常都返回 error，不抛异常 */
    public static Result agree(Context c, String me, String payload) {
        Result r = new Result();
        if (payload == null || !payload.startsWith(PREFIX)) { r.error = "不是 YUEGXPK 公钥码"; return r; }
        String[] a = payload.split(":", 3);
        if (a.length < 3 || a[1].isEmpty() || a[2].length() != 64 || !isHex(a[2])) {
            r.error = "公钥码格式不正确"; return r;
        }
        r.peer = a[1];
        if (r.peer.equals(me)) { r.error = "不能与自己协商"; return r; }
        String sk = secretHex(c);
        if (sk.length() != 64) { r.error = "本机私钥不可用（拒绝明文降级）"; return r; }
        String shared = RustCore.x25519Shared(sk, a[2]);
        if (shared.length() != 64) { r.error = "Rust 核心不可用或未加载"; return r; }
        try {
            byte[] salt = RustCore.canonical(me, r.peer).getBytes("UTF-8");
            byte[] k = CryptoUtils.deriveKey(shared, salt, INFO);
            r.sessionKey = Base64.encodeToString(k, Base64.URL_SAFE | Base64.NO_WRAP);
            r.fingerprint = SecureSession.fingerprint(r.sessionKey);
            // 1.0.44（阶段 3「SAS 绑定对端身份密钥指纹」）：
            // 绑定双方**交换公钥**的指纹（两端都能从报文算出、与设备私有主密钥无关），
            // 换公钥即换 SAS，人工比对可发现中间人替换。
            String pkMe = publicHex(c), pkPeer = a[2];
            String fpMe = com.yuegchat.app.yec.YecCipher.fingerprint(pkMe);
            String fpPeer = com.yuegchat.app.yec.YecCipher.fingerprint(pkPeer);
            r.sas = com.yuegchat.app.yec.YecCipher.sas(shared + "|"
                    + RustCore.canonical(me, r.peer) + "|" + fpMe + "|" + fpPeer
                    + "|" + RustCore.canonical(pkMe, pkPeer));
            // 与手工导入同一存储口径：会话密钥由设备主密钥加密落盘
            SecureSession.importKeyEx(c, r.peer, r.sessionKey);
        } catch (Throwable t) { r.error = "派生会话密钥失败"; }
        return r;
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) return false;
        }
        return true;
    }
}
