package com.yuegchat.app.screenshare;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.core.AppExecutors;
import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.design.DesignSystem;
import com.yuegchat.app.design.DesignTokens;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.yec.YecScreenShare;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.spec.SecretKeySpec;

/**
 * 2.0.10 · 屏幕共享会话页（共享方 / 观看方共用，完整实时画面 + 全新 UI 架构）。
 *
 * 2.0.9 的「5 秒左右闪退」根因就在本页：观看端每收到一帧（8fps）就
 * `AppExecutors.main` post 一个 Runnable，里面拼 3 个长诊断字符串 +
 * `status.setText` + `diag.setText` 触发整棵视图树 requestLayout →
 * 主线程分配/布局风暴，几秒内 ANR/GC 回收。本版：
 *  · 帧渲染**去抖**：AtomicBoolean 保证同一时刻最多一个 pending Runnable，
 *    Runnable 只取最新帧（旧帧直接让出），不再 12fps 叠加主线程消息
 *  · 诊断文本 **1 秒一次**且仅内容变化才 setText
 *  · 位图**归还池**：只复用已不再显示的 free 位图，杜绝 inBitmap 覆写正在绘制的帧
 *  · 画面区放大到屏幕 62% 高度 + 「全屏观看」，FIT_CENTER 完整不裁剪
 */
public final class ScreenShareActivity extends Activity {

    private volatile boolean running = false;
    private String mode = "viewer", peer = "";
    private ImageView screen;
    private TextView status, diag;
    private LinearLayout frameCard, contentBox;
    private TextView muteBtn, fullBtn;
    private View headView;
    private DatagramSocket socket;
    private SecretKeySpec key;

    /** 渲染去抖 */
    private final AtomicBoolean renderPending = new AtomicBoolean(false);
    private volatile Bitmap pendingBitmap = null;
    private final Runnable renderTask = new Runnable() {
        @Override public void run() {
            Bitmap b = pendingBitmap;
            pendingBitmap = null;
            if (!isFinishing() && screen != null && b != null && !b.isRecycled()) {
                Bitmap old = displayed;
                screen.setImageBitmap(b);
                displayed = b;
                if (old != null && old != b && !old.isRecycled()) free = old;
            }
            renderPending.set(false);
            if (pendingBitmap != null) scheduleRender();
        }
    };
    private volatile Bitmap displayed = null, free = null;
    private final Object bitmapLock = new Object();

    private volatile String lastDiag = "", lastStatus = "";
    private volatile boolean fullscreen = false;
    private int cardHeightNormal = 0, cardHeightFull = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        mode = getIntent().getStringExtra("mode");
        peer = getIntent().getStringExtra("peer");
        if (mode == null) mode = "viewer";
        if (peer == null) peer = "";

        DesignSystem.Screen s = DesignSystem.screen(this, "屏幕共享",
                "YEC 加密逐帧传输 · 可同时说话 · 不依赖摄像头与视频通话");
        contentBox = s.box;
        headView = s.scroll.getChildAt(0) instanceof LinearLayout
                ? ((LinearLayout) s.scroll.getChildAt(0)).getChildAt(0) : null;
        status = s.statusLine;
        status.setText("正在建立加密屏幕会话…");

        // 完整画面：默认占屏高 62%，全屏模式接近整屏；FIT_CENTER 保证不裁剪
        int hpx = getResources().getDisplayMetrics().heightPixels;
        cardHeightNormal = Math.max(UiKit.dp(this, 420), hpx * 62 / 100);
        cardHeightFull = hpx * 88 / 100;
        frameCard = DesignSystem.card(this);
        screen = new ImageView(this);
        screen.setBackgroundColor(DesignTokens.BG_BASE);
        screen.setScaleType(ImageView.ScaleType.FIT_CENTER);
        frameCard.addView(screen, new LinearLayout.LayoutParams(-1, cardHeightNormal));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = UiKit.dp(this, DesignTokens.SPACE_3);
        contentBox.addView(frameCard, cp);

        diag = new TextView(this);
        diag.setTextColor(DesignTokens.TEXT_TERTIARY);
        diag.setTextSize(DesignTokens.TEXT_LABEL);
        diag.setPadding(0, UiKit.dp(this, DesignTokens.SPACE_3), 0,
                UiKit.dp(this, DesignTokens.SPACE_3));
        contentBox.addView(diag);

        muteBtn = DesignSystem.primaryButton(this, "静音 / 取消静音",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean m = ScreenShareAudio.toggleMute();
                muteBtn.setText(m ? "取消静音" : "静音 / 取消静音");
            }
        });
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
        mp.topMargin = UiKit.dp(this, DesignTokens.SPACE_2);
        contentBox.addView(muteBtn, mp);

        fullBtn = DesignSystem.primaryButton(this, "全屏观看",
                new View.OnClickListener() {
            @Override public void onClick(View v) { toggleFullscreen(); }
        });
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.topMargin = UiKit.dp(this, DesignTokens.SPACE_2);
        contentBox.addView(fullBtn, fp);

        // 2.0.11：画质档与悬浮窗授权，当面可切、可授权
        contentBox.addView(DesignSystem.primaryButton(this, "画质切换（流畅 / 高清 / 超清）",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                int q = YecScreenShare.cycleQuality(ScreenShareActivity.this);
                com.yuegchat.app.design.UiV3.dialog(ScreenShareActivity.this, "画质",
                        "已切换至 " + YecScreenShare.qualityName()
                        + " · JPEG 质量与帧率即时生效，采集宽度下次会话生效");
                applyDiag();
            }
        }), fp);
        contentBox.addView(DesignSystem.primaryButton(this, "开启悬浮窗（切应用可一键返回）",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.screenshare.YecScreenShareOverlay.openSettings(
                        ScreenShareActivity.this);
            }
        }), fp);

        contentBox.addView(DesignSystem.primaryButton(this,
                "host".equals(mode) ? "停止共享" : "结束观看",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                YecScreenShare.stop(ScreenShareActivity.this, true);
                UiKit.back(ScreenShareActivity.this);
            }
        }), fp);

        if ("viewer".equals(mode)) {
            key = YecScreenShare.key(this, peer, YecScreenShare.activePubOrEmpty());
            if (key == null) {
                status.setText("⚠ 帧密钥不可用，无法解密屏幕帧（可先与对方建立会话密钥）");
                YecScreenShare.noteError("观看端帧密钥不可用");
            } else {
                status.setText("正在接收 " + peer + " 的加密屏幕帧…");
                startViewer();
            }
        } else {
            status.setText("正在共享本机屏幕 · 等待对方接收");
            startHostStatus();
        }
        startDiagTick();
        applyDiag();
        // 2.0.12：页面每次回到前台都是一次悬浮窗权限/会话重试点
        try { com.yuegchat.app.screenshare.YecScreenShareOverlay.ensure(
                this, peer, mode); } catch (Throwable ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        // 从系统「悬浮窗」设置页返回时必然走这里 → 授权后立即出现小窗
        try { com.yuegchat.app.screenshare.YecScreenShareOverlay.ensure(
                this, peer, mode); } catch (Throwable ignored) {}
    }

    private void toggleFullscreen() {
        fullscreen = !fullscreen;
        if (headView != null) headView.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        status.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        diag.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        muteBtn.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        for (int i = 0; i < contentBox.getChildCount(); i++) {
            View v = contentBox.getChildAt(i);
            if (v != frameCard && v != fullBtn) v.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        }
        screen.setLayoutParams(new LinearLayout.LayoutParams(-1,
                fullscreen ? cardHeightFull : cardHeightNormal));
        fullBtn.setText(fullscreen ? "退出全屏" : "全屏观看");
    }

    /** 2.0.12：诊断 2s 一次且内容变化才 setText；顺带远端结束检测与悬浮窗兜底重试 */
    private void startDiagTick() {
        AppExecutors.mainDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing()) return;
                // 对面结束共享 → 不再停在旧画面（用户图四问题）
                if (YecScreenShare.remoteStopped()) {
                    try { UiKit.toast(ScreenShareActivity.this, "对方已结束共享，已自动返回"); }
                    catch (Throwable ignored) {}
                    try { com.yuegchat.app.screenshare.YecScreenShareOverlay.detach(); }
                    catch (Throwable ignored) {}
                    finish();
                    return;
                }
                // 2.0.13：自动重连泵（LocalCast/Echoshare/DroidLink），不新建线程
                try { YecScreenShare.pump(ScreenShareActivity.this); } catch (Throwable ignored) {}
                applyDiag();
                try { com.yuegchat.app.screenshare.YecScreenShareOverlay.ensure(
                        ScreenShareActivity.this, peer, mode); } catch (Throwable ignored) {}
                AppExecutors.mainDelayed(this, 2000L);
            }
        }, 2000L);
    }

    private void applyDiag() {
        // 2.0.13：诊断串强制限长（YecStabilityGuard V3），杜绝长 TextView 布局风暴
        String d = com.yuegchat.app.yec.YecStabilityGuard.limitText(
                YecScreenShare.diagnosis()
                + "\n" + com.yuegchat.app.screenshare.YecScreenShareOverlay.status()
                + "\n" + ScreenShareAudio.status()
                + "\n" + com.yuegchat.app.design.UiV3.brief()
                + "\n" + com.yuegchat.app.yec.YecShareMetrics.brief()
                + "\n" + com.yuegchat.app.yec.YecShareRelay.status());
        if (!d.equals(lastDiag)) { lastDiag = d; if (diag != null) diag.setText(d); }
        if ("viewer".equals(mode)) {
            String st = "正在观看 " + peer + " 的屏幕 · 已收 "
                    + YecScreenShare.framesRecv() + " 帧 · 画面变化 "
                    + YecScreenShare.changedFrames() + " 帧"
                    + (YecScreenShare.framesRecv() == 0
                        ? " · 等待对端画面（不误判结束）" : "");
            if (!st.equals(lastStatus)) { lastStatus = st; if (status != null) status.setText(st); }
        }
    }

    private void startHostStatus() {
        AppExecutors.mainDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing() || !"host".equals(mode)) return;
                if (!YecScreenShare.hosting()) { UiKit.back(ScreenShareActivity.this); return; }
                try { YecScreenShare.pump(ScreenShareActivity.this); } catch (Throwable ignored) {}
                String st = "正在共享本机屏幕 · 已发送 " + YecScreenShare.framesSent()
                        + " 帧 / 画面变化 " + YecScreenShare.changedFrames() + " 帧 · 对端 "
                        + (YecScreenShare.peerIp().isEmpty() ? "等待接收" : YecScreenShare.peerIp());
                if (!st.equals(lastStatus)) { lastStatus = st; if (status != null) status.setText(st); }
                AppExecutors.mainDelayed(this, 2000L);
            }
        }, 2000L);
    }

    private void scheduleRender() {
        if (renderPending.compareAndSet(false, true)) AppExecutors.main(renderTask);
    }

    private void startViewer() {
        running = true;
        AppExecutors.loop("screen-viewer", new Runnable() {
            @Override public void run() {
                try {
                    socket = new DatagramSocket(YecScreenShare.SCREEN_PORT);
                    socket.setSoTimeout(1200);
                    try { socket.setReceiveBufferSize(512 * 1024); } catch (Throwable ignored) {}
                    byte[] buf = new byte[YecScreenShare.FRAG_HEADER
                            + YecScreenShare.FRAG_PAYLOAD];
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    long lastAt = System.currentTimeMillis();
                    while (running && YecScreenShare.viewing()) {
                        // 2.0.13 图三误报根治：只有**明确 S_STOP** 才结束会话。
                        // 「暂时收不到帧」是对端会话未就绪/UDP 丢包，由 pump 重发 ACCEPT 自动恢复，
                        // 绝不能等同于「对方已结束共享」（旧版 12s 无帧即 noteRemoteStopped）。
                        if (YecScreenShare.remoteStopped()) {
                            try { YecScreenShare.stop(ScreenShareActivity.this, false); }
                            catch (Throwable ignored) {}
                            break;
                        }
                        long quiet = System.currentTimeMillis() - lastAt;
                        if (quiet > YecScreenShare.BEAT_MS * 2) {
                            YecScreenShare.noteWaiting("链路静默 " + (quiet / 1000)
                                    + "s · 自动重连中（重发接收确认）");
                            com.yuegchat.app.yec.YecShareRelay.noteReconnect();
                            com.yuegchat.app.yec.YecShareMetrics.onGap();
                            try { if (com.yuegchat.app.yec.YecCodecProfile.requestPli())
                                    YecScreenShare.send(ScreenShareActivity.this, peer,
                                            YecScreenShare.S_PLI, ""); }
                            catch (Throwable ignored) {}
                            lastAt = System.currentTimeMillis() - YecScreenShare.BEAT_MS * 2;
                        }
                        try {
                            pkt.setData(buf);
                            socket.receive(pkt);
                            lastAt = System.currentTimeMillis();
                            byte[] jpeg = YecScreenShare.onFragment(
                                    pkt.getData(), pkt.getLength(), key);
                            if (jpeg == null) continue;
                            try { com.yuegchat.app.yec.YecShareMetrics.onRx(jpeg.length); }
                            catch (Throwable ignored) {}
                            Bitmap bmp = decode(jpeg);
                            if (bmp == null) continue;
                            Bitmap drop = pendingBitmap;
                            pendingBitmap = bmp;   // 只保留最新帧，旧帧直接让出给 free
                            if (drop != null && drop != displayed && !drop.isRecycled()) free = drop;
                            scheduleRender();
                        } catch (java.net.SocketTimeoutException ignored) {
                        } catch (Throwable t) {
                            if (running) try { AppLog.e("ScreenShareActivity.recv", t); }
                            catch (Throwable ignored) {}
                        }
                    }
                } catch (Throwable t) {
                    YecScreenShare.noteError("观看端端口绑定失败：" + t.getClass().getSimpleName());
                    try { AppLog.e("ScreenShareActivity.viewer", t); } catch (Throwable ignored) {}
                } finally {
                    try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
                }
            }
        });
    }

    /** 只复用已不再显示的 free 位图；inBitmap 绝不覆写正在绘制的帧 */
    private Bitmap decode(byte[] jpeg) {
        synchronized (bitmapLock) {
            try {
                BitmapFactory.Options op = new BitmapFactory.Options();
                op.inPreferredConfig = Bitmap.Config.ARGB_8888;
                op.inMutable = true;
                Bitmap reuse = free;
                if (reuse != null && !reuse.isRecycled()) op.inBitmap = reuse;
                Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, op);
                if (b != null) free = (b == reuse) ? null : reuse;
                return b;
            } catch (Throwable t) {
                try {
                    BitmapFactory.Options op2 = new BitmapFactory.Options();
                    op2.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, op2);
                } catch (Throwable t2) { return null; }
            }
        }
    }

    @Override protected void onDestroy() {
        running = false;
        try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        // 会话结束或页面销毁时收起悬浮窗，绝不留在桌面形成幽灵窗口
        try { com.yuegchat.app.screenshare.YecScreenShareOverlay.detachIfIdle(); }
        catch (Throwable ignored) {}
        super.onDestroy();
    }
}
