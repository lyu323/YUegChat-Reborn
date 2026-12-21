package com.yuegchat.app.ui;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.utils.AppLock;
import com.yuegchat.app.utils.CryptoUtils;
import com.yuegchat.app.utils.QRCodeGenerator;
import com.yuegchat.app.utils.SecureSession;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.utils.YuegKeyExchange;

/** X25519 密钥协商（1.0.23）：交换公钥 → ECDH → HKDF → 会话密钥 + SAS 比对。 */
public class KeyExchangeActivity extends BaseActivity {

    private LinearLayout box;
    private TextView tvStatus;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        UiKit.Screen s = UiKit.screen(this, "密钥协商",
                "X25519 ECDH · 只交换公钥 · HKDF 派生会话密钥");
        box = s.box;
        com.yuegchat.app.utils.AppLock.guard(this);
        build();
    }

    private void build() {
        final String me = SessionManager.getInstance(this).getAccountId();
        final String pk = YuegKeyExchange.publicHex(this);
        final String payload = YuegKeyExchange.payload(this, me);

        box.addView(UiKit.section(this, "本机公钥（可公开）"));
        LinearLayout card = UiKit.card(this);
        card.setOrientation(LinearLayout.VERTICAL);
        TextView pub = UiKit.text(this, pk.isEmpty() ? "Rust 核心未加载" : pk, 12, UiKit.C_00E5FF);
        pub.setTextIsSelectable(true);
        card.addView(pub);
        card.addView(UiKit.text(this, "账号 " + me + " · 私钥仅存本机，由 YG2 主密钥加密落盘",
                11, UiKit.TEXT_MUTED));
        box.addView(card);
        try {
            int size = (int) (getResources().getDisplayMetrics().widthPixels * 0.56);
            Bitmap bmp = QRCodeGenerator.generateQRCode(payload, size);
            ImageView iv = new ImageView(this);
            com.yuegchat.app.core.BitmapGuard.set(iv, bmp);
            iv.setBackground(UiKit.round(UiKit.C_FFFFFF, 12, this));
            iv.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6));
            LinearLayout qbox = new LinearLayout(this);
            qbox.setOrientation(LinearLayout.VERTICAL);
            qbox.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            qbox.addView(iv);
            box.addView(qbox);
        } catch (Throwable ignored) {}
        box.addView(UiKit.iconRow(this, "复制公钥码", "YUEGXPK:账号:公钥，发给对方扫码或粘贴", "复制",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.copy(KeyExchangeActivity.this, "公钥码", payload);
                } }));

        box.addView(UiKit.section(this, "导入对端公钥"));
        box.addView(UiKit.iconRow(this, "粘贴公钥码", "自动 ECDH 协商并派生会话密钥", "导入",
                new View.OnClickListener() { @Override public void onClick(View v) { askImport(me); } }));
        box.addView(UiKit.iconRow(this, "扫一扫", "扫码导入对端公钥码", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(KeyExchangeActivity.this, "扫一扫");
                } }));

        box.addView(UiKit.section(this, "协商状态"));
        LinearLayout st = UiKit.card(this);
        st.setOrientation(LinearLayout.VERTICAL);
        tvStatus = UiKit.text(this, "", 12, UiKit.TEXT_SUB);
        st.addView(tvStatus);
        box.addView(st);

        box.addView(UiKit.iconRow(this, "轮换协商会话密钥", "HKDF 密钥链推进，需双方各轮换一次",
                "轮换", new View.OnClickListener() { @Override public void onClick(View v) {
                    String peer = SecureSession.lastPeer(KeyExchangeActivity.this);
                    if (peer.isEmpty()) { UiKit.toast(KeyExchangeActivity.this, "请先导入对端公钥码"); return; }
                    String fp = SecureSession.rotate(KeyExchangeActivity.this, peer);
                    UiKit.toast(KeyExchangeActivity.this, fp.isEmpty() ? "轮换失败" : "新指纹 " + fp);
                    refresh();
                } }));
        box.addView(UiKit.iconRow(this, "安全与诊断", "加密状态 / 应用锁 / 防重放", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Nav.go(KeyExchangeActivity.this, "安全与诊断");
                } }));

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· RFC 7748 X25519（纯 Rust）→ HKDF-SHA256 → 32 字节会话密钥\n"
              + "· 6 位 SAS 串双方人工比对，一致才说明没有被中间人替换公钥\n"
              + "· 协商出的密钥与「加密通话」共用 SECURE3 认证密文，历史消息照常可读",
                11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 12);
        box.addView(note, nlp);
        refresh();
    }

    private void askImport(final String me) {
        final EditText e = new EditText(this);
        e.setHint("粘贴 YUEGXPK:账号:公钥hex");
        e.setTextColor(UiKit.TEXT); e.setHintTextColor(UiKit.TEXT_MUTED);
        e.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
        e.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 12), UiKit.dp(this, 20), 0);
        l.addView(e);
        new CyberBuilder(this).setTitle("导入对端公钥")
                .setMessage("协商后自动生成会话密钥，无需手工传递密钥。")
                .setView(l)
                .setPositiveButton("协商", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        YuegKeyExchange.Result r = YuegKeyExchange.agree(
                                KeyExchangeActivity.this, me, e.getText().toString().trim());
                        if (!r.valid()) { UiKit.toast(KeyExchangeActivity.this,
                                r.error.isEmpty() ? "协商失败" : r.error); return; }
                        com.yuegchat.app.ui.CyberDialog.show(KeyExchangeActivity.this,
                                com.yuegchat.app.core.Icons.SECURE, "协商成功 · 请核对 SAS",
                                "对端：" + r.peer + "\nSAS 短认证串：" + r.sas
                                        + "\n会话指纹：" + r.fingerprint
                                        + "\n\n请与对方核对 6 位 SAS，一致后即可收发 SECURE3 认证密文。",
                                "知道了", null, null, null);
                        refresh();
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void refresh() {
        String peer = SecureSession.lastPeer(this);
        String fp = peer.isEmpty() ? "未建立" : SecureSession.fingerprint(SecureSession.key(this, peer));
        String h = com.yuegchat.app.core.RustCore.sha256Hex(YuegKeyExchange.publicHex(this));
        tvStatus.setText("· 本机公钥指纹 " + (h.length() >= 12 ? h.substring(0, 12) : "—") + "\n"
                + "· 当前会话 " + (peer.isEmpty() ? "未建立" : peer) + "\n"
                + "· 会话指纹 " + fp + "\n"
                + "· 已建立密钥会话 " + SecureSession.count(this) + " 个");
    }
}
