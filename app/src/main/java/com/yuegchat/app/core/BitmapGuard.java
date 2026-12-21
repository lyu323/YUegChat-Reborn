package com.yuegchat.app.core;

import android.app.Activity;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

/**
 * 1.0.58 · 位图生命周期守卫 —— 彻底根治 X100s Pro「Canvas: trying to use a
 * recycled bitmap」逐帧崩溃 / 莫名退出。
 *
 * 用户崩溃日志（main-looper 与 yec-guard 同秒重复 4 次）：
 *   BitmapDrawable.draw → ImageView.onDraw → ... → ScrollView.draw → ViewRootImpl.performDraw
 * 旧版 1.0.55 只在视频面去掉 inPurgeable、VoipVideoPreview 不 recycle 旧帧，
 * 但**全工程还有 30+ 处 imageView.setImageBitmap / new BitmapDrawable**，
 * 任何一处位图被别处回收（缓存淘汰、扫码临时位图、资料卡压缩、主题重建），
 * ImageView 仍持有 BitmapDrawable，绘制链每帧抛异常；守卫只是节流日志，
 * 坏 drawable 不去掉就会一直崩到系统杀进程。
 *
 * 三层根治：
 *  ① SafeBitmapDrawable：draw() 前校验 isRecycled，坏帧静默跳过并摘掉 drawable，
 *     从「绘制入口」杜绝异常抛出，而不是靠外层 catch
 *  ② set()/drawable()：全工程统一替换 setImageBitmap / new BitmapDrawable
 *  ③ sanitize()：回前台与异常发生时遍历视图树，清掉已被回收的位图、
 *     把普通 BitmapDrawable 包装成 SafeBitmapDrawable；heal() 主动断掉重绘链
 *
 * 边界：不 recycle 任何仍被 View 持有的位图（交给 GC），不申请权限、不反射、不用隐藏 API。
 */
public final class BitmapGuard {

    private static volatile int healed = 0, badCleared = 0, wrapped = 0;
    private static volatile long lastHealAt = 0L;
    private static final long HEAL_THROTTLE_MS = 800L;

    private BitmapGuard() {}

    /** 安全 drawable：位图已被回收时直接不绘制，绝不让异常冲出 ViewRootImpl */
    public static final class SafeBitmapDrawable extends BitmapDrawable {
        public SafeBitmapDrawable(Resources res, Bitmap b) { super(res, b); }

        @Override public void draw(Canvas canvas) {
            Bitmap b = null;
            try { b = getBitmap(); } catch (Throwable ignored) {}
            if (b == null || b.isRecycled()) return;
            try { super.draw(canvas); }
            catch (Throwable t) {
                // 系统绘制期位图状态再变（例如其它线程刚好回收）：吞掉，
                // 由 sanitize/heal 在下一帧清掉，绝不让异常杀进程
            }
        }
    }

    public static Drawable drawable(Resources res, Bitmap b) {
        if (b == null || b.isRecycled()) return null;
        return new SafeBitmapDrawable(res, b);
    }

    /** 统一替换 setImageBitmap：先摘旧 drawable，再挂安全 drawable，不 recycle 旧位图 */
    public static void set(ImageView iv, Bitmap b) {
        if (iv == null) return;
        try { iv.setImageDrawable(null); } catch (Throwable ignored) {}
        if (b == null || b.isRecycled()) return;
        try { iv.setImageDrawable(new SafeBitmapDrawable(iv.getResources(), b)); }
        catch (Throwable ignored) {}
    }

    private static Drawable wrap(Drawable d, Resources res) {
        if (d instanceof SafeBitmapDrawable) return d;
        if (!(d instanceof BitmapDrawable)) return d;
        Bitmap b;
        try { b = ((BitmapDrawable) d).getBitmap(); } catch (Throwable t) { return null; }
        if (b == null || b.isRecycled()) return null;
        SafeBitmapDrawable s = new SafeBitmapDrawable(res, b);
        try {
            s.setGravity(((BitmapDrawable) d).getGravity());
            s.setFilterBitmap(((BitmapDrawable) d).getPaint().isFilterBitmap());
        } catch (Throwable ignored) {}
        wrapped++;
        return s;
    }

    /** 视图树体检：清坏位图 + 包装未受保护的 BitmapDrawable；返回清掉的坏位图数 */
    public static int sanitize(View v) {
        if (v == null) return 0;
        int bad = 0;
        try {
            if (v instanceof ImageView) {
                ImageView iv = (ImageView) v;
                Drawable d = iv.getDrawable();
                if (d instanceof BitmapDrawable) {
                    Drawable w = wrap(d, iv.getResources());
                    if (w == null) { iv.setImageDrawable(null); bad++; badCleared++; }
                    else if (w != d) iv.setImageDrawable(w);
                }
                Drawable bg = v.getBackground();
                if (bg instanceof BitmapDrawable && !(bg instanceof SafeBitmapDrawable)) {
                    Drawable w = wrap(bg, v.getResources());
                    if (w == null) { v.setBackground(null); bad++; badCleared++; }
                    else if (w != bg) v.setBackground(w);
                }
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) bad += sanitize(g.getChildAt(i));
            }
        } catch (Throwable ignored) {}
        return bad;
    }

    /** 页面回前台体检：节流 + 主线程，避免视图树未挂载时遍历 */
    public static void sanitizeAsync(final Activity a) {
        if (a == null) return;
        try {
            AppExecutors.main(new Runnable() {
                @Override public void run() {
                    try {
                        View root = a.getWindow() == null ? null : a.getWindow().getDecorView();
                        if (root != null) sanitize(root);
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    /** 绘制异常自愈：立即断掉坏 drawable 的逐帧重绘链（节流防风暴） */
    public static void heal() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastHealAt < HEAL_THROTTLE_MS) return;
        lastHealAt = now;
        healed++;
        final Activity a = com.yuegchat.app.App.foreground();
        if (a == null) return;
        try {
            AppExecutors.main(new Runnable() {
                @Override public void run() {
                    try {
                        View root = a.getWindow() == null ? null : a.getWindow().getDecorView();
                        if (root != null) sanitize(root);
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    /** 异常是否属于「位图被回收」的绘制崩溃（含厂商包装的 RuntimeException） */
    public static boolean isRecycledBitmap(Throwable t) {
        if (t == null) return false;
        String m = t.getMessage();
        if (m != null && (m.contains("recycled bitmap") || m.contains("trying to use a recycled")))
            return true;
        try {
            for (StackTraceElement e : t.getStackTrace()) {
                String c = e.getClassName();
                if (c.contains("BitmapDrawable") || c.contains("BaseCanvas.throwIfCannotDraw")
                        || c.contains("RecordingCanvas.throwIfCannotDraw")) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static int healed() { return healed; }
    public static int badCleared() { return badCleared; }
    public static int wrappedDrawables() { return wrapped; }

    public static String status() {
        return "位图守卫 · 自愈 " + healed + " 次 / 清坏图 " + badCleared
                + " / 包装 " + wrapped + " · SafeBitmapDrawable 全量挂载";
    }

    /** 自检：纯契约，不碰视图树、不读设备状态 */
    public static boolean selfTest() {
        return HEAL_THROTTLE_MS >= 800L
                && isRecycledBitmap(new RuntimeException(
                        "Canvas: trying to use a recycled bitmap android.graphics.Bitmap@abc"))
                && drawable(null, null) == null
                && status().contains("位图守卫");
    }
}
