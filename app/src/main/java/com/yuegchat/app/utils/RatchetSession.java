package com.yuegchat.app.utils;

import android.content.Context;
import android.content.SharedPreferences;

import com.yuegchat.app.core.RustCore;

/**
 * 每消息对称棘轮（1.0.25）：借鉴 libsignal 双棘轮的对称棘轮部分。
 *
 * 链密钥 ck(n) 单向派生出消息密钥 mk(n) 与 ck(n+1)，旧 ck 立即丢弃 → 前向保密。
 * 状态按对端账号持久化在 SharedPreferences；Java 负责持久化与调用编排，
 * 实际 HKDF 派生由 Rust 核心 ratchet.rs 完成（JNI：ratchetStepNative）。
 *
 * 注意：这是可用的棘轮原语与会话状态机，**不是**完整 Signal Protocol
 * （无 X3DH 初始握手、无 DH 棘轮）；初始密钥仍由 X25519 协商 / 扫码导入。
 */
public final class RatchetSession {

    private static final String PREF = "yueg_ratchet";
    private static final String CK = "ck_", N = "n_";

    private RatchetSession() {}

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 以既有会话密钥作为棘轮起点（一次性），返回链密钥 hex */
    public static String init(Context c, String peer, String sessionKey) {
        if (c == null || peer == null || sessionKey == null) return "";
        String existing = chain(c, peer);
        if (!existing.isEmpty()) return existing;
        String ck = RustCore.sha256Hex("yuegchat/ratchet/init|" + sessionKey);
        if (ck.length() != 64) return "";
        p(c).edit().putString(CK + peer, ck).putLong(N + peer, 0L).apply();
        return ck;
    }

    public static String chain(Context c, String peer) {
        if (c == null || peer == null) return "";
        try { return p(c).getString(CK + peer, ""); } catch (Throwable t) { return ""; }
    }

    public static long index(Context c, String peer) {
        if (c == null || peer == null) return 0;
        try { return p(c).getLong(N + peer, 0L); } catch (Throwable t) { return 0; }
    }

    /** 推进一步：返回本条消息密钥 hex（64 字符），失败返回空串 */
    public static String step(Context c, String peer) {
        String ck = chain(c, peer);
        if (ck.isEmpty()) return "";
        String out = RustCore.ratchetStep(ck);
        int i = out.indexOf('|');
        if (i <= 0) return "";
        String mk = out.substring(0, i), next = out.substring(i + 1);
        if (mk.length() != 64 || next.length() != 64) return "";
        p(c).edit().putString(CK + peer, next).putLong(N + peer, index(c, peer) + 1).apply();
        return mk;
    }

    public static String summary(Context c, String peer) {
        String ck = chain(c, peer);
        return ck.isEmpty() ? "棘轮未初始化" : "棘轮 #" + index(c, peer) + " · ck " + ck.substring(0, 8) + "…";
    }
}
