package com.yuegchat.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.activities.ScanQRActivity;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.QRCodeGenerator;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.core.BaseActivity;

/** 分享邀请：生成可被「扫一扫」直接识别的 yuegchat://add 邀请码。 */
public class InviteActivity extends BaseActivity {

    private String account, link;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        account = SessionManager.getInstance(this).getAccountId();
        link = "yuegchat://add?account=" + account;

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        box.setPadding(p, UiKit.dp(this, 24), p, UiKit.dp(this, 40));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);

        box.addView(UiKit.header(this, "分享邀请",
                "对方用「扫一扫」即可添加我为好友",
                new View.OnClickListener() { @Override public void onClick(View v) { UiKit.back(InviteActivity.this); } }));

        LinearLayout card = UiKit.card(this);
        card.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 20), UiKit.dp(this, 16), UiKit.dp(this, 18));
        LinearLayout qr = new LinearLayout(this);
        qr.setOrientation(LinearLayout.VERTICAL);
        qr.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        try {
            int size = (int) (getResources().getDisplayMetrics().widthPixels * 0.62);
            Bitmap bmp = QRCodeGenerator.generateQRCode(link, size);
            ImageView iv = new ImageView(this);
            com.yuegchat.app.core.BitmapGuard.set(iv, bmp);
            iv.setBackground(UiKit.round(UiKit.C_FFFFFF, 12, this));
            iv.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6));
            qr.addView(iv);
        } catch (Throwable t) {
            qr.addView(UiKit.text(this, "二维码生成失败", 12, UiKit.DANGER));
        }
        card.addView(qr);
        TextView name = UiKit.text(this, ProfileStore.displayName(this, account) + "  (" + account + ")",
                15, UiKit.TEXT);
        name.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        name.setPadding(0, UiKit.dp(this, 12), 0, 0);
        card.addView(name);
        TextView content = UiKit.text(this, link, 11, UiKit.TEXT_MUTED);
        content.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        content.setTextIsSelectable(true);
        content.setPadding(0, UiKit.dp(this, 6), 0, 0);
        card.addView(content);
        box.addView(card);

        box.addView(UiKit.iconRow(this, "复制邀请链接", "粘贴给对方，或填入「手动输入扫描结果」", "复制",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.copy(InviteActivity.this, "邀请链接", link);
                } }));
        box.addView(UiKit.iconRow(this, "系统分享", "通过其他 App 发送邀请文本", "分享",
                new View.OnClickListener() { @Override public void onClick(View v) { share(); } }));
        box.addView(UiKit.iconRow(this, "扫一扫（扫别人）", "打开内置相机扫码", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Router.start(InviteActivity.this,
                            new Intent(InviteActivity.this,
                                    com.yuegchat.app.activities.CameraScanActivity.class));
                } }));

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 邀请码是标准 QR，内容为 yuegchat://add?account=" + account + "\n"
              + "· 对方本机需要有该账号记录才能添加成功（本地免注册版）\n"
              + "· 远程后端已关闭：链接不含公网地址，只在双方本机之间有效",
                11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 14);
        box.addView(note, nlp);
    }

    private void share() {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, "加入 YUegChat！我的邀请链接：" + link
                    + "\n（本地版，用「扫一扫」或手动输入识别）");
            com.yuegchat.app.core.Router.start(InviteActivity.this, Intent.createChooser(i, "分享邀请"));
        } catch (Throwable t) { UiKit.toast(this, "分享失败"); }
    }

}
