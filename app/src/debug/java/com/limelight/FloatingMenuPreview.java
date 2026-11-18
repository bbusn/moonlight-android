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
    public int disconnectRequests;
    public int closeRequests;
    public int transitions;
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
        menu.update(true, true, cursor, mode);
        root.addView(menu, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
    }

    public void onMenuChanged(boolean open) { transitions++; }
    public void onTaskManager() { taskRequests++; }
    public void onDisconnect() { disconnectRequests++; }
    public void onCloseSession() { closeRequests++; }
    public void onCursorChanged(boolean visible) {
        cursor = visible;
        menu.update(true, true, cursor, mode);
    }
    public void onTouchChanged(TouchMode selected) {
        mode = selected;
        menu.update(true, true, cursor, mode);
    }
}
