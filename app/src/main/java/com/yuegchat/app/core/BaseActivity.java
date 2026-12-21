package com.yuegchat.app.core;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.yuegchat.app.ui.UiKit;

/**
 * 全 App 页面基类：统一沉浸式、主题色板、返回行为、刷新总线注册、异常兜底与便捷跳转。
 * 旧版 39 个页面各自在 onCreate 里重复 applyImmersive / applyTheme、各自写 onBackPressed、
 * 各自 new Handler，口径不一。子类照常 super.onCreate(b) 即自动获得这些能力。
 */
public class BaseActivity extends AppCompatActivity implements RefreshBus.Client,
        com.yuegchat.app.yec.YecBus.Host {

    private final java.util.List<String> yecTopics = new java.util.ArrayList<String>();
    private String autoTopic;
    private Runnable autoTask;
    private long autoSeen = -1L;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // 应用锁启用后防截屏 / 最近任务缩略图泄露（钱包、密钥、聊天均受益）
        try { if (com.yuegchat.app.utils.AppLock.secureFlag(this))
                getWindow().setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE,
                        android.view.WindowManager.LayoutParams.FLAG_SECURE); } catch (Throwable ignored) {}
        try { UiKit.applyImmersive(this); } catch (Throwable t) { AppLog.e("BaseActivity.immersive", t); }
        try { UiKit.applyTheme(this); } catch (Throwable t) { AppLog.e("BaseActivity.theme", t); }
        RefreshBus.register(this);
        // 1.0.35：所有页面（44 页共用基类）自动进入 YEC 生命周期契约
        try { com.yuegchat.app.yec.YecGuard.get().markForeground(true); } catch (Throwable ignored) {}
    }

    /**
     * 页面订阅 YEC 版本号：数据变化 → 合帧 → 局部刷新，替代 onResume 全量重绘。
     * 子类在 build 之后调用一次即可，销毁时由基类统一解绑。
     */
    protected void yec(final String topic, final Runnable refresh) {
        if (topic == null || refresh == null) return;
        try {
            yecTopics.add(topic);
            com.yuegchat.app.yec.YecStore.get().subscribe(this, topic,
                    new com.yuegchat.app.yec.YecBus.Subscriber() {
                        @Override public boolean onYecEvent(String t, long version) {
                            if (t.equals(autoTopic)) {
                                if (autoSeen == version) return true;   // 粘性初始回调不重复刷
                                autoSeen = version;
                            }
                            yecRequest("yec:" + t, refresh);
                            return true;
                        }
                    });
        } catch (Throwable t) { AppLog.e("BaseActivity.yec", t); }
    }

    /**
     * 版本号驱动的自动刷新：数据版本号没变，从任意二级页返回都零重绘。
     * 这是「返回页面就闪一下」的统一收口，取代各页面 onResume 无条件 refresh()。
     */
    protected void yecAuto(String topic, Runnable refresh) {
        autoTopic = topic; autoTask = refresh;
        try { autoSeen = com.yuegchat.app.yec.YecStore.get().version(topic); } catch (Throwable ignored) {}
        yec(topic, refresh);
    }

    protected int yecTopicCount() { return yecTopics.size(); }

    /** 统一合帧入口：同 key 合并、每帧预算、触摸冻结 */
    protected void yecRequest(String key, Runnable task) {
        try { com.yuegchat.app.yec.YecDispatcher.get().schedule(
                key + "|" + getClass().getSimpleName(),
                com.yuegchat.app.yec.YecDispatcher.NORMAL, task); } catch (Throwable ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        // 1.0.30：色板是全局静态的，主题切换由设置页显式 applyTheme + UiEngine.repaint 完成。
        // 这里再调一次会重置图标缓存并触发全树重扫，返回页面时肉眼可见「闪一下」。
        try { UiKit.applyThemeIfNeeded(this); } catch (Throwable t) { AppLog.e("BaseActivity.resumeTheme", t); }
        // 1.0.35：仅数据版本号变化才触发一次合帧局部刷新
        if (autoTask != null) {
            try {
                long v = com.yuegchat.app.yec.YecStore.get().version(autoTopic);
                if (v != autoSeen) { autoSeen = v; yecRequest("auto", autoTask); }
            } catch (Throwable ignored) {}
        }
    }

    /** 1.0.41：静态主题无动画时钟；触摸事件只告知帧调度区分点击/滑动解冻。 */
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        try { com.yuegchat.app.yec.Yec.get().onTouch(ev); } catch (Throwable ignored) {}
        // 2.0.2：用户真实交互是首启稳定期放行的必要条件（轻量计数，不触发 IO）
        try {
            if (ev != null && ev.getAction() == android.view.MotionEvent.ACTION_DOWN)
                com.yuegchat.app.yec.YecFirstLaunchGate.noteInteraction();
        } catch (Throwable ignored) {}
        try { return super.dispatchTouchEvent(ev); }
        catch (Throwable t) {
            try { com.yuegchat.app.yec.YecFirstLaunchGate.noteException(); }
            catch (Throwable ignored) {}
            try { com.yuegchat.app.core.AppLog.e("BaseActivity.dispatchTouchEvent", t); }
            catch (Throwable ignored) {}
            return true;
        }
    }


    @Override protected void onDestroy() {
        RefreshBus.unregister(this);
        try { com.yuegchat.app.yec.YecStore.get().unsubscribe(this); } catch (Throwable ignored) {}
        try { com.yuegchat.app.yec.YecDispatcher.get().cancel(
                "yec-refresh|" + getClass().getSimpleName()); } catch (Throwable ignored) {}
        yecTopics.clear();
        // 1.0.33：MVC/MVP/MVVM 组件统一解绑，页面无需各自处理生命周期
        try { com.yuegchat.app.arch.ArchRegistry.get().unbind(this); } catch (Throwable ignored) {}
        // 1.0.25：下拉菜单是 PopupWindow，页面销毁时必须主动收掉，避免窗口泄漏
        try { com.yuegchat.app.ui.QuickMenuDialog.dismiss(this); } catch (Throwable ignored) {}
        // 1.0.27：由全局外观引擎统一收尾（animator / 监听 / 菜单）
        try { com.yuegchat.app.core.UiEngine.detach(this); } catch (Throwable ignored) {}
        super.onDestroy();
    }

    /** 统一系统返回：二级页回主页而不是退桌面。子类有特殊逻辑可覆盖 */
    @Override public void onBackPressed() { UiKit.back(this); }

    /** 数据层变更后由 RefreshBus 回调，子类覆写做局部刷新（不再整页重建） */
    @Override public void onRefresh(int type) {}

    /** 生命周期守卫：页面已结束/销毁时不再做 UI 操作 */
    protected boolean alive() {
        if (isFinishing()) return false;
        return !(android.os.Build.VERSION.SDK_INT >= 17 && isDestroyed());
    }

    /**
     * 1.0.42：把 1.0.40 引入的 YecBus.Host 契约真正落地到全部 44 个页面。
     * 旧版只有 Activity 走 instanceof Activity 分支，Fragment/ViewModel 等宿主
     * 靠反射探测销毁标记；基类统一实现后，总线派发前直接问宿主是否存活，
     * 销毁页的订阅会在下一次 dispatch 时自动摘除，杜绝野对象回调。
     */
    @Override public boolean yecAlive() {
        try { return alive(); } catch (Throwable ignored) { return false; }
    }

    /** 统一异常兜底：单个刷新/加载失败不影响整页 */
    protected void safe(String tag, Runnable r) {
        try { if (r != null) r.run(); }
        catch (Throwable t) {
            AppLog.e("BaseActivity." + tag, t);
            try { UiKit.toast(this, tag + " 加载异常，已跳过"); } catch (Throwable ignored) {}
        }
    }

    protected void navigate(Class<?> cls) { Router.go(this, cls); }

    protected void navigate(String route) { Router.go(this, route); }

    protected void toast(String s) { UiKit.toast(this, s); }
}
