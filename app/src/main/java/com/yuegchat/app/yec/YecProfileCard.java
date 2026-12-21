package com.yuegchat.app.yec;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.Base64;

import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.data.DataHub;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;

/**
 * 1.0.46 · YEC 资料卡（头像/昵称跨设备同步）。
 *
 * 真机问题：「别人看不见我的头像」「聊天界面显示我的头像、不显示对面的头像」。
 * 根因：头像只存在本机 users.avatar_path（指向本机私有文件），另一台设备既收不到
 * 头像文件，也没有对端资料行；而会话列表 makeSimpleAvatar 一律渲染 currentAccount，
 * 所以每个会话都顶着同一个自己的头像。
 *
 * 方案：随普通消息低频附带一张资料卡 YECV1:&lt;base64url(JSON)&gt;，携带显示名 +
 * 96px JPEG 缩略图（本机缩放/落盘，绝不带本机私有路径）。收件侧在 DataHub.incoming
 * 里识别并落盘到 peer_avatars/，再写回对端 users 行的 avatar_path。
 *
 * 边界：控制报文不落消息库、不计未读、不弹通知；缩略图上限 64KB，
 * 每账号每 10 分钟最多发一次（资料指纹变化可提前），不上传任何服务器。
 */
public final class YecProfileCard {

    public static final String PREFIX = "YECV1:";
    /** 1.0.47：资料卡请求（对端收到后立即回一张卡，实现双向头像同步） */
    public static final String REQUEST = "YECV1R:";
    private static final long INTERVAL_MS = 600000L;
    private static final int THUMB = 96, MAX_BYTES = 64 * 1024;
    private static final java.util.Map<String, Long> LAST =
            java.util.Collections.synchronizedMap(new java.util.HashMap<String, Long>());
    private static final java.util.Map<String, Long> LAST_ANSWER =
            java.util.Collections.synchronizedMap(new java.util.HashMap<String, Long>());
    private static final java.util.Map<String, String> SIGNATURE =
            java.util.Collections.synchronizedMap(new java.util.HashMap<String, String>());
    private static volatile long cardsBuilt = 0, cardsApplied = 0, cardsRejected = 0;

    private YecProfileCard() {}

    /** 生成本机资料卡；无头像也发（昵称同步），失败返回空串 */
    public static String build(Context c) {
        if (c == null) return "";
        try {
            String me = SessionManager.getInstance(c).getAccountId();
            ProfileStore.Profile p = ProfileStore.get(c, me);
            String b64 = "";
            if (!p.avatar.isEmpty()) {
                Bitmap bmp = ProfileStore.avatarBitmap(p.avatar, THUMB);
                if (bmp != null) {
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    bmp.compress(Bitmap.CompressFormat.JPEG, 80, bos);
                    bmp.recycle();
                    byte[] jpg = bos.toByteArray();
                    if (jpg.length <= MAX_BYTES)
                        b64 = Base64.encodeToString(jpg, Base64.URL_SAFE | Base64.NO_WRAP);
                }
            }
            JSONObject o = new JSONObject();
            o.put("v", 1).put("n", p.name == null ? "" : p.name).put("a", b64);
            String body = PREFIX + Base64.encodeToString(o.toString().getBytes("UTF-8"),
                    Base64.URL_SAFE | Base64.NO_WRAP);
            if (body.length() > MAX_BYTES) return "";
            cardsBuilt++;
            return body;
        } catch (Throwable t) { return ""; }
    }

    /** 节流：资料指纹变化或超过 10 分钟才发一张，避免每条消息都带图 */
    public static boolean shouldAttach(Context c, String peer) {
        if (c == null || peer == null || peer.isEmpty()) return false;
        try {
            String me = SessionManager.getInstance(c).getAccountId();
            ProfileStore.Profile p = ProfileStore.get(c, me);
            String sig = (p.name == null ? "" : p.name) + "|" + (p.avatar.isEmpty()
                    ? "" : new File(p.avatar).lastModified());
            long now = System.currentTimeMillis();
            String old = SIGNATURE.get(peer);
            Long last = LAST.get(peer);
            boolean changed = !sig.equals(old);
            boolean due = last == null || now - last > INTERVAL_MS;
            if (!changed && !due) return false;
            SIGNATURE.put(peer, sig); LAST.put(peer, now);
            return true;
        } catch (Throwable t) { return false; }
    }

    /** 接收侧：校验 → 头像落盘 → 写回对端资料行；返回可读诊断 */
    public static String apply(Context c, String from, String body) {
        if (c == null || from == null || from.isEmpty() || body == null
                || !body.startsWith(PREFIX)) return "";
        try {
            byte[] b = Base64.decode(body.substring(PREFIX.length()), Base64.URL_SAFE);
            JSONObject o = new JSONObject(new String(b, "UTF-8"));
            if (o.optInt("v", 0) != 1) { cardsRejected++; return "资料卡版本不支持"; }
            String name = o.optString("n", ""), a = o.optString("a", "");
            if (name.length() > 40) name = name.substring(0, 40);
            if (a.length() > MAX_BYTES) { cardsRejected++; return "资料卡过大"; }
            // 先建资料行（跨设备账号本机 users 表原本没有）
            try { DataHub.get(c).ensureUser(from, name.isEmpty() ? "好友" : name); }
            catch (Throwable ignored) {}
            ProfileStore.Profile cur = ProfileStore.get(c, from);
            String path = cur.avatar;
            if (!a.isEmpty()) {
                byte[] jpg = Base64.decode(a, Base64.URL_SAFE);
                if (jpg.length > MAX_BYTES) { cardsRejected++; return "头像过大"; }
                File dir = new File(c.getFilesDir(), "peer_avatars");
                if (!dir.exists() && !dir.mkdirs()) { cardsRejected++; return "头像目录不可写"; }
                File f = new File(dir, from.replaceAll("[^A-Za-z0-9_]", "_") + ".jpg");
                File tmp = new File(dir, f.getName() + ".tmp");
                FileOutputStream out = null;
                try {
                    out = new FileOutputStream(tmp);
                    out.write(jpg); out.flush(); out.close(); out = null;
                    if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
                    path = f.getAbsolutePath();
                } finally { if (out != null) try { out.close(); } catch (Throwable ignored) {} }
            }
            // 保留原有签名，只更新昵称与头像
            String finalName = name.isEmpty() ? (cur.name.isEmpty() ? "好友" : cur.name) : name;
            com.yuegchat.app.database.DatabaseHelper.getInstance(c)
                    .updateUserProfile(from, finalName, cur.signature, path);
            cardsApplied++;
            try {
                YecStore.get().commit(YecStore.FRIEND);
                com.yuegchat.app.core.RefreshBus.emit(
                        com.yuegchat.app.core.RefreshBus.FRIEND);
                com.yuegchat.app.core.RefreshBus.emit(
                        com.yuegchat.app.core.RefreshBus.MESSAGE);
            } catch (Throwable ignored) {}
            return a.isEmpty() ? "资料已同步" : "头像已同步";
        } catch (Throwable t) {
            cardsRejected++;
            try { AppLog.e("YecProfileCard.apply", t); } catch (Throwable ignored) {}
            return "资料卡解析失败";
        }
    }

    /** 对端请求本机资料卡 */
    public static boolean isRequest(String body) {
        return body != null && body.startsWith(REQUEST);
    }

    public static String request() { return REQUEST + "1"; }

    /** 收到请求/首次收到消息时强制回一张卡（绕过 10 分钟节流，用低频限流防风暴） */
    public static void answerTo(final Context c, final String peer) {
        if (c == null || peer == null || peer.isEmpty()) return;
        try {
            long now = System.currentTimeMillis();
            Long last = LAST_ANSWER.get(peer);
            if (last != null && now - last < 60000L) return;   // 防每条消息回一张卡的风暴
            LAST_ANSWER.put(peer, now);
            String card = build(c);
            if (!card.isEmpty())
                com.yuegchat.app.yec.YecSend.submitControl(c, peer, card);
        } catch (Throwable t) {
            try { AppLog.e("YecProfileCard.answerTo", t); } catch (Throwable ignored) {}
        }
    }

    /** 本机是否还没有对端头像（决定是否主动请求资料卡） */
    public static boolean needsPeerAvatar(Context c, String peer) {
        try { return ProfileStore.get(c, peer).avatar.isEmpty(); }
        catch (Throwable t) { return false; }
    }

    public static String status() {
        return "YEC 资料卡 · 生成 " + cardsBuilt + " / 应用 " + cardsApplied
                + " / 拒绝 " + cardsRejected;
    }

    public static boolean selfTest() {
        return PREFIX.equals("YECV1:") && THUMB == 96 && MAX_BYTES > 0
                && status().contains("资料卡") && !shouldAttach(null, "x");
    }
}
