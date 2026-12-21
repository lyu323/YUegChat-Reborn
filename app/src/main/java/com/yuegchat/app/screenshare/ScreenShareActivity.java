package com.yuegchat.app.screenshare;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.yuegchat.app.core.AppExecutors;
import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.yec.YecScreenShare;

import java.net.DatagramPacket;
import java.net.DatagramSocket;

import javax.crypto.spec.SecretKeySpec;

/**
 * 2.0.7 · 屏幕共享会话页（共享方 / 观看方共用）。
 *
 * 观看方在独立 UDP 端口收 YEC 加密帧 → GCM 认证 → BitmapFactory 解码 → ImageView；
 * 位图用 inBitmap 复用，绝不产生「recycled bitmap」绘制崩溃（与 BitmapGuard 同口径）。
 * 停止按钮走 YecScreenShare.stop()：停采集服务 + 发 STOP，不清任务栈、不 killProcess。
 */
public final class ScreenShareActivity extends Activity {

    private volatile boolean running = false;
    private String mode = "viewer", peer = "";
    private ImageView screen;
    private TextView status;
    private DatagramSocket socket;
    /** 双缓冲：解码目标永远是"当前未显示在 ImageView 上"的那张，杜绝绘制期写位图 */
    private final Object bitmapLock = new Object();
    private Bitmap displayed, spare;
    private SecretKeySpec key;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { UiKit.applyImmersive(this); } catch (Throwable ignored) {}
        mode = getIntent().getStringExtra("mode");
        peer = getIntent().getStringExtra("peer");
        if (mode == null) mode = "viewer";
        if (peer == null) peer = "";

        UiKit.Screen s = UiKit.screen(this, "屏幕共享",
                "YEC 加密逐帧传输 · 不依赖摄像头与视频通话");
        LinearLayout root = s.box;
        status = UiKit.text(this, "", 12, UiKit.TEXT_SUB);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 10));
        root.addView(status);

        screen = new ImageView(this);
        screen.setBackgroundColor(UiKit.C_0A0E17);
        screen.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, UiKit.dp(this, 420));
        root.addView(screen, lp);

        root.addView(UiKit.primaryButton(this,
                "host".equals(mode) ? "停止共享" : "结束观看",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                YecScreenShare.stop(ScreenShareActivity.this, true);
                UiKit.back(ScreenShareActivity.this);
            }
        }));

        if ("viewer".equals(mode)) {
            key = YecScreenShare.key(this, peer, YecScreenShare.activePubOrEmpty());
            if (key == null) {
                status.setText("⚠ 帧密钥不可用，无法解密屏幕帧（可先建立会话密钥）");
            } else {
                status.setText("正在接收 " + peer + " 的加密屏幕帧…");
                startViewer();
            }
        } else {
            status.setText("正在共享本机屏幕 · 等待对方接收（YEC 加密帧 UDP "
                    + YecScreenShare.SCREEN_PORT + "）");
            startHostStatus();
        }
    }

    /** 共享方状态刷新：2 秒一次，只更新一行文本，不重建视图树 */
    private void startHostStatus() {
        AppExecutors.mainDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing() || !"host".equals(mode)) return;
                if (!YecScreenShare.hosting()) { UiKit.back(ScreenShareActivity.this); return; }
                if (status != null) status.setText("正在共享本机屏幕 · 已发送 "
                        + YecScreenShare.framesSent() + " 帧 · 对端 "
                        + (YecScreenShare.peerIp().isEmpty() ? "等待接收" : YecScreenShare.peerIp()));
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
                    socket.setReceiveBufferSize(512 * 1024);
                    byte[] buf = new byte[64000];
                    while (running && YecScreenShare.viewing()) {
                        try {
                            DatagramPacket p = new DatagramPacket(buf, buf.length);
                            socket.receive(p);
                            byte[] jpeg = YecScreenShare.openFrame(
                                    p.getData(), p.getLength(), key);
                            if (jpeg == null) continue;
                            final Bitmap bmp = decode(jpeg);
                            if (bmp == null) continue;
                            AppExecutors.main(new Runnable() {
                                @Override public void run() {
                                    if (isFinishing() || screen == null) return;
                                    screen.setImageBitmap(bmp);
                                    if (status != null) status.setText("正在观看 "
                                            + peer + " 的屏幕 · 已收 "
                                            + YecScreenShare.framesRecv()
                                            + " 帧 / 拒绝 " + YecScreenShare.framesRejected());
                                }
                            });
                        } catch (java.net.SocketTimeoutException ignored) {
                        } catch (Throwable t) {
                            if (running) try { AppLog.e("ScreenShareActivity.recv", t); }
                            catch (Throwable ignored) {}
                        }
                    }
                } catch (Throwable t) {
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
                if (b != null) {
                    spare = displayed;
                    displayed = b;
                }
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
