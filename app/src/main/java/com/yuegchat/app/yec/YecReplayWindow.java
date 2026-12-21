package com.yuegchat.app.yec;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;

/**
 * YEC 1.0.37 · 防重放滑动窗口（评审 P2-9 修复）。
 *
 * 旧版用「严格递增 seq 水位」：
 *   · 移动网络/UDP 乱序到达时，seq 较小的后到包被当成回退直接丢 → 掉消息；
 *   · 水位只在内存，进程重启后同一密文（5 分钟窗口内）可再次投递 → 重放。
 *
 * 现在每会话维护 (high, 64-bit bitmap)：
 *   high       已认证通过的最大 seq
 *   bitmap[0]  对应 high，bitmap[k] 对应 high-k
 *   · seq > high              → 允许（新包）
 *   · seq <= high - 64        → 拒绝（滑出窗口，太旧）
 *   · high - seq 位已置 1     → 拒绝（窗口内重放）
 *   · 其余                    → 允许（窗口内乱序到达）
 *
 * 检查与提交分离：GCM 认证通过才 commit，认证失败绝不推进窗口，
 * 避免攻击者用伪造包把水位推高造成自我拒绝服务。commit 内二次检查防并发竞争。
 * 状态持久化到 SharedPreferences，进程重启后自动恢复，重启不再可重放。
 */
public final class YecReplayWindow {

    public static final int WIDTH = 64;
    private static final String PREF = "yec_replay_window_v1";
    private static final String S_H = "_h", S_B = "_b";

    private static final YecReplayWindow I = new YecReplayWindow();
    public static YecReplayWindow get() { return I; }

    private static final class State {
        long high;
        long bitmap;
        State(long h, long b) { high = h; bitmap = b; }
    }

    private final Map<String, State> mem = new HashMap<String, State>();
    private volatile SharedPreferences sp;
    private volatile long accepted = 0, rejected = 0, outOfOrder = 0, persisted = 0;

    private YecReplayWindow() {}

    /** 由 Application 安装时调用；未 init 时退化为纯内存（自检可用） */
    public void init(Context c) {
        if (c == null) return;
        try {
            SharedPreferences p = c.getApplicationContext()
                    .getSharedPreferences(PREF, Context.MODE_PRIVATE);
            synchronized (mem) {
                sp = p;
                mem.clear();
                for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
                    String k = e.getKey();
                    if (!k.endsWith(S_H)) continue;
                    String key = k.substring(0, k.length() - S_H.length());
                    Object hv = e.getValue();
                    if (!(hv instanceof Long)) continue;
                    Object bv = p.getAll().get(key + S_B);
                    long bits = bv instanceof Long ? (Long) bv : 0L;
                    mem.put(key, new State((Long) hv, bits));
                }
            }
        } catch (Throwable t) {
            try { com.yuegchat.app.core.AppLog.e("YecReplayWindow.init", t); } catch (Throwable ignored) {}
        }
    }

    /** 认证前检查：不推进任何状态 */
    public boolean accept(String key, long seq) {
        if (key == null) return false;
        if (seq < 0) { rejected++; return false; }
        synchronized (mem) {
            State s = mem.get(key);
            if (s == null) return true;
            if (seq > s.high) return true;
            long delta = s.high - seq;
            if (delta >= WIDTH) { rejected++; return false; }
            if (((s.bitmap >>> (int) delta) & 1L) != 0L) { rejected++; return false; }
            outOfOrder++;
            return true;
        }
    }

    /** GCM 认证通过后提交：二次检查 + 推进窗口 + 落盘；返回 false 表示竞争失败应丢弃 */
    public boolean commit(String key, long seq) {
        if (key == null || seq < 0) return false;
        synchronized (mem) {
            State s = mem.get(key);
            if (s == null) {
                mem.put(key, new State(seq, 1L));
            } else {
                if (seq > s.high) {
                    long shift = seq - s.high;
                    long bits = shift >= WIDTH ? 0L : (s.bitmap << (int) shift);
                    s.bitmap = bits | 1L;
                    s.high = seq;
                } else {
                    long delta = s.high - seq;
                    if (delta >= WIDTH) { rejected++; return false; }
                    if (((s.bitmap >>> (int) delta) & 1L) != 0L) { rejected++; return false; }
                    s.bitmap |= (1L << (int) delta);
                    outOfOrder++;
                }
            }
            accepted++;
            State cur = mem.get(key);
            SharedPreferences p = sp;
            if (p != null) {
                try {
                    p.edit().putLong(key + S_H, cur.high).putLong(key + S_B, cur.bitmap).apply();
                    persisted++;
                } catch (Throwable t) {
                    try { com.yuegchat.app.core.AppLog.e("YecReplayWindow.persist", t); }
                    catch (Throwable ignored) {}
                }
            }
            return true;
        }
    }

    /** 窗口内已认证会话数（可观测） */
    public int sessions() { synchronized (mem) { return mem.size(); } }

    public String status() {
        return "YEC 防重放窗口 · " + WIDTH + " 位滑动 · 会话 " + sessions()
                + " · 接受 " + accepted + " / 拒绝 " + rejected
                + " / 乱序 " + outOfOrder + " · 落盘 " + persisted
                + " · " + (sp == null ? "内存模式" : "持久化已启用");
    }
}
