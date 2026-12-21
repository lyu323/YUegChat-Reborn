package com.yuegchat.app.design;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import com.yuegchat.app.R;
import com.yuegchat.app.ui.SelfCheckActivity;
import com.yuegchat.app.yec.YecScreenShare;
import com.yuegchat.app.yec.YecStreamHealth;

/**
 * 2.0.12 · 「现成 UI 模板直接套用」验收页。
 * 布局 activity_ui_template.xml 直接套用 material-components-android Catalog 的
 * View 模板形态（工程已依赖 material:1.11.0、主题为 MaterialComponents）：
 * MaterialToolbar + MaterialCardView(8dp/描边) + MaterialButton(8dp) +
 * BottomNavigationView，配 V4 语义色资源。
 * 无需引入新的第三方依赖，也不需要 Compose/Kotlin，编译即生效。
 */
public final class UiTemplateActivity extends Activity {

    public static final String SIGNATURE = "yuegchat-ui-template/2.0.12";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiV3.applyGlobal(this);
        setContentView(R.layout.activity_ui_template);
        try {
            TextView st = (TextView) findViewById(R.id.tpl_share_status);
            if (st != null) st.setText("画质 " + YecScreenShare.qualityName()
                    + " · 悬浮窗 " + YecScreenShare.overlayState()
                    + "\n" + YecStreamHealth.healthCard());
        } catch (Throwable ignored) {}
        try {
            findViewById(R.id.tpl_btn_hub).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { startActivity(new android.content.Intent(
                            UiTemplateActivity.this, SocialHubActivity.class)); }
                    catch (Throwable ignored) {}
                }
            });
            findViewById(R.id.tpl_btn_check).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { startActivity(new android.content.Intent(
                            UiTemplateActivity.this, SelfCheckActivity.class)); }
                    catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.12") && UiV3.TEMPLATES.length == 6
                && UiV3.selfTest();
    }
}
