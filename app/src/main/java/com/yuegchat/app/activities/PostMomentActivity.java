package com.yuegchat.app.activities;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class PostMomentActivity extends BaseActivity {
    private int visibility = 0;

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(UiKit.C_0A0E17);
        linearLayout.setPadding(dp(30), dp(60), dp(30), dp(30));
        linearLayout.setGravity(1);
        setContentView(linearLayout);
        TextView textView = new TextView(this);
        textView.setText("✍️ 发布动态");
        textView.setTextSize(22.0f);
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setTypeface(null, 1);
        textView.setGravity(17);
        linearLayout.addView(textView);
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, dp(20)));
        linearLayout.addView(view);
        final EditText editText = new EditText(this);
        editText.setHint("分享你的想法...");
        editText.setHintTextColor(UiKit.C_44FFFFFF);
        editText.setTextColor(-1);
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(UiKit.C_1E2838);
        gradientDrawable.setCornerRadius(dp(16));
        gradientDrawable.setStroke(1, UiKit.C_3300E5FF);
        editText.setBackground(gradientDrawable);
        editText.setPadding(dp(20), dp(20), dp(20), dp(20));
        editText.setMinLines(4);
        editText.setTextSize(15.0f);
        editText.setGravity(48);
        linearLayout.addView(editText);
        View view2 = new View(this);
        view2.setLayoutParams(new LinearLayout.LayoutParams(1, dp(16)));
        linearLayout.addView(view2);
        TextView textView2 = new TextView(this);
        textView2.setText("谁可以看：");
        textView2.setTextColor(UiKit.C_B3FFFFFF);
        textView2.setTextSize(13.0f);
        linearLayout.addView(textView2);
        final LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        String[] strArr = {"🌍 公开", "👥 好友", "🔒 私密"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView textView3 = new TextView(this);
            textView3.setText(strArr[i]);
            textView3.setTextSize(12.0f);
            textView3.setPadding(dp(14), dp(8), dp(14), dp(8));
            GradientDrawable gradientDrawable2 = new GradientDrawable();
            gradientDrawable2.setCornerRadius(dp(14));
            textView3.setBackground(gradientDrawable2);
            textView3.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.PostMomentActivity$$ExternalSyntheticLambda0
                @Override // android.view.View.OnClickListener
                public final void onClick(View view3) {
                    PostMomentActivity.this.m98lambda$onCreate$0$comyuegchatappactivitiesPostMomentActivity(idx, linearLayout2, view3);
                }
            });
            if (i == 0) {
                gradientDrawable2.setColor(UiKit.C_00E5FF);
                textView3.setTextColor(UiKit.C_0A0E17);
            } else {
                gradientDrawable2.setColor(UiKit.C_1E2838);
                textView3.setTextColor(UiKit.C_B3FFFFFF);
            }
            linearLayout2.addView(textView3);
            if (i < 2) {
                TextView textView4 = new TextView(this);
                textView4.setText("  ");
                linearLayout2.addView(textView4);
            }
        }
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = dp(8);
        linearLayout.addView(linearLayout2, layoutParams);
        View view3 = new View(this);
        view3.setLayoutParams(new LinearLayout.LayoutParams(1, dp(24)));
        linearLayout.addView(view3);
        Button button = new Button(this);
        button.setText("发 布");
        button.setTextColor(UiKit.C_0A0E17);
        button.setTextSize(16.0f);
        button.setTypeface(null, 1);
        GradientDrawable gradientDrawable3 = new GradientDrawable();
        gradientDrawable3.setColors(new int[]{UiKit.C_00E5FF, UiKit.C_7C4DFF});
        gradientDrawable3.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        gradientDrawable3.setCornerRadius(dp(28));
        button.setBackground(gradientDrawable3);
        button.setPadding(0, dp(28), 0, dp(28));
        button.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.PostMomentActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view4) {
                PostMomentActivity.this.m99lambda$onCreate$1$comyuegchatappactivitiesPostMomentActivity(editText, view4);
            }
        });
        linearLayout.addView(button);
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-PostMomentActivity, reason: not valid java name */
    public /* synthetic */ void m98lambda$onCreate$0$comyuegchatappactivitiesPostMomentActivity(int i, LinearLayout linearLayout, View view) {
        this.visibility = i;
        int i2 = 0;
        while (i2 < linearLayout.getChildCount()) {
            if (linearLayout.getChildAt(i2) instanceof TextView) {
                TextView textView = (TextView) linearLayout.getChildAt(i2);
                ((GradientDrawable) textView.getBackground()).setColor(Color.parseColor(i2 == i ? "#00E5FF" : "#1E2838"));
                textView.setTextColor(Color.parseColor(i2 == i ? "#0A0E17" : "#B3FFFFFF"));
            }
            i2++;
        }
    }

    /* renamed from: lambda$onCreate$1$com-yuegchat-app-activities-PostMomentActivity, reason: not valid java name */
    public /* synthetic */ void m99lambda$onCreate$1$comyuegchatappactivitiesPostMomentActivity(EditText editText, View view) {
        String trim = editText.getText().toString().trim();
        if (TextUtils.isEmpty(trim)) {
            Toast.makeText(this, "请输入内容", 0).show();
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("[");
        int i = this.visibility;
        sb.append(i == 0 ? "公开" : i == 1 ? "好友" : "私密");
        sb.append("] ");
        sb.append(trim);
        DatabaseHelper.getInstance(this).insertMoment(SessionManager.getInstance(this).getAccountId(), sb.toString(), System.currentTimeMillis());
        Toast.makeText(this, "发布成功", 0).show();
        com.yuegchat.app.ui.UiKit.back(PostMomentActivity.this);
    }

    private int dp(int i) {
        return (int) (i * getResources().getDisplayMetrics().density);
    }
}
