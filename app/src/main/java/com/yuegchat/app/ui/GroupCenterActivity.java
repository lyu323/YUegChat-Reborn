package com.yuegchat.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.SessionManager;

import java.util.ArrayList;
import java.util.List;
import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.data.DataHub;

/** 本地群聊中心：创建群、按群号加入、进入群聊，全部数据存本机。 */
public class GroupCenterActivity extends BaseActivity {

    private LinearLayout box, listBox;
    private final java.util.List<View[]> groupRows = new java.util.ArrayList<View[]>();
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

        box.addView(UiKit.header(this, "本地群聊",
                "创建群 / 按群号加入 · 群消息存本机，不依赖任何后端",
                new View.OnClickListener() { @Override public void onClick(View v) { UiKit.back(GroupCenterActivity.this); } }));

        box.addView(UiKit.iconRow(this, "创建新群", "输入群名并勾选好友作为成员", "创建",
                new View.OnClickListener() { @Override public void onClick(View v) { askCreate(); } }));
        gap();
        box.addView(UiKit.iconRow(this, "按群号加入", "输入对方分享的群号加入本地群", "加入",
                new View.OnClickListener() { @Override public void onClick(View v) { askJoin(); } }));
        gap();
        box.addView(UiKit.iconRow(this, "扫群邀请码", "扫描 yuegchat://group 邀请码直接加入", "扫码",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    com.yuegchat.app.core.Router.start(GroupCenterActivity.this,
                            new android.content.Intent(GroupCenterActivity.this,
                                    com.yuegchat.app.activities.CameraScanActivity.class));
                } }));
        gap();
        box.addView(UiKit.iconRow(this, "添加好友", "好友是建群时的可选成员", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.go(GroupCenterActivity.this, com.yuegchat.app.activities.AddFriendActivity.class);
                } }));

        box.addView(UiKit.section(this, "我的群"));
        listBox = UiKit.card(this);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
        llp.topMargin = UiKit.dp(this, UiKit.Tokens.SPACE_S);
        box.addView(listBox, llp);
        box.addView(UiKit.text(this, "长按群可复制群号 / 生成邀请码 / 删除本机记录",
                UiKit.Tokens.TEXT_CAPTION, UiKit.TEXT_MUTED));

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 群号形如 G12345678，可复制给同一台设备上的好友加入\n"
              + "· 群聊是纯本地功能：不会同步到其他手机，也无群组服务器\n"
              + "· 需要跨设备收发请用「联网服务」或「近场通信」",
                11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, UiKit.Tokens.SPACE_M);
        box.addView(note, nlp);
        refresh();

        // 1.0.35：版本号驱动 + 帧预算合帧，替代 onResume 全量重绘
        yecAuto(com.yuegchat.app.yec.YecStore.GROUP, new Runnable() { @Override public void run() { refresh(); } });
        if (getIntent().getBooleanExtra("action_create", false)) askCreate();
        if (getIntent().getBooleanExtra("action_join", false)) askJoin();
    }

    /** 1.0.35：统一卡片间距令牌，不再各处手写 dp，保证全 App 视觉节奏一致 */
    private void gap() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, UiKit.dp(this, UiKit.Tokens.SPACE_S)));
        box.addView(v);
    }

    private void refresh() {
        if (listBox == null || isFinishing()) return;
        Cursor c = null;
        java.util.List<String[]> rows = new java.util.ArrayList<String[]>();
        try {
            c = hub.groups();
            if (c != null && c.moveToFirst()) {
                do {
                    String gid = c.getString(c.getColumnIndex("group_id"));
                    String name = c.getString(c.getColumnIndex("group_name"));
                    String last = com.yuegchat.app.utils.MessageCodec.decode(hub.raw().getGroupLast(gid), "");
                    if (last.length() > 24) last = last.substring(0, 24) + "...";
                    rows.add(new String[]{gid, name, last});
                } while (c.moveToNext());
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }

        // 1.0.35：条数不变只改文本，不再 removeAllViews 重建（返回/刷新不再闪）
        if (groupRows.size() == rows.size() && !rows.isEmpty()) {
            for (int i = 0; i < rows.size(); i++) {
                final String[] r = rows.get(i);
                TextView t = (TextView) groupRows.get(i)[0];
                t.setText("▸ " + r[1] + "  (" + r[0] + ")" + (r[2].isEmpty() ? "" : "\n    " + r[2]));
                final String gid = r[0], name = r[1];
                t.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { openGroup(gid, name); }
                });
                t.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View v) { groupMenu(gid, name); return true; }
                });
            }
            return;
        }
        listBox.removeAllViews(); groupRows.clear();
        if (rows.isEmpty()) {
            listBox.addView(UiKit.text(this, "还没有群，点上方「创建新群」开始",
                    UiKit.Tokens.TEXT_SUBTITLE, UiKit.TEXT_MUTED));
            return;
        }
        for (final String[] r : rows) {
            TextView t = UiKit.text(this, "▸ " + r[1] + "  (" + r[0] + ")"
                    + (r[2].isEmpty() ? "" : "\n    " + r[2]),
                    UiKit.Tokens.TEXT_BODY, UiKit.accent(this));
            t.setPadding(0, UiKit.dp(this, UiKit.Tokens.SPACE_S), 0, UiKit.dp(this, UiKit.Tokens.SPACE_S));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openGroup(r[0], r[1]); }
            });
            t.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { groupMenu(r[0], r[1]); return true; }
            });
            UiKit.press(t);
            listBox.addView(t);
            groupRows.add(new View[]{t});
        }
    }

    private void openGroup(String gid, String name) {
        Intent i = new Intent(this, GroupChatActivity.class);
        i.putExtra("group_id", gid);
        i.putExtra("group_name", name);
        try { com.yuegchat.app.core.Router.start(GroupCenterActivity.this, i); }
        catch (Throwable t) { UiKit.toast(GroupCenterActivity.this, "打开群聊失败"); }
    }

    /** 群操作：复制群号 / 生成邀请二维码 / 进入会话 */
    private void groupMenu(final String gid, final String name) {
        com.yuegchat.app.ui.CyberDialog.list(this,
                com.yuegchat.app.core.Icons.GROUP, name,
                new String[]{"进入群聊", "复制群号", "群邀请二维码", "删除本机群记录"},
                new Runnable[]{
                    new Runnable() { @Override public void run() { openGroup(gid, name); } },
                    new Runnable() { @Override public void run() { UiKit.copy(GroupCenterActivity.this, "群号", gid); } },
                    new Runnable() { @Override public void run() { showGroupQr(gid, name); } },
                    new Runnable() { @Override public void run() { confirmDelete(gid, name); } }
                });
    }

    private void showGroupQr(String gid, String name) {
        String link = "yuegchat://group?gid=" + gid;
        try {
            int size = (int) (getResources().getDisplayMetrics().widthPixels * 0.62);
            android.graphics.Bitmap bmp = com.yuegchat.app.utils.QRCodeGenerator.generateQRCode(link, size);
            android.widget.ImageView iv = new android.widget.ImageView(this);
            com.yuegchat.app.core.BitmapGuard.set(iv, bmp);
            iv.setBackground(UiKit.round(UiKit.C_FFFFFF, 12, this));
            iv.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6), UiKit.dp(this, 6));
            LinearLayout l = new LinearLayout(this);
            l.setOrientation(LinearLayout.VERTICAL);
            l.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            l.setPadding(0, UiKit.dp(this, 16), 0, 0);
            l.addView(iv);
            TextView t = UiKit.text(this, name + "  (" + gid + ")\n对方用「扫一扫」识别后直接加入",
                    12, UiKit.TEXT_SUB);
            t.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            t.setPadding(0, UiKit.dp(this, 12), 0, 0);
            l.addView(t);
            com.yuegchat.app.ui.CyberDialog.custom(this,
                    com.yuegchat.app.core.Icons.QR, "群邀请二维码", l,
                    "复制邀请链接", new Runnable() {
                        @Override public void run() { UiKit.copy(GroupCenterActivity.this, "群邀请链接", link); }
                    }, "关闭", null);
        } catch (Throwable t) { UiKit.toast(this, "二维码生成失败"); }
    }

    private void confirmDelete(final String gid, String name) {
        com.yuegchat.app.ui.CyberDialog.show(this,
                com.yuegchat.app.core.Icons.TRASH, "删除本机群记录",
                "只删除本机的「" + name + "」及群消息，不影响其他设备。",
                "删除", new Runnable() {
                    @Override public void run() {
                        try {
                            android.database.sqlite.SQLiteDatabase db = DatabaseHelper.getInstance(
                                    GroupCenterActivity.this).getWritableDatabase();
                            db.delete("group_messages", "group_id=?", new String[]{gid});
                            db.delete("group_members", "group_id=?", new String[]{gid});
                            db.delete(DatabaseHelper.TABLE_GROUPS, "group_id=?", new String[]{gid});
                            UiKit.toast(GroupCenterActivity.this, "已删除");
                            com.yuegchat.app.yec.YecStore.get().commit(
                                    com.yuegchat.app.yec.YecStore.GROUP);
                        } catch (Throwable t) { UiKit.toast(GroupCenterActivity.this, "删除失败"); }
                    }
                }, "取消", null);
    }

    private void askCreate() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 12), UiKit.dp(this, 20), 0);
        final EditText e = new EditText(this);
        e.setHint("群名称");
        e.setTextColor(UiKit.TEXT);
        e.setHintTextColor(UiKit.TEXT_MUTED);
        l.addView(e);

        final List<String> ids = new ArrayList<String>();
        final List<CharSequence> names = new ArrayList<CharSequence>();
        Cursor c = null;
        try {
            c = hub.friends();
            while (c != null && c.moveToNext()) {
                String id = c.getString(c.getColumnIndex(DatabaseHelper.COL_FRIEND_ID));
                String nm = c.getString(c.getColumnIndex(DatabaseHelper.COL_USERNAME));
                ids.add(id); names.add(nm == null || nm.isEmpty() ? id : nm);
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        final boolean[] checked = new boolean[ids.size()];
        if (!ids.isEmpty()) {
            TextView tip = UiKit.text(this, "选择初始成员（可跳过）：", 12, UiKit.TEXT_MUTED);
            tip.setPadding(0, UiKit.dp(this, 12), 0, 0);
            l.addView(tip);
            for (int i = 0; i < ids.size(); i++) {
                final int idx = i;
                TextView cb = UiKit.text(this, "☐  " + names.get(i), 13, UiKit.TEXT_SUB);
                cb.setPadding(0, UiKit.dp(this, 6), 0, 0);
                cb.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        checked[idx] = !checked[idx];
                        ((TextView) v).setText((checked[idx] ? "☑  " : "☐  ") + names.get(idx));
                    }
                });
                l.addView(cb);
            }
        }
        ScrollView wrap = new ScrollView(this);
        wrap.addView(l);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("创建本地群").setView(wrap)
                .setPositiveButton("创建", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String n = e.getText().toString().trim();
                        if (n.isEmpty()) { UiKit.toast(GroupCenterActivity.this, "请输入群名"); return; }
                        List<String> members = new ArrayList<String>();
                        for (int i = 0; i < checked.length; i++) if (checked[i]) members.add(ids.get(i));
                        String gid = hub.createGroup(n, members);
                        if (gid.isEmpty()) { UiKit.toast(GroupCenterActivity.this, "创建失败"); return; }
                        UiKit.copy(GroupCenterActivity.this, "群号", gid);
                        UiKit.toast(GroupCenterActivity.this, "群已创建：" + gid);
                        com.yuegchat.app.yec.YecStore.get().commit(
                                com.yuegchat.app.yec.YecStore.GROUP);
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void askJoin() {
        final EditText e = new EditText(this);
        e.setHint("输入群号，例如 G12345678");
        e.setTextColor(UiKit.TEXT);
        e.setHintTextColor(UiKit.TEXT_MUTED);
        e.setPadding(UiKit.dp(this, 20), UiKit.dp(this, 16), UiKit.dp(this, 20), 0);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("按群号加入").setView(e)
                .setPositiveButton("加入", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String gid = e.getText().toString().trim();
                        boolean ok = hub.joinGroup(gid);
                        UiKit.toast(GroupCenterActivity.this, ok ? "已加入 " + gid : "未找到该群号");
                        if (ok) com.yuegchat.app.yec.YecStore.get().commit(
                                com.yuegchat.app.yec.YecStore.GROUP);
                    }
                }).setNegativeButton("取消", null).show();
    }

    @Override protected void onResume() { super.onResume();  }

}
