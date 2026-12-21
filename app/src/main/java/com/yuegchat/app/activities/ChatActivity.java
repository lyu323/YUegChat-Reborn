package com.yuegchat.app.activities;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.GravityCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.utils.CryptoUtils;
import com.yuegchat.app.utils.SessionManager;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.data.DataHub;

public class ChatActivity extends BaseActivity {
    private String currentAccount;
    private String friendAvatar;
    private String friendId;
    private DataHub hub;
    private String friendName;
    private EditText input;
    private LinearLayout msgLayout;
    private ScrollView scrollView;
    private Handler refreshHandler = new Handler();
    private int myBubbleColor = UiKit.C_00E5FF;
    private int myTextColor = UiKit.C_0A0E17;
    private int friendBubbleColor = UiKit.C_2A2F3D;
    private int friendTextColor = -1;
    private com.yuegchat.app.utils.ChatStore chat;
    private String pendingQuote = "";
    private String searchKey = "";
    private TextView replyHint;
    /** 1.0.52：标题视图引用，备注变更 / 回前台时局部刷新，不重建视图树 */
    private TextView titleView;
    /** 2.0.6：顶部状态副标题（在线 / 请勿打扰） */
    private TextView statusView;
    /** 1.0.42：图片 / 视频 / 文件三条独立选择入口 */
    private static final int REQ_IMAGE = 100, REQ_VIDEO = 101, REQ_FILE = 102,
            REQ_CAMERA = 104, REQ_CAMERA_PERM = 105, REQ_LOC_PERM = 106,
            /** 2.0.7：MediaProjection 屏幕共享授权 */
            REQ_SCREEN_SHARE = 107;
    /** 1.0.53：相机 EXTRA_OUTPUT 目标（FileProvider），拍摄回调按此 Uri 取原图 */
    private android.net.Uri cameraUri;
    /** 1.0.53：语音消息录制（点击开始 / 再点停止发送） */
    private android.media.MediaRecorder voiceRecorder;
    private java.io.File voiceFile;
    private boolean recording = false;
    private TextView voiceBtn;
    /** 1.0.41：消息内容指纹，未变化时不重建视图树（打字/光标不再被轮询打断） */
    private String lastMsgSignature = "";
    /** 2.0.4：QQ/微信式多选消息（合并转发 / 批量收藏 / 批量删除） */
    private boolean multiSelect = false;
    private final java.util.Map<Long, String> selected = new java.util.LinkedHashMap<Long, String>();
    private LinearLayout multiBar;
    private TextView multiHint;
    /** 简单消息行快照，避免在渲染阶段持有 Cursor */
    private static final class Row {
        boolean mine, recalled; String text, date; long ts, rowId;
        Row(boolean m, String t, long s, long r, boolean rc, String d) {
            mine = m; text = t; ts = s; rowId = r; recalled = rc; date = d;
        }
    }

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        // 2.0.10：全新 UI 架构全局接入（主题/语义色/字号，不改现有视图结构）
        try { com.yuegchat.app.design.UiV5.applyGlobal(this); } catch (Throwable ignored) {}
        super.onCreate(bundle);
        UiKit.applyImmersive(this);
        this.currentAccount = SessionManager.getInstance(this).getAccountId();
        this.hub = DataHub.get(this);
        this.chat = com.yuegchat.app.utils.ChatStore.get(this);
        this.friendId = getIntent().getStringExtra(DatabaseHelper.COL_FRIEND_ID);
        this.friendName = getIntent().getStringExtra(DatabaseHelper.COL_FRIEND_NAME);
        if (this.friendId == null) {
            // 1.0.41：旧版此时对 App.foreground()（往往是主页）调 back →
            // moveTaskToBack → 「点聊天功能就退出 App」。现在只在本页安全收尾。
            UiKit.toast(this, "会话不存在");
            com.yuegchat.app.yec.YecGuard.get().safeFinish(this, "chat.missingFriend");
            return;
        }
        loadFriendInfo();
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(UiKit.C_0A0E17);
        setContentView(linearLayout);
        buildHeader(linearLayout);
        buildMultiBar(linearLayout);
        this.scrollView = new ScrollView(this);
        LinearLayout linearLayout2 = new LinearLayout(this);
        this.msgLayout = linearLayout2;
        linearLayout2.setOrientation(1);
        this.msgLayout.setPadding(dp(12), dp(10), dp(12), dp(10));
        this.scrollView.addView(this.msgLayout);
        linearLayout.addView(this.scrollView, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        buildInputBar(linearLayout);
        chat.clearUnread(friendId);
        // 1.0.51：本会话背景（聊天信息页设置，未设置则用默认深色）
        try {
            int bg = com.yuegchat.app.ui.ChatInfoActivity.backgroundOf(this, friendId);
            if (bg != 0) { this.scrollView.setBackgroundColor(bg); this.msgLayout.setBackgroundColor(bg); }
        } catch (Throwable ignored) {}
        // 1.0.51：进聊天页立刻向该对端发上线同步，索要离线期间发给我的消息
        try { com.yuegchat.app.yec.MessageReliability.sync(this, friendId); }
        catch (Throwable ignored) {}
        String draft = chat.draft(friendId);
        if (draft != null && !draft.isEmpty() && this.input != null) this.input.setText(draft);
        loadMessages();
        // 2.0.9：轮询改 5s 且由 onResume/onPause 门控（页面不可见时零轮询）；
        // 配合 prepareMessages 的滚动摘要签名，消除每轮全量字符串分配 → 30~60s GC/LMK 根治
        startPolling();
    }

    private void buildHeader(LinearLayout linearLayout) {
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setPadding(dp(12), dp(36), dp(12), dp(10));
        linearLayout2.setGravity(16);
        linearLayout2.setBackgroundColor(UiKit.C_141A26);
        TextView textView = new TextView(this);
        textView.setText("←");
        textView.setTextColor(com.yuegchat.app.yec.YecUiContract.BACK);
        textView.setTextSize(22.0f);
        textView.setPadding(dp(8), 0, dp(10), 0);
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ChatActivity$$ExternalSyntheticLambda4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ChatActivity.this.m41lambda$buildHeader$0$comyuegchatappactivitiesChatActivity(view);
            }
        });
        linearLayout2.addView(textView);
        View makeAvatar = makeAvatar(dp(38), this.friendId);
        makeAvatar.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ChatActivity$$ExternalSyntheticLambda5
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ChatActivity.this.m42lambda$buildHeader$1$comyuegchatappactivitiesChatActivity(view);
            }
        });
        linearLayout2.addView(makeAvatar);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        linearLayout3.setPadding(dp(10), 0, 0, 0);
        TextView textView2 = new TextView(this);
        this.titleView = textView2;
        String str = displayTitle();
        textView2.setText(str);
        textView2.setTextColor(-1);
        textView2.setTextSize(15.0f);
        textView2.setTypeface(null, 1);
        linearLayout3.addView(textView2);
        TextView textView3 = new TextView(this);
        statusView = textView3;
        textView3.setText(dndOn() ? "请勿打扰 ›" : "在线");
        textView3.setTextColor(com.yuegchat.app.yec.YecUiContract.OK);
        textView3.setTextSize(11.0f);
        linearLayout3.addView(textView3);
        linearLayout2.addView(linearLayout3, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView4 = new TextView(this);
        textView4.setText("📞");
        textView4.setTextColor(com.yuegchat.app.yec.YecUiContract.VOICE);
        textView4.setTextSize(18.0f);
        textView4.setGravity(android.view.Gravity.CENTER);
        textView4.setBackground(UiKit.round(
                com.yuegchat.app.yec.YecUiContract.tintOf("voice"), 16, this));
        int ib = dp(32);
        textView4.setLayoutParams(new LinearLayout.LayoutParams(ib, ib));
        textView4.setPadding(dp(4), 0, dp(4), 0);
        textView4.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ChatActivity$$ExternalSyntheticLambda6
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ChatActivity.this.m43lambda$buildHeader$2$comyuegchatappactivitiesChatActivity(view);
            }
        });
        linearLayout2.addView(textView4);
        TextView textView5 = new TextView(this);
        textView5.setText("📹");
        textView5.setTextColor(com.yuegchat.app.yec.YecUiContract.VIDEO);
        textView5.setTextSize(18.0f);
        textView5.setGravity(android.view.Gravity.CENTER);
        textView5.setBackground(UiKit.round(
                com.yuegchat.app.yec.YecUiContract.tintOf("video"), 16, this));
        textView5.setLayoutParams(new LinearLayout.LayoutParams(ib, ib));
        LinearLayout.LayoutParams lp5 = (LinearLayout.LayoutParams) textView5.getLayoutParams();
        lp5.leftMargin = dp(6); lp5.rightMargin = dp(6);
        textView5.setPadding(dp(4), 0, dp(4), 0);
        textView5.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ChatActivity$$ExternalSyntheticLambda7
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ChatActivity.this.m44lambda$buildHeader$3$comyuegchatappactivitiesChatActivity(view);
            }
        });
        linearLayout2.addView(textView5);
        TextView more = new TextView(this);
        more.setText("⋮");
        more.setTextSize(22.0f);
        more.setTextColor(com.yuegchat.app.yec.YecUiContract.MORE);
        more.setGravity(android.view.Gravity.CENTER);
        more.setBackground(UiKit.round(
                com.yuegchat.app.yec.YecUiContract.tintOf("more"), 16, this));
        more.setLayoutParams(new LinearLayout.LayoutParams(ib, ib));
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showChatMenu(); }
        });
        linearLayout2.addView(more);
        linearLayout.addView(linearLayout2);
    }

    /* renamed from: lambda$buildHeader$0$com-yuegchat-app-activities-ChatActivity, reason: not valid java name */
    public /* synthetic */ void m41lambda$buildHeader$0$comyuegchatappactivitiesChatActivity(View view) {
        com.yuegchat.app.ui.UiKit.back(ChatActivity.this);
    }

    /* renamed from: lambda$buildHeader$1$com-yuegchat-app-activities-ChatActivity, reason: not valid java name */
    public /* synthetic */ void m42lambda$buildHeader$1$comyuegchatappactivitiesChatActivity(View view) {
        showFriendProfile();
    }

    /* renamed from: lambda$buildHeader$2$com-yuegchat-app-activities-ChatActivity, reason: not valid java name */
    public /* synthetic */ void m43lambda$buildHeader$2$comyuegchatappactivitiesChatActivity(View view) {
        startVoip(false);
    }

    /* renamed from: lambda$buildHeader$3$com-yuegchat-app-activities-ChatActivity, reason: not valid java name */
    public /* synthetic */ void m44lambda$buildHeader$3$comyuegchatappactivitiesChatActivity(View view) {
        startVoip(true);
    }

    /**
     * 1.0.52 修复「点击语音通话跳转到加密通话（会话）」：
     * 旧版 📞/📹 与面板通话格都跳 SecureCallActivity（端到端加密消息页，标题"加密通话"），
     * 不是真正的通话界面。现在统一走 VoipManager 主叫信令 + VoipCallActivity 三态通话页，
     * 语音/视频分别带 video 标识，且经 YEC UI 契约记分发事件、YU盾 结论只提示不阻断。
     */
    private void startVoip(boolean video) {
        try {
            com.yuegchat.app.yec.YecUiContract.noteAction(video ? "video" : "voice");
            com.yuegchat.app.yushield.YuShield y =
                    com.yuegchat.app.yushield.YuShield.get();
            if (y.abnormal())
                UiKit.toast(this, y.rooted()
                        ? "高危环境 root：仍可发起加密通话，建议在可信设备进行"
                        : "YU盾 提示：设备环境异常，通话建议在可信设备进行");
            com.yuegchat.app.voip.VoipManager.get().startCall(this, friendId, video);
            com.yuegchat.app.yec.YecStore.get().commit(
                    com.yuegchat.app.yec.YecTopic.IM_DELIVERY);
        } catch (Throwable t) { UiKit.toast(this, "发起加密通话失败"); }
    }

    /**
     * 1.0.53：位置格发「真实当前位置」。
     * 旧版只把局域网 IP 拼成一句话（不是位置、打不开地图），用户反馈"无法发送当前位置"。
     * 现在走 YecLocation 取 GPS/网络/被动最近定位，卡片带 geo: 可点开系统地图；
     * 无权限时先申请，无定位时如实回退近场地址并标注「非 GPS」，绝不伪造坐标。
     */
    private void sendLocation() {
        if (!com.yuegchat.app.yec.YecLocation.hasPermission(this)) {
            try {
                requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                        android.Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOC_PERM);
                UiKit.toast(this, "请授予定位权限后自动发送当前位置");
            } catch (Throwable t) { UiKit.toast(this, "定位权限申请失败"); }
            return;
        }
        // 1.0.57：定位 + 逆地理编码是可能的网络阻塞操作，一律投 IO 线程；
        // 主线程只负责发卡片与刷新，避免「发位置」卡顿甚至被系统判 ANR
        try {
            com.yuegchat.app.core.AppExecutors.io(new Runnable() {
                @Override public void run() {
                    try {
                        com.yuegchat.app.yec.YecLocation.Fix fix =
                                com.yuegchat.app.yec.YecLocation
                                        .withAddress(ChatActivity.this,
                                                com.yuegchat.app.yec.YecLocation
                                                        .current(ChatActivity.this));
                        String title = fix.place.isEmpty() ? "当前位置" : fix.place;
                        String sub = (fix.addr.isEmpty() ? "" : fix.addr + " · ") + fix.label;
                        final String body = com.yuegchat.app.yec.YecChatCard.encode(
                                com.yuegchat.app.yec.YecChatCard.T_LOCATION,
                                title, sub, fix.geo, 0L);
                        final boolean gps = fix.gps;
                        com.yuegchat.app.core.AppExecutors.main(new Runnable() {
                            @Override public void run() {
                                try {
                                    if (body.isEmpty()) { UiKit.toast(ChatActivity.this, "位置信息生成失败"); return; }
                                    long r = com.yuegchat.app.yec.YecSend.submit(
                                            ChatActivity.this, friendId, body);
                                    UiKit.toast(ChatActivity.this,
                                            r < 0 ? "位置发送失败（本机加密不可用）"
                                                    : (gps ? "已发送当前位置（GPS）"
                                                            : "已发送近场地址（非 GPS 回退）"));
                                    lastMsgSignature = ""; loadMessages();
                                    com.yuegchat.app.yec.YecUiContract.noteAction("location");
                                } catch (Throwable t) { UiKit.toast(ChatActivity.this, "位置发送失败"); }
                            }
                        });
                    } catch (Throwable t) {
                        com.yuegchat.app.core.AppExecutors.main(new Runnable() {
                            @Override public void run() { UiKit.toast(ChatActivity.this, "位置发送失败"); }
                        });
                    }
                }
            });
        } catch (Throwable t) { UiKit.toast(this, "位置发送失败"); }
    }

    /**
     * 1.0.53：聊天内发红包 / 转账（微信 QQ 式）。
     * 旧版点这两格只是跳钱包页，会话里没有任何卡片；现在在会话内填金额+祝福语，
     * 资金动作走 TransferLedger.submit（扣款 + 在途台账 + ACK 补投 + 24h 冲正），
     * 同时在会话内落一条 YecChatCard 展示卡片，走 YecSend/ACK 台账。
     * 边界：本地记账模拟，红包=定额转账+祝福语（无拼手气/多包），无真实资金往来。
     */
    private void askChatTransfer(final boolean redpack) {
        final android.widget.EditText amount = new android.widget.EditText(this);
        amount.setHint(redpack ? "金额（元）" : "转账金额（元）");
        amount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setTextColor(UiKit.TEXT); amount.setHintTextColor(UiKit.TEXT_MUTED);
        amount.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
        amount.setPadding(dp(12), dp(10), dp(12), dp(10));
        final android.widget.EditText note = new android.widget.EditText(this);
        note.setHint(redpack ? "祝福语（如：恭喜发财）" : "备注（可选）");
        note.setText(redpack ? "恭喜发财，大吉大利" : "");
        note.setTextColor(UiKit.TEXT); note.setHintTextColor(UiKit.TEXT_MUTED);
        note.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
        note.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(12), dp(20), 0);
        f.addView(amount);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        f.addView(note, lp);
        final String title = redpack ? "发红包" : "转账";
        new com.yuegchat.app.ui.CyberBuilder(this)
                .setTitle(title + "（本地记账）")
                .setMessage("金额、祝福语会随会话卡片投递；本机扣款并登记在途台账，"
                        + "对方上线自动补投到账通知，24h 未确认自动返还。无真实资金往来。")
                .setView(f)
                .setPositiveButton("确认" + title, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        final long fen = com.yuegchat.app.utils.WalletStore
                                .parseYuan(amount.getText().toString());
                        if (fen <= 0) { UiKit.toast(ChatActivity.this, "请填写有效金额"); return; }
                        final String msg = note.getText() == null ? ""
                                : note.getText().toString().trim();
                        try {
                            com.yuegchat.app.utils.WalletSecurity.authorizeOutgoing(
                                    ChatActivity.this, fen, title + "确认", new Runnable() {
                                @Override public void run() { doChatTransfer(redpack, fen, msg); }
                            });
                        } catch (Throwable t) { doChatTransfer(redpack, fen, msg); }
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void doChatTransfer(boolean redpack, long fen, String msg) {
        String no = com.yuegchat.app.utils.TransferLedger.get(this)
                .submit(this, currentAccount, friendId, fen, msg);
        if (no.isEmpty()) { UiKit.toast(this, "余额不足或账号无效"); return; }
        String type = redpack ? com.yuegchat.app.yec.YecChatCard.T_REDPACK
                              : com.yuegchat.app.yec.YecChatCard.T_TRANSFER;
        String body = com.yuegchat.app.yec.YecChatCard.encode(type,
                redpack ? "红包" : "转账", msg.isEmpty() ? (redpack ? "恭喜发财" : "转账给你") : msg,
                no, fen);
        if (!body.isEmpty() && com.yuegchat.app.yec.YecSend.submit(this, friendId, body) >= 0) {
            UiKit.toast(this, "已" + (redpack ? "发红包" : "转账") + " ¥"
                    + com.yuegchat.app.yec.YecChatCard.yuan(fen) + "（在途 · 等待对方接收）");
        } else UiKit.toast(this, "资金动作已完成，会话卡片发送失败");
        lastMsgSignature = ""; loadMessages();
        com.yuegchat.app.yec.YecUiContract.noteAction("wallet");
        try { com.yuegchat.app.yec.YecStore.get().commit(
                com.yuegchat.app.yec.YecStore.WALLET); } catch (Throwable ignored) {}
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        boolean granted = res != null && res.length > 0
                && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (code == REQ_CAMERA_PERM) {
            if (granted) startCamera(); else { UiKit.toast(this, "相机权限被拒绝，已改为相册选择"); startPicker(REQ_IMAGE); }
        } else if (code == REQ_LOC_PERM) {
            if (granted) sendLocation();
            else UiKit.toast(this, "未授予定位权限，已回退近场地址发送");
        }
    }


    private void buildInputBar(LinearLayout linearLayout) {
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setBackgroundColor(UiKit.CARD_3);
        linearLayout2.setPadding(dp(10), dp(10), dp(10), dp(22));
        linearLayout2.setGravity(16);
        TextView textView = new TextView(this);
        textView.setText("📎");
        textView.setTextSize(20.0f);
        textView.setTextColor(com.yuegchat.app.yec.YecUiContract.ATTACH);
        textView.setGravity(android.view.Gravity.CENTER);
        textView.setBackground(UiKit.round(
                com.yuegchat.app.yec.YecUiContract.tintOf("attach"), 18, this));
        int ab = dp(38);
        textView.setLayoutParams(new LinearLayout.LayoutParams(ab, ab));
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ChatActivity$$ExternalSyntheticLambda8
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ChatActivity.this.m45lambda$buildInputBar$4$comyuegchatappactivitiesChatActivity(view);
            }
        });
        linearLayout2.addView(textView);
        // 1.0.53：微信/QQ 式输入栏补齐语音与表情两个基础入口
        voiceBtn = new TextView(this);
        voiceBtn.setText("🎤");
        voiceBtn.setTextSize(19.0f);
        voiceBtn.setTextColor(com.yuegchat.app.yec.YecUiContract.VOICE);
        voiceBtn.setGravity(android.view.Gravity.CENTER);
        voiceBtn.setBackground(UiKit.round(
                com.yuegchat.app.yec.YecUiContract.tintOf("voice"), 18, this));
        voiceBtn.setLayoutParams(new LinearLayout.LayoutParams(ab, ab));
        voiceBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleVoice(); }
        });
        linearLayout2.addView(voiceBtn);
        TextView emojiBtn = new TextView(this);
        emojiBtn.setText("😊");
        emojiBtn.setTextSize(19.0f);
        emojiBtn.setGravity(android.view.Gravity.CENTER);
        emojiBtn.setBackground(UiKit.round(
                com.yuegchat.app.yec.YecUiContract.tintOf("more"), 18, this));
        emojiBtn.setLayoutParams(new LinearLayout.LayoutParams(ab, ab));
        emojiBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showEmojiPicker(); }
        });
        linearLayout2.addView(emojiBtn);
        EditText editText = new EditText(this);
        this.input = editText;
        editText.setHint("输入消息...");
        this.input.setHintTextColor(UiKit.C_44FFFFFF);
        this.input.setTextColor(-1);
        this.input.setBackground(UiKit.round(UiKit.CARD_2, 20, this));
        this.input.setPadding(dp(16), dp(12), dp(16), dp(12));
        this.input.setSingleLine(true);
        this.input.setTextSize(14.0f);
        this.input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND
                        || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                    ChatActivity.this.sendMessage();
                    return true;
                }
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                    ChatActivity.this.restoreInputFocus();
                    return false;   // 交给系统收起键盘，但焦点与光标留在输入框
                }
                return false;
            }
        });
        linearLayout2.addView(this.input, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView2 = new TextView(this);
        textView2.setText("发送");
        textView2.setTextColor(UiKit.BG_DEEP);
        textView2.setTextSize(14.0f);
        textView2.setPadding(dp(16), dp(10), dp(16), dp(10));
        textView2.setBackground(UiKit.gradient(
                com.yuegchat.app.yec.YecUiContract.MEDIA,
                com.yuegchat.app.yec.YecUiContract.ATTACH, 18, this));
        textView2.setTypeface(null, 1);
        textView2.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ChatActivity$$ExternalSyntheticLambda9
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ChatActivity.this.m46lambda$buildInputBar$5$comyuegchatappactivitiesChatActivity(view);
            }
        });
        linearLayout2.addView(textView2);
        // 引用回复提示条：QQ/微信式「回复 xxx」状态
        replyHint = new TextView(this);
        replyHint.setTextColor(UiKit.C_00E5FF);
        replyHint.setTextSize(11.0f);
        replyHint.setPadding(dp(14), dp(6), dp(14), dp(6));
        replyHint.setBackgroundColor(UiKit.C_141A26);
        replyHint.setVisibility(View.GONE);
        replyHint.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { clearQuote(); }
        });
        linearLayout.addView(replyHint);
        linearLayout.addView(linearLayout2);
    }

    /* renamed from: lambda$buildInputBar$4$com-yuegchat-app-activities-ChatActivity, reason: not valid java name */
    public /* synthetic */ void m45lambda$buildInputBar$4$comyuegchatappactivitiesChatActivity(View view) {
        sendImageOrFile();
    }

    /* renamed from: lambda$buildInputBar$5$com-yuegchat-app-activities-ChatActivity, reason: not valid java name */
    public /* synthetic */ void m46lambda$buildInputBar$5$comyuegchatappactivitiesChatActivity(View view) {
        sendMessage();
    }

    /** 1.0.53：全局显示名门面，备注在会话/联系人/资料/通话/通知同源生效 */
    private String displayTitle() {
        return com.yuegchat.app.yec.YecDisplayName.of(this, friendId, friendName);
    }

    private void refreshTitle() {
        if (titleView != null) try { titleView.setText(displayTitle()); }
        catch (Throwable ignored) {}
    }

    private void loadFriendInfo() {
        Cursor userByAccount = DatabaseHelper.getInstance(this).getUserByAccount(this.friendId);
        if (userByAccount.moveToFirst()) {
            this.friendName = userByAccount.getString(userByAccount.getColumnIndex(DatabaseHelper.COL_USERNAME));
            this.friendAvatar = userByAccount.getString(userByAccount.getColumnIndex(DatabaseHelper.COL_AVATAR_PATH));
        }
        userByAccount.close();
    }

    @Override // androidx.appcompat.app.AppCompatActivity, androidx.fragment.app.FragmentActivity, android.app.Activity
    protected void onDestroy() {
        try { if (chat != null && input != null && friendId != null)
            chat.saveDraft(friendId, input.getText().toString()); } catch (Throwable ignored) {}
        if (recording) try { stopVoice(false); } catch (Throwable ignored) {}
        try { if (tts != null) { tts.stop(); tts.shutdown(); tts = null; } }
        catch (Throwable ignored) {}
        super.onDestroy();
        stopPolling();
        this.refreshHandler.removeCallbacksAndMessages(null);
    }

    /** 2.0.7：IO 线程准备数据 → 主线程只绘制。防止 3 秒轮询累积主线程 IO/解密导致 ANR 退出 */
    private volatile boolean loadingMessages = false;
    /** 2.0.9：页面可见才轮询，间隔 5s（原 3s 且后台不停） */
    private static final long POLL_MS = 5000L;
    private volatile boolean polling = false;
    private final Runnable pollTask = new Runnable() {
        @Override public void run() {
            if (!polling) return;
            loadMessages();
            refreshHandler.postDelayed(this, POLL_MS);
        }
    };
    private void startPolling() {
        if (polling) return;
        polling = true;
        refreshHandler.removeCallbacks(pollTask);
        refreshHandler.postDelayed(pollTask, POLL_MS);
    }
    private void stopPolling() {
        polling = false;
        try { refreshHandler.removeCallbacks(pollTask); } catch (Throwable ignored) {}
    }

    private static final class Prepared {
        java.util.List<Row> rows; String signature;
        Prepared(java.util.List<Row> r, String s) { rows = r; signature = s; }
    }

    public void loadMessages() {
        if (isFinishing() || msgLayout == null || scrollView == null) return;
        if (android.os.Build.VERSION.SDK_INT >= 17 && isDestroyed()) return;
        if (loadingMessages) return;   // 3 秒轮询与状态推送并发时不堆叠 IO 任务
        loadingMessages = true;
        com.yuegchat.app.yec.YecLifecycleContract.note("loadMessages", "AppExecutors.io");
        com.yuegchat.app.core.AppExecutors.io(new Runnable() {
            @Override public void run() {
                final Prepared prep = prepareMessages();
                com.yuegchat.app.core.AppExecutors.main(new Runnable() {
                    @Override public void run() {
                        loadingMessages = false;
                        if (isFinishing() || (android.os.Build.VERSION.SDK_INT >= 17
                                && isDestroyed()) || msgLayout == null || scrollView == null) return;
                        if (prep == null) {
                            lastMsgSignature = "";
                            try { msgLayout.addView(UiKit.text(ChatActivity.this,
                                    "消息加载异常，可下拉重试", 12, UiKit.TEXT_MUTED)); }
                            catch (Throwable ignored) {}
                            return;
                        }
                        if (prep.signature.equals(lastMsgSignature)) return;
                        lastMsgSignature = prep.signature;
                        renderRows(prep.rows);
                    }
                });
            }
        });
    }

    /** 2.0.9：滚动摘要指纹（FNV-ish），不拼接全量消息字符串，零大对象分配 */
    private static long mix(long h, long v) { return (h ^ v) * 0x100000001B3L; }
    private static long mixStr(long h, String t) {
        if (t == null) return mix(h, 0L);
        for (int i = 0; i < t.length(); i++) h = mix(h, t.charAt(i));
        return mix(h, 0xFFL);
    }

    /** 只读库 + 解密 + 内容指纹，全部在 IO 线程；绝不在主线程碰 Cursor/密码学设备 */
    private Prepared prepareMessages() {
        Cursor messages = null;
        java.util.ArrayList<Row> rows = new java.util.ArrayList<Row>();
        long sig = 0x9E3779B97F4A7C15L;
        String lastDate = "";
        SimpleDateFormat fmt = new SimpleDateFormat("MM月dd日", Locale.getDefault());
        try {
            messages = hub.messages(this.friendId);
            while (messages != null && messages.moveToNext()) {
                String sender = messages.getString(messages.getColumnIndex(DatabaseHelper.COL_SENDER_ID));
                String stored = messages.getString(messages.getColumnIndex("content"));
                long ts = messages.getLong(messages.getColumnIndex(DatabaseHelper.COL_TIMESTAMP));
                long rowId = -1;
                try { rowId = messages.getLong(messages.getColumnIndex("id")); } catch (Throwable ignored) {}
                String date = fmt.format(new Date(ts));
                boolean dateChanged = !date.equals(lastDate);
                if (dateChanged) lastDate = date;
                boolean mine = sender != null && sender.equals(this.currentAccount);
                boolean recalled = rowId >= 0 && chat.recalled(rowId);
                String text = recalled ? "消息已撤回"
                        : com.yuegchat.app.utils.MessageCodec.decodeForChat(stored, friendId);
                if (!searchKey.isEmpty() && !text.contains(searchKey)) continue;
                rows.add(new Row(mine, text, ts, rowId, recalled, dateChanged ? date : ""));
                sig = mix(sig, mine ? 1L : 2L);
                sig = mixStr(sig, text);
                sig = mix(sig, ts); sig = mix(sig, rowId);
                sig = mix(sig, recalled ? 1L : 0L);
                if (rowId >= 0) {
                    try { sig = mixStr(sig, chat.stateText(rowId));
                          sig = mixStr(sig, chat.reactions(rowId)); }
                    catch (Throwable ignored) {}
                    if (multiSelect) sig = mix(sig, selected.containsKey(rowId) ? 1L : 0L);
                }
                if (text.startsWith(com.yuegchat.app.yec.YecMedia.PREFIX)) {
                    com.yuegchat.app.yec.YecMedia.Info mi =
                            com.yuegchat.app.yec.YecMedia.decode(text);
                    if (mi == null) sig = mix(sig, 3L);
                    else if (mi.local) sig = mix(sig, 4L);
                    else sig = mix(sig,
                            com.yuegchat.app.net.YecTransfer.isPulling(mi.sha) ? 5L : 6L);
                }
                if (text.startsWith(com.yuegchat.app.yec.YecChatCard.PREFIX)) sig = mix(sig, 7L);
            }
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("ChatActivity.prepareMessages", t);
            return null;
        } finally {
            if (messages != null) try { messages.close(); } catch (Throwable ignored) {}
        }
        if (multiSelect) sig = mix(sig, selected.size());
        return new Prepared(rows, (multiSelect ? "MULTI" : "NORM") + Long.toHexString(sig));
    }

    /** 主线程：只在内容指纹变化时重建消息树，不打断输入法连接 */
    private void renderRows(java.util.List<Row> rows) {
        try {
            msgLayout.removeAllViews();
            for (Row r : rows) {
                if (!r.date.isEmpty()) addDateDivider(r.date);
                if (r.text.startsWith(com.yuegchat.app.yec.YecMedia.PREFIX)) {
                    com.yuegchat.app.yec.YecMedia.Info mi =
                            com.yuegchat.app.yec.YecMedia.decode(r.text);
                    if (mi == null) addBubble(r.mine, "[媒体信息已损坏]", r.ts, r.rowId, r.recalled);
                    else addMediaCard(r.mine, mi, r.ts);
                }
                else if (r.text.startsWith(com.yuegchat.app.yec.YecChatCard.PREFIX)) {
                    com.yuegchat.app.yec.YecChatCard.Info ci =
                            com.yuegchat.app.yec.YecChatCard.decode(r.text);
                    if (ci == null) addBubble(r.mine, "[卡片信息已损坏]", r.ts, r.rowId, r.recalled);
                    else addChatCard(r.mine, ci, r.ts, r.rowId, r.recalled);
                }
                else if (r.text.startsWith("[图片]")) addImageBubble(r.mine, "📷 图片", r.ts);
                else if (r.text.startsWith("[文件]")) addFileBubble(r.mine, "📁 文件", r.ts);
                else addBubble(r.mine, r.text, r.ts, r.rowId, r.recalled);
            }
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("ChatActivity.renderRows", t);
        }
        this.scrollView.post(new Runnable() {
            @Override public void run() {
                ChatActivity.this.m47lambda$loadMessages$6$comyuegchatappactivitiesChatActivity();
            }
        });
    }

    /* renamed from: lambda$loadMessages$6$com-yuegchat-app-activities-ChatActivity, reason: not valid java name */
    public /* synthetic */ void m47lambda$loadMessages$6$comyuegchatappactivitiesChatActivity() {
        this.scrollView.fullScroll(130);
    }

    private void addDateDivider(String str) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(UiKit.C_44FFFFFF);
        textView.setTextSize(11.0f);
        textView.setGravity(17);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = dp(12);
        layoutParams.bottomMargin = dp(8);
        this.msgLayout.addView(textView, layoutParams);
    }

    private void addBubble(boolean z, String str, long j, final long rowId, boolean recalled) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        int i = GravityCompat.END;
        linearLayout.setGravity(z ? GravityCompat.END : GravityCompat.START);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = dp(8);
        linearLayout.setLayoutParams(layoutParams);
        if (!z) {
            View makeAvatar = makeAvatar(dp(32), this.friendId);
            LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(dp(32), dp(32));
            layoutParams2.rightMargin = dp(8);
            layoutParams2.gravity = 48;
            linearLayout.addView(makeAvatar, layoutParams2);
        }
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        TextView textView = new TextView(this);
        textView.setText(str);
        // 微信/QQ 式气泡层级：我方主题色渐变 + 白字，对方深色描边卡片
        textView.setTextColor(z ? UiKit.C_FFFFFF : this.friendTextColor);
        textView.setTextSize(14.0f);
        textView.setTextIsSelectable(true);
        // 1.0.41：气泡是纯展示 TextView，禁止图标标准化改写文本/复合图标，
        // 避免主题渐变背景与选中态被打断（也是「渐变消失」的次要诱因）
        com.yuegchat.app.core.IconStamp.tagNoIcon(textView);
        if (recalled) textView.setTextColor(UiKit.C_868FB8);
        textView.setPadding(dp(14), dp(10), dp(14), dp(10));
        // 长按消息：复制 / 引用 / 撤回 / 表情回应 / 删除（QQ 微信式交互）
        if (rowId >= 0) {
            textView.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    if (multiSelect) { toggleSelected(rowId, str); return true; }
                    showBubbleMenu(rowId, z, str, j);
                    return true;
                }
            });
            textView.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (multiSelect) toggleSelected(rowId, str);
                }
            });
        }
        // 2.0.4：多选态选中高亮，像 QQ/微信一样一眼可辨
        if (multiSelect && selected.containsKey(rowId)) {
            textView.setText("✓ " + str);
            textView.setBackground(UiKit.round(0x6640C4FF, 16, this));
        }
        textView.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.72d));
        if (!(multiSelect && selected.containsKey(rowId))) {
            if (z) textView.setBackground(UiKit.gradient(UiKit.accent(this), UiKit.BLUE, 16, this));
            else textView.setBackgroundResource(com.yuegchat.app.R.drawable.bubble_peer);
        }
        linearLayout2.addView(textView);
        TextView textView2 = new TextView(this);
        String stamp = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(j));
        if (rowId >= 0) {
            if (z && !recalled) stamp += " · " + chat.stateText(rowId);
            String react = chat.reactions(rowId);
            if (react != null && !react.isEmpty()) stamp += "  " + react.replace(",", " ");
        }
        textView2.setText(stamp);
        textView2.setTextColor(UiKit.C_44FFFFFF);
        textView2.setTextSize(10.0f);
        if (!z) {
            i = GravityCompat.START;
        }
        textView2.setGravity(i);
        textView2.setPadding(0, dp(2), 0, 0);
        linearLayout2.addView(textView2);
        linearLayout.addView(linearLayout2);
        if (z) {
            View makeAvatar2 = makeAvatar(dp(32), this.currentAccount);
            LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(dp(32), dp(32));
            layoutParams3.leftMargin = dp(8);
            layoutParams3.gravity = 48;
            linearLayout.addView(makeAvatar2, layoutParams3);
        }
        this.msgLayout.addView(linearLayout);
    }

    /**
     * 1.0.57：微信/QQ 式会话卡片（红包 / 转账 / 位置 / 收款码）。
     * 位置卡带自绘地图缩略图 + 地点名 + 详细地址；红包/转账卡显示
     * 「等待对方领取」/「对方已领取」，收款方点开即回 YECLAIM1 领取回执。
     * 金额/坐标/祝福语都来自 YecChatCard 的 canonical 校验结果，不渲染 base64。
     */
    private void addChatCard(boolean mine, final com.yuegchat.app.yec.YecChatCard.Info ci,
                             long ts, final long rowId, boolean recalled) {
        final boolean isLoc = com.yuegchat.app.yec.YecChatCard.T_LOCATION.equals(ci.type);
        final boolean isMoney = com.yuegchat.app.yec.YecChatCard.T_REDPACK.equals(ci.type)
                || com.yuegchat.app.yec.YecChatCard.T_TRANSFER.equals(ci.type);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(0);
        row.setGravity(mine ? GravityCompat.END : GravityCompat.START);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = dp(10);
        row.setLayoutParams(rlp);
        if (!mine) {
            View av = makeAvatar(dp(34), friendId);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(34), dp(34));
            lp.rightMargin = dp(8); lp.gravity = 48;
            row.addView(av, lp);
        }
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(1);
        int c = com.yuegchat.app.yec.YecChatCard.colorOf(ci.type);
        GradientDrawable bg = isLoc
                ? new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0xFF1B2637, 0xFF101827})
                : new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{c, com.yuegchat.app.ui.UiKit.C_7C4DFF});
        bg.setCornerRadius(dp(16));
        if (isLoc) bg.setStroke(1, 0x3344E5FF);
        card.setBackground(bg);
        card.setPadding(dp(12), dp(12), dp(12), dp(10));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                (int) (getResources().getDisplayMetrics().widthPixels * 0.66d), -2);
        card.setLayoutParams(clp);

        // 1.0.57：位置卡顶部地图缩略图（QQ/微信同款视觉，无第三方地图 SDK）
        if (isLoc) {
            android.graphics.Bitmap thumb = com.yuegchat.app.yec.YecChatCard
                    .mapThumb(this, ci.extra, dp(206), dp(104));
            if (thumb != null) {
                ImageView iv = new ImageView(this);
                com.yuegchat.app.core.BitmapGuard.set(iv, thumb);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                GradientDrawable tb = new GradientDrawable();
                tb.setCornerRadius(dp(10));
                iv.setBackground(tb);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, dp(104));
                tlp.bottomMargin = dp(8);
                card.addView(iv, tlp);
            }
        }

        String icon = com.yuegchat.app.yec.YecChatCard.T_REDPACK.equals(ci.type) ? "🧧 "
                : com.yuegchat.app.yec.YecChatCard.T_TRANSFER.equals(ci.type) ? "💸 "
                : isLoc ? "📍 " : "🧾 ";
        TextView title = UiKit.text(this, icon + ci.title, 15, com.yuegchat.app.ui.UiKit.C_FFFFFF);
        title.setTypeface(null, 1);
        com.yuegchat.app.core.IconStamp.tagNoIcon(title);
        card.addView(title);

        String amount = (ci.fen > 0 && !isLoc)
                ? "¥" + com.yuegchat.app.yec.YecChatCard.yuan(ci.fen) + " · " : "";
        String subText = amount + ci.sub;
        TextView sub = UiKit.text(this, subText.length() > 96
                ? subText.substring(0, 96) + "…" : subText,
                11, com.yuegchat.app.ui.UiKit.C_E0FFFFFF);
        sub.setPadding(0, dp(4), 0, 0);
        com.yuegchat.app.core.IconStamp.tagNoIcon(sub);
        card.addView(sub);

        // 1.0.57：领取状态行（付款方/收款方同源）
        boolean claimed = com.yuegchat.app.yec.YecClaimReceipt.claimed(this, ci.extra);
        String tip = isLoc
                ? (ci.extra.startsWith("geo:") ? "点击用系统地图打开 · 精度见地址行"
                        : "近场地址回退 · 非 GPS")
                : (claimed ? "✓ 对方已领取"
                        : (mine ? "等待对方领取" : "点击领取 · 领取状态将同步给对方"));
        TextView foot = UiKit.text(this, tip, 10,
                claimed ? com.yuegchat.app.yec.YecUiContract.okColor()
                        : com.yuegchat.app.ui.UiKit.C_E0FFFFFF);
        foot.setPadding(0, dp(6), 0, 0);
        com.yuegchat.app.core.IconStamp.tagNoIcon(foot);
        card.addView(foot);
        TextView stamp = UiKit.text(this,
                new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(ts))
                        + (isMoney && claimed ? " · 已领取" : ""),
                10, com.yuegchat.app.ui.UiKit.C_44FFFFFF);
        stamp.setGravity(mine ? GravityCompat.END : GravityCompat.START);
        card.addView(stamp);

        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.yec.YecUiContract.noteAction("card");
                if (isLoc) {
                    if (!com.yuegchat.app.yec.YecChatCard.openMap(ChatActivity.this, ci.extra))
                        UiKit.toast(ChatActivity.this, "近场地址回退，无 GPS 坐标可打开");
                    return;
                }
                if (isMoney) {
                    // 1.0.57：收款方点开 = 领取，回执同步给付款方
                    if (!mine && !com.yuegchat.app.yec.YecClaimReceipt.claimed(
                            ChatActivity.this, ci.extra)) {
                        boolean ok = com.yuegchat.app.yec.YecClaimReceipt.sendClaim(
                                ChatActivity.this, friendId, ci.type, ci.extra);
                        UiKit.toast(ChatActivity.this, ok ? "已领取，状态已同步给对方"
                                : "领取回执发送失败（不影响资金台账）");
                    } else {
                        UiKit.toast(ChatActivity.this,
                                com.yuegchat.app.yec.YecClaimReceipt.claimed(
                                        ChatActivity.this, ci.extra)
                                        ? "对方已领取" : "已发出，等待对方领取");
                    }
                    try { UiKit.go(ChatActivity.this, com.yuegchat.app.ui.WalletActivity.class); }
                    catch (Throwable ignored) {}
                }
            }
        });
        if (rowId >= 0) card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                showBubbleMenu(rowId, mine, com.yuegchat.app.yec.YecChatCard.summary(
                        com.yuegchat.app.yec.YecChatCard.encode(ci.type, ci.title,
                                ci.sub, ci.extra, ci.fen)), ts);
                return true;
            }
        });
        row.addView(card);
        if (mine) {
            View av2 = makeAvatar(dp(34), currentAccount);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(dp(34), dp(34));
            lp2.leftMargin = dp(8); lp2.gravity = 48;
            row.addView(av2, lp2);
        }
        msgLayout.addView(row);
    }

    /**
     * 1.0.42：结构化媒体卡片。图片带采样缩略图，视频/文件带类型图标；
     * 本机留存可点开预览，对方设备发来的只显示元数据并明确标注边界。
     */
    private void addMediaCard(boolean mine, final com.yuegchat.app.yec.YecMedia.Info info, long ts) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(0);
        row.setGravity(mine ? GravityCompat.END : GravityCompat.START);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = dp(8);
        row.setLayoutParams(rlp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(1);
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(mine ? this.myBubbleColor : this.friendBubbleColor);
        bg.setCornerRadius(dp(16));
        bg.setStroke(1, info.kind == com.yuegchat.app.yec.YecMedia.IMAGE
                ? UiKit.C_7C4DFF : UiKit.C_FF9100);
        card.setBackground(bg);

        if (info.kind == com.yuegchat.app.yec.YecMedia.IMAGE && info.local) {
            android.graphics.Bitmap bmp = com.yuegchat.app.yec.YecMedia.thumbnail(
                    info.path, dp(180));
            if (bmp != null) {
                ImageView iv = new ImageView(this);
                com.yuegchat.app.core.BitmapGuard.set(iv, bmp);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(UiKit.round(UiKit.C_1C2333, 12, this));
                card.addView(iv, new LinearLayout.LayoutParams(dp(180), dp(180)));
            }
        }
        String icon = info.kind == com.yuegchat.app.yec.YecMedia.IMAGE ? "🖼 "
                : info.kind == com.yuegchat.app.yec.YecMedia.VIDEO ? "🎬 " : "📁 ";
        TextView title = UiKit.text(this, icon + info.name, 13,
                mine ? UiKit.C_FFFFFF : this.friendTextColor);
        title.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.62d));
        com.yuegchat.app.core.IconStamp.tagNoIcon(title);
        card.addView(title);
        String remoteTip = com.yuegchat.app.net.YecTransfer.isPulling(info.sha)
                ? " · 正在接收文件…" : " · 点击重试接收文件";
        TextView sub = UiKit.text(this, info.kindName() + " · " + info.sizeText()
                + (info.local ? " · 点击打开" : remoteTip), 10, UiKit.C_44FFFFFF);
        com.yuegchat.app.core.IconStamp.tagNoIcon(sub);
        card.addView(sub);
        TextView stamp = UiKit.text(this,
                new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(ts)),
                10, UiKit.C_44FFFFFF);
        stamp.setGravity(mine ? GravityCompat.END : GravityCompat.START);
        com.yuegchat.app.core.IconStamp.tagNoIcon(stamp);
        card.addView(stamp);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (info.local) {
                    // 1.0.45：应用内预览（图片/视频/文本不依赖外部应用）
                    try {
                        android.content.Intent it = new android.content.Intent(
                                ChatActivity.this, com.yuegchat.app.ui.MediaViewerActivity.class);
                        it.putExtra(com.yuegchat.app.ui.MediaViewerActivity.EXTRA_PATH, info.path);
                        it.putExtra(com.yuegchat.app.ui.MediaViewerActivity.EXTRA_MIME, info.mime);
                        it.putExtra(com.yuegchat.app.ui.MediaViewerActivity.EXTRA_NAME, info.name);
                        startActivity(it);
                    } catch (Throwable t) {
                        if (!com.yuegchat.app.yec.YecMedia.open(ChatActivity.this, info))
                            UiKit.toast(ChatActivity.this,
                                    com.yuegchat.app.yec.YecMedia.lastOpenError.isEmpty()
                                            ? "打开失败" : com.yuegchat.app.yec.YecMedia.lastOpenError);
                    }
                } else {
                    boolean started = com.yuegchat.app.net.YecTransfer.retry(
                            ChatActivity.this, friendId, info);
                    UiKit.toast(ChatActivity.this, started ? "正在重新接收文件…"
                            : com.yuegchat.app.net.YecTransfer.status());
                }
            }
        });
        row.addView(card);
        this.msgLayout.addView(row);
    }

    private void addImageBubble(boolean z, String str, long j) {
        addMediaBubble(z, str, UiKit.C_7C4DFF, j);
    }

    private void addFileBubble(boolean z, String str, long j) {
        addMediaBubble(z, str, UiKit.C_FF9100, j);
    }

    private void addMediaBubble(boolean z, String str, int i, long j) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(z ? GravityCompat.END : GravityCompat.START);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.bottomMargin = dp(8);
        linearLayout.setLayoutParams(layoutParams);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setPadding(dp(12), dp(10), dp(14), dp(10));
        linearLayout2.setGravity(16);
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(z ? this.myBubbleColor : this.friendBubbleColor);
        gradientDrawable.setCornerRadius(dp(16));
        gradientDrawable.setStroke(1, i);
        linearLayout2.setBackground(gradientDrawable);
        TextView textView = new TextView(this);
        textView.setText(str.substring(0, 2));
        textView.setTextSize(22.0f);
        linearLayout2.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText(str.substring(3));
        textView2.setTextColor(z ? this.myTextColor : this.friendTextColor);
        textView2.setTextSize(13.0f);
        textView2.setPadding(dp(6), 0, 0, 0);
        linearLayout2.addView(textView2);
        linearLayout.addView(linearLayout2);
        this.msgLayout.addView(linearLayout);
    }

    /** 数据层写入后立即刷新本会话，不再只靠 3 秒轮询 */
    @Override public void onRefresh(int type) {
        if (type == com.yuegchat.app.core.RefreshBus.MESSAGE
                || type == com.yuegchat.app.core.RefreshBus.SECURE
                || type == com.yuegchat.app.core.RefreshBus.ALL
                || type == com.yuegchat.app.core.RefreshBus.THEME) {
            try {
                if (alive()) {
                    chat.clearUnread(friendId);
                    // 换强调色后强制重建气泡，让渐变立刻跟着新色板
                    if (type == com.yuegchat.app.core.RefreshBus.THEME) lastMsgSignature = "";
                    loadMessages();
                }
            } catch (Throwable ignored) {}
        }
    }

    /** 1.0.53：语音消息（点击录音 / 再点停止并发送），走 YecMedia 统一加密封装 */
    private void toggleVoice() {
        if (recording) { stopVoice(true); return; }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 23
                    && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 107);
                UiKit.toast(this, "请授予麦克风权限后重试录音"); return;
            }
            voiceFile = new java.io.File(getCacheDir(),
                    "yec_voice_" + System.currentTimeMillis() + ".m4a");
            voiceRecorder = new android.media.MediaRecorder();
            voiceRecorder.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
            voiceRecorder.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4);
            voiceRecorder.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
            voiceRecorder.setOutputFile(voiceFile.getAbsolutePath());
            voiceRecorder.prepare(); voiceRecorder.start();
            recording = true;
            if (voiceBtn != null) voiceBtn.setText("⏹");
            UiKit.toast(this, "录音中… 再点一次发送");
            com.yuegchat.app.yec.YecUiContract.noteAction("voice");
        } catch (Throwable t) {
            stopVoice(false);
            UiKit.toast(this, "无法开始录音（麦克风可能正被通话占用）");
        }
    }

    private void stopVoice(boolean send) {
        recording = false;
        if (voiceBtn != null) try { voiceBtn.setText("🎤"); } catch (Throwable ignored) {}
        try { if (voiceRecorder != null) { voiceRecorder.stop(); voiceRecorder.release(); } }
        catch (Throwable ignored) {}
        voiceRecorder = null;
        java.io.File f = voiceFile; voiceFile = null;
        if (!send || f == null || !f.exists() || f.length() <= 0) return;
        try {
            com.yuegchat.app.yec.YecMedia.Info info =
                    com.yuegchat.app.yec.YecMedia.importUri(this,
                            android.net.Uri.fromFile(f), com.yuegchat.app.yec.YecMedia.FILE);
            String body = com.yuegchat.app.yec.YecMedia.encode(info);
            if (body.isEmpty() || com.yuegchat.app.yec.YecSend.submit(
                    this, friendId, body) < 0) { UiKit.toast(this, "语音发送失败"); return; }
            UiKit.toast(this, "已发送语音 " + info.sizeText());
            lastMsgSignature = ""; loadMessages();
        } catch (Throwable t) { UiKit.toast(this, "语音发送失败"); }
        finally { try { f.delete(); } catch (Throwable ignored) {} }
    }

    /** 1.0.53：轻量表情选择，插入到输入框光标处（与表情回应共用一套语义） */
    private void showEmojiPicker() {
        final String[] em = {"😀", "😂", "😅", "😍", "😭", "😡", "👍", "❤️",
                "🎉", "🙏", "🔥", "✨", "🌹", "👏", "🤝", "💪"};
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("选择表情")
                .setItems(em, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (input == null || w < 0 || w >= em.length) return;
                        int p = input.getSelectionStart();
                        if (p < 0) p = input.getText().length();
                        input.getText().insert(p, em[w]);
                        restoreInputFocus();
                        com.yuegchat.app.yec.YecUiContract.noteAction("emoji");
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void sendMessage() {
        String trim = this.input.getText().toString().trim();
        if (trim.isEmpty()) {
            return;
        }
        try {
            String body = com.yuegchat.app.utils.ChatStore.quoteText(pendingQuote, trim);
            // 1.0.43：统一发送调度，状态由投递结果/ACK 推进，不再落库就假标「已发送」
            long rowId = com.yuegchat.app.yec.YecSend.submit(this, this.friendId, body);
            if (rowId < 0) { UiKit.toast(this, "本机加密不可用，消息未发送（拒绝明文降级）"); return; }
            if (!pendingQuote.isEmpty()) chat.setReplyTo(rowId, pendingQuote);
            clearQuote();
            chat.saveDraft(this.friendId, "");
            this.input.setText("");
            restoreInputFocus();
            loadMessages();
            // removeAllViews 后 Android 会重算焦点，post 一帧再确认一次
            this.input.post(new Runnable() { @Override public void run() { restoreInputFocus(); } });
        } catch (Exception unused) {
            Toast.makeText(this, "加密失败", 0).show();
        }
    }

    /** 1.0.41：发送/IME 完成后把焦点、光标、输入法连接显式还给输入框 */
    private void restoreInputFocus() {
        try {
            if (input == null || !alive()) return;
            if (!input.isFocused()) input.requestFocus();
            input.setSelection(input.getText().length());
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(input,
                    android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        } catch (Throwable t) { com.yuegchat.app.core.AppLog.e("ChatActivity.restoreFocus", t); }
    }

    /**
     * 1.0.51：加号面板改为 QQ/微信风格贴底 3×4 网格（MediaPanel），
     * 不再用「发送媒体」列表弹窗。所有动作都映射到已有能力，并统一走 YEC 可靠投递。
     */
    private void sendImageOrFile() {
        com.yuegchat.app.ui.MediaPanel.show(this, new com.yuegchat.app.ui.MediaPanel.Action() {
            @Override public void on(int act) {
                switch (act) {
                    case com.yuegchat.app.ui.MediaPanel.ALBUM: startPicker(REQ_IMAGE); break;
                    case com.yuegchat.app.ui.MediaPanel.CAMERA: startCamera(); break;
                    case com.yuegchat.app.ui.MediaPanel.VIDEO: startPicker(REQ_VIDEO); break;
                    case com.yuegchat.app.ui.MediaPanel.FILE: startPicker(REQ_FILE); break;
                    case com.yuegchat.app.ui.MediaPanel.VOICE_CALL: startVoip(false); break;
                    case com.yuegchat.app.ui.MediaPanel.VIDEO_CALL: startVoip(true); break;
                    case com.yuegchat.app.ui.MediaPanel.LOCATION: sendLocation(); break;
                    case com.yuegchat.app.ui.MediaPanel.FILE_HUB:
                        UiKit.go(ChatActivity.this, com.yuegchat.app.ui.FileTransferActivity.class); break;
                    case com.yuegchat.app.ui.MediaPanel.RED_PACK: askChatTransfer(true); break;
                    case com.yuegchat.app.ui.MediaPanel.TRANSFER: askChatTransfer(false); break;
                    case com.yuegchat.app.ui.MediaPanel.FAVORITE:
                        UiKit.go(ChatActivity.this, com.yuegchat.app.ui.CollectionActivity.class); break;
                    case com.yuegchat.app.ui.MediaPanel.SCREEN_SHARE:
                        // 2.0.7：屏幕分享 ≠ 视频通话。走 MediaProjection 采集整屏，
                        // 加密帧经独立 UDP 端口发给对端，不拉起 VoipCallActivity
                        startScreenShare(); break;
                    case com.yuegchat.app.ui.MediaPanel.SCREENSHOT:
                        screenshotChat(); break;
                    case com.yuegchat.app.ui.MediaPanel.REMIND:
                        UiKit.toast(ChatActivity.this, "长按任意消息可使用「提醒」"); break;
                    case com.yuegchat.app.ui.MediaPanel.DND:
                        toggleDnd(); break;
                    default:
                        com.yuegchat.app.core.Nav.go(ChatActivity.this, "云端数据");
                }
            }
        });
    }

    /** 2.0.7：发起真屏幕共享，先取系统 MediaProjection 授权 */
    private void startScreenShare() {
        try {
            android.media.projection.MediaProjectionManager mpm =
                    (android.media.projection.MediaProjectionManager)
                            getSystemService(MEDIA_PROJECTION_SERVICE);
            if (mpm == null) { UiKit.toast(this, "本机不支持屏幕共享"); return; }
            startActivityForResult(mpm.createScreenCaptureIntent(), REQ_SCREEN_SHARE);
        } catch (Throwable t) { UiKit.toast(this, "无法启动屏幕共享授权"); }
    }

    private void startPicker(int req) {
        String type = req == REQ_IMAGE ? "image/*" : req == REQ_VIDEO ? "video/*" : "*/*";
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType(type);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
            startActivityForResult(Intent.createChooser(intent, "选择"
                    + com.yuegchat.app.yec.YecMedia.kindName(kindOf(req))), req);
        } catch (Throwable t) { UiKit.toast(this, "无法打开文件选择器"); }
    }

    /**
     * 1.0.53 修复「拍摄无法打开相机拍照发送」：
     * 旧版只发 ACTION_IMAGE_CAPTURE 不带 EXTRA_OUTPUT，大量机型返回 null 缩略图，
     * 且没申请运行时相机权限 → 点了没反应或回来「拍摄未完成」。
     * 现在：运行时权限 → 私有目录原图文件 → FileProvider content Uri → EXTRA_OUTPUT
     * + 临时授权 → 回调按 Uri 取原图交给 YecMedia 统一加密封装；失败才回退缩略图/相册。
     */
    private void startCamera() {
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.CAMERA)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try { requestPermissions(new String[]{android.Manifest.permission.CAMERA}, REQ_CAMERA_PERM); }
            catch (Throwable t) { UiKit.toast(this, "相机权限申请失败"); }
            return;
        }
        try {
            java.io.File d = new java.io.File(getFilesDir(), com.yuegchat.app.yec.YecMedia.DIR);
            if (!d.exists()) d.mkdirs();
            java.io.File f = new java.io.File(d, "capture_" + System.currentTimeMillis() + ".jpg");
            cameraUri = androidx.core.content.FileProvider.getUriForFile(
                    this, "com.yuegchat.app.yecmedia", f);
            Intent i = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, cameraUri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                i.setClipData(android.content.ClipData.newUri(getContentResolver(), "拍摄", cameraUri));
            } catch (Throwable ignored) {}
            try {
                android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(i, 0);
                if (ri != null && ri.activityInfo != null)
                    grantUriPermission(ri.activityInfo.packageName, cameraUri,
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {}
            startActivityForResult(i, REQ_CAMERA);
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("ChatActivity.startCamera", t);
            UiKit.toast(this, "无法打开相机，已改为相册选择");
            cameraUri = null; startPicker(REQ_IMAGE);
        }
    }

    private static int kindOf(int req) {
        if (req == REQ_IMAGE) return com.yuegchat.app.yec.YecMedia.IMAGE;
        if (req == REQ_VIDEO) return com.yuegchat.app.yec.YecMedia.VIDEO;
        return com.yuegchat.app.yec.YecMedia.FILE;
    }

    @Override protected void onPause() {
        stopPolling();   // 2.0.9：页面不可见即停轮询
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        startPolling();  // 2.0.9：可见性门控，5s 轮询
        refreshTitle();
        // 1.0.51：回前台 / 被滑后台后重新进聊天页，定向索要该会话的离线消息
        try { com.yuegchat.app.yec.MessageReliability.sync(this, friendId); }
        catch (Throwable ignored) {}
        try {
            int bg = com.yuegchat.app.ui.ChatInfoActivity.backgroundOf(this, friendId);
            if (bg != 0 && this.scrollView != null) {
                this.scrollView.setBackgroundColor(bg); this.msgLayout.setBackgroundColor(bg);
            }
        } catch (Throwable ignored) {}
    }

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, android.app.Activity
    protected void onActivityResult(int i, int i2, Intent intent) {
        super.onActivityResult(i, i2, intent);
        if (i2 != -1) return;
        // 1.0.51：聊天信息页回传动作（查看资料 / 回到会话搜索）
        if (i == com.yuegchat.app.ui.ChatInfoActivity.REQ_CHAT_INFO) {
            String act = intent == null ? "" : intent.getStringExtra(
                    com.yuegchat.app.ui.ChatInfoActivity.ACT);
            if (com.yuegchat.app.ui.ChatInfoActivity.ACT_PROFILE.equals(act)) showFriendProfile();
            else if (com.yuegchat.app.ui.ChatInfoActivity.ACT_SEARCH.equals(act)) askSearch();
            else if (com.yuegchat.app.ui.ChatInfoActivity.ACT_NOTE.equals(act)) refreshTitle();
            else loadMessages();
            return;
        }
        // 2.0.7：屏幕共享授权结果 —— 拿到 MediaProjection token 才发起共享会话
        if (i == REQ_SCREEN_SHARE) {
            com.yuegchat.app.yec.YecScreenShare.startHost(
                    ChatActivity.this, friendId, i2, intent);
            UiKit.toast(ChatActivity.this, "已发起屏幕共享（非视频通话）");
            return;
        }
        android.net.Uri uri = null; int kind = 0;
        if (i == REQ_CAMERA) {
            kind = com.yuegchat.app.yec.YecMedia.IMAGE;
            // 1.0.53：EXTRA_OUTPUT 原图优先（FileProvider Uri）
            try {
                if (cameraUri != null) {
                    java.io.InputStream in = getContentResolver().openInputStream(cameraUri);
                    if (in != null) {
                        long n = 0; byte[] buf = new byte[8192];
                        while (in.read(buf) > 0) { n += buf.length; break; }
                        in.close();
                        if (n > 0) uri = cameraUri;
                    }
                }
            } catch (Throwable t) { com.yuegchat.app.core.AppLog.e("ChatActivity.cameraUri", t); }
            // 部分相机仍返回缩略图：落私有缓存再走同一管线
            if (uri == null) try {
                android.graphics.Bitmap bm = intent == null || intent.getExtras() == null ? null
                        : (android.graphics.Bitmap) intent.getExtras().get("data");
                if (bm != null) {
                    java.io.File f = new java.io.File(getCacheDir(),
                            "yec_capture_" + System.currentTimeMillis() + ".jpg");
                    java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                    bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out);
                    out.close();
                    uri = android.net.Uri.fromFile(f);
                }
            } catch (Throwable t) { com.yuegchat.app.core.AppLog.e("ChatActivity.camera", t); }
            cameraUri = null;
            if (uri == null) { UiKit.toast(this, "拍摄未完成，可改用相册选择"); return; }
        } else {
            if (intent == null || intent.getData() == null) return;
            if (i != REQ_IMAGE && i != REQ_VIDEO && i != REQ_FILE) return;
            uri = intent.getData(); kind = kindOf(i);
        }
        try {
            final com.yuegchat.app.yec.YecMedia.Info info =
                    com.yuegchat.app.yec.YecMedia.importUri(this, uri, kind);
            String body = com.yuegchat.app.yec.YecMedia.encode(info);
            if (body.isEmpty()) { UiKit.toast(this, "媒体信息生成失败"); return; }
            if (com.yuegchat.app.yec.YecSend.submit(this, this.friendId, body) < 0) {
                UiKit.toast(this, "本机加密不可用，媒体未发送"); return;
            }
            UiKit.toast(this, "已发送" + info.kindName() + "：" + info.name
                    + " (" + info.sizeText() + ")");
            lastMsgSignature = "";   // 强制刷新出媒体卡片
            loadMessages();
        } catch (com.yuegchat.app.yec.YecMedia.MediaException e) {
            UiKit.toast(this, e.getMessage());
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("ChatActivity.media", t);
            UiKit.toast(this, "发送失败");
        }
    }

    /** 2.0.4：多选操作条（QQ/微信式） */
    private void buildMultiBar(LinearLayout parent) {
        multiBar = new LinearLayout(this);
        multiBar.setOrientation(LinearLayout.HORIZONTAL);
        multiBar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        multiBar.setBackgroundColor(UiKit.C_141A26);
        multiBar.setPadding(dp(12), dp(8), dp(12), dp(8));
        multiBar.setVisibility(View.GONE);
        multiHint = UiKit.text(this, "已选 0 条", 12, UiKit.TEXT_SUB);
        multiBar.addView(multiHint, new LinearLayout.LayoutParams(0, -2, 1.0f));
        multiBar.addView(barBtn("合并转发", new Runnable() { @Override public void run() {
            if (selected.isEmpty()) { UiKit.toast(ChatActivity.this, "请先选择消息"); return; }
            StringBuilder b = new StringBuilder("[合并转发]\n");
            for (String t : selected.values()) {
                String one = t.length() > 120 ? t.substring(0, 120) + "…" : t;
                b.append("· ").append(one).append('\n');
            }
            forwardMessage(b.toString());
            exitMultiSelect();
        }}));
        multiBar.addView(barBtn("收藏", new Runnable() { @Override public void run() {
            int n = 0;
            for (String t : selected.values()) { favoriteMessage(t); n++; }
            UiKit.toast(ChatActivity.this, "已收藏 " + n + " 条");
            exitMultiSelect();
        }}));
        multiBar.addView(barBtn("删除", new Runnable() { @Override public void run() {
            com.yuegchat.app.yec.YecDbChain.noteWrite(ChatActivity.this, "批量删除本机记录");
            deleteRows(new java.util.ArrayList<Long>(selected.keySet()));
            exitMultiSelect();
            loadMessages();
        }}));
        multiBar.addView(barBtn("取消", new Runnable() { @Override public void run() {
            exitMultiSelect();
        }}));
        parent.addView(multiBar, new LinearLayout.LayoutParams(-1, -2));
    }

    private TextView barBtn(String label, final Runnable action) {
        TextView t = UiKit.text(this, label, 12, com.yuegchat.app.yec.YecUiContract.ATTACH);
        t.setPadding(dp(10), dp(6), dp(10), dp(6));
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { try { action.run(); } catch (Throwable ignored) {} }
        });
        return t;
    }

    private void enterMultiSelect() {
        multiSelect = true;
        selected.clear();
        if (multiBar != null) multiBar.setVisibility(View.VISIBLE);
        updateMultiHint();
        loadMessages();
        UiKit.toast(this, "多选模式：点击消息选择，再批量操作");
    }

    private void exitMultiSelect() {
        multiSelect = false;
        selected.clear();
        if (multiBar != null) multiBar.setVisibility(View.GONE);
        lastMsgSignature = "";
        loadMessages();
    }

    private void toggleSelected(long rowId, String text) {
        if (selected.containsKey(rowId)) selected.remove(rowId);
        else selected.put(rowId, text);
        updateMultiHint();
        lastMsgSignature = "";
        loadMessages();
    }

    private void updateMultiHint() {
        if (multiHint != null) multiHint.setText("已选 " + selected.size() + " 条");
    }

    /** 1.0.53：微信/QQ 式「转发」——选好友后原样投递，走 YEC 可靠台账 */
    private void forwardMessage(final String text) {
        Cursor c = null;
        final java.util.List<String> ids = new java.util.ArrayList<String>();
        final java.util.List<String> names = new java.util.ArrayList<String>();
        try {
            c = DatabaseHelper.getInstance(this).getFriends(currentAccount);
            while (c != null && c.moveToNext()) {
                String id = c.getString(c.getColumnIndex(DatabaseHelper.COL_FRIEND_ID));
                String n = c.getString(c.getColumnIndex(DatabaseHelper.COL_USERNAME));
                if (id != null && !id.isEmpty()) {
                    ids.add(id);
                    names.add(com.yuegchat.app.yec.YecDisplayName.of(this, id, n));
                }
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) try { c.close(); } catch (Throwable ignored) {} }
        if (ids.isEmpty()) { UiKit.toast(this, "暂无可转发的好友"); return; }
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("转发给")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        long r = com.yuegchat.app.yec.YecSend.submit(
                                ChatActivity.this, ids.get(w), text);
                        UiKit.toast(ChatActivity.this, r < 0 ? "转发失败" : "已转发给 " + names.get(w));
                        com.yuegchat.app.yec.YecUiContract.noteAction("forward");
                    }
                }).setNegativeButton("取消", null).show();
    }

    /** 1.0.53：微信/QQ 式「收藏」——写入收藏页同一份偏好，不重复实现存储 */
    private void favoriteMessage(String text) {
        if (text == null || text.isEmpty()) return;
        try {
            android.content.SharedPreferences sp =
                    getSharedPreferences("yuegchat_favs", MODE_PRIVATE);
            org.json.JSONArray a = new org.json.JSONArray(sp.getString("list", "[]"));
            a.put(text.length() > 500 ? text.substring(0, 500) : text);
            sp.edit().putString("list", a.toString()).apply();
            com.yuegchat.app.yec.YecUiContract.noteAction("favorite");
            com.yuegchat.app.yec.YecStore.get().commit(
                    com.yuegchat.app.yec.YecStore.FILE);
            UiKit.toast(this, "已收藏，可在「收藏」页查看");
        } catch (Throwable t) { UiKit.toast(this, "收藏失败"); }
    }

    /** 会话内关键字搜索：只过滤当前渲染，不改数据库 */
    private void askSearch() {
        if (!searchKey.isEmpty()) {
            searchKey = ""; loadMessages();
            UiKit.toast(ChatActivity.this, "已退出搜索"); return;
        }
        final android.widget.EditText e = new android.widget.EditText(this);
        e.setHint("输入消息关键字");
        e.setTextColor(UiKit.TEXT); e.setHintTextColor(UiKit.TEXT_MUTED);
        e.setBackground(UiKit.round(UiKit.C_1C2333, 10, this));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(12), dp(20), 0);
        l.addView(e);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("搜索本会话")
                .setView(l)
                .setPositiveButton("搜索", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        searchKey = e.getText().toString().trim();
                        loadMessages();
                        UiKit.toast(ChatActivity.this, searchKey.isEmpty() ? "已退出搜索"
                                : "正在显示含「" + searchKey + "」的消息，菜单可清除");
                    }
                }).setNegativeButton("取消", null).show();
    }

    /** 清除引用回复状态 */
    private void clearQuote() {
        pendingQuote = "";
        if (replyHint != null) replyHint.setVisibility(View.GONE);
    }

    /** 2.0.6：QQ/微信式长按网格菜单（转发/收藏/引用/删除/多选 + 提醒/连续朗读/截图） */
    private void showBubbleMenu(final long rowId, final boolean mine, final String text, final long ts) {
        com.yuegchat.app.ui.ChatMenuPanel.show(this,
                new com.yuegchat.app.ui.ChatMenuPanel.Action() {
            @Override public void on(int act) {
                switch (act) {
                    case com.yuegchat.app.ui.ChatMenuPanel.FORWARD:
                        forwardMessage(text); break;
                    case com.yuegchat.app.ui.ChatMenuPanel.FAVORITE:
                        favoriteMessage(text); break;
                    case com.yuegchat.app.ui.ChatMenuPanel.QUOTE:
                        pendingQuote = text.length() > 60 ? text.substring(0, 60) + "…" : text;
                        if (replyHint != null) {
                            replyHint.setText("↩ 回复：「" + pendingQuote + "」  （点击取消）");
                            replyHint.setVisibility(View.VISIBLE);
                        }
                        break;
                    case com.yuegchat.app.ui.ChatMenuPanel.DELETE:
                        com.yuegchat.app.yec.YecDbChain.noteWrite(ChatActivity.this, "删除本机记录");
                        deleteRows(java.util.Collections.singletonList(rowId));
                        exitMultiSelectIfNeeded();
                        loadMessages();
                        break;
                    case com.yuegchat.app.ui.ChatMenuPanel.MULTI:
                        enterMultiSelect(); break;
                    case com.yuegchat.app.ui.ChatMenuPanel.COPY:
                        UiKit.copy(ChatActivity.this, "消息", text); break;
                    case com.yuegchat.app.ui.ChatMenuPanel.RECALL:
                        if (mine && System.currentTimeMillis() - ts <= 120000L) {
                            com.yuegchat.app.yec.YecDbChain.noteWrite(ChatActivity.this, "撤回消息");
                            UiKit.toast(ChatActivity.this,
                                    chat.recall(rowId, currentAccount, currentAccount)
                                            ? "已撤回" : "只能撤回 2 分钟内自己发的消息");
                            loadMessages();
                        } else UiKit.toast(ChatActivity.this, "只能撤回 2 分钟内自己发的消息");
                        break;
                    case com.yuegchat.app.ui.ChatMenuPanel.REACT:
                        chat.toggleReaction(rowId, "❤️");
                        loadMessages();
                        break;
                    case com.yuegchat.app.ui.ChatMenuPanel.REMIND:
                        setMessageReminder(rowId); break;
                    case com.yuegchat.app.ui.ChatMenuPanel.READ_ALOUD:
                        readAloud(); break;
                    case com.yuegchat.app.ui.ChatMenuPanel.SCREENSHOT:
                        screenshotChat(); break;
                    default: break;
                }
            }
        });
    }

    private void exitMultiSelectIfNeeded() {
        if (multiSelect) exitMultiSelect();
    }

    /** 删除本机记录（多选批量与单条共用，删除前已登记行链合法变更） */
    private int deleteRows(java.util.List<Long> ids) {
        int n = 0;
        try {
            android.database.sqlite.SQLiteDatabase db =
                    DatabaseHelper.getInstance(this).getWritableDatabase();
            for (Long id : ids) {
                db.delete("messages", "id=?", new String[]{String.valueOf(id)});
                db.delete("message_meta", "row_id=?", new String[]{String.valueOf(id)});
                n++;
            }
        } catch (Throwable ignored) {}
        UiKit.toast(this, "已删除 " + n + " 条本机记录");
        return n;
    }

    /** 2.0.6：消息提醒（QQ 式「提醒」），落会话标记，不弹系统通知权限 */
    /** 2.0.6：QQ 式「请勿打扰」会话开关，顶部状态与聊天信息页共用偏好 */
    private boolean dndOn() {
        try { return getSharedPreferences("yuegchat_dnd", MODE_PRIVATE)
                .getBoolean(friendId, false); } catch (Throwable t) { return false; }
    }

    private void toggleDnd() {
        try {
            boolean on = !dndOn();
            getSharedPreferences("yuegchat_dnd", MODE_PRIVATE).edit()
                    .putBoolean(friendId, on).apply();
            com.yuegchat.app.yec.YecUiContract.noteAction("dnd");
            UiKit.toast(this, on ? "已开启请勿打扰" : "已关闭请勿打扰");
            if (statusView != null)
                statusView.setText(on ? "请勿打扰 ›" : "在线");
            refreshTitle();
        } catch (Throwable t) { UiKit.toast(this, "切换失败"); }
    }

    private void setMessageReminder(long rowId) {
        try {
            getSharedPreferences("yuegchat_reminders", MODE_PRIVATE).edit()
                    .putLong("row_" + rowId, System.currentTimeMillis() + 3600000L).apply();
            com.yuegchat.app.yec.YecUiContract.noteAction("remind");
            UiKit.toast(this, "已设置提醒（1 小时内关注此条）");
        } catch (Throwable t) { UiKit.toast(this, "提醒设置失败"); }
    }

    /** 2.0.6：QQ 式「连续朗读」，用系统 TTS 朗读当前会话最近文本 */
    private android.speech.tts.TextToSpeech tts;
    private void readAloud() {
        try {
            if (tts == null) tts = new android.speech.tts.TextToSpeech(this,
                    new android.speech.tts.TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) { speakRecent(); }
            });
            else speakRecent();
        } catch (Throwable t) { UiKit.toast(this, "朗读不可用"); }
    }

    private void speakRecent() {
        if (tts == null) return;
        try {
            StringBuilder b = new StringBuilder();
            android.database.Cursor c = DatabaseHelper.getInstance(this)
                    .getReadableDatabase().rawQuery(
                            "SELECT content FROM messages ORDER BY id DESC LIMIT 10", null);
            java.util.List<String> lines = new java.util.ArrayList<String>();
            while (c != null && c.moveToNext()) lines.add(0, c.getString(0));
            if (c != null) c.close();
            for (String l : lines) {
                String t = com.yuegchat.app.utils.MessageCodec.decodeForChat(l, friendId);
                if (!t.startsWith("[") && !t.startsWith("YEC")) b.append(t).append("。");
            }
            String text = b.toString();
            if (text.isEmpty()) { UiKit.toast(this, "暂无可朗读的文本消息"); return; }
            tts.speak(text.length() > 500 ? text.substring(0, 500) : text,
                    android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "chat-read-aloud");
            com.yuegchat.app.yec.YecUiContract.noteAction("read-aloud");
            UiKit.toast(this, "正在连续朗读最近 10 条");
        } catch (Throwable t) { UiKit.toast(this, "朗读失败"); }
    }

    /** 2.0.6：QQ 式「截图」，把消息区绘成位图存入系统相册 */
    private void screenshotChat() {
        try {
            if (msgLayout == null || msgLayout.getWidth() <= 0) {
                UiKit.toast(this, "画面尚未就绪"); return;
            }
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(
                    msgLayout.getWidth(), Math.min(msgLayout.getHeight(), 6000),
                    android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(b);
            cv.drawColor(UiKit.C_0A0E17);
            msgLayout.draw(cv);
            String title = "YUegChat_" + System.currentTimeMillis();
            android.content.ContentResolver cr = getContentResolver();
            String url = android.provider.MediaStore.Images.Media.insertImage(cr, b, title, "聊天截图");
            if (url == null) throw new Exception("insertImage");
            UiKit.toast(this, "截图已保存到相册");
            com.yuegchat.app.yec.YecUiContract.noteAction("screenshot");
        } catch (Throwable t) { UiKit.toast(this, "截图失败（需存储权限）"); }
    }

    /**
     * 1.0.51：右上角三点改为 QQ「聊天设置」+ 微信「聊天信息」结合的全屏页，
     * 资料卡 / 查找记录 / 开关组 / 背景 / 清空 / 投诉 / YEC 与 YU盾 状态都在里面。
     * 页面内「查看资料 / 回到会话搜索」通过 REQ_CHAT_INFO 回传，复用本页既有逻辑。
     */
    private void showChatMenu() {
        try {
            Intent i = new Intent(this, com.yuegchat.app.ui.ChatInfoActivity.class);
            i.putExtra(com.yuegchat.app.ui.ChatInfoActivity.EXTRA_PEER, friendId);
            i.putExtra(com.yuegchat.app.ui.ChatInfoActivity.EXTRA_NAME, displayTitle());
            startActivityForResult(i, com.yuegchat.app.ui.ChatInfoActivity.REQ_CHAT_INFO);
        } catch (Throwable t) { UiKit.toast(this, "打开聊天信息失败"); }
    }

    private void confirmClear() {
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("清空当前会话")
                .setMessage("只删除与 " + displayTitle()
                        + " 的本地聊天记录，不影响好友关系，不可恢复。")
                .setPositiveButton("确认清空", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            DatabaseHelper.getInstance(ChatActivity.this).getWritableDatabase().delete(
                                    DatabaseHelper.TABLE_MESSAGES,
                                    "(sender_id=? AND receiver_id=?) OR (sender_id=? AND receiver_id=?)",
                                    new String[]{currentAccount, friendId, friendId, currentAccount});
                            loadMessages();
                            UiKit.toast(ChatActivity.this, "会话已清空");
                        } catch (Throwable t) { UiKit.toast(ChatActivity.this, "清空失败"); }
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void showFriendProfile() {
        String str;
        Cursor userByAccount = DatabaseHelper.getInstance(this).getUserByAccount(this.friendId);
        String str2 = this.friendId;
        String str3 = "";
        if (userByAccount.moveToFirst()) {
            str2 = userByAccount.getString(userByAccount.getColumnIndex(DatabaseHelper.COL_USERNAME));
            str3 = userByAccount.getString(userByAccount.getColumnIndex(DatabaseHelper.COL_SIGNATURE));
            str = userByAccount.getString(userByAccount.getColumnIndex("email"));
        } else {
            str = "";
        }
        userByAccount.close();
        // 1.0.53：资料弹窗同样显示备注（图五此前仍是"YUegChat 用户"）
        str2 = displayTitle();
        boolean z = getSharedPreferences("privacy_" + this.friendId, 0).getBoolean("show_email", false);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setGravity(17);
        linearLayout.setPadding(dp(30), dp(24), dp(30), dp(16));
        linearLayout.setBackgroundColor(UiKit.C_141A26);
        View makeAvatar = makeAvatar(dp(90), this.friendId);
        makeAvatar.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.ChatActivity$$ExternalSyntheticLambda10
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                ChatActivity.this.m50xe787dd4f(view);
            }
        });
        linearLayout.addView(makeAvatar);
        TextView textView = new TextView(this);
        textView.setText(str2);
        textView.setTextColor(-1);
        textView.setTextSize(18.0f);
        textView.setTypeface(null, 1);
        textView.setPadding(0, dp(12), 0, 0);
        linearLayout.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText("账号: " + this.friendId);
        textView2.setTextColor(UiKit.C_66FFFFFF);
        textView2.setTextSize(12.0f);
        linearLayout.addView(textView2);
        if (!str3.isEmpty()) {
            TextView textView3 = new TextView(this);
            textView3.setText("「" + str3 + "」");
            textView3.setTextColor(UiKit.C_B3FFFFFF);
            textView3.setTextSize(14.0f);
            textView3.setPadding(0, dp(8), 0, 0);
            textView3.setGravity(17);
            linearLayout.addView(textView3);
        }
        if (z && !str.isEmpty()) {
            TextView textView4 = new TextView(this);
            textView4.setText("📧 " + str);
            textView4.setTextColor(UiKit.C_66FFFFFF);
            textView4.setTextSize(11.0f);
            textView4.setPadding(0, dp(8), 0, 0);
            linearLayout.addView(textView4);
        } else if (!z) {
            TextView textView5 = new TextView(this);
            textView5.setText("🔒 该用户隐藏了邮箱");
            textView5.setTextColor(UiKit.C_44FFFFFF);
            textView5.setTextSize(11.0f);
            textView5.setPadding(0, dp(4), 0, 0);
            linearLayout.addView(textView5);
        }
        final String finalStr2 = str2;
        new com.yuegchat.app.ui.CyberBuilder(this).setView(linearLayout).setPositiveButton("发消息", (DialogInterface.OnClickListener) null).setNeutralButton("🗑 删除好友", new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.ChatActivity$$ExternalSyntheticLambda3
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                ChatActivity.this.m49x680a3bc2(finalStr2, dialogInterface, i);
            }
        }).setNegativeButton("关闭", (DialogInterface.OnClickListener) null).show();
    }

    /* renamed from: lambda$showFriendProfile$8$com-yuegchat-app-activities-ChatActivity, reason: not valid java name */
    public /* synthetic */ void m50xe787dd4f(View view) {
        showAvatarFullScreen(this.friendId);
    }

    /* renamed from: lambda$showFriendProfile$10$com-yuegchat-app-activities-ChatActivity, reason: not valid java name */
    public /* synthetic */ void m49x680a3bc2(String str, DialogInterface dialogInterface, int i) {
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("删除好友").setMessage("确定删除 " + str + " 吗？").setPositiveButton("删除", new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.ChatActivity$$ExternalSyntheticLambda2
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface2, int i2) {
                ChatActivity.this.m51xeeed126e(dialogInterface2, i2);
            }
        }).setNegativeButton("取消", (DialogInterface.OnClickListener) null).show();
    }

    /* renamed from: lambda$showFriendProfile$9$com-yuegchat-app-activities-ChatActivity, reason: not valid java name */
    public /* synthetic */ void m51xeeed126e(DialogInterface dialogInterface, int i) {
        DatabaseHelper.getInstance(this).deleteFriend(this.currentAccount, this.friendId);
        Toast.makeText(this, "已删除", 0).show();
        com.yuegchat.app.ui.UiKit.back(ChatActivity.this);
    }

    private void showAvatarFullScreen(String str) {
        com.yuegchat.app.ui.CyberDialog.custom(this,
                com.yuegchat.app.core.Icons.PROFILE, "头像",
                makeAvatar(dp(ItemTouchHelper.Callback.DEFAULT_SWIPE_ANIMATION_DURATION), str),
                "关闭", null, null, null);
    }

    private View makeAvatar(int i, String str) {
        return com.yuegchat.app.utils.ProfileStore.avatarView(this, str, i);
    }

    private Drawable makeInputBg() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(UiKit.C_1E2838);
        gradientDrawable.setCornerRadius(dp(20));
        return gradientDrawable;
    }

    private int dp(int i) {
        return (int) (i * getResources().getDisplayMetrics().density);
    }
}
