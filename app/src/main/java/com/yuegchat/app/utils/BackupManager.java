package com.yuegchat.app.utils;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Environment;
import com.yuegchat.app.database.DatabaseHelper;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

public class BackupManager {

    public interface BackupCallback {
        void onError(String str);

        void onSuccess(String str);
    }

    public static void exportData(Context context, BackupCallback backupCallback) {
        String accountId = "";
        String str;
        String str2;
        Cursor rawQuery;
        Cursor rawQuery2;
        Cursor rawQuery3;
        Cursor rawQuery4;
        File file;
        File file2;
        BackupCallback r1 = backupCallback;  // jadx 类型推断残留已修正
        try {
            SQLiteDatabase readableDatabase = DatabaseHelper.getInstance(context).getReadableDatabase();
            SessionManager sessionManager = SessionManager.getInstance(context);
            try {
                accountId = sessionManager.getAccountId();
            } catch (Exception unused) {
                r1 = backupCallback;
            }
            try {
                if (accountId != null && !accountId.isEmpty()) {
                    if (CryptoUtils.getMasterKey() != null && !CryptoUtils.getMasterKey().isEmpty()) {
                        str = "UTF-8";
                        str2 = DatabaseHelper.COL_IS_ENCRYPTED;
                        JSONObject jSONObject = new JSONObject();
                        String str3 = DatabaseHelper.COL_RECEIVER_ID;
                        jSONObject.put("version", "2.0");
                        String str4 = DatabaseHelper.COL_SENDER_ID;
                        String str5 = "status";
                        jSONObject.put("export_time", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date()));
                        jSONObject.put("export_account", accountId);
                        rawQuery = readableDatabase.rawQuery("SELECT * FROM users WHERE account_id=?", new String[]{accountId});
                        JSONArray jSONArray = new JSONArray();
                        if (rawQuery.moveToFirst()) {
                            JSONObject jSONObject2 = new JSONObject();
                            jSONObject2.put(DatabaseHelper.COL_ACCOUNT_ID, rawQuery.getString(rawQuery.getColumnIndex(DatabaseHelper.COL_ACCOUNT_ID)));
                            jSONObject2.put("email", rawQuery.getString(rawQuery.getColumnIndex("email")));
                            jSONObject2.put(DatabaseHelper.COL_USERNAME, rawQuery.getString(rawQuery.getColumnIndex(DatabaseHelper.COL_USERNAME)));
                            jSONObject2.put(DatabaseHelper.COL_SIGNATURE, rawQuery.getString(rawQuery.getColumnIndex(DatabaseHelper.COL_SIGNATURE)));
                            jSONObject2.put(DatabaseHelper.COL_AVATAR_PATH, rawQuery.getString(rawQuery.getColumnIndex(DatabaseHelper.COL_AVATAR_PATH)));
                            jSONObject2.put(DatabaseHelper.COL_PASSWORD_HASH, rawQuery.getString(rawQuery.getColumnIndex(DatabaseHelper.COL_PASSWORD_HASH)));
                            jSONArray.put(jSONObject2);
                        }
                        rawQuery.close();
                        jSONObject.put(DatabaseHelper.TABLE_USERS, jSONArray);
                        rawQuery2 = readableDatabase.rawQuery("SELECT * FROM friends WHERE user_id=? OR friend_id=?", new String[]{accountId, accountId});
                        JSONArray jSONArray2 = new JSONArray();
                        while (rawQuery2 != null && rawQuery2.moveToNext()) {
                            JSONObject jSONObject3 = new JSONObject();
                            jSONObject3.put(DatabaseHelper.COL_USER_ID, rawQuery2.getString(rawQuery2.getColumnIndex(DatabaseHelper.COL_USER_ID)));
                            jSONObject3.put(DatabaseHelper.COL_FRIEND_ID, rawQuery2.getString(rawQuery2.getColumnIndex(DatabaseHelper.COL_FRIEND_ID)));
                            jSONObject3.put(DatabaseHelper.COL_FRIEND_NAME, rawQuery2.getString(rawQuery2.getColumnIndex(DatabaseHelper.COL_FRIEND_NAME)));
                            String str6 = str5;
                            jSONObject3.put(str6, rawQuery2.getString(rawQuery2.getColumnIndex(str6)));
                            jSONArray2.put(jSONObject3);
                            str5 = str6;
                        }
                        rawQuery2.close();
                        jSONObject.put(DatabaseHelper.TABLE_FRIENDS, jSONArray2);
                        rawQuery3 = readableDatabase.rawQuery("SELECT * FROM messages WHERE sender_id=? OR receiver_id=? ORDER BY timestamp", new String[]{accountId, accountId});
                        JSONArray jSONArray3 = new JSONArray();
                        while (rawQuery3 != null && rawQuery3.moveToNext()) {
                            JSONObject jSONObject4 = new JSONObject();
                            String str7 = str4;
                            jSONObject4.put(str7, rawQuery3.getString(rawQuery3.getColumnIndex(str7)));
                            String str8 = str3;
                            jSONObject4.put(str8, rawQuery3.getString(rawQuery3.getColumnIndex(str8)));
                            jSONObject4.put("content", rawQuery3.getString(rawQuery3.getColumnIndex("content")));
                            jSONObject4.put(DatabaseHelper.COL_TIMESTAMP, rawQuery3.getLong(rawQuery3.getColumnIndex(DatabaseHelper.COL_TIMESTAMP)));
                            String str9 = str2;
                            jSONObject4.put(str9, rawQuery3.getInt(rawQuery3.getColumnIndex(str9)));
                            jSONArray3.put(jSONObject4);
                            str2 = str9;
                            str4 = str7;
                            str3 = str8;
                        }
                        rawQuery3.close();
                        jSONObject.put(DatabaseHelper.TABLE_MESSAGES, jSONArray3);
                        rawQuery4 = readableDatabase.rawQuery("SELECT * FROM moments WHERE user_id=? ORDER BY timestamp DESC", new String[]{accountId});
                        JSONArray jSONArray4 = new JSONArray();
                        while (rawQuery4 != null && rawQuery4.moveToNext()) {
                            JSONObject jSONObject5 = new JSONObject();
                            jSONObject5.put("content", rawQuery4.getString(rawQuery4.getColumnIndex("content")));
                            jSONObject5.put(DatabaseHelper.COL_TIMESTAMP, rawQuery4.getLong(rawQuery4.getColumnIndex(DatabaseHelper.COL_TIMESTAMP)));
                            jSONArray4.put(jSONObject5);
                        }
                        rawQuery4.close();
                        jSONObject.put(DatabaseHelper.TABLE_MOMENTS, jSONArray4);
                        String jSONObject6 = jSONObject.toString(2);
                        String sha256 = CryptoUtils.sha256("YUegChat_Global_Backup_Key_2024_Secure");
                        String masterKey = CryptoUtils.getMasterKey();
                        CryptoUtils.setMasterKey(sha256);
                        String encrypt = CryptoUtils.encrypt(jSONObject6);
                        CryptoUtils.setMasterKey(masterKey);
                        file = new File(context.getExternalFilesDir(null), "backups");
                        if (!file.exists()) {
                            file.mkdirs();
                        }
                        file2 = new File(Environment.getExternalStorageDirectory(), "YUegChat/backups");
                        if (!file2.exists()) {
                            file2.mkdirs();
                        }
                        String str10 = "YUegChat_backup_" + accountId + "_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date()) + ".yueg";
                        File file3 = new File(file, str10);
                        FileOutputStream fileOutputStream = new FileOutputStream(file3);
                        String str11 = str;
                        fileOutputStream.write(encrypt.getBytes(str11));
                        fileOutputStream.close();
                        FileOutputStream fileOutputStream2 = new FileOutputStream(new File(file2, str10));
                        fileOutputStream2.write(encrypt.getBytes(str11));
                        fileOutputStream2.close();
                        backupCallback.onSuccess(file3.getAbsolutePath());
                        return;
                    }
                    str = "UTF-8";
                    StringBuilder sb = new StringBuilder();
                    sb.append(accountId);
                    str2 = DatabaseHelper.COL_IS_ENCRYPTED;
                    sb.append(sessionManager.getPasswordHash());
                    CryptoUtils.setMasterKey(CryptoUtils.sha256(sb.toString()));
                    JSONObject jSONObject7 = new JSONObject();
                    String str32 = DatabaseHelper.COL_RECEIVER_ID;
                    jSONObject7.put("version", "2.0");
                    String str42 = DatabaseHelper.COL_SENDER_ID;
                    String str52 = "status";
                    jSONObject7.put("export_time", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date()));
                    jSONObject7.put("export_account", accountId);
                    rawQuery = readableDatabase.rawQuery("SELECT * FROM users WHERE account_id=?", new String[]{accountId});
                    JSONArray jSONArray5 = new JSONArray();
                    if (rawQuery.moveToFirst()) {
                    }
                    rawQuery.close();
                    jSONObject7.put(DatabaseHelper.TABLE_USERS, jSONArray5);
                    rawQuery2 = readableDatabase.rawQuery("SELECT * FROM friends WHERE user_id=? OR friend_id=?", new String[]{accountId, accountId});
                    JSONArray jSONArray22 = new JSONArray();
                    while (rawQuery2 != null && rawQuery2.moveToNext()) {
                    }
                    rawQuery2.close();
                    jSONObject7.put(DatabaseHelper.TABLE_FRIENDS, jSONArray22);
                    rawQuery3 = readableDatabase.rawQuery("SELECT * FROM messages WHERE sender_id=? OR receiver_id=? ORDER BY timestamp", new String[]{accountId, accountId});
                    JSONArray jSONArray32 = new JSONArray();
                    while (rawQuery3 != null && rawQuery3.moveToNext()) {
                    }
                    rawQuery3.close();
                    jSONObject7.put(DatabaseHelper.TABLE_MESSAGES, jSONArray32);
                    rawQuery4 = readableDatabase.rawQuery("SELECT * FROM moments WHERE user_id=? ORDER BY timestamp DESC", new String[]{accountId});
                    JSONArray jSONArray42 = new JSONArray();
                    while (rawQuery4 != null && rawQuery4.moveToNext()) {
                    }
                    rawQuery4.close();
                    jSONObject7.put(DatabaseHelper.TABLE_MOMENTS, jSONArray42);
                    String jSONObject62 = jSONObject7.toString(2);
                    String sha2562 = CryptoUtils.sha256("YUegChat_Global_Backup_Key_2024_Secure");
                    String masterKey2 = CryptoUtils.getMasterKey();
                    CryptoUtils.setMasterKey(sha2562);
                    String encrypt2 = CryptoUtils.encrypt(jSONObject62);
                    CryptoUtils.setMasterKey(masterKey2);
                    file = new File(context.getExternalFilesDir(null), "backups");
                    if (!file.exists()) {
                    }
                    file2 = new File(Environment.getExternalStorageDirectory(), "YUegChat/backups");
                    if (!file2.exists()) {
                    }
                    String str102 = "YUegChat_backup_" + accountId + "_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date()) + ".yueg";
                    File file32 = new File(file, str102);
                    FileOutputStream fileOutputStream3 = new FileOutputStream(file32);
                    String str112 = str;
                    fileOutputStream3.write(encrypt2.getBytes(str112));
                    fileOutputStream3.close();
                    FileOutputStream fileOutputStream22 = new FileOutputStream(new File(file2, str102));
                    fileOutputStream22.write(encrypt2.getBytes(str112));
                    fileOutputStream22.close();
                    backupCallback.onSuccess(file32.getAbsolutePath());
                    return;
                }
                backupCallback.onError("请先登录");
            } catch (Exception unused2) {
                r1.onError(ApiClient.ERR_CONNECT);
            }
        } catch (Exception unused3) {
            r1 = backupCallback;
        }
    }

    public static void importData(Context context, String str, String str2, BackupCallback backupCallback) {
        String decrypt;
        String substring;
        int lastIndexOf;
        try {
            File file = new File(str);
            String name = file.getName();
            String str3 = null;
            if (name.startsWith("YUegChat_backup_") && name.endsWith(".yueg") && (lastIndexOf = (substring = name.substring(16, name.length() - 5)).lastIndexOf(95)) > 0) {
                str3 = substring.substring(0, lastIndexOf);
            }
            FileInputStream fileInputStream = new FileInputStream(file);
            byte[] bArr = new byte[(int) file.length()];
            fileInputStream.read(bArr);
            fileInputStream.close();
            String str4 = new String(bArr, "UTF-8");
            String sha256 = CryptoUtils.sha256("YUegChat_Global_Backup_Key_2024_Secure");
            String masterKey = CryptoUtils.getMasterKey();
            try {
                try {
                    CryptoUtils.setMasterKey(sha256);
                    decrypt = CryptoUtils.decrypt(str4);
                } catch (Exception unused) {
                    CryptoUtils.setMasterKey(masterKey);
                    backupCallback.onError("解密失败：备份文件版本过旧或已损坏，请重新导出");
                    return;
                }
            } catch (Exception unused2) {
                CryptoUtils.setMasterKey(masterKey);
                decrypt = CryptoUtils.decrypt(str4);
            }
            CryptoUtils.setMasterKey(masterKey);
            JSONObject jSONObject = new JSONObject(decrypt);
            if (str3 == null) {
                str3 = jSONObject.getString("export_account");
            }
            SQLiteDatabase writableDatabase = DatabaseHelper.getInstance(context).getWritableDatabase();
            boolean z = !str3.equals(str2);
            JSONArray jSONArray = jSONObject.getJSONArray(DatabaseHelper.TABLE_FRIENDS);
            for (int i = 0; i < jSONArray.length(); i++) {
                JSONObject jSONObject2 = jSONArray.getJSONObject(i);
                String string = jSONObject2.getString(DatabaseHelper.COL_USER_ID);
                String string2 = jSONObject2.getString(DatabaseHelper.COL_FRIEND_ID);
                if (z) {
                    if (string.equals(str3)) {
                        string = str2;
                    }
                    if (string2.equals(str3)) {
                        string2 = str2;
                    }
                }
                Cursor rawQuery = writableDatabase.rawQuery("SELECT * FROM friends WHERE user_id=? AND friend_id=?", new String[]{string, string2});
                if (rawQuery.getCount() == 0) {
                    writableDatabase.execSQL("INSERT INTO friends(user_id, friend_id, friend_name, status) VALUES(?,?,?,?)", new Object[]{string, string2, jSONObject2.getString(DatabaseHelper.COL_FRIEND_NAME), jSONObject2.getString("status")});
                }
                rawQuery.close();
            }
            JSONArray jSONArray2 = jSONObject.getJSONArray(DatabaseHelper.TABLE_MESSAGES);
            for (int i2 = 0; i2 < jSONArray2.length(); i2++) {
                JSONObject jSONObject3 = jSONArray2.getJSONObject(i2);
                String string3 = jSONObject3.getString(DatabaseHelper.COL_SENDER_ID);
                String string4 = jSONObject3.getString(DatabaseHelper.COL_RECEIVER_ID);
                if (z) {
                    if (string3.equals(str3)) {
                        string3 = str2;
                    }
                    if (string4.equals(str3)) {
                        string4 = str2;
                    }
                }
                writableDatabase.execSQL("INSERT INTO messages(sender_id, receiver_id, content, timestamp, is_encrypted) VALUES(?,?,?,?,?)", new Object[]{string3, string4, jSONObject3.getString("content"), Long.valueOf(jSONObject3.getLong(DatabaseHelper.COL_TIMESTAMP)), Integer.valueOf(jSONObject3.getInt(DatabaseHelper.COL_IS_ENCRYPTED))});
            }
            backupCallback.onSuccess(str);
        } catch (Exception unused3) {
            backupCallback.onError(ApiClient.ERR_CONNECT);
        }
    }
}
