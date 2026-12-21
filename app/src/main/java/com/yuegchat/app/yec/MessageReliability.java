package com.yuegchat.app.yec;

import android.content.Context;

import com.yuegchat.app.net.LocalNetworkClient;
import com.yuegchat.app.net.LocalNetworkServer;
import com.yuegchat.app.nearby.LanHub;
import com.yuegchat.app.nearby.BtHub;
import com.yuegchat.app.net.OfflineQueue;
import com.yuegchat.app.utils.TransferLedger;

/**
 * 1.0.50 · YEC 统一可靠投递门面（钱包 / 聊天 / 好友三系统共用）。
 *
 * 用户反馈：「我不在线 / 后台滑了 / 挂后台，别人发信息给我，我收不到」，
 * 与上一轮「收付款码转账丢单」是同一个病根 —— 投递是即发即忘的 UDP 广播，
 * 没有 ACK 闭环、没有持久化台账、没有上线补投。
 *
 * 现在三个业务系统收敛到同一套存储转发契约：
 *  · 聊天/资料卡/媒体元数据/好友请求/到账通知  → OfflineQueue（加密在途台账，ACK 才出队）
 *  · 钱包转账（有金额语义、需超时冲正）        → TransferLedger（在途台账 + 24h 红冲）
 *  · 收件侧                                    → DeliveryTracker + MessageReceiptLog 双层幂等
 *
 * 触发点统一在这里：App 启动 / 任意页面回前台 / 通道 init / 发现对端 / 一次成功投递 /
 * 聊天页 / 钱包页，全部调 retry()，带节流与防重入，避免补投风暴。
 *
 * 边界：仍是本机记账与局域网直连，无服务端；24h/12 次上限后如实淘汰，
 * 不假装「已送达」。ACK 本身也是尽力投递，故收件侧保留跨重启去重兜底。
 */
public final class MessageReliability {

    private static final MessageReliability I = new MessageReliability();
    public static MessageReliability get() { return I; }

    private static final long THROTTLE_MS = 8000L;
    private static final long SYNC_THROTTLE_MS = 6000L;
    private static final long DIRECTED_THROTTLE_MS = 4000L;
    private volatile long lastRetry = 0L, lastSync = 0L, lastDirected = 0L;
    private volatile boolean inRetry = false;
    private volatile long retriedMessages = 0, retriedTransfers = 0, retryRounds = 0;
    private volatile long syncRounds = 0, directedRetries = 0, ackReplays = 0;
    private volatile String lastResult = "就绪";

    private MessageReliability() {}

    /** 由 YecSend.init 安装，不改变 17 组件数 */
    public static void init(Context c) {
        I.lastRetry = 0L; I.lastSync = 0L; I.lastDirected = 0L; I.inRetry = false;
        I.lastResult = "就绪 · 三系统统一可靠投递契约 + 上线同步握手";
    }

    /** 1.0.51：优先定向发给目标，再兜底全通道广播（减少无关对端收到补投） */
    private static boolean sendRaw(Context c, String raw, String peer) {
        try {
            if (peer != null && !peer.isEmpty()) {
                com.yuegchat.app.nearby.LanHub lan = com.yuegchat.app.nearby.LanHub.get(c);
                String ip = lan.ipOf(peer);
                if (ip.isEmpty()) ip = com.yuegchat.app.net.PeerDirectory.get().ipOf(peer);
                if (!ip.isEmpty()) lan.send(ip, raw);
            }
        } catch (Throwable ignored) {}
        return sendRaw(c, raw);
    }

    /** 全通道尽力重投一条原始信封（成功不删台账，ACK 才删） */
    private static boolean sendRaw(Context c, String raw) {
        try {
            int n = 0;
            LanHub lan = LanHub.get(c);
            for (String p : lan.snapshot().keySet()) if (lan.send(p, raw)) n++;
            String bc = lan.localIp().replaceAll("\\.\\d+$", ".255");
            if (lan.send(bc, raw)) n++;
            LocalNetworkClient cli = LocalNetworkClient.get(c);
            if (cli.isConnected() && cli.send("", raw)) n++;
            try { BtHub bt = BtHub.get(c); if (bt.isServing()) n += bt.send(raw); }
            catch (Throwable ignored) {}
            try {
                String host = com.yuegchat.app.net.TransportHub.prefs(c)
                        .getString("remote_host", "");
                if (!host.isEmpty() && LocalNetworkServer.get(c).sendHttpSync(host, raw)) n++;
            } catch (Throwable ignored) {}
            return n > 0;
        } catch (Throwable t) { return false; }
    }

    /**
     * 补投所有未确认业务：聊天/好友/资料卡在途信封 + 钱包在途转账。
     * 返回本次补投的消息条数（钱包台账笔数并入状态文本）。
     */
    public static int retry(Context c) {
        if (c == null) return 0;
        long now = System.currentTimeMillis();
        if (I.inRetry || now - I.lastRetry < THROTTLE_MS) return 0;
        I.inRetry = true;
        I.lastRetry = now;
        try {
            int n = OfflineQueue.get().retry(c, new OfflineQueue.Sender() {
                @Override public boolean send(String raw) { return sendRaw(c, raw); }
            });
            String wallets = "";
            try { wallets = TransferLedger.get(c).retry(c); }
            catch (Throwable ignored) {}
            I.retriedMessages += n;
            I.retryRounds++;
            int acks = replayAcks(c);
            I.lastResult = "补投 " + n + " 条 · " + wallets + " · 重发 ACK " + acks
                    + " 条 · " + OfflineQueue.get().status(c);
            if (n > 0 || !wallets.isEmpty()) {
                // 三系统统一接 YEC 架构总线：钱包 / 投递 / 好友各自刷新版本号事件
                try { YecStore.get().commit(YecTopic.IM_DELIVERY); } catch (Throwable ignored) {}
                try { YecStore.get().commit(YecStore.WALLET); } catch (Throwable ignored) {}
            }
            return n;
        } catch (Throwable t) {
            I.lastResult = "补投异常 " + t.getClass().getSimpleName();
            return 0;
        } finally { I.inRetry = false; }
    }

    /**
     * 1.0.51：我上线 / 回前台 / 进聊天页 —— 主动发「上线同步请求」，
     * 请在线的对端把发给我的、未 ACK 的消息补投过来；同时补投自己的在途台账、重发待确认 ACK。
     * 这是「后台被滑 / 不在线时别人发消息成功但我没收到」的最后一环：
     * 只靠发送方自己的触发点，接收方杀进程期间的消息永远没人去要。
     */
    public static int sync(final Context c, final String peer) {
        if (c == null) return 0;
        long now = System.currentTimeMillis();
        boolean directed = peer != null && !peer.isEmpty();
        if (directed) {
            if (now - I.lastDirected < DIRECTED_THROTTLE_MS) return 0;
            I.lastDirected = now;
        } else {
            if (now - I.lastSync < SYNC_THROTTLE_MS) return 0;
            I.lastSync = now;
        }
        I.syncRounds++;
        final Context ctx = c.getApplicationContext();
        com.yuegchat.app.core.AppExecutors.io(new Runnable() {
            @Override public void run() {
                try {
                    // 定向给当前会话对端；空 peer 则广播（所有在线对端都会响应）
                    String raw = com.yuegchat.app.net.Envelope
                            .syncRequest(ctx, peer == null ? "" : peer).encode();
                    sendRaw(ctx, raw, peer);
                    // 顺带发一次自描述公告，让对端学到新地址
                    try {
                        String acc = com.yuegchat.app.utils.SessionManager
                                .getInstance(ctx).getAccountId();
                        com.yuegchat.app.net.Envelope ann =
                                com.yuegchat.app.net.Envelope.peerAnnounce(ctx, acc,
                                        com.yuegchat.app.utils.ProfileStore.displayName(ctx, acc),
                                        com.yuegchat.app.net.PeerDirectory.CAP_LAN,
                                        com.yuegchat.app.nearby.LanHub.get(ctx).localIp());
                        sendRaw(ctx, ann.encode(), peer);
                    } catch (Throwable ignored) {}
                    if (directed) retryFor(ctx, peer);
                    else retry(ctx);
                } catch (Throwable t) {
                    I.lastResult = "上线同步异常 " + t.getClass().getSimpleName();
                }
            }
        });
        return 1;
    }

    /** 收到对端 sync / sync_ack：只补投发给它的在途信封（定向，避免补投风暴） */
    public static int retryFor(final Context c, final String peer) {
        if (c == null || peer == null || peer.isEmpty()) return 0;
        long now = System.currentTimeMillis();
        if (now - I.lastDirected < DIRECTED_THROTTLE_MS && I.syncRounds > 1) return 0;
        int n = OfflineQueue.get().retryFor(c, peer, new OfflineQueue.Sender() {
            @Override public boolean send(String raw) { return sendRaw(c, raw, peer); }
        });
        I.directedRetries += n;
        try { replayAcks(c); } catch (Throwable ignored) {}
        if (n > 0) {
            I.lastResult = "收到上线同步 · 定向补投 " + n + " 条给 " + peer;
            try { YecStore.get().commit(YecTopic.IM_DELIVERY); } catch (Throwable ignored) {}
        }
        return n;
    }

    /** 收到 sync 时回一次性应答，请对方也补投发给我的消息（双向握手，不循环） */
    public static void syncAck(final Context c, final String to) {
        if (c == null) return;
        com.yuegchat.app.core.AppExecutors.io(new Runnable() {
            @Override public void run() {
                try {
                    String raw = com.yuegchat.app.net.Envelope.syncAck(c, to).encode();
                    sendRaw(c, raw, to);
                } catch (Throwable ignored) {}
            }
        });
    }

    /** 1.0.51：ACK 多通道 + 记入待重发台账（旧版只按 LanHub.ipOf 单路发，丢了就永久「已发送」） */
    public static int sendAck(Context c, String msgId, String to, String sourceIp) {
        if (c == null || msgId == null || msgId.isEmpty()) return 0;
        final Context ctx = c.getApplicationContext();
        try { com.yuegchat.app.net.MessageReceiptLog.get().noteAck(ctx, msgId, to); }
        catch (Throwable ignored) {}
        String ack = com.yuegchat.app.net.Envelope.ackFor(ctx, msgId, to);
        if (ack.isEmpty()) return 0;
        int n = 0;
        try {
            com.yuegchat.app.nearby.LanHub lan = com.yuegchat.app.nearby.LanHub.get(ctx);
            String ip = lan.ipOf(to);
            if (ip.isEmpty()) ip = com.yuegchat.app.net.PeerDirectory.get().ipOf(to);
            if (ip.isEmpty() && sourceIp != null && !sourceIp.isEmpty()) ip = sourceIp;
            if (!ip.isEmpty() && lan.send(ip, ack)) n++;
            String bc = lan.localIp().replaceAll("\\.\\d+$", ".255");
            if (lan.send(bc, ack)) n++;
            for (String p : lan.snapshot().keySet()) if (lan.send(p, ack)) n++;
        } catch (Throwable ignored) {}
        try {
            com.yuegchat.app.net.LocalNetworkClient cli =
                    com.yuegchat.app.net.LocalNetworkClient.get(ctx);
            if (cli.isConnected() && cli.send(to, ack)) n++;
        } catch (Throwable ignored) {}
        try {
            com.yuegchat.app.nearby.BtHub bt = com.yuegchat.app.nearby.BtHub.get(ctx);
            if (bt.isServing()) n += bt.send(ack);
        } catch (Throwable ignored) {}
        try {
            String host = com.yuegchat.app.net.TransportHub.prefs(ctx)
                    .getString("remote_host", "");
            if (!host.isEmpty() && com.yuegchat.app.net.LocalNetworkServer
                    .get(ctx).sendHttpSync(host, ack)) n++;
        } catch (Throwable ignored) {}
        try { com.yuegchat.app.net.MessageReceiptLog.get().ackSent(ctx, msgId); }
        catch (Throwable ignored) {}
        return n;
    }

    /** 重发所有「可能没送达」的 ACK，让发送方结束台账与「已发送」状态 */
    public static int replayAcks(Context c) {
        if (c == null) return 0;
        int n = 0;
        try {
            java.util.List<String[]> list =
                    com.yuegchat.app.net.MessageReceiptLog.get().pendingAcks(c);
            for (String[] x : list) {
                String ack = com.yuegchat.app.net.Envelope.ackFor(c, x[0], x[1]);
                if (ack.isEmpty()) continue;
                if (sendRaw(c, ack, x[1])) n++;
                com.yuegchat.app.net.MessageReceiptLog.get().ackSent(c, x[0]);
            }
            I.ackReplays += n;
        } catch (Throwable ignored) {}
        return n;
    }

    /** 自检页 / 诊断 / YU盾 报告可读状态 */
    public static String status(Context c) {
        return "YEC 可靠投递 · " + OfflineQueue.get().status(c)
                + " · " + TransferLedger.get(c).status()
                + " · " + com.yuegchat.app.net.MessageReceiptLog.get().status(c)
                + " · 累计补投 " + I.retriedMessages + " 条 / " + I.retryRounds + " 轮"
                + " · 上线同步 " + I.syncRounds + " 次 / 定向补投 " + I.directedRetries
                + " 条 / ACK 重发 " + I.ackReplays + " 条"
                + " · " + I.lastResult;
    }

    public static String lastResult() { return I.lastResult; }
    public static long retriedMessages() { return I.retriedMessages; }

    /** 自检用纯契约，不触发任何投递 */
    public static boolean selfTest(Context c) {
        return status(c).contains("YEC 可靠投递")
                && OfflineQueue.get().status(c).contains("消息在途台账")
                && TransferLedger.selfTest(c)
                && com.yuegchat.app.net.MessageReceiptLog.get().status(c).contains("跨重启收件去重")
                && com.yuegchat.app.net.Envelope.T_SYNC.equals("sync")
                && com.yuegchat.app.net.Envelope.T_SYNC_ACK.equals("sync_ack")
                && com.yuegchat.app.net.Envelope.syncRequest(c, "ygB").type
                        .equals(com.yuegchat.app.net.Envelope.T_SYNC);
    }
}
