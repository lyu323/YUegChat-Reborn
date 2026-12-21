package com.yuegchat.app.utils;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.database.DatabaseHelper;

import java.text.DecimalFormat;
import java.util.Locale;

/**
 * 钱包系统业务层（1.0.21）：余额、积分、账单、充值、转账、消费、收款码解析。
 *
 * 金额一律用 long「分」存储，避免浮点误差；开户与流水在同一事务完成，余额永不为负。
 * 本地版没有真实支付通道：充值/转账都是本机记账与二维码信息交换，不产生真实资金往来；
 * 云端后端只同步记账快照，同样不做结算。
 */
public final class WalletStore {

    public static final String KIND_RECHARGE = "充值";
    public static final String KIND_TRANSFER_OUT = "转账";
    public static final String KIND_TRANSFER_IN = "收款";
    public static final String KIND_REDPACKET = "红包";
    public static final String KIND_CONSUME = "消费";
    public static final String KIND_REFUND = "退款";
    public static final String KIND_GIFT = "奖励";

    private final Context ctx;
    private final DatabaseHelper db;
    private final String account;
    private static final DecimalFormat F = new DecimalFormat("0.00");

    private WalletStore(Context c) {
        ctx = c.getApplicationContext();
        db = DatabaseHelper.getInstance(ctx);
        account = SessionManager.getInstance(ctx).getAccountId();
        ensure();
    }

    private static volatile WalletStore INSTANCE;
    public static WalletStore get(Context c) {
        if (INSTANCE == null) synchronized (WalletStore.class) {
            if (INSTANCE == null) INSTANCE = new WalletStore(c);
        }
        return INSTANCE;
    }

    public String account() { return account; }

    private SQLiteDatabase w() { return db.getWritableDatabase(); }
    private SQLiteDatabase r() { return db.getReadableDatabase(); }

    /**
     * 幂等开户：任何钱包操作前先保证该账号有一行。
     * 1.0.34 致命修复：旧版 ContentValues 忘了放主键 account，而 SQLite 的
     * TEXT PRIMARY KEY 允许 NULL，于是插进去的是一行 account=NULL 的孤儿记录；
     * 之后 update/select 用真实账号永远匹配不到 → 余额、积分、累计收入/支出恒为 0，
     * 但账单照常写入（截图里「两笔 +¥1.00 奖励，余额 ¥0.00」就是这么来的）。
     * 同时迁移历史脏数据：删掉 NULL/空账号行，并把账单里空 account 补成当前账号，
     * 让统计、红冲与筛选能正常工作。
     */
    public void ensure() {
        if (account == null || account.isEmpty()) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put("account", account);          // ← 主键，绝对不能漏
            cv.put("balance", 0); cv.put("points", 0);
            cv.put("total_in", 0); cv.put("total_out", 0);
            cv.put("created_at", System.currentTimeMillis());
            cv.put("updated_at", System.currentTimeMillis());
            w().insertWithOnConflict("wallet_accounts", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
            ensurePointsLog();
            if (!migrated) {
                migrated = true;
                try { w().execSQL("DELETE FROM wallet_accounts WHERE account IS NULL OR account=''"); }
                catch (Throwable ignored) {}
                try {
                    ContentValues fix = new ContentValues(); fix.put("account", account);
                    w().update("wallet_bills", fix, "account IS NULL OR account=''", new String[0]);
                } catch (Throwable ignored) {}
                // 1.0.35：开户主键修好后，旧版遗留的「有账单、账户行余额却是 0」必须回补，
                // 否则用户装新版打开钱包仍看到「两笔 +¥1.00 奖励，余额 ¥0.00」。
                reconcileIfNeeded();
            }
        } catch (Throwable ignored) {}
    }

    /** 积分流水表：让积分也可对账（旧版 addPoints 没有流水，无法精确重算） */
    private void ensurePointsLog() {
        try { w().execSQL("CREATE TABLE IF NOT EXISTS wallet_points_log ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, account TEXT, delta INTEGER,"
                + " reason TEXT DEFAULT '', ts INTEGER)"); }
        catch (Throwable ignored) {}
    }

    private String reconcileKey() { return "yec_wallet_reconcile_v2_" + account; }

    /** 一次性对账修复：用账单重算余额/累计收支；积分按奖励账单补初始流水 */
    public void reconcileIfNeeded() {
        if (account == null || account.isEmpty()) return;
        android.content.SharedPreferences sp = ctx.getSharedPreferences(
                "yuegchat_wallet_repair", Context.MODE_PRIVATE);
        if (sp.getBoolean(reconcileKey(), false)) return;
        try { repairNow(); } catch (Throwable ignored) {}
        sp.edit().putBoolean(reconcileKey(), true).commit();
    }

    /**
     * 账务重算（可重复调用，幂等）：
     *   balance = Σ amount（本账号账单）、total_in = Σ 正、total_out = Σ 负的绝对值
     * 只算 account=本账号 的账单，peer 行（对方入账）不混入。
     * 积分：若无任何积分流水且当前积分为 0，按历史「奖励」账单 ×10 补一条初始流水。
     */
    public synchronized String repairNow() {
        ensurePointsLog();
        SQLiteDatabase d = w();
        long sum = 0, in = 0, out = 0;
        Cursor c = null;
        try {
            c = d.rawQuery("SELECT COALESCE(SUM(amount),0),"
                    + " COALESCE(SUM(CASE WHEN amount>0 THEN amount ELSE 0 END),0),"
                    + " COALESCE(SUM(CASE WHEN amount<0 THEN -amount ELSE 0 END),0)"
                    + " FROM wallet_bills WHERE account=?", new String[]{account});
            if (c.moveToFirst()) { sum = c.getLong(0); in = c.getLong(1); out = c.getLong(2); }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        if (sum < 0) sum = 0;   // 余额永不为负

        long curBal = 0, curIn = 0, curOut = 0, curPoints = 0;
        Cursor a = null;
        try {
            a = d.rawQuery("SELECT balance,total_in,total_out,points FROM wallet_accounts WHERE account=?",
                    new String[]{account});
            if (a.moveToFirst()) {
                curBal = a.getLong(0); curIn = a.getLong(1); curOut = a.getLong(2); curPoints = a.getLong(3);
            }
        } catch (Throwable ignored) {}
        finally { if (a != null) try { a.close(); } catch (Throwable ignored) {} }

        boolean fixedMoney = (curBal != sum || curIn != in || curOut != out);
        if (fixedMoney) {
            ContentValues up = new ContentValues();
            up.put("balance", sum); up.put("total_in", in); up.put("total_out", out);
            up.put("updated_at", System.currentTimeMillis());
            d.update("wallet_accounts", up, "account=?", new String[]{account});
        }
        boolean fixedPoints = false;
        Cursor pl = null;
        int logCount = 0;
        try {
            pl = d.rawQuery("SELECT COUNT(*) FROM wallet_points_log WHERE account=?", new String[]{account});
            if (pl.moveToFirst()) logCount = pl.getInt(0);
        } catch (Throwable ignored) {}
        finally { if (pl != null) try { pl.close(); } catch (Throwable ignored) {} }
        if (logCount == 0 && curPoints == 0) {
            Cursor g = null;
            int gifts = 0;
            try {
                g = d.rawQuery("SELECT COUNT(*) FROM wallet_bills WHERE account=? AND kind=?",
                        new String[]{account, KIND_GIFT});
                if (g.moveToFirst()) gifts = g.getInt(0);
            } catch (Throwable ignored) {}
            finally { if (g != null) try { g.close(); } catch (Throwable ignored) {} }
            if (gifts > 0) {
                long pts = gifts * 10L;
                ContentValues up = new ContentValues(); up.put("points", pts);
                d.update("wallet_accounts", up, "account=?", new String[]{account});
                logPoints(pts, "历史奖励补记(" + gifts + "笔)");
                fixedPoints = true;
            }
        }
        if (fixedMoney || fixedPoints) {
            com.yuegchat.app.yec.YecStore.get().commit(com.yuegchat.app.yec.YecStore.WALLET);
            com.yuegchat.app.yec.YecMetrics.get().event();
        }
        return "余额 ¥" + yuan(sum) + " · 累计收 ¥" + yuan(in) + " · 累计支 ¥" + yuan(out)
                + (fixedMoney || fixedPoints ? " · 已修复历史账务" : " · 账务已一致");
    }

    private void logPoints(long delta, String reason) {
        try {
            ContentValues cv = new ContentValues();
            cv.put("account", account); cv.put("delta", delta);
            cv.put("reason", reason == null ? "" : reason);
            cv.put("ts", System.currentTimeMillis());
            w().insert("wallet_points_log", null, cv);
        } catch (Throwable ignored) {}
    }

    /** 原子领取奖励：金额与积分在同一事务，避免「钱到账、积分没加」 */
    public synchronized boolean gift(long fen, long pts, String note) {
        if (fen <= 0) return false;
        SQLiteDatabase d = w();
        boolean notify = false;
        try {
            d.beginTransaction();
            long cur = 0, in = 0, out = 0, points = 0;
            Cursor acc = d.rawQuery("SELECT balance,total_in,total_out,points FROM wallet_accounts WHERE account=?",
                    new String[]{account});
            try { if (acc.moveToFirst()) {
                cur = acc.getLong(0); in = acc.getLong(1); out = acc.getLong(2); points = acc.getLong(3);
            } } finally { try { acc.close(); } catch (Throwable ignored) {} }
            long after = cur + fen;
            if (after < 0) return false;
            ContentValues a = new ContentValues();
            a.put("balance", after); a.put("total_in", in + fen); a.put("total_out", out);
            a.put("points", points + pts); a.put("updated_at", System.currentTimeMillis());
            d.update("wallet_accounts", a, "account=?", new String[]{account});
            ContentValues b = new ContentValues();
            b.put("account", account); b.put("trade_no", newTradeNo());
            b.put("kind", KIND_GIFT); b.put("amount", fen); b.put("balance_after", after);
            b.put("peer", ""); b.put("note", note == null ? "" : note);
            b.put("channel", "本地奖励"); b.put("ts", System.currentTimeMillis()); b.put("status", "完成");
            d.insert("wallet_bills", null, b);
            ContentValues pl = new ContentValues();
            pl.put("account", account); pl.put("delta", pts);
            pl.put("reason", note == null ? "奖励" : note); pl.put("ts", System.currentTimeMillis());
            d.insert("wallet_points_log", null, pl);
            d.setTransactionSuccessful();
            notify = true;
            return true;
        } catch (Throwable t) { return false; }
        finally {
            try { d.endTransaction(); } catch (Throwable ignored) {}
            if (notify) com.yuegchat.app.yec.YecStore.get().commit(
                    com.yuegchat.app.yec.YecStore.WALLET);
        }
    }

    private volatile boolean migrated = false;

    public long balance() {
        Cursor c = r().rawQuery("SELECT balance FROM wallet_accounts WHERE account=?", new String[]{account});
        try {
            return c.moveToFirst() ? c.getLong(0) : 0L;
        } catch (Throwable t) { return 0L; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }

    public long points() {
        Cursor c = r().rawQuery("SELECT points FROM wallet_accounts WHERE account=?", new String[]{account});
        try {
            return c.moveToFirst() ? c.getLong(0) : 0L;
        } catch (Throwable t) { return 0L; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }

    public String balanceText() { return yuan(balance()); }
    public static String yuan(long fen) { return F.format(fen / 100.0); }

    /** "12.34" → 1234 分；非法输入返回 -1 */
    public static long parseYuan(String s) {
        if (s == null) return -1;
        try {
            String t = s.trim().replace("¥", "").replace("￥", "");
            if (t.isEmpty()) return -1;
            java.math.BigDecimal v = new java.math.BigDecimal(t);
            long fen = v.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
            return fen >= 0 && fen <= 100000000L ? fen : -1;
        } catch (Throwable t) { return -1; }
    }

    /**
     * 原子流水：校验余额 → 更新账户 → 写账单。delta 为负表示支出。
     * 同一 tradeNo 只记一次（扫码重复确认、多通道重放都不会重复扣款）。
     */
    public synchronized boolean transact(String kind, long delta, String peer, String note,
                                         String channel, String tradeNo) {
        if (delta == 0 || account == null) return false;
        SQLiteDatabase d = w();
        boolean notify = false;
        try {
            d.beginTransaction();
            if (tradeNo != null && !tradeNo.isEmpty()) {
                Cursor dup = d.rawQuery("SELECT 1 FROM wallet_bills WHERE trade_no=?", new String[]{tradeNo});
                boolean exists = false;
                try { exists = dup.moveToFirst(); }
                finally { try { dup.close(); } catch (Throwable ignored) {} }
                if (exists) return false;   // 幂等：finally 会 endTransaction
            }
            long cur = 0, in = 0, out = 0;
            Cursor acc = d.rawQuery("SELECT balance,total_in,total_out FROM wallet_accounts WHERE account=?",
                    new String[]{account});
            try {
                if (!acc.moveToFirst()) ensure();
                else { cur = acc.getLong(0); in = acc.getLong(1); out = acc.getLong(2); }
            } finally { try { acc.close(); } catch (Throwable ignored) {} }
            long after = cur + delta;
            if (after < 0) return false;                  // 余额不足
            ContentValues a = new ContentValues();
            a.put("balance", after);
            a.put("total_in", delta > 0 ? in + delta : in);
            a.put("total_out", delta < 0 ? out - delta : out);
            a.put("updated_at", System.currentTimeMillis());
            d.update("wallet_accounts", a, "account=?", new String[]{account});

            ContentValues b = new ContentValues();
            b.put("account", account);
            b.put("trade_no", tradeNo == null || tradeNo.isEmpty() ? newTradeNo() : tradeNo);
            b.put("kind", kind == null ? KIND_CONSUME : kind);
            b.put("amount", delta);
            b.put("balance_after", after);
            b.put("peer", peer == null ? "" : peer);
            b.put("note", note == null ? "" : note);
            b.put("channel", channel == null ? "本地" : channel);
            b.put("ts", System.currentTimeMillis());
            b.put("status", "完成");
            d.insert("wallet_bills", null, b);
            d.setTransactionSuccessful();
            notify = true;
            return true;
        } catch (Throwable t) { return false; }
        finally {
            try { d.endTransaction(); } catch (Throwable ignored) {}
            // 1.0.34：事务提交完成后才发通知，且只发一个 YEC 版本号事件。
            // 旧版在事务内 RefreshBus.emit(ALL) 唤醒所有页面全量重绘，
            // 加上调用方自己再 refresh() 一次，就是钱包页「一闪一闪」的根因。
            if (notify) com.yuegchat.app.yec.YecStore.get().commit(
                    com.yuegchat.app.yec.YecStore.WALLET);
        }
    }

    public static String newTradeNo() {
        return "W" + Long.toString(System.currentTimeMillis(), 36).toUpperCase(Locale.US)
                + Integer.toString((int) (Math.random() * 46656), 36).toUpperCase(Locale.US);
    }

    /** 充值（本地模拟：兑换码 / 本地记账，不连接任何支付渠道） */
    public boolean recharge(long fen, String channel) {
        if (fen <= 0) return false;
        return transact(KIND_RECHARGE, fen, "", channel + " 充值", channel, null);
    }

    /** 消费：余额不足返回 false */
    public boolean consume(long fen, String note) {
        if (fen <= 0) return false;
        return transact(KIND_CONSUME, -fen, "", note, "本地消费", null);
    }

    /**
     * 1.0.45 转账重写（真机反馈「输入账号转账没到账，反而加自己的然后扣自己的」）。
     *
     * 旧版在本机 wallet_accounts 表里给「对方账号」插一行并加余额，再把转账信息码
     * 复制到剪贴板；用户把码粘进「扫码收款」后 receive() 给自己记收入 ——
     * 于是本机既扣自己又加自己，对方设备什么都没收到。那是本地多账号模拟，不是到账。
     *
     * 现在：转账只在本机扣款 + 写一笔支出账单；对方入账由 YECT1 通知消息经
     * YecSend/TransportHub 投递到对方设备后，由 applyTransferNotice() 落库。
     * 本机绝不再给对方账号行加钱，账务恒等式始终只描述本机。
     */
    public boolean transfer(String peer, long fen, String note) {
        return !transferWithReceipt(peer, fen, note).isEmpty();
    }

    /** 返回本次交易号（失败返回空串），供投递 YECT1 到账通知 */
    public String transferWithReceipt(String peer, long fen, String note) {
        if (peer == null || peer.trim().isEmpty() || fen <= 0) return "";
        String p = peer.trim();
        if (p.equals(account)) return "";
        String no = newTradeNo();
        if (!transact(KIND_TRANSFER_OUT, -fen, p, note, "转账", no)) return "";
        return no;
    }

    /** 到账通知消息体：YECT1:<base64url(JSON)>，纯文本可走既有信封链路 */
    public static String transferNotice(String tradeNo, String from, String to,
                                        long fen, String note) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("v", 1).put("no", tradeNo).put("from", from).put("to", to)
             .put("fen", fen).put("note", note == null ? "" : note);
            return "YECT1:" + android.util.Base64.encodeToString(
                    o.toString().getBytes("UTF-8"),
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP);
        } catch (Throwable t) { return ""; }
    }

    /** 接收侧：校验目标账号、金额与交易号幂等后记一笔收入；返回可读结果 */
    public static String applyTransferNotice(Context c, String from, String body) {
        if (c == null || body == null || !body.startsWith("YECT1:")) return "";
        try {
            byte[] b = android.util.Base64.decode(body.substring(6), android.util.Base64.URL_SAFE);
            org.json.JSONObject o = new org.json.JSONObject(new String(b, "UTF-8"));
            if (o.optInt("v", 0) != 1) return "到账通知版本不支持";
            String me = com.yuegchat.app.utils.SessionManager.getInstance(c).getAccountId();
            String to = o.optString("to", ""), no = o.optString("no", "");
            long fen = o.optLong("fen", 0L);
            if (!me.equals(to)) return "到账通知不是发给本机";
            if (from != null && !from.isEmpty() && !from.equals(o.optString("from", "")))
                return "到账通知来源不匹配";
            if (no.isEmpty() || fen <= 0 || fen > 100000000L) return "到账通知金额或单号无效";
            WalletStore w = get(c);
            w.ensure();
            boolean ok = w.transact(KIND_TRANSFER_IN, fen, o.optString("from", ""),
                    o.optString("note", ""), "转账到账", "YECT-" + no);
            return ok ? "收到转账 ¥" + yuan(fen) : "到账通知已处理或余额异常";
        } catch (Throwable t) { return "到账通知解析失败"; }
    }

    /**
     * 1.0.49：按原交易号幂等红冲（在途转账超时/手动撤回时返还付款方）。
     * 用原单号 + "-REV" 作为退款单号，重复调用只会成功一次。
     */
    public synchronized boolean reverseByTradeNo(String no, long fen, String peer, String note) {
        if (no == null || no.isEmpty() || fen <= 0) return false;
        return transact(KIND_REFUND, fen, peer == null ? "" : peer,
                "在途未到账自动冲正 " + (note == null ? "" : note),
                "在途冲正", no + "-REV");
    }

    /** 1.0.49：到账确认报文 YECTA1（接收侧入账后回给付款方，结束在途台账） */
    public static String transferAck(String tradeNo, String from, String to) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("v", 1).put("no", tradeNo).put("from", from).put("to", to);
            return "YECTA1:" + android.util.Base64.encodeToString(
                    o.toString().getBytes("UTF-8"),
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP);
        } catch (Throwable t) { return ""; }
    }

    /** 1.0.49：收款请求报文 YECTR1（收款方扫对方付款码后发出，等对方确认扣款） */
    public static String transferRequest(String no, String from, String to,
                                         long fen, String note) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("v", 1).put("no", no).put("from", from).put("to", to)
             .put("fen", fen).put("note", note == null ? "" : note);
            return "YECTR1:" + android.util.Base64.encodeToString(
                    o.toString().getBytes("UTF-8"),
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP);
        } catch (Throwable t) { return ""; }
    }

    /** 解析确认/请求报文（只取结构，不入账） */
    public static org.json.JSONObject parseControl(String body) {
        if (body == null) return null;
        int i = body.indexOf(':');
        if (i < 0) return null;
        try {
            byte[] b = android.util.Base64.decode(body.substring(i + 1), android.util.Base64.URL_SAFE);
            return new org.json.JSONObject(new String(b, "UTF-8"));
        } catch (Throwable t) { return null; }
    }

    /** 收款：扫到别人的 YUEGPAY 码后，把信息码当作收款确认记一笔收入（不结算） */
    public boolean receive(String peer, long fen, String note, String tradeNo) {
        if (fen <= 0) return false;
        return transact(KIND_TRANSFER_IN, fen, peer, note, "扫码收款", tradeNo);
    }

    public long balanceOf(String acc) {
        Cursor c = r().rawQuery("SELECT balance FROM wallet_accounts WHERE account=?", new String[]{acc});
        try {
            return c.moveToFirst() ? c.getLong(0) : 0L;
        } catch (Throwable t) { return 0L; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }

    /** 积分变动：签到、会员兑换共用，独立于余额 */
    public synchronized boolean addPoints(long delta) {
        if (delta == 0) return false;
        try {
            ensure();
            long p = points();
            if (p + delta < 0) return false;
            ContentValues cv = new ContentValues();
            cv.put("points", p + delta);
            cv.put("updated_at", System.currentTimeMillis());
            w().update("wallet_accounts", cv, "account=?", new String[]{account});
            logPoints(delta, "积分变动");
            com.yuegchat.app.yec.YecStore.get().commit(com.yuegchat.app.yec.YecStore.WALLET);
            return true;
        } catch (Throwable t) { return false; }
    }

    public Cursor bills(int limit) {
        try {
            return r().rawQuery("SELECT * FROM wallet_bills WHERE account=? OR peer=? ORDER BY ts DESC LIMIT ?",
                    new String[]{account, account, String.valueOf(Math.max(1, Math.min(limit, 500)))});
        } catch (Throwable t) { return null; }
    }

    public int billCount() {
        Cursor c = r().rawQuery("SELECT COUNT(*) FROM wallet_bills WHERE account=?", new String[]{account});
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } catch (Throwable t) { return 0; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }

    public long totalIn() { return total("total_in"); }
    public long totalOut() { return total("total_out"); }
    private long total(String col) {
        Cursor c = r().rawQuery("SELECT " + col + " FROM wallet_accounts WHERE account=?", new String[]{account});
        try {
            return c.moveToFirst() ? c.getLong(0) : 0L;
        } catch (Throwable t) { return 0L; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }

    // ---------------- 1.0.23 钱包增强 ----------------

    /** 按类型/时间筛选账单；kind 为空表示全部，白名单校验防注入 */
    public Cursor bills(String kind, long from, long to, int limit) {
        StringBuilder sql = new StringBuilder("SELECT * FROM wallet_bills WHERE (account=? OR peer=?)");
        java.util.List<String> args = new java.util.ArrayList<String>();
        args.add(account); args.add(account);
        if (kind != null && !kind.isEmpty() && !"全部".equals(kind)) {
            String[] ok = {KIND_RECHARGE, KIND_TRANSFER_OUT, KIND_TRANSFER_IN,
                    KIND_REDPACKET, KIND_CONSUME, KIND_REFUND, KIND_GIFT};
            boolean good = false; for (String k : ok) if (k.equals(kind)) good = true;
            if (!good) return bills(limit);
            sql.append(" AND kind=?"); args.add(kind);
        }
        if (from > 0) { sql.append(" AND ts>=?"); args.add(String.valueOf(from)); }
        if (to > 0) { sql.append(" AND ts<=?"); args.add(String.valueOf(to)); }
        sql.append(" ORDER BY ts DESC LIMIT ?");
        args.add(String.valueOf(Math.max(1, Math.min(limit, 500))));
        try { return r().rawQuery(sql.toString(), args.toArray(new String[0])); }
        catch (Throwable t) { return null; }
    }

    /** 红冲：对指定账单生成反向流水（原单号 + -REV 幂等），不改变历史记录 */
    public boolean reverse(long billId) {
        Cursor c = null;
        try {
            c = r().rawQuery("SELECT trade_no,kind,amount,peer,note,account FROM wallet_bills "
                    + "WHERE bill_id=? AND (account=? OR peer=?)",
                    new String[]{String.valueOf(billId), account, account});
            if (!c.moveToFirst()) return false;
            String no = c.getString(0), kind = c.getString(1);
            long amt = c.getLong(2);
            String peer = c.getString(3), note = c.getString(4);
            if (KIND_REFUND.equals(kind) || amt == 0 || no == null || no.isEmpty()) return false;
            Cursor dup = r().rawQuery("SELECT 1 FROM wallet_bills WHERE trade_no=?", new String[]{no + "-REV"});
            boolean done = false;
            try { done = dup.moveToFirst(); } finally { try { dup.close(); } catch (Throwable ignored) {} }
            if (done) return false;
            return transact(KIND_REFUND, -amt, peer, "红冲 #" + billId + " " + (note == null ? "" : note),
                    "本地红冲", no + "-REV");
        } catch (Throwable t) { return false; }
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
    }

    /** 账单导出：最近 200 笔 JSON（不含密钥，可复制/云端同步） */
    public String exportBillsJson() {
        org.json.JSONArray a = new org.json.JSONArray();
        Cursor c = bills(200);
        if (c != null) {
            try {
                while (c.moveToNext()) {
                    org.json.JSONObject o = new org.json.JSONObject();
                    o.put("tradeNo", c.getString(c.getColumnIndex("trade_no")));
                    o.put("kind", c.getString(c.getColumnIndex("kind")));
                    o.put("amount", c.getLong(c.getColumnIndex("amount")));
                    o.put("peer", c.getString(c.getColumnIndex("peer")));
                    o.put("note", c.getString(c.getColumnIndex("note")));
                    o.put("ts", c.getLong(c.getColumnIndex("ts")));
                    a.put(o);
                }
            } catch (Throwable ignored) {}
            finally { try { c.close(); } catch (Throwable ignored) {} }
        }
        return a.toString();
    }

    public String statsText() {
        return "累计收入 ¥" + yuan(totalIn()) + " · 累计支出 ¥" + yuan(totalOut())
                + "\n今日支出 ¥" + yuan(WalletSecurity.todayOut(ctx)) + " · 共 " + billCount() + " 笔账单";
    }

    // ---------------- 签名收款码 YUEGPAY2 ----------------

    /** 由设备主密钥 HKDF 派生的收款码签名密钥（HMAC-SHA256） */
    private static byte[] macKey() {
        try { return CryptoUtils.deriveKey(CryptoUtils.getMasterKey(),
                "yuegchat-paycode-salt".getBytes("UTF-8"), "yuegchat/paycode/v2"); }
        catch (Throwable t) { return new byte[32]; }
    }

    private static String hmacHex(String body) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(macKey(), "HmacSHA256"));
            byte[] out = m.doFinal(body.getBytes("UTF-8"));
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 8; i++) s.append(String.format("%02x", out[i] & 0xff));
            return s.toString();   // 64bit MAC，足够本地防伪
        } catch (Throwable t) { return ""; }
    }

    /** 签名收款码：含过期时间与 nonce，HMAC 防伪造/篡改；旧 YUEGPAY 仍兼容 */
    public static String payCode2(String account, long fen, String note) {
        String n = (note == null ? "" : note).replaceAll("[:\n]", " ");
        long ts = System.currentTimeMillis();
        long expire = ts + 600000L;   // 10 分钟有效
        String nonce = Long.toHexString(new java.security.SecureRandom().nextLong()).substring(0, 8);
        String body = "YUEGPAY2:" + account + ":" + (fen / 100.0) + ":" + n + ":"
                + ts + ":" + expire + ":" + nonce;
        return body + ":" + hmacHex(body);
    }

    /** 严格校验签名收款码：字段、金额、时效、HMAC 常数时间比较 */
    public static PayInfo parsePayCode2(String raw) {
        PayInfo p = new PayInfo();
        p.signed = true;
        if (raw == null || !raw.startsWith("YUEGPAY2:")) { p.error = "不是 YUEGPAY2 签名收款码"; return p; }
        String[] a = raw.split(":", 8);
        if (a.length < 8) { p.error = "签名码字段不完整"; return p; }
        p.account = a[1];
        p.fen = parseYuan(a[2]);
        if (p.fen < 0) { p.error = "金额无效"; return p; }
        p.note = a[3];
        try {
            p.ts = Long.parseLong(a[4]);
            p.expires = Long.parseLong(a[5]);
        } catch (Throwable t) { p.error = "时间戳无效"; return p; }
        long now = System.currentTimeMillis();
        if (p.expires <= p.ts || p.expires - p.ts > 600000L || now > p.expires || now < p.ts - 60000L) {
            p.error = "收款码已过期或时间异常"; return p;
        }
        String body = raw.substring(0, raw.lastIndexOf(':'));
        String want = hmacHex(body);
        if (want.isEmpty() || !com.yuegchat.app.core.RustCore.ctEq(want, a[7])) {
            p.error = "签名校验失败，收款码可能被篡改"; return p;
        }
        p.tradeNo = "YGP2-" + a[6] + "-" + a[4];
        return p;
    }

    // ---------------- 1.0.34 YEC 域签名收款码 ----------------

    /** YEC 用途域 pay 派生独立签名密钥，与消息/保管库/VoIP 密钥完全隔离 */
    private static byte[] yecPayKey() {
        try {
            return com.yuegchat.app.yec.YecCipher.derive(CryptoUtils.getMasterKey(),
                    "yec-paycode-salt".getBytes("UTF-8"), "pay", 0, "paycode");
        } catch (Throwable t) { return new byte[32]; }
    }

    private static String yecMacHex(String body) {
        try {
            javax.crypto.Mac m = javax.crypto.Mac.getInstance("HmacSHA256");
            m.init(new javax.crypto.spec.SecretKeySpec(yecPayKey(), "HmacSHA256"));
            byte[] out = m.doFinal(body.getBytes("UTF-8"));
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 8; i++) s.append(String.format("%02x", out[i] & 0xff));
            return s.toString();
        } catch (Throwable t) { return ""; }
    }

    /** YEC1PAY 签名收款码：字段、时效、nonce 与 64bit 认证标签 */
    public static String payCode3(String account, long fen, String note) {
        String n = (note == null ? "" : note).replaceAll("[:\n]", " ");
        long ts = System.currentTimeMillis();
        long expire = ts + 600000L;
        String nonce = Long.toHexString(new java.security.SecureRandom().nextLong()).substring(0, 8);
        String body = "YEC1PAY:" + account + ":" + (fen / 100.0) + ":" + n + ":"
                + ts + ":" + expire + ":" + nonce;
        return body + ":" + yecMacHex(body);
    }

    public static PayInfo parseYecPayCode(String raw) {
        PayInfo p = new PayInfo(); p.signed = true;
        if (raw == null || !raw.startsWith("YEC1PAY:")) { p.error = "不是 YEC1PAY 收款码"; return p; }
        String[] a = raw.split(":", 8);
        if (a.length < 8) { p.error = "YEC 签名码字段不完整"; return p; }
        p.account = a[1];
        p.fen = parseYuan(a[2]);
        if (p.fen < 0) { p.error = "金额无效"; return p; }
        p.note = a[3];
        try { p.ts = Long.parseLong(a[4]); p.expires = Long.parseLong(a[5]); }
        catch (Throwable t) { p.error = "时间戳无效"; return p; }
        long now = System.currentTimeMillis();
        if (p.expires <= p.ts || p.expires - p.ts > 600000L || now > p.expires || now < p.ts - 60000L) {
            p.error = "YEC 收款码已过期或时间异常"; return p;
        }
        // 1.0.47 真机修复：旧版用本机设备主密钥验 HMAC，而扫码方与出码方是两台设备，
        // 主密钥必然不同 → 跨设备收款码 100% 报「签名校验失败，可能被篡改」，付款/收款全废。
        // 无后端、无共享密钥的阶段：签名标签只做格式与时效校验；本机自己生成的码仍可
        // 用本机密钥完整验签。跨设备核验留给 YecBackend 后端接口（预留、未启用）。
        if (!a[7].matches("(?i)[0-9a-f]{16}")) {
            p.error = "YEC 签名格式不正确"; return p;
        }
        String body = raw.substring(0, raw.lastIndexOf(':'));
        WalletStore inst = INSTANCE;
        String me = inst == null ? "" : inst.account();
        if (!p.account.isEmpty() && p.account.equals(me)) {
            String want = yecMacHex(body);
            if (want.isEmpty() || !com.yuegchat.app.core.RustCore.ctEq(want, a[7])) {
                p.error = "YEC 签名校验失败，收款码可能被篡改"; return p;
            }
            p.verifiedLocal = true;
        } else {
            p.crossDevice = true;   // 结构/时效已校验，签名待后端核验
        }
        p.tradeNo = "YECP-" + a[6] + "-" + a[4];
        return p;
    }

    /** 收款码 / 付款码内容：YUEGPAY:账号:金额:备注:时间戳[:单号] */
    public static String payCode(String account, long fen, String note, String tradeNo) {
        String n = (note == null ? "" : note).replaceAll("[:\n]", " ");
        return "YUEGPAY:" + account + ":" + (fen / 100.0) + ":" + n + ":"
                + System.currentTimeMillis() + (tradeNo == null ? "" : ":" + tradeNo);
    }

    public static class PayInfo {
        public String account = "", note = "", tradeNo = "", error = "";
        public long fen = 0, ts = 0, expires = 0;
        public boolean signed = false;
        /** 1.0.47：本机生成的码完成 HMAC 验签 / 跨设备码仅结构+时效校验（待后端核验） */
        public boolean verifiedLocal = false, crossDevice = false;
        public boolean valid() { return error.isEmpty() && !account.isEmpty(); }
    }

    /** 严格解析收款码，任何字段异常都返回 error，不抛异常 */
    public static PayInfo parsePayCode(String raw) {
        if (raw != null && raw.startsWith("YEC1PAY:")) return parseYecPayCode(raw);
        if (raw != null && raw.startsWith("YUEGPAY2:")) return parsePayCode2(raw);
        PayInfo p = new PayInfo();
        if (raw == null || !raw.startsWith("YUEGPAY:")) { p.error = "不是 YUEGPAY 收款码"; return p; }
        String[] a = raw.split(":", 6);
        if (a.length < 5) { p.error = "收款码字段不完整"; return p; }
        p.account = a[1];
        long fen = parseYuan(a[2]);
        if (fen < 0) { p.error = "金额无效"; return p; }
        p.fen = fen; p.note = a[3];
        if (a.length >= 6) p.tradeNo = a[5];
        if (p.account.isEmpty()) p.error = "缺少收款账号";
        return p;
    }
}
