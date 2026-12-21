package com.yuegchat.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.net.LocalNetworkServer;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.data.DataHub;

/** 传文件：本机选文件 → 复制到私有目录 → 记录 → 经联网服务把文件信息投递给远端。 */
public class FileTransferActivity extends BaseActivity {

    private static final int REQ_PICK = 6101;
    private LinearLayout box, listBox;
    private EditText hostInput;
    private DatabaseHelper db;
    private DataHub hub;
    private String lastFile = "", lastPath = "", lastMime = "";
    private long lastSize = 0L;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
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

        box.addView(UiKit.header(this, "传文件",
                "本机选文件 · 私有目录留存 · 文件信息经联网服务投递",
                new View.OnClickListener() { @Override public void onClick(View v) { UiKit.back(FileTransferActivity.this); } }));
        box.addView(UiKit.iconRow(this, "选择文件", "从系统文件/相册选择，复制进 App 私有目录", "选择",
                new View.OnClickListener() { @Override public void onClick(View v) { pick(); } }));
        box.addView(UiKit.iconRow(this, "去联网服务", "启动本机服务或连接远端", "打开",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    UiKit.go(FileTransferActivity.this, NetworkActivity.class);
                } }));

        box.addView(UiKit.section(this, "投递目标"));
        hostInput = new EditText(this);
        hostInput.setHint("远端 IP，例如 192.168.1.5");
        hostInput.setSingleLine(true);
        hostInput.setTextColor(UiKit.TEXT);
        hostInput.setHintTextColor(UiKit.TEXT_MUTED);
        hostInput.setBackground(UiKit.round(UiKit.CARD_2, 12, this));
        hostInput.setPadding(UiKit.dp(this, 14), UiKit.dp(this, 12), UiKit.dp(this, 14), UiKit.dp(this, 12));
        box.addView(hostInput, new LinearLayout.LayoutParams(-1, -2));
        box.addView(UiKit.iconRow(this, "发送最新文件信息", "POST /api/message 投递 YEC 结构化媒体信息", "发送",
                new View.OnClickListener() { @Override public void onClick(View v) { send(); } }));

        box.addView(UiKit.section(this, "本机文件记录"));
        listBox = UiKit.card(this);
        box.addView(listBox);
        refresh();
        // 1.0.35：版本号驱动 + 帧预算合帧，替代 onResume 全量重绘
        yecAuto(com.yuegchat.app.yec.YecStore.FILE, new Runnable() { @Override public void run() { refresh(); } });
    }

    private void pick() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("*/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(i, "选择文件"), REQ_PICK);
        } catch (Throwable t) { UiKit.toast(this, "无法打开文件选择器"); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK || res != RESULT_OK || data == null || data.getData() == null) return;
        // 1.0.42：与聊天页共用 YecMedia 统一管线（限额、SHA-256、YEC1V 加密索引）
        try {
            final com.yuegchat.app.yec.YecMedia.Info info =
                    com.yuegchat.app.yec.YecMedia.importUri(this, data.getData(),
                            com.yuegchat.app.yec.YecMedia.FILE);
            lastFile = info.name; lastSize = info.size;
            lastPath = info.path; lastMime = info.mime;
            hub.addFile(info.name, info.path, info.size);
            UiKit.toast(this, "已保存：" + info.name + " (" + info.sizeText() + ")");
            refresh();
        } catch (com.yuegchat.app.yec.YecMedia.MediaException e) {
            UiKit.toast(this, e.getMessage());
        } catch (Throwable t) {
            UiKit.toast(this, "导入失败：" + t.getClass().getSimpleName());
        }
    }

    // 1.0.42：displayName 解析已收敛到 YecMedia.displayName，此处不再重复实现

    private void send() {
        String host = hostInput.getText().toString().trim();
        if (host.isEmpty()) { UiKit.toast(this, "请填写远端 IP"); return; }
        if (lastFile.isEmpty()) { UiKit.toast(this, "请先选择文件"); return; }
        // 1.0.42：投递结构化媒体消息体，对方聊天页直接渲染成媒体卡片
        String body = com.yuegchat.app.yec.YecMedia.encodeLocal(
                lastPath, lastFile, lastMime, lastSize);
        if (body.isEmpty()) body = "[文件] " + lastFile + " (" + (lastSize / 1024) + " KB) · 本机留存";
        LocalNetworkServer.get(this).sendHttp(host, body);
        UiKit.toast(this, "已提交发送，可在联网服务页查看日志");
    }

    private void refresh() {
        if (listBox == null || isFinishing()) return;
        listBox.removeAllViews();
        Cursor c = null;
        try {
            c = hub.files();
            if (!c.moveToFirst()) {
                listBox.addView(UiKit.text(this, "暂无文件记录", 12, UiKit.TEXT_MUTED));
                return;
            }
            do {
                String name = c.getString(c.getColumnIndex("name"));
                long size = c.getLong(c.getColumnIndex("size"));
                String path = "";
                try { path = c.getString(c.getColumnIndex("path")); } catch (Throwable ignored) {}
                final String fp = path == null ? "" : path;
                TextView t = UiKit.text(this, "▸ " + name + "  " + (size / 1024) + " KB"
                        + (fp.isEmpty() ? "" : "  · 点击打开"), 12, UiKit.TEXT_SUB);
                t.setPadding(0, UiKit.dp(this, 5), 0, UiKit.dp(this, 5));
                if (!fp.isEmpty()) t.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (!com.yuegchat.app.yec.YecMedia.openPath(
                                FileTransferActivity.this, fp, "application/octet-stream"))
                            UiKit.toast(FileTransferActivity.this, "没有可打开的应用或文件已移除");
                    }
                });
                listBox.addView(t);
            } while (c != null && c.moveToNext());
        } catch (Throwable t) {
            listBox.addView(UiKit.text(this, "读取失败：" + t.getClass().getSimpleName(), 12, UiKit.DANGER));
        } finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
    }

    @Override protected void onResume() { super.onResume();  }

}
