package com.yuegchat.app.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

public class DatabaseHelper extends SQLiteOpenHelper {
    public static final String COL_ACCOUNT_ID = "account_id";
    public static final String COL_AVATAR_PATH = "avatar_path";
    public static final String COL_CONTENT = "content";
    public static final String COL_CREATED_AT = "created_at";
    public static final String COL_EMAIL = "email";
    public static final String COL_FRIEND_ID = "friend_id";
    public static final String COL_FRIEND_NAME = "friend_name";
    public static final String COL_IS_ENCRYPTED = "is_encrypted";
    public static final String COL_MOMENT_CONTENT = "content";
    public static final String COL_MOMENT_ID = "moment_id";
    public static final String COL_PASSWORD_HASH = "password_hash";
    public static final String COL_RECEIVER_ID = "receiver_id";
    public static final String COL_SENDER_ID = "sender_id";
    public static final String COL_SIGNATURE = "signature";
    public static final String COL_STATUS = "status";
    public static final String COL_TIMESTAMP = "timestamp";
    public static final String COL_USERNAME = "username";
    public static final String COL_USER_ID = "user_id";
    public static final String COL_VERIFY_CODE = "code";
    public static final String COL_VERIFY_EMAIL = "email";
    public static final String COL_VERIFY_TIME = "verify_time";
    private static final String DB_NAME = "yuegchat.db";
    private static final int DB_VERSION = 4;
    public static final String TABLE_FRIENDS = "friends";
    public static final String TABLE_MESSAGES = "messages";
    public static final String TABLE_MOMENTS = "moments";
    public static final String TABLE_USERS = "users";
    public static final String TABLE_VERIFY_CODES = "verify_codes";
    private static DatabaseHelper instance;

    private DatabaseHelper(Context context) {
        super(context, DB_NAME, (SQLiteDatabase.CursorFactory) null, DB_VERSION);
    }

    public static synchronized DatabaseHelper getInstance(Context context) {
        DatabaseHelper databaseHelper;
        synchronized (DatabaseHelper.class) {
            if (instance == null) {
                instance = new DatabaseHelper(context.getApplicationContext());
            }
            databaseHelper = instance;
        }
        return databaseHelper;
    }

    @Override // android.database.sqlite.SQLiteOpenHelper
    public void onCreate(SQLiteDatabase sQLiteDatabase) {
        sQLiteDatabase.execSQL("CREATE TABLE users (account_id TEXT PRIMARY KEY, email TEXT UNIQUE NOT NULL, username TEXT DEFAULT '用户', password_hash TEXT NOT NULL, signature TEXT DEFAULT '', avatar_path TEXT DEFAULT '', created_at INTEGER DEFAULT (strftime('%s','now')*1000))");
        sQLiteDatabase.execSQL("CREATE TABLE friends (user_id TEXT, friend_id TEXT, friend_name TEXT DEFAULT '', status TEXT DEFAULT 'pending', PRIMARY KEY (user_id, friend_id))");
        sQLiteDatabase.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT, sender_id TEXT NOT NULL, receiver_id TEXT NOT NULL, content TEXT NOT NULL, timestamp INTEGER NOT NULL, is_encrypted INTEGER DEFAULT 1)");
        sQLiteDatabase.execSQL("CREATE TABLE moments (moment_id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, content TEXT NOT NULL, timestamp INTEGER NOT NULL)");
        sQLiteDatabase.execSQL("CREATE TABLE verify_codes (email TEXT PRIMARY KEY, code TEXT NOT NULL, verify_time INTEGER NOT NULL)");
        sQLiteDatabase.execSQL("CREATE TABLE moment_comments (comment_id INTEGER PRIMARY KEY AUTOINCREMENT, moment_id INTEGER NOT NULL, user_id TEXT NOT NULL, content TEXT NOT NULL, timestamp INTEGER NOT NULL)");
        sQLiteDatabase.execSQL("CREATE TABLE moment_likes (moment_id INTEGER NOT NULL, user_id TEXT NOT NULL, PRIMARY KEY(moment_id, user_id))");
        createV3Tables(sQLiteDatabase);
        createV4Tables(sQLiteDatabase);
    }

    @Override // android.database.sqlite.SQLiteOpenHelper
    public void onUpgrade(SQLiteDatabase sQLiteDatabase, int i, int i2) {
        if (i < 2) {
            sQLiteDatabase.execSQL("CREATE TABLE IF NOT EXISTS moment_comments (comment_id INTEGER PRIMARY KEY AUTOINCREMENT, moment_id INTEGER NOT NULL, user_id TEXT NOT NULL, content TEXT NOT NULL, timestamp INTEGER NOT NULL)");
            sQLiteDatabase.execSQL("CREATE TABLE IF NOT EXISTS moment_likes (moment_id INTEGER NOT NULL, user_id TEXT NOT NULL, PRIMARY KEY(moment_id, user_id))");
        }
        if (i < 3) createV3Tables(sQLiteDatabase);
        if (i < 4) createV4Tables(sQLiteDatabase);
    }

    private void createV3Tables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS chat_groups (group_id TEXT PRIMARY KEY, group_name TEXT NOT NULL, creator TEXT, created_at INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS group_members (group_id TEXT, account_id TEXT, PRIMARY KEY(group_id, account_id))");
        db.execSQL("CREATE TABLE IF NOT EXISTS group_messages (id INTEGER PRIMARY KEY AUTOINCREMENT, group_id TEXT, sender_id TEXT, content TEXT, timestamp INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS topics (topic_id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, content TEXT, creator TEXT, timestamp INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS file_records (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, path TEXT, size INTEGER, timestamp INTEGER)");
    }

    /** v4：钱包 / 会员 / 消息状态 / 会话设置 / 云同步元数据 */
    private void createV4Tables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS wallet_accounts ("
                + "account TEXT PRIMARY KEY, balance INTEGER DEFAULT 0, points INTEGER DEFAULT 0,"
                + " total_in INTEGER DEFAULT 0, total_out INTEGER DEFAULT 0,"
                + " created_at INTEGER, updated_at INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS wallet_bills ("
                + "bill_id INTEGER PRIMARY KEY AUTOINCREMENT, account TEXT, trade_no TEXT UNIQUE,"
                + " kind TEXT, amount INTEGER, balance_after INTEGER, peer TEXT DEFAULT '',"
                + " note TEXT DEFAULT '', channel TEXT DEFAULT '本地', ts INTEGER, status TEXT DEFAULT '完成')");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_bill_account ON wallet_bills(account, ts)");
        db.execSQL("CREATE TABLE IF NOT EXISTS member_state ("
                + "account TEXT PRIMARY KEY, level INTEGER DEFAULT 1, exp INTEGER DEFAULT 0,"
                + " vip_type TEXT DEFAULT '普通用户', expire_at INTEGER DEFAULT 0,"
                + " auto_renew INTEGER DEFAULT 0, opened_at INTEGER DEFAULT 0, last_sign INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS member_orders ("
                + "order_id INTEGER PRIMARY KEY AUTOINCREMENT, account TEXT, plan TEXT,"
                + " days INTEGER, cost_points INTEGER, ts INTEGER, trade_no TEXT, status TEXT DEFAULT '完成')");
        db.execSQL("CREATE TABLE IF NOT EXISTS message_meta ("
                + "row_id INTEGER PRIMARY KEY, msg_id TEXT DEFAULT '', state INTEGER DEFAULT 0,"
                + " recalled INTEGER DEFAULT 0, reply_to TEXT DEFAULT '', reactions TEXT DEFAULT '',"
                + " updated_at INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS chat_settings ("
                + "peer TEXT PRIMARY KEY, pinned INTEGER DEFAULT 0, muted INTEGER DEFAULT 0,"
                + " draft TEXT DEFAULT '', unread INTEGER DEFAULT 0, last_read INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS cloud_sync_state ("
                + "account TEXT PRIMARY KEY, last_backup_at INTEGER DEFAULT 0,"
                + " last_restore_at INTEGER DEFAULT 0, device TEXT DEFAULT '', snapshot_count INTEGER DEFAULT 0)");
    }

    /**
     * 安装级唯一账号升级：把旧共享账号（teg00000000 / teg00000001）在全部本地表里的
     * 引用一次性改成新的 yg… 账号，历史消息、好友、群、动态、话题都不丢。
     * 每张表单独 try，缺列/旧库结构差异只跳过该列。
     */
    public void migrateAccount(String oldId, String newId) {
        if (oldId == null || newId == null || oldId.isEmpty() || newId.isEmpty()
                || oldId.equals(newId)) return;
        SQLiteDatabase db = getWritableDatabase();
        String[][] cols = {
                {"users", COL_ACCOUNT_ID},
                {"friends", COL_USER_ID}, {"friends", COL_FRIEND_ID},
                {"messages", COL_SENDER_ID}, {"messages", COL_RECEIVER_ID},
                {"moments", COL_USER_ID},
                {"moment_comments", COL_USER_ID}, {"moment_likes", COL_USER_ID},
                {"chat_groups", "creator"}, {"group_members", COL_ACCOUNT_ID},
                {"group_messages", COL_SENDER_ID}, {"topics", "creator"}
        };
        // 逐条独立执行：旧库若缺某张表/某列，只跳过该列，不会影响其他表的迁移
        for (String[] x : cols) {
            try {
                db.execSQL("UPDATE " + x[0] + " SET " + x[1] + "=? WHERE " + x[1] + "=?",
                        new Object[]{newId, oldId});
            } catch (Throwable ignored) {}
        }
        // 资料页依赖 users 行：本机账号没有这一行时补一个本地占位用户
        try {
            Cursor c = db.rawQuery("SELECT 1 FROM users WHERE account_id=?", new String[]{newId});
            boolean exists = c.moveToFirst(); c.close();
            if (!exists) {
                ContentValues cv = new ContentValues();
                cv.put(COL_ACCOUNT_ID, newId);
                cv.put("email", newId + "@local.invalid");
                cv.put(COL_USERNAME, "YUegChat 用户");
                cv.put(COL_PASSWORD_HASH, "");
                db.insertWithOnConflict(TABLE_USERS, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
            }
        } catch (Throwable ignored) {}
    }

    /** 为未加好友的会话对象建一个占位资料行（不写 friends 表，保持"无需加好友"） */
    public void ensureUser(String account, String name) {
        if (account == null || account.isEmpty()) return;
        try {
            if (accountExists(account)) return;
            insertUser(account, account + "@local.invalid",
                    name == null || name.isEmpty() ? account : name, "");
        } catch (Throwable ignored) {}
    }

    // ---------------- 本地群聊 ----------------
    public static final String TABLE_GROUPS = "chat_groups";

    /** 创建本地群聊，返回群号（G + 时间戳后 8 位） */
    public String createGroup(String name, String creator, java.util.List<String> members) {
        SQLiteDatabase db = getWritableDatabase();
        String gid = "G" + Long.toString(System.currentTimeMillis()).substring(5);
        try {
            db.beginTransaction();
            ContentValues cv = new ContentValues();
            cv.put("group_id", gid); cv.put("group_name", name);
            cv.put("creator", creator); cv.put("created_at", System.currentTimeMillis());
            db.insert(TABLE_GROUPS, null, cv);
            if (members != null) for (String m : members) addGroupMember(db, gid, m);
            addGroupMember(db, gid, creator);
            db.setTransactionSuccessful();
            return gid;
        } catch (Throwable t) { return ""; }
        finally { try { db.endTransaction(); } catch (Throwable ignored) {} }
    }

    private void addGroupMember(SQLiteDatabase db, String gid, String acc) {
        if (acc == null || acc.isEmpty()) return;
        ContentValues cv = new ContentValues();
        cv.put("group_id", gid); cv.put(COL_ACCOUNT_ID, acc);
        db.insertWithOnConflict("group_members", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
    }

    /**
     * 按群号加入。旧版只查本机 chat_groups：群号是别的设备/本机创建的，本机没有这行就
     * 永远返回"未找到该群号" → 用户看到「无法加入群聊」。现在群号不存在时创建同名镜像群，
     * 保证任何合法群号都能加入并进入会话；群消息仍是纯本地。
     */
    public boolean joinGroup(String gid, String acc) {
        if (gid == null || acc == null) return false;
        gid = gid.trim();
        if (gid.isEmpty() || gid.length() > 32 || !gid.matches("[A-Za-z0-9_-]+")) return false;
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = null;
        boolean exists = false;
        try {
            c = db.rawQuery("SELECT 1 FROM chat_groups WHERE group_id=?", new String[]{gid});
            exists = c.moveToFirst();
        } catch (Throwable t) { return false; }
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        try {
            if (!exists) {
                ContentValues cv = new ContentValues();
                cv.put("group_id", gid);
                cv.put("group_name", "群 " + gid);
                cv.put("creator", acc);
                cv.put("created_at", System.currentTimeMillis());
                db.insertWithOnConflict(TABLE_GROUPS, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
            }
            addGroupMember(db, gid, acc);
            return true;
        } catch (Throwable t) { return false; }
    }

    public int getGroupCount(String acc) {
        Cursor c = null;
        try {
            c = getGroups(acc);
            return c.getCount();
        } catch (Throwable t) { return 0; }
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
    }

    /** 本机可见的群（创建者或成员） */
    public Cursor getGroups(String acc) {
        return getReadableDatabase().rawQuery(
                "SELECT DISTINCT g.* FROM chat_groups g LEFT JOIN group_members m ON g.group_id=m.group_id "
              + "WHERE g.creator=? OR m.account_id=? ORDER BY g.created_at DESC",
                new String[]{acc, acc});
    }

    public String getGroupName(String gid) {
        Cursor c = null;
        try {
            c = getReadableDatabase().rawQuery("SELECT group_name FROM chat_groups WHERE group_id=?", new String[]{gid});
            return c.moveToFirst() ? c.getString(0) : gid;
        } catch (Throwable t) { return gid; }
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
    }

    public Cursor getGroupMembers(String gid) {
        return getReadableDatabase().rawQuery(
                "SELECT account_id FROM group_members WHERE group_id=?", new String[]{gid});
    }

    public long insertGroupMessage(String gid, String sender, String content) {
        try {
            ContentValues cv = new ContentValues();
            cv.put("group_id", gid); cv.put(COL_SENDER_ID, sender);
            cv.put("content", content); cv.put(COL_TIMESTAMP, System.currentTimeMillis());
            return getWritableDatabase().insert("group_messages", null, cv);
        } catch (Throwable t) { return -1; }
    }

    public Cursor getGroupMessages(String gid) {
        return getReadableDatabase().rawQuery(
                "SELECT * FROM group_messages WHERE group_id=? ORDER BY id ASC", new String[]{gid});
    }

    public String getGroupLast(String gid) {
        Cursor c = null;
        try {
            c = getReadableDatabase().rawQuery(
                    "SELECT content FROM group_messages WHERE group_id=? ORDER BY id DESC LIMIT 1",
                    new String[]{gid});
            return c.moveToFirst() ? c.getString(0) : "";
        } catch (Throwable t) { return ""; }
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
    }

    // ---------------- 本地社区话题 ----------------
    public long insertTopic(String title, String content, String creator) {
        try {
            ContentValues cv = new ContentValues();
            cv.put("title", title); cv.put("content", content);
            cv.put("creator", creator); cv.put(COL_TIMESTAMP, System.currentTimeMillis());
            return getWritableDatabase().insert("topics", null, cv);
        } catch (Throwable t) { return -1; }
    }

    public Cursor getTopics() {
        return getReadableDatabase().rawQuery("SELECT * FROM topics ORDER BY topic_id DESC LIMIT 100", null);
    }

    // ---------------- 本地文件记录 ----------------
    public long insertFileRecord(String name, String path, long size) {
        try {
            ContentValues cv = new ContentValues();
            cv.put("name", name); cv.put("path", path);
            cv.put("size", size); cv.put(COL_TIMESTAMP, System.currentTimeMillis());
            return getWritableDatabase().insert("file_records", null, cv);
        } catch (Throwable t) { return -1; }
    }

    public Cursor getFileRecords() {
        return getReadableDatabase().rawQuery("SELECT * FROM file_records ORDER BY id DESC LIMIT 100", null);
    }

    public long addComment(long j, String str, String str2) {
        SQLiteDatabase writableDatabase = getWritableDatabase();
        ContentValues contentValues = new ContentValues();
        contentValues.put(COL_MOMENT_ID, Long.valueOf(j));
        contentValues.put(COL_USER_ID, str);
        contentValues.put("content", str2);
        contentValues.put(COL_TIMESTAMP, Long.valueOf(System.currentTimeMillis()));
        return writableDatabase.insert("moment_comments", null, contentValues);
    }

    public Cursor getComments(long j) {
        return getReadableDatabase().rawQuery("SELECT c.*, u.username FROM moment_comments c LEFT JOIN users u ON c.user_id=u.account_id WHERE c.moment_id=? ORDER BY c.timestamp ASC", new String[]{String.valueOf(j)});
    }

    public boolean toggleLike(long j, String str) {
        SQLiteDatabase writableDatabase = getWritableDatabase();
        Cursor rawQuery = writableDatabase.rawQuery("SELECT * FROM moment_likes WHERE moment_id=? AND user_id=?", new String[]{String.valueOf(j), str});
        if (rawQuery.getCount() > 0) {
            rawQuery.close();
            writableDatabase.delete("moment_likes", "moment_id=? AND user_id=?", new String[]{String.valueOf(j), str});
            return false;
        }
        rawQuery.close();
        ContentValues contentValues = new ContentValues();
        contentValues.put(COL_MOMENT_ID, Long.valueOf(j));
        contentValues.put(COL_USER_ID, str);
        writableDatabase.insert("moment_likes", null, contentValues);
        return true;
    }

    public int getLikeCount(long j) {
        Cursor rawQuery = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM moment_likes WHERE moment_id=?", new String[]{String.valueOf(j)});
        int i = rawQuery.moveToFirst() ? rawQuery.getInt(0) : 0;
        rawQuery.close();
        return i;
    }

    public boolean isLiked(long j, String str) {
        Cursor rawQuery = getReadableDatabase().rawQuery("SELECT * FROM moment_likes WHERE moment_id=? AND user_id=?", new String[]{String.valueOf(j), str});
        boolean z = rawQuery.getCount() > 0;
        rawQuery.close();
        return z;
    }

    public int getCommentCount(long j) {
        Cursor rawQuery = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM moment_comments WHERE moment_id=?", new String[]{String.valueOf(j)});
        int i = rawQuery.moveToFirst() ? rawQuery.getInt(0) : 0;
        rawQuery.close();
        return i;
    }

    public boolean insertUser(String str, String str2, String str3, String str4) {
        SQLiteDatabase writableDatabase = getWritableDatabase();
        ContentValues contentValues = new ContentValues();
        contentValues.put(COL_ACCOUNT_ID, str);
        contentValues.put("email", str2);
        contentValues.put(COL_USERNAME, str3);
        contentValues.put(COL_PASSWORD_HASH, str4);
        return writableDatabase.insert(TABLE_USERS, null, contentValues) != -1;
    }

    public Cursor getUserByAccount(String str) {
        return getReadableDatabase().rawQuery("SELECT * FROM users WHERE account_id=?", new String[]{str});
    }

    public Cursor getUserByEmail(String str) {
        return getReadableDatabase().rawQuery("SELECT * FROM users WHERE email=?", new String[]{str});
    }

    public boolean updateUserProfile(String str, String str2, String str3, String str4) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put(COL_USERNAME, str2);
        cv.put(COL_SIGNATURE, str3);
        cv.put(COL_AVATAR_PATH, str4 == null ? "" : str4);
        if (db.update(TABLE_USERS, cv, "account_id=?", new String[]{str}) > 0) return true;
        // 本地访客账号在 users 表没有行：旧版只 UPDATE → 影响 0 行 → 保存永远无效
        ContentValues ins = new ContentValues(cv);
        ins.put(COL_ACCOUNT_ID, str);
        ins.put("email", str + "@local.invalid");   // UNIQUE NOT NULL 占位
        ins.put(COL_PASSWORD_HASH, "");            // NOT NULL 占位，本地版不存密码
        return db.insertWithOnConflict(TABLE_USERS, null, ins, SQLiteDatabase.CONFLICT_REPLACE) >= 0;
    }

    public boolean updatePassword(String str, String str2) {
        SQLiteDatabase writableDatabase = getWritableDatabase();
        ContentValues contentValues = new ContentValues();
        contentValues.put(COL_PASSWORD_HASH, str2);
        return writableDatabase.update(TABLE_USERS, contentValues, "account_id=?", new String[]{str}) > 0;
    }

    public boolean deleteUser(String str) {
        SQLiteDatabase writableDatabase = getWritableDatabase();
        writableDatabase.delete(TABLE_FRIENDS, "user_id=? OR friend_id=?", new String[]{str, str});
        writableDatabase.delete(TABLE_MESSAGES, "sender_id=? OR receiver_id=?", new String[]{str, str});
        writableDatabase.delete(TABLE_MOMENTS, "user_id=?", new String[]{str});
        return writableDatabase.delete(TABLE_USERS, "account_id=?", new String[]{str}) > 0;
    }

    public boolean addFriendRequest(String str, String str2, String str3) {
        return addFriendRequest(str, str2, str3, "");
    }

    /** 双向好友：反向行要存「本机名字」，旧版复用 forward 的 friend_name 导致对方列表显示错名 */
    public boolean addFriendRequest(String me, String friend, String friendName, String myName) {
        if (me == null || friend == null || me.equals(friend)) return false;
        SQLiteDatabase db = getWritableDatabase();
        try {
            ContentValues cv = new ContentValues();
            cv.put(COL_USER_ID, me);
            cv.put(COL_FRIEND_ID, friend);
            cv.put(COL_FRIEND_NAME, friendName == null ? friend : friendName);
            cv.put("status", "accepted");
            long r = db.insertWithOnConflict(TABLE_FRIENDS, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
            cv.put(COL_USER_ID, friend);
            cv.put(COL_FRIEND_ID, me);
            cv.put(COL_FRIEND_NAME, myName == null || myName.isEmpty() ? me : myName);
            db.insertWithOnConflict(TABLE_FRIENDS, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
            return r != -1;
        } catch (Throwable t) { return false; }
    }

    public boolean friendExists(String me, String friend) {
        Cursor c = null;
        try {
            c = getReadableDatabase().rawQuery(
                    "SELECT 1 FROM friends WHERE user_id=? AND friend_id=? LIMIT 1",
                    new String[]{me, friend});
            return c.moveToFirst();
        } catch (Throwable t) { return false; }
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
    }

    public Cursor getFriends(String str) {
        return getReadableDatabase().rawQuery("SELECT f.*, u.username, u.signature, u.avatar_path FROM friends f LEFT JOIN users u ON f.friend_id = u.account_id WHERE f.user_id=? AND f.status='accepted'", new String[]{str});
    }

    public boolean deleteFriend(String str, String str2) {
        SQLiteDatabase writableDatabase = getWritableDatabase();
        writableDatabase.delete(TABLE_FRIENDS, "user_id=? AND friend_id=?", new String[]{str, str2});
        writableDatabase.delete(TABLE_FRIENDS, "user_id=? AND friend_id=?", new String[]{str2, str});
        return true;
    }

    public long insertMessage(String str, String str2, String str3, long j, int i) {
        SQLiteDatabase writableDatabase = getWritableDatabase();
        ContentValues contentValues = new ContentValues();
        contentValues.put(COL_SENDER_ID, str);
        contentValues.put(COL_RECEIVER_ID, str2);
        contentValues.put("content", str3);
        contentValues.put(COL_TIMESTAMP, Long.valueOf(j));
        contentValues.put(COL_IS_ENCRYPTED, Integer.valueOf(i));
        return writableDatabase.insert(TABLE_MESSAGES, null, contentValues);
    }

    public Cursor getMessages(String str, String str2) {
        return getReadableDatabase().rawQuery("SELECT * FROM messages WHERE (sender_id=? AND receiver_id=?) OR (sender_id=? AND receiver_id=?) ORDER BY timestamp ASC", new String[]{str, str2, str2, str});
    }

    public Cursor getLastMessages(String str) {
        return getReadableDatabase().rawQuery("SELECT m.*, u.username, u.avatar_path FROM messages m LEFT JOIN users u ON (CASE WHEN m.sender_id=? THEN m.receiver_id ELSE m.sender_id END) = u.account_id WHERE m.id IN (SELECT MAX(id) FROM messages WHERE sender_id=? OR receiver_id=? GROUP BY CASE WHEN sender_id=? THEN receiver_id ELSE sender_id END) ORDER BY m.timestamp DESC", new String[]{str, str, str, str});
    }

    public long insertMoment(String str, String str2, long j) {
        SQLiteDatabase writableDatabase = getWritableDatabase();
        ContentValues contentValues = new ContentValues();
        contentValues.put(COL_USER_ID, str);
        contentValues.put("content", str2);
        contentValues.put(COL_TIMESTAMP, Long.valueOf(j));
        return writableDatabase.insert(TABLE_MOMENTS, null, contentValues);
    }

    public Cursor getMoments(String str) {
        return getReadableDatabase().rawQuery("SELECT * FROM moments WHERE user_id=? ORDER BY timestamp DESC", new String[]{str});
    }

    public void saveVerifyCode(String str, String str2) {
        SQLiteDatabase writableDatabase = getWritableDatabase();
        ContentValues contentValues = new ContentValues();
        contentValues.put("email", str.toLowerCase().trim());
        contentValues.put(COL_VERIFY_CODE, str2.trim());
        contentValues.put(COL_VERIFY_TIME, Long.valueOf(System.currentTimeMillis()));
        writableDatabase.insertWithOnConflict(TABLE_VERIFY_CODES, null, contentValues, 5);
    }

    public boolean verifyCode(String str, String str2) {
        SQLiteDatabase readableDatabase = getReadableDatabase();
        Cursor rawQuery = readableDatabase.rawQuery("SELECT * FROM verify_codes WHERE email=? AND code=? AND verify_time > ?", new String[]{str.toLowerCase().trim(), str2.trim(), String.valueOf(System.currentTimeMillis() - 1800000)});
        boolean z = rawQuery.getCount() > 0;
        rawQuery.close();
        if (z) {
            readableDatabase.delete(TABLE_VERIFY_CODES, "email=?", new String[]{str});
        }
        return z;
    }

    public boolean emailExists(String str) {
        Cursor rawQuery = getReadableDatabase().rawQuery("SELECT * FROM users WHERE email=?", new String[]{str});
        boolean z = rawQuery.getCount() > 0;
        rawQuery.close();
        return z;
    }

    public boolean accountExists(String str) {
        Cursor rawQuery = getReadableDatabase().rawQuery("SELECT * FROM users WHERE account_id=?", new String[]{str});
        boolean z = rawQuery.getCount() > 0;
        rawQuery.close();
        return z;
    }
}
