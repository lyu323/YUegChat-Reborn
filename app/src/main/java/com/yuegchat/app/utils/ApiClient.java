package com.yuegchat.app.utils;

import android.os.AsyncTask;
import com.yuegchat.app.database.DatabaseHelper;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

public class ApiClient {
    private static final String BASE_URL = "http://127.0.0.1";
    public static final String ERR_CONNECT = "无法连接服务器，服务器未开启，请联系开发者";

    public interface Callback {
        void onResult(boolean z, JSONObject jSONObject);
    }

    public static void sendCode(String str, Callback callback) {
        try {
            JSONObject jSONObject = new JSONObject();
            jSONObject.put("email", str);
            post("/api/auth/disabled_", jSONObject, callback);
        } catch (Exception unused) {
            callback.onResult(false, null);
        }
    }

    public static void register(String str, String str2, String str3, Callback callback) {
        try {
            JSONObject jSONObject = new JSONObject();
            jSONObject.put("email", str);
            jSONObject.put(DatabaseHelper.COL_VERIFY_CODE, str2);
            jSONObject.put("password", str3);
            post("/api/auth/local___", jSONObject, callback);
        } catch (Exception unused) {
            callback.onResult(false, null);
        }
    }

    public static void login(String str, String str2, String str3, String str4, String str5, Callback callback) {
        try {
            JSONObject jSONObject = new JSONObject();
            jSONObject.put("mode", str);
            if (str2 != null) {
                jSONObject.put("account", str2);
            }
            if (str3 != null) {
                jSONObject.put("email", str3);
            }
            if (str4 != null) {
                jSONObject.put("password", str4);
            }
            if (str5 != null) {
                jSONObject.put(DatabaseHelper.COL_VERIFY_CODE, str5);
            }
            post("/api/auth/login", jSONObject, callback);
        } catch (Exception unused) {
            callback.onResult(false, null);
        }
    }

    public static void getProfile(String str, Callback callback) {
        get("/api/user/profile/" + str, callback);
    }

    public static void addFriend(String str, String str2, String str3, Callback callback) {
        try {
            JSONObject jSONObject = new JSONObject();
            jSONObject.put(DatabaseHelper.COL_USER_ID, str);
            jSONObject.put(DatabaseHelper.COL_FRIEND_ID, str2);
            if (str3 == null) {
                str3 = "";
            }
            jSONObject.put("my_name", str3);
            post("/api/friends/add", jSONObject, callback);
        } catch (Exception unused) {
            callback.onResult(false, null);
        }
    }

    public static void getFriends(String str, Callback callback) {
        get("/api/friends/" + str, callback);
    }

    public static void getMessages(String str, String str2, Callback callback) {
        get("/api/messages/" + str + "/" + str2, callback);
    }

    public static void sendMessage(String str, String str2, String str3, Callback callback) {
        try {
            JSONObject jSONObject = new JSONObject();
            jSONObject.put(DatabaseHelper.COL_SENDER_ID, str);
            jSONObject.put(DatabaseHelper.COL_RECEIVER_ID, str2);
            jSONObject.put("content", str3);
            post("/api/messages/send", jSONObject, callback);
        } catch (Exception unused) {
            callback.onResult(false, null);
        }
    }

    private static void get(final String str, final Callback callback) {
        new AsyncTask<Void, Void, String>() { // from class: com.yuegchat.app.utils.ApiClient.1
                        @Override // android.os.AsyncTask
            public String doInBackground(Void... voidArr) {
                try {
                    HttpURLConnection httpURLConnection = (HttpURLConnection) new URL(ApiClient.BASE_URL + str).openConnection();
                    httpURLConnection.setConnectTimeout(5000);
                    httpURLConnection.setReadTimeout(5000);
                    int responseCode = httpURLConnection.getResponseCode();
                    return (responseCode < 200 || responseCode >= 300) ? ApiClient.readStream(httpURLConnection.getErrorStream()) : ApiClient.readStream(httpURLConnection.getInputStream());
                } catch (Exception unused) {
                    return "{\"ok\":false,\"msg\":\"无法连接服务器，服务器未开启，请联系开发者\"}";
                }
            }

                        @Override // android.os.AsyncTask
            public void onPostExecute(String str2) {
                try {
                    JSONObject jSONObject = new JSONObject(str2);
                    callback.onResult(jSONObject.optBoolean("ok", false), jSONObject);
                } catch (Exception unused) {
                    callback.onResult(false, null);
                }
            }
        }.execute(new Void[0]);
    }

    private static void post(final String str, final JSONObject jSONObject, final Callback callback) {
        new AsyncTask<Void, Void, String>() { // from class: com.yuegchat.app.utils.ApiClient.2
                        @Override // android.os.AsyncTask
            public String doInBackground(Void... voidArr) {
                try {
                    HttpURLConnection httpURLConnection = (HttpURLConnection) new URL(ApiClient.BASE_URL + str).openConnection();
                    httpURLConnection.setConnectTimeout(5000);
                    httpURLConnection.setReadTimeout(5000);
                    httpURLConnection.setRequestMethod("POST");
                    httpURLConnection.setRequestProperty("Content-Type", "application/json");
                    httpURLConnection.setDoOutput(true);
                    httpURLConnection.getOutputStream().write(jSONObject.toString().getBytes("UTF-8"));
                    int responseCode = httpURLConnection.getResponseCode();
                    return (responseCode < 200 || responseCode >= 300) ? ApiClient.readStream(httpURLConnection.getErrorStream()) : ApiClient.readStream(httpURLConnection.getInputStream());
                } catch (Exception unused) {
                    return "{\"ok\":false,\"msg\":\"无法连接服务器，服务器未开启，请联系开发者\"}";
                }
            }

                        @Override // android.os.AsyncTask
            public void onPostExecute(String str2) {
                try {
                    JSONObject jSONObject2 = new JSONObject(str2);
                    callback.onResult(jSONObject2.optBoolean("ok", false), jSONObject2);
                } catch (Exception unused) {
                    callback.onResult(false, null);
                }
            }
        }.execute(new Void[0]);
    }

        public static String readStream(InputStream inputStream) throws Exception {
        BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        while (true) {
            String readLine = bufferedReader.readLine();
            if (readLine == null) {
                bufferedReader.close();
                return sb.toString();
            }
            sb.append(readLine);
        }
    }
}
