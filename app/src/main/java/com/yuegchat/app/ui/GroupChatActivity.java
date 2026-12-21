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
import com.yuegchat.app.utils.MessageCodec;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.data.DataHub;

/** 本地群会话：成员、消息全部落本机库，界面与单聊一致。 */
public class GroupChatActivity extends BaseActivity {

    private LinearLayout msgBox;
    private ScrollView sv;
    private EditText input;
    private String gid, gname, account;
    private DatabaseHelper db;
    private DataHub hub;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        gid = getIntent().getStringExtra("group_id");
        gname = getIntent().getStringExtra("group_name");
        if (gid == null || gid.isEmpty()) { com.yuegchat.app.ui.UiKit.back(this); return; }
        if (gname == null || gname.isEmpty()) gname = gid;
        account = SessionManager.getInstance(this).getAccountId();
        db = DatabaseHelper.getInstance(this);
        hub = DataHub.get(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(UiKit.BG);
        root.addView(UiKit.header(this, gname, "本地群 · " + gid,
                new View.OnClickListener() { @Override public void onClick(View v) { UiKit.back(GroupChatActivity.this); } }));

        // 微信/QQ 式图标工具行：固定图标槽 + 统一按压反馈，不再用 emoji 文本
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 6), UiKit.dp(this, 16), UiKit.dp(this, 6));
        tools.addView(toolChip(com.yuegchat.app.core.Icons.GROUP, "成员",
                new View.OnClickListener() { @Override public void onClick(View v) { showMembers(); } }));
        tools.addView(toolChip(com.yuegchat.app.core.Icons.COPY, "复制群号",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.copy(GroupChatActivity.this, "群号", gid); } }));
        tools.addView(toolChip(com.yuegchat.app.core.Icons.QR, "群邀请码",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.copy(GroupChatActivity.this, "群邀请码",
                            com.yuegchat.app.utils.QRIntent.readableGroup(gid));
                    UiKit.toast(GroupChatActivity.this, "已复制群邀请码内容，可到二维码中心生成"); } }));
        root.addView(tools);

        sv = new ScrollView(this);
        msgBox = new LinearLayout(this);
        msgBox.setOrientation(LinearLayout.VERTICAL);
        msgBox.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 10));
        sv.addView(msgBox, new ScrollView.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(UiKit.CARD_3);
        bar.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 20));
        input = new EditText(this);
        input.setHint("输入群消息...");
        input.setTextColor(UiKit.TEXT);
        input.setHintTextColor(UiKit.TEXT_MUTED);
        input.setBackground(UiKit.round(UiKit.CARD_2, 14, this));
        input.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 10), UiKit.dp(this, 14), UiKit.dp(this, 10));
        input.setSingleLine(true);
        bar.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView send = UiKit.text(this, "发送", 14, UiKit.BG_DEEP);
        send.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        send.setBackground(UiKit.gradient(UiKit.CYAN, UiKit.BLUE, 14, this));
        send.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 10));
        send.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { send(); }
        });
        UiKit.press(send);
        bar.addView(send);
        root.addView(bar);
        setContentView(root);
        load();
        // 1.0.35：版本号驱动 + 帧预算合帧，替代 onResume 全量重绘
        yecAuto(com.yuegchat.app.yec.YecStore.MESSAGE, new Runnable() { @Override public void run() { load(); } });
    }

    private LinearLayout toolChip(String icon, String label, View.OnClickListener click) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(android.view.Gravity.CENTER_VERTICAL);
        chip.setBackground(UiKit.round(UiKit.CARD_2, 12, this));
        chip.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8), UiKit.dp(this, 14), UiKit.dp(this, 8));
        chip.addView(com.yuegchat.app.core.Icons.view(this, icon, 18, UiKit.accent(this)));
        TextView t = UiKit.text(this, label, 12, UiKit.TEXT);
        t.setPadding(UiKit.dp(this, 8), 0, 0, 0);
        chip.addView(t);
        chip.setOnClickListener(click);
        UiKit.press(chip);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = UiKit.dp(this, 8);
        chip.setLayoutParams(lp);
        return chip;
    }

    private void load() {
        if (msgBox == null || isFinishing()) return;
        msgBox.removeAllViews();
        Cursor c = null;
        try {
            c = hub.groupMessages(gid);
            if (!c.moveToFirst()) {
                msgBox.addView(UiKit.text(this, "群里还没有消息，发第一条吧", 12, UiKit.TEXT_MUTED));
                return;
            }
            do {
                String sender = c.getString(c.getColumnIndex(DatabaseHelper.COL_SENDER_ID));
                String stored = c.getString(c.getColumnIndex(DatabaseHelper.COL_CONTENT));
                long ts = c.getLong(c.getColumnIndex(DatabaseHelper.COL_TIMESTAMP));
                String text = hub.decode(stored, "");
                String who = sender.equals(account) ? "我" : ProfileStore.displayName(this, sender);
                String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(ts));
                boolean mine = sender.equals(account);
                // 与单聊一致的气泡 UI（旧版是纯文本行，风格割裂）
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(mine ? android.view.Gravity.END : android.view.Gravity.START);
                LinearLayout bubble = new LinearLayout(this);
                bubble.setOrientation(LinearLayout.VERTICAL);
                if (mine) bubble.setBackground(UiKit.gradient(UiKit.accent(this), UiKit.BLUE, 16, this));
                else bubble.setBackgroundResource(com.yuegchat.app.R.drawable.bubble_peer);
                bubble.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 8));
                TextView who2 = UiKit.text(this, who, 11, mine ? UiKit.C_FFFFFF : UiKit.accent(this));
                bubble.addView(who2);
                TextView body = UiKit.text(this, text, 14, mine ? UiKit.C_FFFFFF : UiKit.TEXT);
                body.setTextIsSelectable(true);
                body.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.7));
                bubble.addView(body);
                TextView tm = UiKit.text(this, time, 10, mine ? UiKit.C_E0FFFFFF : UiKit.TEXT_MUTED);
                bubble.addView(tm);
                row.addView(bubble);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.bottomMargin = UiKit.dp(this, 8);
                msgBox.addView(row, lp);
            } while (c != null && c.moveToNext());
        } catch (Throwable t) {
            msgBox.addView(UiKit.text(this, "消息加载失败：" + t.getClass().getSimpleName(), 12, UiKit.DANGER));
        } finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        sv.post(new Runnable() { @Override public void run() { sv.fullScroll(View.FOCUS_DOWN); } });
    }

    private void send() {
        String s = input.getText().toString().trim();
        if (s.isEmpty()) { UiKit.toast(this, "请输入消息"); return; }
        long r = hub.sendGroup(gid, s);
        if (r < 0) { UiKit.toast(this, "发送失败"); return; }
        input.setText("");
        load();
    }

    private void showMembers() {
        StringBuilder sb = new StringBuilder();
        Cursor c = null;
        try {
            c = db.getGroupMembers(gid);
            int n = 0;
            while (c != null && c.moveToNext()) {
                String id = c.getString(0);
                sb.append("· ").append(ProfileStore.displayName(this, id))
                  .append("  (").append(id).append(")\n");
                n++;
            }
            if (n == 0) sb.append("（暂无成员记录）");
        } catch (Throwable t) { sb.append("读取失败：").append(t.getClass().getSimpleName()); }
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        com.yuegchat.app.ui.CyberDialog.show(this,
                com.yuegchat.app.core.Icons.GROUP, "群成员 · " + gname,
                sb.toString(), "关闭", null, null, null);
    }

    @Override protected void onResume() { super.onResume();  }

}
