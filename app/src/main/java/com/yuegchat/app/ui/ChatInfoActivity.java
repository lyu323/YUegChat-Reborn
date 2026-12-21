package com.yuegchat.app.ui;

import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.ChatStore;
import com.yuegchat.app.utils.SessionManager;

/**
 * 1.0.51 · 聊天信息 / 聊天设置（QQ「聊天设置」+ 微信「聊天信息」结合）。
 *
 * 旧版右上角三点是一个列表弹窗「会话管理」：置顶/免打扰/搜索/清空/资料/云端，
 *  lacked QQ/微信那种「全屏信息页 + 开关组 + 资料卡 + 背景/投诉」的完整形态。
 * 现在改成独立全屏页，并把 YEC 可靠投递状态与 YU盾 环境结论直接放进页面，
 * 让两个系统成为聊天设置里可见、可操作的一部分（不只是后台自检里的名词）。
 */
public class ChatInfoActivity extends BaseActivity {

    public static final String EXTRA_PEER = "friend_id";
    public static final String EXTRA_NAME = "friend_name";
    public static final int REQ_CHAT_INFO = 103;
    public static final String ACT = "action";
    public static final String ACT_PROFILE = "profile";
    public static final String ACT_SEARCH = "search";
    public static final String ACT_NOTE = "note";       // 1.0.52：备注变更，聊天页刷新标题
    private static final String P_NOTE = "note_", P_COMPLAINT = "complaint_";

    private String peer, name, me;
    private LinearLayout box;
    private ChatStore chat;
    private SharedPreferences pref;
    private TextView tvYec, tvYu, tvRisk, noteSub, tvPeerEnv, tvDb;

    private static final String P_EXT = "chat_info_ext_";
    private static final String P_BG = "chat_bg_";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}
        peer = getIntent().getStringExtra(EXTRA_PEER);
        name = getIntent().getStringExtra(EXTRA_NAME);
        if (peer == null || peer.isEmpty()) { UiKit.toast(this, "会话不存在"); finish(); return; }
        if (name == null) name = peer;
        me = SessionManager.getInstance(this).getAccountId();
        chat = ChatStore.get(this);
        pref = getSharedPreferences("yuegchat_chat_info", MODE_PRIVATE);
        UiKit.Screen s = UiKit.screen(this, "聊天信息", "会话设置 · YEC 链路与 YU盾 环境结论");
        box = s.box;
        build();
    }

    private void build() {
        // ① 资料卡（微信「聊天信息」头像区 + QQ「发起群聊」）
        LinearLayout card = UiKit.card(this);
        card.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView av = UiKit.text(this, "👤", 24, com.yuegchat.app.yec.YecUiContract.BACK);
        av.setGravity(Gravity.CENTER);
        av.setBackground(UiKit.round(
                com.yuegchat.app.yec.YecUiContract.tintOf("back"), 22, this));
        int avsz = UiKit.dp(this, 44);
        top.addView(av, new LinearLayout.LayoutParams(avsz, avsz));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(UiKit.dp(this, 12), 0, 0, 0);
        names.addView(UiKit.text(this, name, 15, UiKit.TEXT));
        names.addView(UiKit.text(this, "账号 " + peer, 10, UiKit.TEXT_FAINT));
        top.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView add = UiKit.text(this, "＋", 24, com.yuegchat.app.yec.YecUiContract.OK);
        add.setPadding(UiKit.dp(this, 8), 0, UiKit.dp(this, 4), 0);
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiKit.toast(ChatInfoActivity.this, "发起群聊");
                UiKit.go(ChatInfoActivity.this, com.yuegchat.app.ui.GroupCenterActivity.class);
            }
        });
        top.addView(add);
        card.addView(top);
        // 1.0.52：账号一键复制（YEC UI 契约记分发事件）
        TextView copyAcc = UiKit.text(this, "复制账号 ›", 11,
                com.yuegchat.app.yec.YecUiContract.BACK);
        copyAcc.setPadding(0, UiKit.dp(this, 8), 0, 0);
        copyAcc.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.yec.YecUiContract.noteAction("copy");
                UiKit.copy(ChatInfoActivity.this, "账号", peer);
            }
        });
        card.addView(copyAcc);
        box.addView(card);

        box.addView(UiKit.section(this, "会话"));

        // ② 查找聊天记录（QQ/微信共同首项）
        LinearLayout rowSearch = UiKit.iconRow(this, "查找聊天记录", "图片、视频、文件与文字", "›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { askSearch(); }
                });
        tintRow(rowSearch, "media"); box.addView(rowSearch);

        // 1.0.52：本会话媒体统计 + 文件传输入口（不是空壳，直接查 messages 表）
        LinearLayout rowMedia = UiKit.iconRow(this, "图片、视频与文件",
                "本会话媒体 " + countMedia() + " 条 · 分块 64KB 认证", "打开 ›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        com.yuegchat.app.yec.YecUiContract.noteAction("file");
                        UiKit.go(ChatInfoActivity.this, com.yuegchat.app.ui.FileTransferActivity.class);
                    }
                });
        tintRow(rowMedia, "file"); box.addView(rowMedia);

        // 1.0.52：会话备注（本地偏好，聊天页标题实时读取）
        LinearLayout rowNote = UiKit.iconRow(this, "设置备注",
                "当前：" + noteOf(this, peer), "编辑 ›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { askNote(); }
                });
        tintRow(rowNote, "more"); box.addView(rowNote);
        try { noteSub = (TextView) rowNote.findViewById(com.yuegchat.app.R.id.row_sub); }
        catch (Throwable ignored) {}

        // 1.0.54：设备环境共享（YEC×YU盾）——显示对方环境、root 高危提醒
        LinearLayout rowShare = UiKit.iconRow(this, "设备环境共享",
                "自动共享已开启 · 无需手动发送，收发均不落聊天界面", "立即同步 ›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        boolean ok = com.yuegchat.app.yec.YecDeviceShare.shareTo(
                                ChatInfoActivity.this, peer);
                        UiKit.toast(ChatInfoActivity.this, ok
                                ? "已立即同步本机环境结论（平时自动共享）"
                                : "同步报文生成失败");
                        refreshStatus();
                    }
                });
        tintRow(rowShare, "share"); box.addView(rowShare);
        LinearLayout envCard = UiKit.card(this);
        envCard.setOrientation(LinearLayout.VERTICAL);
        envCard.addView(cardTitle("对方设备环境", com.yuegchat.app.yec.YecUiContract.CLOUD));
        tvPeerEnv = cardBody("", com.yuegchat.app.yec.YecUiContract.OK);
        tvPeerEnv.setMaxLines(6);
        envCard.addView(tvPeerEnv);
        box.addView(envCard);

        box.addView(UiKit.section(this, "会话开关"));

        // ③ 开关组（微信「消息免打扰/置顶/提醒」+ QQ「特别关心/隐藏会话/自动下载」）
        box.addView(switchRow("消息免打扰", "开启后新消息不弹通知", chat.muted(peer),
                new OnToggle() { @Override public void on(boolean v) {
                    chat.setMuted(peer, v); UiKit.toast(ChatInfoActivity.this, v ? "已开启免打扰" : "已关闭免打扰");
                }}));
        box.addView(switchRow("置顶聊天", "会话列表保持最前", chat.pinned(peer),
                new OnToggle() { @Override public void on(boolean v) {
                    chat.setPinned(peer, v); UiKit.toast(ChatInfoActivity.this, v ? "已置顶" : "已取消置顶");
                }}));
        box.addView(switchRow("提醒（特别关心）", "重要消息独立提示", flag("special", false),
                new OnToggle() { @Override public void on(boolean v) { setFlag("special", v); }}));
        box.addView(switchRow("隐藏会话", "不在会话列表显示", flag("hidden", false),
                new OnToggle() { @Override public void on(boolean v) { setFlag("hidden", v); }}));
        box.addView(switchRow("接收文件后自动下载", "媒体分块 64KB 校验后落本地", flag("autodl", false),
                new OnToggle() { @Override public void on(boolean v) { setFlag("autodl", v); }}));

        LinearLayout rowNotify = UiKit.iconRow(this, "消息通知设置",
                "通知预览、提示音等 · " + (UiKit.notificationGranted(this) ? "通知已授权" : "通知未授权"), "›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        com.yuegchat.app.yec.YecUiContract.noteAction("notify");
                        UiKit.go(ChatInfoActivity.this, com.yuegchat.app.ui.SettingsActivity.class);
                    }
                });
        tintRow(rowNotify, "notify"); box.addView(rowNotify);
        LinearLayout rowBg = UiKit.iconRow(this, "设置当前聊天背景", "仅本会话生效，跟随 YEC 静态主题", "›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { askBackground(); }
                });
        tintRow(rowBg, "cloud"); box.addView(rowBg);
        LinearLayout rowProfile = UiKit.iconRow(this, "查看对方资料", "资料卡头像/昵称由 YEC 同步", "›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        sendResult(ACT_PROFILE); finish();
                    }
                });
        tintRow(rowProfile, "back"); box.addView(rowProfile);
        LinearLayout rowCloud = UiKit.iconRow(this, "云端数据", "把会话设置与权益快照同步到自己的后端", "›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        com.yuegchat.app.core.Nav.go(ChatInfoActivity.this, "云端数据");
                    }
                });
        tintRow(rowCloud, "cloud"); box.addView(rowCloud);

        box.addView(UiKit.section(this, "YEC 链路 / YU盾 环境"));
        // 1.0.53 层次优化：旧版三行长文本叠成一坨青/橙文字（图二"深沉"问题），
        // 现在分成三张带标题色的卡片，默认两行摘要、点击展开详情。
        final LinearLayout yecCard = UiKit.card(this);
        yecCard.setOrientation(LinearLayout.VERTICAL);
        yecCard.addView(cardTitle("YEC 可靠投递", com.yuegchat.app.yec.YecUiContract.BACK));
        tvYec = cardBody("", com.yuegchat.app.yec.YecUiContract.BACK);
        yecCard.addView(tvYec);
        yecCard.addView(expandToggle(yecCard, tvYec));
        box.addView(yecCard);

        final LinearLayout yuCard = UiKit.card(this);
        yuCard.setOrientation(LinearLayout.VERTICAL);
        yuCard.addView(cardTitle("YU盾 环境结论", com.yuegchat.app.yec.YecUiContract.MORE));
        tvYu = cardBody("", UiKit.TEXT_MUTED);
        yuCard.addView(tvYu);
        yuCard.addView(expandToggle(yuCard, tvYu));
        box.addView(yuCard);

        // 1.0.54：本地 SQL 与其它本地库纳入 YEC×YU盾 校验（root 篡改可见）
        final LinearLayout dbCard = UiKit.card(this);
        dbCard.setOrientation(LinearLayout.VERTICAL);
        dbCard.addView(cardTitle("本地数据库校验（YEC × YU盾）",
                com.yuegchat.app.yec.YecUiContract.MEDIA));
        tvDb = cardBody("", com.yuegchat.app.yec.YecUiContract.OK);
        tvDb.setMaxLines(4);
        dbCard.addView(tvDb);
        LinearLayout dbBtns = new LinearLayout(this);
        dbBtns.setOrientation(LinearLayout.HORIZONTAL);
        TextView rebase = UiKit.text(this, "重新建立校验基线 ›", 10,
                com.yuegchat.app.yec.YecUiContract.BACK);
        rebase.setPadding(0, UiKit.dp(this, 6), UiKit.dp(this, 16), 0);
        rebase.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.yec.YecDbGuard.rebaselineByUser(ChatInfoActivity.this);
                UiKit.toast(ChatInfoActivity.this, "已重建本机库校验基线");
                refreshStatus();
            }
        });
        dbBtns.addView(rebase);
        TextView restore = UiKit.text(this, "立即从可信快照复原 ›", 10,
                com.yuegchat.app.yec.YecUiContract.MEDIA);
        restore.setPadding(0, UiKit.dp(this, 6), 0, 0);
        restore.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int n = com.yuegchat.app.yec.YecDbGuard.restoreFromSnapshot(ChatInfoActivity.this);
                UiKit.toast(ChatInfoActivity.this, n >= 0
                        ? "已复原 " + n + " 行并重建基线" : "无可用可信快照");
                refreshStatus();
            }
        });
        dbBtns.addView(restore);
        dbCard.addView(dbBtns);
        box.addView(dbCard);

        final LinearLayout contractCard = UiKit.card(this);
        contractCard.setOrientation(LinearLayout.VERTICAL);
        contractCard.addView(cardTitle("YEC UI 契约 / 风险提示",
                com.yuegchat.app.yec.YecUiContract.CLOUD));
        tvRisk = cardBody("", com.yuegchat.app.yec.YecUiContract.FAIL);
        contractCard.addView(tvRisk);
        contractCard.addView(expandToggle(contractCard, tvRisk));
        box.addView(contractCard);

        TextView sync = UiKit.primaryButton(this, "立即同步补投（上线握手）",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        com.yuegchat.app.yec.MessageReliability.sync(ChatInfoActivity.this, peer);
                        UiKit.toast(ChatInfoActivity.this, "已发起上线同步，请稍候刷新会话");
                        refreshStatus();
                    }
                });
        // 与聊天页发送按钮同一套契约渐变，不再是一块孤立的亮蓝色
        try { sync.setBackground(UiKit.gradient(
                com.yuegchat.app.yec.YecUiContract.MEDIA,
                com.yuegchat.app.yec.YecUiContract.ATTACH, 12, this)); }
        catch (Throwable ignored) {}
        box.addView(sync);
        box.addView(UiKit.iconRow(this, "YU盾 防护报告", "设备与环境结论，不阻断业务", "›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        UiKit.go(ChatInfoActivity.this, com.yuegchat.app.yushield.YuShieldActivity.class);
                    }
                }));

        box.addView(UiKit.section(this, "管理"));
        LinearLayout rowClear = UiKit.iconRow(this, "清空聊天记录", "只删本机记录，不影响好友关系", "›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { confirmClear(); }
                });
        tintRow(rowClear, "more"); box.addView(rowClear);
        LinearLayout rowComplaint = UiKit.iconRow(this, "投诉 / 举报", "本机留痕，不上传聊天内容", "›",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { askComplaint(); }
                });
        tintRow(rowComplaint, "video"); box.addView(rowComplaint);
        String appVer;
        try { appVer = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Throwable t) { appVer = "1.0.53"; }
        TextView tail = UiKit.text(this,
                "YUegChat " + appVer + " · " + com.yuegchat.app.yec.Yec.VERSION
                        + " · " + com.yuegchat.app.yushield.YuShield.VERSION
                        + " · " + com.yuegchat.app.yec.YecDisplayName.status()
                        + " · 聊天/钱包/好友统一走 YEC 可靠投递",
                10, UiKit.TEXT_FAINT);
        tail.setPadding(0, UiKit.dp(this, 16), 0, UiKit.dp(this, 8));
        box.addView(tail);
        refreshStatus();
    }

    /** 卡片标题：色点 + 名称，层次一眼可分 */
    private TextView cardTitle(String s, int color) {
        TextView t = UiKit.text(this, "● " + s, 13, color);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, UiKit.dp(this, 6));
        return t;
    }

    private TextView cardBody(String s, int color) {
        TextView t = UiKit.text(this, s, 10, color);
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    /** 展开 / 收起详情：默认两行摘要，不把长状态刷满整屏 */
    private TextView expandToggle(LinearLayout card, final TextView body) {
        final TextView t = UiKit.text(this, "展开详情 ›", 10,
                com.yuegchat.app.yec.YecUiContract.BACK);
        t.setPadding(0, UiKit.dp(this, 6), 0, 0);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean open = body.getMaxLines() > 2;
                body.setMaxLines(open ? 2 : 20);
                t.setText(open ? "展开详情 ›" : "收起 ‹");
            }
        });
        return t;
    }

    private void refreshStatus() {
        if (tvYec != null) try {
            tvYec.setText(com.yuegchat.app.yec.MessageReliability.status(this));
        } catch (Throwable t) { tvYec.setText("YEC 可靠投递 · 状态不可读"); }
        try {
            com.yuegchat.app.yushield.YuShield y =
                    com.yuegchat.app.yushield.YuShield.get();
            int c = com.yuegchat.app.yushield.YuShieldPolicy.levelColor(y.level());
            if (tvYu != null) {
                tvYu.setText("YU盾 · " + y.status());
                tvYu.setTextColor(c);
            }
            if (tvRisk != null) {
                tvRisk.setText(com.yuegchat.app.yec.YecUiContract.status()
                        + "\n" + com.yuegchat.app.voip.VoipManager.get().modeStatus()
                        + "\n" + com.yuegchat.app.voip.VoipVideoEngine.statusOf()
                        + "\n" + com.yuegchat.app.core.YecPlatformCompat.status()
                        + (y.abnormal()
                            ? "\n" + (y.rooted()
                                ? "高危环境 root：通话/转账建议在可信设备上进行"
                                : "设备环境异常，通话/转账建议在可信设备上进行")
                            : "\n环境正常 · 两系统联动只提示不阻断业务"));
                tvRisk.setTextColor(y.abnormal() ? c
                        : com.yuegchat.app.yec.YecUiContract.OK);
            }
        } catch (Throwable t) { if (tvYu != null) tvYu.setText("YU盾 · 状态不可读"); }
        // 1.0.54：对端环境 + 本地库校验结论实时刷新
        if (tvPeerEnv != null) try {
            String sum = com.yuegchat.app.yec.YecDeviceShare.summary(this, peer);
            tvPeerEnv.setText(sum);
            tvPeerEnv.setTextColor(com.yuegchat.app.yec.YecDeviceShare.color(this, peer));
        } catch (Throwable ignored) {}
        if (tvDb != null) try {
            com.yuegchat.app.core.AppExecutors.io(new Runnable() {
                @Override public void run() {
                    try { com.yuegchat.app.yec.YecDbGuard.verify(
                            com.yuegchat.app.App.app()); } catch (Throwable ignored) {}
                }
            });
            String hist = com.yuegchat.app.yec.YecDbGuard.history(this);
            tvDb.setText(com.yuegchat.app.yec.YecDbGuard.verdict(this)
                    + "\n" + com.yuegchat.app.yec.YecDbGuard.status()
                    + "\n最近处置：" + (com.yuegchat.app.yec.YecDbGuard.lastAction(this).isEmpty()
                            ? "无" : com.yuegchat.app.yec.YecDbGuard.lastAction(this))
                    + "\n追溯历史：" + hist.split("\n")[0]);
            tvDb.setTextColor(com.yuegchat.app.yec.YecDbGuard.violated(this)
                    ? com.yuegchat.app.yec.YecUiContract.FAIL
                    : com.yuegchat.app.yec.YecUiContract.OK);
        } catch (Throwable ignored) {}
    }

    /** 1.0.52：行右侧值染色，让不同功能一眼可分（页内统一走 YEC UI 契约） */
    private void tintRow(LinearLayout row, String action) {
        try {
            TextView v = (TextView) row.findViewById(com.yuegchat.app.R.id.row_value);
            if (v != null) v.setTextColor(com.yuegchat.app.yec.YecUiContract.colorOf(action));
            if (row.getChildCount() > 0 && row.getChildAt(0) instanceof android.widget.ImageView)
                ((android.widget.ImageView) row.getChildAt(0)).setColorFilter(
                        com.yuegchat.app.yec.YecUiContract.colorOf(action),
                        android.graphics.PorterDuff.Mode.SRC_IN);
        } catch (Throwable ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        // 进入聊天信息页也顺带做一次定向上线同步（3 系统统一入口）
        try { com.yuegchat.app.yec.MessageReliability.sync(this, peer); }
        catch (Throwable ignored) {}
        refreshStatus();
    }

    // ---------------- 开关 / 背景 / 搜索 / 清空 / 投诉 ----------------

    private interface OnToggle { void on(boolean v); }

    private LinearLayout switchRow(String title, String sub, boolean on, final OnToggle cb) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBackground(UiKit.round(UiKit.C_1C2333, 12, this));
        int p = UiKit.dp(this, 12);
        l.setPadding(p, UiKit.dp(this, 10), p, UiKit.dp(this, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = UiKit.dp(this, 6);
        l.setLayoutParams(lp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(UiKit.text(this, title, 14, UiKit.TEXT));
        if (sub != null && !sub.isEmpty()) texts.addView(UiKit.text(this, sub, 10, UiKit.TEXT_FAINT));
        l.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(on);
        sw.setText("");
        sw.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { try { cb.on(((Switch) v).isChecked()); }
                catch (Throwable ignored) {} }
        });
        l.addView(sw);
        return l;
    }

    private boolean flag(String k, boolean def) { return pref.getBoolean(P_EXT + peer + "_" + k, def); }
    private void setFlag(String k, boolean v) {
        pref.edit().putBoolean(P_EXT + peer + "_" + k, v).apply();
        RefreshBus.emit(RefreshBus.MESSAGE);
    }
    /** 供 ChatActivity 读取本会话背景色，0 表示使用默认 */
    public static int backgroundOf(android.content.Context c, String peer) {
        try {
            return c.getSharedPreferences("yuegchat_chat_info", android.content.Context.MODE_PRIVATE)
                    .getInt(P_BG + peer, 0);
        } catch (Throwable t) { return 0; }
    }

    /** 供 ChatActivity 读取会话备注；空串表示用好友名 */
    public static String noteOf(android.content.Context c, String peer) {
        return com.yuegchat.app.yec.YecDisplayName.note(c, peer);
    }

    /** 1.0.53：隐藏会话开关供主会话列表读取（全局会话设置同源） */
    public static boolean hiddenOf(android.content.Context c, String peer) {
        try {
            return c.getSharedPreferences("yuegchat_chat_info", android.content.Context.MODE_PRIVATE)
                    .getBoolean(P_EXT + peer + "_hidden", false);
        } catch (Throwable t) { return false; }
    }

    private void askNote() {
        final EditText et = new EditText(this);
        et.setHint("输入备注名（仅本机）");
        et.setText(noteOf(this, peer));
        et.setTextColor(UiKit.TEXT); et.setHintTextColor(UiKit.TEXT_MUTED);
        et.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
        et.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 8), UiKit.dp(this, 16), 0);
        wrap.addView(et, new LinearLayout.LayoutParams(-1, -2));
        new CyberBuilder(this).setTitle("设置备注").setView(wrap)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String v = et.getText() == null ? "" : et.getText().toString().trim();
                        // 1.0.53：统一走全局显示名门面（写偏好 + 全 App 刷新 + YEC 版本事件）
                        com.yuegchat.app.yec.YecDisplayName.setNote(
                                ChatInfoActivity.this, peer, v);
                        UiKit.toast(ChatInfoActivity.this, "备注已保存");
                        sendResult(ACT_NOTE);
                        if (noteSub != null) noteSub.setText("当前：" + v);  // 局部刷新，不重建整页
                    }
                }).setNegativeButton("取消", null).show();
    }

    /** 统计本会话的媒体消息条数（YECF1 元数据信封 / 媒体占位） */
    private int countMedia() {
        Cursor c = null;
        try {
            c = DatabaseHelper.getInstance(this).getReadableDatabase().rawQuery(
                    "SELECT content FROM " + DatabaseHelper.TABLE_MESSAGES
                            + " WHERE (sender_id=? AND receiver_id=?) OR (sender_id=? AND receiver_id=?)",
                    new String[]{me, peer, peer, me});
            int n = 0;
            while (c != null && c.moveToNext()) {
                String s = c.getString(0);
                if (s == null) continue;
                if (s.startsWith("YECF1:") || s.startsWith("[图片]")
                        || s.startsWith("[视频]") || s.startsWith("[文件]")) n++;
            }
            return n;
        } catch (Throwable t) { return 0; }
        finally { try { if (c != null) c.close(); } catch (Throwable ignored) {} }
    }

    private void askBackground() {
        final String[] labels = {"默认深色", "深蓝", "墨绿", "暖灰", "紫灰"};
        final int[] colors = {0, 0xFF0E1830, 0xFF0F2018, 0xFF1C1A18, 0xFF1A1428};
        new CyberBuilder(this).setTitle("设置当前聊天背景")
                .setItems(labels, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        pref.edit().putInt(P_BG + peer, colors[w]).apply();
                        UiKit.toast(ChatInfoActivity.this, "已设置：" + labels[w]);
                        RefreshBus.emit(RefreshBus.MESSAGE);
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void askSearch() {
        final EditText et = new EditText(this);
        et.setHint("输入关键字");
        et.setTextColor(UiKit.TEXT); et.setHintTextColor(UiKit.TEXT_MUTED);
        et.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
        et.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10), UiKit.dp(this, 12), UiKit.dp(this, 10));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 8), UiKit.dp(this, 16), 0);
        wrap.addView(et, new LinearLayout.LayoutParams(-1, -2));
        new CyberBuilder(this).setTitle("查找聊天记录").setView(wrap)
                .setPositiveButton("搜索", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String key = et.getText() == null ? "" : et.getText().toString().trim();
                        if (key.isEmpty()) { UiKit.toast(ChatInfoActivity.this, "请输入关键字"); return; }
                        int n = countMatch(key);
                        UiKit.toast(ChatInfoActivity.this, "本会话匹配 " + n + " 条（密文不参与明文检索）");
                    }
                }).setNegativeButton("回到会话搜索", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        sendResult(ACT_SEARCH); finish();
                    }
                }).show();
    }

    /** 只统计已落库的明文可见文本条数；YEC1V 密文不解密做全文检索（避免把密钥拉进 UI 层） */
    private int countMatch(String key) {
        Cursor c = null;
        try {
            DatabaseHelper db = DatabaseHelper.getInstance(this);
            c = db.getReadableDatabase().rawQuery(
                    "SELECT content FROM " + DatabaseHelper.TABLE_MESSAGES
                            + " WHERE (sender_id=? AND receiver_id=?) OR (sender_id=? AND receiver_id=?)",
                    new String[]{me, peer, peer, me});
            int n = 0;
            while (c != null && c.moveToNext()) {
                String s = c.getString(0);
                if (s != null && s.contains(key)) n++;
            }
            return n;
        } catch (Throwable t) { return 0; }
        finally { try { if (c != null) c.close(); } catch (Throwable ignored) {} }
    }

    private void confirmClear() {
        new CyberBuilder(this).setTitle("清空聊天记录")
                .setMessage("只删除与 " + name + " 的本机聊天记录，不影响好友关系，不可恢复。")
                .setPositiveButton("确认清空", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        try {
                            com.yuegchat.app.yec.YecDbChain.noteWrite(
                                    ChatInfoActivity.this, "清空聊天记录");
                            DatabaseHelper.getInstance(ChatInfoActivity.this)
                                    .getWritableDatabase().delete(DatabaseHelper.TABLE_MESSAGES,
                                    "(sender_id=? AND receiver_id=?) OR (sender_id=? AND receiver_id=?)",
                                    new String[]{me, peer, peer, me});
                            RefreshBus.emit(RefreshBus.MESSAGE);
                            // 1.0.52：收件去重日志按 msgId 记，不随清记录删除 ——
                            // 保留水位可避免历史补投重新落库成重复气泡
                            UiKit.toast(ChatInfoActivity.this, "聊天记录已清空");
                        } catch (Throwable t) { UiKit.toast(ChatInfoActivity.this, "清空失败"); }
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void askComplaint() {
        new CyberBuilder(this).setTitle("投诉 / 举报")
                .setMessage("本机仅记录投诉意向，不上传聊天内容、账号或设备标识；"
                        + "如需正式处理请通过「云端数据」配置的自有后端留痕。")
                .setPositiveButton("记录意向", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        int n = pref.getInt(P_COMPLAINT + peer, 0) + 1;
                        pref.edit().putInt(P_COMPLAINT + peer, n).apply();
                        com.yuegchat.app.yec.YecUiContract.noteAction("complaint");
                        com.yuegchat.app.yec.YecStore.get().commit(
                                com.yuegchat.app.yec.YecStore.FRIEND);
                        UiKit.toast(ChatInfoActivity.this, "已本机留痕 " + n + " 次（未上传任何内容）");
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void sendResult(String act) {
        try { setResult(RESULT_OK, new Intent().putExtra(ACT, act)); }
        catch (Throwable ignored) {}
    }

    /** 自检用纯契约 */
    public static boolean selfTest() {
        return REQ_CHAT_INFO == 103 && ACT_PROFILE.equals("profile")
                && ACT_SEARCH.equals("search") && ACT_NOTE.equals("note")
                && com.yuegchat.app.yec.YecUiContract.selfTest();
    }

    public static String status() {
        return "聊天信息页 · 资料卡/查找记录/媒体统计/备注/5 开关/背景/清空/投诉留痕"
                + " · YEC 与 YU盾 状态内嵌、行项按 YEC UI 契约分色";
    }
}
