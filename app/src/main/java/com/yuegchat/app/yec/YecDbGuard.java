package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 1.0.54 · 本地库完整性校验（YEC × YU盾 双系统共同背书）。
 *
 * 背景：root 设备可直接改写 /data/user/0/com.yuegchat.app/databases/yuegchat.db
 * （图五），也能改 shared_prefs 里的台账/会话设置。旧版所有本地库都是"裸"的，
 * 没有任何完整性凭据，改完 App 照常读取，用户无从察觉。
 *
 * 做法（全部走既有 YEC 组件，不引入新依赖）：
 *  · 作用域：SQLite 主库文件 + 8 张关键表的逐行 canonical 摘要
 *    + 6 份"数据库类"本地存储（转账台账/离线队列/收件去重/主密钥密文/会话设置/聊天信息）
 *  · 基线：每个作用域的摘要组成 JSON，用 YecKeyVault 的 Keystore 主密钥做 HMAC-SHA256。
 *    root 能改库文件，但拿不到 TEE 里的主密钥 → 无法伪造基线签名
 *  · 双锚：基线同时写 prefs 与私有文件锚点；删掉任一处会被判「基线被移除」，
 *    避免 root 直接删掉 yec_db_guard.xml 让 init 静默重基线
 *  · 合法写入：YecStore.commit/commitCritical/commitQuiet 之后异步重基线，
 *    所有经 YEC 版本总线的写入都会自动进入新一轮基线
 *  · 异常：verify 打印不符的作用域名，写 YecMetrics + YU盾 报告 + 会话/自检页提示，
 *    提供「重新建立校验基线」按钮消除误报（本机合法写入未登记的情况），绝不阻断业务
 *
 * 边界：本机能显著提升篡改成本并让篡改可见，但拥有本 App 进程注入能力的 root
 * 仍可在运行时绕过校验；这是启发式完整性，不是硬件级防篡改保证。
 */
public final class YecDbGuard {

    private static final String PREF = "yec_db_guard";
    private static final String K_SIG = "sig", K_SCOPES = "scopes", K_AT = "at",
            K_VIOLATION = "violation", K_DETAIL = "detail", K_COUNT = "count",
            K_HISTORY = "history", K_LAST_ACTION = "last_action";
    private static final String SNAPSHOT = "snapshot.vault";
    private static final String REASON_USER = "用户确认重基线", REASON_RESTORE = "可信快照复原后";
    /** 2.0.1：版本变更首启的「本机合法变更」，显式放行重基线，绝不判篡改/复原 */
    private static final String REASON_UPGRADE = "版本升级首启基线重建";
    private static final String ANCHOR_DIR = "yec_guard", ANCHOR = "anchor";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** 关键表：库文件摘要 + 逐表摘要，异常时能直接指出哪张表被改 */
    private static final String[] TABLES = {
            "messages", "users", "friends", "moments", "verify_codes",
            "chat_groups", "group_messages", "group_members", "topics",
            "file_records", "wallet_accounts", "wallet_bills",
            "message_meta", "message_status"};

    /** 其它"数据库类"本地存储：同样纳入 YEC 校验 */
    private static final String[] STORES = {
            "yec_transfer_ledger_v1", "yueg_offline_queue", "yec_msg_receipt_v1",
            "yec_keyvault_v1", "yuegchat_chat_info", "yec_media_index_v1"};

    /**
     * 1.0.57：本机**合法高频写入**作用域。
     * 旧版把这些和 users/friends/钱包账本一起当「篡改判据」，而消息表、ACK 台账、
     * 离线队列、媒体索引的写入并不全经过 YecStore.commit 重基线，于是每次校验都
     * 报「本地库校验不符」并触发 restoreFromSnapshot() 把聊天记录回滚到旧快照
     * （图 6/7 红字异常 + 状态错乱根因）。这类差异一律自动登记基线、不判违规、不复原。
     */
    private static final String[] VOLATILE = {
            "db.file", "db.table.messages", "db.table.group_messages",
            "db.table.message_meta", "db.table.message_status",
            "db.table.file_records", "db.table.wallet_bills",
            "sp.yec_transfer_ledger_v1", "sp.yueg_offline_queue",
            "sp.yec_msg_receipt_v1", "sp.yec_media_index_v1",
            "sp.yuegchat_chat_info", "media.index"};

    private static boolean isVolatile(String scope) {
        for (String v : VOLATILE) if (v.equals(scope)) return true;
        return false;
    }

    /** 收集「非高频」差异作用域；空表示差异全由本机合法写入产生 */
    private static String criticalDiff(String base, String now) {
        try {
            JSONObject a = new JSONObject(base), b = new JSONObject(now);
            List<String> names = new ArrayList<String>();
            java.util.Iterator<String> it = b.keys();
            while (it.hasNext()) names.add(it.next());
            Collections.sort(names);
            StringBuilder d = new StringBuilder();
            int n = 0;
            for (String k : names) {
                if (a.optString(k, "").equals(b.optString(k, "")) || isVolatile(k)) continue;
                if (d.length() > 0) d.append("、");
                d.append(k);
                if (++n >= 4) { d.append(" 等"); break; }
            }
            return d.toString();
        } catch (Throwable t) { return "作用域解析失败"; }
    }

    private static volatile boolean initialized = false;
    private static volatile String verdict = "未启用";
    private static volatile long violations = 0L;

    private YecDbGuard() {}

    /** 由 YecRuntime 作为第 18 组件安装 */
    public static synchronized void init(Context c) {
        if (c == null || initialized) return;
        initialized = true;
        try {
            Context app = c.getApplicationContext();
            SharedPreferences sp = p(app);
            String scopes = sp.getString(K_SCOPES, "");
            String sig = sp.getString(K_SIG, "");
            boolean anchor = anchor(app).exists();
            if (scopes.isEmpty() && anchor) {
                markViolation(app, "校验基线被移除（锚点仍在）");
            } else if (scopes.isEmpty()) {
                rebaseline(app, "首次安装");
            } else if (!anchor) {
                markViolation(app, "校验锚点被移除（基线仍在）");
            } else if (YecStartupScheduler.get().inBaselineGrace()) {
                // 2.0.1：升级首启的确定性根因修复。旧基线是旧版本签的，
                // 新版本初始化必然改动关键作用域；旧版在这里直接 verify →
                // 判「被篡改」→ 主线程同步删表回填 + 全局刷新 → 启动超时被杀，
                // 表现为「装完新版本打开，过一会退出，再开就好」。
                // 现在首启宽限内一律按本机合法变更异步重建基线，不判违规、
                // 不复原、不发 RefreshBus，重活全部投 IO 线程。
                deferUpgradeRebaseline(app);
                try { com.yuegchat.app.yec.YecFirstLaunchGate.trace("db.firstlaunch",
                        "升级首启基线异步重建（不判篡改/不删表/不全局刷新）"); }
                catch (Throwable ignored) {}
            } else {
                verifyAsync(app);
            }
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDbGuard.init", t); }
            catch (Throwable ignored) {}
        }
    }

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static File anchor(Context c) {
        File d = new File(c.getApplicationContext().getFilesDir(), ANCHOR_DIR);
        if (!d.exists()) d.mkdirs();
        return new File(d, ANCHOR);
    }

    /** 计算全部作用域当前摘要；返回 scope→hex 的有序 canonical JSON */
    private static String scopes(Context c) {
        JSONObject o = new JSONObject();
        try {
            File db = c.getDatabasePath("yuegchat.db");
            o.put("db.file", db != null && db.exists() ? sha256(db) : "missing");
            for (String t : TABLES) o.put("db.table." + t, tableDigest(c, t));
            for (String s : STORES) o.put("sp." + s, storeDigest(c, s));
            o.put("media.index", fileDigest(new File(c.getFilesDir(),
                    YecMedia.DIR + "/" + YecMedia.INDEX)));
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDbGuard.scopes", t); }
            catch (Throwable ignored) {}
        }
        return o.toString();
    }

    /** 2.0.1：首启基线重建与校验全部走 IO 线程，主线程只做轻量标记 */
    private static void deferUpgradeRebaseline(final Context app) {
        try {
            YecStartupScheduler.get().defer(new Runnable() {
                @Override public void run() {
                    try {
                        rebaseline(app, REASON_UPGRADE);
                        try { com.yuegchat.app.yec.YecFirstLaunchGate.trace("db.rebaseline",
                                "IO 线程完成升级首启基线重建"); } catch (Throwable ignored) {}
                        try { com.yuegchat.app.core.AppLog.d("YecDbGuard 升级首启基线已异步重建"); }
                        catch (Throwable ignored) {}
                    } catch (Throwable t) {
                        try { com.yuegchat.app.core.AppLog.e("YecDbGuard.upgradeRebaseline", t); }
                        catch (Throwable ignored) {}
                    }
                }
            });
            verdict = "升级首启宽限 · 基线异步重建中（不判篡改、不删表、不全局刷新）";
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDbGuard.deferUpgrade", t); }
            catch (Throwable ignored) {}
        }
    }

    private static void verifyAsync(final Context app) {
        try {
            YecStartupScheduler.get().defer(new Runnable() {
                @Override public void run() {
                    try { verify(app); saveSnapshot(app); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    /** 2.0.1：大事务复原投 IO 线程，UI 刷新回主线程；返回 -2 表示「已排期」 */
    private static int restoreAsync(final Context c) {
        try {
            YecStartupScheduler.get().defer(new Runnable() {
                @Override public void run() {
                    try {
                        int rows = restoreFromSnapshot(c);
                        try { com.yuegchat.app.core.AppLog.d("YecDbGuard 异步复原 " + rows + " 行"); }
                        catch (Throwable ignored) {}
                    } catch (Throwable ignored) {}
                }
            });
            return -2;
        } catch (Throwable t) { return -1; }
    }

    /** 合法写入后重基线：只由 YecStore.commit 系列 / 用户显式按钮调用 */
    public static synchronized void rebaseline(Context c, String reason) {
        if (c == null) return;
        try {
            Context app = c.getApplicationContext();
            // 1.0.55「拦截」：异常态下绝不把被篡改后的状态签成新的合法基线，
            // 只有可信快照复原或用户显式确认才允许重建
            if (violated(app) && !REASON_USER.equals(reason)
                    && !REASON_RESTORE.equals(reason)
                    && !"本机合法写入".equals(reason)
                    && !REASON_UPGRADE.equals(reason)) {
                try { com.yuegchat.app.core.AppLog.e("YecDbGuard",
                        "异常态重基线已拦截：" + reason); } catch (Throwable ignored) {}
                return;
            }
            String key = YecKeyVault.master(app);
            if (key.isEmpty()) { verdict = "主密钥不可用，校验未启用"; return; }
            String now = scopes(app);
            String sig = hmac(key, now);
            p(app).edit().putString(K_SCOPES, now).putString(K_SIG, sig)
                    .putLong(K_AT, System.currentTimeMillis())
                    .putBoolean(K_VIOLATION, false).putString(K_DETAIL, "").apply();
            try {
                java.io.FileOutputStream out = new java.io.FileOutputStream(anchor(app));
                out.write(sig.getBytes(UTF8)); out.close();
            } catch (Throwable ignored) {}
            verdict = "校验通过（" + reason + "）";
            if (!"YecStore 写入".equals(reason) && !"本机合法写入".equals(reason)
                    && !REASON_UPGRADE.equals(reason))
                saveSnapshot(app);
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDbGuard.rebaseline", t); }
            catch (Throwable ignored) {}
        }
    }

    /** 校验当前库与基线；不符时留痕 + 通知两系统，绝不阻断业务 */
    public static synchronized String verify(Context c) {
        if (c == null) return verdict;
        try {
            Context app = c.getApplicationContext();
            String key = YecKeyVault.master(app);
            if (key.isEmpty()) { verdict = "主密钥不可用，校验未启用"; return verdict; }
            SharedPreferences sp = p(app);
            String base = sp.getString(K_SCOPES, "");
            String sig = sp.getString(K_SIG, "");
            if (base.isEmpty() || anchor(app).exists() == false) {
                verdict = markViolation(app, "校验基线或锚点缺失");
                return verdict;
            }
            if (!hmac(key, base).equals(sig)) {
                verdict = markViolation(app, "校验基线签名不符（基线被篡改）");
                return verdict;
            }
            String now = scopes(app);
            if (now.equals(base)) {
                sp.edit().putBoolean(K_VIOLATION, false).putString(K_DETAIL, "").apply();
                verdict = "校验通过 · " + TABLES.length + " 表 / " + STORES.length + " 份本地存储";
                return verdict;
            }
            // 合法写入经 YecStore.commit 异步重基线，1.5s 内的差异属于在途写入，
            // 不判篡改（避免聊天页/自检页刷新时撞上写入窗口造成误报）
            long at = sp.getLong(K_AT, 0L);
            if (System.currentTimeMillis() - at < 1500L) {
                verdict = "校验中 · 本机合法写入正在登记基线";
                return verdict;
            }
            String diff = diffScopes(base, now);
            // 1.0.57：只有「关键作用域」差异才可能是外部篡改；高频业务写入
            // 自动重基线并给中性结论，绝不回滚聊天记录、绝不写异常红字。
            String critical = criticalDiff(base, now);
            if (critical.isEmpty()) {
                rebaseline(app, "本机合法写入");
                verdict = "本机合法写入已登记 · " + TABLES.length + " 表 / "
                        + STORES.length + " 份本地存储";
                try { sp.edit().putBoolean(K_VIOLATION, false).putString(K_DETAIL, "").apply(); }
                catch (Throwable ignored) {}
                return verdict;
            }
            verdict = markViolation(app, "本地库校验不符：" + diff, critical);
            return verdict;
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDbGuard.verify", t); }
            catch (Throwable ignored) {}
            return verdict;
        }
    }

    private static String markViolation(Context c, String detail) {
        return markViolation(c, detail, "");
    }

    /** 1.0.55：异常即「拦截 + 立即复原 + 追溯历史」三步闭环 */
    private static String markViolation(Context c, String detail, String diff) {
        try {
            SharedPreferences sp = p(c);
            long n = sp.getLong(K_COUNT, 0L) + 1L;
            sp.edit().putBoolean(K_VIOLATION, true).putString(K_DETAIL, detail)
                    .putLong(K_COUNT, n).apply();
            violations = n;
            try { YecMetrics.get().envRiskHigh(); } catch (Throwable ignored) {}
            try { com.yuegchat.app.core.AppLog.e("YecDbGuard", detail); }
            catch (Throwable ignored) {}
            String action = "已拦截：异常态禁止重基线";
            if (!diff.isEmpty()) {
                // 1.0.57：diff 已是「关键作用域」列表，避免高频写入触发误复原
                int rows = restoreAsync(c);
                action = rows == -2
                        ? "已从可信快照异步复原（IO 线程，不阻塞主线程；" + diff + "）"
                        : "复原排期失败，仅拦截与留痕（" + diff + "）";
            }
            appendHistory(c, detail, action);
            try { com.yuegchat.app.yushield.YuShield.get().scan(c); } catch (Throwable ignored) {}
            return "异常：" + detail + " · " + action;
        } catch (Throwable ignored) {}
        return "异常：" + detail;
    }

    /** 追溯历史：最近 20 条（时间 / 异常详情 / 处置动作），页面与 YU盾 报告可读 */
    public static String history(Context c) {
        try {
            org.json.JSONArray a = new org.json.JSONArray(p(c).getString(K_HISTORY, "[]"));
            StringBuilder b = new StringBuilder();
            for (int i = a.length() - 1; i >= 0 && b.length() < 2000; i--) {
                org.json.JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                b.append(new java.text.SimpleDateFormat("MM-dd HH:mm:ss",
                        java.util.Locale.getDefault()).format(new java.util.Date(o.optLong("t", 0L))))
                 .append(' ').append(o.optString("d", ""))
                 .append(" → ").append(o.optString("a", "")).append('\n');
            }
            return b.length() == 0 ? "暂无异常记录" : b.toString();
        } catch (Throwable t) { return "暂无异常记录"; }
    }

    private static void appendHistory(Context c, String detail, String action) {
        try {
            SharedPreferences sp = p(c);
            org.json.JSONArray a = new org.json.JSONArray(sp.getString(K_HISTORY, "[]"));
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("t", System.currentTimeMillis()).put("d", detail).put("a", action);
            a.put(o);
            while (a.length() > 20) a.remove(0);
            sp.edit().putString(K_HISTORY, a.toString())
                    .putString(K_LAST_ACTION, action).apply();
        } catch (Throwable ignored) {}
    }

    /** 1.0.57：校验口径版本，随环境共享报文给对端核对 */
    public static String ruleSignature() {
        return "dbguard/1.0.57-critical(" + (TABLES.length + STORES.length
                - VOLATILE.length) + ")";
    }

    public static String lastAction(Context c) {
        try { return p(c).getString(K_LAST_ACTION, ""); } catch (Throwable t) { return ""; }
    }

    /** 1.0.55：把关键表内容导出为 Keystore 主密钥加密的可信快照（含 HMAC 校验） */
    public static synchronized int saveSnapshot(Context c) {
        if (c == null) return -1;
        try {
            Context app = c.getApplicationContext();
            String key = YecKeyVault.master(app);
            if (key.isEmpty()) return -1;
            org.json.JSONObject root = new org.json.JSONObject();
            int rows = 0;
            android.database.sqlite.SQLiteDatabase db =
                    com.yuegchat.app.database.DatabaseHelper.getInstance(app).getWritableDatabase();
            for (String t : TABLES) {
                org.json.JSONObject tb = new org.json.JSONObject();
                org.json.JSONArray cols = new org.json.JSONArray();
                org.json.JSONArray data = new org.json.JSONArray();
                android.database.Cursor cur = null;
                try {
                    cur = db.rawQuery("SELECT * FROM " + t, null);
                    if (cur == null) continue;
                    String[] cn = cur.getColumnNames();
                    for (String x : cn) cols.put(x);
                    while (cur.moveToNext() && rows < 4000) {
                        org.json.JSONArray r = new org.json.JSONArray();
                        for (int i = 0; i < cn.length; i++) {
                            int ty = cur.getType(i);
                            if (ty == android.database.Cursor.FIELD_TYPE_NULL) r.put(org.json.JSONObject.NULL);
                            else if (ty == android.database.Cursor.FIELD_TYPE_BLOB) r.put("<blob>");
                            else r.put(cur.getString(i));
                        }
                        data.put(r); rows++;
                    }
                } catch (Throwable ignored) {}
                finally { if (cur != null) try { cur.close(); } catch (Throwable ignored) {} }
                tb.put("cols", cols).put("rows", data);
                root.put(t, tb);
            }
            root.put("at", System.currentTimeMillis());
            String sealed = com.yuegchat.app.yec.YecCipher.vaultSeal(key, root.toString());
            java.io.File f = new java.io.File(new java.io.File(app.getFilesDir(), ANCHOR_DIR), SNAPSHOT);
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            out.write(sealed.getBytes(UTF8)); out.close();
            return rows;
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDbGuard.saveSnapshot", t); }
            catch (Throwable ignored) {}
            return -1;
        }
    }

    /** 从可信快照复原关键表；返回复原行数，-1 表示无可用快照 */
    public static synchronized int restoreFromSnapshot(Context c) {
        if (c == null) return -1;
        try {
            Context app = c.getApplicationContext();
            String key = YecKeyVault.master(app);
            java.io.File f = new java.io.File(new java.io.File(app.getFilesDir(), ANCHOR_DIR), SNAPSHOT);
            if (key.isEmpty() || !f.exists()) return -1;
            byte[] b = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = 0, got;
            // 1.0.56：FileInputStream.read 不保证一次读满，旧版只读一次会截断快照
            while (n < b.length && (got = in.read(b, n, b.length - n)) > 0) n += got;
            in.close();
            if (n <= 0) return -1;
            String plain = com.yuegchat.app.yec.YecCipher.vaultOpen(key, new String(b, 0, n, UTF8));
            org.json.JSONObject root = new org.json.JSONObject(plain);
            android.database.sqlite.SQLiteDatabase db =
                    com.yuegchat.app.database.DatabaseHelper.getInstance(app).getWritableDatabase();
            int done = 0;
            db.beginTransaction();
            try {
                for (String t : TABLES) {
                    org.json.JSONObject tb = root.optJSONObject(t);
                    if (tb == null) continue;
                    org.json.JSONArray cols = tb.optJSONArray("cols"),
                            data = tb.optJSONArray("rows");
                    if (cols == null || data == null) continue;
                    db.delete(t, null, null);
                    for (int i = 0; i < data.length(); i++) {
                        org.json.JSONArray r = data.optJSONArray(i);
                        if (r == null) continue;
                        android.content.ContentValues cv = new android.content.ContentValues();
                        for (int j = 0; j < cols.length() && j < r.length(); j++) {
                            String cn = cols.optString(j, "");
                            if (cn.isEmpty()) continue;
                            if (r.isNull(j)) cv.putNull(cn);
                            else cv.put(cn, r.optString(j, ""));
                        }
                        db.insertWithOnConflict(t, null, cv,
                                android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);
                        done++;
                    }
                }
                db.setTransactionSuccessful();
            } finally { try { db.endTransaction(); } catch (Throwable ignored) {} }
            // 复原后自动重建基线（显式放行），并立刻刷新页面
            rebaseline(app, REASON_RESTORE);
            try { com.yuegchat.app.core.RefreshBus.emit(
                    com.yuegchat.app.core.RefreshBus.MESSAGE); } catch (Throwable ignored) {}
            return done;
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDbGuard.restore", t); }
            catch (Throwable ignored) {}
            return -1;
        }
    }

    /** 列出哪些作用域发生变化（给页面/报告定位，不输出库内容） */
    private static String diffScopes(String base, String now) {
        try {
            JSONObject a = new JSONObject(base), b = new JSONObject(now);
            List<String> names = new ArrayList<String>();
            java.util.Iterator<String> it = b.keys();
            while (it.hasNext()) names.add(it.next());
            Collections.sort(names);
            StringBuilder diff = new StringBuilder();
            int n = 0;
            for (String k : names) {
                if (!a.optString(k, "").equals(b.optString(k, ""))) {
                    if (diff.length() > 0) diff.append("、");
                    diff.append(k);
                    if (++n >= 4) { diff.append(" 等"); break; }
                }
            }
            return diff.length() == 0 ? "作用域结构变化" : diff.toString();
        } catch (Throwable t) { return "作用域解析失败"; }
    }

    private static String tableDigest(Context c, String table) {
        Cursor cur = null;
        try {
            cur = com.yuegchat.app.database.DatabaseHelper.getInstance(c)
                    .getReadableDatabase().rawQuery("SELECT * FROM " + table, null);
            if (cur == null) return "unreadable";
            StringBuilder b = new StringBuilder();
            String[] cols = cur.getColumnNames();
            int rows = 0;
            while (cur.moveToNext() && rows++ < 5000) {
                for (int i = 0; i < cols.length; i++) {
                    b.append(cols[i]).append('=');
                    try { b.append(cur.getString(i)); } catch (Throwable ignored) { b.append("<bin>"); }
                    b.append('|');
                }
                b.append('\n');
            }
            return shaHex(b.toString().getBytes(UTF8)) + ":" + rows;
        } catch (Throwable t) { return "absent"; }
        finally { if (cur != null) try { cur.close(); } catch (Throwable ignored) {} }
    }

    private static String storeDigest(Context c, String name) {
        try {
            SharedPreferences sp = c.getApplicationContext()
                    .getSharedPreferences(name, Context.MODE_PRIVATE);
            Map<String, ?> all = sp.getAll();
            List<String> keys = new ArrayList<String>(all.keySet());
            Collections.sort(keys);
            StringBuilder b = new StringBuilder();
            for (String k : keys) b.append(k).append('=').append(String.valueOf(all.get(k))).append('|');
            return shaHex(b.toString().getBytes(UTF8)) + ":" + all.size();
        } catch (Throwable t) { return "absent"; }
    }

    private static String fileDigest(File f) {
        return f != null && f.exists() ? sha256(f) : "missing";
    }

    private static String sha256(File f) {
        FileInputStream in = null;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            in = new FileInputStream(f);
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return hex(md.digest());
        } catch (Throwable t) { return "unreadable"; }
        finally { if (in != null) try { in.close(); } catch (Throwable ignored) {} }
    }

    private static String shaHex(byte[] b) {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(b)); }
        catch (Throwable t) { return ""; }
    }

    private static String hmac(String key, String data) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key.getBytes(UTF8), "HmacSHA256"));
            return hex(m.doFinal(data.getBytes(UTF8)));
        } catch (Throwable t) { return ""; }
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 0xFF));
        return s.toString();
    }

    /** 供设备环境共享 / YU盾 报告 / 自检页使用的短结论 */
    public static String verdict(Context c) {
        try {
            SharedPreferences sp = p(c);
            if (sp.getBoolean(K_VIOLATION, false)) return "异常：" + sp.getString(K_DETAIL, "");
        } catch (Throwable ignored) {}
        return verdict;
    }

    public static boolean violated(Context c) {
        try { return p(c).getBoolean(K_VIOLATION, false); } catch (Throwable t) { return false; }
    }

    public static long violationCount(Context c) {
        try { return p(c).getLong(K_COUNT, 0L); } catch (Throwable t) { return violations; }
    }

    /** 自检页 / 聊天信息页手动消除本机合法写入造成的误报 */
    public static void rebaselineByUser(Context c) { rebaseline(c, "用户确认重基线"); }

    public static String status() {
        return "YEC 本地库完整性校验 · " + TABLES.length + " 表 + " + STORES.length
                + " 份本地存储 · Keystore 主密钥 HMAC-SHA256 · 双锚防删基线"
                + " · YecStore 写入自动重基线 · 可信快照异步复原(IO 线程) / 异常态拦截 / 20 条追溯历史"
                + " · 升级首启宽限（合法变更重基线，不判篡改不删表）"
                + " · YU盾 报告联动";
    }

    /** 自检：纯常量/HMAC 契约，不读写磁盘 */
    public static boolean selfTest() {
        return TABLES.length >= 10 && STORES.length >= 5
                && !hmac("unit-key", "payload").isEmpty()
                && hmac("unit-key", "payload").equals(hmac("unit-key", "payload"))
                && !hmac("other-key", "payload").equals(hmac("unit-key", "payload"))
                && status().contains("可信快照异步复原")
                && status().contains("追溯历史")
                && REASON_USER.equals("用户确认重基线")
                && isVolatile("db.table.messages") && !isVolatile("db.table.users")
                && ruleSignature().contains("1.0.57-critical")
                && VOLATILE.length >= 10
                && "missing".equals(fileDigest(new File("/definitely/not/here")));
    }
}
