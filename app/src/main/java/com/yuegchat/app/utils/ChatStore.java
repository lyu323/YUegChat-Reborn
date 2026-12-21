package com.yuegchat.app.utils;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.database.DatabaseHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * 聊天系统增强层（1.0.21）：会话草稿 / 置顶 / 免打扰 / 未读数，消息已读·撤回·引用·表情回应。
 *
 * 设计：不改 messages 表结构（历史数据零迁移），扩展状态全部放在 message_meta / chat_settings，
 * 用 messages.id 关联，旧消息自动按默认值显示。
 */
public final class ChatStore {

    public static final int STATE_SENDING = 0, STATE_SENT = 1, STATE_DELIVERED = 2, STATE_READ = 3;
    private static final String[] STATES = {"发送中", "已发送", "已送达", "已读"};

    private final Context ctx;
    private final DatabaseHelper db;

    private ChatStore(Context c) {
        ctx = c.getApplicationContext();
        db = DatabaseHelper.getInstance(ctx);
    }
    private static volatile ChatStore INSTANCE;
    public static ChatStore get(Context c) {
        if (INSTANCE == null) synchronized (ChatStore.class) {
            if (INSTANCE == null) INSTANCE = new ChatStore(c);
        }
        return INSTANCE;
    }

    private SQLiteDatabase w() { return db.getWritableDatabase(); }
    private SQLiteDatabase r() { return db.getReadableDatabase(); }

    // ---------------- 会话设置 ----------------
    private void ensureSettings(String peer) {
        if (peer == null || peer.isEmpty()) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put("peer", peer); cv.put("pinned", 0); cv.put("muted", 0);
            cv.put("draft", ""); cv.put("unread", 0); cv.put("last_read", 0);
            w().insertWithOnConflict("chat_settings", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        } catch (Throwable ignored) {}
    }

    private int intVal(String peer, String col) {
        Cursor c = r().rawQuery("SELECT " + col + " FROM chat_settings WHERE peer=?", new String[]{peer});
        try { return c.moveToFirst() ? c.getInt(0) : 0; }
        catch (Throwable t) { return 0; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }
    private String strVal(String peer, String col) {
        Cursor c = r().rawQuery("SELECT " + col + " FROM chat_settings WHERE peer=?", new String[]{peer});
        try { String v = c.moveToFirst() ? c.getString(0) : null; return v == null ? "" : v; }
        catch (Throwable t) { return ""; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }
    private void set(String peer, String col, Object val) {
        try {
            ensureSettings(peer);
            ContentValues cv = new ContentValues();
            if (val instanceof Integer) cv.put(col, (Integer) val);
            else if (val instanceof Long) cv.put(col, (Long) val);
            else cv.put(col, String.valueOf(val));
            w().update("chat_settings", cv, "peer=?", new String[]{peer});
        } catch (Throwable ignored) {}
    }

    public String draft(String peer) { return strVal(peer, "draft"); }
    public void saveDraft(String peer, String s) { set(peer, "draft", s == null ? "" : s); }
    public boolean pinned(String peer) { return intVal(peer, "pinned") != 0; }
    public void setPinned(String peer, boolean v) { set(peer, "pinned", v ? 1 : 0); RefreshBus.emit(RefreshBus.MESSAGE); }
    public boolean muted(String peer) { return intVal(peer, "muted") != 0; }
    public void setMuted(String peer, boolean v) { set(peer, "muted", v ? 1 : 0); RefreshBus.emit(RefreshBus.MESSAGE); }
    public int unread(String peer) { return intVal(peer, "unread"); }
    public void clearUnread(String peer) { set(peer, "unread", 0); set(peer, "last_read", System.currentTimeMillis()); }
    public void addUnread(String peer) { set(peer, "unread", unread(peer) + 1); }
    public int totalUnread() {
        Cursor c = r().rawQuery("SELECT COALESCE(SUM(unread),0) FROM chat_settings", null);
        try { return c.moveToFirst() ? c.getInt(0) : 0; }
        catch (Throwable t) { return 0; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }

    /** 会话列表排序键：置顶优先 */
    public List<String> pinnedPeers() {
        List<String> l = new ArrayList<String>();
        Cursor c = null;
        try {
            c = r().rawQuery("SELECT peer FROM chat_settings WHERE pinned=1", null);
            while (c.moveToNext()) l.add(c.getString(0));
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        return l;
    }

    // ---------------- 消息状态 ----------------
    private void ensureMeta(long rowId) {
        try {
            ContentValues cv = new ContentValues();
            cv.put("row_id", rowId); cv.put("state", STATE_SENT); cv.put("recalled", 0);
            cv.put("reply_to", ""); cv.put("reactions", ""); cv.put("updated_at", System.currentTimeMillis());
            w().insertWithOnConflict("message_meta", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        } catch (Throwable ignored) {}
    }
    private int metaInt(long rowId, String col, int def) {
        Cursor c = r().rawQuery("SELECT " + col + " FROM message_meta WHERE row_id=?", new String[]{String.valueOf(rowId)});
        try { return c.moveToFirst() ? c.getInt(0) : def; }
        catch (Throwable t) { return def; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }
    private String metaStr(long rowId, String col) {
        Cursor c = r().rawQuery("SELECT " + col + " FROM message_meta WHERE row_id=?", new String[]{String.valueOf(rowId)});
        try { String v = c.moveToFirst() ? c.getString(0) : null; return v == null ? "" : v; }
        catch (Throwable t) { return ""; }
        finally { try { c.close(); } catch (Throwable ignored) {} }
    }
    private void metaSet(long rowId, String col, Object val) {
        try {
            ensureMeta(rowId);
            ContentValues cv = new ContentValues();
            if (val instanceof Integer) cv.put(col, (Integer) val);
            else cv.put(col, String.valueOf(val));
            cv.put("updated_at", System.currentTimeMillis());
            w().update("message_meta", cv, "row_id=?", new String[]{String.valueOf(rowId)});
        } catch (Throwable ignored) {}
    }

    public int state(long rowId) { return metaInt(rowId, "state", STATE_SENT); }
    public String stateText(long rowId) { return STATES[Math.max(0, Math.min(state(rowId), STATES.length - 1))]; }
    public void markState(long rowId, int s) { metaSet(rowId, "state", s); }
    public boolean recalled(long rowId) { return metaInt(rowId, "recalled", 0) != 0; }
    public String replyTo(long rowId) { return metaStr(rowId, "reply_to"); }
    public void setReplyTo(long rowId, String quote) { metaSet(rowId, "reply_to", quote == null ? "" : quote); }
    public String reactions(long rowId) { return metaStr(rowId, "reactions"); }

    /** 表情回应：同一表情再次点击取消；最多 6 个不重复 */
    public boolean toggleReaction(long rowId, String emoji) {
        if (emoji == null || emoji.isEmpty()) return false;
        String cur = reactions(rowId);
        List<String> l = new ArrayList<String>();
        for (String s : cur.split(",")) if (!s.isEmpty()) l.add(s);
        if (l.contains(emoji)) l.remove(emoji); else { if (l.size() >= 6) l.remove(0); l.add(emoji); }
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append(','); sb.append(s); }
        metaSet(rowId, "reactions", sb.toString());
        return true;
    }

    /** 撤回：仅本机发出的 2 分钟内消息；内容不删，用 meta 标记（历史库零改动） */
    public boolean recall(long rowId, String sender, String me) {
        if (sender == null || !sender.equals(me)) return false;
        long ts = 0;
        Cursor c = null;
        try {
            c = r().rawQuery("SELECT timestamp FROM messages WHERE id=?", new String[]{String.valueOf(rowId)});
            if (c.moveToFirst()) ts = c.getLong(0);
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        if (ts <= 0 || System.currentTimeMillis() - ts > 120000L) return false;
        metaSet(rowId, "recalled", 1);
        RefreshBus.emit(RefreshBus.MESSAGE);
        return true;
    }

    /** 引用回复编码：内容首行是引用块，旧客户端也能读 */
    public static String quoteText(String quote, String body) {
        String q = (quote == null ? "" : quote).replaceAll("[\\r\\n]", " ").trim();
        if (q.length() > 60) q = q.substring(0, 60) + "…";
        return q.isEmpty() ? body : "「引用 " + q + "」\n" + body;
    }

    /** 会话设置导出（云端快照） */
    public String settingsJson() {
        StringBuilder sb = new StringBuilder("[");
        Cursor c = null;
        try {
            c = r().rawQuery("SELECT * FROM chat_settings", null);
            boolean first = true;
            while (c.moveToNext()) {
                if (!first) sb.append(','); first = false;
                sb.append(new org.json.JSONObject()
                        .put("peer", c.getString(c.getColumnIndex("peer")))
                        .put("pinned", c.getInt(c.getColumnIndex("pinned")))
                        .put("muted", c.getInt(c.getColumnIndex("muted")))
                        .put("draft", c.getString(c.getColumnIndex("draft")))
                        .put("unread", c.getInt(c.getColumnIndex("unread"))).toString());
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        return sb.append(']').toString();
    }

    /** 云端恢复：只合并设置，不覆盖现有消息 */
    public int restoreSettings(String json) {
        int n = 0;
        try {
            org.json.JSONArray a = new org.json.JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                org.json.JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String peer = o.optString("peer", "");
                if (peer.isEmpty()) continue;
                set(peer, "pinned", o.optInt("pinned", 0));
                set(peer, "muted", o.optInt("muted", 0));
                set(peer, "draft", o.optString("draft", ""));
                n++;
            }
        } catch (Throwable ignored) {}
        if (n > 0) RefreshBus.emit(RefreshBus.ALL);
        return n;
    }
}
