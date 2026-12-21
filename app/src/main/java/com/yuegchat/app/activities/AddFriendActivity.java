package com.yuegchat.app.activities;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.QRCodeGenerator;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class AddFriendActivity extends BaseActivity {
    private EditText accountInput;
    private LinearLayout mainLayout;

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        ScrollView scrollView = new ScrollView(this);
        LinearLayout linearLayout = new LinearLayout(this);
        this.mainLayout = linearLayout;
        linearLayout.setOrientation(1);
        this.mainLayout.setBackgroundColor(UiKit.C_0A0E17);
        this.mainLayout.setPadding(36, 60, 36, 32);
        this.mainLayout.setGravity(1);
        scrollView.addView(this.mainLayout);
        setContentView(scrollView);
        this.mainLayout.setAlpha(0.0f);
        this.mainLayout.animate().alpha(1.0f).setDuration(500L).start();
        // 返回条：与设置中心一致的中文顶栏
        LinearLayout back = new LinearLayout(this);
        back.setOrientation(0);
        back.setGravity(16);
        back.setPadding(0, 0, 0, UiKit.dp(this, 12));
        TextView bt = new TextView(this);
        bt.setText("‹  返回");
        bt.setTextSize(15.0f);
        bt.setTextColor(UiKit.accent(this));
        bt.setPadding(0, UiKit.dp(this, 8), UiKit.dp(this, 20), UiKit.dp(this, 8));
        bt.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { com.yuegchat.app.ui.UiKit.back(AddFriendActivity.this); }
        });
        UiKit.press(bt);
        back.addView(bt);
        this.mainLayout.addView(back, new LinearLayout.LayoutParams(-1, -2));
        addTitle("添加好友");
        addSpace(20);
        addSectionLabel("🔍 搜索账号");
        EditText makeInput = makeInput("请输入好友账号 (如 ygA1B2C3D4E5F6)");
        this.accountInput = makeInput;
        this.mainLayout.addView(makeInput);
        Button makeGradientBtn = makeGradientBtn("搜索并添加");
        makeGradientBtn.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.AddFriendActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AddFriendActivity.this.m29lambda$onCreate$0$comyuegchatappactivitiesAddFriendActivity(view);
            }
        });
        this.mainLayout.addView(makeGradientBtn, mt(8));
        addDivider();
        addSectionLabel("📱 二维码添加");
        TextView textView = new TextView(this);
        textView.setText("生成我的二维码或扫描对方二维码");
        textView.setTextColor(UiKit.C_66FFFFFF);
        textView.setTextSize(13.0f);
        textView.setGravity(17);
        this.mainLayout.addView(textView, mt(8));
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(17);
        Button makeOutlineBtn = makeOutlineBtn("我的二维码");
        makeOutlineBtn.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.AddFriendActivity$$ExternalSyntheticLambda2
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AddFriendActivity.this.m30lambda$onCreate$1$comyuegchatappactivitiesAddFriendActivity(view);
            }
        });
        linearLayout2.addView(makeOutlineBtn);
        TextView textView2 = new TextView(this);
        textView2.setText("  ");
        linearLayout2.addView(textView2);
        Button makeOutlineBtn2 = makeOutlineBtn("扫描添加");
        makeOutlineBtn2.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.AddFriendActivity$$ExternalSyntheticLambda3
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AddFriendActivity.this.m31lambda$onCreate$2$comyuegchatappactivitiesAddFriendActivity(view);
            }
        });
        linearLayout2.addView(makeOutlineBtn2);
        this.mainLayout.addView(linearLayout2, mt(16));
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-AddFriendActivity, reason: not valid java name */
    public /* synthetic */ void m29lambda$onCreate$0$comyuegchatappactivitiesAddFriendActivity(View view) {
        searchAndAdd();
    }

    /* renamed from: lambda$onCreate$1$com-yuegchat-app-activities-AddFriendActivity, reason: not valid java name */
    public /* synthetic */ void m30lambda$onCreate$1$comyuegchatappactivitiesAddFriendActivity(View view) {
        com.yuegchat.app.core.Router.go(AddFriendActivity.this, com.yuegchat.app.ui.QRCenterActivity.class);
    }

    /* renamed from: lambda$onCreate$2$com-yuegchat-app-activities-AddFriendActivity, reason: not valid java name */
    public /* synthetic */ void m31lambda$onCreate$2$comyuegchatappactivitiesAddFriendActivity(View view) {
        com.yuegchat.app.core.Router.start(AddFriendActivity.this, new Intent(this, (Class<?>) CameraScanActivity.class));
    }

    private void searchAndAdd() {
        final String trim = this.accountInput.getText().toString().trim();
        if (TextUtils.isEmpty(trim)) {
            toast("请输入好友账号");
            return;
        }
        final String accountId = SessionManager.getInstance(this).getAccountId();
        if (trim.equals(accountId)) {
            toast("不能添加自己");
            return;
        }
        final DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
        // 本地版没有用户目录服务：对方账号在本机没记录时自动建占位资料行，
        // 不再拦一句"该账号不存在"（安装级唯一账号后跨设备加好友/扫码邀请才可用）
        databaseHelper.ensureUser(trim, trim);
        Cursor userByAccount = databaseHelper.getUserByAccount(trim);
        final String string = userByAccount.moveToFirst() ? userByAccount.getString(userByAccount.getColumnIndex(DatabaseHelper.COL_USERNAME)) : trim;
        userByAccount.close();
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("添加好友").setMessage("确定添加 " + string + " (" + trim + ") 吗？").setPositiveButton("确认", new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.AddFriendActivity$$ExternalSyntheticLambda0
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                AddFriendActivity.this.m32x537cc4ff(databaseHelper, accountId, trim, string, dialogInterface, i);
            }
        }).setNegativeButton("取消", (DialogInterface.OnClickListener) null).show();
    }

    /* renamed from: lambda$searchAndAdd$3$com-yuegchat-app-activities-AddFriendActivity, reason: not valid java name */
    public /* synthetic */ void m32x537cc4ff(DatabaseHelper databaseHelper, String str, String str2, String str3, DialogInterface dialogInterface, int i) {
        if (databaseHelper.addFriendRequest(str, str2, str3)) {
            toast("添加成功！");
            com.yuegchat.app.ui.UiKit.back(AddFriendActivity.this);
        } else {
            toast("可能已经是好友");
        }
    }

    private void showMyQR() {
        com.yuegchat.app.ui.CyberBuilder builder = new com.yuegchat.app.ui.CyberBuilder(this);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setGravity(17);
        linearLayout.setPadding(40, 30, 40, 30);
        linearLayout.setBackgroundColor(UiKit.C_141A26);
        String accountId = SessionManager.getInstance(this).getAccountId();
        Bitmap generateQRCode = QRCodeGenerator.generateQRCode("YUEGCHAT_ADD:" + accountId, (int) (getResources().getDisplayMetrics().widthPixels * 0.5d));
        ImageView imageView = new ImageView(this);
        com.yuegchat.app.core.BitmapGuard.set(imageView, generateQRCode);
        linearLayout.addView(imageView);
        TextView textView = new TextView(this);
        textView.setText("账号: " + accountId);
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setGravity(17);
        linearLayout.addView(textView, mt(12));
        TextView tip = new TextView(this);
        tip.setText("用对方 YUegChat「扫描添加」扫此码即可\n标准 QR 码 · 纠错等级 H · 支持任意扫码器");
        tip.setTextColor(UiKit.C_868FB8);
        tip.setTextSize(11.0f);
        tip.setGravity(17);
        linearLayout.addView(tip, mt(10));
        builder.setView(linearLayout);
        builder.setPositiveButton("关闭", (DialogInterface.OnClickListener) null);
        builder.setNeutralButton("复制邀请内容", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                UiKit.copy(AddFriendActivity.this, "邀请内容", "YUEGCHAT_ADD:" + accountId);
            }
        });
        builder.show();
    }

    private void addTitle(String str) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextSize(26.0f);
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        this.mainLayout.addView(textView);
    }

    private void addSpace(int i) {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, i));
        this.mainLayout.addView(view);
    }

    private void addSectionLabel(String str) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(UiKit.C_B3FFFFFF);
        textView.setTextSize(14.0f);
        textView.setTypeface(null, 1);
        this.mainLayout.addView(textView, mt(20));
    }

    private void addDivider() {
        View view = new View(this);
        view.setBackgroundColor(UiKit.C_22FFFFFF);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, 1);
        layoutParams.setMargins(0, 20, 0, 8);
        view.setLayoutParams(layoutParams);
        this.mainLayout.addView(view);
    }

    private EditText makeInput(String str) {
        EditText editText = new EditText(this);
        editText.setHint(str);
        editText.setHintTextColor(UiKit.C_44FFFFFF);
        editText.setTextColor(-1);
        editText.setBackground(rndBg());
        editText.setPadding(32, 24, 32, 24);
        editText.setSingleLine(true);
        editText.setTextSize(15.0f);
        editText.setLayoutParams(mt(8));
        return editText;
    }

    private Button makeGradientBtn(String str) {
        Button button = new Button(this);
        button.setText(str);
        button.setTextColor(UiKit.C_0A0E17);
        button.setTextSize(15.0f);
        button.setTypeface(null, 1);
        button.setBackground(grad());
        button.setPadding(0, 28, 0, 28);
        return button;
    }

    private Button makeOutlineBtn(String str) {
        Button button = new Button(this);
        button.setText(str);
        button.setTextColor(UiKit.C_00E5FF);
        button.setTextSize(13.0f);
        button.setBackground(outline());
        button.setPadding(24, 16, 24, 16);
        return button;
    }

    private Drawable rndBg() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(UiKit.C_1E2838);
        gradientDrawable.setCornerRadius(28.0f);
        gradientDrawable.setStroke(1, UiKit.C_3300E5FF);
        return gradientDrawable;
    }

    private Drawable grad() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColors(new int[]{UiKit.C_00E5FF, UiKit.C_7C4DFF});
        gradientDrawable.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        gradientDrawable.setCornerRadius(28.0f);
        return gradientDrawable;
    }

    private Drawable outline() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(0);
        gradientDrawable.setCornerRadius(24.0f);
        gradientDrawable.setStroke(2, UiKit.C_00E5FF);
        return gradientDrawable;
    }

    private LinearLayout.LayoutParams mt(int i) {
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = i;
        return layoutParams;
    }
}
