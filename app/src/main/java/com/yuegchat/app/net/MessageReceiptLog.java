package com.yuegchat.app.net;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 1.0.50 · 跨重启收件去重日志。
 *
 * DeliveryTracker.firstSeen() 是纯内存（Rust dedupe 表 / Java LinkedHashMap），
 * 进程被滑后台或重启后清空。ACK 驱动的在途台账会重投未确认消息，若「消息其实
 * 收到了、只是 ACK 丢了」，去重表一空就会重复落库一条气泡。
 *
 * 这里把已收 msgId 轻量持久化（只存序号，不存正文、不存账号），封顶 512 条，
 * 与内存去重形成双层：内存负责多通道同一次运行的去重，本表负责跨进程重启。
 * 补投命中本表时仍回 ACK，让发送方结束台账、停止无限重投。
 */
public final class MessageReceiptLog {

    private static final String PREF = "yec_msg_receipt_v1";
    private static final String KEY = "seen";
    private static final int MAX = 512;
    private static final long TTL_MS = 48 * 3600 * 1000L;
    private static final MessageReceiptLog I = new MessageReceiptLog();
    public static MessageReceiptLog get() { return I; }

    private MessageReceiptLog() {}

    private SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 返回 true 表示首次收到（应落库）；false 表示重启前已收过（只补回 ACK） */
    public synchronized boolean firstSeen(Context c, String msgId) {
        if (c == null || msgId == null || msgId.isEmpty()) return true;
        try {
            SharedPreferences sp = p(c);
            Set<String> all = new LinkedHashSet<String>(
                    sp.getStringSet(KEY, new LinkedHashSet<String>()));
            if (all.contains(msgId)) return false;
            // 淘汰超额与过期条目，表不膨胀
            java.util.List<String> drop = new java.util.ArrayList<String>();
            long now = System.currentTimeMillis();
            for (String k : all) {
                long ts = sp.getLong("t_" + k, 0);
                if (ts == 0 || now - ts > TTL_MS) drop.add(k);
            }
            while (all.size() - drop.size() >= MAX) {
                String k = all.iterator().next();
                if (!drop.contains(k)) drop.add(k); else break;
            }
            SharedPreferences.Editor e = sp.edit();
            for (String k : drop) { all.remove(k); e.remove("t_" + k); }
            all.add(msgId);
            e.putStringSet(KEY, all).putLong("t_" + msgId, now).apply();
            return true;
        } catch (Throwable t) { return true; }
    }

    public synchronized int size(Context c) {
        try { return p(c).getStringSet(KEY, new LinkedHashSet<String>()).size(); }
        catch (Throwable t) { return 0; }
    }

    public String status(Context c) {
        return "跨重启收件去重 · 已记 " + size(c) + " 条 msgId · 待重发 ACK "
                + ackPendingCount(c) + " 条";
    }

    // ---------------- 1.0.51：ACK 待发台账 ----------------
    // ACK 也是尽力投递的 UDP/TCP 报文，丢了发送方就永远停在「已发送」并无限补投。
    // 记录「已落库但 ACK 可能未送达」的 msgId，上线/同步/收到重复消息时重发，最多 5 次。
    private static final String AKEY = "acks";
    private static final int ACK_MAX = 256, ACK_RETRY = 5;

    public synchronized void noteAck(Context c, String msgId, String to) {
        if (c == null || msgId == null || msgId.isEmpty()) return;
        try {
            SharedPreferences sp = p(c);
            Set<String> all = new LinkedHashSet<String>(
                    sp.getStringSet(AKEY, new LinkedHashSet<String>()));
            if (!all.contains(msgId)) {
                java.util.List<String> drop = new java.util.ArrayList<String>();
                while (all.size() - drop.size() >= ACK_MAX) {
                    String k = all.iterator().next();
                    if (!drop.contains(k)) drop.add(k); else break;
                }
                SharedPreferences.Editor e = sp.edit();
                for (String k : drop) { all.remove(k); e.remove("a_" + k).remove("n_" + k); }
                all.add(msgId);
                e.putStringSet(AKEY, all).putString("a_" + msgId, to == null ? "" : to)
                 .putInt("n_" + msgId, 0).apply();
            }
        } catch (Throwable ignored) {}
    }

    /** 返回待重发 ACK 的 {msgId, to} 列表（只取未超次数者） */
    public synchronized java.util.List<String[]> pendingAcks(Context c) {
        java.util.List<String[]> out = new java.util.ArrayList<String[]>();
        try {
            SharedPreferences sp = p(c);
            Set<String> all = sp.getStringSet(AKEY, new LinkedHashSet<String>());
            if (all == null) return out;
            for (String k : all) {
                if (sp.getInt("n_" + k, 0) < ACK_RETRY)
                    out.add(new String[]{k, sp.getString("a_" + k, "")});
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public synchronized void ackSent(Context c, String msgId) {
        try {
            SharedPreferences sp = p(c);
            int n = sp.getInt("n_" + msgId, 0) + 1;
            if (n >= ACK_RETRY) {
                Set<String> all = new LinkedHashSet<String>(
                        sp.getStringSet(AKEY, new LinkedHashSet<String>()));
                all.remove(msgId);
                sp.edit().putStringSet(AKEY, all).remove("a_" + msgId).remove("n_" + msgId).apply();
            } else sp.edit().putInt("n_" + msgId, n).apply();
        } catch (Throwable ignored) {}
    }

    /** 发送方确认后可提前结束 ACK 重发；正常由次数上限收敛 */
    public synchronized void ackDone(Context c, String msgId) {
        try {
            SharedPreferences sp = p(c);
            Set<String> all = new LinkedHashSet<String>(
                    sp.getStringSet(AKEY, new LinkedHashSet<String>()));
            all.remove(msgId);
            sp.edit().putStringSet(AKEY, all).remove("a_" + msgId).remove("n_" + msgId).apply();
        } catch (Throwable ignored) {}
    }

    public synchronized int ackPendingCount(Context c) {
        try { return p(c).getStringSet(AKEY, new LinkedHashSet<String>()).size(); }
        catch (Throwable t) { return 0; }
    }

    /**
     * 1.0.52 根因修复：旧版用固定 msgId 做「首次/重复」断言，Yec.selfTest 先跑一次写入，
     * 自检页再跑时 firstSeen 已为 false → 整项「异常」（图一截图即此）。
     * 现在每次用独立随机域，测完 forget() 清掉，任意多次调用幂等且不污染持久化表。
     */
    public static boolean selfTest(Context c) {
        if (c == null) return false;
        String id = "selftest-" + java.util.UUID.randomUUID().toString();
        boolean ok = get().status(c).contains("跨重启收件去重")
                && get().firstSeen(c, id)
                && !get().firstSeen(c, id)
                && get().ackPendingCount(c) >= 0;
        get().forget(c, id);
        return ok;
    }

    /** 删除一条去重记录（自检收尾 / 会话清空时用），不改变其它条目 */
    public synchronized void forget(Context c, String msgId) {
        if (c == null || msgId == null || msgId.isEmpty()) return;
        try {
            SharedPreferences sp = p(c);
            Set<String> all = new LinkedHashSet<String>(
                    sp.getStringSet(KEY, new LinkedHashSet<String>()));
            if (all.remove(msgId))
                sp.edit().putStringSet(KEY, all).remove("t_" + msgId).apply();
        } catch (Throwable ignored) {}
    }
}
