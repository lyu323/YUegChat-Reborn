package com.yuegchat.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.net.LocalNetworkClient;
import com.yuegchat.app.net.LocalNetworkServer;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;

import org.json.JSONArray;
import org.json.JSONObject;
import com.yuegchat.app.core.BaseActivity;

/** 联网服务：把本机做成服务器，其他设备用 IP 连进来收发消息（HTTP API + TCP 长连接）。 */
public class NetworkActivity extends BaseActivity
        implements LocalNetworkServer.Listener, LocalNetworkClient.Listener {

    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout box, peersBox, logBox;
    private TextView state;
    private EditText hostInput, msgInput;
    private LocalNetworkServer server;
    private LocalNetworkClient client;
    private String account;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        account = SessionManager.getInstance(this).getAccountId();
        server = LocalNetworkServer.get(this); server.setListener(this);
        client = LocalNetworkClient.get(this); client.setListener(this);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        box.setPadding(p, UiKit.dp(this, 24), p, UiKit.dp(this, 40));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);

        box.addView(UiKit.header(this, "联网服务",
                "本机即服务器 · HTTP API + TCP 长连接 · 消息进聊天列表",
                new View.OnClickListener() { @Override public void onClick(View v) { UiKit.back(NetworkActivity.this); } }));

        box.addView(UiKit.section(this, "服务端（其他设备连我）"));
        LinearLayout card = UiKit.card(this);
        state = UiKit.text(this, "", 12, UiKit.TEXT_SUB);
        card.addView(state);
        box.addView(card);
        box.addView(UiKit.iconRow(this, "启动 / 停止服务", "开启后本机监听 47832(HTTP) 与 47833(TCP)", "切换",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (server.isRunning()) server.stop(); else server.start(NetworkActivity.this);
                    refresh();
                } }));
        box.addView(UiKit.iconRow(this, "复制服务地址", "其他设备浏览器或客户端直接访问", "复制",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.copy(NetworkActivity.this, "服务地址", server.baseUrl());
                } }));
        box.addView(UiKit.iconRow(this, "用浏览器打开本机服务页", "查看 HTTP 接口说明", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    try { com.yuegchat.app.core.Router.start(NetworkActivity.this, new Intent(Intent.ACTION_VIEW,
                            Uri.parse("http://127.0.0.1:" + LocalNetworkServer.HTTP_PORT + "/"))); }
                    catch (Throwable t) { UiKit.toast(NetworkActivity.this, "本机没有浏览器"); }
                } }));

        box.addView(UiKit.section(this, "客户端（我连别的设备）"));
        hostInput = new EditText(this);
        hostInput.setHint("远端 IP 或 IP:端口，例如 192.168.1.5");
        hostInput.setTextColor(UiKit.TEXT);
        hostInput.setHintTextColor(UiKit.TEXT_MUTED);
        hostInput.setBackground(UiKit.round(UiKit.CARD_2, 12, this));
        hostInput.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));
        hostInput.setSingleLine(true);
        box.addView(hostInput, new LinearLayout.LayoutParams(-1, -2));
        box.addView(UiKit.iconRow(this, "连接远端服务", "TCP 长连接注册为在线对端", "连接",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    client.connect(hostInput.getText().toString());
                    refresh();
                } }));
        box.addView(UiKit.iconRow(this, "断开连接", "关闭与远端的长连接", "断开",
                new View.OnClickListener() { @Override public void onClick(View v) { client.disconnect(); refresh(); } }));

        box.addView(UiKit.section(this, "消息通知"));
        box.addView(UiKit.iconRow(this, "收到消息时通知", "Android 13+ 需通知权限，点击切换开/关",
                com.yuegchat.app.utils.NotifyHelper.enabled(this) ? "已开启" : "已关闭",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    boolean on = !com.yuegchat.app.utils.NotifyHelper.enabled(NetworkActivity.this);
                    com.yuegchat.app.utils.NotifyHelper.setEnabled(NetworkActivity.this, on);
                    UiKit.toast(NetworkActivity.this, "消息通知已" + (on ? "开启" : "关闭"));
                    refresh();
                } }));

        box.addView(UiKit.section(this, "发送消息"));
        msgInput = new EditText(this);
        msgInput.setHint("输入消息内容");
        msgInput.setTextColor(UiKit.TEXT);
        msgInput.setHintTextColor(UiKit.TEXT_MUTED);
        msgInput.setBackground(UiKit.round(UiKit.CARD_2, 12, this));
        msgInput.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));
        box.addView(msgInput, new LinearLayout.LayoutParams(-1, -2));
        box.addView(UiKit.iconRow(this, "TCP 长连接发送", "经已建立的连接发到远端，服务端会落库/转发", "发送",
                new View.OnClickListener() { @Override public void onClick(View v) { sendTcp(); } }));
        box.addView(UiKit.iconRow(this, "HTTP 接口发送", "POST /api/message 到远端 IP（无需长连接）", "发送",
                new View.OnClickListener() { @Override public void onClick(View v) { sendHttp(); } }));

        box.addView(UiKit.section(this, "在线连接"));
        LinearLayout pc = UiKit.card(this);
        peersBox = new LinearLayout(this);
        peersBox.setOrientation(LinearLayout.VERTICAL);
        pc.addView(peersBox);
        box.addView(pc);

        box.addView(UiKit.section(this, "运行日志"));
        LinearLayout lc = UiKit.card(this);
        logBox = new LinearLayout(this);
        logBox.setOrientation(LinearLayout.VERTICAL);
        lc.addView(logBox);
        box.addView(lc);

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 本机就是服务器：同一 Wi-Fi 下用 http://本机IP:47832 访问；公网可在路由器做端口映射\n"
              + "· 收到的消息会写入本地 messages 表并自动建好友，回到「消息」页可直接看到并回聊\n"
              + "· 发出的 TCP 消息由远端服务落库/广播；HTTP 方式直接投递 /api/message\n"
              + "· 全部走本机 Socket，不依赖任何外部云服务器；远程后端仍保持关闭",
                11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 12);
        box.addView(note, nlp);
        refresh();
    }

    private void sendTcp() {
        String s = msgInput.getText().toString().trim();
        if (s.isEmpty()) { UiKit.toast(this, "请输入消息"); return; }
        if (!client.isConnected()) { UiKit.toast(this, "请先连接远端服务"); return; }
        if (client.send("", s)) { msgInput.setText(""); log("我 → " + client.host() + "：" + s); }
        else UiKit.toast(this, "发送失败");
    }

    private void sendHttp() {
        String s = msgInput.getText().toString().trim();
        String host = hostInput.getText().toString().trim();
        if (s.isEmpty() || host.isEmpty()) { UiKit.toast(this, "请填写远端 IP 与消息"); return; }
        server.sendHttp(host, s);
        msgInput.setText("");
        UiKit.toast(this, "已提交发送");
    }

    private void refresh() {
        if (state == null || !alive()) return;
        state.setText("服务：" + (server.isRunning() ? "✔ 运行中" : "○ 未启动")
                + "\n地址：" + server.baseUrl()
                + "\nHTTP " + LocalNetworkServer.HTTP_PORT + " / TCP " + LocalNetworkServer.TCP_PORT
                + " / 在线 " + server.peers()
                + "\n客户端：" + (client.isConnected() ? "✔ 已连 " + client.host() : "○ 未连接")
                + "\n本机：" + ProfileStore.displayName(this, account) + " (" + account + ")");
        try {
            java.util.ArrayList<View> rows = new java.util.ArrayList<View>();
            box.findViewsWithText(rows, "收到消息时通知", View.FIND_VIEWS_WITH_TEXT);
            for (View rv : rows) {
                android.view.ViewParent up = rv.getParent();
                for (int k = 0; k < 3 && up != null; k++) {
                    if (up instanceof LinearLayout) {
                        View vv = ((LinearLayout) up).findViewWithTag("row_value");
                        if (vv instanceof TextView) {
                            ((TextView) vv).setText(com.yuegchat.app.utils.NotifyHelper.enabled(NetworkActivity.this)
                                    ? "已开启" : "已关闭");
                            break;
                        }
                    }
                    up = up.getParent();
                }
            }
        } catch (Throwable ignored) {}
        if (peersBox != null) {
            peersBox.removeAllViews();
            java.util.List<String> list = server.peerSnapshot();
            if (list.isEmpty()) {
                peersBox.addView(UiKit.text(this,
                        "暂无长连接（HTTP 接口客户端不占长连接，仍可正常收发消息）", 12, UiKit.TEXT_MUTED));
            } else {
                for (String s : list) {
                    TextView t = UiKit.text(this, s, 12, UiKit.accent(this));
                    t.setPadding(0, UiKit.dp(this, 5), 0, UiKit.dp(this, 5));
                    peersBox.addView(t);
                }
            }
        }
    }

    private void log(String s) {
        if (logBox == null || !alive()) return;
        TextView t = UiKit.text(this, s, 11, UiKit.TEXT_SUB);
        t.setPadding(0, UiKit.dp(this, 3), 0, UiKit.dp(this, 3));
        logBox.addView(t);
        while (logBox.getChildCount() > 60) logBox.removeViewAt(0);
    }

    @Override public void onLog(final String s) {
        if (alive()) h.post(new Runnable() { @Override public void run() { log(s); } });
    }
    @Override public void onChanged() {
        if (alive()) h.post(new Runnable() { @Override public void run() { refresh(); } });
    }
    @Override public void onIncoming(final String from, final String name, final String text) {
        h.post(new Runnable() {
            @Override public void run() {
                if (!alive()) return;
                UiKit.toast(NetworkActivity.this, "收到 " + name + " 的消息：" + text);
                refresh();
            }
        });
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { server.setListener(null); client.setListener(null); } catch (Throwable ignored) {}
        try { h.removeCallbacksAndMessages(null); } catch (Throwable ignored) {}
    }
}
