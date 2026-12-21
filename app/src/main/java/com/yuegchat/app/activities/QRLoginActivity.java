package com.yuegchat.app.activities;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yuegchat.app.utils.QRCodeGenerator;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class QRLoginActivity extends BaseActivity {
    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(UiKit.C_0A0E17);
        linearLayout.setPadding(40, 80, 40, 32);
        linearLayout.setGravity(1);
        setContentView(linearLayout);
        TextView back = new TextView(this);
        back.setText("‹  返回");
        back.setTextSize(15.0f);
        back.setTextColor(UiKit.accent(this));
        back.setPadding(0, UiKit.dp(this, 8), UiKit.dp(this, 20), UiKit.dp(this, 8));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { com.yuegchat.app.ui.UiKit.back(QRLoginActivity.this); }
        });
        UiKit.press(back);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        linearLayout.addView(back, blp);
        TextView textView = new TextView(this);
        textView.setText("扫码登录");
        textView.setTextSize(24.0f);
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        linearLayout.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText("标准 QR 码 · 纠错等级 H · 可用任意扫码器识别");
        textView2.setTextColor(UiKit.C_66FFFFFF);
        textView2.setTextSize(13.0f);
        textView2.setGravity(17);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = 30;
        linearLayout.addView(textView2, layoutParams);
        String accountId = SessionManager.getInstance(this).getAccountId();
        Bitmap generateQRCode = QRCodeGenerator.generateQRCode("YUEGCHAT:" + accountId + ":" + System.currentTimeMillis(), (int) (getResources().getDisplayMetrics().widthPixels * 0.7d));
        ImageView imageView = new ImageView(this);
        com.yuegchat.app.core.BitmapGuard.set(imageView, generateQRCode);
        linearLayout.addView(imageView);
        TextView textView3 = new TextView(this);
        textView3.setText("账号: " + accountId);
        textView3.setTextColor(UiKit.C_B3FFFFFF);
        textView3.setTextSize(13.0f);
        textView3.setGravity(17);
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-1, -2);
        layoutParams2.topMargin = 16;
        linearLayout.addView(textView3, layoutParams2);
        Button button = new Button(this);
        button.setText("扫描其他设备二维码");
        button.setTextColor(UiKit.C_00E5FF);
        button.setBackgroundColor(0);
        button.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.QRLoginActivity$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                QRLoginActivity.this.m101lambda$onCreate$0$comyuegchatappactivitiesQRLoginActivity(view);
            }
        });
        linearLayout.addView(button);
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-QRLoginActivity, reason: not valid java name */
    public /* synthetic */ void m101lambda$onCreate$0$comyuegchatappactivitiesQRLoginActivity(View view) {
        com.yuegchat.app.core.Router.start(QRLoginActivity.this, new Intent(this, (Class<?>) CameraScanActivity.class));
    }
}
