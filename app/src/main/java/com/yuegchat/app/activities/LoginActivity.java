package com.yuegchat.app.activities;

import android.content.Intent;
import android.database.Cursor;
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
import androidx.core.view.GravityCompat;
import com.yuegchat.app.activities.LoginActivity;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.ApiClient;
import com.yuegchat.app.utils.CryptoUtils;
import com.yuegchat.app.utils.EmailSender;
import com.yuegchat.app.utils.SessionManager;
import org.json.JSONObject;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class LoginActivity extends BaseActivity {
    private EditText accountInput;
    private EditText codeInput;
    private TextView codeModeTab;
    private int currentMode = 0;
    private EditText emailInput;
    private TextView emailModeTab;
    private Button loginBtn;
    private TextView loginModeTab;
    private LinearLayout mainLayout;
    private EditText passwordInput;
    private Button sendCodeBtn;

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        LinearLayout linearLayout = new LinearLayout(this);
        this.mainLayout = linearLayout;
        linearLayout.setOrientation(1);
        this.mainLayout.setBackgroundColor(UiKit.C_0A0E17);
        this.mainLayout.setPadding(40, 80, 40, 32);
        this.mainLayout.setGravity(1);
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(this.mainLayout);
        setContentView(scrollView);
        buildUI();
    }

    private void buildUI() {
        TextView textView = new TextView(this);
        textView.setText("YUegChat");
        textView.setTextSize(32.0f);
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        this.mainLayout.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText("登录你的账号");
        textView2.setTextSize(14.0f);
        textView2.setTextColor(UiKit.C_B3FFFFFF);
        textView2.setGravity(17);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = 36;
        this.mainLayout.addView(textView2, layoutParams);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(17);
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-1, -2);
        layoutParams2.bottomMargin = 24;
        this.mainLayout.addView(linearLayout, layoutParams2);
        this.loginModeTab = makeTab("账号登录", 0, linearLayout);
        this.emailModeTab = makeTab("邮箱登录", 1, linearLayout);
        this.codeModeTab = makeTab("验证码登录", 2, linearLayout);
        updateTabs();
        this.accountInput = makeInput("请输入账号 (teg开头)");
        this.emailInput = makeInput("请输入邮箱地址");
        EditText makeInput = makeInput("请输入密码");
        this.passwordInput = makeInput;
        makeInput.setInputType(129);
        this.codeInput = makeInput("请输入验证码");
        Button button = new Button(this);
        this.sendCodeBtn = button;
        button.setText("发送验证码");
        this.sendCodeBtn.setTextColor(UiKit.C_00E5FF);
        this.sendCodeBtn.setBackgroundColor(0);
        this.sendCodeBtn.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.LoginActivity$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                LoginActivity.this.m82lambda$buildUI$0$comyuegchatappactivitiesLoginActivity(view);
            }
        });
        this.mainLayout.addView(this.accountInput);
        this.mainLayout.addView(this.passwordInput);
        this.mainLayout.addView(this.emailInput);
        this.mainLayout.addView(this.codeInput);
        this.mainLayout.addView(this.sendCodeBtn);
        updateInputs();
        TextView textView3 = new TextView(this);
        textView3.setText("忘记密码？");
        textView3.setTextColor(UiKit.C_00E5FF);
        textView3.setTextSize(13.0f);
        textView3.setGravity(GravityCompat.END);
        textView3.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.LoginActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                LoginActivity.this.m83lambda$buildUI$1$comyuegchatappactivitiesLoginActivity(view);
            }
        });
        LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(-1, -2);
        layoutParams3.bottomMargin = 20;
        this.mainLayout.addView(textView3, layoutParams3);
        Button button2 = new Button(this);
        this.loginBtn = button2;
        button2.setText("登 录");
        this.loginBtn.setTextColor(UiKit.C_0A0E17);
        this.loginBtn.setTextSize(16.0f);
        this.loginBtn.setTypeface(null, 1);
        this.loginBtn.setBackground(makeGradient());
        this.loginBtn.setPadding(0, 32, 0, 32);
        this.loginBtn.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.LoginActivity$$ExternalSyntheticLambda2
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                LoginActivity.this.m84lambda$buildUI$2$comyuegchatappactivitiesLoginActivity(view);
            }
        });
        LinearLayout.LayoutParams layoutParams4 = new LinearLayout.LayoutParams(-1, -2);
        layoutParams4.bottomMargin = 20;
        this.mainLayout.addView(this.loginBtn, layoutParams4);
        TextView textView4 = new TextView(this);
        textView4.setText("还没有账号？去注册");
        textView4.setTextColor(UiKit.C_7C4DFF);
        textView4.setTextSize(14.0f);
        textView4.setGravity(17);
        textView4.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.LoginActivity$$ExternalSyntheticLambda3
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                LoginActivity.this.m85lambda$buildUI$3$comyuegchatappactivitiesLoginActivity(view);
            }
        });
        this.mainLayout.addView(textView4);
    }

    /* renamed from: lambda$buildUI$0$com-yuegchat-app-activities-LoginActivity, reason: not valid java name */
    public /* synthetic */ void m82lambda$buildUI$0$comyuegchatappactivitiesLoginActivity(View view) {
        sendCode();
    }

    /* renamed from: lambda$buildUI$1$com-yuegchat-app-activities-LoginActivity, reason: not valid java name */
    public /* synthetic */ void m83lambda$buildUI$1$comyuegchatappactivitiesLoginActivity(View view) {
        com.yuegchat.app.core.Router.start(LoginActivity.this, new Intent(this, (Class<?>) ForgotPasswordActivity.class));
    }

    /* renamed from: lambda$buildUI$2$com-yuegchat-app-activities-LoginActivity, reason: not valid java name */
    public /* synthetic */ void m84lambda$buildUI$2$comyuegchatappactivitiesLoginActivity(View view) {
        doLogin();
    }

    /* renamed from: lambda$buildUI$3$com-yuegchat-app-activities-LoginActivity, reason: not valid java name */
    public /* synthetic */ void m85lambda$buildUI$3$comyuegchatappactivitiesLoginActivity(View view) {
        com.yuegchat.app.core.Router.start(LoginActivity.this, new Intent(this, (Class<?>) RegisterActivity.class));
    }

    private TextView makeTab(String str, final int i, LinearLayout linearLayout) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextSize(13.0f);
        textView.setPadding(16, 8, 16, 8);
        textView.setGravity(17);
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.LoginActivity$$ExternalSyntheticLambda4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                LoginActivity.this.m86lambda$makeTab$4$comyuegchatappactivitiesLoginActivity(i, view);
            }
        });
        linearLayout.addView(textView);
        return textView;
    }

    /* renamed from: lambda$makeTab$4$com-yuegchat-app-activities-LoginActivity, reason: not valid java name */
    public /* synthetic */ void m86lambda$makeTab$4$comyuegchatappactivitiesLoginActivity(int i, View view) {
        this.currentMode = i;
        updateTabs();
        updateInputs();
    }

    private void updateTabs() {
        int i = 0;
        TextView[] textViewArr = {this.loginModeTab, this.emailModeTab, this.codeModeTab};
        while (i < 3) {
            textViewArr[i].setTextColor(Color.parseColor(i == this.currentMode ? "#00E5FF" : "#66FFFFFF"));
            i++;
        }
    }

    private void updateInputs() {
        this.accountInput.setVisibility(this.currentMode == 0 ? 0 : 8);
        this.passwordInput.setVisibility(this.currentMode == 2 ? 8 : 0);
        this.emailInput.setVisibility(this.currentMode >= 1 ? 0 : 8);
        this.codeInput.setVisibility(this.currentMode == 2 ? 0 : 8);
        this.sendCodeBtn.setVisibility(this.currentMode != 2 ? 8 : 0);
    }

    private void sendCode() {
        String trim = this.emailInput.getText().toString().trim();
        if (TextUtils.isEmpty(trim)) {
            Toast.makeText(this, "请输入邮箱", 0).show();
            return;
        }
        String generateVerificationCode = CryptoUtils.generateVerificationCode();
        DatabaseHelper.getInstance(this).saveVerifyCode(trim, generateVerificationCode);
        this.sendCodeBtn.setEnabled(false);
        this.sendCodeBtn.setText("发送中...");
        EmailSender.sendVerificationCode(trim, generateVerificationCode, new AnonymousClass1());
    }

    /* renamed from: com.yuegchat.app.activities.LoginActivity$1, reason: invalid class name */
    class AnonymousClass1 implements EmailSender.EmailCallback {
        AnonymousClass1() {
        }

        @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
        public void onSuccess() {
            LoginActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.LoginActivity$1$$ExternalSyntheticLambda1
                @Override // java.lang.Runnable
                public final void run() {
                    LoginActivity.AnonymousClass1.this.m90lambda$onSuccess$0$comyuegchatappactivitiesLoginActivity$1();
                }
            });
        }

        /* renamed from: lambda$onSuccess$0$com-yuegchat-app-activities-LoginActivity$1, reason: not valid java name */
        public /* synthetic */ void m90lambda$onSuccess$0$comyuegchatappactivitiesLoginActivity$1() {
            Toast.makeText(LoginActivity.this, "验证码已发送", 0).show();
            LoginActivity.this.sendCodeBtn.setEnabled(true);
            LoginActivity.this.sendCodeBtn.setText("重新发送");
        }

        @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
        public void onError(String str) {
            LoginActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.LoginActivity$1$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    LoginActivity.AnonymousClass1.this.m89lambda$onError$1$comyuegchatappactivitiesLoginActivity$1();
                }
            });
        }

        /* renamed from: lambda$onError$1$com-yuegchat-app-activities-LoginActivity$1, reason: not valid java name */
        public /* synthetic */ void m89lambda$onError$1$comyuegchatappactivitiesLoginActivity$1() {
            Toast.makeText(LoginActivity.this, ApiClient.ERR_CONNECT, 1).show();
            LoginActivity.this.sendCodeBtn.setEnabled(true);
            LoginActivity.this.sendCodeBtn.setText("发送验证码");
        }
    }

    private void doLogin() {
        DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
        SessionManager sessionManager = SessionManager.getInstance(this);
        int i = this.currentMode;
        if (i == 0) {
            String trim = this.accountInput.getText().toString().trim();
            String trim2 = this.passwordInput.getText().toString().trim();
            if (TextUtils.isEmpty(trim) || TextUtils.isEmpty(trim2)) {
                Toast.makeText(this, "请填写完整信息", 0).show();
                return;
            } else {
                handlePasswordLogin(databaseHelper.getUserByAccount(trim), trim2, sessionManager);
                return;
            }
        }
        if (i == 1) {
            String trim3 = this.emailInput.getText().toString().trim();
            String trim4 = this.passwordInput.getText().toString().trim();
            if (TextUtils.isEmpty(trim3) || TextUtils.isEmpty(trim4)) {
                Toast.makeText(this, "请填写完整信息", 0).show();
                return;
            } else {
                handlePasswordLogin(databaseHelper.getUserByEmail(trim3), trim4, sessionManager);
                return;
            }
        }
        String trim5 = this.emailInput.getText().toString().trim();
        String trim6 = this.codeInput.getText().toString().trim();
        if (TextUtils.isEmpty(trim5) || TextUtils.isEmpty(trim6)) {
            Toast.makeText(this, "请填写完整信息", 0).show();
        } else if (!databaseHelper.verifyCode(trim5, trim6)) {
            Toast.makeText(this, "验证码错误或已过期", 0).show();
        } else {
            handleCodeLogin(databaseHelper.getUserByEmail(trim5), sessionManager);
        }
    }

    private void handlePasswordLogin(Cursor cursor, String str, SessionManager sessionManager) {
        if (cursor.moveToFirst()) {
            if (CryptoUtils.sha256(str).equals(cursor.getString(cursor.getColumnIndex(DatabaseHelper.COL_PASSWORD_HASH)))) {
                loginSuccess(cursor, sessionManager);
                cursor.close();
                return;
            } else {
                cursor.close();
                tryServerLogin(str, sessionManager);
                return;
            }
        }
        cursor.close();
        tryServerLogin(str, sessionManager);
    }

    private void tryServerLogin(final String str, final SessionManager sessionManager) {
        String trim = this.accountInput.getText().toString().trim();
        String trim2 = this.emailInput.getText().toString().trim();
        String trim3 = this.codeInput.getText().toString().trim();
        this.loginBtn.setEnabled(false);
        this.loginBtn.setText("连接服务器...");
        int i = this.currentMode;
        ApiClient.login(i == 0 ? "account" : i == 1 ? "email" : DatabaseHelper.COL_VERIFY_CODE, trim, trim2, str, trim3, new ApiClient.Callback() { // from class: com.yuegchat.app.activities.LoginActivity$$ExternalSyntheticLambda5
            @Override // com.yuegchat.app.utils.ApiClient.Callback
            public final void onResult(boolean z, JSONObject jSONObject) {
                LoginActivity.this.m88xc692e5e5(str, sessionManager, z, jSONObject);
            }
        });
    }

    /* renamed from: lambda$tryServerLogin$6$com-yuegchat-app-activities-LoginActivity, reason: not valid java name */
    public /* synthetic */ void m88xc692e5e5(final String str, final SessionManager sessionManager, final boolean z, final JSONObject jSONObject) {
        runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.LoginActivity$$ExternalSyntheticLambda6
            @Override // java.lang.Runnable
            public final void run() {
                LoginActivity.this.m87xe1517724(z, jSONObject, str, sessionManager);
            }
        });
    }

    /* renamed from: lambda$tryServerLogin$5$com-yuegchat-app-activities-LoginActivity, reason: not valid java name */
    public /* synthetic */ void m87xe1517724(boolean z, JSONObject jSONObject, String str, SessionManager sessionManager) {
        this.loginBtn.setEnabled(true);
        this.loginBtn.setText("登 录");
        try {
            if (z && jSONObject != null) {
                String optString = jSONObject.optString(DatabaseHelper.COL_ACCOUNT_ID);
                String optString2 = jSONObject.optString("email");
                String optString3 = jSONObject.optString(DatabaseHelper.COL_USERNAME);
                jSONObject.optString(DatabaseHelper.COL_SIGNATURE, "");
                String sha256 = CryptoUtils.sha256(str);
                if (TextUtils.isEmpty(optString)) {
                    Toast.makeText(this, ApiClient.ERR_CONNECT, 1).show();
                    return;
                }
                DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
                if (!databaseHelper.accountExists(optString)) {
                    databaseHelper.insertUser(optString, optString2, optString3, sha256);
                } else {
                    databaseHelper.updatePassword(optString, sha256);
                }
                sessionManager.createLoginSession(optString, optString2, optString3, sha256);
                CryptoUtils.setMasterKey(CryptoUtils.sha256(optString + sha256));
                Toast.makeText(this, "登录成功", 0).show();
                Intent intent = new Intent(this, (Class<?>) HomeActivity.class);
                intent.setFlags(268468224);
                if (com.yuegchat.app.core.Router.start(LoginActivity.this, intent)) finish();
                return;
            }
            Toast.makeText(this, ApiClient.ERR_CONNECT, 1).show();
        } catch (Exception unused) {
            Toast.makeText(this, ApiClient.ERR_CONNECT, 1).show();
        }
    }

    private void handleCodeLogin(Cursor cursor, SessionManager sessionManager) {
        if (cursor.moveToFirst()) {
            loginSuccess(cursor, sessionManager);
        } else {
            Toast.makeText(this, "邮箱未注册", 0).show();
        }
        cursor.close();
    }

    private void loginSuccess(Cursor cursor, SessionManager sessionManager) {
        String string = cursor.getString(cursor.getColumnIndex(DatabaseHelper.COL_ACCOUNT_ID));
        String string2 = cursor.getString(cursor.getColumnIndex("email"));
        String string3 = cursor.getString(cursor.getColumnIndex(DatabaseHelper.COL_USERNAME));
        String string4 = cursor.getString(cursor.getColumnIndex(DatabaseHelper.COL_PASSWORD_HASH));
        sessionManager.createLoginSession(string, string2, string3, string4);
        CryptoUtils.setMasterKey(CryptoUtils.sha256(string + string4));
        Toast.makeText(this, "登录成功", 0).show();
        Intent intent = new Intent(this, (Class<?>) HomeActivity.class);
        intent.setFlags(268468224);
        if (com.yuegchat.app.core.Router.start(LoginActivity.this, intent)) finish();
    }

    private EditText makeInput(String str) {
        EditText editText = new EditText(this);
        editText.setHint(str);
        editText.setHintTextColor(UiKit.C_44FFFFFF);
        editText.setTextColor(-1);
        editText.setBackground(makeInputBg());
        editText.setPadding(32, 28, 32, 28);
        editText.setSingleLine(true);
        editText.setTextSize(15.0f);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = 12;
        editText.setLayoutParams(layoutParams);
        return editText;
    }

    private Drawable makeInputBg() {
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
