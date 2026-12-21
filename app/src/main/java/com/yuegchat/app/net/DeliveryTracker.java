package com.yuegchat.app.net;

import android.content.Context;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 可靠投递语义层：clientMsgId 去重、ACK 状态、失败原因可解释化。
 * 对应对比报告「消息去重与重试、可诊断可降级」；不引入服务端，只做本机可观测状态。
 */
public final class DeliveryTracker {
    public static final int SENT = 0, DELIVERED = 1, FAILED = 2, PENDING = 3;
    private static final LinkedHashMap<String, Long> SEEN = new LinkedHashMap<String, Long>();
    private static final Map<String, Integer> STATE = new LinkedHashMap<String, Integer>();
    private static final int MAX = 512;

    private DeliveryTracker() {}

    /** 收件去重：同一 msgId 只落库一次，返回 true 表示新消息 */
    public static synchronized boolean firstSeen(String msgId) {
        if (msgId == null || msgId.isEmpty()) return true;
        // 去重状态机下沉 Rust 核心层；不可用才走 Java 表
        if (com.yuegchat.app.core.RustCore.available())
            return com.yuegchat.app.core.RustCore.dedupe(msgId);
        if (SEEN.containsKey(msgId)) return false;
        SEEN.put(msgId, System.currentTimeMillis());
        while (SEEN.size() > MAX) {
            String k = SEEN.keySet().iterator().next();
            SEEN.remove(k); STATE.remove(k);
        }
        return true;
    }

    public static synchronized void mark(String msgId, int state) {
        if (msgId == null) return;
        STATE.put(msgId, state);
        // Rust 去重可用时 SEEN 分支不再修剪，STATE 会无限增长导致内存膨胀：独立封顶
        while (STATE.size() > MAX) {
            String k = STATE.keySet().iterator().next();
            STATE.remove(k);
        }
    }

    public static synchronized int state(String msgId) {
        Integer v = STATE.get(msgId);
        return v == null ? PENDING : v;
    }

    public static String reason(int state) {
        switch (state) {
            case DELIVERED: return "对端已确认（ACK）";
            case FAILED: return "对端离线 / 地址变化 / 连接超时";
            case SENT: return "已发出，等待对端确认";
            default: return "等待发送或通道未就绪";
        }
    }

    /** 连接状态可解释：区分对端离线、地址变化、蓝牙未配对、密文校验失败 */
    @SuppressWarnings("unused")
    public static String diagnose(Context c, boolean lanReachable, boolean btPaired,
                                  boolean keyVerified) {
        StringBuilder sb = new StringBuilder();
        sb.append("· 局域网：").append(lanReachable ? "可达" : "未发现对端（可能 AP 隔离 / 未开机 / 不在同一网段）").append('\n');
        sb.append("· 蓝牙：").append(btPaired ? "已配对" : "未配对或未授权 BLUETOOTH_CONNECT").append('\n');
        sb.append("· 加密会话：").append(keyVerified ? "已验证指纹" : "密钥未导入 / 未核对指纹").append('\n');
        sb.append("· 投递通道：局域网 UDP / 蓝牙 / TCP / HTTP（统一传输层）");
        return sb.toString();
    }
}
