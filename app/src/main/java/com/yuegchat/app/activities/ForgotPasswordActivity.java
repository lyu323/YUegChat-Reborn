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
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.ApiClient;
import com.yuegchat.app.utils.CryptoUtils;
import com.yuegchat.app.utils.EmailSender;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class ForgotPasswordActivity extends BaseActivity {
    private EditText codeInput;
    private EditText emailInput;
    private EditText newPwdInput;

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
        textView.setText("找回密码");
        textView.setTextSize(28.0f);
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        linearLayout.addView(textView);
        this.emailInput = makeInput("请输入注册邮箱");
        this.codeInput = makeInput("请输入验证码");
        this.newPwdInput = makeInput("请输入新密码 (6-20位)");
        Button button = new Button(this);
        button.setText("发送验证码");
        button.setTextColor(UiKit.C_00E5FF);
        button.setBackgroundColor(0);
        button.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ForgotPasswordActivity$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ForgotPasswordActivity.this.m54x5d38c5d6(view);
            }
        });
        linearLayout.addView(this.emailInput);
        linearLayout.addView(button);
        linearLayout.addView(this.codeInput);
        linearLayout.addView(this.newPwdInput);
        Button button2 = new Button(this);
        button2.setText("重置密码");
        button2.setTextColor(UiKit.C_0A0E17);
        button2.setTextSize(16.0f);
        button2.setTypeface(null, 1);
        button2.setBackground(makeGradient());
        button2.setPadding(0, 32, 0, 32);
        button2.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ForgotPasswordActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ForgotPasswordActivity.this.m55x8b116035(view);
            }
        });
        linearLayout.addView(button2, new LinearLayout.LayoutParams(-1, -2));
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-ForgotPasswordActivity, reason: not valid java name */
    public /* synthetic */ void m54x5d38c5d6(View view) {
        sendCode();
    }

    /* renamed from: lambda$onCreate$1$com-yuegchat-app-activities-ForgotPasswordActivity, reason: not valid java name */
    public /* synthetic */ void m55x8b116035(View view) {
        resetPassword();
    }

    private void sendCode() {
        String trim = this.emailInput.getText().toString().trim();
        if (TextUtils.isEmpty(trim)) {
            Toast.makeText(this, "请输入邮箱", 0).show();
            return;
        }
        DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
        if (!databaseHelper.emailExists(trim)) {
            Toast.makeText(this, "该邮箱未注册", 0).show();
            return;
        }
        String generateVerificationCode = CryptoUtils.generateVerificationCode();
        databaseHelper.saveVerifyCode(trim, generateVerificationCode);
        EmailSender.sendVerificationCode(trim, generateVerificationCode, new EmailSender.EmailCallback() { // from class: com.yuegchat.app.activities.ForgotPasswordActivity.1
            @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
            public void onSuccess() {
                Toast.makeText(ForgotPasswordActivity.this, "验证码已发送", 0).show();
            }

            @Override // com.yuegchat.app.utils.EmailSender.EmailCallback
            public void onError(String str) {
                Toast.makeText(ForgotPasswordActivity.this, ApiClient.ERR_CONNECT, 1).show();
            }
        });
    }

    private void resetPassword() {
        String trim = this.emailInput.getText().toString().trim();
        String trim2 = this.codeInput.getText().toString().trim();
        String trim3 = this.newPwdInput.getText().toString().trim();
        if (TextUtils.isEmpty(trim) || TextUtils.isEmpty(trim2) || TextUtils.isEmpty(trim3)) {
            Toast.makeText(this, "请填写完整信息", 0).show();
            return;
        }
        if (trim3.length() < 6) {
            Toast.makeText(this, "密码至少6位", 0).show();
            return;
        }
        DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
        if (!databaseHelper.verifyCode(trim, trim2)) {
            Toast.makeText(this, "验证码错误", 0).show();
            return;
        }
        Cursor userByEmail = databaseHelper.getUserByEmail(trim);
        if (userByEmail.moveToFirst()) {
            databaseHelper.updatePassword(userByEmail.getString(userByEmail.getColumnIndex(DatabaseHelper.COL_ACCOUNT_ID)), CryptoUtils.sha256(trim3));
            userByEmail.close();
            Toast.makeText(this, "密码重置成功，请登录", 0).show();
            com.yuegchat.app.core.Router.start(ForgotPasswordActivity.this, new Intent(this, (Class<?>) LoginActivity.class));
            com.yuegchat.app.ui.UiKit.back(ForgotPasswordActivity.this);
            return;
        }
        userByEmail.close();
        Toast.makeText(this, "用户不存在", 0).show();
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
