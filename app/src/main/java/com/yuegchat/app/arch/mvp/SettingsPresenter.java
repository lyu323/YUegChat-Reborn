package com.yuegchat.app.arch.mvp;

import android.app.Activity;

import com.yuegchat.app.ui.UiKit;

/**
 * 真实接入点②：设置中心走 MVP。
 * 旧版 6 个 onClick 里各自读 prefs、写 prefs、applyTheme、repaint、toast，
 * View 承担了全部决策；现在决策集中到 Presenter，View 只更新行值与重绘。
 */
public final class SettingsPresenter extends MvpPresenter<SettingsContract.View>
        implements SettingsContract.Presenter {

    public static final String K_TEXT_SCALE = "text_scale", K_ACCENT = "accent",
            K_RADIUS = "radius", K_ANIMATION = "animation", K_IMMERSIVE = "immersive";

    @Override public String valueOf(String key) {
        Activity a = activity;
        if (a == null) return "";
        if (K_TEXT_SCALE.equals(key)) return UiKit.textScaleName(a);
        if (K_ACCENT.equals(key)) return UiKit.accentName(a);
        if (K_RADIUS.equals(key)) return UiKit.radiusName(a);
        if (K_ANIMATION.equals(key)) return UiKit.animation(a) ? "已开启" : "已关闭";
        if (K_IMMERSIVE.equals(key)) return UiKit.immersive(a) ? "已开启" : "已关闭";
        return "";
    }

    @Override public void cycleTextScale() {
        Activity a = activity; if (a == null) return;
        int cur = repo.getInt(a, K_TEXT_SCALE, 1);
        repo.putInt(a, K_TEXT_SCALE, (cur + 1) % 4);
        changed(K_TEXT_SCALE, "已切换为「" + valueOf(K_TEXT_SCALE) + "」", true);
    }

    @Override public void cycleAccent() {
        Activity a = activity; if (a == null) return;
        int cur = repo.getInt(a, K_ACCENT, 0);
        repo.putInt(a, K_ACCENT, (cur + 1) % UiKit.ACCENT_COUNT);
        try { UiKit.applyTheme(a); } catch (Throwable ignored) {}
        changed(K_ACCENT, "已切换为「" + valueOf(K_ACCENT) + "」", true);
    }

    @Override public void cycleRadius() {
        Activity a = activity; if (a == null) return;
        int cur = repo.getInt(a, K_RADIUS, 1);
        repo.putInt(a, K_RADIUS, (cur + 1) % UiKit.RADIUS_COUNT);
        changed(K_RADIUS, "", true);
    }

    @Override public void toggleAnimation() {
        Activity a = activity; if (a == null) return;
        repo.putBoolean(a, K_ANIMATION, !UiKit.animation(a));
        changed(K_ANIMATION, "", false);
    }

    @Override public void toggleImmersive() {
        Activity a = activity; if (a == null) return;
        repo.putBoolean(a, K_IMMERSIVE, !UiKit.immersive(a));
        try { UiKit.applyImmersive(a); } catch (Throwable ignored) {}
        changed(K_IMMERSIVE, "", false);
    }

    /** 1.0.41：静态主题只需一次性重扫字号与图标，无玻璃叠层/动效时钟 */
    @Override public void repaintAll() {
        repaint();
        changed("overlay", "静态外观已刷新", false);
    }

    private void changed(String key, String toast, boolean needRepaint) {
        if (view != null) view.onPrefChanged(key, valueOf(key));
        if (needRepaint) repaint();
        if (toast != null && !toast.isEmpty()) message(toast);
    }
}
