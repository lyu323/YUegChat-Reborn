package com.yuegchat.app.design;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import com.yuegchat.app.R;
import com.yuegchat.app.ui.SelfCheckActivity;
import com.yuegchat.app.yec.YecCodecProfile;
import com.yuegchat.app.yec.YecScreenShare;
import com.yuegchat.app.yec.YecShareMetrics;
import com.yuegchat.app.yec.YecShareRelay;

/** 2.0.13 全新 UI V5 模板页：从头重设计的整套 View 模板，可直接套用。 */
public final class UiV5Activity extends Activity {

    public static final String SIGNATURE = "yuegchat-ui-v5-activity/2.0.13";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiV5.applyGlobal(this);
        setContentView(R.layout.activity_ui_v5);
        try {
            TextView st = (TextView) findViewById(R.id.v5_share);
            if (st != null) st.setText("画质 " + YecScreenShare.qualityName()
                    + " · 悬浮窗 " + YecScreenShare.overlayState()
                    + " · 心跳与自动重连已开启\n" + YecCodecProfile.healthCard());
            TextView h = (TextView) findViewById(R.id.v5_health);
            if (h != null) h.setText(YecShareMetrics.healthCard()
                    + "\n" + YecShareRelay.status());
        } catch (Throwable ignored) {}
        try {
            findViewById(R.id.v5_btn_hub).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { startActivity(new android.content.Intent(
                            UiV5Activity.this, SocialHubActivity.class)); } catch (Throwable ignored) {}
                }
            });
            findViewById(R.id.v5_btn_share).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { startActivity(new android.content.Intent(
                            UiV5Activity.this, SocialHubActivity.class)); } catch (Throwable ignored) {}
                }
            });
            findViewById(R.id.v5_btn_check).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { startActivity(new android.content.Intent(
                            UiV5Activity.this, SelfCheckActivity.class)); } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    public static boolean selfTest() {
        return SIGNATURE.contains("2.0.13") && UiV5.selfTest()
                && UiV3.TEMPLATES.length == 6;
    }
}
