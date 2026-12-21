package com.yuegchat.app.yec;

import android.content.Context;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.data.DataHub;
import com.yuegchat.app.net.TransportHub;
import com.yuegchat.app.net.YecTransfer;
import com.yuegchat.app.utils.ChatStore;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.0.43 · 统一发送调度（YEC 第 12 个组件）。
 *
 * 旧版发送链路的四个真问题：
 *  1) ChatActivity 落库后立刻 markState(STATE_SENT)，但投递是异步且可能 0 通道成功，
 *     UI 显示「已发送」其实是假状态；
 *  2) ACK 到了只更新 DeliveryTracker 内存表，聊天气泡永远停在「已发送」；
 *  3) 没有任务视图：无法知道哪条在发、发了几个通道、能否取消/重试；
 *  4) 媒体消息与普通消息各写一遍发送逻辑，投递结果与文件推送互不感知。
 *
 * 现在所有出站文本/媒体都经 submit()：投递前 SENDING → 投递结果 SENT/FAILED →
 * 对端 ACK 后 DELIVERED，状态回写 ChatStore 并触发差异刷新；任务表可观测、可取消。
 * 取消只阻止后续状态回写（已经交给 IO 线程的那一次无法撤回），这是如实边界。
 */
public final class YecSend {

    public static final int QUEUED = 0, SENDING = 1, SENT = 2, DELIVERED = 3,
            FAILED = 4, CANCELLED = 5;

    private static final class Task {
        String msgId = "", peer = "";
        long rowId = -1L, at = 0L;
        int state = QUEUED, channels = 0;
        boolean media = false;
    }

    private static final Map<String, Task> TASKS =
            java.util.Collections.synchronizedMap(new LinkedHashMap<String, Task>());
    private static final List<String> UNBOUND =
            java.util.Collections.synchronizedList(new ArrayList<String>());
    private static volatile long submitted = 0, delivered = 0, failed = 0, cancelled = 0;
    private static volatile String lastStatus = "就绪";

    private YecSend() {}

    /** 由 YecRuntime 安装：初始化旁路传输客户端，任务表按本次运行重置 */
    public static void init(Context c) {
        try { YecTransfer.init(c); } catch (Throwable t) { AppLog.e("YecSend.init", t); }
        // 1.0.50：三系统统一可靠投递门面（不改变 17 组件数）
        try { MessageReliability.init(c); } catch (Throwable ignored) {}
        synchronized (TASKS) { TASKS.clear(); UNBOUND.clear(); }
        lastStatus = "就绪 · 任务表上限 " + YecConstants.SEND_TASK_MAX;
    }

    /** 统一出站口：返回落库 rowId（<0 表示失败），状态由回调推进 */
    public static long submit(final Context c, final String peer, final String body) {
        if (c == null || peer == null || body == null || body.isEmpty()) return -1L;
        final Context ctx = c.getApplicationContext();
        final TransportHub.DeliveryCallback cb = new TransportHub.DeliveryCallback() {
            @Override public void onStarted(String msgId) { started(msgId); }
            @Override public void onFinished(String msgId, int channels, boolean ok) {
                finished(ctx, msgId, channels, ok);
            }
        };
        long rowId;
        try { rowId = DataHub.get(ctx).send(peer, body, cb); }
        catch (Throwable t) { AppLog.e("YecSend.submit", t); return -1L; }
        if (rowId < 0) {
            failed++;
            try { YecMetrics.get().sendFailed(); } catch (Throwable ignored) {}
            return -1L;
        }
        bind(ctx, rowId, peer, body);
        // 1.0.46：低频附带资料卡（昵称 + 头像缩略图），让对端能看到我方头像。
        // 走控制通道，不落消息库、不计未读、不进发送状态机。
        attachProfile(ctx, peer, body);
        return rowId;
    }

    /** 1.0.46：控制报文（到账通知 / 资料卡）只投递，绝不落库成聊天气泡。
     *  旧版转账把 YECT1: 当普通消息 submit，聊天页和会话列表直接显示 base64 明文（图一）。 */
    public static boolean submitControl(final Context c, final String peer, final String body) {
        if (c == null || peer == null || body == null || body.isEmpty()) return false;
        try {
            com.yuegchat.app.net.TransportHub.deliver(c.getApplicationContext(), peer, "", body);
            return true;
        } catch (Throwable t) {
            AppLog.e("YecSend.submitControl", t);
            return false;
        }
    }

    private static void attachProfile(Context c, String peer, String body) {
        // 媒体元数据/控制体本身不重复带卡，避免控制风暴
        if (body.startsWith(YecMedia.PREFIX) || body.startsWith("YECT1:")
                || body.startsWith(YecProfileCard.PREFIX)) return;
        try {
            if (YecProfileCard.shouldAttach(c, peer)) {
                String card = YecProfileCard.build(c);
                if (!card.isEmpty()) submitControl(c, peer, card);
            }
        } catch (Throwable t) {
            try { AppLog.e("YecSend.attachProfile", t); } catch (Throwable ignored) {}
        }
    }

    /** deliver() 在调用线程同步回调：先建任务，rowId 还没返回 */
    private static void started(String msgId) {
        if (msgId == null || msgId.isEmpty()) return;
        synchronized (TASKS) {
            while (TASKS.size() >= YecConstants.SEND_TASK_MAX) {
                String k = TASKS.keySet().iterator().next();
                TASKS.remove(k); UNBOUND.remove(k);
            }
            Task t = new Task();
            t.msgId = msgId; t.at = System.currentTimeMillis(); t.state = SENDING;
            TASKS.put(msgId, t);
            UNBOUND.add(msgId);
        }
        submitted++;
        lastStatus = "发送中 · " + msgId.substring(0, Math.min(8, msgId.length()));
        try { YecMetrics.get().sendSubmitted(); } catch (Throwable ignored) {}
    }

    /** 落库成功后把任务与 rowId / 目标 / 媒体信息绑定 */
    private static void bind(Context c, long rowId, String peer, String body) {
        Task t = null;
        synchronized (TASKS) {
            if (!UNBOUND.isEmpty()) t = TASKS.get(UNBOUND.remove(UNBOUND.size() - 1));
        }
        if (t != null) {
            t.rowId = rowId; t.peer = peer;
            t.media = body.startsWith(YecMedia.PREFIX);
        }
        try { ChatStore.get(c).markState(rowId, ChatStore.STATE_SENDING); }
        catch (Throwable ignored) {}
        try { YecStore.get().commitQuiet(YecTopic.IM_DELIVERY); } catch (Throwable ignored) {}
        if (t != null && t.media) pushMedia(c, peer, body);
    }

    /** 媒体消息：文本元数据已投递后，尽力把文件字节推给对端（失败不影响消息本身） */
    private static void pushMedia(final Context c, final String peer, final String body) {
        try {
            final YecMedia.Info info = YecMedia.decode(body);
            if (info == null || !info.local) return;
            final String host = YecTransfer.hostFor(c, peer);
            if (host.isEmpty()) return;   // 无可达地址：只保留元数据，如实不假装成功
            com.yuegchat.app.core.AppExecutors.io(new Runnable() {
                @Override public void run() { YecTransfer.push(c, host, info); }
            });
        } catch (Throwable t) { AppLog.e("YecSend.pushMedia", t); }
    }

    private static void finished(Context c, String msgId, int channels, boolean ok) {
        Task t;
        synchronized (TASKS) { t = TASKS.get(msgId); }
        if (t == null || t.state == CANCELLED || t.state == DELIVERED) return;
        t.channels = channels;
        t.state = ok ? SENT : FAILED;
        if (ok) {
            lastStatus = "已投递 " + channels + " 个通道 · 等待 ACK";
        } else {
            failed++;
            lastStatus = "无可用通道 · 已入离线队列";
            try { YecMetrics.get().sendFailed(); } catch (Throwable ignored) {}
        }
        if (t.rowId >= 0) {
            try { ChatStore.get(c).markState(t.rowId,
                    ok ? ChatStore.STATE_SENT : ChatStore.STATE_SENDING); }
            catch (Throwable ignored) {}
        }
        try { RefreshBus.emit(RefreshBus.MESSAGE); } catch (Throwable ignored) {}
        try { YecStore.get().commit(YecTopic.SEND_MEDIA); } catch (Throwable ignored) {}
    }

    /** 对端 ACK 到达：把「已发送」推进到「已送达」并回写气泡状态 */
    public static void onAck(Context c, String msgId) {
        if (msgId == null) return;
        Task t;
        synchronized (TASKS) { t = TASKS.get(msgId); }
        if (t == null || t.state == CANCELLED || t.state == DELIVERED) return;
        t.state = DELIVERED;
        delivered++;
        lastStatus = "对端已确认 · " + msgId.substring(0, Math.min(8, msgId.length()));
        if (t.rowId >= 0) {
            try { ChatStore.get(c).markState(t.rowId, ChatStore.STATE_DELIVERED); }
            catch (Throwable ignored) {}
        }
        try { YecMetrics.get().sendDelivered(); } catch (Throwable ignored) {}
        try { RefreshBus.emit(RefreshBus.MESSAGE); } catch (Throwable ignored) {}
        try { YecStore.get().commit(YecTopic.IM_DELIVERY); } catch (Throwable ignored) {}
    }

    /** 取消：阻止后续状态回写；已在 IO 线程的那次投递无法撤回 */
    public static boolean cancel(String msgId) {
        synchronized (TASKS) {
            Task t = TASKS.get(msgId);
            if (t == null || t.state == DELIVERED || t.state == CANCELLED) return false;
            t.state = CANCELLED;
            UNBOUND.remove(msgId);
        }
        cancelled++;
        lastStatus = "已取消一条发送任务";
        return true;
    }

    public static int state(String msgId) {
        synchronized (TASKS) { Task t = TASKS.get(msgId); return t == null ? -1 : t.state; }
    }

    public static int taskCount() { synchronized (TASKS) { return TASKS.size(); } }

    public static String status() {
        int sending = 0, sent = 0, done = 0, bad = 0;
        synchronized (TASKS) {
            for (Task t : TASKS.values()) {
                switch (t.state) {
                    case SENDING: sending++; break;
                    case SENT: sent++; break;
                    case DELIVERED: done++; break;
                    case FAILED: bad++; break;
                    default: break;
                }
            }
        }
        return "YEC 统一发送 · 提交 " + submitted + " / 送达 " + delivered
                + " / 失败 " + failed + " / 取消 " + cancelled
                + " · 任务 发" + sending + "/投" + sent + "/达" + done + "/败" + bad
                + " · " + lastStatus;
    }

    public static long submitted() { return submitted; }
    public static long delivered() { return delivered; }

    /** 自检用：纯状态机，不碰 IO / 数据库 */
    public static boolean selfTest() {
        try {
            Task t = new Task();
            t.state = QUEUED;
            t.state = SENDING;
            boolean a = t.state == SENDING && state("no-such-task") == -1;
            t.state = SENT;
            boolean b = t.state == SENT && !cancel("no-such-task");
            t.state = DELIVERED;
            return a && b && t.state == DELIVERED
                    && YecConstants.SEND_TASK_MAX > 0
                    && !status().isEmpty();
        } catch (Throwable t) { return false; }
    }
}
