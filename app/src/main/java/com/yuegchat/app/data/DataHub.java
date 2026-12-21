package com.yuegchat.app.data;

import android.content.Context;
import android.database.Cursor;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.MessageCodec;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SecureSession;
import com.yuegchat.app.utils.SessionManager;

import java.util.List;

/**
 * 统一数据仓储：所有功能代码只经此类读写本地库与会话密钥。
 * 收口了旧版散落在 20+ 个页面/服务里的 DatabaseHelper 直调、Cursor 泄漏、编解码口径、
 * 好友/占位用户创建策略、异常吞掉不刷新等问题；写入后统一发 RefreshBus 事件。
 */
public final class DataHub {

    private static DataHub instance;
    private final Context ctx;
    private final DatabaseHelper db;

    private DataHub(Context c) {
        ctx = c.getApplicationContext();
        db = DatabaseHelper.getInstance(ctx);
    }

    public static synchronized DataHub get(Context c) {
        if (instance == null) instance = new DataHub(c);
        return instance;
    }

    public String me() { return SessionManager.getInstance(ctx).getAccountId(); }

    public DatabaseHelper raw() { return db; }

    // ---------------- 账号与好友 ----------------

    public void ensureUser(String account, String name) {
        try { db.ensureUser(account, name); } catch (Throwable t) { AppLog.e("DataHub.ensureUser", t); }
    }

    public String displayName(String account) {
        try { return ProfileStore.displayName(ctx, account); } catch (Throwable t) { return account; }
    }

    public Cursor friends() {
        try { return db.getFriends(me()); } catch (Throwable t) { AppLog.e("DataHub.friends", t); return null; }
    }

    /** 加好友：自动补占位资料行，返回是否新增（已存在返回 false） */
    public boolean addFriend(String peer, String peerName) {
        try {
            String me = me();
            if (peer == null || peer.isEmpty() || peer.equals(me)) return false;
            ensureUser(peer, peerName);
            if (db.friendExists(me, peer)) return false;
            boolean ok = db.addFriendRequest(me, peer, peerName, displayName(me));
            if (ok) {
                RefreshBus.emit(RefreshBus.FRIEND);
                // 1.0.50：好友关系不再只落本机 —— 经可靠投递把「好友请求」发给对方，
                // 对方离线/后台时由在途台账上线补投，避免「我加了好友，对方列表没有」。
                try {
                    String body = friendRequestBody(me, peer, peerName, displayName(me));
                    if (!body.isEmpty())
                        com.yuegchat.app.yec.YecSend.submitControl(ctx, peer, body);
                } catch (Throwable ignored) {}
                try { com.yuegchat.app.yec.YecStore.get().commit(
                        com.yuegchat.app.yec.YecStore.FRIEND); } catch (Throwable ignored) {}
            }
            return ok;
        } catch (Throwable t) { AppLog.e("DataHub.addFriend", t); return false; }
    }

    /** 1.0.50：好友请求控制报文 YECFR1（结构化、可走 ACK 驱动在途台账） */
    public static String friendRequestBody(String me, String peer, String peerName, String myName) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("v", 1).put("from", me).put("to", peer)
             .put("name", peerName == null ? "" : peerName)
             .put("myname", myName == null ? "" : myName);
            return "YECFR1:" + android.util.Base64.encodeToString(
                    o.toString().getBytes("UTF-8"),
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP);
        } catch (Throwable t) { return ""; }
    }

    // ---------------- 单聊消息 ----------------

    /** 发消息：统一编码落库，绝不写明文 */
    public long send(String peer, String plain) { return send(peer, plain, null); }

    /** 1.0.43：带投递回调的重载，供 YecSend 统一发送调度回写消息状态 */
    public long send(String peer, String plain,
                     com.yuegchat.app.net.TransportHub.DeliveryCallback cb) {
        try {
            if (peer == null || plain == null) return -1;
            ensureUser(peer, "会话对象");
            String stored = MessageCodec.encode(plain);
            if (stored.isEmpty()) { AppLog.e("DataHub.send", new IllegalStateException(
                    "本机加密不可用，拒绝明文落库")); return -1; }
            long r = db.insertMessage(me(), peer, stored, System.currentTimeMillis(), 1);
            if (r >= 0) {
                RefreshBus.emit(RefreshBus.MESSAGE);
                // 关键修复：落库后真正投递，旧版只写本机库导致所有通信通道"没效果"
                com.yuegchat.app.net.TransportHub.deliver(ctx, peer, "", plain, cb);
            }
            return r;
        } catch (Throwable t) { AppLog.e("DataHub.send", t); return -1; }
    }

    /** 端到端加密通话密文：原样落库，用会话密钥解密，不需要好友关系 */
    public long sendSecure(String peer, String cipher) {
        try {
            ensureUser(peer, "会话对象");
            long r = db.insertMessage(me(), peer, cipher, System.currentTimeMillis(), 1);
            if (r >= 0) {
                RefreshBus.emit(RefreshBus.MESSAGE); RefreshBus.emit(RefreshBus.SECURE);
                com.yuegchat.app.net.TransportHub.deliver(ctx, peer, "", cipher);
            }
            return r;
        } catch (Throwable t) { AppLog.e("DataHub.sendSecure", t); return -1; }
    }

    /**
     * 统一收件入口：局域网 / 蓝牙 / 联网服务 / 扫码都调这里。
     * SECURE3 / SECURE2 / SECURE1 密文原样落库且不建好友；普通消息编码落库并自动建好友。
     */
    public void incoming(String from, String name, String text) {
        if (from == null || from.isEmpty() || text == null) return;
        // 1.0.46：控制报文只在内存/本地状态里生效，绝不落消息库、不计未读、不弹通知。
        // 此前 YECT1 到账通知被当普通消息写库，聊天页与会话列表直接显示 base64 明文。
        if (text.startsWith("YECT1:")) {
            try {
                String receipt = com.yuegchat.app.utils.WalletStore
                        .applyTransferNotice(ctx, from, text);
                // 1.0.49：入账（或幂等已入账）后立刻回 YECTA1 确认，
                // 付款方据此结束在途台账，不再无限重投或超时冲正。
                org.json.JSONObject o = com.yuegchat.app.utils.WalletStore.parseControl(text);
                if (o != null) {
                    String no = o.optString("no", ""), payer = o.optString("from", "");
                    if (!no.isEmpty() && !payer.isEmpty()
                            && (receipt != null && (receipt.startsWith("收到转账")
                                || receipt.contains("已处理")))) {
                        String ack = com.yuegchat.app.utils.WalletStore.transferAck(
                                no, com.yuegchat.app.utils.SessionManager
                                        .getInstance(ctx).getAccountId(), payer);
                        if (!ack.isEmpty())
                            com.yuegchat.app.yec.YecSend.submitControl(ctx, payer, ack);
                    }
                }
                if (receipt != null && receipt.startsWith("收到转账"))
                    com.yuegchat.app.yec.YecStore.get().commit(
                            com.yuegchat.app.yec.YecStore.WALLET);
            } catch (Throwable ignored) {}
            return;
        }
        // 1.0.57：红包/转账领取回执 → 只更新卡片状态，绝不落聊天气泡/通知
        if (text.startsWith(com.yuegchat.app.yec.YecClaimReceipt.PREFIX)) {
            try { com.yuegchat.app.yec.YecClaimReceipt.apply(ctx, from, text); }
            catch (Throwable ignored) {}
            return;
        }
        // 1.0.54：对端设备环境共享（YEC×YU盾）→ 只更新本地结论，绝不落聊天气泡
        if (text.startsWith(com.yuegchat.app.yec.YecDeviceShare.PREFIX)) {
            try { com.yuegchat.app.yec.YecDeviceShare.apply(ctx, from, text); }
            catch (Throwable ignored) {}
            return;
        }
        // 1.0.50：好友请求（含离线补投）→ 双向建立好友关系，不落聊天气泡
        if (text.startsWith("YECFR1:")) {
            try {
                org.json.JSONObject o = com.yuegchat.app.utils.WalletStore.parseControl(text);
                String me = com.yuegchat.app.utils.SessionManager
                        .getInstance(ctx).getAccountId();
                if (o != null && o.optInt("v", 0) == 1 && me.equals(o.optString("to", ""))) {
                    String peer = o.optString("from", "");
                    if (!peer.isEmpty() && !peer.equals(me)) {
                        ensureUser(peer, o.optString("name", "好友"));
                        db.addFriendRequest(me, peer,
                                o.optString("name", "好友"), o.optString("myname", ""));
                        com.yuegchat.app.core.RefreshBus.emit(
                                com.yuegchat.app.core.RefreshBus.FRIEND);
                        com.yuegchat.app.yec.YecStore.get().commit(
                                com.yuegchat.app.yec.YecStore.FRIEND);
                    }
                }
            } catch (Throwable ignored) {}
            return;
        }
        // 1.0.49：到账确认 → 结束在途台账（离线补领闭环）
        if (text.startsWith("YECTA1:")) {
            try {
                org.json.JSONObject o = com.yuegchat.app.utils.WalletStore.parseControl(text);
                if (o != null && o.optInt("v", 0) == 1) {
                    String to = o.optString("to", "");
                    String me = com.yuegchat.app.utils.SessionManager
                            .getInstance(ctx).getAccountId();
                    if (me.equals(to)) {
                        boolean hit = com.yuegchat.app.utils.TransferLedger.get(ctx)
                                .confirm(o.optString("no", ""));
                        if (hit) com.yuegchat.app.yec.YecStore.get().commit(
                                com.yuegchat.app.yec.YecStore.WALLET);
                    }
                }
            } catch (Throwable ignored) {}
            return;
        }
        // 1.0.49：收款请求（对方扫了我的付款码）→ 登记待确认，钱包页由本人确认扣款
        if (text.startsWith("YECTR1:")) {
            try {
                org.json.JSONObject o = com.yuegchat.app.utils.WalletStore.parseControl(text);
                String me = com.yuegchat.app.utils.SessionManager
                        .getInstance(ctx).getAccountId();
                if (o != null && o.optInt("v", 0) == 1 && me.equals(o.optString("to", ""))
                        && o.optLong("fen", 0) > 0) {
                    com.yuegchat.app.utils.TransferLedger.get(ctx).addRequest(
                            o.optString("from", ""), me, o.optLong("fen", 0),
                            o.optString("note", ""), text);
                    com.yuegchat.app.yec.YecStore.get().commit(
                            com.yuegchat.app.yec.YecStore.WALLET);
                }
            } catch (Throwable ignored) {}
            return;
        }
        if (com.yuegchat.app.yec.YecProfileCard.isRequest(text)) {
            try { com.yuegchat.app.yec.YecProfileCard.answerTo(ctx, from); }
            catch (Throwable ignored) {}
            return;
        }
        if (text.startsWith(com.yuegchat.app.yec.YecProfileCard.PREFIX)) {
            try { com.yuegchat.app.yec.YecProfileCard.apply(ctx, from, text); }
            catch (Throwable ignored) {}
            return;
        }
        // 1.0.47：收到普通消息时若本地还没有对方头像，主动请求资料卡并回一张自己的，
        // 不依赖发送方是否走了 YecSend.submit（覆盖所有消息入口，双向同步）。
        try {
            if (com.yuegchat.app.yec.YecProfileCard.needsPeerAvatar(ctx, from)) {
                com.yuegchat.app.yec.YecSend.submitControl(ctx, from,
                        com.yuegchat.app.yec.YecProfileCard.request());
            }
            com.yuegchat.app.yec.YecProfileCard.answerTo(ctx, from);
            // 1.0.54：收到普通消息顺带回共享本机环境结论（10 分钟节流）
            com.yuegchat.app.yec.YecDeviceShare.syncTo(ctx, from);
        } catch (Throwable ignored) {}
        if (text.startsWith("YUEGVOIP1:")) return;   // 呼叫信令由 TransportHub 直接交给 VoipManager
        try {
            boolean secure = text.startsWith("SECURE2:") || text.startsWith("SECURE1:")
                    || text.startsWith(com.yuegchat.app.yec.YecCipher.PREFIX);
            ensureUser(from, name);
            if (!secure && !db.friendExists(me(), from))
                db.addFriendRequest(me(), from, name, displayName(me()));
            String store = secure ? text : MessageCodec.encode(text);
            if (store.isEmpty()) { AppLog.e("DataHub.incoming", new IllegalStateException(
                    "本机加密不可用，拒绝明文落库")); return; }
            db.insertMessage(from, me(), store, System.currentTimeMillis(), 1);
            try { com.yuegchat.app.utils.ChatStore.get(ctx).addUnread(from); } catch (Throwable ignored) {}
            RefreshBus.emit(RefreshBus.MESSAGE);
            if (secure) RefreshBus.emit(RefreshBus.SECURE);
            else RefreshBus.emit(RefreshBus.FRIEND);
            // 1.0.43：结构化媒体元数据到达时，按指纹异步拉取文件字节（覆盖全部收件通道）
            try { com.yuegchat.app.net.YecTransfer.onIncoming(ctx, from, text); }
            catch (Throwable ignored) {}
        } catch (Throwable t) { AppLog.e("DataHub.incoming", t); }
    }

    public Cursor conversations() {
        try { return db.getLastMessages(me()); } catch (Throwable t) { AppLog.e("DataHub.conversations", t); return null; }
    }

    public Cursor messages(String peer) {
        try { return db.getMessages(me(), peer); } catch (Throwable t) { AppLog.e("DataHub.messages", t); return null; }
    }

    public String decode(String stored, String peer) {
        try { return MessageCodec.decode(stored, peer); } catch (Throwable t) { return ""; }
    }

    public void clearChat(String peer) {
        // 2.0.6：清空是本机合法删除，先登记 YEC 行链合法变更窗口，避免误判 root 篡改
        try { com.yuegchat.app.yec.YecDbChain.noteWrite(ctx, "清空聊天记录"); }
        catch (Throwable ignored) {}
        try {
            db.getWritableDatabase().delete("messages",
                    "(sender_id=? AND receiver_id=?) OR (sender_id=? AND receiver_id=?)",
                    new String[]{me(), peer, peer, me()});
            RefreshBus.emit(RefreshBus.MESSAGE);
        } catch (Throwable t) { AppLog.e("DataHub.clearChat", t); }
    }

    /** 安全关闭 Cursor，替代各页面重复 try/finally */
    public static void close(Cursor c) { if (c != null) try { c.close(); } catch (Throwable ignored) {} }

    // ---------------- 本地群聊 ----------------

    public Cursor groups() { try { return db.getGroups(me()); } catch (Throwable t) { return null; } }

    public int groupCount() { try { return db.getGroupCount(me()); } catch (Throwable t) { return 0; } }

    public String createGroup(String name, List<String> members) {
        try {
            String gid = db.createGroup(name, me(), members);
            if (!gid.isEmpty()) RefreshBus.emit(RefreshBus.GROUP);
            return gid;
        } catch (Throwable t) { AppLog.e("DataHub.createGroup", t); return ""; }
    }

    public boolean joinGroup(String gid) {
        try {
            boolean ok = db.joinGroup(gid, me());
            if (ok) RefreshBus.emit(RefreshBus.GROUP);
            return ok;
        } catch (Throwable t) { AppLog.e("DataHub.joinGroup", t); return false; }
    }

    public Cursor groupMessages(String gid) { try { return db.getGroupMessages(gid); } catch (Throwable t) { return null; } }

    public long sendGroup(String gid, String plain) {
        try {
            String eg = MessageCodec.encode(plain);
            if (eg.isEmpty()) return -1;
            long r = db.insertGroupMessage(gid, me(), eg);
            if (r >= 0) {
                RefreshBus.emit(RefreshBus.GROUP);
                com.yuegchat.app.net.TransportHub.deliver(ctx, "", gid, plain);
            }
            return r;
        } catch (Throwable t) { AppLog.e("DataHub.sendGroup", t); return -1; }
    }

    /** 群消息收件：跨设备的群消息经 TransportHub 路由到这里 */
    public void incomingGroup(String gid, String from, String name, String text) {
        if (gid == null || gid.isEmpty() || text == null || text.isEmpty()) return;
        try {
            ensureUser(from, name == null || name.isEmpty() ? "群成员" : name);
            // 本机没有该群时自动建立镜像群，保证「加入过群号就能收到消息」
            db.joinGroup(gid, me());
            String ig = MessageCodec.encode(text);
            if (ig.isEmpty()) return;
            db.insertGroupMessage(gid, from, ig);
            RefreshBus.emit(RefreshBus.GROUP);
            RefreshBus.emit(RefreshBus.MESSAGE);
        } catch (Throwable t) { AppLog.e("DataHub.incomingGroup", t); }
    }

    // ---------------- 话题 / 文件 ----------------

    public Cursor topics() { try { return db.getTopics(); } catch (Throwable t) { return null; } }

    public long addTopic(String title, String content) {
        try {
            long r = db.insertTopic(title, content, me());
            if (r > 0) RefreshBus.emit(RefreshBus.TOPIC);
            return r;
        } catch (Throwable t) { AppLog.e("DataHub.addTopic", t); return -1; }
    }

    public Cursor files() { try { return db.getFileRecords(); } catch (Throwable t) { return null; } }

    public long addFile(String name, String path, long size) {
        try {
            long r = db.insertFileRecord(name, path, size);
            if (r > 0) RefreshBus.emit(RefreshBus.FILE);
            return r;
        } catch (Throwable t) { AppLog.e("DataHub.addFile", t); return -1; }
    }

    // ---------------- 加密会话 ----------------

    public String key(String peer) { return SecureSession.key(ctx, peer); }
    public String generateKey(String peer) {
        String k = SecureSession.generate(ctx, peer);
        RefreshBus.emit(RefreshBus.SECURE);
        return k;
    }
    public String importKey(String peer, String raw) {
        String got = SecureSession.importKeyEx(ctx, peer, raw);
        if (got != null) { ensureUser(got, "会话对象"); RefreshBus.emit(RefreshBus.SECURE); }
        return got;
    }
    public void endKey(String peer) { SecureSession.end(ctx, peer); RefreshBus.emit(RefreshBus.SECURE); }
    public String fingerprint(String k) { return SecureSession.fingerprint(k); }
    public int secureCount() { return SecureSession.count(ctx); }
}
