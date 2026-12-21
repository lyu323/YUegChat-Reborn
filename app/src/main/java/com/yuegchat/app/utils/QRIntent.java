package com.yuegchat.app.utils;

import android.app.Activity;
import android.content.Intent;

import com.yuegchat.app.core.Router;
import com.yuegchat.app.data.DataHub;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.net.Handshake;
import com.yuegchat.app.ui.UiKit;

/**
 * 二维码统一解析器 + 动作执行：解决「扫出来没有效果」。
 *
 * 旧版 ScanQRActivity 硬编码 teg[0-9]{8,} 账号校验（现账号是 yg + 12 hex），
 * 且 addFriend 先查 accountExists（跨设备账号本机 users 表必然没有），
 * 导致自己生成的加好友码 100% 报「账号格式不正确 / 账号不存在」。
 *
 * 同时支持「可读文本 + 机读行」混合内容：微信 / 浏览器扫码会显示中文说明，
 * 本 App 扫一扫则遍历每一行找机读字段并真正执行动作。
 */
public final class QRIntent {

    public static final int TEXT = 0, ADD_FRIEND = 1, JOIN_GROUP = 2, LOGIN = 3,
            KEY = 4, PAY = 5, HANDSHAKE = 6, ACCOUNT = 7,
            /** 1.0.46：YEC 签名收/付款码；控制报文（不落库、不加好友） */
            PAYMENT = 8, CONTROL = 9;

    public static final class Parsed {
        public int type = TEXT;
        public String account = "", gid = "", key = "", text = "", raw = "";
    }

    private QRIntent() {}

    public static boolean isAccount(String s) {
        return s != null && s.matches("(?i)(yg[0-9a-f]{12}|teg[0-9]{8,})");
    }

    public static boolean isGid(String s) {
        return s != null && s.matches("(?i)g[0-9]{6,12}");
    }

    /** 逐行扫描：任一行命中机读字段即可执行，其余行作为可读说明保留 */
    public static Parsed parse(String raw) {
        Parsed p = new Parsed();
        p.raw = raw == null ? "" : raw.trim();
        // 1.0.46：协议码优先识别，先于 Rust/Java 的「内嵌账号」扫描。
        // 付款码里含 yg 账号串，旧版会被当成加好友码（图三扫码结果错误）。
        for (String line : p.raw.split("\r?\n")) {
            String q = line.trim();
            if (q.startsWith("YEC1PAY:") || q.startsWith("YUEGPAY2:")) {
                p.type = PAYMENT; p.text = q; return p;
            }
            if (q.startsWith("YECT1:") || q.startsWith("YECTA1:")
                    || q.startsWith("YECTR1:") || q.startsWith("YECFR1:")
                    || q.startsWith("YECV1:")
                    || q.startsWith("YECF1:") || q.startsWith("YUEGVOIP1:")
                    || q.startsWith("YECD1:")
                    || q.startsWith(com.yuegchat.app.yec.YecClaimReceipt.PREFIX)) {
                p.type = CONTROL; p.text = q; return p;
            }
        }
        // 主路径：Rust 核心层解析（同一口径，零正则、无 GC 抖动）
        String rs = com.yuegchat.app.core.RustCore.qrParse(p.raw);
        if (rs != null) {
            String[] f = rs.split("\u001F", -1);
            if (f.length == 4) {
                try { p.type = Integer.parseInt(f[0]); } catch (Throwable ignored) {}
                p.account = f[1]; p.gid = f[2]; p.text = f[3];
                if (p.type == KEY) p.key = f[3];
                return p;
            }
        }
        String[] lines = p.raw.split("\\r?\\n");
        for (String line : lines) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            if (s.startsWith("YUEGCHAT_ADD:")) {
                p.type = ADD_FRIEND; p.account = s.substring(13).trim(); return p;
            }
            if (s.toLowerCase().startsWith("yuegchat://add")) {
                int i = s.indexOf("account=");
                if (i >= 0) {
                    p.account = s.substring(i + 8);
                    int amp = p.account.indexOf('&'); if (amp > 0) p.account = p.account.substring(0, amp);
                    p.type = ADD_FRIEND; return p;
                }
            }
            if (s.toLowerCase().startsWith("yuegchat://group")) {
                int i = s.indexOf("gid=");
                if (i >= 0) {
                    p.gid = s.substring(i + 4);
                    int amp = p.gid.indexOf('&'); if (amp > 0) p.gid = p.gid.substring(0, amp);
                    p.type = JOIN_GROUP; return p;
                }
            }
            if (s.startsWith("YUEGSEC:") || s.startsWith("YGE1:")) {
                if (Handshake.isOffer(s) || Handshake.isAck(s)) { p.type = HANDSHAKE; p.text = s; return p; }
                p.type = KEY; p.key = s; return p;
            }
            if (s.startsWith("YUEGCHAT:")) {
                String[] parts = s.split(":");
                if (parts.length >= 2) { p.type = LOGIN; p.account = parts[1]; return p; }
            }
            if (s.startsWith("YUEGPAY:")) { p.type = PAY; p.text = s; return p; }
            // 可读说明里的「账号：xxx」，或任意行内嵌的账号串
            if (s.contains("账号") && (s.contains("：") || s.contains(":"))) {
                String tail = s.substring(s.lastIndexOf(s.contains("：") ? "：" : ":") + 1).trim();
                if (isAccount(tail)) { p.type = ADD_FRIEND; p.account = tail; return p; }
            }
            java.util.regex.Matcher ma = java.util.regex.Pattern
                    .compile("(?i)(yg[0-9a-f]{12}|teg[0-9]{8,}|g[0-9]{6,12})")
                    .matcher(s);
            if (ma.find()) {
                String v = ma.group(1);
                if (isAccount(v)) { p.type = ADD_FRIEND; p.account = v; return p; }
                if (isGid(v)) { p.type = JOIN_GROUP; p.gid = v; return p; }
            }
        }
        p.type = TEXT; p.text = p.raw;
        return p;
    }

    /** 真正执行扫码动作；返回是否已处理 */
    public static boolean apply(final Activity a, final Parsed p) {
        if (a == null || p == null) return false;
        final String me = SessionManager.getInstance(a).getAccountId();
        try {
            switch (p.type) {
                case ADD_FRIEND:
                case ACCOUNT:
                case LOGIN: {
                    final String acc = p.account;
                    if (!isAccount(acc)) { UiKit.toast(a, "账号格式不正确：" + acc); return true; }
                    if (acc.equals(me)) { UiKit.toast(a, "这是自己的二维码"); return true; }
                    DataHub hub = DataHub.get(a);
                    hub.ensureUser(acc, "扫码好友");
                    boolean ok = hub.addFriend(acc, "扫码好友");
                    com.yuegchat.app.ui.CyberDialog.show(a,
                            com.yuegchat.app.core.Icons.FRIENDS, "扫码结果",
                            ok ? "已添加 " + acc + " 为好友，可直接开始聊天。"
                               : acc + " 已是好友，可直接进入聊天。",
                            "去聊天", new Runnable() { @Override public void run() {
                                Intent i = new Intent(a, com.yuegchat.app.activities.ChatActivity.class);
                                i.putExtra(DatabaseHelper.COL_FRIEND_ID, acc);
                                i.putExtra(DatabaseHelper.COL_FRIEND_NAME, "扫码好友");
                                com.yuegchat.app.core.Router.start(a, i);
                            }}, "留在扫码", new Runnable() { @Override public void run() {
                                resumeScan(a);
                            }});
                    return true;
                }
                case JOIN_GROUP: {
                    final String gid = p.gid;
                    if (!isGid(gid)) { UiKit.toast(a, "群号格式不正确：" + gid); return true; }
                    DataHub.get(a).joinGroup(gid);
                    com.yuegchat.app.ui.CyberDialog.show(a,
                            com.yuegchat.app.core.Icons.GROUP, "群邀请",
                            "已加入群 " + gid + "，可进入群聊收发消息（同一 Wi-Fi 下消息会同步）。",
                            "去群聊", new Runnable() { @Override public void run() {
                                Intent i = new Intent(a, com.yuegchat.app.ui.GroupChatActivity.class);
                                i.putExtra("group_id", gid);
                                i.putExtra("group_name", "群 " + gid);
                                com.yuegchat.app.core.Router.start(a, i);
                            }}, "留在扫码", new Runnable() { @Override public void run() {
                                resumeScan(a);
                            }});
                    return true;
                }
                case KEY: {
                    String got = SecureSession.importKeyEx(a, me, p.key);
                    if (got == null) { UiKit.toast(a, "密钥格式不正确"); return true; }
                    DataHub.get(a).ensureUser(got, "会话对象");
                    final String peer = got;
                    com.yuegchat.app.ui.CyberDialog.show(a,
                            com.yuegchat.app.core.Icons.SHIELD, "加密会话密钥",
                            "已与 " + peer + " 建立会话密钥（无需加好友）。\n指纹 "
                                    + SecureSession.fingerprint(SecureSession.key(a, peer)),
                            "去加密通话", new Runnable() { @Override public void run() {
                                Intent i = new Intent(a, com.yuegchat.app.ui.SecureCallActivity.class);
                                i.putExtra("peer", peer); com.yuegchat.app.core.Router.start(a, i);
                            }}, "留在扫码", new Runnable() { @Override public void run() {
                                resumeScan(a);
                            }});
                    return true;
                }
                case HANDSHAKE: {
                    if (Handshake.isOffer(p.text)) {
                        String peer = Handshake.accept(a, p.text);
                        if (peer == null) { UiKit.toast(a, "协商邀请解析失败"); return true; }
                        final String fp = SecureSession.fingerprint(SecureSession.key(a, peer));
                        com.yuegchat.app.ui.CyberDialog.show(a,
                                com.yuegchat.app.core.Icons.SHIELD, "密钥协商邀请",
                                "已与 " + peer + " 建立会话密钥。\n请与对方核对指纹：" + fp,
                                "去加密通话", new Runnable() { @Override public void run() {
                                    Router.go(a, com.yuegchat.app.ui.SecureCallActivity.class);
                                }}, "复制确认包", new Runnable() { @Override public void run() {
                                    UiKit.copy(a, "确认包", Handshake.ack(a, peer));
                                    resumeScan(a);
                                }});
                    } else {
                        UiKit.toast(a, Handshake.ackInfo(p.text));
                        resumeScan(a);
                    }
                    return true;
                }
                case PAYMENT: {
                    return payment(a, p.text);
                }
                case CONTROL: {
                    com.yuegchat.app.ui.CyberDialog.show(a,
                            com.yuegchat.app.core.Icons.QR, "协议内部报文",
                            "这是 YEC 加密系统的内部控制报文（到账通知 / 资料同步 / 媒体元数据 / 呼叫信令），"
                                    + "由 App 在消息通道里自动处理，不需要扫码，也不会添加好友。",
                            "关闭", new Runnable() { @Override public void run() { resumeScan(a); } },
                            null, null);
                    return true;
                }
                case PAY: {
                    showText(a, "付款码（离线信息码）", p.text);
                    return true;
                }
                default:
                    showText(a, "扫码内容", p.text);
                    return true;
            }
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("QRIntent.apply", t);
            UiKit.toast(a, "处理失败：" + t.getClass().getSimpleName());
            return true;
        }
    }

    /** 1.0.46：签名收/付款码的真正动作 —— 不再落到「已是好友，去聊天」 */
    private static boolean payment(final Activity a, final String code) {
        final com.yuegchat.app.utils.WalletStore.PayInfo pi =
                com.yuegchat.app.utils.WalletStore.parsePayCode(code);
        if (!pi.valid()) {
            showText(a, "收付款码无效", pi.error.isEmpty() ? "签名校验未通过或已过期" : pi.error);
            return true;
        }
        final String me = SessionManager.getInstance(a).getAccountId();
        if (pi.account.equals(me)) {
            com.yuegchat.app.ui.CyberDialog.show(a,
                    com.yuegchat.app.core.Icons.CROWN, "自己的收付款码",
                    "这是本机账号生成的码，不需要向自己转账或收款。",
                    "关闭", new Runnable() { @Override public void run() { resumeScan(a); } },
                    null, null);
            return true;
        }
        // 1.0.49 方向修正（用户口径）：
        //  收款码 = 出码方向别人收钱 → 扫码方是付款方，应向出码方付款
        //  付款码 = 出码方向别人付钱 → 扫码方是收款方，应向出码方发起收款
        // 旧版两者完全反了：扫收款码给自己记收入、扫付款码让自己转账给对方。
        boolean payerCode = pi.fen <= 0 && "付款码".equals(pi.note);
        final String title = payerCode ? "对方出示付款码" : "对方请求收款";
        final String msg = payerCode
                ? pi.account + " 已出示付款码（TA 向你付钱）。\n"
                  + "点「填写收款金额」向 TA 发起收款请求，TA 确认后到账通知回传本机入账。"
                : pi.account + " 请求向你收款 ¥"
                  + com.yuegchat.app.utils.WalletStore.yuan(pi.fen)
                  + "。\n点「确认付款」扣本机余额并投递到账通知（不结算）。";
        final String btn = payerCode ? "填写收款金额" : "确认付款";
        com.yuegchat.app.ui.CyberDialog.show(a,
                com.yuegchat.app.core.Icons.CROWN, title, msg,
                btn, new Runnable() { @Override public void run() {
                    android.os.Bundle b = new android.os.Bundle();
                    if (payerCode) b.putString("request_from", pi.account);
                    else b.putString("pay_code", code);
                    com.yuegchat.app.core.Router.go(a,
                            com.yuegchat.app.ui.WalletActivity.class, b);
                }}, "关闭", new Runnable() { @Override public void run() { resumeScan(a); } });
        return true;
    }

    private static void showText(final Activity a, String title, final String text) {
        com.yuegchat.app.ui.CyberDialog.show(a,
                com.yuegchat.app.core.Icons.QR, title,
                (text == null || text.isEmpty() ? "(空内容)" : text)
                        + "\n\n本地版不联网，纯文本码只做展示与复制。",
                "复制内容", new Runnable() { @Override public void run() {
                    UiKit.copy(a, "扫码内容", text);
                }}, "关闭", new Runnable() { @Override public void run() { resumeScan(a); } });
    }

    /** 1.0.47：扫码弹窗关闭后恢复预览与解码，不再定格在最后一张二维码画面 */
    private static void resumeScan(Activity a) {
        try {
            if (a instanceof com.yuegchat.app.activities.CameraScanActivity)
                ((com.yuegchat.app.activities.CameraScanActivity) a).resumeScanning();
        } catch (Throwable ignored) {}
    }

    /** 生成「微信/浏览器能显示文本 + 本 App 能执行动作」的混合内容 */
    public static String readableAdd(String account, String name) {
        // 短可读码由 Rust 核心层生成，控制在 40 字节内（低版本、模块大、通用扫码器可读）
        return com.yuegchat.app.core.RustCore.readableAdd(account, name);
    }

    public static String readableGroup(String gid) {
        return com.yuegchat.app.core.RustCore.readableGroup(gid);
    }
}
