package com.yuegchat.app.activities;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.SessionManager;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class MomentsActivity extends BaseActivity {
    private String currentAccount;
    private LinearLayout list;
    private int filterMode = 4;
    private String[] filterLabels = {"近一周", "一月", "半年", "一年", "永久"};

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
        linearLayout2.setPadding(dp(16), dp(36), dp(16), dp(10));
        linearLayout2.setBackgroundColor(UiKit.C_141A26);
        linearLayout2.setGravity(16);
        TextView textView = new TextView(this);
        textView.setText("←");
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setTextSize(20.0f);
        textView.setPadding(0, 0, dp(12), 0);
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.MomentsActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MomentsActivity.this.m91lambda$onCreate$0$comyuegchatappactivitiesMomentsActivity(view);
            }
        });
        linearLayout2.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText("📋 动态");
        textView2.setTextColor(-1);
        textView2.setTextSize(17.0f);
        textView2.setTypeface(null, 1);
        linearLayout2.addView(textView2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView3 = new TextView(this);
        textView3.setText("发布");
        textView3.setTextColor(UiKit.C_00E5FF);
        textView3.setTextSize(14.0f);
        textView3.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.MomentsActivity$$ExternalSyntheticLambda2
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MomentsActivity.this.m92lambda$onCreate$1$comyuegchatappactivitiesMomentsActivity(view);
            }
        });
        linearLayout2.addView(textView3);
        linearLayout.addView(linearLayout2);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(0);
        linearLayout3.setBackgroundColor(UiKit.C_141A26);
        linearLayout3.setPadding(dp(8), dp(6), dp(8), dp(8));
        for (int i = 0; i < this.filterLabels.length; i++) {
            final int idx = i;
            TextView textView4 = new TextView(this);
            textView4.setText(this.filterLabels[i]);
            textView4.setTextSize(12.0f);
            textView4.setPadding(dp(12), dp(6), dp(12), dp(6));
            GradientDrawable gradientDrawable = new GradientDrawable();
            gradientDrawable.setCornerRadius(dp(14));
            textView4.setBackground(gradientDrawable);
            textView4.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.MomentsActivity$$ExternalSyntheticLambda3
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MomentsActivity.this.m93lambda$onCreate$2$comyuegchatappactivitiesMomentsActivity(idx, view);
                }
            });
            linearLayout3.addView(textView4);
        }
        linearLayout.addView(linearLayout3);
        LinearLayout linearLayout4 = new LinearLayout(this);
        this.list = linearLayout4;
        linearLayout4.setOrientation(1);
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(this.list);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, -1));
        refresh();
        // 1.0.35：版本号驱动 + 帧预算合帧，替代 onResume 全量重绘
        yecAuto(com.yuegchat.app.yec.YecStore.TOPIC, new Runnable() { @Override public void run() { refresh(); } });
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-MomentsActivity, reason: not valid java name */
    public /* synthetic */ void m91lambda$onCreate$0$comyuegchatappactivitiesMomentsActivity(View view) {
        com.yuegchat.app.ui.UiKit.back(MomentsActivity.this);
    }

    /* renamed from: lambda$onCreate$1$com-yuegchat-app-activities-MomentsActivity, reason: not valid java name */
    public /* synthetic */ void m92lambda$onCreate$1$comyuegchatappactivitiesMomentsActivity(View view) {
        com.yuegchat.app.core.Router.start(MomentsActivity.this, new Intent(this, (Class<?>) PostMomentActivity.class));
    }

    /* renamed from: lambda$onCreate$2$com-yuegchat-app-activities-MomentsActivity, reason: not valid java name */
    public /* synthetic */ void m93lambda$onCreate$2$comyuegchatappactivitiesMomentsActivity(int i, View view) {
        this.filterMode = i;
        refresh();
    }

    @Override // androidx.fragment.app.FragmentActivity, android.app.Activity
    protected void onResume() {
        super.onResume();
    }

    private void refresh() {
        this.list.removeAllViews();
        LinearLayout linearLayout = (LinearLayout) ((LinearLayout) this.list.getParent().getParent()).getChildAt(2);
        boolean z = false;
        int i = 0;
        while (i < linearLayout.getChildCount()) {
            TextView textView = (TextView) linearLayout.getChildAt(i);
            ((GradientDrawable) textView.getBackground()).setColor(Color.parseColor(i == this.filterMode ? "#00E5FF" : "#1E2838"));
            textView.setTextColor(Color.parseColor(i == this.filterMode ? "#0A0E17" : "#B3FFFFFF"));
            i++;
        }
        long cutoffTime = getCutoffTime();
        Cursor moments = DatabaseHelper.getInstance(this).getMoments(this.currentAccount);
        int i2 = 1;
        boolean z2 = false;
        while (moments != null && moments.moveToNext()) {
            long j = moments.getLong(moments.getColumnIndex(DatabaseHelper.COL_TIMESTAMP));
            if (cutoffTime <= 0 || j >= cutoffTime) {
                final String string = moments.getString(moments.getColumnIndex("content"));
                final String string2 = moments.getString(moments.getColumnIndex(DatabaseHelper.COL_MOMENT_ID));
                LinearLayout linearLayout2 = new LinearLayout(this);
                linearLayout2.setOrientation(i2);
                linearLayout2.setBackground(makeCardBg());
                linearLayout2.setPadding(dp(20), dp(18), dp(20), dp(14));
                TextView textView2 = new TextView(this);
                textView2.setText(string);
                textView2.setTextColor(UiKit.C_E0FFFFFF);
                textView2.setTextSize(14.0f);
                textView2.setLineSpacing(dp(4), 1.0f);
                linearLayout2.addView(textView2);
                TextView textView3 = new TextView(this);
                textView3.setText(formatTime(j));
                textView3.setTextColor(UiKit.C_44FFFFFF);
                textView3.setTextSize(11.0f);
                textView3.setPadding(z ? 1 : 0, dp(10), z ? 1 : 0, dp(6));
                linearLayout2.addView(textView3);
                LinearLayout linearLayout3 = new LinearLayout(this);
                linearLayout3.setOrientation(z ? 1 : 0);
                final SharedPreferences sharedPreferences = getSharedPreferences("moments_likes", z ? 1 : 0);
                int i3 = sharedPreferences.getInt("like_" + string2, z ? 1 : 0);
                boolean z3 = sharedPreferences.getBoolean("liked_" + string2 + "_" + this.currentAccount, z);
                TextView textView4 = new TextView(this);
                StringBuilder sb = new StringBuilder();
                sb.append(z3 ? "❤️ " : "🤍 ");
                sb.append(i3);
                textView4.setText(sb.toString());
                textView4.setTextColor(z3 ? UiKit.C_FF5252 : UiKit.C_66FFFFFF);
                textView4.setTextSize(12.0f);
                textView4.setPadding(0, 0, dp(20), 0);
                textView4.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.MomentsActivity$$ExternalSyntheticLambda4
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        MomentsActivity.this.m94lambda$refresh$3$comyuegchatappactivitiesMomentsActivity(sharedPreferences, string2, view);
                    }
                });
                linearLayout3.addView(textView4);
                int i4 = sharedPreferences.getInt("comment_" + string2, 0);
                TextView textView5 = new TextView(this);
                textView5.setText("💬 " + i4);
                textView5.setTextColor(UiKit.C_66FFFFFF);
                textView5.setTextSize(12.0f);
                textView5.setPadding(0, 0, dp(20), 0);
                textView5.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.MomentsActivity$$ExternalSyntheticLambda5
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        MomentsActivity.this.m95lambda$refresh$4$comyuegchatappactivitiesMomentsActivity(string2, view);
                    }
                });
                linearLayout3.addView(textView5);
                TextView textView6 = new TextView(this);
                textView6.setText("↗️ 分享");
                textView6.setTextColor(UiKit.C_66FFFFFF);
                textView6.setTextSize(12.0f);
                textView6.setPadding(0, 0, dp(20), 0);
                textView6.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.MomentsActivity$$ExternalSyntheticLambda6
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        MomentsActivity.this.m96lambda$refresh$5$comyuegchatappactivitiesMomentsActivity(string, view);
                    }
                });
                linearLayout3.addView(textView6);
                LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
                layoutParams.topMargin = dp(4);
                linearLayout2.addView(linearLayout3, layoutParams);
                LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-1, -2);
                layoutParams2.setMargins(dp(12), dp(5), dp(12), dp(5));
                this.list.addView(linearLayout2, layoutParams2);
                z = false;
                i2 = 1;
                z2 = true;
            }
        }
        moments.close();
        if (z2) {
            return;
        }
        TextView textView7 = new TextView(this);
        textView7.setText("暂无动态\n点击右上角「发布」分享你的想法");
        textView7.setTextColor(UiKit.C_66FFFFFF);
        textView7.setTextSize(13.0f);
        textView7.setGravity(17);
        textView7.setPadding(0, dp(80), 0, 0);
        this.list.addView(textView7);
    }

    /* renamed from: lambda$refresh$3$com-yuegchat-app-activities-MomentsActivity, reason: not valid java name */
    public /* synthetic */ void m94lambda$refresh$3$comyuegchatappactivitiesMomentsActivity(SharedPreferences sharedPreferences, String str, View view) {
        boolean z = !sharedPreferences.getBoolean("liked_" + str + "_" + this.currentAccount, false);
        int i = sharedPreferences.getInt("like_" + str, 0);
        int max = z ? i + 1 : Math.max(0, i - 1);
        SharedPreferences.Editor putBoolean = sharedPreferences.edit().putBoolean("liked_" + str + "_" + this.currentAccount, z);
        StringBuilder sb = new StringBuilder();
        sb.append("like_");
        sb.append(str);
        putBoolean.putInt(sb.toString(), max).apply();
        refresh();
    }

    /* renamed from: lambda$refresh$4$com-yuegchat-app-activities-MomentsActivity, reason: not valid java name */
    public /* synthetic */ void m95lambda$refresh$4$comyuegchatappactivitiesMomentsActivity(String str, View view) {
        showComments(str);
    }

    /* renamed from: lambda$refresh$5$com-yuegchat-app-activities-MomentsActivity, reason: not valid java name */
    public /* synthetic */ void m96lambda$refresh$5$comyuegchatappactivitiesMomentsActivity(String str, View view) {
        Intent intent = new Intent("android.intent.action.SEND");
        intent.setType("text/plain");
        intent.putExtra("android.intent.extra.TEXT", str + "\n——来自 YUegChat");
        com.yuegchat.app.core.Router.start(MomentsActivity.this, Intent.createChooser(intent, "分享动态"));
    }

    private void showComments(final String str) {
        final SharedPreferences sharedPreferences = getSharedPreferences("moments_likes", 0);
        final String string = sharedPreferences.getString("comments_" + str, "");
        final String[] split = string.isEmpty() ? new String[0] : string.split("\\|\\|");
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(20), dp(16), dp(20), dp(10));
        for (String str2 : split) {
            if (!str2.isEmpty()) {
                String[] split2 = str2.split("::", 2);
                TextView textView = new TextView(this);
                StringBuilder sb = new StringBuilder();
                sb.append(split2.length > 1 ? split2[0] + ": " : "");
                sb.append(split2.length > 1 ? split2[1] : split2[0]);
                textView.setText(sb.toString());
                textView.setTextColor(UiKit.C_B3FFFFFF);
                textView.setTextSize(13.0f);
                textView.setPadding(0, dp(4), 0, dp(4));
                linearLayout.addView(textView);
            }
        }
        final EditText editText = new EditText(this);
        editText.setHint("写评论...");
        editText.setTextColor(-1);
        editText.setHintTextColor(UiKit.C_44FFFFFF);
        editText.setBackgroundColor(UiKit.C_1E2838);
        editText.setPadding(dp(12), dp(12), dp(12), dp(12));
        editText.setSingleLine(true);
        linearLayout.addView(editText);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("💬 评论").setView(linearLayout).setPositiveButton("发送", new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.MomentsActivity$$ExternalSyntheticLambda0
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                MomentsActivity.this.m97xcc32af55(editText, string, sharedPreferences, str, split, dialogInterface, i);
            }
        }).setNegativeButton("取消", (DialogInterface.OnClickListener) null).show();
    }

    /* renamed from: lambda$showComments$6$com-yuegchat-app-activities-MomentsActivity, reason: not valid java name */
    public /* synthetic */ void m97xcc32af55(EditText editText, String str, SharedPreferences sharedPreferences, String str2, String[] strArr, DialogInterface dialogInterface, int i) {
        String trim = editText.getText().toString().trim();
        if (TextUtils.isEmpty(trim)) {
            return;
        }
        String str3 = SessionManager.getInstance(this).getUsername() + "::" + trim;
        if (!str.isEmpty()) {
            str3 = str + "||" + str3;
        }
        sharedPreferences.edit().putString("comments_" + str2, str3).putInt("comment_" + str2, strArr.length + 1).apply();
        refresh();
    }

    private long getCutoffTime() {
        long j;
        long currentTimeMillis = System.currentTimeMillis();
        int i = this.filterMode;
        if (i == 0) {
            j = 604800000;
        } else if (i == 1) {
            j = 2592000000L;
        } else if (i == 2) {
            j = 15552000000L;
        } else {
            if (i != 3) {
                return 0L;
            }
            j = 31536000000L;
        }
        return currentTimeMillis - j;
    }

    private String formatTime(long j) {
        long currentTimeMillis = System.currentTimeMillis() - j;
        if (currentTimeMillis < 60000) {
            return "刚刚";
        }
        if (currentTimeMillis < 3600000) {
            return (currentTimeMillis / 60000) + "分钟前";
        }
        if (currentTimeMillis < 86400000) {
            return (currentTimeMillis / 3600000) + "小时前";
        }
        if (currentTimeMillis < 604800000) {
            return (currentTimeMillis / 86400000) + "天前";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(j));
    }

    private GradientDrawable makeCardBg() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(UiKit.C_1C2333);
        gradientDrawable.setCornerRadius(dp(14));
        gradientDrawable.setStroke(1, UiKit.C_2200E5FF);
        return gradientDrawable;
    }

    private int dp(int i) {
        return (int) (i * getResources().getDisplayMetrics().density);
    }
}
