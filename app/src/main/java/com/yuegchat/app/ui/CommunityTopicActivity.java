package com.yuegchat.app.ui;

import android.app.Activity;
import android.database.Cursor;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.data.DataHub;

/** 本地社区话题：创建话题、查看话题，存本机 topics 表，不再错跳到「发布动态」。 */
public class CommunityTopicActivity extends BaseActivity {

    private LinearLayout box, listBox;
    private String account;
    private DatabaseHelper db;
    private DataHub hub;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        account = SessionManager.getInstance(this).getAccountId();
        db = DatabaseHelper.getInstance(this);
        hub = DataHub.get(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = UiKit.dp(this, 16);
        box.setPadding(p, UiKit.dp(this, 24), p, UiKit.dp(this, 40));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        setContentView(sv);

        box.addView(UiKit.header(this, "社区话题",
                "创建 / 浏览本地话题，内容只存本机",
                new View.OnClickListener() { @Override public void onClick(View v) { UiKit.back(CommunityTopicActivity.this); } }));
        box.addView(UiKit.iconRow(this, "创建新话题", "填写标题与正文，立即出现在社区列表", "创建",
                new View.OnClickListener() { @Override public void onClick(View v) { askCreate(); } }));
        box.addView(UiKit.iconRow(this, "发布个人动态", "想发朋友圈请走这里（与话题区分）", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.go(CommunityTopicActivity.this,
                            com.yuegchat.app.activities.PostMomentActivity.class);
                } }));
        box.addView(UiKit.section(this, "全部话题"));
        listBox = UiKit.card(this);
        box.addView(listBox);
        refresh();
        if (getIntent().getBooleanExtra("action_create", false)) askCreate();
    }

    private void refresh() {
        if (listBox == null || isFinishing()) return;
        listBox.removeAllViews();
        Cursor c = null;
        try {
            c = hub.topics();
            if (!c.moveToFirst()) {
                listBox.addView(UiKit.text(this, "还没有话题，点上方「创建新话题」", 12, UiKit.TEXT_MUTED));
                return;
            }
            do {
                String title = c.getString(c.getColumnIndex("title"));
                String content = c.getString(c.getColumnIndex("content"));
                String creator = c.getString(c.getColumnIndex("creator"));
                long ts = c.getLong(c.getColumnIndex(DatabaseHelper.COL_TIMESTAMP));
                LinearLayout item = new LinearLayout(this);
                item.setOrientation(LinearLayout.VERTICAL);
                item.setBackground(UiKit.round(UiKit.CARD_2, 12, this));
                item.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 12), UiKit.dp(this, 12), UiKit.dp(this, 12));
                item.addView(UiKit.text(this, "# " + title, 15, UiKit.accent(this)));
                TextView body = UiKit.text(this, content, 12, UiKit.TEXT_SUB);
                body.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 6));
                item.addView(body);
                item.addView(UiKit.text(this, ProfileStore.displayName(this, creator) + " · "
                        + new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(new Date(ts)),
                        11, UiKit.TEXT_MUTED));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.bottomMargin = UiKit.dp(this, 8);
                listBox.addView(item, lp);
            } while (c != null && c.moveToNext());
        } catch (Throwable t) {
            listBox.addView(UiKit.text(this, "话题加载失败：" + t.getClass().getSimpleName(), 12, UiKit.DANGER));
        } finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
    }

    private void askCreate() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 12), UiKit.dp(this, 20), 0);
        final EditText title = new EditText(this);
        title.setHint("话题标题");
        title.setTextColor(UiKit.TEXT);
        title.setHintTextColor(UiKit.TEXT_MUTED);
        l.addView(title);
        final EditText body = new EditText(this);
        body.setHint("话题正文");
        body.setTextColor(UiKit.TEXT);
        body.setHintTextColor(UiKit.TEXT_MUTED);
        body.setMinLines(3);
        body.setGravity(android.view.Gravity.TOP);
        l.addView(body);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("创建社区话题").setView(l)
                .setPositiveButton("发布", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String t = title.getText().toString().trim();
                        String c = body.getText().toString().trim();
                        if (t.isEmpty()) { UiKit.toast(CommunityTopicActivity.this, "请输入标题"); return; }
                        long r = hub.addTopic(t, c.isEmpty() ? "（无正文）" : c);
                        UiKit.toast(CommunityTopicActivity.this, r > 0 ? "话题已发布" : "发布失败");
                        refresh();
                    }
                }).setNegativeButton("取消", null).show();
    }

}
