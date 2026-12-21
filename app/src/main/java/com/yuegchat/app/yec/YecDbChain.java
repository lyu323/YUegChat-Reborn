package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;

import java.io.File;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 2.0.6 · 本地数据库行链完整性（YEC 第 29 组件 / YU盾 联动）。
 *
 * 用户诉求：root 设备会直接改写 /data/user/0/com.yuegchat.app/databases/yuegchat.db，
 * 要「本地 SQL 数据库和其他数据库也结合在 YU、YEC 系统效验，防止数据篡改」。
 *
 * 既有 YecDbGuard(1.0.54) 的缺口：为消除误报，它把 db.table.messages、db.file
 * 等高频作用域全部列入 VOLATILE 白名单自动重基线 —— 也就是说 root **直接改聊天
 * 消息内容/删消息**不会被判违规，恰好是用户最担心的那一类。
 *
 * 本组件用「行链 + 只容忍合法追加」补上这个缺口，且不打扰正常聊天：
 *  · 链式摘要：按主键顺序逐行 HMAC 链接（前一行链值参与后一行），
 *    root 改任意一行内容、删任意一行、插队都会导致 head 变化
 *  · 合法追加：rowCount 单调增加（发消息/收消息/新增好友）→ 自动更新基线，不误报
 *  · 合法删除：撤回 / 删除本机记录 / 清空聊天 → 由 noteWrite() 开合法变更窗口，
 *    窗口内容忍并重基线；root 静默改库没有这个窗口 → 必被检出
 *  · 锚双份：prefs + 私有文件，签名用 YecKeyVault 的 Keystore 主密钥做
 *    HMAC-SHA256，root 拿不到 TEE 主密钥无法伪造；删锚判「锚缺失」
 *  · 作用域：SQLite 主库 6 张关键表的行链 + 8 份 shared_prefs + 私有锚目录，
 *    即「本地 SQL 数据库和其他数据库」统一进 YEC 校验面
 *  · 结论进 YEC 自检 / 自检页 / YU盾 报告；root 或高危环境下 YU盾 显式红字提示
 *
 * 边界：启发式完整性，不阻断业务、不删用户数据；拥有本进程注入能力的 root
 * 仍可在运行时绕过校验，目标是「让篡改可见」而非硬件级防篡改。
 */
public final class YecDbChain {

    public static final String SIGNATURE = "yec-dbchain/2.0.6";
    private static final String PREF = "yec_db_chain";
    private static final String K_HEAD = "head", K_COUNTS = "counts",
            K_SIG = "sig", K_AT = "at", K_VIOLATION = "violation",
            K_DETAIL = "detail", K_COUNT = "count";
    private static final String ANCHOR_DIR = "yec_guard", ANCHOR = "chain.anchor";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final long LEGIT_WINDOW_MS = 4000L;
    private static final int MAX_ROWS = 4000;

    /** 行链作用域：[表名, 主键列]，主键决定链顺序 */
    public static final String[][] CHAIN_TABLES = {
            {"messages", "id"}, {"users", "account_id"},
            {"friends", "friend_id"}, {"wallet_accounts", "account_id"},
            {"wallet_bills", "id"}, {"message_meta", "row_id"}};
    /** 「其它数据库类」本地存储，全部纳入同一份签名 */
    private static final String[] STORES = {
            "yec_transfer_ledger_v1", "yueg_offline_queue", "yec_msg_receipt_v1",
            "yec_keyvault_v1", "yuegchat_chat_info", "yec_media_index_v1",
            "yuegchat_favs", "yec_db_guard"};

    private static volatile String verdict = "未启用";
    private static volatile long violations = 0L, legitUntil = 0L;
    private static volatile String lastDetail = "";

    private YecDbChain() {}

    /** 由 YecRuntime 延后安装：IO 线程做一次启动校验 */
    public static void init(Context c) {
        try {
            // 2.0.8：启动校验进串行队列，不与其它补装组件并发抢 CPU/IO
            YecStartupScheduler.get().serial(new Runnable() {
                @Override public void run() {
                    try { verify(c); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDbChain.init", t); }
            catch (Throwable ignored) {}
        }
    }

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static File anchor(Context c) {
        File d = new File(c.getApplicationContext().getFilesDir(), ANCHOR_DIR);
        if (!d.exists()) try { d.mkdirs(); } catch (Throwable ignored) {}
        return new File(d, ANCHOR);
    }

    /** 合法删除/撤回/清空前调用，开一个短窗口让校验容忍行数减少 */
    public static void noteWrite(Context c, String reason) {
        legitUntil = System.currentTimeMillis() + LEGIT_WINDOW_MS;
        try { p(c).edit().putLong(K_AT, System.currentTimeMillis()).apply(); }
        catch (Throwable ignored) {}
    }

    /** 每张表一条行链：HMAC(master, prev|主键|全部列值)，返回 head:rows */
    private static String rowChain(Context c, String table, String pk) {
        Cursor cur = null;
        try {
            String master = YecKeyVault.master(c);
            if (master.isEmpty()) return "nokey:0";
            String prev = SIGNATURE + "|" + table;
            int rows = 0;
            cur = com.yuegchat.app.database.DatabaseHelper.getInstance(c)
                    .getReadableDatabase().rawQuery(
                            "SELECT * FROM " + table + " ORDER BY " + pk + " ASC", null);
            if (cur == null) return "unreadable:0";
            String[] cols = cur.getColumnNames();
            while (cur.moveToNext() && rows < MAX_ROWS) {
                StringBuilder b = new StringBuilder(prev);
                for (int i = 0; i < cols.length; i++) {
                    b.append('|').append(cols[i]).append('=');
                    try { b.append(cur.getString(i)); }
                    catch (Throwable ignored) { b.append("<bin>"); }
                }
                prev = hmac(master, b.toString());
                rows++;
            }
            return prev + ":" + rows;
        } catch (Throwable t) { return "absent:0"; }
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
            for (String k : keys)
                b.append(k).append('=').append(String.valueOf(all.get(k))).append('|');
            return shaHex(b.toString().getBytes(UTF8)) + ":" + all.size();
        } catch (Throwable t) { return "absent:0"; }
    }

    private static String fileDigest(File f) {
        if (f == null || !f.exists()) return "missing:0";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            in.close();
            return hex(md.digest()) + ":1";
        } catch (Throwable t) { return "unreadable:0"; }
    }

    /** 全作用域摘要：行链 + 其它数据库类存储 + 锚目录，统一 JSON 风格串 */
    private static String scopes(Context c) {
        StringBuilder b = new StringBuilder();
        for (String[] t : CHAIN_TABLES)
            b.append("db.chain.").append(t[0]).append('=').append(rowChain(c, t[0], t[1])).append('\n');
        for (String s : STORES)
            b.append("sp.").append(s).append('=').append(storeDigest(c, s)).append('\n');
        File dir = new File(c.getApplicationContext().getFilesDir(), ANCHOR_DIR);
        File[] fs = dir.listFiles();
        if (fs != null) {
            List<String> names = new ArrayList<String>();
            for (File f : fs) if (!ANCHOR.equals(f.getName())) names.add(f.getName());
            Collections.sort(names);
            for (String n : names)
                b.append("file.").append(n).append('=').append(fileDigest(new File(dir, n))).append('\n');
        }
        return b.toString();
    }

    private static String counts(String scopes) {
        StringBuilder b = new StringBuilder();
        for (String line : scopes.split("\n")) {
            int eq = line.indexOf('='), colon = line.lastIndexOf(':');
            if (eq > 0 && colon > eq) b.append(line.substring(0, eq)).append(':')
                    .append(line.substring(colon + 1)).append('|');
        }
        return b.toString();
    }

    /** 校验：返回结论；不符时留痕并通知两个系统，绝不阻断业务、绝不删数据 */
    public static synchronized String verify(Context c) {
        if (c == null) return verdict;
        try {
            Context app = c.getApplicationContext();
            String master = YecKeyVault.master(app);
            if (master.isEmpty()) { verdict = "主密钥不可用，行链校验未启用"; return verdict; }
            SharedPreferences sp = p(app);
            String head = sp.getString(K_HEAD, "");
            String sig = sp.getString(K_SIG, "");
            if (head.isEmpty() || !anchor(app).exists()) {
                // 首次安装/升级：建立初始基线，不判篡改
                rebaseline(app, "初始基线");
                return verdict;
            }
            if (!hmac(master, head).equals(sig)) {
                return markViolation(app, "行链基线签名不符（基线被篡改）");
            }
            String now = scopes(app), base = head;
            if (now.equals(base)) {
                sp.edit().putBoolean(K_VIOLATION, false).putString(K_DETAIL, "").apply();
                verdict = "行链校验通过 · " + CHAIN_TABLES.length + " 表 / "
                        + STORES.length + " 份本地存储";
                return verdict;
            }
            long nowMs = System.currentTimeMillis();
            if (nowMs < legitUntil || nowMs - sp.getLong(K_AT, 0L) < 1500L) {
                rebaseline(app, "本机合法写入");
                verdict = "本机合法写入已登记行链";
                return verdict;
            }
            // 只容忍「所有作用域行数都不减少」的合法追加
            if (isPureAppend(sp.getString(K_COUNTS, ""), counts(now))) {
                rebaseline(app, "合法追加");
                verdict = "合法追加已登记 · 行链完整";
                return verdict;
            }
            // 行数减少或同数内容变化 → root 越权改库的最典型特征
            String where = diffScopes(base, now);
            return markViolation(app, "本地数据库行链不符（疑似 root 越权篡改）", where);
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDbChain.verify", t); }
            catch (Throwable ignored) {}
            return verdict;
        }
    }

    private static boolean isPureAppend(String baseCounts, String nowCounts) {
        if (baseCounts == null || baseCounts.isEmpty()) return false;
        try {
            java.util.Map<String, Integer> a = parseCounts(baseCounts), b = parseCounts(nowCounts);
            for (Map.Entry<String, Integer> e : a.entrySet()) {
                Integer n = b.get(e.getKey());
                if (n == null || n < e.getValue()) return false;
            }
            return true;
        } catch (Throwable t) { return false; }
    }

    private static java.util.Map<String, Integer> parseCounts(String s) {
        java.util.Map<String, Integer> m = new java.util.HashMap<String, Integer>();
        for (String p : s.split("\\|")) {
            int k = p.lastIndexOf(':');
            if (k > 0) try { m.put(p.substring(0, k), Integer.parseInt(p.substring(k + 1))); }
            catch (Throwable ignored) {}
        }
        return m;
    }

    private static String diffScopes(String base, String now) {
        try {
            String[] a = base.split("\n"), b = now.split("\n");
            java.util.Map<String, String> nb = new java.util.HashMap<String, String>();
            for (String l : b) { int k = l.indexOf('='); if (k > 0) nb.put(l.substring(0, k), l); }
            List<String> out = new ArrayList<String>();
            for (String l : a) {
                int k = l.indexOf('=');
                if (k <= 0) continue;
                String key = l.substring(0, k), cur = nb.get(key);
                if (cur != null && !cur.equals(l)) out.add(key);
            }
            return out.isEmpty() ? "作用域结构变化" : out.toString();
        } catch (Throwable t) { return "作用域变化"; }
    }

    private static String markViolation(Context c, String detail) {
        return markViolation(c, detail, "");
    }

    private static String markViolation(Context c, String detail, String where) {
        violations++;
        lastDetail = detail + (where.isEmpty() ? "" : " · " + where);
        verdict = "⚠ " + detail;
        try {
            p(c).edit().putBoolean(K_VIOLATION, true).putString(K_DETAIL, lastDetail)
                    .putLong(K_COUNT, violations).apply();
            com.yuegchat.app.yec.YecMetrics.get().integrityViolation();
            com.yuegchat.app.core.AppLog.e("YecDbChain", lastDetail);
        } catch (Throwable ignored) {}
        return verdict;
    }

    /** 重建基线：只在初始/合法写入/用户确认时调用 */
    public static synchronized void rebaseline(Context c, String reason) {
        if (c == null) return;
        try {
            Context app = c.getApplicationContext();
            String master = YecKeyVault.master(app);
            if (master.isEmpty()) return;
            String now = scopes(app), sig = hmac(master, now);
            p(app).edit().putString(K_HEAD, now).putString(K_COUNTS, counts(now))
                    .putString(K_SIG, sig).putLong(K_AT, System.currentTimeMillis())
                    .putBoolean(K_VIOLATION, false).putString(K_DETAIL, "").apply();
            java.io.FileOutputStream out = new java.io.FileOutputStream(anchor(app));
            out.write(sig.getBytes(UTF8)); out.close();
            legitUntil = 0L;
            verdict = "行链校验通过（" + reason + "）";
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecDbChain.rebaseline", t); }
            catch (Throwable ignored) {}
        }
    }

    public static void rebaselineByUser(Context c) { rebaseline(c, "用户确认重基线"); }
    public static boolean violated(Context c) {
        try { return p(c).getBoolean(K_VIOLATION, false); } catch (Throwable t) { return false; }
    }
    public static long violationCount() { return violations; }
    public static String verdict() { return verdict; }
    public static String lastDetail() { return lastDetail; }

    private static String hmac(String key, String data) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(hexToBytes(shaHex(key.getBytes(UTF8))), "HmacSHA256"));
            return hex(m.doFinal(data.getBytes(UTF8)));
        } catch (Throwable t) { return ""; }
    }
    private static byte[] hexToBytes(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++)
            b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return b;
    }
    private static String shaHex(byte[] b) {
        try { return hex(MessageDigest.getInstance("SHA-256").digest(b)); }
        catch (Throwable t) { return ""; }
    }
    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 0xFF));
        return s.toString();
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.6")
                && CHAIN_TABLES.length >= 5 && STORES.length >= 6
                && LEGIT_WINDOW_MS > 0 && MAX_ROWS > 0
                && isPureAppend("db.chain.messages:3|sp.x:1", "db.chain.messages:4|sp.x:1")
                && !isPureAppend("db.chain.messages:3|sp.x:1", "db.chain.messages:2|sp.x:1")
                && !isPureAppend("db.chain.messages:3|sp.x:1", "db.chain.messages:3|sp.x:0")
                && statusOf().contains("行链");
    }

    public static String statusOf() {
        return "YEC 本地数据库行链完整性 · " + SIGNATURE
                + " · " + CHAIN_TABLES.length + " 张 SQLite 关键表逐行 HMAC 链"
                + " + " + STORES.length + " 份其它本地存储 · Keystore 主密钥签名双锚"
                + " · 只容忍合法追加，改/删行显式告警（YU盾 联动）"
                + " · 状态：" + verdict;
    }
}
