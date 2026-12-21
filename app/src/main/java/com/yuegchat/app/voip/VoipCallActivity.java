package com.yuegchat.app.voip;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.core.Icons;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.utils.ProfileStore;

/**
 * 加密语音 / 视频通话界面（1.0.53 形态分离，1.0.57 微信/QQ 式沉浸式重做）：
 *
 *  · 视频态：对端画面铺满全屏，本机小窗右下角，顶部悬浮姓名/状态/时长，
 *    底部半透明悬浮圆按钮（静音 / 降噪 / 音量 / 摄像头 / 挂断），无滚动说明卡片
 *  · 语音态：居中头像 + 姓名 + 状态 + 时长 + 可展开诊断，底部同款圆按钮
 *  · 降噪三档与接收音量三档直接挂在 VoipAudioEngine，用户可当场调「太吵/太大」
 *
 * 状态全部来自 VoipManager，Activity 只渲染，不持有呼叫生命周期。
 */
public class VoipCallActivity extends BaseActivity implements VoipManager.Listener {

    private static final int REQ_AUDIO = 8801, REQ_CAMERA = 8802;
    private TextView stateText, timerText, nameText, audioText;
    private LinearLayout incomingRow, activeRow;
    private LinearLayout muteBtn, speakerBtn, noiseBtn, volumeBtn, cameraBtn;
    private LinearLayout qualityBtn;
    private TextView linkText;
    private VoipVideoPreview preview;
    private String peer = "";
    private boolean autoFinishing = false, video = false, diagExpanded = false;
    /** 1.0.54：对端解密帧 → 画面区（引擎已 post 主线程） */
    private final VoipVideoEngine.FrameListener frameListener = new VoipVideoEngine.FrameListener() {
        @Override public void onFrame(android.graphics.Bitmap b) {
            if (preview != null) try { preview.onRemoteFrame(b); } catch (Throwable ignored) {}
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); } catch (Throwable ignored) {}
        peer = getIntent().getStringExtra("peer");
        if (peer == null || peer.isEmpty()) peer = VoipManager.get().peer();
        VoipManager mgr = VoipManager.get();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(UiKit.BG);
        setContentView(root, new FrameLayout.LayoutParams(-1, -1));

        // 1.0.53：形态由 INVITE/ACCEPT 的 extra 第 4 段决定，主叫与被叫一致
        video = getIntent().getBooleanExtra("video", VoipManager.get().isVideoCall());
        if (video) buildVideoUi(root); else buildVoiceUi(root);

        mgr.setListener(this);
        render(mgr.state(), mgr.info());
        if (video && mgr.state() == VoipManager.ACTIVE) ensureCameraThenPreview();
        // 1.0.46：主叫端此前从不申请麦克风权限（只有被叫点「接听」时才申请），
        // 通话接通后 AudioRecord 静默返回负值 → 双方都没有声音。现在进页即申请。
        ensureAudioPermission();
    }

    /** 1.0.57：视频通话沉浸式 —— 对端全屏大画面 + 悬浮信息条与操作栏 */
    private void buildVideoUi(FrameLayout root) {
        preview = new VoipVideoPreview(this, -1);
        preview.setFullscreen(true);
        root.addView(preview.view(), new FrameLayout.LayoutParams(-1, -1));
        try {
            preview.holder().addCallback(new android.view.SurfaceHolder.Callback() {
                @Override public void surfaceCreated(android.view.SurfaceHolder h) {
                    ensureCameraThenPreview();
                    bindRemoteSurface();
                }
                @Override public void surfaceChanged(android.view.SurfaceHolder h, int f, int w, int hh) {}
                @Override public void surfaceDestroyed(android.view.SurfaceHolder h) {}
            });
        } catch (Throwable ignored) {}

        // 2.0.4：把对端全屏 SurfaceView 交给 H.264 解码器（Surface 创建回调里再绑一次）
        try {
            preview.remoteHolder().addCallback(new android.view.SurfaceHolder.Callback() {
                @Override public void surfaceCreated(android.view.SurfaceHolder h) { bindRemoteSurface(); }
                @Override public void surfaceChanged(android.view.SurfaceHolder hh, int f, int w, int h2) {}
                @Override public void surfaceDestroyed(android.view.SurfaceHolder h) {}
            });
        } catch (Throwable ignored) {}
        bindRemoteSurface();

        FrameLayout overlay = new FrameLayout(this);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));

        // 顶部：标题 / 联系人 / 状态 / 时长，半透明渐变底不挡画面
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setBackgroundColor(0x660A0E17);
        top.setPadding(UiKit.dp(this, 18), UiKit.dp(this, 34), UiKit.dp(this, 18), UiKit.dp(this, 12));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2);
        tp.gravity = Gravity.TOP;
        TextView title = UiKit.text(this, "加密视频通话", 12,
                com.yuegchat.app.yec.YecUiContract.VIDEO);
        top.addView(title);
        nameText = UiKit.text(this, displayName(), 19, UiKit.C_FFFFFF);
        nameText.setTypeface(Typeface.DEFAULT_BOLD);
        nameText.setSingleLine(true);
        nameText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(nameText);
        stateText = UiKit.text(this, "", 12, UiKit.SUCCESS);
        top.addView(stateText);
        timerText = UiKit.text(this, "", 14, UiKit.accent(this));
        top.addView(timerText);
        // 2.0.5：QQ/微信式状态胶囊 —— 加密/编码/密钥来源一眼可见
        linkText = UiKit.text(this, "", 10, com.yuegchat.app.yec.YecUiContract.OK);
        linkText.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 3), UiKit.dp(this, 8), UiKit.dp(this, 3));
        linkText.setBackground(UiKit.round(0x552A2F3D, 10, this));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
        llp.topMargin = UiKit.dp(this, 4);
        top.addView(linkText, llp);
        // 摄像头控制与诊断收进顶部小按钮，不再占一大行
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.addView(smallBtn("切换摄像头", com.yuegchat.app.yec.YecUiContract.VIDEO,
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (preview == null) return;
                UiKit.toast(VoipCallActivity.this, preview.switchCamera());
            }
        }), half());
        tools.addView(smallBtn("关闭/重开画面", com.yuegchat.app.yec.YecUiContract.MORE,
                new View.OnClickListener() {
            @Override public void onClick(View v) { toggleLocalVideo(); }
        }), half());
        // 2.0.3：QQ/微信式画质切换（流畅/高清/超清/自适应），当面可调不必重拨
        qualityBtn = smallBtn("画质·"
                + com.yuegchat.app.voip.VoipVideoEngine.qualityName(
                        VoipManager.get().video().quality()),
                com.yuegchat.app.yec.YecUiContract.MORE,
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                String q = VoipManager.get().video().cycleQuality();
                setSmallLabel(qualityBtn, "画质·" + q);
                UiKit.toast(VoipCallActivity.this, "已切换画质：" + q
                        + "（同步请求对端按此档发送 · 编码 " + VoipManager.get().codecName() + "）");
                bindRemoteSurface();
                renderDiag();
            }
        });
        tools.addView(qualityBtn, half());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = UiKit.dp(this, 8);
        top.addView(tools, tlp);
        audioText = diagText();
        top.addView(audioText);
        overlay.addView(top, tp);

        // 来电：拒绝 / 接听（悬浮于画面之上）
        incomingRow = actionBar();
        incomingRow.addView(roundBtn(Icons.CLOSE, "拒绝", 0xFFFF3C4D,
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                VoipManager.get().reject(VoipCallActivity.this); UiKit.back(VoipCallActivity.this);
            }
        }));
        incomingRow.addView(roundBtn(Icons.PHONE, "接听", UiKit.SUCCESS,
                new View.OnClickListener() {
            @Override public void onClick(View v) { ensureAudioThenAccept(); }
        }));
        FrameLayout.LayoutParams ilp = bottomBarParams();
        overlay.addView(incomingRow, ilp);

        // 通话中操作栏
        activeRow = actionBar();
        bindAudioButtons(true);
        FrameLayout.LayoutParams alp = bottomBarParams();
        overlay.addView(activeRow, alp);
    }

    /** 1.0.57：语音通话精简页（不再堆一大段说明卡） */
    private void buildVoiceUi(FrameLayout root) {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(UiKit.BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = UiKit.dp(this, 20);
        box.setPadding(p, UiKit.dp(this, 56), p, UiKit.dp(this, 30));
        sv.addView(box, new ScrollView.LayoutParams(-1, -2));
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));

        TextView title = UiKit.text(this, "加密语音通话", 13,
                com.yuegchat.app.yec.YecUiContract.VOICE);
        title.setPadding(0, 0, 0, UiKit.dp(this, 24));
        box.addView(title);

        ImageView avatar = new ImageView(this);
        int av = UiKit.dp(this, 96);
        android.graphics.Bitmap ab = null;
        try {
            ProfileStore.Profile pr = ProfileStore.get(this, peer);
            if (pr != null) ab = ProfileStore.avatarBitmap(pr.avatar, av * 2);
        } catch (Throwable ignored) {}
        if (ab != null) com.yuegchat.app.core.BitmapGuard.set(avatar, ab);
        else avatar.setImageDrawable(com.yuegchat.app.core.BitmapGuard.drawable(
                getResources(), Icons.bitmap(Icons.PROFILE, UiKit.accent(this), av)));
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(UiKit.stroke(UiKit.accent(this), 2, 48, this));
        box.addView(avatar, new LinearLayout.LayoutParams(av, av));

        nameText = UiKit.text(this, displayName(), 21, UiKit.TEXT);
        nameText.setTypeface(Typeface.DEFAULT_BOLD);
        nameText.setSingleLine(true);
        nameText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameText.setGravity(Gravity.CENTER_HORIZONTAL);
        nameText.setPadding(0, UiKit.dp(this, 18), 0, 0);
        box.addView(nameText);

        stateText = UiKit.text(this, "", 13, UiKit.SUCCESS);
        stateText.setGravity(Gravity.CENTER_HORIZONTAL);
        stateText.setPadding(0, UiKit.dp(this, 12), 0, 0);
        box.addView(stateText);
        timerText = UiKit.text(this, "", 15, UiKit.accent(this));
        timerText.setGravity(Gravity.CENTER_HORIZONTAL);
        timerText.setPadding(0, UiKit.dp(this, 8), 0, 0);
        box.addView(timerText);
        audioText = diagText();
        box.addView(audioText);

        LinearLayout note = UiKit.card(this);
        note.addView(UiKit.text(this,
                "端到端加密 · AES-256-GCM 逐帧认证 · 复用会话密钥经 HKDF 派生通话密钥\n"
              + "降噪/音量可在下方按钮实时调节 · UDP 直连，跨网络需先建立可达地址",
                11, UiKit.TEXT_SUB));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = UiKit.dp(this, 24);
        box.addView(note, nlp);

        incomingRow = actionBar();
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.topMargin = UiKit.dp(this, 28);
        incomingRow.addView(roundBtn(Icons.CLOSE, "拒绝", 0xFFFF3C4D,
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                VoipManager.get().reject(VoipCallActivity.this); UiKit.back(VoipCallActivity.this);
            }
        }));
        incomingRow.addView(roundBtn(Icons.PHONE, "接听", UiKit.SUCCESS,
                new View.OnClickListener() {
            @Override public void onClick(View v) { ensureAudioThenAccept(); }
        }));
        box.addView(incomingRow, ilp);

        activeRow = actionBar();
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = UiKit.dp(this, 28);
        bindAudioButtons(false);
        box.addView(activeRow, alp);
    }

    private String displayName() {
        try {
            return com.yuegchat.app.yec.YecDisplayName.of(this, peer,
                    ProfileStore.displayName(this, peer));
        } catch (Throwable t) { return peer == null ? "" : peer; }
    }

    private TextView diagText() {
        TextView t = UiKit.text(this, "音视频诊断：等待启动 · 点击展开", 10, UiKit.TEXT_SUB);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setPadding(0, UiKit.dp(this, 8), 0, 0);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { diagExpanded = !diagExpanded; renderDiag(); }
        });
        return t;
    }

    /** 1.0.57：五个圆形操作按钮，微信/QQ 通话页同款 */
    private void bindAudioButtons(boolean isVideo) {
        final VoipAudioEngine a = VoipManager.get().audio();
        muteBtn = roundBtn("🎙", "麦克风 开", UiKit.accent(this), new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.setMuted(!a.isMuted());
                syncMuteButton();
                UiKit.toast(VoipCallActivity.this, a.isMuted() ? "已静音" : "已恢复麦克风");
            }
        });
        syncMuteButton();
        noiseBtn = roundBtn("🌫", "降噪·标准", UiKit.accent(this), new View.OnClickListener() {
            @Override public void onClick(View v) {
                String mode = a.cycleNoiseMode();
                setBtnLabel(noiseBtn, a.noiseLabel());
                UiKit.toast(VoipCallActivity.this, "已切换：" + mode + "（嘈杂环境建议强降噪）");
                renderDiag();
            }
        });
        setBtnLabel(noiseBtn, a.noiseLabel());
        volumeBtn = roundBtn("🔉", "音量 80%", UiKit.accent(this), new View.OnClickListener() {
            @Override public void onClick(View v) {
                String lab = a.cycleVolume(VoipCallActivity.this);
                setBtnLabel(volumeBtn, "音量 " + lab);
                UiKit.toast(VoipCallActivity.this, "接收音量：" + lab);
                renderDiag();
            }
        });
        speakerBtn = roundBtn(Icons.GLOBE, "音频输出", UiKit.accent(this), new View.OnClickListener() {
            @Override public void onClick(View v) {
                String route = a.cycleAudioRoute(VoipCallActivity.this);
                setBtnLabel(speakerBtn, route.length() > 7 ? route.substring(0, 7) : route);
                UiKit.toast(VoipCallActivity.this, "已切换到：" + route);
                render(VoipManager.get().state(), VoipManager.get().info());
            }
        });
        cameraBtn = isVideo
                ? roundBtn("📷", "画面开关", com.yuegchat.app.yec.YecUiContract.VIDEO,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { toggleLocalVideo(); }
                    })
                : speakerBtn;
        activeRow.addView(muteBtn, equal());
        activeRow.addView(noiseBtn, equal());
        activeRow.addView(volumeBtn, equal());
        activeRow.addView(cameraBtn, equal());
        activeRow.addView(roundBtn(Icons.PHONE, "挂断", 0xFFFF3C4D, new View.OnClickListener() {
            @Override public void onClick(View v) {
                VoipManager.get().hangup(VoipCallActivity.this); UiKit.back(VoipCallActivity.this);
            }
        }), equal());
    }

    /** 2.0.5：静音按钮明确显示当前状态，消除「一通话就默认静音」的语义歧义 */
    private void syncMuteButton() {
        if (muteBtn == null) return;
        boolean m = VoipManager.get().audio().isMuted();
        setBtnLabel(muteBtn, m ? "已静音" : "麦克风 开");
        setBtnIcon(muteBtn, m ? "🔇" : "🎙");
    }

    private void toggleLocalVideo() {
        if (preview == null) return;
        VoipVideoEngine ve = VoipManager.get().video();
        if (ve.isEnabled()) {
            ve.setEnabled(false);
            preview.setLocalVisible(false);
            preview.setHint("本机画面已关闭 · 加密音频与对端画面继续");
        } else {
            ve.setEnabled(true);
            preview.setLocalVisible(true);
            ensureCameraThenPreview();
        }
    }

    private LinearLayout actionBar() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(0xCC0A0E17);
        l.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 14), UiKit.dp(this, 10), UiKit.dp(this, 14));
        return l;
    }

    private FrameLayout.LayoutParams bottomBarParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2);
        lp.gravity = Gravity.BOTTOM;
        return lp;
    }

    private LinearLayout.LayoutParams half() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = UiKit.dp(this, 4); lp.rightMargin = UiKit.dp(this, 4);
        return lp;
    }

    private LinearLayout.LayoutParams equal() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = UiKit.dp(this, 2); lp.rightMargin = UiKit.dp(this, 2);
        return lp;
    }

    /** 圆形图标按钮：纯公开 View API，无第三方依赖 */
    private LinearLayout roundBtn(String icon, String label, int color, View.OnClickListener click) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        int sz = UiKit.dp(this, 60);
        l.setLayoutParams(new LinearLayout.LayoutParams(sz, -2));
        l.setBackground(UiKit.round(0xFF1C2333, 30, this));
        l.setPadding(UiKit.dp(this, 4), UiKit.dp(this, 10), UiKit.dp(this, 4), UiKit.dp(this, 8));
        if (Icons.has(icon)) {
            ImageView iv = Icons.view(this, icon, 22, color);
            iv.setTag("icon");
            l.addView(iv);
        } else {
            TextView ei = UiKit.text(this, icon, 20, color);
            ei.setGravity(Gravity.CENTER);
            ei.setTag("icon");
            l.addView(ei);
        }
        TextView t = UiKit.text(this, label, 10, UiKit.TEXT_SUB);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setSingleLine(true);
        t.setPadding(0, UiKit.dp(this, 5), 0, 0);
        l.addView(t);
        l.setOnClickListener(click);
        UiKit.press(l);
        return l;
    }

    /** 2.0.3：顶部小按钮标签更新（smallBtn 只有一个 TextView 子视图） */
    private void setSmallLabel(LinearLayout btn, String text) {
        if (btn != null && btn.getChildCount() > 0 && btn.getChildAt(0) instanceof TextView)
            ((TextView) btn.getChildAt(0)).setText(text);
    }

    private void setBtnLabel(LinearLayout btn, String text) {
        if (btn != null && btn.getChildCount() > 1 && btn.getChildAt(1) instanceof TextView)
            ((TextView) btn.getChildAt(1)).setText(text);
    }

    private void setBtnIcon(LinearLayout btn, String icon) {
        if (btn == null || btn.getChildCount() == 0) return;
        View v = btn.getChildAt(0);
        if (v == null || !"icon".equals(v.getTag())) return;
        if (v instanceof TextView) try { ((TextView) v).setText(icon); } catch (Throwable ignored) {}
    }

    private LinearLayout smallBtn(String label, int color, View.OnClickListener click) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER);
        l.setBackground(UiKit.round(0xAA1C2333, 14, this));
        l.setPadding(UiKit.dp(this, 8), UiKit.dp(this, 9), UiKit.dp(this, 8), UiKit.dp(this, 9));
        l.addView(UiKit.text(this, label, 11, color));
        l.setOnClickListener(click);
        UiKit.press(l);
        return l;
    }

    private void ensureAudioPermission() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
        } else {
            VoipManager.get().retryAudio(this);
        }
    }

    /** 2.0.4：H264 解码输出面绑定 + 画面载体切换 */
    private void bindRemoteSurface() {
        if (preview == null) return;
        try {
            VoipVideoEngine ve = VoipManager.get().video();
            boolean h264 = ve.codec() == com.yuegchat.app.voip.VoipControl.CODEC_H264;
            preview.setH264Mode(h264);
            if (h264) ve.setRemoteSurface(preview.remoteSurface());
        } catch (Throwable ignored) {}
    }

    private void ensureCameraThenPreview() {
        if (preview == null || !video) return;
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.CAMERA)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        try {
            VoipManager.get().attachVideo(preview.holder(), frameListener);
            VoipVideoEngine ve = VoipManager.get().video();
            if (!ve.isRunning()) preview.setHint("摄像头不可用 · 加密音频通话不受影响");
            else if (VoipManager.get().state() == VoipManager.ACTIVE)
                preview.setHint("画面已接通 · " + ve.status());
        } catch (Throwable t) { preview.setHint("视频面未就绪 · 加密音频通话正常"); }
    }

    /** 一行摘要 / 展开全文，避免诊断文本把通话页刷成一大坨 */
    private void renderDiag() {
        // 2.0.5：绝不在这里绑解码面（每秒 onTick 会调），只在 surfaceCreated /
        // 编码链路切换 / onState 变化时调 bindRemoteSurface()，防 MediaCodec 反复重建。
        if (audioText == null) return;
        try {
            String d = VoipManager.get().audioDiag();
            String st = VoipManager.get().audio().status();
            String vd = video ? "\n" + VoipManager.get().video().status() : "";
            if (diagExpanded) audioText.setText("音视频诊断（点击收起）：\n" + d + "\n" + st + vd);
            else {
                String brief = st.length() > 48 ? st.substring(0, 48) + "…" : st;
                String ks = VoipManager.get().keySourceName();
                audioText.setText("诊断 · " + brief + " · 密钥 " + ks + " · 点击展开");
            }
        } catch (Throwable ignored) {}
    }

    private void ensureAudioThenAccept() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        VoipManager.get().accept(this);
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == REQ_CAMERA) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) ensureCameraThenPreview();
            else if (preview != null) preview.setHint("相机权限未授予 · 加密音频通话正常");
            return;
        }
        if (code == REQ_AUDIO) {
            boolean granted = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
            if (VoipManager.get().state() == VoipManager.INCOMING) {
                if (granted) VoipManager.get().accept(this);
                else {
                    UiKit.toast(this, "麦克风权限被拒绝，无法进行语音通话");
                    VoipManager.get().reject(this);
                    UiKit.back(this);
                }
            } else {
                if (granted) { VoipManager.get().retryAudio(this); UiKit.toast(this, "麦克风已授权，正在恢复音频"); }
                else UiKit.toast(this, "麦克风权限被拒绝，通话将没有声音");
            }
        }
    }

    private void render(int state, String info) {
        if (stateText == null) return;
        boolean incoming = state == VoipManager.INCOMING;
        incomingRow.setVisibility(incoming ? View.VISIBLE : View.GONE);
        activeRow.setVisibility(incoming ? View.GONE : View.VISIBLE);
        stateText.setText(info == null ? "" : info);
        syncMuteButton();
        bindRemoteSurface();
        if (linkText != null) linkText.setText("🔒 端到端加密 · "
                + VoipManager.get().codecName() + " · 密钥 " + VoipManager.get().keySourceName());
        if (state == VoipManager.ACTIVE && video && preview != null) try {
            ensureCameraThenPreview();
        } catch (Throwable ignored) {}
        renderDiag();
        stateText.setTextColor(state == VoipManager.ACTIVE
                ? (video ? com.yuegchat.app.yec.YecUiContract.VIDEO
                         : com.yuegchat.app.yec.YecUiContract.VOICE)
                : UiKit.TEXT_SUB);
        if (state == VoipManager.ACTIVE) timerText.setText(fmt(0));
        else timerText.setText("");
    }

    private String fmt(long sec) {
        return String.format("%02d:%02d", sec / 60, sec % 60);
    }

    @Override public void onState(int state, String info) {
        render(state, info);
        // 1.0.48：对端挂断后不再定格在「通话已结束」页，短暂显示结果后自动返回上一页
        if (state == VoipManager.IDLE && VoipManager.get().consumeRemoteEnd() && !autoFinishing) {
            autoFinishing = true;
            try {
                com.yuegchat.app.core.AppExecutors.mainDelayed(new Runnable() {
                    @Override public void run() {
                        if (!isFinishing()) UiKit.back(VoipCallActivity.this);
                    }
                }, 900L);
            } catch (Throwable ignored) { UiKit.back(VoipCallActivity.this); }
        }
    }
    @Override public void onTick(long seconds) {
        if (timerText != null) timerText.setText(fmt(seconds));
        // 2.0.5：诊断展开时每秒刷新，折叠时每 3 秒一次，降低主线程字符串/绘制负担
        if (diagExpanded || seconds % 3 == 0) renderDiag();
    }

    @Override protected void onResume() {
        super.onResume();
        VoipManager.get().setListener(this);
        com.yuegchat.app.yec.YecDispatcher.get().schedule("voip-render",
                com.yuegchat.app.yec.YecDispatcher.CRITICAL,
                new Runnable() { @Override public void run() {
                    render(VoipManager.get().state(), VoipManager.get().info());
                }});
    }
    @Override protected void onDestroy() {
        if (video) try { VoipManager.get().video().setEnabled(false); }
        catch (Throwable ignored) {}
        VoipManager.get().setListener(null); super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (VoipManager.get().state() != VoipManager.IDLE) VoipManager.get().hangup(this);
        UiKit.back(this);
    }
}
