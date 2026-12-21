package com.yuegchat.app.utils;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.yuegchat.app.R;
import com.yuegchat.app.core.RustCore;
import com.yuegchat.app.ui.UiKit;

/**
 * 应用锁（1.0.23）：口令经 PBKDF2-HMAC-SHA256（Rust 核心，12000 轮 + 随机盐）派生后只存哈希，
 * 保护钱包 / 安全与诊断 / 加密通话 / 备份恢复等敏感页；启用后全 App 加 FLAG_SECURE 防截屏。
 *
 * 5 次错误锁定 60 秒；本次会话解锁后短时间内不再重复询问，避免频繁打断。
 */
public final class AppLock {

    private static final String PREF = "yuegchat_applock";
    private static final int ROUNDS = 12000;
    private static final int MAX_FAIL = 5;
    private static final long LOCK_MS = 60000L;
    private static final long SESSION_MS = 120000L;
    private static volatile long unlockedAt = 0L;

    private AppLock() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }
    public static boolean secureFlag(Context c) { return enabled(c); }

    /** 设置 / 更换口令：4~12 位数字 */
    public static boolean setup(Context c, String pin) {
        if (pin == null || !pin.matches("[0-9]{4,12}")) return false;
        try {
            byte[] b = new byte[16];
            new java.security.SecureRandom().nextBytes(b);
            String salt = hex(b);
            String hash = RustCore.pbkdf2Hex(pin, salt, ROUNDS);
            if (hash.length() < 32) return false;
            prefs(c).edit().putBoolean("enabled", true).putString("salt", salt)
                    .putString("hash", hash).putInt("failed", 0).putLong("lock_until", 0L).commit();
            unlockedAt = System.currentTimeMillis();
            return true;
        } catch (Throwable t) { return false; }
    }

    public static boolean disable(Context c, String pin) {
        if (!verify(c, pin)) return false;
        prefs(c).edit().clear().commit();
        unlockedAt = 0L;
        return true;
    }

    public static long lockRemaining(Context c) {
        return Math.max(0L, prefs(c).getLong("lock_until", 0L) - System.currentTimeMillis());
    }

    /** 校验口令：失败计数 + 冷却锁定；会话内已解锁直接通过 */
    public static boolean verify(Context c, String pin) {
        if (!enabled(c)) return true;
        if (System.currentTimeMillis() - unlockedAt < SESSION_MS) return true;
        if (lockRemaining(c) > 0 || pin == null || pin.isEmpty()) return false;
        try {
            String salt = prefs(c).getString("salt", "");
            String want = prefs(c).getString("hash", "");
            String got = RustCore.pbkdf2Hex(pin, salt, ROUNDS);
            boolean ok = got.length() >= 32 && got.equalsIgnoreCase(want);
            if (ok) {
                unlockedAt = System.currentTimeMillis();
                prefs(c).edit().putInt("failed", 0).commit();
            } else {
                int n = prefs(c).getInt("failed", 0) + 1;
                SharedPreferences.Editor e = prefs(c).edit().putInt("failed", n);
                if (n >= MAX_FAIL) e.putLong("lock_until", System.currentTimeMillis() + LOCK_MS);
                e.commit();
            }
            return ok;
        } catch (Throwable t) { return false; }
    }

    /** 敏感页守卫：未解锁弹出口令框，取消则返回上一页（不结束进程） */
    public static void guard(final Activity a) {
        if (a == null || a.isFinishing()) return;
        if (!enabled(a)) return;
        if (System.currentTimeMillis() - unlockedAt < SESSION_MS) return;
        long left = lockRemaining(a);
        if (left > 0) {
            UiKit.toast(a, "口令错误次数过多，" + (left / 1000 + 1) + " 秒后重试");
            UiKit.back(a);
            return;
        }
        final EditText pin = new EditText(a);
        pin.setHint("输入应用锁口令");
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setTextColor(UiKit.TEXT); pin.setHintTextColor(UiKit.TEXT_MUTED);
        pin.setBackground(UiKit.round(UiKit.C_1C2333, 10, a));
        pin.setPadding(UiKit.dp(a, 12), UiKit.dp(a, 10), UiKit.dp(a, 12), UiKit.dp(a, 10));
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(UiKit.dp(a, 20), UiKit.dp(a, 10), UiKit.dp(a, 20), 0);
        box.addView(pin);
        new com.yuegchat.app.ui.CyberBuilder(a).setTitle("应用锁")
                .setMessage("钱包、密钥与备份数据受口令保护")
                .setView(box)
                .setPositiveButton("解锁", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        if (verify(a, pin.getText().toString().trim())) UiKit.toast(a, "已解锁");
                        else { UiKit.toast(a, "口令错误"); UiKit.back(a); }
                    }
                })
                .setNegativeButton("取消", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) { UiKit.back(a); }
                }).show();
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(String.format("%02x", x & 0xff));
        return s.toString();
    }
}
