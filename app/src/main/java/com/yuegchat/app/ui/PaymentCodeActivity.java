package com.yuegchat.app.ui;

import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.QRCodeGenerator;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.utils.WalletStore;

/**
 * 1.0.45 · 付款码（钱包此前只有「收款码」）。
 *
 * 语义（本机记账、无结算后端）：付款码是「本人账号的时效签名身份凭证」，
 * 出示给对方扫；对方在「扫码收款」里粘贴/扫描该码后，可直接向本人发起转账，
 * 到账通知经 YECT1 投递回本机入账。金额由付款方填写，码本身不带金额，
 * 避免「出示一个固定金额码就被扣款」的误解。
 *
 * 码格式复用 YEC1PAY:账号:0.0:付款码:ts:expire:nonce:YEC-MAC，
 * 由 pay 用途域独立派生的 HMAC 签名，10 分钟有效，刷新即换 nonce。
 */
public class PaymentCodeActivity extends BaseActivity {

    private String account = "", code = "";
    private ImageView qrImage;
    private LinearLayout qrBox;
    private TextView caption, contentView, expireView;
    private long expireAt = 0L;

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

        box.addView(UiKit.header(this, "付款码",
                "向对方出示 · 对方扫码后可向本账号转账 · 10 分钟有效",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.back(PaymentCodeActivity.this);
                } }));

        LinearLayout card = UiKit.card(this);
        qrBox = new LinearLayout(this);
        qrBox.setOrientation(LinearLayout.VERTICAL);
        qrBox.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        card.addView(qrBox);
        caption = UiKit.text(this, "", 15, UiKit.TEXT);
        caption.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        caption.setPadding(0, UiKit.dp(this, 12), 0, 0);
        card.addView(caption);
        expireView = UiKit.text(this, "", 11, UiKit.TEXT_SUB);
        expireView.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        card.addView(expireView);
        contentView = UiKit.text(this, "", 10, UiKit.TEXT_MUTED);
        contentView.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        contentView.setTextIsSelectable(true);
        contentView.setPadding(0, UiKit.dp(this, 6), 0, 0);
        card.addView(contentView);
        box.addView(card);

        box.addView(UiKit.primaryButton(this, "刷新付款码", new View.OnClickListener() {
            @Override public void onClick(View v) { generate(); UiKit.toast(PaymentCodeActivity.this, "已刷新"); }
        }));
        box.addView(UiKit.primaryButton(this, "复制付款码内容", new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.copy(PaymentCodeActivity.this, "付款码", code); }
        }));

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 付款码不含金额，只证明「这个账号属于本机」，金额由对方在转账时填写\n"
              + "· 签名密钥由 YEC pay 域独立派生，过期或改账号都会验签失败\n"
              + "· 对方扫码后走转账流程，到账通知投递回本机入账（本机记账，不结算）\n"
              + "· 请勿向陌生人出示；每次刷新都会更换 nonce", 11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 14);
        box.addView(note, nlp);

        generate();
    }

    private void generate() {
        code = WalletStore.payCode3(account, 0, "付款码");
        WalletStore.PayInfo p = WalletStore.parsePayCode(code);
        expireAt = p.expires;
        if (caption != null) caption.setText(ProfileStore.displayName(this, account) + "  (" + account + ")");
        if (expireView != null) expireView.setText("有效期至 "
                + new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                        .format(new java.util.Date(expireAt)));
        if (contentView != null) contentView.setText(code);
        try {
            int size = (int) (getResources().getDisplayMetrics().widthPixels * 0.62);
            Bitmap bmp = QRCodeGenerator.generateQRCode(code, size);
            if (qrImage == null) {
                qrImage = new ImageView(this);
                qrImage.setBackground(UiKit.round(UiKit.C_FFFFFF, 12, this));
                qrImage.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 6),
                        UiKit.dp(this, 6), UiKit.dp(this, 6));
                qrBox.addView(qrImage);
            }
            com.yuegchat.app.core.BitmapGuard.set(qrImage, bmp);
        } catch (Throwable t) {
            if (qrImage != null) com.yuegchat.app.core.BitmapGuard.set(qrImage, null);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (expireAt > 0 && System.currentTimeMillis() > expireAt - 30000L) generate();
    }
}
