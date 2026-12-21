package com.yuegchat.app.utils;

import android.content.Context;
import android.content.SharedPreferences;

import com.yuegchat.app.core.RustCore;

/**
 * MLS 风格群组 epoch（1.0.25）：借鉴 OpenMLS / RFC 9420 的 epoch 思想。
 *
 * 群成员变更时推进 epoch，用 (gid, epoch, seed) 经 Rust HKDF 派生新的组密钥；
 * 不实现 MLS 的 TreeKEM / Commit / Welcome 消息，只提供「换 epoch 即换组密钥」
 * 的确定性原语，供后续群聊端到端加密接入。
 */
public final class GroupEpoch {

    private static final String PREF = "yueg_group_epoch";
    private static final String EPOCH = "e_", SEED = "s_";

    private GroupEpoch() {}

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static long epoch(Context c, String gid) {
        if (c == null || gid == null) return 0;
        try { return p(c).getLong(EPOCH + gid, 0L); } catch (Throwable t) { return 0; }
    }

    public static String seed(Context c, String gid) {
        if (c == null || gid == null) return "";
        try {
            String s = p(c).getString(SEED + gid, "");
            if (s != null && !s.isEmpty()) return s;
            String n = RustCore.sha256Hex("yuegchat/group/seed|" + gid + "|" + System.currentTimeMillis());
            p(c).edit().putString(SEED + gid, n).putLong(EPOCH + gid, 0L).apply();
            return n;
        } catch (Throwable t) { return ""; }
    }

    /** 当前 epoch 的组密钥（64 hex） */
    public static String key(Context c, String gid) {
        String s = seed(c, gid);
        return s.isEmpty() ? "" : RustCore.groupEpochKey(gid, epoch(c, gid), s);
    }

    /** 成员变更后推进 epoch，返回新组密钥 */
    public static String advance(Context c, String gid) {
        if (c == null || gid == null) return "";
        long e = epoch(c, gid) + 1;
        p(c).edit().putLong(EPOCH + gid, e).apply();
        return key(c, gid);
    }

    public static String summary(Context c, String gid) {
        String k = key(c, gid);
        return k.isEmpty() ? "群组密钥未就绪" : "epoch " + epoch(c, gid) + " · 组密钥 " + k.substring(0, 8) + "…";
    }
}
