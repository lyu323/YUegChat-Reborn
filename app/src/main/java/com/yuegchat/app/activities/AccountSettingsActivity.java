package com.yuegchat.app.activities;

import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yuegchat.app.activities.AccountSettingsActivity;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.ApiClient;
import com.yuegchat.app.utils.CryptoUtils;
import com.yuegchat.app.utils.EmailSender;
import com.yuegchat.app.utils.SessionManager;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class AccountSettingsActivity extends BaseActivity {
    private String currentAccount;
    private LinearLayout list;

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        this.currentAccount = SessionManager.getInstance(this).getAccountId();
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(UiKit.C_0A0E17);
        setContentView(linearLayout);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setPadding(20, 40, 20, 12);
        linearLayout2.setBackgroundColor(UiKit.C_141A26);
        linearLayout2.setGravity(16);
        TextView textView = new TextView(this);
        textView.setText("← 返回");
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda7
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AccountSettingsActivity.this.m12x80ebcff6(view);
            }
        });
        linearLayout2.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText("⚙️ 账号安全");
        textView2.setTextColor(-1);
        textView2.setTextSize(18.0f);
        textView2.setTypeface(null, 1);
        linearLayout2.addView(textView2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout.addView(linearLayout2);
        ScrollView scrollView = new ScrollView(this);
        LinearLayout linearLayout3 = new LinearLayout(this);
        this.list = linearLayout3;
        linearLayout3.setOrientation(1);
        this.list.setPadding(20, 24, 20, 24);
        scrollView.addView(this.list);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, -1));
        TextView textView3 = new TextView(this);
        textView3.setText("当前账号: " + this.currentAccount);
        textView3.setTextColor(UiKit.C_00E5FF);
        textView3.setTextSize(15.0f);
        textView3.setPadding(16, 12, 16, 12);
        textView3.setTypeface(null, 1);
        this.list.addView(textView3);
        Cursor userByAccount = DatabaseHelper.getInstance(this).getUserByAccount(this.currentAccount);
        final String string = userByAccount.moveToFirst() ? userByAccount.getString(userByAccount.getColumnIndex("email")) : "";
        userByAccount.close();
        TextView textView4 = new TextView(this);
        textView4.setText("绑定邮箱: " + string);
        textView4.setTextColor(UiKit.C_B3FFFFFF);
        textView4.setTextSize(13.0f);
        textView4.setPadding(16, 4, 16, 8);
        this.list.addView(textView4);
        addSpace(16);
        addItem("📧 更换绑定邮箱", new View.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda2
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AccountSettingsActivity.this.m13xe268177(string, view);
            }
        });
        addItem("🔑 修改密码", new View.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda8
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AccountSettingsActivity.this.m14x9b6132f8(view);
            }
        });
        addItem("🔒 隐私设置", new View.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda9
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AccountSettingsActivity.this.m15x289be479(view);
            }
        });
        addItem("🔐 异常登录检测", new View.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda10
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AccountSettingsActivity.this.m16xb5d695fa(view);
            }
        });
        addItem("🗑️ 注销账号", new View.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda11
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AccountSettingsActivity.this.m17x4311477b(view);
            }
        });
        addItem("🚪 退出登录", new View.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda12
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AccountSettingsActivity.this.m18xd04bf8fc(view);
            }
        });
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m12x80ebcff6(View view) {
        com.yuegchat.app.ui.UiKit.back(AccountSettingsActivity.this);
    }

    /* renamed from: lambda$onCreate$1$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m13xe268177(String str, View view) {
        showChangeEmail(str);
    }

    /* renamed from: lambda$onCreate$2$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m14x9b6132f8(View view) {
        showChangePassword();
    }

    /* renamed from: lambda$onCreate$3$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m15x289be479(View view) {
        showPrivacySettings();
    }

    /* renamed from: lambda$onCreate$4$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m16xb5d695fa(View view) {
        showSecurityCheck();
    }

    /* renamed from: lambda$onCreate$5$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m17x4311477b(View view) {
        showDeleteAccount();
    }

    /* renamed from: lambda$onCreate$6$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m18xd04bf8fc(View view) {
        logout();
    }

    private void showChangeEmail(final String str) {
        com.yuegchat.app.ui.CyberBuilder builder = new com.yuegchat.app.ui.CyberBuilder(this);
        builder.setTitle("更换绑定邮箱");
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(40, 20, 40, 10);
        TextView textView = new TextView(this);
        textView.setText("当前邮箱: " + str);
        textView.setTextColor(UiKit.C_66FFFFFF);
        textView.setTextSize(12.0f);
        linearLayout.addView(textView);
        final EditText editText = new EditText(this);
        editText.setHint("新邮箱地址");
        final EditText editText2 = new EditText(this);
        editText2.setHint("验证码");
        linearLayout.addView(editText);
        linearLayout.addView(editText2);
        builder.setView(linearLayout);
        builder.setPositiveButton("发送验证码", (DialogInterface.OnClickListener) null);
        builder.setNeutralButton("确认更换", new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda6
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                AccountSettingsActivity.this.m19xb18876b7(editText, editText2, str, dialogInterface, i);
            }
        });
        builder.setNegativeButton("取消", (DialogInterface.OnClickListener) null);
        com.yuegchat.app.ui.CyberBuilder.CyberAlert create = builder.create();
        create.show();
        create.getButton(-1).setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                AccountSettingsActivity.this.m20x3ec32838(editText, view);
            }
        });
    }

    /* renamed from: lambda$showChangeEmail$7$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m19xb18876b7(EditText editText, EditText editText2, String str, DialogInterface dialogInterface, int i) {
        String trim = editText.getText().toString().trim();
        String trim2 = editText2.getText().toString().trim();
        if (TextUtils.isEmpty(trim) || TextUtils.isEmpty(trim2)) {
            Toast.makeText(this, "请填写完整", 0).show();
            return;
        }
        DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
        if (databaseHelper.emailExists(trim)) {
            Toast.makeText(this, "该邮箱已被其他账号绑定", 0).show();
            return;
        }
        if (!databaseHelper.verifyCode(trim, trim2)) {
            Toast.makeText(this, "验证码错误或过期", 0).show();
            return;
        }
        SQLiteDatabase writableDatabase = databaseHelper.getWritableDatabase();
        ContentValues contentValues = new ContentValues();
        contentValues.put("email", trim);
        writableDatabase.update(DatabaseHelper.TABLE_USERS, contentValues, "account_id=?", new String[]{this.currentAccount});
        SessionManager.getInstance(this).updateEmail(trim);
        Toast.makeText(this, "邮箱更换成功！", 0).show();
        EmailSender.sendNotification(str, "🔔 邮箱已更换", "<div style=\"background:#0A0E17;border-radius:16px;padding:20px;font-family:Arial;\"><h3 style=\"color:#FF5252;\">⚠️ 安全通知</h3><p style=\"color:#B3FFFFFF;\">您的YUegChat账号 " + this.currentAccount + " 的绑定邮箱已更换为 " + trim + "</p><p style=\"color:#66FFFFFF;font-size:12px;\">如非本人操作，请立即联系支持</p></div>", new EmailSender.EmailCallback() { // from class: com.yuegchat.app.activities.AccountSettingsActivity.1
            @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
            public void onError(String str2) {
            }

            @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
            public void onSuccess() {
            }
        });
        com.yuegchat.app.ui.UiKit.back(AccountSettingsActivity.this);
    }

    /* renamed from: lambda$showChangeEmail$8$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m20x3ec32838(EditText editText, View view) {
        String trim = editText.getText().toString().trim();
        if (TextUtils.isEmpty(trim)) {
            Toast.makeText(this, "请输入新邮箱", 0).show();
            return;
        }
        String generateVerificationCode = CryptoUtils.generateVerificationCode();
        DatabaseHelper.getInstance(this).saveVerifyCode(trim, generateVerificationCode);
        EmailSender.sendVerificationCode(trim, generateVerificationCode, new AnonymousClass2());
    }

    /* renamed from: com.yuegchat.app.activities.AccountSettingsActivity$2, reason: invalid class name */
    class AnonymousClass2 implements EmailSender.EmailCallback {
        AnonymousClass2() {
        }

        /* renamed from: lambda$onSuccess$0$com-yuegchat-app-activities-AccountSettingsActivity$2, reason: not valid java name */
        public /* synthetic */ void m26x25ff5693() {
            Toast.makeText(AccountSettingsActivity.this, "验证码已发送", 0).show();
        }

        @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
        public void onSuccess() {
            AccountSettingsActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$2$$ExternalSyntheticLambda1
                @Override // java.lang.Runnable
                public final void run() {
                    AccountSettingsActivity.AnonymousClass2.this.m26x25ff5693();
                }
            });
        }

        /* renamed from: lambda$onError$1$com-yuegchat-app-activities-AccountSettingsActivity$2, reason: not valid java name */
        public /* synthetic */ void m25xcf6cbbd9() {
            Toast.makeText(AccountSettingsActivity.this, ApiClient.ERR_CONNECT, 1).show();
        }

        @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
        public void onError(String str) {
            AccountSettingsActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$2$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    AccountSettingsActivity.AnonymousClass2.this.m25xcf6cbbd9();
                }
            });
        }
    }

    private void showPrivacySettings() {
        final SharedPreferences sharedPreferences = getSharedPreferences("privacy_" + this.currentAccount, 0);
        boolean z = sharedPreferences.getBoolean("show_email", false);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(40), dp(20), dp(40), dp(10));
        TextView textView = new TextView(this);
        textView.setText("隐私设置");
        textView.setTextColor(-1);
        textView.setTextSize(16.0f);
        textView.setTypeface(null, 1);
        linearLayout.addView(textView);
        addSpaceView(linearLayout, 16);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        TextView textView2 = new TextView(this);
        textView2.setText("允许好友查看邮箱");
        textView2.setTextColor(UiKit.C_B3FFFFFF);
        textView2.setTextSize(14.0f);
        linearLayout2.addView(textView2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        Switch r1 = new Switch(this);
        r1.setChecked(z);
        // 主题色开关：替换系统默认灰
        try {
            int ac = com.yuegchat.app.core.RustCore.accent();
            r1.setThumbTintList(android.content.res.ColorStateList.valueOf(ac));
            r1.setTrackTintList(android.content.res.ColorStateList.valueOf(0x6600E5FF));
        } catch (Throwable ignored) {}
        r1.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda3
            @Override // android.widget.CompoundButton.OnCheckedChangeListener
            public final void onCheckedChanged(CompoundButton compoundButton, boolean z2) {
                AccountSettingsActivity.this.m23xcc250778(sharedPreferences, compoundButton, z2);
            }
        });
        linearLayout2.addView(r1);
        linearLayout.addView(linearLayout2);
        addSpaceView(linearLayout, 8);
        TextView textView3 = new TextView(this);
        textView3.setText("开启后，好友可在查看您的资料时看到您的绑定邮箱。");
        textView3.setTextColor(UiKit.C_44FFFFFF);
        textView3.setTextSize(11.0f);
        linearLayout.addView(textView3);
        com.yuegchat.app.ui.CyberDialog.custom(this,
                com.yuegchat.app.core.Icons.SHIELD, "隐私设置", linearLayout,
                "关闭", null, null, null);
    }

    /* renamed from: lambda$showPrivacySettings$9$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m23xcc250778(SharedPreferences sharedPreferences, CompoundButton compoundButton, boolean z) {
        sharedPreferences.edit().putBoolean("show_email", z).apply();
        Toast.makeText(this, z ? "已开启好友查看邮箱" : "已关闭好友查看邮箱", 0).show();
    }

    private void showSecurityCheck() {
        com.yuegchat.app.ui.CyberDialog.show(this,
                com.yuegchat.app.core.Icons.SHIELD, "异常登录检测",
                "YUegChat 会监控以下异常行为：\n\n• 异地IP登录\n• 新设备首次登录\n• 短时间内多次密码错误\n\n检测到异常时将发送邮件到您的绑定邮箱。\n当前绑定邮箱: " + SessionManager.getInstance(this).getEmail(),
                "知道了", null, "测试发送安全邮件", new Runnable() {
                    @Override public void run() { m24x3872e367(null, 0); }
                });
    }

    /* renamed from: lambda$showSecurityCheck$10$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m24x3872e367(DialogInterface dialogInterface, int i) {
        EmailSender.sendNotification(SessionManager.getInstance(this).getEmail(), "🔐 YUegChat 安全提醒", "<div style=\"background:#0A0E17;border-radius:16px;padding:30px;font-family:Arial;text-align:center;\"><h2 style=\"color:#00E5FF;\">YUegChat 安全中心</h2><div style=\"background:#141A26;border-radius:12px;padding:20px;margin:16px 0;\"><p style=\"color:#FF5252;font-size:18px;\">⚠️ 检测到异常登录</p><p style=\"color:#B3FFFFFF;\">账号: " + this.currentAccount + "</p><p style=\"color:#66FFFFFF;font-size:12px;\">登录时间: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date()) + "</p><p style=\"color:#66FFFFFF;font-size:12px;\">登录设备: 新设备</p></div><p style=\"color:#44FFFFFF;font-size:11px;\">如非本人操作，请立即修改密码</p></div>", new AnonymousClass3());
    }

    /* renamed from: com.yuegchat.app.activities.AccountSettingsActivity$3, reason: invalid class name */
    class AnonymousClass3 implements EmailSender.EmailCallback {
        AnonymousClass3() {
        }

        /* renamed from: lambda$onSuccess$0$com-yuegchat-app-activities-AccountSettingsActivity$3, reason: not valid java name */
        public /* synthetic */ void m28x25ff5694() {
            Toast.makeText(AccountSettingsActivity.this, "安全邮件已发送", 0).show();
        }

        @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
        public void onSuccess() {
            AccountSettingsActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$3$$ExternalSyntheticLambda1
                @Override // java.lang.Runnable
                public final void run() {
                    AccountSettingsActivity.AnonymousClass3.this.m28x25ff5694();
                }
            });
        }

        /* renamed from: lambda$onError$1$com-yuegchat-app-activities-AccountSettingsActivity$3, reason: not valid java name */
        public /* synthetic */ void m27xcf6cbbda() {
            Toast.makeText(AccountSettingsActivity.this, ApiClient.ERR_CONNECT, 1).show();
        }

        @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
        public void onError(String str) {
            AccountSettingsActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$3$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    AccountSettingsActivity.AnonymousClass3.this.m27xcf6cbbda();
                }
            });
        }
    }

    private void showChangePassword() {
        com.yuegchat.app.ui.CyberBuilder builder = new com.yuegchat.app.ui.CyberBuilder(this);
        builder.setTitle("修改密码");
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(40, 20, 40, 10);
        final EditText editText = new EditText(this);
        editText.setHint("旧密码");
        final EditText editText2 = new EditText(this);
        editText2.setHint("新密码(6-20位)");
        linearLayout.addView(editText);
        linearLayout.addView(editText2);
        builder.setView(linearLayout);
        builder.setPositiveButton("确认", new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda5
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                AccountSettingsActivity.this.m21x8f2b3251(editText, editText2, dialogInterface, i);
            }
        });
        builder.setNegativeButton("取消", (DialogInterface.OnClickListener) null);
        builder.show();
    }

    /* renamed from: lambda$showChangePassword$11$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m21x8f2b3251(EditText editText, EditText editText2, DialogInterface dialogInterface, int i) {
        String trim = editText.getText().toString().trim();
        String trim2 = editText2.getText().toString().trim();
        if (TextUtils.isEmpty(trim) || TextUtils.isEmpty(trim2)) {
            Toast.makeText(this, "请填写完整", 0).show();
            return;
        }
        if (trim2.length() < 6) {
            Toast.makeText(this, "密码至少6位", 0).show();
            return;
        }
        DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
        Cursor userByAccount = databaseHelper.getUserByAccount(this.currentAccount);
        if (userByAccount.moveToFirst()) {
            if (!CryptoUtils.sha256(trim).equals(userByAccount.getString(userByAccount.getColumnIndex(DatabaseHelper.COL_PASSWORD_HASH)))) {
                Toast.makeText(this, "旧密码错误", 0).show();
                userByAccount.close();
                return;
            } else {
                databaseHelper.updatePassword(this.currentAccount, CryptoUtils.sha256(trim2));
                SessionManager.getInstance(this).updatePasswordHash(CryptoUtils.sha256(trim2));
                Toast.makeText(this, "密码修改成功", 0).show();
            }
        }
        userByAccount.close();
    }

    private void showDeleteAccount() {
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("🗑️ 注销账号").setMessage("确认注销账号吗？\n\n⚠️ 注销后：\n• 账号将永久删除\n• 所有数据将清除\n• 建议先导出数据备份\n\n此操作不可撤销！").setPositiveButton("确认注销", new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.AccountSettingsActivity$$ExternalSyntheticLambda0
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                AccountSettingsActivity.this.m22x54ab78cf(dialogInterface, i);
            }
        }).setNegativeButton("取消", (DialogInterface.OnClickListener) null).show();
    }

    /* renamed from: lambda$showDeleteAccount$12$com-yuegchat-app-activities-AccountSettingsActivity, reason: not valid java name */
    public /* synthetic */ void m22x54ab78cf(DialogInterface dialogInterface, int i) {
        String email = SessionManager.getInstance(this).getEmail();
        DatabaseHelper.getInstance(this).deleteUser(this.currentAccount);
        if (!email.isEmpty()) {
            EmailSender.sendNotification(email, "账号已注销", "<div style=\"background:#0A0E17;border-radius:16px;padding:30px;font-family:Arial;text-align:center;\"><h2 style=\"color:#FF5252;\">账号已注销</h2><p style=\"color:#B3FFFFFF;\">您的账号 " + this.currentAccount + " 已成功注销</p><p style=\"color:#66FFFFFF;\">所有数据已清除，感谢使用 YUegChat</p></div>", new EmailSender.EmailCallback() { // from class: com.yuegchat.app.activities.AccountSettingsActivity.4
                @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
                public void onError(String str) {
                }

                @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
                public void onSuccess() {
                }
            });
        }
        Toast.makeText(this, "账号已注销", 0).show();
        com.yuegchat.app.core.Nav.logout(AccountSettingsActivity.this, LoginActivity.class);
    }

    private void logout() {
        com.yuegchat.app.core.Nav.logout(AccountSettingsActivity.this, LoginActivity.class);
    }

    private void addItem(String str, View.OnClickListener onClickListener) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(-1);
        textView.setTextSize(15.0f);
        textView.setPadding(24, 22, 24, 22);
        textView.setBackgroundColor(UiKit.C_1C2333);
        textView.setOnClickListener(onClickListener);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.setMargins(0, 6, 0, 6);
        this.list.addView(textView, layoutParams);
    }

    private void addSpace(int i) {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, i));
        this.list.addView(view);
    }

    private void addSpaceView(LinearLayout linearLayout, int i) {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, i));
        linearLayout.addView(view);
    }

    private int dp(int i) {
        return (int) (i * getResources().getDisplayMetrics().density);
    }
}
