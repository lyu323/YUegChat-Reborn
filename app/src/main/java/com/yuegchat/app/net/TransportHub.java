package com.yuegchat.app.net;

import android.content.Context;
import android.content.SharedPreferences;

import com.yuegchat.app.core.AppExecutors;
import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.data.DataHub;
import com.yuegchat.app.nearby.BtHub;
import com.yuegchat.app.nearby.LanHub;
import com.yuegchat.app.utils.NotifyHelper;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;

/**
 * 统一传输层：补上原架构缺失的「发件侧」。
 *
 * 1.0.14 及之前，DataHub.send / sendSecure / sendGroup 只写本机 SQLite，
 * 聊天页、群聊页、加密会话页从不调用任何网络通道；收件侧（UDP / 蓝牙 / TCP / HTTP）
 * 虽然齐全，但用户既不会自动启动服务，手动发的消息也只从工具页走 —— 表现为
 * 「联网、局域网、蓝牙、加密通话全部没有效果」。
 *
 * 本类做三件事：
 *   · init()：App 启动即拉起局域网监听、本机 TCP/HTTP 服务、蓝牙服务（有权限时）
 *   · deliver()：任何页面发消息落库后，经所有可用通道投递版本化 Envelope
 *   · onRaw()：所有通道统一收件解析（信封目标过滤、msgId 去重、群消息路由、ACK、通知）
 */
public final class TransportHub {

    public static final String PREF = "yueg_transport";
    public static volatile String lastStatus = "传输层未启动";
    public static volatile long sentCount = 0, recvCount = 0;
    private static volatile boolean inited = false;

    private TransportHub() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** App 启动即调用：服务常驻，用户无需先去工具页点「启动」 */
    public static void init(final Context c) {
        if (inited) return;
        inited = true;
        AppExecutors.io(new Runnable() {
            @Override public void run() {
                try {
                    String acc = SessionManager.getInstance(c).getAccountId();
                    String name = ProfileStore.displayName(c, acc);
                    boolean lan = LanHub.get(c).start(acc, name);
                    boolean srv = LocalNetworkServer.get(c).start(null);
                    boolean bt = BtHub.get(c).startServer(acc, name);
                    com.yuegchat.app.core.ProtocolPolicy.setForeground(true);
                    // 1.0.25：自描述 peer 公告，让对端建立「账号↔地址」可迁移映射
                    try {
                        Envelope ann = Envelope.peerAnnounce(c, acc, name,
                                com.yuegchat.app.net.PeerDirectory.CAP_LAN, LanHub.get(c).localIp());
                        String ar = ann.encode();
                        for (String p : LanHub.get(c).snapshot().keySet()) LanHub.get(c).send(p, ar);
                        LanHub.get(c).send(LanHub.get(c).localIp().replaceAll("\\.\\d+$", ".255"), ar);
                    } catch (Throwable ignored) {}
                    // 1.0.51：通道起来后主动向在线对端索要离线期间的消息（上线同步握手），
                    // 内含自身台账补投与待重发 ACK；冷启动/被滑后台后上线都走这条路径。
                    try { com.yuegchat.app.yec.MessageReliability.sync(c, ""); }
                    catch (Throwable ignored) {}
                    lastStatus = "自动启动：局域网 " + (lan ? "✔" : "✘")
                            + " / 本机服务 " + (srv ? "✔" : "✘")
                            + " / 蓝牙 " + (bt ? "✔" : "需授权或开启蓝牙");
                } catch (Throwable t) { AppLog.e("TransportHub.init", t); }
            }
        });
    }

    /** 1.0.43：统一发送调度的投递回调（在 IO 线程回调） */
    public interface DeliveryCallback {
        void onStarted(String msgId);
        void onFinished(String msgId, int channels, boolean ok);
    }

    /** 落库后由 DataHub 调用：把消息真正发出去，而不是只写在自己手机里 */
    public static void deliver(Context c, String to, String gid, String text) {
        deliver(c, to, gid, text, null);
    }

    public static void deliver(Context c, String to, String gid, String text,
                               final DeliveryCallback cb) {
        if (c == null || text == null || text.isEmpty()) return;
        final Context ctx = c.getApplicationContext();
        final Envelope env = Envelope.routed(ctx, to, gid, text);
        if (cb != null) try { cb.onStarted(env.msgId); } catch (Throwable ignored) {}
        final String raw = env.encode();
        // 1.0.50：所有出站信封（聊天/资料卡/到账通知/好友请求/媒体元数据）先入在途台账。
        // 旧版只在 0 通道时入队，UDP 广播「写成功」但对端后台时消息照样永久丢失。
        // ACK/peer 公告/VoIP 实时信令不进台账（补投无意义且会制造风暴）。
        if (!Envelope.T_ACK.equals(env.type) && !Envelope.T_PEER.equals(env.type)
                && !com.yuegchat.app.voip.VoipSignaling.isSignal(text)
                && !isControl(text)) {   // 1.0.55：环境共享等控制报文不进在途台账/离线补投
            try { OfflineQueue.get().enqueue(ctx, env.msgId, raw); }
            catch (Throwable ignored) {}
        }
        // 1.0.47：资料卡在传输层统一附带，覆盖所有发送路径（不只是 YecSend.submit）。
        // 控制报文/资料卡自身不附带，避免递归；shouldAttach 10 分钟节流。
        if (!isControl(text) && com.yuegchat.app.yec.YecProfileCard.shouldAttach(ctx, to)) {
            try {
                String card = com.yuegchat.app.yec.YecProfileCard.build(ctx);
                if (!card.isEmpty()) com.yuegchat.app.yec.YecSend.submitControl(ctx, to, card);
            } catch (Throwable ignored) {}
        }
        final long started = android.os.SystemClock.elapsedRealtime();
        AppExecutors.io(new Runnable() {
            @Override public void run() {
                int n = 0;
                try {
                    LanHub lan = LanHub.get(ctx);
                    if (lan.isRunning()) {
                        String ip = (to == null || to.isEmpty()) ? "" : lan.ipOf(to);
                        if (!ip.isEmpty()) {
                            if (lan.send(ip, raw)) {
                                n++;
                                try { YecTransfer.rememberEndpoint(to, ip); } catch (Throwable ignored) {}
                            }
                        } else {
                            for (String p : lan.snapshot().keySet()) if (lan.send(p, raw)) n++;
                            String bc = lan.localIp().replaceAll("\\.\\d+$", ".255");
                            if (lan.send(bc, raw)) n++;
                        }
                    }
                } catch (Throwable t) { AppLog.e("TransportHub.lan", t); }
                try {
                    BtHub bt = BtHub.get(ctx);
                    if (bt.isServing()) n += bt.send(raw);
                } catch (Throwable t) { AppLog.e("TransportHub.bt", t); }
                try {
                    LocalNetworkClient cli = LocalNetworkClient.get(ctx);
                    if (cli.isConnected() && cli.send(to, raw)) n++;
                } catch (Throwable t) { AppLog.e("TransportHub.tcp", t); }
                try {
                    String host = prefs(ctx).getString("remote_host", "");
                    // 1.0.43：旧版无条件 n++ 制造「假已发送」，现在按对端响应判定
                    if (!host.isEmpty() && LocalNetworkServer.get(ctx).sendHttpSync(host, raw)) {
                        n++;
                        try { YecTransfer.rememberEndpoint(to, host); } catch (Throwable ignored) {}
                    }
                } catch (Throwable t) { AppLog.e("TransportHub.http", t); }
                DeliveryTracker.mark(env.msgId, n > 0 ? DeliveryTracker.SENT : DeliveryTracker.FAILED);
                com.yuegchat.app.core.RustCore.recordDelivery(n > 0,
                        android.os.SystemClock.elapsedRealtime() - started);
                if (n > 0) {
                    sentCount++;
                    // 1.0.50：通道可用即补投「仍未收到 ACK」的全部在途消息，
                    // 不再只清理旧的 0 通道积压（旧 flush 成功就删，没有 ACK 闭环）。
                    int flushed = com.yuegchat.app.yec.MessageReliability.retry(ctx);
                    if (flushed > 0) lastStatus = "已补投 " + flushed + " 条待 ACK 消息";
                    flushOffline(ctx);
                } else {
                    OfflineQueue.get().enqueue(ctx, env.msgId, raw);
                    lastStatus = "未送达：" + DeliveryTracker.reason(DeliveryTracker.FAILED)
                          + " · 已入离线队列（" + OfflineQueue.get().size(ctx) + " 条待补发）";
                }
                if (n > 0) lastStatus = "已投递 " + n + " 个通道 · "
                        + DeliveryTracker.reason(DeliveryTracker.SENT)
                        + " · seq " + env.seq;
                if (cb != null) try { cb.onFinished(env.msgId, n, n > 0); }
                catch (Throwable ignored) {}
            }
        });
    }

    /** 用现有通道补发离线队列，返回成功条数 */
    private static int flushOffline(final Context ctx) {
        return OfflineQueue.get().flush(ctx, new OfflineQueue.Sender() {
            @Override public boolean send(String r) {
                try {
                    LanHub lan = LanHub.get(ctx);
                    int ok = 0;
                    for (String p : lan.snapshot().keySet()) if (lan.send(p, r)) ok++;
                    LocalNetworkClient cli = LocalNetworkClient.get(ctx);
                    if (cli.isConnected() && cli.send("", r)) ok++;
                    try {
                        BtHub bt = BtHub.get(ctx);
                        if (bt.isServing()) ok += bt.send(r);
                    } catch (Throwable ignored) {}
                    try {
                        String host = prefs(ctx).getString("remote_host", "");
                        if (!host.isEmpty() && LocalNetworkServer.get(ctx).sendHttpSync(host, r)) ok++;
                    } catch (Throwable ignored) {}
                    return ok > 0;
                } catch (Throwable t) { return false; }
            }
        });
    }

    /** 所有通道的统一收件入口：信封解析、目标过滤、去重、群路由、ACK 与通知 */
    public static void onRaw(Context c, String from, String name, String raw) {
        onRaw(c, from, name, raw, "");
    }

    /** 带来源 IP 的收件入口（局域网通道使用），供地址迁移与中继路由 */
    public static void onRaw(Context c, String from, String name, String raw, final String sourceIp) {
        if (c == null || raw == null || raw.isEmpty()) return;
        final Context ctx = c.getApplicationContext();
        try {
            String me = SessionManager.getInstance(ctx).getAccountId();
            Envelope e = Envelope.parse(raw);
            if (e != null) {
                if (sourceIp != null && !sourceIp.isEmpty()) {
                    try { YecTransfer.rememberEndpoint(e.from, sourceIp); } catch (Throwable ignored) {}
                }
                if (e.from.equals(me)) return;                       // 自己广播回来的回环
                // 1.0.32：VoIP 呼叫信令复用现有通道，但不落聊天库、不发消息通知、
                // 不进离线补发语义（实时呼叫补发无意义），交给状态机统一处理。
                if (com.yuegchat.app.voip.VoipSignaling.isSignal(e.payload)) {
                    // 1.0.55：带回真实来源 IP，音视频 UDP 不再依赖对方自报的网卡地址
                    com.yuegchat.app.voip.VoipManager.get().onSignal(
                            ctx, e.from, e.payload, sourceIp);
                    return;
                }
                // 2.0.7：屏幕共享控制信令 —— 内部控制报文，不落聊天库、不弹消息通知
                if (com.yuegchat.app.yec.YecScreenShare.isSignal(e.payload)) {
                    try { com.yuegchat.app.yec.YecScreenShare.onSignal(
                            ctx, e.from, e.payload, sourceIp); }
                    catch (Throwable ignored) {}
                    try { com.yuegchat.app.yec.MessageReliability.sendAck(
                            ctx, e.msgId, e.from, sourceIp); } catch (Throwable ignored) {}
                    return;
                }
                // 1.0.55：设备环境共享是内部控制报文 —— 不落聊天库、不弹消息通知、
                // 不产生 "[设备环境共享]" 气泡（图二通知栏异常根因），只更新本地结论
                if (e.payload != null && e.payload.startsWith(
                        com.yuegchat.app.yec.YecDeviceShare.PREFIX)) {
                    try { com.yuegchat.app.yec.YecDeviceShare.apply(ctx, e.from, e.payload); }
                    catch (Throwable ignored) {}
                    try {
                        com.yuegchat.app.yec.MessageReliability.sendAck(
                                ctx, e.msgId, e.from, sourceIp);
                    } catch (Throwable ignored) {}
                    return;
                }
                // 1.0.57：红包/转账领取回执 —— 内部控制报文，不落气泡
                if (e.payload != null && e.payload.startsWith(
                        com.yuegchat.app.yec.YecClaimReceipt.PREFIX)) {
                    try { com.yuegchat.app.yec.YecClaimReceipt.apply(ctx, e.from, e.payload); }
                    catch (Throwable ignored) {}
                    try { com.yuegchat.app.yec.MessageReliability.sendAck(
                            ctx, e.msgId, e.from, sourceIp); } catch (Throwable ignored) {}
                    return;
                }
                // 1.0.25 微信 Sequence/ACK 水位：检测缺失区间（只做可观测，不静默补造消息）
                long gap = com.yuegchat.app.core.ProtocolPolicy.observe(e.from, e.seq);
                if (gap > 0) AppLog.e("ProtocolPolicy.gap", new IllegalStateException(
                        "对端 " + e.from + " 缺失 " + gap + " 条序号，当前水位 " + e.seq));
                // peer 自描述公告：账号↔地址解耦，地址迁移后触发离线补发
                if (Envelope.T_PEER.equals(e.type)) {
                    if (com.yuegchat.app.net.PeerDirectory.get().observe(e.payload, sourceIp)) {
                        flushOffline(ctx);
                        com.yuegchat.app.yec.MessageReliability.retry(ctx);
                    }
                    return;
                }
                // 1.0.51：上线同步握手（无服务端存储转发的关键闭环）
                // 对方上线 / 回前台 / 进聊天页会广播或定向发 sync，请求补投发给它的消息。
                if (Envelope.T_SYNC.equals(e.type) || Envelope.T_SYNC_ACK.equals(e.type)) {
                    if (!e.to.isEmpty() && !e.to.equals(me)) return;   // 定向给别人的不同步
                    try {
                        com.yuegchat.app.yec.MessageReliability.retryFor(ctx, e.from);
                        if (Envelope.T_SYNC.equals(e.type))
                            com.yuegchat.app.yec.MessageReliability.syncAck(ctx, e.from);
                    } catch (Throwable ignored) {}
                    return;
                }
                // 有限一跳中继：不是给我的定点消息，代转一次后结束
                String relay = com.yuegchat.app.net.RelayRouter.shouldRelay(raw, me);
                if (!relay.isEmpty()) {
                    try {
                        String tip = com.yuegchat.app.net.PeerDirectory.get().ipOf(e.to);
                        if (!tip.isEmpty() && LanHub.get(ctx).send(tip, relay)) {
                            com.yuegchat.app.net.RelayRouter.counted();
                        }
                    } catch (Throwable ignored) {}
                    return;
                }
                if (!e.to.isEmpty() && !e.to.equals(me)) return;     // 定点消息不是给我的
                String ackId = Envelope.ackOf(raw);
                if (Envelope.T_ACK.equals(e.type)) {
                    if (!ackId.isEmpty()) {
                        DeliveryTracker.mark(ackId, DeliveryTracker.DELIVERED);
                        // 1.0.50：ACK 是台账唯一出队条件，发送方至此才停止补投
                        try { OfflineQueue.get().confirm(ctx, ackId); }
                        catch (Throwable ignored) {}
                        // 1.0.51：我方补投后对方回了 ACK → 该 msgId 的 ACK 重发可以提前收敛
                        try { MessageReceiptLog.get().ackDone(ctx, ackId); }
                        catch (Throwable ignored) {}
                        // 1.0.43：把「对端已确认」真正回写到聊天气泡状态
                        try { com.yuegchat.app.yec.YecSend.onAck(ctx, ackId); }
                        catch (Throwable ignored) {}
                    }
                    return;
                }
                // 1.0.50：内存去重 + 跨重启持久化去重双层。
                // 重复投递不再 early-return，而是照常回 ACK，让发送方结束在途台账
                // （旧版 ACK 丢了又没补投，发送方会一直重投或直到过期）。
                boolean fresh = DeliveryTracker.firstSeen(e.msgId)
                        && MessageReceiptLog.get().firstSeen(ctx, e.msgId);
                String nm = name == null || name.isEmpty() ? "联网用户" : name;
                String text = e.payload;
                if (fresh) {
                    if (!e.gid.isEmpty()) {
                        DataHub.get(ctx).incomingGroup(e.gid, e.from, nm, text);
                    } else {
                        DataHub.get(ctx).incoming(e.from, nm, text);
                    }
                    recvCount++;
                    lastStatus = "收到来自 " + e.from + " 的" + (e.gid.isEmpty() ? "消息" : "群消息")
                            + "（" + e.type + " / " + text.length() + " 字）";
                    notifyMsg(ctx, e.from, nm, text);
                }
                // 1.0.51：ACK 走多通道 + 待重发台账（旧版只按 ipOf 单路发，
                // 地址未知或 UDP 丢包时发送方永远停在「已发送」并无限补投）。
                // fresh=false 的重复投递也照常回 ACK，让发送方结束在途台账。
                try {
                    com.yuegchat.app.yec.MessageReliability.sendAck(
                            ctx, e.msgId, e.from, sourceIp);
                } catch (Throwable ignored) {}
                return;
            }
            // 兼容旧通道的纯文本 / 自定义协议文本（含 SECURE2 / SECURE1 密文）
            if (from == null || from.isEmpty() || from.equals(me)) return;
            if (sourceIp != null && !sourceIp.isEmpty()) {
                try { YecTransfer.rememberEndpoint(from, sourceIp); } catch (Throwable ignored) {}
            }
            String nm = name == null || name.isEmpty() ? "近场用户" : name;
            DataHub.get(ctx).incoming(from, nm, raw);
            recvCount++;
            notifyMsg(ctx, from, nm, raw);
        } catch (Throwable t) { AppLog.e("TransportHub.onRaw", t); }
    }

    private static void notifyMsg(Context c, String from, String nm, String text) {
        try {
            String shown;
            if (text != null && text.startsWith(com.yuegchat.app.yec.YecMedia.PREFIX)) {
                // 1.0.43：媒体消息通知不再显示 base64 原文，换成可读类型与文件名
                com.yuegchat.app.yec.YecMedia.Info mi =
                        com.yuegchat.app.yec.YecMedia.decode(text);
                shown = mi == null ? "[媒体消息]" : "[" + mi.kindName() + "] " + mi.name;
            } else if (text != null && text.startsWith(
                    com.yuegchat.app.yec.YecChatCard.PREFIX)) {
                String sum = com.yuegchat.app.yec.YecChatCard.summary(text);
                shown = sum.isEmpty() ? "[卡片消息]" : sum;
            } else if (text != null && text.startsWith("YECD1:")) {
                shown = "[设备环境共享]";
            } else if (text != null && text.startsWith(
                    com.yuegchat.app.yec.YecClaimReceipt.PREFIX)) {
                shown = "[领取回执]";
            } else if (text != null && (text.startsWith("YUEGPAY2:")
                    || text.startsWith("YUEGPAY:") || text.startsWith("YEC1PAY:"))) {
                shown = "[收款码]";
            } else {
                shown = (text != null && (text.startsWith("SECURE3:") || text.startsWith("SECURE2:")
                        || text.startsWith("SECURE1:")
                        || text.startsWith(com.yuegchat.app.yec.YecCipher.PREFIX)))
                        ? "[YEC 加密消息]" : text;
            }
            NotifyHelper.message(c, from, nm, shown);
        } catch (Throwable t) { AppLog.e("TransportHub.notify", t); }
    }

    /** 控制/协议内部报文：不附带资料卡、不进应答风暴 */
    private static boolean isControl(String t) {
        if (t == null) return true;
        return t.startsWith("YECT1:") || t.startsWith("YECTA1:")
                || t.startsWith("YECFR1:")
                || t.startsWith("YECTR1:") || t.startsWith("YECV1:") || t.startsWith("YECV1R:")
                || t.startsWith("YECF1:") || t.startsWith("YUEGVOIP1:")
                || t.startsWith("YEC1I:") || t.startsWith("YEC1N:")
                || t.startsWith("YECD1:")
                || t.startsWith(com.yuegchat.app.yec.YecClaimReceipt.PREFIX)
                || t.startsWith(com.yuegchat.app.yec.YecScreenShare.PREFIX);
    }

    /** 自检用：控制报文只读判据 */
    public static boolean isControlForTest(String t) { return isControl(t); }

    /** 通信中心用的可读状态矩阵 */
    public static String status(Context c) {
        LanHub lan = LanHub.get(c);
        BtHub bt = BtHub.get(c);
        LocalNetworkServer srv = LocalNetworkServer.get(c);
        LocalNetworkClient cli = LocalNetworkClient.get(c);
        StringBuilder sb = new StringBuilder();
        sb.append("· 局域网 UDP：").append(lan.isRunning()
                ? "运行中 · 本机 " + lan.localIp() + ":" + LanHub.PORT + " · 已发现 " + lan.snapshot().size() + " 台"
                : "未启动").append('\n');
        sb.append("· 本机服务：").append(srv.isRunning()
                ? "HTTP " + LocalNetworkServer.HTTP_PORT + " / TCP " + LocalNetworkServer.TCP_PORT
                  + " · " + srv.baseUrl() : "未启动").append('\n');
        sb.append("· 蓝牙：").append(bt.stateText(c)).append('\n');
        sb.append("· 主动连接：").append(cli.isConnected() ? cli.host() : "未连接远端").append('\n');
        sb.append("· 远端投递：").append(prefs(c).getString("remote_host", "未设置")).append('\n');
        sb.append("· 发 / 收：").append(sentCount).append(" / ").append(recvCount).append('\n');
        sb.append("· 投递统计：").append(com.yuegchat.app.core.RustCore.deliverySummary()).append('\n');
        sb.append("· 协议策略：").append(com.yuegchat.app.core.ProtocolPolicy.summary()).append('\n');
        sb.append("· 已知 peer：").append(com.yuegchat.app.net.PeerDirectory.get().summary()).append('\n');
        sb.append("· 离线队列：").append(com.yuegchat.app.net.OfflineQueue.get().size(c))
          .append(" 条 · 中继 ").append(com.yuegchat.app.net.RelayRouter.relayed()).append(" 次").append('\n');
        sb.append("· 能力边界：").append(com.yuegchat.app.cap.CapabilityPolicy.statement()).append('\n');
        sb.append("· 统一发送：").append(com.yuegchat.app.yec.YecSend.status()).append('\n');
        sb.append("· 媒体传输：").append(YecTransfer.status()).append('\n');
        sb.append("· 最近状态：").append(lastStatus);
        return sb.toString();
    }
}
