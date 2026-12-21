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

import javax.crypto.spec.SecretKeySpec;

/**
 * 2.0.9 · 屏幕共享会话页（共享方 / 观看方共用，接入全新 UI 架构）。
 *
 * 观看端黑屏的两个根因已修：
 *  · 采集服务不再由网络线程拉起（前台 Activity 直接 prepare）→ 不再 0 帧
 *  · 加密帧分片传输、观看端按帧号重组后 GCM 认证 → 不再被 64000 上限/IP 分片丢弃
 *
 * 页面实时显示 diagnosis()：服务/会话/帧/分片/语音/失败原因，不再"黑屏无提示"。
 * 位图 inBitmap 双缓冲复用，杜绝 recycled bitmap 绘制崩溃与内存堆积（闪退治理）。
 */
public final class ScreenShareActivity extends Activity {

    private volatile boolean running = false;
    private String mode = "viewer", peer = "";
    private ImageView screen;
    private TextView status, diag;
    private TextView muteBtn;
    private DatagramSocket socket;
    private final Object bitmapLock = new Object();
    private Bitmap displayed, spare;
    private SecretKeySpec key;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        mode = getIntent().getStringExtra("mode");
        peer = getIntent().getStringExtra("peer");
        if (mode == null) mode = "viewer";
        if (peer == null) peer = "";

        DesignSystem.Screen s = DesignSystem.screen(this, "屏幕共享",
                "YEC 加密逐帧传输 · 可同时说话 · 不依赖摄像头与视频通话");
        LinearLayout root = s.box;

        status = s.statusLine;
        status.setText("正在建立加密屏幕会话…");

        // 画面容器：语义卡片 + FIT_CENTER，黑底即"尚无帧"，不做假图
        LinearLayout frameCard = DesignSystem.card(this);
        screen = new ImageView(this);
        screen.setBackgroundColor(DesignTokens.BG_BASE);
        screen.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 420));
        frameCard.addView(screen, lp);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = UiKit.dp(this, DesignTokens.SPACE_3);
        root.addView(frameCard, cp);

        diag = new TextView(this);
        diag.setTextColor(DesignTokens.TEXT_TERTIARY);
        diag.setTextSize(DesignTokens.TEXT_LABEL);
        diag.setPadding(0, UiKit.dp(this, DesignTokens.SPACE_3), 0,
                UiKit.dp(this, DesignTokens.SPACE_3));
        root.addView(diag);

        muteBtn = DesignSystem.primaryButton(this, "静音 / 取消静音",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean m = ScreenShareAudio.toggleMute();
                muteBtn.setText(m ? "取消静音" : "静音 / 取消静音");
            }
        });
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
        mp.topMargin = UiKit.dp(this, DesignTokens.SPACE_2);
        root.addView(muteBtn, mp);

        root.addView(DesignSystem.primaryButton(this,
                "host".equals(mode) ? "停止共享" : "结束观看",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                YecScreenShare.stop(ScreenShareActivity.this, true);
                UiKit.back(ScreenShareActivity.this);
            }
        }), mp);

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
        refreshDiag();
    }

    private void refreshDiag() {
        if (diag != null) diag.setText(YecScreenShare.diagnosis()
                + "\n" + ScreenShareAudio.status()
                + "\n" + DesignSystem.status());
    }

    /** 共享方状态刷新：2 秒一次，只更新文本，不重建视图树 */
    private void startHostStatus() {
        AppExecutors.mainDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing() || !"host".equals(mode)) return;
                if (!YecScreenShare.hosting()) { UiKit.back(ScreenShareActivity.this); return; }
                if (status != null) status.setText("正在共享本机屏幕 · 已发送 "
                        + YecScreenShare.framesSent() + " 帧 · 对端 "
                        + (YecScreenShare.peerIp().isEmpty() ? "等待接收" : YecScreenShare.peerIp()));
                refreshDiag();
                AppExecutors.mainDelayed(this, 2000L);
            }
        }, 2000L);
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
                    while (running && YecScreenShare.viewing()) {
                        try {
                            pkt.setData(buf);
                            socket.receive(pkt);
                            byte[] jpeg = YecScreenShare.onFragment(
                                    pkt.getData(), pkt.getLength(), key);
                            if (jpeg == null) continue;
                            final Bitmap bmp = decode(jpeg);
                            if (bmp == null) continue;
                            AppExecutors.main(new Runnable() {
                                @Override public void run() {
                                    if (isFinishing() || screen == null) return;
                                    screen.setImageBitmap(bmp);
                                    status.setText("正在观看 " + peer + " 的屏幕 · 已收 "
                                            + YecScreenShare.framesRecv() + " 帧");
                                    refreshDiag();
                                }
                            });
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

    /** inBitmap 双缓冲复用 + 不用 inPurgeable，杜绝 recycled bitmap 绘制崩溃与内存堆积 */
    private Bitmap decode(byte[] jpeg) {
        synchronized (bitmapLock) {
            try {
                BitmapFactory.Options op = new BitmapFactory.Options();
                op.inPreferredConfig = Bitmap.Config.ARGB_8888;
                op.inPurgeable = false; op.inInputShareable = false;
                op.inMutable = true;
                if (spare != null && !spare.isRecycled()) op.inBitmap = spare;
                Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, op);
                if (b != null) { spare = displayed; displayed = b; }
                return b;
            } catch (Throwable t) {
                try {
                    BitmapFactory.Options op2 = new BitmapFactory.Options();
                    op2.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    Bitmap b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, op2);
                    if (b != null) { spare = displayed; displayed = b; }
                    return b;
                } catch (Throwable t2) { return null; }
            }
        }
    }

    @Override protected void onDestroy() {
        running = false;
        try { if (socket != null) socket.close(); } catch (Throwable ignored) {}
        super.onDestroy();
    }
}
