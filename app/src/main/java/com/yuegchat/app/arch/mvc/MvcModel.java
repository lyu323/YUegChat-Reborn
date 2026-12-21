package com.yuegchat.app.arch.mvc;

/** MVC 的 Model：只持有状态与变更通知，不含 Android View 引用 */
public class MvcModel {
    public interface Listener { void onModelChanged(MvcModel m); }
    private Listener l;
    public String account = "", name = "", signature = "", avatar = "";
    public void setListener(Listener x) { l = x; }
    public void notifyChanged() { if (l != null) try { l.onModelChanged(this); } catch (Throwable ignored) {} }
    public String fingerprint() { return account + "|" + name + "|" + signature + "|" + avatar; }
}
