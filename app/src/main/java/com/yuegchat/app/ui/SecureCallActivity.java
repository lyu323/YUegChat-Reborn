package com.yuegchat.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.net.LocalNetworkServer;
import com.yuegchat.app.utils.CryptoUtils;
import com.yuegchat.app.utils.MessageCodec;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.QRCodeGenerator;
import com.yuegchat.app.utils.SecureSession;
import com.yuegchat.app.utils.SessionManager;

import java.util.ArrayList;
import java.util.List;
import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.data.DataHub;

/**
 * 加密通话 / 加密会话：会话密钥 + 指纹比对 + 端到端加密消息（AES-256）。
 * 本地版没有实时音频信令后端，因此把「加密通话」落实为可投递、可落库、可在聊天页解密查看的
 * 端到端加密会话消息通道，而不是弹一句「不可用」的空壳。
 */
public class SecureCallActivity extends BaseActivity {

    private static final String TAG = com.yuegchat.app.utils.MessageCipher.PREFIX; // 1.0.22 起上下文绑定 + 防重放
    private static final String TAG_OLD2 = "SECURE2:";
    private static final String TAG_OLD = "SECURE1:";

    private LinearLayout box, statusBox, msgBox;
    private EditText input, hostInput;
    private String account, peer = "";
    private DatabaseHelper db;
    private DataHub hub;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        account = SessionManager.getInstance(this).getAccountId();
        db = DatabaseHelper.getInstance(this);
        hub = DataHub.get(this);
        String p = getIntent().getStringExtra("peer");
        if (p != null && !p.isEmpty()) peer = p;
        else peer = SecureSession.lastPeer(this);   // 扫码导入密钥后自动回到该会话

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = UiKit.dp(this, 16);
        box.setPadding(pad, UiKit.dp(this, 24), pad, UiKit.dp(this, 40));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);

        box.addView(UiKit.header(this, "加密通话",
                "会话密钥 · 指纹比对 · 端到端加密消息（AES-256）",
                new View.OnClickListener() { @Override public void onClick(View v) { UiKit.back(SecureCallActivity.this); } }));

        box.addView(UiKit.section(this, "会话状态"));
        LinearLayout card = UiKit.card(this);
        statusBox = new LinearLayout(this);
        statusBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(statusBox);
        box.addView(card);

        box.addView(UiKit.iconRow(this, "我的账号", account + " · 复制给对方即可发起会话，无需加好友", "复制",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.copy(SecureCallActivity.this, "我的账号", account);
                } }));
        box.addView(UiKit.iconRow(this, "选择会话对象", "好友 / 最近会话 / 局域网发现 / 直接输入账号", "选择",
                new View.OnClickListener() { @Override public void onClick(View v) { choosePeer(); } }));
        box.addView(UiKit.iconRow(this, "直接输入账号发起会话", "不查好友表、不要求对方在本机通讯录", "输入",
                new View.OnClickListener() { @Override public void onClick(View v) { askPeer(); } }));
        box.addView(UiKit.iconRow(this, "生成新会话密钥", "32 字节随机密钥，覆盖当前对端旧密钥", "生成",
                new View.OnClickListener() { @Override public void onClick(View v) { genKey(); } }));
        box.addView(UiKit.iconRow(this, "导入对方密钥", "粘贴 YUEGSEC: 内容或纯密钥文本", "导入",
                new View.OnClickListener() { @Override public void onClick(View v) { importKey(); } }));
        box.addView(UiKit.iconRow(this, "展示密钥二维码", "对方用「扫一扫」导入同一密钥", "显示",
                new View.OnClickListener() { @Override public void onClick(View v) { showKeyQr(); } }));
        box.addView(UiKit.iconRow(this, "复制会话密钥", "通过其他渠道发给对方并核对指纹", "复制",
                new View.OnClickListener() { @Override public void onClick(View v) { copyKey(); } }));
        box.addView(UiKit.iconRow(this, "结束会话", "清除本机的该对端会话密钥", "结束",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!checkPeer()) return;
                    hub.endKey(peer);
                    UiKit.toast(SecureCallActivity.this, "会话已结束");
                    refresh();
                } }));

        box.addView(UiKit.section(this, "加密消息"));
        input = new EditText(this);
        input.setHint("输入加密消息内容");
        input.setTextColor(UiKit.TEXT);
        input.setHintTextColor(UiKit.TEXT_MUTED);
        input.setBackground(UiKit.round(UiKit.CARD_2, 12, this));
        input.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));
        hostInput = new EditText(this);
        hostInput.setHint("远端 IP（可选，填了才经联网服务投递）");
        hostInput.setSingleLine(true);
        hostInput.setTextColor(UiKit.TEXT);
        hostInput.setHintTextColor(UiKit.TEXT_MUTED);
        hostInput.setBackground(UiKit.round(UiKit.CARD_2, 12, this));
        hostInput.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));
        box.addView(hostInput, new LinearLayout.LayoutParams(-1, -2));
        box.addView(UiKit.iconRow(this, "发送加密消息", "用会话密钥加密后落库，并可选经联网服务投递", "发送",
                new View.OnClickListener() { @Override public void onClick(View v) { sendSecure(); } }));
        box.addView(UiKit.iconRow(this, "经近场通信发送密文", "用局域网/蓝牙通道投递密文（不经过服务器）", "发送",
                new View.OnClickListener() { @Override public void onClick(View v) { sendNearby(); } }));
        box.addView(UiKit.iconRow(this, "打开聊天页", "消息在聊天页以 🔐 前缀直接解密显示", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) { openChat(); } }));
        box.addView(UiKit.iconRow(this, "加密语音通话", "VoIP · 复用会话密钥的 AES-GCM 逐帧加密音频", "呼叫",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    String to = peer;
                    if (to == null || to.isEmpty()) { UiKit.toast(SecureCallActivity.this, "请先选择/输入对端账号"); return; }
                    com.yuegchat.app.voip.VoipManager.get().startCall(SecureCallActivity.this, to);
                } }));

        box.addView(UiKit.section(this, "最近加密消息"));
        LinearLayout mc = UiKit.card(this);
        msgBox = new LinearLayout(this);
        msgBox.setOrientation(LinearLayout.VERTICAL);
        mc.addView(msgBox);
        box.addView(mc);

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 无需加好友：输入对方账号或扫密钥二维码即可建立端到端加密会话\n"
              + "· 本机账号为安装级唯一（yg…），不同设备不再共用 teg00000000\n"
              + "· 会话密钥只存本机，不经服务器；双方导入同一密钥后指纹应完全一致\n"
              + "· 端到端密文默认 YEC1: 信封（epoch 棘轮 + 头部 AAD + 防重放），本地存储为 YEC1V:\n"
              + "· 旧 SECURE3 / SECURE2 / SECURE1 / YG2 密文仍兼容解密，历史消息不受影响\n"
              + "· 经联网服务投递时只发密文文本，服务端不保存密钥，无法解密内容\n"
              + "· 本地版没有实时音频/视频信令后端：这里实现的是端到端加密的通话消息通道",
                11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 14);
        box.addView(note, nlp);
        refresh();
        // 1.0.35：版本号驱动 + 帧预算合帧，替代 onResume 全量重绘
        yecAuto(com.yuegchat.app.yec.YecStore.MESSAGE,
                new Runnable() { @Override public void run() { refresh(); } });
    }

    private boolean checkPeer() {
        if (peer.isEmpty()) { UiKit.toast(this, "请先选择会话对象"); return false; }
        return true;
    }

    private void refresh() {
        if (statusBox == null || isFinishing()) return;
        statusBox.removeAllViews();
        String k = hub.key(peer);
        addLine("会话对象：" + (peer.isEmpty() ? "未选择（可直接输入账号）"
                : ProfileStore.displayName(this, peer) + " (" + peer + ")"));
        addLine("本机账号：" + account + "（安装级唯一，可直接复制给对方）");
        addLine("会话状态：" + (k.isEmpty() ? "○ 未建立 / 未导入密钥" : "✔ 端到端加密已就绪"));
        addLine("密钥指纹：" + SecureSession.fingerprint(k));
        addLine("算法：AES-256-CBC（SHA-256 派生密钥）· 每条消息随机 IV");
        loadMessages();
    }

    private void addLine(String s) {
        TextView t = UiKit.text(this, s, 12, UiKit.TEXT_SUB);
        t.setPadding(0, UiKit.dp(this, 3), 0, UiKit.dp(this, 3));
        statusBox.addView(t);
    }

    /** 会话对象四来源：无需任何好友关系即可建立加密会话 */
    private void choosePeer() {
        final List<String> ids = new ArrayList<String>();
        final List<String> names = new ArrayList<String>();
        ids.add(""); names.add("✎ 直接输入对端账号（无需加好友）");
        java.util.Set<String> seen = new java.util.HashSet<String>();

        // 1) 最近会话对端（含未加好友的加密会话）
        Cursor c = null;
        try {
            c = hub.conversations();
            while (c != null && c.moveToNext()) {
                String snd = c.getString(c.getColumnIndex(DatabaseHelper.COL_SENDER_ID));
                String rcv = c.getString(c.getColumnIndex(DatabaseHelper.COL_RECEIVER_ID));
                String id = account.equals(snd) ? rcv : snd;
                if (id == null || id.isEmpty() || account.equals(id) || !seen.add(id)) continue;
                ids.add(id); names.add("💬 " + ProfileStore.displayName(this, id) + "  (" + id + ")");
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }

        // 2) 局域网发现的真实账号（报文里带对端唯一账号，不再用 IP 当身份）
        try {
            java.util.Map<String, String> acc = com.yuegchat.app.nearby.LanHub.get(this).peerAccounts();
            for (java.util.Map.Entry<String, String> e : acc.entrySet()) {
                String id = e.getValue();
                if (id == null || id.isEmpty() || account.equals(id) || !seen.add(id)) continue;
                ids.add(id); names.add("📡 " + ProfileStore.displayName(this, id) + "  (" + id + ")");
            }
        } catch (Throwable ignored) {}

        // 3) 已建立密钥但不在上面列表里的对端
        try {
            for (String k : getSharedPreferences("yuegchat_secure", MODE_PRIVATE).getAll().keySet()) {
                if (!k.startsWith("key_")) continue;
                String id = k.substring(4);
                if (id.isEmpty() || account.equals(id) || !seen.add(id)) continue;
                ids.add(id); names.add("🔐 " + id);
            }
        } catch (Throwable ignored) {}

        // 4) 好友列表（只是可选项之一，不再是前置条件）
        c = null;
        try {
            c = hub.friends();
            while (c != null && c.moveToNext()) {
                String id = c.getString(c.getColumnIndex(DatabaseHelper.COL_FRIEND_ID));
                String nm = c.getString(c.getColumnIndex(DatabaseHelper.COL_USERNAME));
                if (id == null || id.isEmpty() || !seen.add(id)) continue;
                ids.add(id); names.add("👥 " + (nm == null || nm.isEmpty() ? id : nm) + "  (" + id + ")");
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }

        CharSequence[] arr = names.toArray(new CharSequence[0]);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("选择会话对象")
                .setItems(arr, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        if (w == 0) { askPeer(); return; }
                        setPeer(ids.get(w));
                    }
                }).show();
    }

    /** 直接输入对端账号：不查好友表，不要求本机已有该账号记录 */
    private void askPeer() {
        final EditText e = new EditText(this);
        e.setHint("输入对方账号（yg… 或任意标识）");
        e.setText(peer);
        e.setTextColor(UiKit.TEXT); e.setHintTextColor(UiKit.TEXT_MUTED);
        e.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 16), UiKit.dp(this, 20), 0);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("直接发起加密会话")
                .setMessage("本机账号：" + account + "\n把此账号复制给对方，或输入对方账号。无需先加好友。")
                .setView(e)
                .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String v = e.getText().toString().trim();
                        if (v.isEmpty()) { UiKit.toast(SecureCallActivity.this, "请输入账号"); return; }
                        if (v.equals(account)) { UiKit.toast(SecureCallActivity.this, "不能与自己建立会话"); return; }
                        if (v.length() > 48) { UiKit.toast(SecureCallActivity.this, "账号过长"); return; }
                        setPeer(v);
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void setPeer(String p) {
        peer = p;
        SecureSession.setLastPeer(this, p);
        hub.ensureUser(p, "会话对象 " + (p.length() > 8 ? p.substring(0, 8) : p));
        UiKit.toast(this, "会话对象：" + p);
        refresh();
    }

    private void genKey() {
        if (!checkPeer()) return;
        String k = hub.generateKey(peer);
        SecureSession.setLastPeer(this, peer);
        UiKit.toast(this, "新会话密钥已生成\n指纹 " + SecureSession.fingerprint(k));
        refresh();
    }

    private void importKey() {
        if (!checkPeer()) return;
        final EditText e = new EditText(this);
        e.setHint("粘贴 YUEGSEC:… 或纯密钥文本");
        e.setTextColor(UiKit.TEXT); e.setHintTextColor(UiKit.TEXT_MUTED);
        e.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 16), UiKit.dp(this, 20), 0);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("导入会话密钥").setView(e)
                .setPositiveButton("导入", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String got = hub.importKey(peer,
                                e.getText().toString());
                        if (got != null) { peer = got; hub.ensureUser(peer, "会话对象"); }
                        UiKit.toast(SecureCallActivity.this,
                                got != null ? "密钥已导入 · 对端 " + got + "，请核对指纹" : "密钥格式不正确");
                        refresh();
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void copyKey() {
        if (!checkPeer()) return;
        String k = hub.key(peer);
        if (k.isEmpty()) { UiKit.toast(this, "请先生成或导入密钥"); return; }
        UiKit.copy(this, "会话密钥", SecureSession.payload(k));
    }

    private void showKeyQr() {
        if (!checkPeer()) return;
        String k = hub.key(peer);
        if (k.isEmpty()) { UiKit.toast(this, "请先生成或导入密钥"); return; }
        String content = "YUEGSEC:" + peer + ":" + k;
        try {
            int size = (int) (getResources().getDisplayMetrics().widthPixels * 0.62);
            Bitmap bmp = QRCodeGenerator.generateQRCode(content, size);
            ImageView iv = new ImageView(this);
            com.yuegchat.app.core.BitmapGuard.set(iv, bmp);
            iv.setBackground(UiKit.round(UiKit.C_FFFFFF, 12, this));
            iv.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6));
            LinearLayout l = new LinearLayout(this);
            l.setOrientation(LinearLayout.VERTICAL);
            l.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            l.setPadding(0, UiKit.dp(this, 16), 0, 0);
            l.addView(iv);
            TextView t = UiKit.text(this, "指纹 " + SecureSession.fingerprint(k)
                    + "\n对方用「扫一扫」导入", 12, UiKit.TEXT_SUB);
            t.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            t.setPadding(0, UiKit.dp(this, 12), 0, 0);
            l.addView(t);
            com.yuegchat.app.ui.CyberDialog.custom(this,
                    com.yuegchat.app.core.Icons.QR, "会话密钥二维码", l,
                    "关闭", null, null, null);
        } catch (Throwable t) { UiKit.toast(this, "二维码生成失败"); }
    }

    private void sendSecure() {
        if (!checkPeer()) return;
        String k = hub.key(peer);
        if (k.isEmpty()) { UiKit.toast(this, "请先生成或导入会话密钥"); return; }
        String plain = input.getText().toString().trim();
        if (plain.isEmpty()) { UiKit.toast(this, "请输入消息"); return; }
        try {
            // 1.0.34：默认改发 YEC/1 自研信封（epoch 棘轮 + 头部 AAD 认证 + 四道防重放）
            com.yuegchat.app.yec.YecSession.Ticket t =
                    com.yuegchat.app.yec.YecSession.next(SecureCallActivity.this, peer);
            String cipher = com.yuegchat.app.utils.MessageCipher.sealYec(plain, k, account, peer, t.epoch, t.seq);
            hub.ensureUser(peer, "会话对象");   // 只补资料行，不写 friends 表
            hub.sendSecure(peer, cipher);
            String host = hostInput.getText().toString().trim();
            if (!host.isEmpty()) LocalNetworkServer.get(this).sendHttp(host, cipher);
            input.setText("");
            UiKit.toast(this, host.isEmpty() ? "加密消息已存本机" : "加密消息已存本机并投递");
            loadMessages();
        } catch (Throwable t) { UiKit.toast(this, "加密失败：" + t.getClass().getSimpleName()); }
    }

    /** 密文经近场通道投递：对端 LanHub/BtHub 收到后原样落库，用同一会话密钥解密 */
    private void sendNearby() {
        if (!checkPeer()) return;
        String k = hub.key(peer);
        if (k.isEmpty()) { UiKit.toast(this, "请先生成或导入会话密钥"); return; }
        String plain = input.getText().toString().trim();
        if (plain.isEmpty()) { UiKit.toast(this, "请输入消息"); return; }
        try {
            com.yuegchat.app.yec.YecSession.Ticket t =
                    com.yuegchat.app.yec.YecSession.next(SecureCallActivity.this, peer);
            String cipher = com.yuegchat.app.utils.MessageCipher.sealYec(plain, k, account, peer, t.epoch, t.seq);
            hub.ensureUser(peer, "会话对象");   // 只补资料行，不写 friends 表
            hub.sendSecure(peer, cipher);
            com.yuegchat.app.nearby.LanHub lan = com.yuegchat.app.nearby.LanHub.get(this);
            com.yuegchat.app.nearby.BtHub bt = com.yuegchat.app.nearby.BtHub.get(this);
            int n = 0;
            if (lan.isRunning()) {
                lan.announce();
                String target = lan.ipOf(peer);
                if (!target.isEmpty()) { if (lan.send(target, cipher)) n++; }
                else for (String ip : lan.snapshot().keySet()) if (lan.send(ip, cipher)) n++;
            }
            if (bt.isServing()) n += bt.send(cipher);
            input.setText("");
            UiKit.toast(this, n > 0 ? "密文已投递 " + n + " 个近场目标，并已存本机" : "密文已存本机（近场未启动，可去近场通信页开启）");
            loadMessages();
        } catch (Throwable t) { UiKit.toast(this, "加密失败：" + t.getClass().getSimpleName()); }
    }

    private void openChat() {
        if (!checkPeer()) return;
        hub.ensureUser(peer, "会话对象");
        Intent i = new Intent(this, com.yuegchat.app.activities.ChatActivity.class);
        i.putExtra(DatabaseHelper.COL_FRIEND_ID, peer);
        i.putExtra(DatabaseHelper.COL_FRIEND_NAME, ProfileStore.displayName(this, peer));
        try { com.yuegchat.app.core.Router.start(SecureCallActivity.this, i); } catch (Throwable t) { UiKit.toast(this, "打开失败"); }
    }

    private void loadMessages() {
        if (msgBox == null || isFinishing()) return;
        msgBox.removeAllViews();
        if (peer.isEmpty()) {
            msgBox.addView(UiKit.text(this, "请先选择会话对象", 12, UiKit.TEXT_MUTED));
            return;
        }
        Cursor c = null;
        int shown = 0;
        try {
            c = hub.messages(peer);
            java.util.List<String> rows = new java.util.ArrayList<String>();
            while (c != null && c.moveToNext()) {
                String stored = c.getString(c.getColumnIndex(DatabaseHelper.COL_CONTENT));
                if (stored == null || !(stored.startsWith(TAG) || stored.startsWith(TAG_OLD2)
                        || stored.startsWith(TAG_OLD))) continue;
                String sender = c.getString(c.getColumnIndex(DatabaseHelper.COL_SENDER_ID));
                String text = hub.decode(stored, peer);
                rows.add((sender != null && sender.equals(account) ? "我 → " : "对方 → ") + text);
            }
            for (int i = Math.max(0, rows.size() - 12); i < rows.size(); i++) {
                TextView t = UiKit.text(this, "▸ " + rows.get(i), 12, UiKit.TEXT_SUB);
                t.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
                msgBox.addView(t);
                shown++;
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        if (shown == 0) msgBox.addView(UiKit.text(this, "还没有加密消息", 12, UiKit.TEXT_MUTED));
    }

    @Override protected void onResume() { super.onResume();  }

}
