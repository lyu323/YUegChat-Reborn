package com.yuegchat.app.activities;

import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class ProfileActivity extends BaseActivity {
    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        String str;
        String str2;
        super.onCreate(bundle);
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
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ProfileActivity$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ProfileActivity.this.m100lambda$onCreate$0$comyuegchatappactivitiesProfileActivity(view);
            }
        });
        linearLayout2.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText("个人资料");
        textView2.setTextColor(-1);
        textView2.setTextSize(18.0f);
        textView2.setTypeface(null, 1);
        linearLayout2.addView(textView2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout.addView(linearLayout2);
        ScrollView scrollView = new ScrollView(this);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        linearLayout3.setPadding(20, 40, 20, 20);
        linearLayout3.setGravity(1);
        scrollView.addView(linearLayout3);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, -1));
        String accountId = SessionManager.getInstance(this).getAccountId();
        Cursor userByAccount = DatabaseHelper.getInstance(this).getUserByAccount(accountId);
        linearLayout3.addView(makeAvatar(100));
        String str3 = "";
        if (userByAccount.moveToFirst()) {
            str = userByAccount.getString(userByAccount.getColumnIndex(DatabaseHelper.COL_USERNAME));
            String string = userByAccount.getString(userByAccount.getColumnIndex(DatabaseHelper.COL_SIGNATURE));
            str2 = string;
            str3 = userByAccount.getString(userByAccount.getColumnIndex("email"));
        } else {
            str = accountId;
            str2 = "";
        }
        userByAccount.close();
        addLabel(linearLayout3, "用户名字", str);
        addLabel(linearLayout3, "账号ID", accountId);
        addLabel(linearLayout3, "邮箱", str3);
        if (str2.isEmpty()) {
            str2 = "未设置";
        }
        addLabel(linearLayout3, "个性签名", str2);
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-ProfileActivity, reason: not valid java name */
    public /* synthetic */ void m100lambda$onCreate$0$comyuegchatappactivitiesProfileActivity(View view) {
        com.yuegchat.app.ui.UiKit.back(ProfileActivity.this);
    }

    private void addLabel(LinearLayout linearLayout, String str, String str2) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setTextSize(12.0f);
        textView.setTypeface(null, 1);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = 16;
        linearLayout.addView(textView, layoutParams);
        TextView textView2 = new TextView(this);
        textView2.setText(str2);
        textView2.setTextColor(-1);
        textView2.setTextSize(15.0f);
        textView2.setPadding(0, 4, 0, 0);
        linearLayout.addView(textView2);
    }

    private View makeAvatar(int i) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setLayoutParams(new LinearLayout.LayoutParams(i, i));
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColors(new int[]{UiKit.C_00E5FF, UiKit.C_7C4DFF});
        gradientDrawable.setShape(1);
        linearLayout.setBackground(gradientDrawable);
        linearLayout.setGravity(17);
        TextView textView = new TextView(this);
        textView.setText("👤");
        textView.setTextSize(i * 0.35f);
        textView.setGravity(17);
        linearLayout.addView(textView);
        return linearLayout;
    }
}
