package com.yuegchat.app.utils;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.yuegchat.app.core.RustCore;
import com.yuegchat.app.ui.UiKit;

import java.util.Calendar;

/** 钱包安全（1.0.23）：支付口令（PBKDF2）+ 单笔/日累计限额 + 错误冷却，支出类操作统一授权。 */
public final class WalletSecurity {

    private static final String PREF = "yuegchat_wallet_sec";
    private static final int ROUNDS = 12000;
    private static final int MAX_FAIL = 5;
    private static final long LOCK_MS = 60000L;

    private WalletSecurity() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static boolean pinEnabled(Context c) { return prefs(c).getBoolean("pin_on", false); }

    public static boolean setupPin(Context c, String pin) {
        if (pin == null || !pin.matches("[0-9]{6}")) return false;
        try {
            byte[] b = new byte[16];
            new java.security.SecureRandom().nextBytes(b);
            String salt = hex(b);
            String hash = RustCore.pbkdf2Hex(pin, salt, ROUNDS);
            if (hash.length() < 32) return false;
            prefs(c).edit().putBoolean("pin_on", true).putString("salt", salt)
                    .putString("hash", hash).putInt("failed", 0).putLong("lock_until", 0).commit();
            return true;
        } catch (Throwable t) { return false; }
    }

    public static boolean removePin(Context c, String pin) {
        if (!verifyPin(c, pin)) return false;
        prefs(c).edit().putBoolean("pin_on", false).remove("salt").remove("hash").commit();
        return true;
    }

    public static long lockRemaining(Context c) {
        return Math.max(0L, prefs(c).getLong("lock_until", 0L) - System.currentTimeMillis());
    }

    public static boolean verifyPin(Context c, String pin) {
        if (!pinEnabled(c)) return true;
        if (lockRemaining(c) > 0 || pin == null || pin.length() != 6) return false;
        try {
            String salt = prefs(c).getString("salt", "");
            String want = prefs(c).getString("hash", "");
            String got = RustCore.pbkdf2Hex(pin, salt, ROUNDS);
            boolean ok = got.length() >= 32 && got.equalsIgnoreCase(want);
            if (ok) prefs(c).edit().putInt("failed", 0).commit();
            else {
                int n = prefs(c).getInt("failed", 0) + 1;
                SharedPreferences.Editor e = prefs(c).edit().putInt("failed", n);
                if (n >= MAX_FAIL) e.putLong("lock_until", System.currentTimeMillis() + LOCK_MS);
                e.commit();
            }
            return ok;
        } catch (Throwable t) { return false; }
    }

    /** 单笔限额（分），默认 5000 元 */
    public static long singleLimit(Context c) { return prefs(c).getLong("single_limit", 500000L); }
    /** 日累计支出限额（分），默认 20000 元 */
    public static long dailyLimit(Context c) { return prefs(c).getLong("daily_limit", 2000000L); }

    public static void setLimits(Context c, long single, long daily) {
        if (single < 100 || single > 100000000L || daily < single || daily > 1000000000L) return;
        prefs(c).edit().putLong("single_limit", single).putLong("daily_limit", daily).commit();
    }

    /** 当日支出累计（0 点起，按本机时区） */
    public static long todayOut(Context c) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0);
        long start = cal.getTimeInMillis();
        Cursor cur = null;
        try {
            cur = com.yuegchat.app.database.DatabaseHelper.getInstance(c).getReadableDatabase().rawQuery(
                    "SELECT COALESCE(SUM(-amount),0) FROM wallet_bills WHERE account=? AND amount<0 AND ts>=?",
                    new String[]{com.yuegchat.app.utils.SessionManager.getInstance(c).getAccountId(),
                            String.valueOf(start)});
            return cur.moveToFirst() ? cur.getLong(0) : 0L;
        } catch (Throwable t) { return 0L; }
        finally { if (cur != null) try { cur.close(); } catch (Throwable ignored) {} }
    }

    /** 只校验限额；返回空串表示通过 */
    public static String checkLimit(Context c, long fen) {
        if (fen <= 0) return "金额无效";
        if (fen > singleLimit(c))
            return "超过单笔限额 ¥" + WalletStore.yuan(singleLimit(c));
        long today = todayOut(c);
        if (today + fen > dailyLimit(c))
            return "超过日累计限额 ¥" + WalletStore.yuan(dailyLimit(c))
                    + "（今日已支出 ¥" + WalletStore.yuan(today) + "）";
        return "";
    }

    /**
     * 1.0.34 方向修正：限额只约束「支出」，充值/收款/奖励是收入，
     * 不该被单笔/日累计支出限额卡住；旧版 authorize(a, fen>0) 对充值也做限额，
     * 用户充 6000 元会被"超过单笔限额"误拒。
     * authorize = 仅口令（敏感操作）；authorizeOutgoing = 限额 + 口令（支出）。
     */
    public static void authorizeOutgoing(final Activity a, final long fen, String title, final Runnable onOk) {
        if (a == null || a.isFinishing()) return;
        if (fen > 0) {
            String err = checkLimit(a, fen);
            if (!err.isEmpty()) { UiKit.toast(a, err); return; }
        }
        authorize(a, 0, title, onOk);
    }

    /** 敏感操作统一授权：只走支付口令（异步弹框），通过后执行 onOk */
    public static void authorize(final Activity a, final long fen, String title, final Runnable onOk) {
        if (a == null || a.isFinishing()) return;
        if (!pinEnabled(a)) { try { onOk.run(); } catch (Throwable ignored) {} return; }
        long left = lockRemaining(a);
        if (left > 0) { UiKit.toast(a, "支付口令已锁定，" + (left / 1000 + 1) + " 秒后重试"); return; }
        final EditText pin = new EditText(a);
        pin.setHint("6 位支付口令");
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setTextColor(UiKit.TEXT); pin.setHintTextColor(UiKit.TEXT_MUTED);
        pin.setBackground(UiKit.round(UiKit.C_1C2333, 10, a));
        pin.setPadding(UiKit.dp(a, 12), UiKit.dp(a, 10), UiKit.dp(a, 12), UiKit.dp(a, 10));
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(UiKit.dp(a, 20), UiKit.dp(a, 12), UiKit.dp(a, 20), 0);
        l.addView(pin);
        new com.yuegchat.app.ui.CyberBuilder(a).setTitle(title == null ? "支付确认" : title)
                .setMessage((fen > 0 ? "金额 ¥" + WalletStore.yuan(fen) + " · " : "")
                        + "口令由 PBKDF2-HMAC-SHA256 保护")
                .setView(l)
                .setPositiveButton("确认", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        if (verifyPin(a, pin.getText().toString().trim())) {
                            try { onOk.run(); } catch (Throwable ignored) {}
                        } else UiKit.toast(a, "支付口令错误");
                    }
                }).setNegativeButton("取消", null).show();
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(String.format("%02x", x & 0xff));
        return s.toString();
    }
}
