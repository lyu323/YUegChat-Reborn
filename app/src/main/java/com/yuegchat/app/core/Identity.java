package com.yuegchat.app.core;

import android.content.Context;
import android.provider.Settings;

import com.yuegchat.app.utils.SessionManager;

import java.security.MessageDigest;
import java.util.Locale;

/**
 * 稳定身份层：修复「账号是安装级唯一，卸载重装/清数据会换号」这一缺陷。
 * 账号由 ANDROID_ID + 应用标识确定性派生（yg + 12 位大写 hex），
 * 同一设备同一应用重装后保持不变；ANDROID_ID 不可用时回退到安装级随机号。
 * 旧的安装级账号会被迁移，历史消息/好友/群/话题不丢。
 */
public final class Identity {
    private static final String KEY_STABLE = "account_stable_v2";

    private Identity() {}

    public static synchronized String ensureStable(Context c) {
        try {
            SessionManager s = SessionManager.getInstance(c);
            String cur = s.getAccountId();
            if (s.prefsStableDone(c)) return cur;
            String stable = derive(c);
            if (stable == null || SessionManager.isLegacy(stable)) return cur;
            if (!stable.equals(cur)) {
                try { com.yuegchat.app.database.DatabaseHelper.getInstance(c).migrateAccount(cur, stable); }
                catch (Throwable t) { AppLog.e("Identity.migrate", t); }
                SessionManager.applyAccount(c, stable);
            }
            s.prefs(c).edit().putBoolean(KEY_STABLE, true).commit();
            return stable;
        } catch (Throwable t) { AppLog.e("Identity.ensureStable", t); return SessionManager.getInstance(c).getAccountId(); }
    }

    /** 确定性派生：SHA-256(android_id | package) 取前 6 字节 */
    public static String derive(Context c) {
        try {
            String aid = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (aid == null || aid.length() < 6 || "9774d56d682e549c".equals(aid)) return null;
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest((aid + "|" + c.getPackageName() + "|yuegchat").getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder("yg");
            for (int i = 0; i < 6; i++) sb.append(String.format(Locale.US, "%02X", d[i] & 0xFF));
            return sb.toString();
        } catch (Throwable t) { AppLog.e("Identity.derive", t); return null; }
    }

    public static String describe(Context c) {
        String id = SessionManager.getInstance(c).getAccountId();
        return id + (derive(c) != null && derive(c).equals(id) ? "（设备稳定）" : "（安装级）");
    }
}
