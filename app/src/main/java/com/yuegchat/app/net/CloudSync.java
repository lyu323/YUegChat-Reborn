package com.yuegchat.app.net;

import android.content.Context;
import android.content.SharedPreferences;

import com.yuegchat.app.core.AppExecutors;
import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.ChatStore;
import com.yuegchat.app.utils.MemberStore;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.utils.WalletStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 云端数据同步客户端（1.0.21）：把本机钱包 / 会员 / 装扮 / 会话设置打包成 JSON 快照，
 * 上传到 cloud_server.py，或从云端取回并合并恢复。
 *
 * 边界：
 *  · 默认不含聊天明文（本地库本来也是编码存储），可用 setIncludeMessages 打开；
 *  · 快照只含本机数据，可配 --token 与云端鉴权；不做公网、不做结算、不上传密钥；
 *  · 恢复是合并语义：会话设置/装扮写回，钱包与会员状态以云端为准，消息不覆盖。
 */
public final class CloudSync {

    public static final String PREF = "yueg_cloud";
    public static final int DEFAULT_PORT = 47834;

    public interface Callback {
        void onResult(boolean ok, String message, JSONObject data);
    }

    private CloudSync() {}

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static String host(Context c) { return prefs(c).getString("host", "").trim(); }
    public static void setHost(Context c, String h) {
        String v = (h == null ? "" : h.trim()).replace("http://", "").replace("https://", "")
                .replaceAll("/+$", "");
        prefs(c).edit().putString("host", v).commit();
    }
    public static String token(Context c) { return prefs(c).getString("token", ""); }
    public static void setToken(Context c, String t) { prefs(c).edit().putString("token", t == null ? "" : t.trim()).commit(); }
    public static boolean includeMessages(Context c) { return prefs(c).getBoolean("include_messages", false); }
    public static void setIncludeMessages(Context c, boolean v) { prefs(c).edit().putBoolean("include_messages", v).commit(); }

    private static String base(Context c) {
        String h = host(c);
        if (h.isEmpty()) return "";
        return "http://" + h + "/";
    }

    /** 统一 HTTP：GET/POST JSON，超时 6 秒，异常可读化 */
    private static String http(Context c, String path, JSONObject body) throws Exception {
        String b = base(c);
        if (b.isEmpty()) throw new IllegalStateException("未配置云端地址");
        HttpURLConnection conn = (HttpURLConnection) new URL(b + path).openConnection();
        try {
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            String tk = token(c);
            if (!tk.isEmpty()) conn.setRequestProperty("X-YuegChat-Token", tk);
            if (body != null) {
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                OutputStream o = conn.getOutputStream();
                o.write(body.toString().getBytes("UTF-8"));
                o.flush(); o.close();
            } else conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            BufferedReader r = new BufferedReader(new InputStreamReader(
                    code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code + " " + sb);
            return sb.toString();
        } finally { try { conn.disconnect(); } catch (Throwable ignored) {} }
    }

    /** 生成本机快照：结构稳定、可读、可校验 */
    public static JSONObject snapshot(Context c) {
        JSONObject o = new JSONObject();
        try {
            String acc = SessionManager.getInstance(c).getAccountId();
            o.put("v", 1).put("app", "YUegChat/1.0.21").put("account", acc == null ? "" : acc);
            o.put("ts", System.currentTimeMillis());
            o.put("device", android.os.Build.MODEL == null ? "Android" : android.os.Build.MODEL);
            ProfileStore.Profile p = ProfileStore.get(c, acc);
            o.put("profile", new JSONObject().put("name", p.name).put("signature", p.signature)
                    .put("avatar", p.avatar == null ? "" : p.avatar));
            JSONObject ui = new JSONObject();
            SharedPreferences up = com.yuegchat.app.ui.UiKit.prefs(c);
            ui.put("accent", up.getInt("accent", 0));
            ui.put("radius", up.getInt("radius", 1));
            ui.put("text_scale", up.getInt("text_scale", 1));
            o.put("appearance", ui);
            WalletStore ws = WalletStore.get(c);
            JSONArray bills = new JSONArray();
            android.database.Cursor cur = ws.bills(200);
            if (cur != null) {
                try {
                    while (cur.moveToNext()) {
                        JSONObject b = new JSONObject();
                        b.put("tradeNo", cur.getString(cur.getColumnIndex("trade_no")));
                        b.put("kind", cur.getString(cur.getColumnIndex("kind")));
                        b.put("amount", cur.getLong(cur.getColumnIndex("amount")));
                        b.put("peer", cur.getString(cur.getColumnIndex("peer")));
                        b.put("note", cur.getString(cur.getColumnIndex("note")));
                        b.put("ts", cur.getLong(cur.getColumnIndex("ts")));
                        bills.put(b);
                    }
                } finally { try { cur.close(); } catch (Throwable ignored) {} }
            }
            o.put("wallet", new JSONObject().put("balance", ws.balance()).put("points", ws.points())
                    .put("totalIn", ws.totalIn()).put("totalOut", ws.totalOut()).put("bills", bills));
            o.put("member", new JSONObject(MemberStore.get(c).stateJson()));
            o.put("chatSettings", new JSONArray(ChatStore.get(c).settingsJson()));
            JSONArray msgs = new JSONArray();
            if (includeMessages(c)) {
                android.database.Cursor mc = null;
                try {
                    mc = DatabaseHelper.getInstance(c).getReadableDatabase().rawQuery(
                            "SELECT id,sender_id,receiver_id,content,timestamp FROM messages ORDER BY id DESC LIMIT 500", null);
                    while (mc.moveToNext()) {
                        JSONObject m = new JSONObject();
                        m.put("id", mc.getLong(0)).put("from", mc.getString(1))
                                .put("to", mc.getString(2)).put("content", mc.getString(3))
                                .put("ts", mc.getLong(4));
                        msgs.put(m);
                    }
                } catch (Throwable ignored) {}
                finally { if (mc != null) try { mc.close(); } catch (Throwable ignored) {} }
            }
            o.put("messages", msgs);
            o.put("includeMessages", includeMessages(c));
            String raw = o.toString();
            o.put("checksum", Integer.toHexString(raw.hashCode()));
        } catch (Throwable t) { AppLog.e("CloudSync.snapshot", t); }
        return o;
    }

    public static void status(Context c, Callback cb) {
        final Context ctx = c.getApplicationContext();
        final Callback f = cb;
        AppExecutors.io(new Runnable() { @Override public void run() {
            try {
                JSONObject d = new JSONObject(http(ctx, "api/cloud/status", null));
                done(f, true, "云端在线 · " + d.optString("service", ""), d);
            } catch (Throwable t) { done(f, false, friendly(t), null); }
        }});
    }

    public static void upload(final Context c, final Callback cb) {
        final Context ctx = c.getApplicationContext();
        AppExecutors.io(new Runnable() { @Override public void run() {
            try {
                JSONObject snap = snapshot(ctx);
                JSONObject body = new JSONObject().put("snapshot", snap);
                JSONObject d = new JSONObject(http(ctx, "api/cloud/backup", body));
                prefs(ctx).edit().putLong("last_backup", System.currentTimeMillis()).commit();
                try {
                    DatabaseHelper.getInstance(ctx).getWritableDatabase().execSQL(
                            "UPDATE cloud_sync_state SET last_backup_at=?, snapshot_count=snapshot_count+1, device=? WHERE account=?",
                            new Object[]{System.currentTimeMillis(), snap.optString("device", ""), snap.optString("account", "")});
                } catch (Throwable ignored) {}
                RefreshBus.emit(RefreshBus.ALL);
                done(cb, true, "已上传快照 #" + d.optString("id", "?"), d);
            } catch (Throwable t) { done(cb, false, friendly(t), null); }
        }});
    }

    public static void history(final Context c, final Callback cb) {
        final Context ctx = c.getApplicationContext();
        AppExecutors.io(new Runnable() { @Override public void run() {
            try {
                String acc = SessionManager.getInstance(ctx).getAccountId();
                JSONObject d = new JSONObject(http(ctx, "api/cloud/history?account="
                        + java.net.URLEncoder.encode(acc == null ? "" : acc, "UTF-8"), null));
                done(cb, true, "共 " + d.optJSONArray("items").length() + " 份快照", d);
            } catch (Throwable t) { done(cb, false, friendly(t), null); }
        }});
    }

    /** 取回指定快照（id 为空取最新）并合并恢复本机状态 */
    public static void restore(final Context c, final String id, final Callback cb) {
        final Context ctx = c.getApplicationContext();
        AppExecutors.io(new Runnable() { @Override public void run() {
            try {
                String acc = SessionManager.getInstance(ctx).getAccountId();
                String path = "api/cloud/snapshot?account=" + java.net.URLEncoder.encode(acc == null ? "" : acc, "UTF-8")
                        + (id == null || id.isEmpty() ? "" : "&id=" + java.net.URLEncoder.encode(id, "UTF-8"));
                JSONObject d = new JSONObject(http(ctx, path, null));
                JSONObject snap = d.optJSONObject("snapshot");
                if (snap == null) throw new IllegalStateException("云端没有可用快照");
                int n = apply(ctx, snap);
                prefs(ctx).edit().putLong("last_restore", System.currentTimeMillis()).commit();
                RefreshBus.emit(RefreshBus.ALL);
                done(cb, true, "已恢复 " + n + " 项设置", snap);
            } catch (Throwable t) { done(cb, false, friendly(t), null); }
        }});
    }

    /** 合并恢复：外观 / 会话设置 / 钱包与会员状态，消息与账号身份不覆盖 */
    private static int apply(Context c, JSONObject s) {
        int n = 0;
        try {
            JSONObject ui = s.optJSONObject("appearance");
            if (ui != null) {
                SharedPreferences.Editor e = com.yuegchat.app.ui.UiKit.prefs(c).edit();
                e.putInt("accent", ui.optInt("accent", 0));
                e.putInt("radius", ui.optInt("radius", 1));
                e.putInt("text_scale", ui.optInt("text_scale", 1));
                e.commit();
                com.yuegchat.app.ui.UiKit.applyTheme(c);
                n++;
            }
            JSONObject pr = s.optJSONObject("profile");
            if (pr != null) {
                String acc = SessionManager.getInstance(c).getAccountId();
                ProfileStore.Profile p = ProfileStore.get(c, acc);
                p.name = pr.optString("name", p.name);
                p.signature = pr.optString("signature", p.signature);
                if (pr.optString("avatar", "").isEmpty() == false) p.avatar = pr.optString("avatar", "");
                ProfileStore.save(c, acc, p.name, p.signature, p.avatar);
                n++;
            }
            n += ChatStore.get(c).restoreSettings(s.optJSONArray("chatSettings") == null
                    ? "[]" : s.optJSONArray("chatSettings").toString());
            JSONObject w = s.optJSONObject("wallet");
            if (w != null) {
                long target = w.optLong("balance", WalletStore.get(c).balance());
                long delta = target - WalletStore.get(c).balance();
                if (delta != 0) WalletStore.get(c).transact(delta > 0 ? WalletStore.KIND_GIFT : WalletStore.KIND_CONSUME,
                        delta, "", "云端快照恢复", "云端同步", "CLOUD-" + s.optLong("ts", 0));
                long pts = w.optLong("points", WalletStore.get(c).points());
                WalletStore.get(c).addPoints(pts - WalletStore.get(c).points());
                n++;
            }
            JSONObject m = s.optJSONObject("member");
            if (m != null) {
                android.database.sqlite.SQLiteDatabase d = DatabaseHelper.getInstance(c).getWritableDatabase();
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put("level", m.optInt("level", 1)); cv.put("exp", m.optInt("exp", 0));
                cv.put("vip_type", m.optString("vipType", MemberStore.VIP_NONE));
                cv.put("expire_at", m.optLong("expireAt", 0));
                cv.put("last_sign", m.optLong("lastSign", 0));
                d.update("member_state", cv, "account=?", new String[]{SessionManager.getInstance(c).getAccountId()});
                n++;
            }
        } catch (Throwable t) { AppLog.e("CloudSync.apply", t); }
        return n;
    }

    private static void done(final Callback cb, final boolean ok, final String msg, final JSONObject d) {
        if (cb == null) return;
        AppExecutors.main(new Runnable() { @Override public void run() {
            try { cb.onResult(ok, msg, d); } catch (Throwable t) { AppLog.e("CloudSync.cb", t); }
        }});
    }

    private static String friendly(Throwable t) {
        if (t instanceof IllegalStateException) return t.getMessage();
        String s = t.getClass().getSimpleName();
        if (t instanceof java.net.SocketTimeoutException) return "云端超时（检查地址与网络）";
        if (t instanceof java.net.ConnectException) return "无法连接云端（确认已启动 cloud_server.py）";
        return "同步失败：" + s;
    }
}
