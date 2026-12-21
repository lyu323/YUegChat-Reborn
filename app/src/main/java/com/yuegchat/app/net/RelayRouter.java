package com.yuegchat.app.net;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.ProtocolPolicy;

import org.json.JSONObject;

/**
 * 有限一跳中继（1.0.25）：借鉴 libp2p 的 relay / gossipsub 与 Meshtastic 的 mesh 转发。
 *
 * 不是给「发给我的」消息用，而是收到「定点给第三方」且本机可达的信封时，
 * 在 TTL 与跳数预算内代转一次：hop+1、去重表拦截环路、不落本机聊天库。
 * 默认严格：MAX_RELAY_HOPS=1，不允许无限泛洪，避免之前的软重启/耗电问题重演。
 */
public final class RelayRouter {

    private static volatile int relayed = 0;
    private RelayRouter() {}
    public static int relayed() { return relayed; }

    /** 判断是否需要代转，返回要重发的 raw；不需要返回空串 */
    public static String shouldRelay(String raw, String me) {
        try {
            if (raw == null || !raw.startsWith(Envelope.PREFIX)) return "";
            JSONObject o = new JSONObject(raw.substring(Envelope.PREFIX.length()));
            if (Envelope.T_ACK.equals(o.optString("type"))) return "";
            int hop = o.optInt("hop", 0);
            long ttl = o.optLong("ttl", 0);
            if (hop >= ProtocolPolicy.MAX_RELAY_HOPS || ttl <= 0) return "";
            String to = o.optString("to", "");
            if (to.isEmpty() || to.equals(me)) return "";
            String from = o.optString("from", "");
            if (from.equals(me)) return "";
            // 必须与本机已知 peer 有路由，否则不乱发
            if (PeerDirectory.get().ipOf(to).isEmpty()) return "";
            String msgId = o.optString("msgId", "");
            if (msgId.isEmpty() || !DeliveryTracker.firstSeen("relay:" + msgId)) return "";
            o.put("hop", hop + 1);
            return Envelope.PREFIX + o.toString();
        } catch (Throwable t) { AppLog.e("RelayRouter.shouldRelay", t); return ""; }
    }

    public static void counted() { relayed++; }
}
