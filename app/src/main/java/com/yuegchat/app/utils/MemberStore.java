package com.yuegchat.app.utils;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.database.DatabaseHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 会员系统业务层（1.0.21）：等级 / 经验 / 每日签到 / 积分兑换套餐 / 权益矩阵 / 开通记录。
 *
 * 本地版无真实扣费：VIP 套餐用每日签到与活跃获得的「积分」兑换，
 * 全部状态存本机 SQLite，可由云端后端同步快照。
 */
public final class MemberStore {

    public static final String VIP_NONE = "普通用户";
    public static final String VIP_MONTH = "月度会员";
    public static final String VIP_SEASON = "季度会员";
    public static final String VIP_YEAR = "年度会员";

    public static final class Plan {
        public final String name, label; public final int days, cost;
        Plan(String n, String l, int d, int c) { name = n; label = l; days = d; cost = c; }
    }
    /** 套餐表：等级越高兑换成本不变、赠送积分越多（等级权益） */
    public static final Plan[] PLANS = {
            new Plan(VIP_MONTH, "30 天 · 200 积分", 30, 200),
            new Plan(VIP_SEASON, "90 天 · 500 积分", 90, 500),
            new Plan(VIP_YEAR, "365 天 · 1600 积分", 365, 1600)
    };

    private static final int[] LEVEL_EXP = {0, 60, 200, 500, 1000, 1800, 3000, 5000};
    private static final String[] LEVEL_NAME = {"Lv.1 新芽", "Lv.2 新芽+", "Lv.3 星辉", "Lv.4 星辉+",
            "Lv.5 月光", "Lv.6 月光+", "Lv.7 曜日", "Lv.8 曜日·传说"};

    private final Context ctx;
    private final DatabaseHelper db;
    private final String account;

    private MemberStore(Context c) {
        ctx = c.getApplicationContext();
        db = DatabaseHelper.getInstance(ctx);
        account = SessionManager.getInstance(ctx).getAccountId();
        ensure();
    }
    private static volatile MemberStore INSTANCE;
    public static MemberStore get(Context c) {
        if (INSTANCE == null) synchronized (MemberStore.class) {
            if (INSTANCE == null) INSTANCE = new MemberStore(c);
        }
        return INSTANCE;
    }

    private SQLiteDatabase w() { return db.getWritableDatabase(); }
    private SQLiteDatabase r() { return db.getReadableDatabase(); }

    public void ensure() {
        if (account == null || account.isEmpty()) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put("level", 1); cv.put("exp", 0); cv.put("vip_type", VIP_NONE);
            cv.put("expire_at", 0); cv.put("auto_renew", 0); cv.put("opened_at", 0);
            cv.put("last_sign", 0);
            w().insertWithOnConflict("member_state", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        } catch (Throwable ignored) {}
    }

    private int intVal(String col, int def) {
        Cursor c = r().rawQuery("SELECT " + col + " FROM member_state WHERE account=?", new String[]{account});
        try { return c.moveToFirst() ? c.getInt(0) : def; }
        catch (Throwable t) { return def; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }
    private long longVal(String col) {
        Cursor c = r().rawQuery("SELECT " + col + " FROM member_state WHERE account=?", new String[]{account});
        try { return c.moveToFirst() ? c.getLong(0) : 0L; }
        catch (Throwable t) { return 0L; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }
    private String strVal(String col, String def) {
        Cursor c = r().rawQuery("SELECT " + col + " FROM member_state WHERE account=?", new String[]{account});
        try { String v = c.moveToFirst() ? c.getString(0) : null; return v == null ? def : v; }
        catch (Throwable t) { return def; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }
    private void set(String col, Object v) {
        try {
            ContentValues cv = new ContentValues();
            if (v instanceof Integer) cv.put(col, (Integer) v);
            else if (v instanceof Long) cv.put(col, (Long) v);
            else cv.put(col, String.valueOf(v));
            w().update("member_state", cv, "account=?", new String[]{account});
        } catch (Throwable ignored) {}
    }

    public int level() { return intVal("level", 1); }
    public int exp() { return intVal("exp", 0); }
    public String levelName() { return LEVEL_NAME[Math.max(0, Math.min(level() - 1, LEVEL_NAME.length - 1))]; }
    public String vipType() {
        String v = strVal("vip_type", VIP_NONE);
        if (!VIP_NONE.equals(v) && expireAt() > 0 && expireAt() < System.currentTimeMillis()) {
            set("vip_type", VIP_NONE); return VIP_NONE;   // 惰性过期
        }
        return v;
    }
    public boolean isVip() { return !VIP_NONE.equals(vipType()); }
    public long expireAt() { return longVal("expire_at"); }
    public String expireText() {
        long t = expireAt();
        return t <= 0 ? "未开通" : new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date(t));
    }
    public long lastSign() { return longVal("last_sign"); }

    /** 下一等级所需经验与当前进度（0~1） */
    public int nextExp() {
        int lv = level();
        return lv >= LEVEL_EXP.length ? LEVEL_EXP[LEVEL_EXP.length - 1] : LEVEL_EXP[lv];
    }
    public int levelBase() { return LEVEL_EXP[Math.max(0, Math.min(level() - 1, LEVEL_EXP.length - 1))]; }
    public float progress() {
        int base = levelBase(), next = nextExp();
        if (next <= base) return 1f;
        return Math.max(0f, Math.min(1f, (exp() - base) / (float) (next - base)));
    }

    public boolean addExp(int n) {
        if (n <= 0) return false;
        int e = exp() + n, lv = level();
        while (lv < LEVEL_EXP.length && e >= LEVEL_EXP[lv]) lv++;
        set("exp", e); set("level", lv);
        RefreshBus.emit(RefreshBus.ALL);
        return true;
    }

    private static long dayStart(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public boolean signedToday() { return dayStart(lastSign()) == dayStart(System.currentTimeMillis()); }

    /** 每日签到：积分 + 经验，会员双倍；同一自然日只发一次 */
    public int signIn() {
        if (signedToday()) return 0;
        int bonus = isVip() ? 20 : 10;
        int exp = isVip() ? 20 : 10;
        if (!WalletStore.get(ctx).addPoints(bonus)) return 0;
        addExp(exp);
        set("last_sign", System.currentTimeMillis());
        RefreshBus.emit(RefreshBus.ALL);
        return bonus;
    }

    /** 用积分兑换套餐；积分不足返回 false，绝不产生真实扣费 */
    public boolean openVip(Plan plan) {
        if (plan == null) return false;
        WalletStore ws = WalletStore.get(ctx);
        if (ws.points() < plan.cost) return false;
        if (!ws.addPoints(-plan.cost)) return false;
        long base = Math.max(System.currentTimeMillis(), isVip() ? expireAt() : 0);
        long exp = base + plan.days * 86400000L;
        set("vip_type", plan.name); set("expire_at", exp);
        set("opened_at", System.currentTimeMillis());
        addExp(plan.days / 3 + 10);
        String no = WalletStore.newTradeNo();
        try {
            ContentValues cv = new ContentValues();
            cv.put("account", account); cv.put("plan", plan.name);
            cv.put("days", plan.days); cv.put("cost_points", plan.cost);
            cv.put("ts", System.currentTimeMillis()); cv.put("trade_no", no); cv.put("status", "完成");
            w().insert("member_orders", null, cv);
        } catch (Throwable ignored) {}
        RefreshBus.emit(RefreshBus.ALL);
        return true;
    }

    public Cursor orders() {
        try {
            return r().rawQuery("SELECT * FROM member_orders WHERE account=? ORDER BY ts DESC LIMIT 50",
                    new String[]{account});
        } catch (Throwable t) { return null; }
    }

    /** 权益矩阵：等级权益常开，VIP 权益按状态 */
    public List<String[]> rights() {
        List<String[]> l = new ArrayList<String[]>();
        int lv = level(); boolean vip = isVip();
        l.add(new String[]{"主题配色 / 圆角 / 字号", "已开放", "全部装扮本地可用"});
        l.add(new String[]{"消息气泡 / 引用 / 撤回", "已开放", "聊天增强全量可用"});
        l.add(new String[]{"钱包 / 账单 / 收款码", "已开放", "本地记账，不结算"});
        l.add(new String[]{"云端数据同步", "已开放", "需配置云端后端地址"});
        l.add(new String[]{"签到双倍积分", vip ? "生效" : "会员专属", vip ? "每日 +20 积分" : "当前 +10 积分"});
        l.add(new String[]{"等级徽章展示", vip ? "生效" : "会员专属", levelName()});
        l.add(new String[]{"装扮云端备份", vip ? "生效" : "等级 Lv.4", lv >= 4 ? "等级已达成" : "继续签到升级"});
        return l;
    }

    /** 供云端快照导出：会员状态 JSON 字段 */
    public String stateJson() {
        try {
            return new org.json.JSONObject()
                    .put("level", level()).put("exp", exp()).put("vipType", vipType())
                    .put("expireAt", expireAt()).put("lastSign", lastSign()).toString();
        } catch (Throwable t) { return "{}"; }
    }
}
