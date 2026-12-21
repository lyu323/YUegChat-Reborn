package com.yuegchat.app.core;

import android.app.Activity;
import android.view.View;
import android.widget.EditText;

import com.yuegchat.app.ui.UiKit;

import java.util.WeakHashMap;

/**
 * 全局静态外观引擎（1.0.41 重写）。
 *
 * 1.0.41 起按用户要求「把有关动态主题效果全部删除，包括所有玻璃主题」：
 *   · 删除 GlassKit（FROST/LIQUID/DYNAMIC/AURORA 五种磨砂叠层、FrostDrawable 逐帧 Shader）
 *   · 删除 GlassClock（15fps 统一动画时钟、触摸冻结停表）
 *   · 删除 UiEngine 的 OnGlobalLayout 全树扫描、结构指纹、玻璃遍历与叠加
 *   · 删除开屏 3D 场景里的液态光斑 / 旋转光环
 * 现在只保留「静态外观」：强调色、字号档位、圆角、图标标准化，
 * 全部是显式一次性的纯函数式应用，没有任何动画、叠层、逐帧 invalidate、布局监听。
 *
 * 聊天页「渐变消失」「背后页面文字透出来」的真因就是根 View 被叠了一层半透明
 * 磨砂 FrostDrawable，且 fadeCopy 会把原底色 alpha 改低；删除叠层后彻底消失。
 */
public final class UiEngine {

    private static final WeakHashMap<Activity, Boolean> ATTACHED = new WeakHashMap<Activity, Boolean>();
    private static final WeakHashMap<Activity, Runnable> PENDING = new WeakHashMap<Activity, Runnable>();

    private UiEngine() {}

    /** 页面创建后一次性应用静态外观，不注册任何视图树监听 */
    public static void attach(final Activity a) {
        if (a == null || a.getWindow() == null) return;
        synchronized (ATTACHED) {
            if (ATTACHED.containsKey(a)) return;
            ATTACHED.put(a, Boolean.TRUE);
        }
        final View root = a.getWindow().getDecorView();
        root.post(new Runnable() { @Override public void run() {
            try { apply(a, root); } catch (Throwable t) { AppLog.e("UiEngine.first", t); }
        }});
    }

    /** 主题/字号/圆角切换后显式重扫一次（合批到下一帧，同一帧只跑一次） */
    public static void repaint(final Activity a) {
        if (a == null || a.getWindow() == null) return;
        final View root = a.getWindow().getDecorView();
        synchronized (PENDING) {
            if (PENDING.containsKey(a)) return;
            Runnable r = new Runnable() { @Override public void run() {
                try {
                    synchronized (PENDING) { PENDING.remove(a); }
                    if (a.isFinishing() || a.isDestroyed()) return;
                    apply(a, root);
                } catch (Throwable t) { AppLog.e("UiEngine.repaint", t); }
            }};
            PENDING.put(a, r);
            root.post(r);
        }
    }

    /** 静态外观唯一入口：字号档位 + 图标标准化，无任何绘制/动画/叠层副作用 */
    private static void apply(Activity a, View root) {
        // 1.0.40 打字保护延续：输入框持有焦点时不做文本类重活
        if (inputActive(root)) return;
        try { UiKit.applyTextScale(a, root); } catch (Throwable t) { AppLog.e("UiEngine.textScale", t); }
        try { IconStamp.apply(a); } catch (Throwable t) { AppLog.e("UiEngine.iconStamp", t); }
    }

    /** 当前是否有输入框持有焦点（IME 正在输入） */
    private static boolean inputActive(View root) {
        try { return root.findFocus() instanceof EditText; }
        catch (Throwable ignored) { return false; }
    }

    /** 静态外观无时钟、无动画，前后台切换不需要停表/恢复 */
    public static void resume(Activity a) {}
    public static void pause(Activity a) {}

    public static void detach(Activity a) {
        if (a == null) return;
        synchronized (ATTACHED) { ATTACHED.remove(a); }
        synchronized (PENDING) {
            Runnable r = PENDING.remove(a);
            if (r != null && a.getWindow() != null)
                try { a.getWindow().getDecorView().removeCallbacks(r); } catch (Throwable ignored) {}
        }
        try { com.yuegchat.app.ui.QuickMenuDialog.dismiss(a); } catch (Throwable ignored) {}
    }

    public static String status(Activity a) {
        return "静态主题 · 玻璃/动态效果已移除 · 视图树监听 0 页 · 状态外观一次性应用";
    }

    private static int attachedCount() {
        synchronized (ATTACHED) { return ATTACHED.size(); }
    }
}
