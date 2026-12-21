package com.yuegchat.app.net;

import com.yuegchat.app.core.AppLog;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 自描述 peer 目录（1.0.25）：借鉴 libp2p 的多地址/漫游与 Reticulum 的
 * 「地址可迁移、无源地址绑定」思想，把 uid / account / ip 三者解耦。
 *
 * 旧实现里 account→ip 是单值映射，对方切换 Wi-Fi、IP 变化后就再也点对点发不到；
 * 现在 peer 公告携带 account/uid/name/caps/port/ts，同一账号换地址时只更新 ip，
 * 账号与 uid 不变，离线队列也能据此触发补发。
 */
public final class PeerDirectory {

    public static final String CAP_LAN = "lan", CAP_BT = "bt", CAP_TCP = "tcp", CAP_RELAY = "relay";
    private static final long STALE_MS = 180000L;
    private static final int MAX = 256;
    private static final PeerDirectory I = new PeerDirectory();

    public static final class Peer {
        public final String account, uid, name, ip, caps;
        public final long ts;
        Peer(String account, String uid, String name, String ip, String caps, long ts) {
            this.account = account; this.uid = uid; this.name = name;
            this.ip = ip; this.caps = caps; this.ts = ts;
        }
    }

    private final Map<String, Peer> byAccount = new LinkedHashMap<String, Peer>();

    private PeerDirectory() {}
    public static PeerDirectory get() { return I; }

    /** 生成一份自描述公告（作为 Envelope T_PEER 的 payload） */
    public static String announce(String account, String uid, String name, String caps, String ip) {
        try {
            return new JSONObject().put("account", account == null ? "" : account)
                    .put("uid", uid == null ? "" : uid)
                    .put("name", name == null ? "" : name)
                    .put("caps", caps == null ? CAP_LAN : caps)
                    .put("ip", ip == null ? "" : ip)
                    .put("ts", System.currentTimeMillis()).toString();
        } catch (Throwable t) { return "{}"; }
    }

    /** 观察到一个 peer：返回 true 表示新账号或地址发生迁移（应触发离线队列补发） */
    public synchronized boolean observe(String payload, String ip) {
        try {
            JSONObject o = new JSONObject(payload == null ? "{}" : payload);
            String acc = o.optString("account", "");
            if (acc.isEmpty()) return false;
            String realIp = o.optString("ip", "");
            if (realIp.isEmpty()) realIp = ip == null ? "" : ip;
            if (realIp.isEmpty()) return false;   // 无地址信息时不登记，避免污染路由表
            ip = realIp;
            Peer old = byAccount.get(acc);
            boolean changed = old == null || !ip.equals(old.ip);
            byAccount.put(acc, new Peer(acc, o.optString("uid", ""), o.optString("name", ""),
                    ip, o.optString("caps", CAP_LAN), System.currentTimeMillis()));
            prune();
            return changed;
        } catch (Throwable t) { AppLog.e("PeerDirectory.observe", t); return false; }
    }

    public synchronized String ipOf(String account) {
        Peer p = byAccount.get(account);
        return p == null ? "" : p.ip;
    }

    public synchronized Peer peer(String account) { return byAccount.get(account); }

    /** 1.0.36：供 YEC 自动发现层枚举已识别账号（不暴露内部 Map） */
    public synchronized java.util.List<String> accounts() {
        return new java.util.ArrayList<String>(byAccount.keySet());
    }

    public synchronized int size() { return byAccount.size(); }

    public synchronized String summary() {
        StringBuilder b = new StringBuilder();
        b.append(byAccount.size()).append(" 台已识别账号");
        int n = 0;
        for (Peer p : byAccount.values()) {
            if (n++ >= 4) break;
            b.append(" · ").append(p.account).append("@").append(p.ip);
        }
        return b.toString();
    }

    private void prune() {
        long now = System.currentTimeMillis();
        java.util.Iterator<Map.Entry<String, Peer>> it = byAccount.entrySet().iterator();
        while (it.hasNext()) if (now - it.next().getValue().ts > STALE_MS) it.remove();
        while (byAccount.size() > MAX) {
            String k = byAccount.keySet().iterator().next();
            byAccount.remove(k);
        }
    }
}
