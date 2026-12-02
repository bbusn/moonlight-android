package com.limelight;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Switch;
import android.widget.TextView;
import com.limelight.ui.FloatingMenu;
import com.limelight.ui.TouchMode;
import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Map;

/** Real Android input dispatch and rendering, without a remote streaming fixture. */
public class FloatingMenuInstrumentation extends Instrumentation {
    private Bundle arguments;
    private FloatingMenuPreview activity;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        this.arguments = arguments;
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        SharedPreferences prefs = getTargetContext().getSharedPreferences("FloatingMenu", 0);
        Map<String, ?> saved = prefs.getAll();
        int resultCode = Activity.RESULT_OK;
        try {
            Intent intent = new Intent(getTargetContext(), FloatingMenuPreview.class);
            intent.putExtra("locale", arguments.getString("locale"));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity = (FloatingMenuPreview) startActivitySync(intent);
            waitForIdleSync();
            exercise();
            result.putString("stream", "PASS: drag/tap/hold separation, quick keyboard toggle, persistence, input isolation, cursor toggle, six touch modes, task action, unsupported cursor, translations, real rendering.\n");
        } catch (Throwable error) {
            StringWriter trace = new StringWriter();
            error.printStackTrace(new PrintWriter(trace));
            result.putString("stream", trace.toString());
            resultCode = Activity.RESULT_CANCELED;
        } finally {
            if (activity != null) {
                runOnMainSync(() -> activity.finish());
            }
            SharedPreferences.Editor editor = prefs.edit().clear();
            for (Map.Entry<String, ?> entry : saved.entrySet()) {
                if (entry.getValue() instanceof Float) {
                    editor.putFloat(entry.getKey(), (Float) entry.getValue());
                } else if (entry.getValue() instanceof String) {
                    editor.putString(entry.getKey(), (String) entry.getValue());
                }
            }
            editor.commit();
        }
        finish(resultCode, result);
    }

    private void exercise() throws Exception {
        check(!com.limelight.nvstream.http.NvHTTP.hasTaskManagerShortcut("<root status_code=\"200\"/>"),
                "Legacy hosts retain the Windows shortcut");
        check(com.limelight.nvstream.http.NvHTTP.hasTaskManagerShortcut(
                "<root status_code=\"200\"><TaskManagerShortcut>1</TaskManagerShortcut></root>"),
                "Apollo capability enables the native shortcut");
        View bubble = activity.findViewById(R.id.floatingMenuButton);
        int[] position = new int[2];
        runOnMainSync(() -> bubble.getLocationOnScreen(position));
        float x = position[0] + bubble.getWidth() / 2f;
        float y = position[1] + bubble.getHeight() / 2f;
        gesture(x, y, x + activity.menu.getWidth() / 3f, y + 60);
        check(!activity.menu.isOpen(), "A drag must not open the menu");
        check(activity.streamTouches == 0, "Dragging never reaches the stream");
        SharedPreferences prefs = getTargetContext().getSharedPreferences("FloatingMenu", 0);
        String orientation = activity.menu.getHeight() > activity.menu.getWidth() ? "portrait_" : "landscape_";
        check(prefs.contains(orientation + "x") && prefs.contains(orientation + "y"), "Position is saved per orientation");
        float savedX = bubble.getX();
        float savedY = bubble.getY();
        runOnMainSync(() -> {
            ViewGroup parent = (ViewGroup) activity.menu.getParent();
            parent.removeView(activity.menu);
            activity.menu = new FloatingMenu(activity, null);
            activity.menu.setListener(activity);
            activity.menu.setSessionOptions(activity.quality,true,true,120);
            activity.menu.update(true, true, activity.cursor, activity.mode);
            parent.addView(activity.menu, new ViewGroup.LayoutParams(-1, -1));
        });
        awaitLayout(activity.menu);
        View restoredBubble = activity.findViewById(R.id.floatingMenuButton);
        check(Math.abs(restoredBubble.getX() - savedX) < 2 && Math.abs(restoredBubble.getY() - savedY) < 2,
                "Recreating the menu restores its saved position: " + savedX + "," + savedY +
                        " -> " + restoredBubble.getX() + "," + restoredBubble.getY());
        runOnMainSync(() -> restoredBubble.getLocationOnScreen(position));
        gesture(position[0] + restoredBubble.getWidth() / 2f, position[1] + restoredBubble.getHeight() / 2f,
                position[0] + restoredBubble.getWidth() / 2f, position[1] + restoredBubble.getHeight() / 2f);
        check(activity.menu.isOpen(), "A tap opens the menu");
        SystemClock.sleep(350);
        screenshot("floating-menu");
        check(((TextView)activity.findViewById(R.id.floatingTouch)).getText().toString().equals(activity.getString(R.string.floating_menu_touch)),"Touch mode remains inside its submenu");
        check(activity.findViewById(R.id.floatingDisconnect).isShown() && activity.findViewById(R.id.floatingCloseSession).isShown(),"Both session actions are visible");
        int[] footer=new int[2];runOnMainSync(() -> activity.findViewById(R.id.floatingCloseSession).getLocationOnScreen(footer));
        check(footer[1]+activity.findViewById(R.id.floatingCloseSession).getHeight()<=activity.menu.getHeight(),"Footer fits the available height");
        runOnMainSync(() -> activity.findViewById(R.id.floatingBitrate).performClick());
        runOnMainSync(() -> ((android.widget.SeekBar)activity.findViewById(R.id.floatingBitrateSlider)).setProgress(19));
        runOnMainSync(() -> activity.findViewById(R.id.floatingApplyQuality).performClick());
        check(activity.quality.bitrate==20000,"Bitrate apply callback");
        runOnMainSync(() -> activity.findViewById(R.id.floatingResolution).performClick());
        runOnMainSync(() -> findText(activity.menu,"1920×1080").performClick());
        check(activity.quality.width==1920 && activity.quality.height==1080,"Resolution callback");
        runOnMainSync(() -> activity.findViewById(R.id.floatingFps).performClick());
        runOnMainSync(() -> findText(activity.menu,activity.getString(R.string.floating_fps_value,120)).performClick());
        check(activity.quality.fps==120,"Frame rate callback");
        runOnMainSync(() -> ((Switch)activity.findViewById(R.id.floatingKeyboard)).performClick());
        check(activity.keyboard && !activity.menu.isOpen(),"Virtual keyboard closes menu and dispatches");
        runOnMainSync(() -> activity.menu.show());
        runOnMainSync(() -> activity.findViewById(R.id.floatingDownload).performClick());
        check(activity.downloads==1 && !activity.menu.isOpen(),"Download closes menu and dispatches once");
        runOnMainSync(() -> activity.menu.show());
        runOnMainSync(() -> activity.findViewById(R.id.floatingDisconnect).performClick());
        runOnMainSync(() -> activity.findViewById(R.id.floatingCloseSession).performClick());
        check(activity.disconnects==1 && activity.quits==1,"Session actions have distinct callbacks");
        runOnMainSync(() -> ((Switch) activity.findViewById(R.id.floatingCursor)).performClick());
        check(!activity.cursor, "Cursor toggle reaches the session callback");
        for (TouchMode mode : TouchMode.values()) {
            runOnMainSync(() -> activity.findViewById(R.id.floatingTouch).performClick());
            if (mode == TouchMode.MULTI_TOUCH) {
                screenshot("floating-touch-modes");
            }
            runOnMainSync(() -> findText(activity.menu, activity.getString(FloatingMenu.modeLabel(mode))).performClick());
            check(activity.mode == mode, "Touch mode callback: " + mode);
        }
        runOnMainSync(() -> findText(activity.menu, activity.getString(R.string.floating_menu_task_manager)).performClick());
        check(activity.taskRequests == 1 && !activity.menu.isOpen(), "Task action closes menu and dispatches once");
        runOnMainSync(() -> {
            activity.menu.update(true, false, true, TouchMode.DIRECT);
            activity.menu.show();
        });
        check(!activity.findViewById(R.id.floatingCursor).isEnabled(), "Unsupported cursor is disabled");
        runOnMainSync(() -> activity.menu.close());
        exerciseQuickActions(restoredBubble);
        check(activity.streamTouches == 0, "Menu interactions never reach the stream");
    }

    private void exerciseQuickActions(View bubble) throws Exception {
        int[] location = new int[2];
        runOnMainSync(() -> {
            activity.menu.setFileUploadSupported(true);
            activity.menu.setMicrophone(true, false, R.string.microphone_off);
            bubble.getLocationOnScreen(location);
        });
        float x = location[0] + bubble.getWidth() / 2f;
        float y = location[1] + bubble.getHeight() / 2f;
        hold(x, y);
        check(activity.menu.isOpen() && bubble.isShown(), "Hold opens the shortcuts and leaves the anchor visible");
        for (int label : new int[] {R.string.floating_copy, R.string.floating_paste,
                R.string.floating_microphone_enable, R.string.floating_download, R.string.floating_upload}) {
            check(quickAction(label).isEnabled(), "Expected a shortcut for " + activity.getString(label));
        }
        View hideKeyboard = quickAction(R.string.floating_keyboard_hide);
        check(hideKeyboard.isSelected(), "The shortcut reflects the shown keyboard");
        screenshot("floating-quick-actions");
        runOnMainSync(hideKeyboard::performClick);
        check(!activity.keyboard && !activity.menu.isOpen(), "Keyboard shortcut hides the keyboard and closes the shortcuts");
        hold(x, y);
        View showKeyboard = quickAction(R.string.floating_keyboard_show);
        runOnMainSync(showKeyboard::performClick);
        check(activity.keyboard && !activity.menu.isOpen(), "Keyboard shortcut shows the keyboard again");
    }

    private View quickAction(int label) {
        ArrayList<View> views = new ArrayList<>();
        runOnMainSync(() -> activity.menu.findViewsWithText(views, activity.getString(label),
                View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION));
        for (View view : views) {
            if (view.isShown()) return view;
        }
        throw new AssertionError("Missing shortcut for " + activity.getString(label));
    }

    private void hold(float x, float y) {
        long down = SystemClock.uptimeMillis();
        sendPointerSync(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0));
        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 100);
        sendPointerSync(MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0));
        waitForIdleSync();
    }

    private void gesture(float x, float y, float endX, float endY) {
        long down = SystemClock.uptimeMillis();
        sendPointerSync(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0));
        sendPointerSync(MotionEvent.obtain(down, down + 20, MotionEvent.ACTION_MOVE, endX, endY, 0));
        sendPointerSync(MotionEvent.obtain(down, down + 40, MotionEvent.ACTION_UP, endX, endY, 0));
        waitForIdleSync();
    }

    private void awaitLayout(View view) throws Exception {
        java.util.concurrent.CountDownLatch layout = new java.util.concurrent.CountDownLatch(1);
        runOnMainSync(() -> {
            if (view.getWidth() > 0 && view.getHeight() > 0 && !view.isLayoutRequested()) {
                layout.countDown();
                return;
            }
            view.getViewTreeObserver().addOnGlobalLayoutListener(
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    public void onGlobalLayout() {
                        if (view.getWidth() > 0 && view.getHeight() > 0) {
                            view.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                            layout.countDown();
                        }
                    }
                });
        });
        check(layout.await(5, java.util.concurrent.TimeUnit.SECONDS), "Menu layout completes");
        waitForIdleSync();
    }

    private View findText(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findText(group.getChildAt(i), text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void screenshot(String name) throws Exception {
        waitForIdleSync();
        Bitmap bitmap = getUiAutomation(android.app.UiAutomation.FLAG_DONT_USE_ACCESSIBILITY).takeScreenshot();
        File directory = new File(getTargetContext().getFilesDir(),"verification");
        directory.mkdirs();
        try (FileOutputStream output = new FileOutputStream(new File(directory,
                name + "-" + arguments.getString("size", "device") + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output);
        }
        bitmap.recycle();
    }

    private void check(boolean passed, String message) {
        if (!passed) {
            throw new AssertionError(message);
        }
    }
}
