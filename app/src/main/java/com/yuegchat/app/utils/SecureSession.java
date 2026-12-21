package com.yuegchat.app.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.security.SecureRandom;

/**
 * 加密通话会话：按对端账号保存端到端会话密钥（本机会话，不做网络密钥协商）。
 * 密钥由发起方生成，通过二维码 / 复制文本让对方导入；双方指纹一致才能互读密文。
 */
public final class SecureSession {

    private static final String PREF = "yuegchat_secure";
    private static final String PREFIX = "key_";
    private static final String KEY_LAST_PEER = "last_peer";

    private SecureSession() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static String key(Context c, String peer) {
        if (peer == null) return "";
        String v = prefs(c).getString(PREFIX + peer, "");
        if (v == null) return "";
        // 1.0.18：会话密钥落盘前用设备主密钥 AES-GCM 加密，不再裸存
        if (v.startsWith(CryptoUtils.PREFIX)) {
            try { return CryptoUtils.decrypt(v); } catch (Throwable t) { return ""; }
        }
        return v;   // 旧数据兼容
    }

    private static void store(Context c, String peer, String k) {
        String sealed = k;
        try { sealed = CryptoUtils.encrypt(k); } catch (Throwable ignored) {}
        prefs(c).edit().putString(PREFIX + peer, sealed).apply();
    }

    public static boolean has(Context c, String peer) { return !key(c, peer).isEmpty(); }

    /** 生成 32 字节随机密钥（URL-safe Base64，便于二维码/复制） */
    public static String generate(Context c, String peer) {
        if (peer == null || peer.isEmpty()) return "";
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        String k = Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_WRAP);
        store(c, peer, k);
        return k;
    }

    public static boolean importKey(Context c, String peer, String k) {
        return importKeyEx(c, peer, k) != null;
    }

    /** 返回实际建立密钥的对端账号；失败返回 null。三段格式自带对端，无需先加好友 */
    public static String importKeyEx(Context c, String peer, String k) {
        if (k == null) return null;
        k = k.trim();
        if (k.startsWith("YUEGSEC:")) {
            String[] p = k.split(":", 3);
            if (p.length == 3) { peer = p[1]; k = p[2]; }       // 二维码：YUEGSEC:对端:密钥
            else if (p.length == 2) { k = p[1]; }                 // 复制文本：YUEGSEC:密钥
            else return null;
        }
        if (peer == null || peer.isEmpty() || k.length() < 16 || k.length() > 256) return null;
        store(c, peer, k);
        prefs(c).edit().putString(KEY_LAST_PEER, peer).apply();
        return peer;
    }

    public static void setLastPeer(Context c, String peer) {
        if (peer == null || peer.isEmpty()) return;
        prefs(c).edit().putString(KEY_LAST_PEER, peer).apply();
    }

    public static String lastPeer(Context c) {
        String p = prefs(c).getString(KEY_LAST_PEER, "");
        return p == null ? "" : p;
    }

    public static void end(Context c, String peer) {
        if (peer == null) return;
        prefs(c).edit().remove(PREFIX + peer).apply();
    }

    /** 会话指纹：SHA-256 前 8 字节，分组显示，双方人工比对 */
    public static String fingerprint(String k) {
        if (k == null || k.isEmpty()) return "未建立";
        String h = com.yuegchat.app.core.RustCore.sha256Hex(k);
        if (h.length() < 32) return h.isEmpty() ? "未建立" : h;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            if (i > 0) b.append(' ');
            b.append(h, i * 4, i * 4 + 4);
        }
        return b.toString();   // 128bit 指纹，8 组便于人工比对
    }

    /**
     * 会话密钥链轮换（1.0.22）：k(n+1) = HKDF(k(n), "yuegchat-ratchet-salt", "yuegchat/ratchet/v3")。
     * 确定性派生，通信双方各自轮换一次后得到同一把新密钥；旧密文仍用旧密钥可读。
     * 返回新指纹，失败返回空串。
     */
    public static String rotate(Context c, String peer) {
        String k = key(c, peer);
        if (k.isEmpty()) return "";
        try {
            byte[] raw = Base64.decode(k, Base64.URL_SAFE | Base64.NO_WRAP);
            if (raw.length < 32) return "";
            StringBuilder h = new StringBuilder(64);
            for (int i = 0; i < 32; i++) h.append(String.format("%02x", raw[i] & 0xff));
            String next = com.yuegchat.app.core.RustCore.ratchet(h.toString());
            if (next.length() != 64) return "";
            byte[] nb = new byte[32];
            for (int i = 0; i < 32; i++) nb[i] = (byte) Integer.parseInt(next.substring(i * 2, i * 2 + 2), 16);
            String nk = Base64.encodeToString(nb, Base64.URL_SAFE | Base64.NO_WRAP);
            store(c, peer, nk);
            return fingerprint(nk);
        } catch (Throwable t) { return ""; }
    }

    /** 1.0.25 每消息对称棘轮：以当前会话密钥初始化链，返回本条消息密钥 hex */
    public static String ratchetStep(Context c, String peer) {
        String k = key(c, peer);
        if (k.isEmpty()) return "";
        String ck = com.yuegchat.app.utils.RatchetSession.init(c, peer, k);
        if (ck.isEmpty()) return "";
        return com.yuegchat.app.utils.RatchetSession.step(c, peer);
    }

    public static String ratchetSummary(Context c, String peer) {
        return com.yuegchat.app.utils.RatchetSession.summary(c, peer);
    }

    public static String payload(String k) { return "YUEGSEC:" + k; }

    /** 已建立密钥的会话数（通信中心状态用） */
    public static int count(Context c) {
        int n = 0;
        try {
            for (String k : prefs(c).getAll().keySet()) if (k.startsWith(PREFIX)) n++;
        } catch (Throwable ignored) {}
        return n;
    }
}
