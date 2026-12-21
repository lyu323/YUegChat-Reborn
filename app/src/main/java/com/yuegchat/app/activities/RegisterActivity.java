package com.yuegchat.app.activities;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yuegchat.app.activities.RegisterActivity;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.AccountGenerator;
import com.yuegchat.app.utils.ApiClient;
import com.yuegchat.app.utils.CryptoUtils;
import com.yuegchat.app.utils.EmailSender;
import org.json.JSONObject;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class RegisterActivity extends BaseActivity {
    private EditText codeInput;
    private EditText confirmPwdInput;
    private EditText emailInput;
    private EditText passwordInput;
    private String pendingAccountId;
    private Button registerBtn;
    private Button sendCodeBtn;

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(UiKit.C_0A0E17);
        linearLayout.setPadding(40, 80, 40, 32);
        linearLayout.setGravity(1);
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(linearLayout);
        setContentView(scrollView);
        TextView textView = new TextView(this);
        textView.setText("注册账号");
        textView.setTextSize(28.0f);
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        linearLayout.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText("邮箱验证后将生成专属账号");
        textView2.setTextSize(13.0f);
        textView2.setTextColor(UiKit.C_B3FFFFFF);
        textView2.setGravity(17);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = 30;
        linearLayout.addView(textView2, layoutParams);
        this.emailInput = makeInput("请输入邮箱地址");
        this.codeInput = makeInput("请输入邮箱验证码");
        EditText makeInput = makeInput("请设置登录密码 (6-20位)");
        this.passwordInput = makeInput;
        makeInput.setInputType(129);
        EditText makeInput2 = makeInput("请确认密码");
        this.confirmPwdInput = makeInput2;
        makeInput2.setInputType(129);
        Button button = new Button(this);
        this.sendCodeBtn = button;
        button.setText("发送验证码");
        this.sendCodeBtn.setTextColor(UiKit.C_00E5FF);
        this.sendCodeBtn.setBackgroundColor(0);
        this.sendCodeBtn.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.RegisterActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                RegisterActivity.this.m106lambda$onCreate$0$comyuegchatappactivitiesRegisterActivity(view);
            }
        });
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-2, -2);
        layoutParams2.bottomMargin = 12;
        this.sendCodeBtn.setLayoutParams(layoutParams2);
        Button button2 = new Button(this);
        this.registerBtn = button2;
        button2.setText("注 册");
        this.registerBtn.setTextColor(UiKit.C_0A0E17);
        this.registerBtn.setTextSize(16.0f);
        this.registerBtn.setTypeface(null, 1);
        this.registerBtn.setBackground(makeGradient());
        this.registerBtn.setPadding(0, 32, 0, 32);
        this.registerBtn.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.RegisterActivity$$ExternalSyntheticLambda2
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                RegisterActivity.this.m107lambda$onCreate$1$comyuegchatappactivitiesRegisterActivity(view);
            }
        });
        linearLayout.addView(this.emailInput);
        linearLayout.addView(this.sendCodeBtn);
        linearLayout.addView(this.codeInput);
        linearLayout.addView(this.passwordInput);
        linearLayout.addView(this.confirmPwdInput);
        LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(-1, -2);
        layoutParams3.topMargin = 20;
        layoutParams3.bottomMargin = 16;
        linearLayout.addView(this.registerBtn, layoutParams3);
        TextView textView3 = new TextView(this);
        textView3.setText("已有账号？去登录");
        textView3.setTextColor(UiKit.C_7C4DFF);
        textView3.setTextSize(14.0f);
        textView3.setGravity(17);
        textView3.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.RegisterActivity$$ExternalSyntheticLambda3
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                RegisterActivity.this.m108lambda$onCreate$2$comyuegchatappactivitiesRegisterActivity(view);
            }
        });
        linearLayout.addView(textView3);
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-RegisterActivity, reason: not valid java name */
    public /* synthetic */ void m106lambda$onCreate$0$comyuegchatappactivitiesRegisterActivity(View view) {
        sendCode();
    }

    /* renamed from: lambda$onCreate$1$com-yuegchat-app-activities-RegisterActivity, reason: not valid java name */
    public /* synthetic */ void m107lambda$onCreate$1$comyuegchatappactivitiesRegisterActivity(View view) {
        doRegister();
    }

    /* renamed from: lambda$onCreate$2$com-yuegchat-app-activities-RegisterActivity, reason: not valid java name */
    public /* synthetic */ void m108lambda$onCreate$2$comyuegchatappactivitiesRegisterActivity(View view) {
        com.yuegchat.app.core.Router.start(RegisterActivity.this, new Intent(this, (Class<?>) LoginActivity.class));
        com.yuegchat.app.ui.UiKit.back(RegisterActivity.this);
    }

    private void sendCode() {
        String trim = this.emailInput.getText().toString().trim();
        if (TextUtils.isEmpty(trim)) {
            Toast.makeText(this, "请输入邮箱", 0).show();
            return;
        }
        if (DatabaseHelper.getInstance(this).emailExists(trim)) {
            Toast.makeText(this, "该邮箱已被注册", 0).show();
            return;
        }
        String generateVerificationCode = CryptoUtils.generateVerificationCode();
        DatabaseHelper.getInstance(this).saveVerifyCode(trim, generateVerificationCode);
        this.sendCodeBtn.setEnabled(false);
        this.sendCodeBtn.setText("发送中...");
        EmailSender.sendVerificationCode(trim, generateVerificationCode, new AnonymousClass1());
    }

    /* renamed from: com.yuegchat.app.activities.RegisterActivity$1, reason: invalid class name */
    class AnonymousClass1 implements EmailSender.EmailCallback {
        AnonymousClass1() {
        }

        @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
        public void onSuccess() {
            RegisterActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.RegisterActivity$1$$ExternalSyntheticLambda1
                @Override // java.lang.Runnable
                public final void run() {
                    RegisterActivity.AnonymousClass1.this.m110xbdd34079();
                }
            });
        }

        /* renamed from: lambda$onSuccess$0$com-yuegchat-app-activities-RegisterActivity$1, reason: not valid java name */
        public /* synthetic */ void m110xbdd34079() {
            Toast.makeText(RegisterActivity.this, "验证码已发送到邮箱", 0).show();
            RegisterActivity.this.sendCodeBtn.setEnabled(true);
            RegisterActivity.this.sendCodeBtn.setText("重新发送");
        }

        @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
        public void onError(String str) {
            RegisterActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.RegisterActivity$1$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    RegisterActivity.AnonymousClass1.this.m109lambda$onError$1$comyuegchatappactivitiesRegisterActivity$1();
                }
            });
        }

        /* renamed from: lambda$onError$1$com-yuegchat-app-activities-RegisterActivity$1, reason: not valid java name */
        public /* synthetic */ void m109lambda$onError$1$comyuegchatappactivitiesRegisterActivity$1() {
            Toast.makeText(RegisterActivity.this, ApiClient.ERR_CONNECT, 1).show();
            RegisterActivity.this.sendCodeBtn.setEnabled(true);
            RegisterActivity.this.sendCodeBtn.setText("发送验证码");
        }
    }

    private void doRegister() {
        String trim = this.emailInput.getText().toString().trim();
        String trim2 = this.codeInput.getText().toString().trim();
        String trim3 = this.passwordInput.getText().toString().trim();
        String trim4 = this.confirmPwdInput.getText().toString().trim();
        if (TextUtils.isEmpty(trim) || TextUtils.isEmpty(trim2) || TextUtils.isEmpty(trim3)) {
            Toast.makeText(this, "请填写所有信息", 0).show();
            return;
        }
        if (trim3.length() < 6 || trim3.length() > 20) {
            Toast.makeText(this, "密码长度需6-20位", 0).show();
            return;
        }
        if (!trim3.equals(trim4)) {
            Toast.makeText(this, "两次密码不一致", 0).show();
            return;
        }
        DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
        if (!databaseHelper.verifyCode(trim, trim2)) {
            Toast.makeText(this, "验证码错误或已过期", 0).show();
            return;
        }
        if (databaseHelper.emailExists(trim)) {
            Toast.makeText(this, "该邮箱已被注册", 0).show();
            return;
        }
        this.pendingAccountId = AccountGenerator.generateNextAccountId(this);
        // 本机唯一账号已由 App 启动时建好资料行，这里幂等补齐即可
        databaseHelper.ensureUser(this.pendingAccountId, "YUegChat 用户");
        this.registerBtn.setEnabled(false);
        this.registerBtn.setText("同步服务器...");
        ApiClient.register(trim, trim2, trim3, new ApiClient.Callback() { // from class: com.yuegchat.app.activities.RegisterActivity$$ExternalSyntheticLambda4
            @Override // com.yuegchat.app.utils.ApiClient.Callback
            public final void onResult(boolean z, JSONObject jSONObject) {
                RegisterActivity.this.m103lambda$doRegister$4$comyuegchatappactivitiesRegisterActivity(z, jSONObject);
            }
        });
        EmailSender.sendNotification(trim, "🎉 欢迎加入 YUegChat", "<div style=\"background:#0A0E17;border-radius:16px;padding:30px;text-align:center;font-family:Arial;\"><h1 style=\"color:#00E5FF;\">YUegChat</h1><p style=\"color:#B3FFFFFF;font-size:16px;\">恭喜注册成功！</p><div style=\"background:#141A26;border-radius:12px;padding:20px;margin:20px 0;\"><p style=\"color:#66FFFFFF;\">您的专属账号：</p><p style=\"font-size:28px;color:#00E5FF;font-weight:bold;\">" + this.pendingAccountId + "</p></div><p style=\"color:#44FFFFFF;font-size:12px;\">请妥善保管您的账号和密码</p></div>", new EmailSender.EmailCallback() { // from class: com.yuegchat.app.activities.RegisterActivity.2
            @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
            public void onError(String str) {
            }

            @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
            public void onSuccess() {
            }
        });
        runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.RegisterActivity$$ExternalSyntheticLambda5
            @Override // java.lang.Runnable
            public final void run() {
                RegisterActivity.this.m105lambda$doRegister$6$comyuegchatappactivitiesRegisterActivity();
            }
        });
    }

    /* renamed from: lambda$doRegister$4$com-yuegchat-app-activities-RegisterActivity, reason: not valid java name */
    public /* synthetic */ void m103lambda$doRegister$4$comyuegchatappactivitiesRegisterActivity(final boolean z, JSONObject jSONObject) {
        runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.RegisterActivity$$ExternalSyntheticLambda6
            @Override // java.lang.Runnable
            public final void run() {
                RegisterActivity.this.m102lambda$doRegister$3$comyuegchatappactivitiesRegisterActivity(z);
            }
        });
    }

    /* renamed from: lambda$doRegister$3$com-yuegchat-app-activities-RegisterActivity, reason: not valid java name */
    public /* synthetic */ void m102lambda$doRegister$3$comyuegchatappactivitiesRegisterActivity(boolean z) {
        this.registerBtn.setEnabled(true);
        this.registerBtn.setText("注 册");
        if (z) {
            Toast.makeText(this, "已同步到云端", 0).show();
        }
    }

    /* renamed from: lambda$doRegister$6$com-yuegchat-app-activities-RegisterActivity, reason: not valid java name */
    public /* synthetic */ void m105lambda$doRegister$6$comyuegchatappactivitiesRegisterActivity() {
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("注册成功 🎉").setMessage("您的专属账号是：\n\n" + this.pendingAccountId + "\n\n请务必记住您的账号，可用于登录。").setCancelable(false).setPositiveButton("去登录", new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.RegisterActivity$$ExternalSyntheticLambda0
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                RegisterActivity.this.m104lambda$doRegister$5$comyuegchatappactivitiesRegisterActivity(dialogInterface, i);
            }
        }).show();
    }

    /* renamed from: lambda$doRegister$5$com-yuegchat-app-activities-RegisterActivity, reason: not valid java name */
    public /* synthetic */ void m104lambda$doRegister$5$comyuegchatappactivitiesRegisterActivity(DialogInterface dialogInterface, int i) {
        com.yuegchat.app.core.Router.start(RegisterActivity.this, new Intent(this, (Class<?>) LoginActivity.class));
        com.yuegchat.app.ui.UiKit.back(RegisterActivity.this);
    }

    private EditText makeInput(String str) {
        EditText editText = new EditText(this);
        editText.setHint(str);
        editText.setHintTextColor(UiKit.C_44FFFFFF);
        editText.setTextColor(-1);
        editText.setBackground(makeBg());
        editText.setPadding(32, 28, 32, 28);
        editText.setSingleLine(true);
        editText.setTextSize(15.0f);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = 12;
        editText.setLayoutParams(layoutParams);
        return editText;
    }

    private Drawable makeBg() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(UiKit.C_1E2838);
        gradientDrawable.setCornerRadius(32.0f);
        gradientDrawable.setStroke(1, UiKit.C_3300E5FF);
        return gradientDrawable;
    }

    private Drawable makeGradient() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColors(new int[]{UiKit.C_00E5FF, UiKit.C_7C4DFF});
        gradientDrawable.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        gradientDrawable.setCornerRadius(32.0f);
        return gradientDrawable;
    }
}
