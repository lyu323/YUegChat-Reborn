package com.yuegchat.app.arch;

import android.content.Context;
import android.content.SharedPreferences;

import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.data.DataHub;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.utils.ProfileStore;
import com.yuegchat.app.utils.SessionManager;

/**
 * 三架构共享的唯一数据源（1.0.33）。
 * MVC 的 Model、MVP 的 Presenter、MVVM 的 ViewModel 都只经由它读写数据，
 * 不各自直连 SharedPreferences / SQLite，杜绝「三套口径、数据不同步」。
 */
public final class ArchRepository {

    private static final ArchRepository I = new ArchRepository();
    public static ArchRepository get() { return I; }

    private ArchRepository() {}

    public SharedPreferences prefs(Context c) { return UiKit.prefs(c); }

    public String account(Context c) {
        try { return SessionManager.getInstance(c).getAccountId(); }
        catch (Throwable t) { return ""; }
    }

    public ProfileStore.Profile profile(Context c, String account) {
        try { return ProfileStore.get(c, account); }
        catch (Throwable t) { return new ProfileStore.Profile(); }
    }

    public String displayName(Context c, String account) {
        try { return ProfileStore.displayName(c, account); }
        catch (Throwable t) { return account == null ? "" : account; }
    }

    /** 统一偏好写入口：写完广播一次，三种模式的观察者都能同步 */
    public void putInt(Context c, String key, int v) {
        try { UiKit.prefs(c).edit().putInt(key, v).apply(); } catch (Throwable ignored) {}
        ArchBus.get().emit("pref:" + key);
        try { com.yuegchat.app.yec.YecArch.get().emit("pref:" + key); } catch (Throwable ignored) {}
        try { com.yuegchat.app.yec.YecStore.get().commit(
                com.yuegchat.app.yec.YecStore.APPEARANCE); } catch (Throwable ignored) {}
    }

    public void putBoolean(Context c, String key, boolean v) {
        try { UiKit.prefs(c).edit().putBoolean(key, v).apply(); } catch (Throwable ignored) {}
        ArchBus.get().emit("pref:" + key);
        try { com.yuegchat.app.yec.YecArch.get().emit("pref:" + key); } catch (Throwable ignored) {}
        try { com.yuegchat.app.yec.YecStore.get().commit(
                com.yuegchat.app.yec.YecStore.APPEARANCE); } catch (Throwable ignored) {}
    }

    public int getInt(Context c, String key, int def) {
        try { return UiKit.prefs(c).getInt(key, def); } catch (Throwable t) { return def; }
    }

    public boolean getBoolean(Context c, String key, boolean def) {
        try { return UiKit.prefs(c).getBoolean(key, def); } catch (Throwable t) { return def; }
    }

    /** 数据层变更 → 通知既有 RefreshBus（老页面不动也能收到） */
    public void notifyData(int type) {
        // 1.0.36：数据变更同时推进 IM / 架构 YEC 版本号
        try { RefreshBus.emit(type); } catch (Throwable ignored) {}
        try { com.yuegchat.app.yec.YecIm.get().presence(
                com.yuegchat.app.yec.YecIm.IM_CONVERSATION); } catch (Throwable ignored) {}
    }

    public DataHub hub(Context c) {
        try { return DataHub.get(c); } catch (Throwable t) { return null; }
    }
}
