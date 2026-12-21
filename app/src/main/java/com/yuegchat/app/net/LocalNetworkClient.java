package com.yuegchat.app.net;

import android.content.Context;

import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/** 联网客户端：连到另一台设备的 YUegChat 服务端（TCP 47833，JSON 行协议）。 */
public final class LocalNetworkClient {

    public interface Listener {
        void onLog(String s);
        void onChanged();
    }

    private static LocalNetworkClient instance;
    private Context ctx;
    private Listener listener;
    private volatile boolean connected;
    private Socket socket;
    private OutputStream out;
    private String host = "", account, name;
    private volatile boolean autoReconnect = true;
    private volatile int retry = 0;
    private volatile Thread heart;

    public static synchronized LocalNetworkClient get(Context c) {
        if (instance == null) instance = new LocalNetworkClient();
        instance.ctx = c.getApplicationContext();
        return instance;
    }

    public void setListener(Listener l) { listener = l; }
    public boolean isConnected() { return connected; }
    public String host() { return host; }

    public void connect(String target) {
        disconnect();
        autoReconnect = true; retry = 0;
        final String h = target.replace("http://", "").replace("/", "").trim();
        if (h.isEmpty()) { log("请输入远端 IP"); return; }
        connectInternal(h);
    }

    /** 与 connect 同逻辑，但不重置 retry：供有限次数自动重连调用，避免递归无限重连 */
    private void connectInternal(final String h) {
        account = SessionManager.getInstance(ctx).getAccountId();
        name = ProfileStore.displayName(ctx, account);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String ip = h;
                    int port = LocalNetworkServer.TCP_PORT;
                    int c = h.lastIndexOf(':');
                    if (c > 0) { port = Integer.parseInt(h.substring(c + 1)); ip = h.substring(0, c); }
                    Socket s = new Socket();
                    s.setKeepAlive(true);
                    s.connect(new InetSocketAddress(ip, port), 4500);
                    socket = s; host = h; out = s.getOutputStream();
                    connected = true;
                    log("✔ 已连到 " + h);
                    changed();
                    sendObj(new JSONObject().put("t", "hello").put("id", account).put("name", name));
                    startHeartbeat();
                    BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                    String line;
                    while (connected && (line = r.readLine()) != null) {
                        try {
                            JSONObject j = new JSONObject(line);
                            String t = j.optString("t", "");
                            if ("msg".equals(t)) {
                                String from = j.optString("from", ""), nm = j.optString("name", "联网用户");
                                String text = j.optString("text", "");
                                if (!text.isEmpty()) {
                                    com.yuegchat.app.net.TransportHub.onRaw(ctx, from, nm, text);
                                }
                            } else if ("hello".equals(t)) {
                                log("↔ 服务端：" + j.optString("name", "") + " (" + j.optString("id", "") + ")");
                            }
                        } catch (Throwable ignored) {}
                    }
                } catch (Throwable t) {
                    log("连接失败：" + t.getClass().getSimpleName() + "（对方需启动联网服务）");
                }
                connected = false; out = null;
                try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
                socket = null;
                changed();
                log("连接已断开");
                // 有限次数自动重连：对方晚开机 / 切换 Wi-Fi 后自动恢复，不打扰用户
                if (autoReconnect && retry < com.yuegchat.app.core.ProtocolPolicy.MAX_RECONNECT) {
                    retry++;
                    final int n = retry;
                    try { Thread.sleep(com.yuegchat.app.core.ProtocolPolicy.reconnectBackoffMs(retry)); } catch (Throwable ignored) {}
                    if (autoReconnect) {
                        log("自动重连 " + n + "/" + com.yuegchat.app.core.ProtocolPolicy.MAX_RECONNECT + " …");
                        connectInternal(h);   // 不重置 retry，最多 3 次
                    }
                }
            }
        }, "net-client").start();
    }

    public boolean send(String to, String text) {
        if (!connected || out == null || text == null || text.trim().isEmpty()) return false;
        try {
            JSONObject j = new JSONObject().put("t", "msg").put("to", to == null ? "" : to)
                    .put("text", text.trim()).put("ts", System.currentTimeMillis());
            out.write((j.toString() + "\n").getBytes("UTF-8"));
            out.flush();
            log("我 → 服务端：" + (text.length() > 24 ? "[" + text.length() + " 字密文/信封]" : text.trim()));
            return true;
        } catch (Throwable t) { log("发送失败：" + t.getClass().getSimpleName()); return false; }
    }

    /** 心跳：半开连接 20 秒内被发现，避免「显示已连接但永远发不出去」 */
    private void startHeartbeat() {
        final Thread t = new Thread(new Runnable() {
            @Override public void run() {
                while (connected && autoReconnect) {
                    try { Thread.sleep(com.yuegchat.app.core.ProtocolPolicy.heartbeatMs()); } catch (Throwable ignored) { break; }
                    if (!connected) break;
                    try { if (!sendObj(new JSONObject().put("t", "ping"))) break; }
                    catch (Throwable ignored) { break; }
                }
            }
        }, "net-heartbeat");
        t.setDaemon(true);
        heart = t;
        t.start();
    }

    private boolean sendObj(JSONObject j) {
        try { if (out != null) { out.write((j.toString() + "\n").getBytes("UTF-8")); out.flush(); return true; } }
        catch (Throwable ignored) {}
        return false;
    }

    public void disconnect() {
        autoReconnect = false;
        connected = false;
        try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        socket = null; out = null;
        changed();
    }

    private void log(String s) { if (listener != null) listener.onLog(s); }
    private void changed() { if (listener != null) listener.onChanged(); }
}
