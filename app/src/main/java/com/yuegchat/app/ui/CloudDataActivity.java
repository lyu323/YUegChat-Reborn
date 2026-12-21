package com.yuegchat.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.net.CloudSync;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 云端数据（1.0.21）：配置云端后端、上传快照、查看历史、下载恢复。 */
public class CloudDataActivity extends BaseActivity implements RefreshBus.Client {

    private LinearLayout box, historyBox;
    private TextView tvStatus, tvLocal, tvTip;
    private EditText hostEdit, tokenEdit;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        UiKit.Screen s = UiKit.screen(this, "云端数据",
                "把钱包 / 会员 / 装扮 / 会话设置同步到你自己的云端后端");
        box = s.box;
        RefreshBus.register(this);
        build();
    }

    @Override protected void onDestroy() { RefreshBus.unregister(this); super.onDestroy(); }

    private void build() {
        box.addView(UiKit.section(this, "云端服务地址"));
        LinearLayout cfg = UiKit.card(this);
        cfg.setOrientation(LinearLayout.VERTICAL);
        hostEdit = new EditText(this);
        hostEdit.setHint("如 192.168.1.10:47834");
        hostEdit.setTextColor(UiKit.TEXT); hostEdit.setHintTextColor(UiKit.TEXT_MUTED);
        hostEdit.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
        hostEdit.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        hostEdit.setText(CloudSync.host(this));
        cfg.addView(hostEdit);
        tokenEdit = new EditText(this);
        tokenEdit.setHint("访问令牌（后端启用 --token 时填，可留空）");
        tokenEdit.setTextColor(UiKit.TEXT); tokenEdit.setHintTextColor(UiKit.TEXT_MUTED);
        tokenEdit.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
        tokenEdit.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        tokenEdit.setText(CloudSync.token(this));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = UiKit.dp(this, 8);
        cfg.addView(tokenEdit, tlp);
        TextView save = UiKit.primaryButton(this, "保存并测试连接", new View.OnClickListener() {
            @Override public void onClick(View v) {
                CloudSync.setHost(CloudDataActivity.this, hostEdit.getText().toString());
                CloudSync.setToken(CloudDataActivity.this, tokenEdit.getText().toString());
                test();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = UiKit.dp(this, 12);
        cfg.addView(save, slp);
        box.addView(cfg);

        box.addView(UiKit.section(this, "同步状态"));
        LinearLayout st = UiKit.card(this);
        st.setOrientation(LinearLayout.VERTICAL);
        tvStatus = UiKit.text(this, "", 13, UiKit.TEXT);
        st.addView(tvStatus);
        tvLocal = UiKit.text(this, "", 11, UiKit.TEXT_MUTED);
        st.addView(tvLocal);
        box.addView(st);

        LinearLayout ops = new LinearLayout(this);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.addView(opBtn("上传备份", new View.OnClickListener() {
            @Override public void onClick(View v) { upload(); }
        }));
        ops.addView(opBtn("下载恢复", new View.OnClickListener() {
            @Override public void onClick(View v) { restore(""); }
        }));
        ops.addView(opBtn("刷新历史", new View.OnClickListener() {
            @Override public void onClick(View v) { history(); }
        }));
        box.addView(ops);
        tvTip = UiKit.text(this, "", 11, UiKit.C_00E5FF);
        box.addView(tvTip);

        box.addView(UiKit.iconRow(this, "包含聊天消息", "默认关闭；开启后快照含编码后的消息内容（不解密）",
                CloudSync.includeMessages(this) ? "已开启" : "已关闭",
                new View.OnClickListener() { @Override public void onClick(View v) {
                    boolean on = !CloudSync.includeMessages(CloudDataActivity.this);
                    CloudSync.setIncludeMessages(CloudDataActivity.this, on);
                    UiKit.toast(CloudDataActivity.this, on ? "快照将包含消息内容" : "快照不含消息内容");
                    softRefresh();
                } }));

        box.addView(UiKit.section(this, "云端快照（点击恢复）"));
        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(historyBox);

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "· 后端：backend/cloud_server.py，浏览器打开 http://云端IP:47834/ 可管理快照\n"
              + "· 快照内容：资料 / 装扮 / 钱包余额与账单 / 会员等级 / 会话设置；密文不解密\n"
              + "· 恢复是合并语义：不覆盖账号身份与已有消息，钱包与会员以云端为准\n"
              + "· 数据只存在你自己的机器，不含公网穿透、不结算、不上传密钥", 11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 12);
        box.addView(note, nlp);
        refreshLocal();
        test();
    }

    private View opBtn(String label, View.OnClickListener click) {
        TextView t = UiKit.text(this, label, 13, UiKit.BG_DEEP);
        t.setGravity(android.view.Gravity.CENTER);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setBackground(UiKit.gradient(UiKit.CYAN, UiKit.BLUE, 12, this));
        t.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(UiKit.dp(this, 4), UiKit.dp(this, 10), UiKit.dp(this, 4), UiKit.dp(this, 4));
        t.setLayoutParams(lp);
        t.setOnClickListener(click);
        UiKit.press(t);
        return t;
    }

    /** 1.0.35：不再 recreate()（整页重建必然闪一下），只同步行值并局部重扫外观 */
    private void softRefresh() {
        try {
            UiKit.updateRowValue(getWindow().getDecorView(), "包含聊天消息",
                    com.yuegchat.app.net.CloudSync.includeMessages(this) ? "已开启" : "已关闭");
            com.yuegchat.app.core.UiEngine.repaint(this);
            com.yuegchat.app.yec.YecStore.get().commit(
                    com.yuegchat.app.yec.YecStore.APPEARANCE);
        } catch (Throwable ignored) {}
    }

    private void refreshLocal() {
        long last = CloudSync.prefs(this).getLong("last_backup", 0);
        long rest = CloudSync.prefs(this).getLong("last_restore", 0);
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
        tvLocal.setText("本机：上次上传 " + (last > 0 ? f.format(new Date(last)) : "从未")
                + " · 上次恢复 " + (rest > 0 ? f.format(new Date(rest)) : "从未")
                + " · 消息" + (CloudSync.includeMessages(this) ? "含" : "不含"));
    }

    private void test() {
        if (CloudSync.host(this).isEmpty()) {
            tvStatus.setText("未配置云端地址 · 先启动 cloud_server.py 再填地址");
            return;
        }
        tvStatus.setText("正在连接 " + CloudSync.host(this) + " …");
        CloudSync.status(this, new CloudSync.Callback() {
            @Override public void onResult(boolean ok, String msg, JSONObject d) {
                tvStatus.setText((ok ? "✔ " : "✘ ") + msg);
                tvStatus.setTextColor(ok ? UiKit.SUCCESS : UiKit.DANGER);
                if (ok) history();
            }
        });
    }

    private void upload() {
        tvTip.setText("正在打包并上传快照…");
        CloudSync.upload(this, new CloudSync.Callback() {
            @Override public void onResult(boolean ok, String msg, JSONObject d) {
                tvTip.setText((ok ? "✔ " : "✘ ") + msg);
                if (ok) { refreshLocal(); history(); }
            }
        });
    }

    private void restore(final String id) {
        tvTip.setText("正在从云端恢复…");
        CloudSync.restore(this, id, new CloudSync.Callback() {
            @Override public void onResult(boolean ok, String msg, JSONObject d) {
                tvTip.setText((ok ? "✔ " : "✘ ") + msg);
                if (ok) refreshLocal();
            }
        });
    }

    private void history() {
        CloudSync.history(this, new CloudSync.Callback() {
            @Override public void onResult(boolean ok, String msg, final JSONObject d) {
                historyBox.removeAllViews();
                if (!ok) {
                    historyBox.addView(UiKit.text(CloudDataActivity.this, "· " + msg, 11, UiKit.TEXT_MUTED));
                    return;
                }
                JSONArray items = d == null ? null : d.optJSONArray("items");
                if (items == null || items.length() == 0) {
                    historyBox.addView(UiKit.text(CloudDataActivity.this, "· 云端暂无快照，点「上传备份」创建第一份",
                            11, UiKit.TEXT_MUTED));
                    return;
                }
                SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
                for (int i = 0; i < Math.min(items.length(), 20); i++) {
                    final JSONObject o = items.optJSONObject(i);
                    if (o == null) continue;
                    final String id = String.valueOf(o.optLong("id", o.optInt("id", 0)));
                    LinearLayout item = UiKit.card(CloudDataActivity.this);
                    item.setPadding(UiKit.dp(CloudDataActivity.this, 12), UiKit.dp(CloudDataActivity.this, 8),
                            UiKit.dp(CloudDataActivity.this, 12), UiKit.dp(CloudDataActivity.this, 8));
                    item.addView(UiKit.text(CloudDataActivity.this,
                            "#" + id + "  ·  " + o.optString("device", "未知设备"), 13, UiKit.TEXT));
                    item.addView(UiKit.text(CloudDataActivity.this,
                            f.format(new Date(o.optLong("ts", 0))) + "  ·  "
                                    + o.optLong("size", 0) + " B  ·  "
                                    + (o.optInt("include_messages", 0) != 0 ? "含消息" : "设置/权益"),
                            11, UiKit.TEXT_MUTED));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                    lp.bottomMargin = UiKit.dp(CloudDataActivity.this, 6);
                    item.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) { restore(id); }
                    });
                    UiKit.press(item);
                    historyBox.addView(item, lp);
                }
            }
        });
    }

    @Override public void onRefresh(int type) { if (type == RefreshBus.ALL) refreshLocal(); }
}
