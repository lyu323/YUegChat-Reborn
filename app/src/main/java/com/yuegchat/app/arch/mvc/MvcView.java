package com.yuegchat.app.arch.mvc;

/** MVC 的 View：被动渲染，Controller 让它重画 */
public interface MvcView {
    void render(MvcModel model);
}
