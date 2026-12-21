package com.yuegchat.app.arch.mvp;

/** 设置中心 MVP 契约：View 只渲染，Presenter 只做偏好决策 */
public final class SettingsContract {
    private SettingsContract() {}
    public interface View extends MvpView {}
    public interface Presenter {
        void cycleTextScale();
        void cycleAccent();
        void cycleRadius();
        void toggleAnimation();
        void toggleImmersive();
        void repaintAll();
        String valueOf(String key);
    }
}
