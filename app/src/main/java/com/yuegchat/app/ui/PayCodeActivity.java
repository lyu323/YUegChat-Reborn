package com.yuegchat.app.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.QRCodeGenerator;
import com.yuegchat.app.utils.WalletStore;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.core.BaseActivity;

/** 收付款：独立生成离线收款信息码，不再错误跳到二维码中心。 */
public class PayCodeActivity extends BaseActivity {

    private LinearLayout qrBox;
    private TextView caption, contentView;
    private String account = "";
    private ImageView qrImage;
    private String lastCode = "";
    private final com.yuegchat.app.arch.mvvm.PayCodeViewModel vm =
            new com.yuegchat.app.arch.mvvm.PayCodeViewModel();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        account = SessionManager.getInstance(this).getAccountId();
        // 1.0.33：收付款页改用 MVVM，View 只观察状态，生成逻辑收敛到 ViewModel
        com.yuegchat.app.arch.ArchRegistry.get().bind(this, vm);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        box.setPadding(p, UiKit.dp(this, 24), p, UiKit.dp(this, 40));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);

        box.addView(UiKit.header(this, "收付款",
                "YEC1PAY 域分离签名收款码 · 10 分钟有效 · 不联网、不结算",
                new View.OnClickListener() { @Override public void onClick(View v) { UiKit.back(PayCodeActivity.this); } }));

        box.addView(UiKit.iconRow(this, "生成收款码", "填写金额与备注，生成标准 QR 码", "生成",
                new View.OnClickListener() { @Override public void onClick(View v) { ask(); } }));
        box.addView(UiKit.iconRow(this, "二维码中心", "加好友码 / 登录码 / 自定义码", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.go(PayCodeActivity.this, QRCenterActivity.class);
                } }));

        box.addView(UiKit.section(this, "收款码"));
        LinearLayout card = UiKit.card(this);
        qrBox = new LinearLayout(this);
        qrBox.setOrientation(LinearLayout.VERTICAL);
        qrBox.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        card.addView(qrBox);
        caption = UiKit.text(this, "", 14, UiKit.TEXT);
        caption.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        caption.setPadding(0, UiKit.dp(this, 12), 0, 0);
        card.addView(caption);
        contentView = UiKit.text(this, "", 11, UiKit.TEXT_MUTED);
        contentView.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        contentView.setTextIsSelectable(true);
        contentView.setPadding(0, UiKit.dp(this, 6), 0, 0);
        card.addView(contentView);
        box.addView(card);

        TextView copy = UiKit.primaryButton(this, "复制收款码内容", new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.copy(PayCodeActivity.this, "收款码", vm.currentCode()); }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = UiKit.dp(this, 10);
        box.addView(copy, clp);

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 收款码为 YEC1PAY:账号:金额:备注:时间戳:过期:nonce:YEC-MAC\n"
              + "· 签名密钥由 YEC 用途域 pay 独立派生，与消息/保管库/VoIP 密钥隔离\n"
              + "· 10 分钟有效，过期或改金额都会验签失败；YUEGPAY2 / YUEGPAY 旧码仍兼容\n"
              + "· 本地版没有支付与结算后端，不会产生真实资金往来\n"
              + "· 想跨设备传递文本请用「联网服务」或「近场通信」", 11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 14);
        box.addView(note, nlp);

        // 观察三个状态：码内容变化才重建图片，标题/内容仅 setText，避免整块重绘闪一下
        vm.code.observe(this, new com.yuegchat.app.arch.mvvm.LiveState.Observer<String>() {
            @Override public void onChanged(String value) { renderCode(value); }
        });
        vm.caption.observe(this, new com.yuegchat.app.arch.mvvm.LiveState.Observer<String>() {
            @Override public void onChanged(String value) { if (caption != null) caption.setText(value); }
        });
    }

    private void ask() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 12), UiKit.dp(this, 20), 0);
        final EditText amount = new EditText(this);
        amount.setHint("金额（仅作文本）");
        amount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setTextColor(UiKit.TEXT); amount.setHintTextColor(UiKit.TEXT_MUTED);
        l.addView(amount);
        final EditText note = new EditText(this);
        note.setHint("备注（可选）");
        note.setTextColor(UiKit.TEXT); note.setHintTextColor(UiKit.TEXT_MUTED);
        l.addView(note);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("生成收款码").setView(l)
                .setPositiveButton("生成", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String a = amount.getText().toString().trim();
                        String n = note.getText().toString().trim().replaceAll("[:\\n]", " ");
                        vm.generate(a.isEmpty() ? "0" : a, n.isEmpty() ? "收款" : n);
                        UiKit.toast(PayCodeActivity.this, "已生成（不结算）");
                    }
                }).setNegativeButton("取消", null).show();
    }

    /** 复用 ImageView，只在新码内容到来时换 bitmap；不再 removeAllViews 整块重建 */
    private void renderCode(String code) {
        if (code == null) code = "";
        lastCode = code;
        if (contentView != null) contentView.setText(code);
        try {
            int size = (int) (getResources().getDisplayMetrics().widthPixels * 0.62);
            Bitmap bmp = QRCodeGenerator.generateQRCode(code, size);
            if (qrImage == null) {
                qrImage = new ImageView(this);
                qrImage.setBackground(UiKit.round(UiKit.C_FFFFFF, 12, this));
                qrImage.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6));
                qrBox.addView(qrImage);
            }
            com.yuegchat.app.core.BitmapGuard.set(qrImage, bmp);
        } catch (Throwable t) {
            if (qrBox != null) {
                qrBox.removeAllViews(); qrImage = null;
                qrBox.addView(UiKit.text(this, "生成失败：" + t, 12, UiKit.DANGER));
            }
        }
    }

}
