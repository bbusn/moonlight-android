package com.limelight;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import com.limelight.ui.FloatingMenu;
import com.limelight.ui.TouchMode;
import com.limelight.utils.UiHelper;

/** Debug-only test fixture. Never packaged in a release or exported to other applications. */
public final class FloatingMenuPreview extends Activity implements FloatingMenu.Listener {
    public FloatingMenu menu;
    public int streamTouches;
    public int taskRequests;
    public int transitions;
    public int disconnects, quits, downloads;
    public boolean keyboard;
    public com.limelight.ui.StreamQuality quality=new com.limelight.ui.StreamQuality(1280,720,60,10000);
    public boolean cursor = true;
    public TouchMode mode = TouchMode.DIRECT;

    @Override
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        UiHelper.setLocale(this);
        String locale = getIntent().getStringExtra("locale");
        if (locale != null) {
            android.content.res.Configuration config = new android.content.res.Configuration(getResources().getConfiguration());
            config.setLocale(java.util.Locale.forLanguageTag(locale));
            getResources().updateConfiguration(config, getResources().getDisplayMetrics());
        }
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF101010);
        View stream = new View(this);
        stream.setOnTouchListener((view, event) -> { streamTouches++; return true; });
        root.addView(stream, new FrameLayout.LayoutParams(-1, -1));
        menu = new FloatingMenu(this, null);
        menu.setListener(this);
        menu.setSessionOptions(quality,true,true,120);
        menu.update(true, true, cursor, mode);
        root.addView(menu, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
    }

    public void onMenuChanged(boolean open) { transitions++; }
    public void onTaskManager() { taskRequests++; }
    public void onDisconnect() { disconnects++; }
    public void onCloseSession() { quits++; }
    public void onDownloadFile() { downloads++; }
    public void onKeyboardChanged(boolean visible) {keyboard=visible;menu.setKeyboardVisible(visible, 0);}
    public void onQualityChanged(com.limelight.ui.StreamQuality selected) {quality=selected;menu.setSessionOptions(selected,true,true,120);}
    public void onCursorChanged(boolean visible) {
        cursor = visible;
        menu.update(true, true, cursor, mode);
    }
    public void onTouchChanged(TouchMode selected) {
        mode = selected;
        menu.update(true, true, cursor, mode);
    }
}
