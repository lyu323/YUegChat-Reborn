package com.yuegchat.app.voip;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.yuegchat.app.ui.UiKit;

/**
 * 1.0.54 · 视频通话画面区（微信/QQ 式：对端大画面 + 本机小窗）。
 *
 * 旧版只是一块 SurfaceView 显示本机摄像头，并写着"对端视频编码通道未启用"。
 * 现在对端帧由 VoipVideoEngine 解密后经 onRemoteFrame() 推到这里，
 * 本机小窗保留右下角画中画，状态提示不再伪造"已收到对端画面"。
 *
 * 本类只管视图；摄像头、加密、UDP 全部收敛在 VoipVideoEngine / VoipManager。
 */
public final class VoipVideoPreview {

    private final FrameLayout root;
    private final SurfaceView local;
    /** 2.0.4：H.264 硬件解码输出面（全屏铺底，与 JPEG 帧 ImageView 二选一） */
    private final SurfaceView remoteSurface;
    private final ImageView remote;
    private final TextView waiting, hint;

    public VoipVideoPreview(Context c, int heightPx) {
        root = new FrameLayout(c);
        root.setBackground(UiKit.round(0xFF080B14, 0, c));

        remoteSurface = new SurfaceView(c);
        remoteSurface.setVisibility(android.view.View.GONE);
        root.addView(remoteSurface, new FrameLayout.LayoutParams(-1, heightPx));

        remote = new ImageView(c);
        remote.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(remote, new FrameLayout.LayoutParams(-1, heightPx));

        // 2.0.5：QQ/微信式等待态 —— 居中胶囊提示，不再是一大块散字压在黑屏上
        waiting = UiKit.text(c, "等待对方画面…\n接通后经 YEC 加密视频帧直连", 12, UiKit.TEXT_SUB);
        waiting.setGravity(Gravity.CENTER);
        waiting.setPadding(UiKit.dp(c, 18), UiKit.dp(c, 12), UiKit.dp(c, 18), UiKit.dp(c, 12));
        waiting.setBackground(UiKit.round(0x661C2333, 14, c));
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(-2, -2);
        wlp.gravity = Gravity.CENTER;
        root.addView(waiting, wlp);

        // 1.0.57：微信/QQ 式画中画 —— 本机小窗固定右下角（旧版在右上角，
        // 与大画面顶部状态栏互相挤压，实机出现「画面被切成几块」的观感）
        int w = UiKit.dp(c, 92), h = UiKit.dp(c, 122);
        local = new SurfaceView(c);
        local.setZOrderMediaOverlay(true);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.gravity = Gravity.BOTTOM | Gravity.END;
        lp.rightMargin = UiKit.dp(c, 12);
        lp.bottomMargin = UiKit.dp(c, 12);
        root.addView(local, lp);

        hint = UiKit.text(c, "视频画面 · 等待接通", 10, UiKit.C_FFFFFF);
        hint.setPadding(UiKit.dp(c, 12), UiKit.dp(c, 6), UiKit.dp(c, 12), UiKit.dp(c, 6));
        hint.setBackground(UiKit.round(0xAA0A0E17, 12, c));
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, -2);
        hp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        hp.topMargin = UiKit.dp(c, 6);
        root.addView(hint, hp);
    }

    /** 1.0.57：沉浸式全屏大画面（对端画面铺满，控件悬浮其上） */
    public void setFullscreen(boolean on) {
        if (!on) return;
        try {
            FrameLayout.LayoutParams sp = (FrameLayout.LayoutParams) remoteSurface.getLayoutParams();
            sp.height = -1; remoteSurface.setLayoutParams(sp);
            FrameLayout.LayoutParams rp = (FrameLayout.LayoutParams) remote.getLayoutParams();
            rp.height = -1; remote.setLayoutParams(rp);
            // 2.0.5：全屏时等待胶囊保持居中，不再被拉成一整屏高
            FrameLayout.LayoutParams wp = (FrameLayout.LayoutParams) waiting.getLayoutParams();
            wp.height = -2; wp.gravity = Gravity.CENTER; waiting.setLayoutParams(wp);
            root.setBackgroundColor(0xFF080B14);
        } catch (Throwable ignored) {}
    }

    public FrameLayout view() { return root; }
    public SurfaceHolder holder() { return local.getHolder(); }

    /** 2.0.4：对端 H.264 解码 Surface（可能为 null，Surface 尚未创建） */
    public android.view.Surface remoteSurface() {
        try {
            SurfaceHolder h = remoteSurface.getHolder();
            return h == null ? null : h.getSurface();
        } catch (Throwable t) { return null; }
    }

    public SurfaceHolder remoteHolder() { return remoteSurface.getHolder(); }

    /** 2.0.4：编码链路切换时，显示对应画面载体 */
    public void setH264Mode(boolean on) {
        try {
            remoteSurface.setVisibility(on ? android.view.View.VISIBLE : android.view.View.GONE);
            remote.setVisibility(on ? android.view.View.GONE : android.view.View.VISIBLE);
            if (on) waiting.setVisibility(android.view.View.GONE);
        } catch (Throwable ignored) {}
    }

    /** 对端解密帧到达（已由引擎 post 到主线程） */
    public void onRemoteFrame(Bitmap b) {
        if (b == null || b.isRecycled()) return;
        try {
            // 1.0.55：先摘掉旧 drawable 再挂新的；绝不 recycle 旧位图（交给 GC），
            // 避免绘制线程正在用旧帧时对象被回收触发 Canvas 崩溃。
            remote.setImageDrawable(null);
            com.yuegchat.app.core.BitmapGuard.set(remote, b);
            waiting.setVisibility(android.view.View.GONE);
            hint.setText("对端画面 · AES-256-GCM 逐帧认证 · UDP 直连");
        } catch (Throwable ignored) {}
    }

    public void setHint(String s) { try { hint.setText(s); } catch (Throwable ignored) {} }
    public void setLocalVisible(boolean on) {
        try { local.setVisibility(on ? android.view.View.VISIBLE : android.view.View.GONE); }
        catch (Throwable ignored) {}
    }

    // 兼容通话页旧调用：实际操作统一委托给 VoipManager 持有的视频引擎
    public boolean isOn() { return VoipManager.get().video().isEnabled(); }
    public void stop() { VoipManager.get().video().setEnabled(false); }
    public boolean start() { VoipManager.get().video().setEnabled(true); return true; }
    public String switchCamera() { return VoipManager.get().video().switchCamera(); }
}
