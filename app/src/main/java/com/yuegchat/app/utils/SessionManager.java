package com.yuegchat.app.utils;

import android.content.Context;
import android.content.SharedPreferences;

public class SessionManager {
    private static final String KEY_ACCOUNT_ID = "account_id";
    private static final String KEY_EMAIL = "email";
    private static final String KEY_IS_LOGGED_IN = "is_logged_in";
    private static final String KEY_LAST_ACCOUNT_ID = "last_account_id";
    private static final String KEY_PASSWORD_HASH = "password_hash";
    private static final String KEY_USERNAME = "username";
    private static final String PREF_NAME = "yuegchat_session";
    /** 安装级唯一账号版本标记 */
    private static final String KEY_UNIQUE_V1 = "account_unique_v1";
    public static final String LEGACY_DEFAULT = "teg00000000";
    private static SessionManager instance;
    private SharedPreferences.Editor editor;
    private SharedPreferences prefs;

    private SessionManager(Context context) {
        SharedPreferences sharedPreferences = context.getSharedPreferences(PREF_NAME, 0);
        this.prefs = sharedPreferences;
        this.editor = sharedPreferences.edit();
    }

    public static synchronized SessionManager getInstance(Context context) {
        SessionManager sessionManager;
        synchronized (SessionManager.class) {
            if (instance == null) {
                instance = new SessionManager(context.getApplicationContext());
            }
            sessionManager = instance;
        }
        return sessionManager;
    }

    public void createLoginSession(String str, String str2, String str3, String str4) {
        this.editor.putBoolean(KEY_IS_LOGGED_IN, true);
        this.editor.putString("account_id", str);
        this.editor.putString("email", str2);
        this.editor.putString("username", str3);
        this.editor.putString("password_hash", str4);
        this.editor.putString(KEY_LAST_ACCOUNT_ID, str);
        this.editor.apply();
    }

    public void logout() {
        // 本地免注册版：退出登录不丢弃安装级唯一账号，避免又变回 teg00000000
        String accountId = getAccountId();
        this.editor.putBoolean(KEY_IS_LOGGED_IN, true);
        this.editor.putString(KEY_LAST_ACCOUNT_ID, accountId);
        this.editor.apply();
    }

    public boolean isLoggedIn() {
        return true;  // 本地免注册：恒为已登录
    }

    public String getAccountId() {
        String s = this.prefs.getString(KEY_ACCOUNT_ID, "");
        return s == null || s.isEmpty() ? LEGACY_DEFAULT : s;
    }

    /**
     * 安装级唯一账号：旧版所有设备默认 teg00000000，注册又是各自本地 MAX+1 得 teg00000001，
     * 导致「本地运行账号基本上都是一样的」，近场/加密会话无法区分对端。
     * 首次启动生成 yg + 12 位随机 hex 并持久化，同时把旧账号在全部本地表里的引用迁过去。
     */
    public static synchronized String ensureUniqueAccount(Context context) {
        SessionManager s = getInstance(context);
        String cur = s.prefs.getString(KEY_ACCOUNT_ID, "");
        if (!isLegacy(cur)) {
            if (!s.prefs.getBoolean(KEY_UNIQUE_V1, false)) s.editor.putBoolean(KEY_UNIQUE_V1, true).apply();
            return cur;
        }
        String old = (cur == null || cur.isEmpty()) ? LEGACY_DEFAULT : cur;
        String neu = newUniqueId();
        try {
            com.yuegchat.app.database.DatabaseHelper.getInstance(context).migrateAccount(old, neu);
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("ensureUniqueAccount migrate", t);
        }
        s.editor.putString(KEY_ACCOUNT_ID, neu);
        s.editor.putString(KEY_LAST_ACCOUNT_ID, neu);
        s.editor.putBoolean(KEY_IS_LOGGED_IN, true);
        s.editor.putBoolean(KEY_UNIQUE_V1, true);
        s.editor.apply();
        return neu;
    }

    /** 新账号：yg 前缀 + 12 位大写 hex，14 字符，便于口述/复制/二维码 */
    /** 供 Identity 稳定身份层使用的最小 API */
    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF_NAME, 0);
    }

    public static boolean prefsStableDone(Context c) {
        return prefs(c).getBoolean("account_stable_v2", false);
    }

    /** 原子写入账号并保留登录态；同时刷新单例持有的 editor/prefs 视图 */
    public static synchronized void applyAccount(Context c, String id) {
        SharedPreferences sp = prefs(c);
        sp.edit().putString(KEY_ACCOUNT_ID, id).putString(KEY_LAST_ACCOUNT_ID, id)
          .putBoolean(KEY_IS_LOGGED_IN, true).commit();
        SessionManager s = getInstance(c);
        s.prefs = sp;
        s.editor = sp.edit();
    }

    public static String newUniqueId() {
        return "yg" + java.util.UUID.randomUUID().toString()
                .replace("-", "").substring(0, 12).toUpperCase(java.util.Locale.US);
    }

    /** 旧共享账号判定：teg + 8 位数字（含空值） */
    public static boolean isLegacy(String id) {
        if (id == null || id.isEmpty()) return true;
        return id.matches("teg[0-9]{8}");
    }

    public String getEmail() {
        return this.prefs.getString("email", "");
    }

    public String getUsername() {
        return this.prefs.getString("username", "YUegChat");
    }

    public String getPasswordHash() {
        return this.prefs.getString("password_hash", "");
    }

    public String getLastAccountId() {
        return this.prefs.getString(KEY_LAST_ACCOUNT_ID, "");
    }

    public void updateUsername(String str) {
        this.editor.putString("username", str);
        this.editor.apply();
    }

    public void updatePasswordHash(String str) {
        this.editor.putString("password_hash", str);
        this.editor.apply();
    }

    public void updateEmail(String str) {
        this.editor.putString("email", str);
        this.editor.apply();
    }
}
