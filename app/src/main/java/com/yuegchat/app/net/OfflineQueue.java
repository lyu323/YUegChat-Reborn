package com.yuegchat.app.net;

import android.content.Context;
import android.content.SharedPreferences;

import com.yuegchat.app.core.AppLog;

import java.util.ArrayList;
import java.util.List;

/**
 * 本机离线队列（1.0.25）：借鉴 OpenIM / 野火 IM 的离线队列与 Briar / bitchat
 * 的「存储后转发」思想 —— 没有通道时先把信封留在本地，对端上线（收到 peer 公告）
 * 或通道恢复时补发，而不是直接丢掉。
 *
 * 用 SharedPreferences 做轻量持久化（无新表、无迁移），队列封顶 200 条，
 * 每条最多补投 12 次，超过 TTL 自动淘汰，避免无限堆积耗电耗内存。
 *
 * 1.0.50（离线收不到消息的根因修复）：旧版只在「0 个通道成功」时入队，
 * 且 flush() 一旦 send 成功立刻删条目。UDP 广播成功只代表本机写出去了，
 * 对端后台被滑 / 不在线时照样算 n>0，于是既不入队也不补投，消息永久丢失。
 * 现在改为 **ACK 驱动在途台账**：所有非 ACK/公告/信令信封投递前都入队，
 * 只有收到对端 T_ACK 才 confirm() 出队；retry() 在启动/回前台/通道恢复时补投，
 * 补投成功不删条目，直到 ACK 或过期。
 *
 * 1.0.44（P0/阶段 3「离线队列加密」）：旧版把完整信封**明文**写进 SP，
 * root 或备份提取即可读到全部待发消息内容。现在信封统一经 YEC1V 保管库
 * （设备主密钥 + GCM 认证）加密后落盘；主密钥不可用时拒绝入队，绝不退回明文。
 * 兼容覆盖安装：读取时遇到旧明文条目仍可投递一次，但不再产生新的明文条目。
 */
public final class OfflineQueue {

    private static final String PREF = "yueg_offline_queue";
    private static final int MAX = 200;
    /** 1.0.50：ACK 驱动后允许更多次补投，避免对方长时间后台时被 3 次上限淘汰 */
    private static final int MAX_RETRY = 12;
    private static final long TTL_MS = 24 * 3600 * 1000L;
    private static final OfflineQueue I = new OfflineQueue();

    private OfflineQueue() {}
    public static OfflineQueue get() { return I; }

    private SharedPreferences p(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 投递失败（0 个通道成功）时入队；同一 msgId 不重复入队 */
    public synchronized void enqueue(Context c, String msgId, String raw) {
        if (c == null || raw == null || raw.isEmpty()) return;
        String sealed = seal(c, raw);
        if (sealed.isEmpty()) return;    // 主密钥不可用 → 拒绝明文入队（不静默降级）
        try {
            SharedPreferences sp = p(c);
            String key = msgId == null || msgId.isEmpty() ? String.valueOf(raw.hashCode()) : msgId;
            if (sp.contains(key)) return;
            java.util.Set<String> all = new java.util.LinkedHashSet<String>(
                    sp.getStringSet("keys", new java.util.HashSet<String>()));
            // 清理过期与超额，保证队列不膨胀
            List<String> drop = new ArrayList<String>();
            long now = System.currentTimeMillis();
            for (String k : all) {
                long ts = sp.getLong(k + "_ts", 0);
                int r = sp.getInt(k + "_r", 0);
                if (ts == 0 || now - ts > TTL_MS || r >= MAX_RETRY) drop.add(k);
            }
            SharedPreferences.Editor e = sp.edit();
            for (String k : drop) { all.remove(k); e.remove(k).remove(k + "_ts").remove(k + "_r"); }
            while (all.size() >= MAX) {
                String k = all.iterator().next();
                all.remove(k); e.remove(k).remove(k + "_ts").remove(k + "_r");
            }
            all.add(key);
            e.putString(key, sealed).putLong(key + "_ts", now).putInt(key + "_r", 0)
             .putStringSet("keys", all).apply();
        } catch (Throwable t) { AppLog.e("OfflineQueue.enqueue", t); }
    }

    /** 通道恢复/发现对端时补发；返回成功发出的条数 */
    public synchronized int flush(Context c, Sender sender) {
        if (c == null || sender == null) return 0;
        int ok = 0;
        try {
            SharedPreferences sp = p(c);
            java.util.Set<String> all = new java.util.LinkedHashSet<String>(
                    sp.getStringSet("keys", new java.util.HashSet<String>()));
            List<String> done = new ArrayList<String>();
            for (String k : all) {
                String stored = sp.getString(k, "");
                if (stored.isEmpty()) { done.add(k); continue; }
                String raw = open(stored);
                if (raw.isEmpty()) { done.add(k); continue; }   // 密文校验失败直接淘汰
                int r = sp.getInt(k + "_r", 0);
                if (r >= MAX_RETRY || System.currentTimeMillis() - sp.getLong(k + "_ts", 0) > TTL_MS) {
                    done.add(k); continue;
                }
                if (sender.send(raw)) { done.add(k); ok++; }
                else sp.edit().putInt(k + "_r", r + 1).apply();
            }
            SharedPreferences.Editor e = sp.edit();
            for (String k : done) { all.remove(k); e.remove(k).remove(k + "_ts").remove(k + "_r"); }
            e.putStringSet("keys", all).apply();
        } catch (Throwable t) { AppLog.e("OfflineQueue.flush", t); }
        return ok;
    }

    /**
     * 1.0.50：收到对端 ACK → 该 msgId 真正结束生命周期。
     * 旧版 flush() 成功即删，没有 ACK 闭环，是「别人发了、我收不到」的核心缺口。
     */
    public synchronized boolean confirm(Context c, String msgId) {
        if (c == null || msgId == null || msgId.isEmpty()) return false;
        try {
            SharedPreferences sp = p(c);
            if (!sp.contains(msgId)) return false;
            java.util.Set<String> all = new java.util.LinkedHashSet<String>(
                    sp.getStringSet("keys", new java.util.HashSet<String>()));
            all.remove(msgId);
            sp.edit().remove(msgId).remove(msgId + "_ts").remove(msgId + "_r")
              .putStringSet("keys", all).apply();
            return true;
        } catch (Throwable t) { return false; }
    }

    /**
     * 1.0.50：ACK 驱动的补投（成功不删条目，只累计次数）。
     * 与 flush() 的区别：flush 是「一次性尽力发出并清理」的旧语义，
     * retry 是「只要没 ACK 就一直留着」的存储转发语义。
     */
    public synchronized int retry(Context c, Sender sender) { return retry(c, sender, null); }

    /** 1.0.51：只补投「发给指定账号」的条目（收到对方上线同步请求时定向用） */
    public synchronized int retryFor(final Context c, final String peer, Sender sender) {
        if (peer == null || peer.isEmpty()) return retry(c, sender);
        return retry(c, sender, new Filter() {
            @Override public boolean accept(String raw) {
                try {
                    Envelope e = Envelope.parse(raw);
                    // to 为空 = 广播信封，也纳入补投（对端同样可能漏收）
                    return e != null && (e.to.isEmpty() || peer.equals(e.to));
                } catch (Throwable t) { return false; }
            }
        });
    }

    private synchronized int retry(Context c, Sender sender, Filter filter) {
        if (c == null || sender == null) return 0;
        int sent = 0;
        try {
            SharedPreferences sp = p(c);
            java.util.Set<String> all = new java.util.LinkedHashSet<String>(
                    sp.getStringSet("keys", new java.util.HashSet<String>()));
            List<String> drop = new ArrayList<String>();
            long now = System.currentTimeMillis();
            SharedPreferences.Editor e = sp.edit();
            for (String k : all) {
                String stored = sp.getString(k, "");
                int r = sp.getInt(k + "_r", 0);
                if (stored.isEmpty() || r >= MAX_RETRY
                        || now - sp.getLong(k + "_ts", 0) > TTL_MS) { drop.add(k); continue; }
                String raw = open(stored);
                if (raw.isEmpty()) { drop.add(k); continue; }
                if (filter != null && !filter.accept(raw)) continue;   // 定向补投：跳过别人的会话
                if (sender.send(raw)) { sent++; e.putInt(k + "_r", r + 1); }
            }
            for (String k : drop) { all.remove(k); e.remove(k).remove(k + "_ts").remove(k + "_r"); }
            e.putStringSet("keys", all).apply();
        } catch (Throwable t) { AppLog.e("OfflineQueue.retry", t); }
        return sent;
    }

    /** 在途台账可观测状态（自检页 / 诊断 / YU盾 报告） */
    public synchronized String status(Context c) {
        try {
            SharedPreferences sp = p(c);
            java.util.Set<String> all = sp.getStringSet("keys", new java.util.HashSet<String>());
            int n = all == null ? 0 : all.size();
            long oldest = Long.MAX_VALUE; int maxR = 0;
            if (all != null) for (String k : all) {
                long ts = sp.getLong(k + "_ts", 0);
                if (ts > 0 && ts < oldest) oldest = ts;
                maxR = Math.max(maxR, sp.getInt(k + "_r", 0));
            }
            return "消息在途台账 · 待 ACK " + n + " 条 · 最多补投 " + maxR + " 次"
                    + (oldest == Long.MAX_VALUE ? "" : " · 最早 " + (System.currentTimeMillis() - oldest) / 1000 + "s 前");
        } catch (Throwable t) { return "消息在途台账 · 不可读"; }
    }

    public synchronized int size(Context c) {
        try { return p(c).getStringSet("keys", new java.util.HashSet<String>()).size(); }
        catch (Throwable t) { return 0; }
    }

    /** 设备主密钥不可用/认证失败都返回空串，调用方据此拒绝降级 */
    private static String seal(Context c, String raw) {
        try {
            String k = com.yuegchat.app.utils.CryptoUtils.getMasterKey();
            if (k.isEmpty()) throw new IllegalStateException("设备主密钥不可用");
            return com.yuegchat.app.yec.YecCipher.vaultSeal(k, raw);
        } catch (Throwable t) {
            try { com.yuegchat.app.yec.YecMetrics.get().keyVaultFailure(); } catch (Throwable ignored) {}
            try { AppLog.e("OfflineQueue.seal", t); } catch (Throwable ignored) {}
            return "";
        }
    }

    private static String open(String stored) {
        if (stored == null || stored.isEmpty()) return "";
        if (!stored.startsWith(com.yuegchat.app.yec.YecCipher.VAULT_PREFIX))
            return stored;   // 兼容 1.0.43 及更早的明文积压（只读一次，不再产生）
        try {
            String k = com.yuegchat.app.utils.CryptoUtils.getMasterKey();
            if (k.isEmpty()) return "";
            return com.yuegchat.app.yec.YecCipher.vaultOpen(k, stored);
        } catch (Throwable t) { return ""; }
    }

    /** 自检/诊断用：当前队列是否仍有明文残留条目 */
    public synchronized int plaintextCount(Context c) {
        int n = 0;
        try {
            SharedPreferences sp = p(c);
            java.util.Set<String> all = sp.getStringSet("keys", new java.util.HashSet<String>());
            if (all == null) return 0;
            for (String k : all) {
                String v = sp.getString(k, "");
                if (v != null && !v.isEmpty()
                        && !v.startsWith(com.yuegchat.app.yec.YecCipher.VAULT_PREFIX)) n++;
            }
        } catch (Throwable ignored) {}
        return n;
    }

    public interface Sender { boolean send(String raw); }
    /** 定向补投过滤器：只按信封目标账号筛选，解密在台账层完成 */
    public interface Filter { boolean accept(String raw); }
}
