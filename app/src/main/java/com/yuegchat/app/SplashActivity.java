package com.yuegchat.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.yuegchat.app.activities.HomeActivity;
import com.yuegchat.app.activities.LoginActivity;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.utils.SessionManager;

import java.util.Random;

/**
 * 启动页 3D 动画：android.graphics.Camera 做透视旋转线框 logo + 景深粒子 + 透视网格地面，
 * 纯 Canvas 绘制，零 3D 库、零 OpenGL、零网络。所有动画在页面销毁时彻底清理。
 */
public class SplashActivity extends AppCompatActivity {

    private FrameLayout rootLayout;
    private Cyber3DView cyber;
    private final Handler handler = new Handler();
    private Runnable goRunnable;
    private Runnable degradeRunnable;

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        getWindow().setFlags(1024, 1024);
        getWindow().getDecorView().setSystemUiVisibility(1028);
        try { UiKit.applyImmersive(this); UiKit.applyTheme(this); } catch (Throwable ignored) {}

        // 1.0.23：启动阶段降级（看门狗发现主线程阻塞 / 连续启动失败安全模式）时跳过重动画
        boolean degraded = com.yuegchat.app.core.StartupGuard.degraded();
        boolean anim = UiKit.animation(this) && !degraded;
        int accent = UiKit.accent(this);

        rootLayout = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{UiKit.C_080A14, UiKit.C_0F1A2B, UiKit.C_0A0E17});
        rootLayout.setBackground(bg);

        cyber = new Cyber3DView(this, accent, anim, degraded);
        rootLayout.addView(cyber, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout center = new LinearLayout(this);
        center.setOrientation(1);
        center.setGravity(17);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-1, -1);
        rootLayout.addView(center, clp);

        // 3D 线框上方叠加品牌名（逐字 3D 翻转淡入）
        LinearLayout letters = new LinearLayout(this);
        letters.setOrientation(0);
        letters.setGravity(17);
        String brand = "YUegChat";
        for (int i = 0; i < brand.length(); i++) {
            TextView t = new TextView(this);
            t.setText(String.valueOf(brand.charAt(i)));
            t.setTextSize(34.0f);
            t.setTextColor(accent);
            t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            t.setShadowLayer(18.0f, 0, 0, accent & 0x00FFFFFF | 0x44000000);
            if (anim) {
                t.setAlpha(0.0f);
                t.setScaleX(0.2f);
                t.setRotationY(-85.0f);
                t.animate().alpha(1.0f).scaleX(1.0f).rotationY(0.0f)
                        .setDuration(560L).setStartDelay(260L + i * 55L)
                        .setInterpolator(new OvershootInterpolator(0.7f)).start();
            }
            letters.addView(t);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(220);
        center.addView(letters, lp);

        TextView sub = new TextView(this);
        sub.setText("加密聊天 · 安全通信 · 科技连接");
        sub.setTextSize(13.0f);
        sub.setTextColor(UiKit.C_B0D8E0);
        sub.setLetterSpacing(0.12f);
        if (anim) {
            sub.setAlpha(0.0f);
            sub.setTranslationY(dp(18));
            sub.animate().alpha(1.0f).translationY(0).setDuration(460L)
                    .setStartDelay(760L).setInterpolator(new DecelerateInterpolator()).start();
        }
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.topMargin = dp(10);
        center.addView(sub, sp);

        // 进度渐变线
        View bar = new View(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0, accent, UiKit.C_7C4DFF, 0});
        bar.setBackground(g);
        if (anim) {
            bar.setAlpha(0.0f);
            bar.animate().alpha(0.9f).setDuration(340L).setStartDelay(940L).start();
        }
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(200), dp(2));
        bp.topMargin = dp(22);
        center.addView(bar, bp);
        TextView skip = UiKit.text(this, "轻触跳过", 11, UiKit.C_B0D8E0);
        LinearLayout.LayoutParams skp = new LinearLayout.LayoutParams(-2, -2);
        skp.topMargin = dp(14);
        center.addView(skip, skp);

        setContentView(rootLayout);
        // 点击任意处可立即跳过，不必等满动画；低端机/降级时只留 700ms
        rootLayout.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goHome(); }
        });
        goRunnable = new Runnable() {
            @Override public void run() { goHome(); }
        };
        handler.postDelayed(goRunnable, degraded ? 600L : 1200L);
        // 看门狗发现主线程阻塞后立刻放行，不等满动画时长
        degradeRunnable = new Runnable() {
            @Override public void run() {
                if (gone || isFinishing()) return;
                if (com.yuegchat.app.core.StartupGuard.degraded()) { goHome(); return; }
                handler.postDelayed(this, 300L);
            }
        };
        handler.postDelayed(degradeRunnable, 300L);
    }

    private boolean gone = false;

    private void goHome() {
        if (gone || isFinishing()) return;   // 幂等：点击跳过与定时任务不会重复 startActivity
        gone = true;
        try { handler.removeCallbacks(goRunnable); handler.removeCallbacks(degradeRunnable); }
        catch (Throwable ignored) {}
        Intent intent;
        if (SessionManager.getInstance(this).isLoggedIn()) intent = new Intent(this, HomeActivity.class);
        else intent = new Intent(this, LoginActivity.class);
        try { com.yuegchat.app.core.Router.start(SplashActivity.this, intent); } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("SplashActivity goHome", t);
            return;
        }
        finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { handler.removeCallbacksAndMessages(null); } catch (Throwable ignored) {}
        try { if (cyber != null) cyber.release(); } catch (Throwable ignored) {}
    }

    private int dp(int v) { return UiKit.dp(this, v); }

    /** 透视 3D 场景：旋转线框 logo + 透视网格地面 + z 景深粒子 + 光晕脉冲 */
    static class Cyber3DView extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Camera camera = new Camera();
        private final Matrix matrix = new Matrix();
        private final Random rnd = new Random();
        private final int accent;
        private final boolean animate;
        private float phase = 0f;
        private ValueAnimator animator;
        private long lastFrame = 0L;
        private final android.graphics.Path wire = new android.graphics.Path();
        private RadialGradient halo;
        private float[][] stars;
        private static int STAR_COUNT = 32;

        Cyber3DView(Context c, int accent, boolean animate, boolean lite) {
            super(c);
            this.accent = accent;
            this.animate = animate;
            int count = lite ? 14 : 32;   // 降级时减少粒子与网格开销
            STAR_COUNT = count;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2.2f);
            dot.setStyle(Paint.Style.FILL);
            stars = new float[STAR_COUNT][4]; // x, y, z, size
            for (int i = 0; i < STAR_COUNT; i++) {
                stars[i][0] = rnd.nextFloat();
                stars[i][1] = rnd.nextFloat();
                stars[i][2] = 0.2f + rnd.nextFloat() * 1.8f;   // 景深
                stars[i][3] = 1.0f + rnd.nextFloat() * 2.6f;
            }
            if (animate) {
                animator = ValueAnimator.ofFloat(0f, 1f);
                animator.setDuration(4200L);
                animator.setRepeatCount(ValueAnimator.INFINITE);
                animator.setInterpolator(new android.view.animation.LinearInterpolator());
                animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(ValueAnimator a) {
                        phase = (Float) a.getAnimatedValue();
                        for (int i = 0; i < STAR_COUNT; i++) {
                            stars[i][1] -= 0.0016f / stars[i][2];
                            if (stars[i][1] < -0.05f) {
                                stars[i][1] = 1.05f;
                                stars[i][0] = rnd.nextFloat();
                            }
                        }
                        // 30fps 节流：低端机不再每 16ms 重绘整套网格/粒子
                        long now = android.os.SystemClock.elapsedRealtime();
                        if (now - lastFrame >= 32L) { lastFrame = now; invalidate(); }
                    }
                });
                animator.start();
            }
        }

        void release() {
            if (animator != null) { animator.cancel(); animator = null; }
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            release();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cx = w / 2f, cy = h / 2f - dp(60);
            float t = phase * 360f;

            // 背景光晕（脉冲）
            float pulse = 0.86f + 0.14f * (float) Math.sin(phase * Math.PI * 2);
            if (halo == null) halo = new RadialGradient(cx, cy, dp(150),
                    accent & 0x00FFFFFF | 0x33000000, Color.TRANSPARENT, Shader.TileMode.CLAMP);
            glow.setShader(halo);
            canvas.save();
            canvas.scale(pulse, pulse, cx, cy);
            canvas.drawCircle(cx, cy, dp(150), glow);
            canvas.restore();
            glow.setShader(null);

            // 景深粒子：近大远小，带透视投影
            for (float[] s : stars) {
                float scale = 1f / s[2];
                float px = cx + (s[0] - 0.5f) * w * scale * 0.72f;
                float py = cy + (s[1] - 0.5f) * h * scale * 0.72f;
                if (px < 0 || px > w || py < 0 || py > h) continue;
                int alpha = (int) (150 * Math.min(1f, 1.15f - s[2] * 0.42f));
                dot.setColor(Color.argb(Math.max(20, alpha),
                        Color.red(accent), Color.green(accent), Color.blue(accent)));
                canvas.drawCircle(px, py, s[3] * scale, dot);
                // 近景粒子带短拖尾，强化 z 景深（仅少量，避免每帧多绘制开销）
                if (s[2] < 0.9f) {
                    canvas.drawLine(px, py, px, py + s[3] * scale * 3.2f, dot);
                }
            }

            // 透视网格地面：Camera 俯仰后画网格
            drawGrid(canvas, cx, h * 0.72f, w, t);

            // 3D 旋转线框 logo（三层同心六边形，Camera 绕 Y/X 旋转）
            drawWireLogo(canvas, cx, cy, t);
        }

        private void drawGrid(Canvas canvas, float cx, float baseY, float w, float t) {
            canvas.save();
            camera.save();
            camera.rotateX(-62f);
            camera.getMatrix(matrix);
            camera.restore();
            matrix.preTranslate(-cx, -baseY);
            matrix.postTranslate(cx, baseY);
            canvas.concat(matrix);
            int c = accent & 0x00FFFFFF | 0x2A000000;
            line.setColor(c);
            line.setStrokeWidth(1.0f);
            float span = w * 1.5f, step = dp(STAR_COUNT <= 20 ? 72 : 56);
            for (float x = -span; x <= span; x += step) {
                canvas.drawLine(cx + x, baseY - span, cx + x, baseY + span, line);
            }
            float drift = (t / 360f) * step;
            for (float y = -span + drift; y <= span; y += step) {
                // 远端网格随距离渐隐，形成曲面纵深而不是平铺等亮线
                int a = (int) (0x2A * (1f - Math.min(0.85f, Math.abs(y) / span)));
                line.setColor(accent & 0x00FFFFFF | (Math.max(8, a) << 24));
                canvas.drawLine(cx - span, baseY + y, cx + span, baseY + y, line);
            }
            canvas.restore();
        }

        private void drawWireLogo(Canvas canvas, float cx, float cy, float t) {
            float r = dp(74);
            for (int layer = 0; layer < 3; layer++) {
                canvas.save();
                camera.save();
                camera.rotateY(t + layer * 24f);
                camera.rotateX(16f * (float) Math.sin((t + layer * 40f) * Math.PI / 180f));
                camera.getMatrix(matrix);
                camera.restore();
                matrix.preTranslate(-cx, -cy);
                matrix.postTranslate(cx, cy);
                canvas.concat(matrix);
                float rr = r - layer * dp(13);
                int alpha = 230 - layer * 55;
                line.setColor(Color.argb(alpha, Color.red(accent), Color.green(accent), Color.blue(accent)));
                line.setStrokeWidth(layer == 0 ? 3.0f : 1.6f);
                wire.reset();
                for (int i = 0; i <= 6; i++) {
                    double a = Math.toRadians(-90 + i * 60);
                    float x = cx + (float) (rr * Math.cos(a));
                    float y = cy + (float) (rr * Math.sin(a));
                    if (i == 0) wire.moveTo(x, y); else wire.lineTo(x, y);
                }
                canvas.drawPath(wire, line);
                canvas.restore();
            }
            // 中心光点
            dot.setColor(Color.argb(220, Color.red(accent), Color.green(accent), Color.blue(accent)));
            canvas.drawCircle(cx, cy, dp(5) + 2f * (float) Math.sin(t * Math.PI / 90f), dot);
        }

        // 1.0.41：drawGlassBlobs / drawOrbits 动态特效实现已删除（静态开屏只保留 3D 线框与网格）

        private int dp(int v) {
            return (int) (v * getResources().getDisplayMetrics().density);
        }
    }
}
