package com.yuegchat.app.arch.mvvm;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * 轻量生命周期感知可观察数据（1.0.33 自研 LiveData 等价物）。
 * 不引入 AndroidX ViewModel/LiveData 依赖，保持工程零第三方 UI 库；
 * 观察者按 Activity 弱引用分组，页面销毁自动失效，setValue 只在值变化时分发。
 */
public final class LiveState<T> {

    public interface Observer<T> { void onChanged(T value); }

    private static final class Entry<T> {
        final WeakReference<Activity> host;
        final Observer<T> observer;
        Entry(Activity a, Observer<T> o) { host = new WeakReference<Activity>(a); observer = o; }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Entry<T>> entries = new ArrayList<Entry<T>>();
    private T value;

    public LiveState(T initial) { value = initial; }

    public T value() { return value; }

    public void observe(Activity a, Observer<T> o) {
        if (a == null || o == null) return;
        synchronized (entries) {
            java.util.Iterator<Entry<T>> it = entries.iterator();
            while (it.hasNext()) { Entry<T> e = it.next(); if (e.host.get() == null) it.remove(); }
            entries.add(new Entry<T>(a, o));
        }
        final T v = value;
        try { o.onChanged(v); } catch (Throwable ignored) {}
    }

    public void setValue(final T v) {
        if (v == value || (v != null && v.equals(value))) return;
        value = v;
        dispatch();
    }

    public void postValue(final T v) {
        main.post(new Runnable() { @Override public void run() { setValue(v); } });
    }

    private void dispatch() {
        final List<Entry<T>> copy = new ArrayList<Entry<T>>();
        synchronized (entries) { copy.addAll(entries); }
        final T v = value;
        main.post(new Runnable() {
            @Override public void run() {
                for (Entry<T> e : copy) {
                    Activity a = e.host.get();
                    if (a == null || a.isFinishing() || a.isDestroyed()) continue;
                    try { e.observer.onChanged(v); } catch (Throwable ignored) {}
                }
            }
        });
    }
}
