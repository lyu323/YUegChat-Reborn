package com.yuegchat.app.ui;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.nearby.BtHub;
import com.yuegchat.app.nearby.LanHub;
import com.yuegchat.app.net.LocalNetworkServer;
import com.yuegchat.app.utils.SecureSession;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.core.BaseActivity;

/** 通信中心：局域网 / 蓝牙 / 联网服务 / 加密会话 / 本地群的实时状态与统一入口。 */
public class CommunicationHubActivity extends BaseActivity {

    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout statusBox;
    private TextView logHint;
    private String account;
    private boolean running;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        account = SessionManager.getInstance(this).getAccountId();
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        box.setPadding(p, UiKit.dp(this, 24), p, UiKit.dp(this, 40));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);

        box.addView(UiKit.header(this, "通信中心",
                "全部通道状态总览 · 每 2 秒刷新 · 数据不出本机",
                new View.OnClickListener() { @Override public void onClick(View v) { UiKit.back(CommunicationHubActivity.this); } }));

        box.addView(UiKit.section(this, "通道状态"));
        LinearLayout card = UiKit.card(this);
        statusBox = new LinearLayout(this);
        statusBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(statusBox);
        box.addView(card);
        // 统一传输层状态：发件通道是否真的把消息投递出去
        TextView transport = UiKit.text(this,
                com.yuegchat.app.net.TransportHub.status(this), 11, UiKit.TEXT_SUB);
        transport.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 8), UiKit.dp(this, 4), 0);
        box.addView(transport);
        logHint = UiKit.text(this, "", 11, UiKit.TEXT_MUTED);
        logHint.setPadding(0, UiKit.dp(this, 8), 0, 0);
        box.addView(logHint);

        box.addView(UiKit.iconRow(this, "复制我的账号", account + " · 安装级唯一，发给对方即可发起会话", "复制",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.copy(CommunicationHubActivity.this, "我的账号", account);
                } }));

        box.addView(UiKit.section(this, "通道入口"));
        entry(box, "📡 近场通信", "局域网 UDP + 蓝牙 RFCOMM 收发消息", com.yuegchat.app.ui.NearbyActivity.class);
        entry(box, "🌐 联网服务", "本机 HTTP / TCP 服务端与客户端", com.yuegchat.app.ui.NetworkActivity.class);
        entry(box, "🔐 加密通话", "会话密钥、指纹与端到端加密消息", com.yuegchat.app.ui.SecureCallActivity.class);
        entry(box, "👥 本地群聊", "创建群 / 按群号加入 / 群会话", com.yuegchat.app.ui.GroupCenterActivity.class);
        entry(box, "📁 传文件", "本机留存 + 文件信息投递", com.yuegchat.app.ui.FileTransferActivity.class);
        entry(box, "▣ 二维码中心", "加好友码 / 邀请码 / 密钥码", com.yuegchat.app.ui.QRCenterActivity.class);

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 状态来自各通道单例，返回本页不会停止已启动的服务\n"
              + "· 终端 / Shizuku / 插件功能已移除，通信能力集中在统一传输层\n"
              + "· 二维码解析、消息去重、霓虹色板由 Rust 核心层经 JNI 提供\n"
              + "· 局域网/蓝牙/联网收到的消息统一落本机聊天库并发通知\n"
              + "· 加密通话密文（SECURE3 / SECURE2 / SECURE1）需导入同一会话密钥才能解密\n"
              + "· 本机账号为安装级唯一（yg…），不同设备不再共用 teg00000000\n"
              + "· 加密通话无需加好友：输入账号或扫密钥二维码直接建立会话\n"
              + "· 远程后端保持关闭，全部通道只在本机 / 本地网络内工作",
                11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 14);
        box.addView(note, nlp);
        refresh();
        running = true;
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (!running || isFinishing()) return;
                refresh();
                h.postDelayed(this, 2000L);
            }
        }, 2000L);
    }

    private void entry(LinearLayout box, String title, String sub, final Class<?> cls) {
        box.addView(UiKit.iconRow(this, title, sub, "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.go(CommunicationHubActivity.this, cls);
                } }));
        View gap = new View(this);
        gap.setLayoutParams(new LinearLayout.LayoutParams(-1, UiKit.dp(this, 8)));
        box.addView(gap);
    }

    private void refresh() {
        if (statusBox == null || !alive()) return;
        statusBox.removeAllViews();
        try {
            LanHub lan = LanHub.get(this);
            BtHub bt = BtHub.get(this);
            LocalNetworkServer srv = LocalNetworkServer.get(this);
            DatabaseHelper db = DatabaseHelper.getInstance(this);
            line("本机账号：" + account, UiKit.TEXT);
            line("① 局域网：" + (lan.isRunning() ? "✔ 监听中" : "○ 未启动")
                    + " · 本机 IP " + lan.localIp() + " · 已发现 " + lan.snapshot().size() + " 台",
                    lan.isRunning() ? UiKit.accent(this) : UiKit.TEXT_SUB);
            line("② 蓝牙：" + (bt.isServing() ? "✔ 服务已启动" : "○ 服务未启动")
                    + " · 连接 " + bt.connectionCount() + " 个 · " + bt.stateText(this), UiKit.TEXT_SUB);
            line("③ 联网服务：" + (srv.isRunning() ? "✔ 运行中" : "○ 未启动")
                    + " · 在线连接 " + srv.peers() + " 个 · " + srv.baseUrl(), UiKit.TEXT_SUB);
            line("④ 加密会话：" + SecureSession.count(this) + " 个已建立密钥的对端", UiKit.TEXT_SUB);
            line("⑤ 本地群聊：" + db.getGroupCount(account) + " 个群", UiKit.TEXT_SUB);
            line("⑥ 消息通知：" + (com.yuegchat.app.utils.NotifyHelper.enabled(this) ? "已开启" : "已关闭")
                    + " / 通知权限：" + (UiKit.notificationGranted(this) ? "已授权" : "未授权"), UiKit.TEXT_SUB);
            logHint.setText("状态每 2 秒自动刷新 · 点击上方入口进入对应通道");
        } catch (Throwable t) {
            line("状态读取异常：" + t.getClass().getSimpleName(), UiKit.DANGER);
        }
    }

    private void line(String s, int color) {
        TextView t = UiKit.text(this, s, 12, color);
        t.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
        statusBox.addView(t);
    }

    @Override protected void onDestroy() {
        running = false;
        super.onDestroy();
        try { h.removeCallbacksAndMessages(null); } catch (Throwable ignored) {}
    }
}
