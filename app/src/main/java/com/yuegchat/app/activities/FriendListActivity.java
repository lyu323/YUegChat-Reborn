package com.yuegchat.app.activities;

import android.content.Intent;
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

public class FriendListActivity extends BaseActivity {
    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(UiKit.C_0A0E17);
        setContentView(linearLayout);
        LinearLayout linearLayout2 = new LinearLayout(this);
        int i = 0;
        linearLayout2.setOrientation(0);
        int i2 = 20;
        linearLayout2.setPadding(20, 40, 20, 12);
        linearLayout2.setBackgroundColor(UiKit.C_141A26);
        int i3 = 16;
        linearLayout2.setGravity(16);
        TextView textView = new TextView(this);
        textView.setText("← 返回");
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.FriendListActivity$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                FriendListActivity.this.m56lambda$onCreate$0$comyuegchatappactivitiesFriendListActivity(view);
            }
        });
        linearLayout2.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText("好友列表");
        textView2.setTextColor(-1);
        textView2.setTextSize(18.0f);
        textView2.setTypeface(null, 1);
        linearLayout2.addView(textView2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout.addView(linearLayout2);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(linearLayout3);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, -1));
        Cursor friends = DatabaseHelper.getInstance(this).getFriends(SessionManager.getInstance(this).getAccountId());
        while (friends != null && friends.moveToNext()) {
            final String string = friends.getString(friends.getColumnIndex(DatabaseHelper.COL_FRIEND_ID));
            final String string2 = friends.getString(friends.getColumnIndex(DatabaseHelper.COL_USERNAME));
            String string3 = friends.getString(friends.getColumnIndex(DatabaseHelper.COL_SIGNATURE));
            if (string3 == null || string3.isEmpty()) {
                string3 = string;
            }
            LinearLayout linearLayout4 = new LinearLayout(this);
            linearLayout4.setOrientation(i);
            linearLayout4.setPadding(i2, i3, i2, i3);
            linearLayout4.setGravity(i3);
            linearLayout4.setBackgroundColor(UiKit.C_141A26);
            View makeAvatar = makeAvatar(44);
            linearLayout4.addView(makeAvatar);
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-2, -2);
            layoutParams.rightMargin = 14;
            makeAvatar.setLayoutParams(layoutParams);
            LinearLayout linearLayout5 = new LinearLayout(this);
            linearLayout5.setOrientation(1);
            TextView textView3 = new TextView(this);
            textView3.setText(string2);
            textView3.setTextColor(-1);
            textView3.setTextSize(15.0f);
            textView3.setTypeface(null, 1);
            linearLayout5.addView(textView3);
            TextView textView4 = new TextView(this);
            textView4.setText(string3);
            textView4.setTextColor(UiKit.C_66FFFFFF);
            textView4.setTextSize(12.0f);
            linearLayout5.addView(textView4);
            linearLayout4.addView(linearLayout5, new LinearLayout.LayoutParams(0, -2, 1.0f));
            linearLayout4.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.FriendListActivity$$ExternalSyntheticLambda2
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    FriendListActivity.this.m57lambda$onCreate$1$comyuegchatappactivitiesFriendListActivity(string, string2, view);
                }
            });
            linearLayout3.addView(linearLayout4, new LinearLayout.LayoutParams(-1, -2));
            i = 0;
            i2 = 20;
            i3 = 16;
        }
        friends.close();
        if (linearLayout3.getChildCount() == 0) {
            TextView textView5 = new TextView(this);
            textView5.setText("暂无好友");
            textView5.setTextColor(UiKit.C_66FFFFFF);
            textView5.setGravity(17);
            textView5.setPadding(0, 80, 0, 0);
            linearLayout3.addView(textView5);
        }
        TextView textView6 = new TextView(this);
        textView6.setText("＋ 添加好友");
        textView6.setTextColor(UiKit.C_0A0E17);
        textView6.setTextSize(15.0f);
        textView6.setTypeface(null, 1);
        textView6.setPadding(dp(40), dp(16), dp(40), dp(16));
        textView6.setGravity(17);
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColors(new int[]{UiKit.C_00E5FF, UiKit.C_7C4DFF});
        gradientDrawable.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        gradientDrawable.setCornerRadius(dp(24));
        textView6.setBackground(gradientDrawable);
        textView6.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.FriendListActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                FriendListActivity.this.m58lambda$onCreate$2$comyuegchatappactivitiesFriendListActivity(view);
            }
        });
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-1, -2);
        layoutParams2.setMargins(dp(16), dp(16), dp(16), dp(16));
        linearLayout3.addView(textView6, layoutParams2);
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-FriendListActivity, reason: not valid java name */
    public /* synthetic */ void m56lambda$onCreate$0$comyuegchatappactivitiesFriendListActivity(View view) {
        com.yuegchat.app.ui.UiKit.back(FriendListActivity.this);
    }

    /* renamed from: lambda$onCreate$1$com-yuegchat-app-activities-FriendListActivity, reason: not valid java name */
    public /* synthetic */ void m57lambda$onCreate$1$comyuegchatappactivitiesFriendListActivity(String str, String str2, View view) {
        Intent intent = new Intent(this, (Class<?>) ChatActivity.class);
        intent.putExtra(DatabaseHelper.COL_FRIEND_ID, str);
        intent.putExtra(DatabaseHelper.COL_FRIEND_NAME, str2);
        com.yuegchat.app.core.Router.start(FriendListActivity.this, intent);
    }

    /* renamed from: lambda$onCreate$2$com-yuegchat-app-activities-FriendListActivity, reason: not valid java name */
    public /* synthetic */ void m58lambda$onCreate$2$comyuegchatappactivitiesFriendListActivity(View view) {
        com.yuegchat.app.core.Router.start(FriendListActivity.this, new Intent(this, (Class<?>) AddFriendActivity.class));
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

    private int dp(int i) {
        return (int) (i * getResources().getDisplayMetrics().density);
    }
}
