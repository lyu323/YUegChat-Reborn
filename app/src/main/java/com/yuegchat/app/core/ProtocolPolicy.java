package com.yuegchat.app.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 协议策略层（1.0.25）：把「聊天/IM 架构」参考项目里可落地的机制收成一处。
 *
 * 借鉴 Tencent/mars STN 的前后台区分与弱网重连、微信 Sequence/ACK 水位、
 * OpenIM / 野火 IM 的消息序与离线补发思路，但不引入任何服务端依赖。
 *
 * · 前台/后台心跳间隔分离 + 指数退避重连预算
 * · 每发件单调递增 seq，收件侧记录每对端水位、检测缺失区间
 * · 链路策略统一开关：默认加密、中继转发、离线队列
 */
public final class ProtocolPolicy {

    public static final long HEARTBEAT_FOREGROUND_MS = 15000L;
    public static final long HEARTBEAT_BACKGROUND_MS = 45000L;
    public static final int MAX_RECONNECT = 4;
    public static final int MAX_RELAY_HOPS = 1;

    private static final AtomicLong SEQ = new AtomicLong(System.currentTimeMillis() / 1000L);
    private static final Map<String, Long> WATERMARK = new LinkedHashMap<String, Long>();
    private static final int MAX_WATERMARK = 256;
    private static volatile boolean foreground = true;

    private ProtocolPolicy() {}

    public static void setForeground(boolean fg) { foreground = fg; }

    public static long heartbeatMs() {
        return foreground ? HEARTBEAT_FOREGROUND_MS : HEARTBEAT_BACKGROUND_MS;
    }

    /** 指数退避：1s → 2s → 4s → 8s，封顶 8s */
    public static long reconnectBackoffMs(int attempt) {
        long v = 1000L << Math.min(Math.max(attempt, 0), 3);
        return v;
    }

    public static long nextSeq() { return SEQ.getAndIncrement(); }

    /**
     * 收件水位：返回缺失条数（>0 表示中间有洞，可提示「补拉」），0 表示连续。
     * 用 Rust 去重表之外的独立状态，避免与去重语义混淆。
     */
    public static synchronized long observe(String from, long seq) {
        if (from == null || from.isEmpty() || seq <= 0) return 0;
        Long last = WATERMARK.get(from);
        long gap = last == null ? 0 : Math.max(0, seq - last - 1);
        if (last == null || seq > last) WATERMARK.put(from, seq);
        while (WATERMARK.size() > MAX_WATERMARK) {
            String k = WATERMARK.keySet().iterator().next();
            WATERMARK.remove(k);
        }
        return gap;
    }

    public static synchronized long watermark(String from) {
        Long v = WATERMARK.get(from);
        return v == null ? 0 : v;
    }

    public static String summary() {
        return "心跳 " + heartbeatMs() / 1000 + "s（" + (foreground ? "前台" : "后台")
                + "） · 序号 " + SEQ.get() + " · 水位 " + WATERMARK.size() + " 对端"
                + " · 重连预算 " + MAX_RECONNECT + " 次 · 中继 " + MAX_RELAY_HOPS + " 跳";
    }
}
