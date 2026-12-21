package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.Charset;

/**
 * 1.0.57 · 红包 / 转账「对方已领取」回执（QQ/微信式状态闭环）。
 *
 * 旧版会话卡片点开只提示「资金状态以钱包在途台账为准」，付款方永远看不到
 * 「对方已经领取」。本类走既有控制报文通道（不落聊天气泡、不弹通知、不进 ACK 台账）：
 *
 *   收款方点开卡片 → YECLAIM1:<base64url(JSON)> → 付款方 apply() 记本地状态
 *   → RefreshBus.MESSAGE 刷新聊天页 → 卡片显示「对方已领取」
 *
 * 报文 canonical base64 校验 + 来源/目标账号校验，非法内容直接丢弃；
 * 不产生真实资金动作，钱包在途台账仍由 TransferLedger / YECT1 负责。
 */
public final class YecClaimReceipt {

    public static final String PREFIX = "YECLAIM1:";
    private static final String PREF = "yec_claim_v1";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private YecClaimReceipt() {}

    /** 构造领取回执：no 为转账/红包单号，与会话卡片 extra 同源 */
    public static String build(String type, String no, String from, String to) {
        if (type == null || no == null || no.isEmpty() || from == null || to == null) return "";
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1).put("t", cut(type, 16)).put("no", cut(no, 64))
             .put("from", cut(from, 64)).put("to", cut(to, 64))
             .put("at", System.currentTimeMillis());
            return PREFIX + Base64.encodeToString(o.toString().getBytes(UTF8),
                    Base64.URL_SAFE | Base64.NO_WRAP);
        } catch (Throwable t) { return ""; }
    }

    /** 收款方点开卡片后调用：向付款方发回执 */
    public static boolean sendClaim(Context c, String payer, String type, String no) {
        if (c == null || payer == null || payer.isEmpty() || no == null || no.isEmpty()) return false;
        try {
            String me = com.yuegchat.app.utils.SessionManager.getInstance(c).getAccountId();
            String body = build(type, no, me, payer);
            if (body.isEmpty()) return false;
            boolean ok = YecSend.submitControl(c, payer, body);
            if (ok) {
                // 本机也记一份，避免回执在途时自己这侧的卡片状态不一致
                mark(c, no);
                com.yuegchat.app.core.RefreshBus.emit(
                        com.yuegchat.app.core.RefreshBus.MESSAGE);
            }
            return ok;
        } catch (Throwable t) { return false; }
    }

    /** 付款方收到回执：校验来源/目标后记状态并刷新页面 */
    public static String apply(Context c, String from, String body) {
        if (c == null || body == null || !body.startsWith(PREFIX)) return "";
        try {
            String p = body.substring(PREFIX.length());
            byte[] b = Base64.decode(p, Base64.URL_SAFE);
            if (!Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_WRAP).equals(p))
                return "领取回执非规范编码";
            JSONObject o = new JSONObject(new String(b, UTF8));
            if (o.optInt("v", 0) != 1) return "领取回执版本不支持";
            String me = com.yuegchat.app.utils.SessionManager.getInstance(c).getAccountId();
            if (!me.equals(o.optString("to", ""))) return "领取回执目标不是本机";
            if (from != null && !from.isEmpty()
                    && !from.equals(o.optString("from", ""))) return "领取回执来源不匹配";
            String no = o.optString("no", "");
            if (no.isEmpty()) return "领取回执缺单号";
            mark(c, no);
            com.yuegchat.app.core.RefreshBus.emit(com.yuegchat.app.core.RefreshBus.MESSAGE);
            try { com.yuegchat.app.yec.YecStore.get().commitQuiet(
                    com.yuegchat.app.yec.YecStore.MESSAGE); } catch (Throwable ignored) {}
            return "对方已领取";
        } catch (Throwable t) { return "领取回执解析失败"; }
    }

    private static void mark(Context c, String no) {
        try {
            prefs(c).edit().putBoolean("claim_" + no, true)
                    .putLong("claim_at_" + no, System.currentTimeMillis()).apply();
        } catch (Throwable ignored) {}
    }

    /** 卡片渲染查状态：对方是否已领取 */
    public static boolean claimed(Context c, String no) {
        if (c == null || no == null || no.isEmpty()) return false;
        try { return prefs(c).getBoolean("claim_" + no, false); }
        catch (Throwable t) { return false; }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static String cut(String s, int n) {
        if (s == null) return "";
        return s.length() > n ? s.substring(0, n) : s;
    }

    public static String status() {
        return "YEC 领取回执 · YECLAIM1 canonical 校验 · 不落气泡不弹通知 · 卡片状态同源";
    }

    /** 自检：纯契约 + 本地编解码往返，不读设备、不发报文 */
    public static boolean selfTest() {
        String s = build("transfer", "NO-UNIT-1", "A", "B");
        try {
            byte[] b = Base64.decode(s.substring(PREFIX.length()), Base64.URL_SAFE);
            JSONObject o = new JSONObject(new String(b, UTF8));
            return s.startsWith(PREFIX) && o.optInt("v") == 1
                    && "NO-UNIT-1".equals(o.optString("no"))
                    && "B".equals(o.optString("to"))
                    && build("transfer", "", "A", "B").isEmpty()
                    && status().contains("领取回执");
        } catch (Throwable t) { return false; }
    }
}
