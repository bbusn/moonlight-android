package com.limelight.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.PointF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.provider.Settings;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.SeekBar;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import java.util.function.Consumer;

import com.limelight.R;

/** In-activity controls: no Android overlay permission, and no touch reaches the stream below. */
public final class FloatingMenu extends FrameLayout {
    public interface Listener {
        void onMenuChanged(boolean open);
        void onTaskManager();
        void onCursorChanged(boolean visible);
        void onTouchChanged(TouchMode mode);
        default void onDisconnect() {}
        default void onCloseSession() {}
        default void onKeyboardChanged(boolean visible) {}
        default void onCopy() {}
        default void onPaste() {}
        default void onQualityChanged(StreamQuality quality) {}
        default void onDownloadFile() {}
        default void onMicrophoneChanged(boolean enabled) {}
        default void onMicrophoneRetry() {}
        default void onControlClickChanged(boolean enabled) {}
        default void onSendFile() {}
    }

    private final SharedPreferences preferences;
    private final ImageButton bubble;
    private final View scrim;
    private final LinearLayout sheet;
    private final ScrollView scroll;
    private final LinearLayout sessionActions;
    private final LinearLayout content;
    private final ImageButton quickCopy, quickPaste, quickMicrophone, quickDownload, quickUpload, quickKeyboard;
    private final ImageButton[] quickActions;
    private final Runnable openOnHold;
    private Listener listener;
    private StreamQuality quality = new StreamQuality(1280, 720, 60, 10000);
    private boolean keyboardVisible, fileDownloadSupported, runtimeBitrateSupported;
    private boolean clipboardCopySupported=true;
    private Switch keyboardSwitch;
    private boolean controlClick = true;
    private Switch controlClickSwitch;
    private boolean fileUploadSupported;
    private int maxFps = 60;
    private boolean open;
    private boolean quickOpen;
    private boolean available;
    private boolean cursorSupported;
    private boolean cursorVisible = true;
    private boolean microphoneSupported;
    private boolean microphoneEnabled;
    private int microphoneStatus = R.string.microphone_off;
    private Switch microphoneSwitch;
    private TextView microphoneHint;
    private Button microphoneRetry;
    private TouchMode touchMode = TouchMode.TRACKPAD;
    private boolean dragging;
    private boolean touched;
    private boolean longPressed;
    private float downX, downY, originX, originY;
    private int placedWidth, placedHeight;
    private int leftInset, topInset, rightInset, bottomInset;
    private int keyboardOverlap;

    public FloatingMenu(Context context, AttributeSet attrs) {
        super(context, attrs);
        preferences = context.getSharedPreferences("FloatingMenu", Context.MODE_PRIVATE);
        setElevation(dp(16));

        scrim = new View(context);
        scrim.setBackgroundColor(0x66000000);
        scrim.setOnClickListener(view -> close());
        addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setElevation(dp(8));
        sheet.setBackground(background(dp(4)));
        sheet.setPadding(dp(16), dp(12), dp(16), dp(16));
        sheet.setClickable(true);
        LayoutParams sheetParams = new LayoutParams(dp(360), LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        sheetParams.setMargins(dp(16), dp(16), dp(16), dp(16));
        addView(sheet, sheetParams);
        scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        sessionActions = new LinearLayout(context);
        sessionActions.setOrientation(LinearLayout.VERTICAL);
        sessionActions.setVisibility(GONE);
        sheet.addView(sessionActions, new LinearLayout.LayoutParams(-1, -2));

        quickCopy = quickAction(R.string.floating_copy, R.drawable.ic_floating_copy, Listener::onCopy);
        quickPaste = quickAction(R.string.floating_paste, R.drawable.ic_floating_paste, Listener::onPaste);
        quickMicrophone = quickAction(R.string.microphone_title, R.drawable.ic_floating_microphone,
                action -> action.onMicrophoneChanged(!microphoneEnabled));
        quickDownload = quickAction(R.string.floating_download, R.drawable.ic_floating_download, Listener::onDownloadFile);
        quickUpload = quickAction(R.string.floating_upload, R.drawable.ic_floating_upload, Listener::onSendFile);
        quickKeyboard = quickAction(R.string.floating_keyboard_show, R.drawable.ic_floating_keyboard,
                action -> action.onKeyboardChanged(!keyboardVisible));
        quickActions = new ImageButton[] {quickCopy, quickPaste, quickMicrophone, quickDownload, quickUpload, quickKeyboard};

        bubble = new ImageButton(context);
        bubble.setId(R.id.floatingMenuButton);
        bubble.setImageResource(R.drawable.ic_floating_menu);
        bubble.setBackground(background(dp(28)));
        bubble.setColorFilter(color(android.R.attr.textColorPrimary));
        bubble.setPadding(dp(14), dp(14), dp(14), dp(14));
        bubble.setAlpha(0.65f);
        bubble.setElevation(dp(10));
        bubble.setContentDescription(context.getString(R.string.floating_menu_open));
        bubble.setOnClickListener(view -> {
            if (isOpen()) {
                close();
            } else {
                show();
            }
        });
        bubble.setOnLongClickListener(view -> showQuickActions());
        openOnHold = () -> longPressed = bubble.performLongClick();
        bubble.setOnTouchListener(this::moveBubble);
        addView(bubble, new LayoutParams(dp(52), dp(52)));
        scrim.setVisibility(GONE);
        sheet.setVisibility(GONE);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void update(boolean available, boolean cursorSupported, boolean cursorVisible, TouchMode mode) {
        this.available = available;
        this.cursorSupported = cursorSupported;
        this.cursorVisible = cursorVisible;
        this.touchMode = mode;
        if (open) {
            buildMenu();
        }
        updateQuickActions();
    }

    public boolean isOpen() {
        return open || quickOpen;
    }

    public void setSessionOptions(StreamQuality quality, boolean runtimeBitrate, boolean downloads, int maxFps) {
        this.quality = quality;
        this.runtimeBitrateSupported = runtimeBitrate;
        this.fileDownloadSupported = downloads;
        this.maxFps = maxFps;
    }

    public void setClipboardCopySupported(boolean supported) { clipboardCopySupported=supported; }

    /** Whether the host accepts files from clients at all. */
    public void setFileUploadSupported(boolean supported) { fileUploadSupported=supported; }

    /** State of the "Ctrl + click = right click" switch. */
    public void setControlClick(boolean enabled) {
        controlClick = enabled;
        if (controlClickSwitch != null) {
            controlClickSwitch.setOnCheckedChangeListener(null);
            controlClickSwitch.setChecked(enabled);
            controlClickSwitch.setOnCheckedChangeListener((button, checked) -> {
                controlClick = checked;
                if (listener != null) listener.onControlClickChanged(checked);
            });
        }
    }

    public void setKeyboardVisible(boolean visible, int overlap) {
        if (keyboardOverlap != overlap) {
            keyboardOverlap = overlap;
            placedWidth = 0;
            updateSheetMargins();
        }
        if (keyboardVisible == visible) return;
        keyboardVisible = visible;
        quickKeyboard.setSelected(visible);
        quickKeyboard.setContentDescription(getContext().getString(visible ?
                R.string.floating_keyboard_hide : R.string.floating_keyboard_show));
        updateKeyboardSwitch();
    }

    private void updateKeyboardSwitch() {
        if (keyboardSwitch != null) {
            keyboardSwitch.setOnCheckedChangeListener(null);
            keyboardSwitch.setChecked(keyboardVisible);
            keyboardSwitch.setOnCheckedChangeListener((button, checked) -> {
                close();
                if (listener != null) listener.onKeyboardChanged(checked);
            });
        }
    }

    public void setMicrophone(boolean supported, boolean enabled, int status) {
        boolean changed = microphoneSupported != supported;
        microphoneSupported = supported;
        microphoneEnabled = enabled;
        microphoneStatus = status;
        quickMicrophone.setSelected(enabled);
        quickMicrophone.setContentDescription(getContext().getString(enabled ?
                R.string.floating_microphone_disable : R.string.floating_microphone_enable));
        updateQuickActions();
        if (changed && open) {
            buildMenu();
        }
        if (microphoneSwitch != null) {
            microphoneSwitch.setOnCheckedChangeListener(null);
            microphoneSwitch.setChecked(enabled);
            microphoneSwitch.setOnCheckedChangeListener((view, checked) -> {
                if (listener != null) {
                    listener.onMicrophoneChanged(checked);
                }
            });
            microphoneHint.setText(enabled ? status : R.string.microphone_off);
            microphoneHint.setVisibility(enabled && status!=R.string.microphone_on && status!=R.string.microphone_off ? VISIBLE : GONE);
            boolean action = enabled && (status == R.string.microphone_permission ||
                    status == R.string.microphone_unavailable || status == R.string.microphone_busy);
            microphoneRetry.setVisibility(action ? VISIBLE : GONE);
            microphoneRetry.setText(status == R.string.microphone_permission ?
                    R.string.microphone_allow : R.string.microphone_retry);
        }
    }

    public void show() {
        if (getVisibility() != VISIBLE || isOpen()) {
            return;
        }
        open = true;
        if (listener != null) {
            listener.onMenuChanged(true);
        }
        buildMenu();
        scrim.setVisibility(VISIBLE);
        sheet.setVisibility(VISIBLE);
        // Keep a saved position from covering an action or the title while the sheet is open.
        bubble.setVisibility(INVISIBLE);
        scroll.scrollTo(0, 0);
        bubble.setContentDescription(getContext().getString(R.string.floating_menu_close));
        boolean animate = Build.VERSION.SDK_INT >= 26 ? ValueAnimator.areAnimatorsEnabled() :
                Settings.Global.getFloat(getContext().getContentResolver(),
                        Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0;
        if (animate) {
            sheet.setAlpha(0f);
            float direction = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -1 : 1;
            sheet.setTranslationX(direction * dp(120));
            sheet.animate().alpha(1f).translationX(0f).setDuration(250)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
        content.getChildAt(0).requestFocus();
    }

    public void close() {
        bubble.removeCallbacks(openOnHold);
        if (!isOpen()) {
            return;
        }
        open = false;
        quickOpen = false;
        for (ImageButton action : quickActions) {
            action.setVisibility(GONE);
        }
        sheet.animate().cancel();
        sheet.setAlpha(1f);
        sheet.setTranslationX(0f);
        sheet.setVisibility(GONE);
        scrim.setVisibility(GONE);
        bubble.setVisibility(VISIBLE);
        bubble.setAlpha(0.65f);
        bubble.setContentDescription(getContext().getString(R.string.floating_menu_open));
        if (listener != null) {
            listener.onMenuChanged(false);
        }
    }

    private ImageButton quickAction(int title, int icon, Consumer<Listener> action) {
        ImageButton button = new ImageButton(getContext());
        button.setImageResource(icon);
        button.setImageTintList(ColorStateList.valueOf(color(android.R.attr.textColorPrimary)));
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(dp(12), dp(12), dp(12), dp(12));
        button.setElevation(dp(8));
        button.setContentDescription(getContext().getString(title));
        if (Build.VERSION.SDK_INT >= 26) {
            button.setTooltipText(getContext().getString(title));
        }
        GradientDrawable selected = background(dp(26));
        selected.setStroke(dp(3), color(android.R.attr.colorAccent));
        StateListDrawable fill = new StateListDrawable();
        fill.addState(new int[] {android.R.attr.state_selected}, selected);
        fill.addState(new int[0], background(dp(26)));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(
                color(android.R.attr.colorControlHighlight)), fill, null));
        button.setOnClickListener(view -> {
            close();
            if (listener != null) {
                action.accept(listener);
            }
        });
        addView(button, new LayoutParams(dp(52), dp(52), Gravity.TOP | Gravity.LEFT));
        button.setVisibility(GONE);
        return button;
    }

    private void updateQuickActions() {
        setQuickEnabled(quickCopy, available && clipboardCopySupported);
        setQuickEnabled(quickPaste, available);
        setQuickEnabled(quickMicrophone, available && microphoneSupported);
        setQuickEnabled(quickDownload, available && fileDownloadSupported);
        setQuickEnabled(quickUpload, available && fileUploadSupported);
        setQuickEnabled(quickKeyboard, available);
    }

    private void setQuickEnabled(ImageButton button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.45f);
    }

    private boolean showQuickActions() {
        if (getVisibility() != VISIBLE || isOpen() || !available) {
            return false;
        }
        if (!placeQuickActions()) {
            show();
            return true;
        }
        quickOpen = true;
        if (listener != null) {
            listener.onMenuChanged(true);
        }
        updateQuickActions();
        scrim.setVisibility(VISIBLE);
        bubble.setAlpha(1f);
        bubble.setContentDescription(getContext().getString(R.string.floating_menu_close));
        for (ImageButton action : quickActions) {
            action.setVisibility(VISIBLE);
        }
        return true;
    }

    private boolean placeQuickActions() {
        int size = dp(52);
        float spacing = size + dp(9);
        float rowHeight = spacing * (float) Math.sqrt(3) / 2;
        float x = bubble.getX();
        float y = bubble.getY();
        int maxX = getWidth() - rightInset - size;
        int maxY = getHeight() - visibleBottomInset() - size;
        // Use the nearest six positions on a hexagonal grid around the anchor.
        // At an edge, the next row supplies the positions that would be off-screen.
        ArrayList<PointF> positions = new ArrayList<>();
        for (int row = -5; row <= 5; row++) {
            float top = y + row * rowHeight;
            if (top < topInset || top > maxY) continue;
            for (int column = -6; column <= 6; column++) {
                if (row == 0 && column == 0) continue;
                float left = x + (column + (row & 1) * 0.5f) * spacing;
                if (left >= leftInset && left <= maxX) {
                    positions.add(new PointF(left, top));
                }
            }
        }
        if (positions.size() < quickActions.length) {
            return false;
        }
        positions.sort(Comparator.comparingDouble(point -> Math.hypot(point.x - x, point.y - y)));
        for (int i = 0; i < quickActions.length; i++) {
            // These children are laid out at the physical top-left.
            quickActions[i].setTranslationX(positions.get(i).x);
            quickActions[i].setTranslationY(positions.get(i).y);
        }
        return true;
    }

    private void buildMenu() {
        content.removeAllViews();
        microphoneSwitch = null;
        keyboardSwitch = null;
        controlClickSwitch = null;
        header(R.string.floating_menu_title, false);

        Switch cursor = new Switch(getContext());
        cursor.setId(R.id.floatingCursor);
        cursor.setText(R.string.floating_menu_cursor);
        cursor.setTextSize(16);
        cursor.setPadding(dp(12), dp(8), dp(12), dp(8));
        cursor.setMinHeight(dp(56));
        cursor.setChecked(cursorVisible);
        cursor.setEnabled(available && cursorSupported);
        setIcon(cursor, R.drawable.ic_floating_cursor);
        cursor.setOnCheckedChangeListener((view, checked) -> {
            if (listener != null) {
                listener.onCursorChanged(checked);
            }
        });
        content.addView(cursor, new LinearLayout.LayoutParams(-1, -2));
        if (!cursorSupported && available) {
            TextView hint = new TextView(getContext());
            hint.setText(R.string.floating_menu_cursor_unavailable);
            hint.setPadding(dp(12), 0, dp(12), dp(8));
            content.addView(hint);
        }

        Button touch = action(R.string.floating_menu_touch);
        touch.setId(R.id.floatingTouch);
        touch.setEnabled(available);
        setIcon(touch, R.drawable.ic_floating_touch);

        touch.setOnClickListener(view -> buildModes());
        keyboardSwitch = new Switch(getContext());
        keyboardSwitch.setId(R.id.floatingKeyboard);
        keyboardSwitch.setText(R.string.floating_keyboard);
        keyboardSwitch.setTextSize(16);
        keyboardSwitch.setMinHeight(dp(56));
        keyboardSwitch.setPadding(dp(12), dp(8), dp(12), dp(8));
        keyboardSwitch.setEnabled(available);
        setIcon(keyboardSwitch, R.drawable.ic_floating_keyboard);
        content.addView(keyboardSwitch, new LinearLayout.LayoutParams(-1, -2));
        updateKeyboardSwitch();
        controlClickSwitch = new Switch(getContext());
        controlClickSwitch.setId(R.id.floatingControlClick);
        controlClickSwitch.setText(R.string.floating_control_click);
        controlClickSwitch.setTextSize(16);
        controlClickSwitch.setMinHeight(dp(56));
        controlClickSwitch.setPadding(dp(12), dp(8), dp(12), dp(8));
        controlClickSwitch.setEnabled(available);
        setIcon(controlClickSwitch, R.drawable.ic_floating_right_click);
        content.addView(controlClickSwitch, new LinearLayout.LayoutParams(-1, -2));
        setControlClick(controlClick);
        Button copy=option(R.string.floating_copy,R.drawable.ic_floating_copy,R.id.floatingCopy);
        copy.setEnabled(available && clipboardCopySupported);
        copy.setOnClickListener(view -> {close();if(listener!=null)listener.onCopy();});
        Button paste=option(R.string.floating_paste,R.drawable.ic_floating_paste,R.id.floatingPaste);
        paste.setOnClickListener(view -> {close();if(listener!=null)listener.onPaste();});
        if (microphoneSupported) {
            divider();
            buildMicrophone();
        }
        divider();
        Button bitrate = option(R.string.floating_bitrate, R.drawable.ic_floating_quality, R.id.floatingBitrate);
        bitrate.setOnClickListener(view -> buildBitrate());
        Button resolution = option(R.string.floating_resolution, R.drawable.ic_floating_resolution, R.id.floatingResolution);
        resolution.setOnClickListener(view -> buildResolutions());
        Button fps = option(R.string.floating_fps, R.drawable.ic_floating_fps, R.id.floatingFps);
        fps.setOnClickListener(view -> buildFrameRates());
        divider();
        Button task = option(R.string.floating_menu_task_manager, R.drawable.ic_floating_task_manager, R.id.floatingTaskManager);
        task.setOnClickListener(view -> { close(); if (listener != null) listener.onTaskManager(); });
        Button download = option(R.string.floating_download, R.drawable.ic_floating_download, R.id.floatingDownload);
        download.setEnabled(available && fileDownloadSupported);
        download.setOnClickListener(view -> { close(); if (listener != null) listener.onDownloadFile(); });
        Button upload = option(R.string.floating_upload, R.drawable.ic_floating_upload, R.id.floatingUpload);
        upload.setEnabled(available && fileUploadSupported);
        upload.setOnClickListener(view -> { close(); if (listener != null) listener.onSendFile(); });
        buildSessionActions();
    }

    private Button option(int title, int icon, int id) {
        Button button=action(title);
        button.setId(id);
        setIcon(button, icon);
        button.setEnabled(available);
        return button;
    }

    private void divider() {
        View line = new View(getContext());
        line.setBackgroundColor(color(android.R.attr.textColorSecondary));
        line.setAlpha(0.18f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(1));
        params.setMargins(dp(12), dp(6), dp(12), dp(6));
        content.addView(line, params);
    }

    private void subMenu(int title) {
        microphoneSwitch=null;
        keyboardSwitch=null;
        controlClickSwitch=null;
        content.removeAllViews();
        sessionActions.setVisibility(GONE);
        header(title, true);
        scroll.scrollTo(0,0);
    }

    private void chooseQuality(StreamQuality next) {
        if (listener != null) listener.onQualityChanged(next);
        buildMenu();
    }

    private void buildBitrate() {
        subMenu(R.string.floating_bitrate);
        TextView value = new TextView(getContext());
        value.setGravity(Gravity.CENTER);
        value.setTextSize(22);
        value.setText(String.format(Locale.getDefault(), "%.1f Mbps", quality.bitrate / 1000f));
        value.setPadding(dp(12),dp(16),dp(12),dp(8));
        content.addView(value);
        SeekBar slider = new SeekBar(getContext());
        slider.setId(R.id.floatingBitrateSlider);
        slider.setMax(499);
        slider.setProgress(Math.max(0, quality.bitrate/1000-1));
        slider.setPadding(dp(12),dp(12),dp(12),dp(12));
        content.addView(slider, new LinearLayout.LayoutParams(-1, dp(56)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar view) {}
            public void onStopTrackingTouch(SeekBar view) {}
            public void onProgressChanged(SeekBar view,int progress,boolean user) {
                value.setText(String.format(Locale.getDefault(), "%d Mbps", progress+1));
            }
        });
        Button apply = action(R.string.floating_apply);
        apply.setId(R.id.floatingApplyQuality);
        apply.setOnClickListener(view -> chooseQuality(new StreamQuality(quality.width,quality.height,quality.fps,(slider.getProgress()+1)*1000)));
        if (!runtimeBitrateSupported) hint(R.string.floating_quality_reconnect);
    }

    private void hint(int text) {
        TextView hint=new TextView(getContext());
        hint.setText(text);
        hint.setTextAppearance(getContext(), android.R.style.TextAppearance_Material_Small);
        hint.setPadding(dp(12),dp(8),dp(12),dp(8));
        content.addView(hint);
    }

    private void buildResolutions() {
        subMenu(R.string.floating_resolution);
        java.util.LinkedHashSet<String> values = new java.util.LinkedHashSet<>();
        values.add(quality.width+"×"+quality.height);
        for (String value : new String[]{"640×360","854×480","1280×720","1920×1080","2560×1440","3840×2160"}) values.add(value);
        for (String value : values) {
            String[] dimensions=value.split("×");
            int width=Integer.parseInt(dimensions[0]), height=Integer.parseInt(dimensions[1]);
            Button choice=action(R.string.floating_resolution);
            choice.setText(value);
            choice.setSelected(width==quality.width && height==quality.height);
            choice.setOnClickListener(view -> chooseQuality(new StreamQuality(width,height,quality.fps,quality.bitrate)));
        }
        hint(R.string.floating_quality_reconnect);
    }

    private void buildFrameRates() {
        subMenu(R.string.floating_fps);
        java.util.TreeSet<Integer> values=new java.util.TreeSet<>();
        values.add(quality.fps);
        for (int fps : new int[]{30,60,90,120,144,165,240}) if (fps<=maxFps) values.add(fps);
        for (int fps : values) {
            Button choice=action(R.string.floating_fps);
            choice.setText(getContext().getString(R.string.floating_fps_value,fps));
            choice.setSelected(fps==quality.fps);
            choice.setOnClickListener(view -> chooseQuality(new StreamQuality(quality.width,quality.height,fps,quality.bitrate)));
        }
        // The host sets its display for a frame rate when a session starts: see NvConnection.startFreshSession.
        hint(R.string.floating_fps_restart);
    }

    private void buildSessionActions() {
        sessionActions.removeAllViews();
        sessionActions.setVisibility(VISIBLE);
        View divider = new View(getContext());
        divider.setBackgroundColor(color(android.R.attr.textColorSecondary));
        divider.setAlpha(0.25f);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(-1, dp(1));
        dividerParams.setMargins(dp(12), dp(8), dp(12), dp(4));
        sessionActions.addView(divider, dividerParams);

        LinearLayout actions = new LinearLayout(getContext());
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button disconnect = sessionAction(R.string.floating_menu_disconnect, Gravity.START);
        disconnect.setEnabled(true); // Also allow cancelling a connection that is still starting.
        disconnect.setId(R.id.floatingDisconnect);
        disconnect.setOnClickListener(view -> {
            if (listener != null) listener.onDisconnect();
        });
        actions.addView(disconnect, new LinearLayout.LayoutParams(0, -2, 1));
        Button quit = sessionAction(R.string.floating_menu_close_session, Gravity.END);
        quit.setId(R.id.floatingCloseSession);
        quit.setOnClickListener(view -> {
            if (listener != null) listener.onCloseSession();
        });
        actions.addView(quit, new LinearLayout.LayoutParams(0, -2, 1));
        sessionActions.addView(actions, new LinearLayout.LayoutParams(-1, -2));
    }

    private Button sessionAction(int label, int gravity) {
        Button button = new Button(getContext());
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setGravity(gravity | Gravity.CENTER_VERTICAL);
        button.setMinWidth(0);
        button.setMinHeight(dp(56));
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        button.setBackgroundResource(selectable());
        button.setEnabled(available);
        return button;
    }

    private void buildMicrophone() {
        if (microphoneSupported) {
            microphoneSwitch = new Switch(getContext());
            microphoneSwitch.setId(R.id.floatingMicrophone);
            microphoneSwitch.setText(R.string.microphone_title);
            microphoneSwitch.setTextSize(16);
            microphoneSwitch.setMinHeight(dp(56));
            microphoneSwitch.setPadding(dp(12), dp(8), dp(12), dp(8));
            setIcon(microphoneSwitch, R.drawable.ic_floating_microphone);
            content.addView(microphoneSwitch, new LinearLayout.LayoutParams(-1, -2));
            microphoneHint = new TextView(getContext());
            microphoneHint.setId(R.id.floatingMicrophoneStatus);
            microphoneHint.setPadding(dp(12), 0, dp(12), dp(8));
            content.addView(microphoneHint, new LinearLayout.LayoutParams(-1, -2));
            microphoneRetry = action(R.string.microphone_retry);
            microphoneRetry.setId(R.id.floatingMicrophoneRetry);
            microphoneRetry.setOnClickListener(view -> {
                if (listener != null) {
                    listener.onMicrophoneRetry();
                }
            });
            setMicrophone(true, microphoneEnabled, microphoneStatus);
        }
    }

    private void buildModes() {
        subMenu(R.string.floating_menu_touch);
        for (TouchMode mode : TouchMode.values()) {
            Button choice = action(modeLabel(mode));
            choice.setSelected(mode == touchMode);
            choice.setOnClickListener(view -> {
                touchMode = mode;
                if (listener != null) {
                    listener.onTouchChanged(mode);
                }
                buildMenu();
            });
        }
    }

    private void header(int title, boolean back) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = new TextView(getContext());
        label.setText(title);
        label.setTextAppearance(getContext(), android.R.style.TextAppearance_Material_Title);
        label.setPadding(dp(12), dp(8), 0, dp(8));
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton close = new ImageButton(getContext());
        close.setImageResource(back ? R.drawable.ic_floating_back : R.drawable.ic_floating_close);
        close.setColorFilter(color(android.R.attr.textColorPrimary));
        close.setBackgroundResource(selectable());
        close.setContentDescription(getContext().getString(back ?
                R.string.floating_menu_back : R.string.floating_menu_close));
        close.setOnClickListener(view -> {
            if (back) {
                buildMenu();
            } else {
                close();
            }
        });
        row.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        content.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private Button action(int label) {
        Button button = new Button(getContext());
        button.setText(label);
        button.setAllCaps(false);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setTextSize(16);
        button.setMinHeight(dp(56));
        button.setPadding(dp(12), dp(10), dp(12), dp(10));
        button.setBackgroundResource(selectable());
        content.addView(button, new LinearLayout.LayoutParams(-1, -2));
        return button;
    }

    private void setIcon(TextView row, int resource) {
        Drawable icon = getContext().getDrawable(resource).mutate();
        android.content.res.TypedArray attributes = getContext().obtainStyledAttributes(
                new int[] {android.R.attr.textColorPrimary});
        icon.setTintList(attributes.getColorStateList(0));
        attributes.recycle();
        icon.setBounds(0, 0, dp(24), dp(24));
        row.setCompoundDrawablesRelative(icon, null, null, null);
        row.setCompoundDrawablePadding(dp(12));
    }

    public static int modeLabel(TouchMode mode) {
        switch (mode) {
            case MULTI_TOUCH: return R.string.floating_touch_multi;
            case DIRECT: return R.string.floating_touch_direct;
            case TRACKPAD: return R.string.floating_touch_trackpad;
            case TRACKPAD_NATURAL: return R.string.floating_touch_natural;
            case DISABLED: return R.string.floating_touch_disabled;
            case DIRECT_SWAPPED: return R.string.floating_touch_swapped;
            default: throw new IllegalArgumentException();
        }
    }

    private boolean moveBubble(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touched = true;
                dragging = false;
                longPressed = false;
                downX = event.getRawX();
                downY = event.getRawY();
                originX = bubble.getX();
                originY = bubble.getY();
                bubble.setAlpha(1f);
                if (!isOpen()) {
                    bubble.postDelayed(openOnHold, ViewConfiguration.getLongPressTimeout());
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (longPressed || quickOpen) return true;
                int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
                dragging |= Math.hypot(event.getRawX() - downX, event.getRawY() - downY) > slop;
                if (dragging) {
                    bubble.removeCallbacks(openOnHold);
                    bubble.setX(leftInset + FloatingPosition.clamp(originX + event.getRawX() - downX - leftInset, roomX()));
                    bubble.setY(topInset + FloatingPosition.clamp(originY + event.getRawY() - downY - topInset, roomY()));
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                bubble.removeCallbacks(openOnHold);
                boolean sizeChanged = placedWidth != getWidth() || placedHeight != getHeight();
                if (dragging && !sizeChanged) {
                    preferences.edit()
                            .putFloat(spotKey("x"), FloatingPosition.fraction(bubble.getX() - leftInset, roomX()))
                            .putFloat(spotKey("y"), FloatingPosition.fraction(bubble.getY() - topInset, roomY()))
                            .apply();
                } else if (!dragging && !longPressed && event.getActionMasked() == MotionEvent.ACTION_UP) {
                    bubble.performClick();
                }
                touched = false;
                dragging = false;
                bubble.setAlpha(quickOpen ? 1f : 0.65f);
                getParent().requestDisallowInterceptTouchEvent(false);
                if (sizeChanged) {
                    requestLayout();
                }
                return true;
            default: return true;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestApplyInsets();
    }

    @Override
    protected void onDetachedFromWindow() {
        bubble.removeCallbacks(openOnHold);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        LayoutParams params = (LayoutParams) sheet.getLayoutParams();
        params.width = Math.max(0, Math.min(dp(360), MeasureSpec.getSize(widthSpec) - dp(32) - leftInset - rightInset));
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (!touched && (placedWidth != getWidth() || placedHeight != getHeight())) {
            placedWidth = getWidth();
            placedHeight = getHeight();
            bubble.setX(leftInset + FloatingPosition.pixels(preferences.getFloat(spotKey("x"), -1), roomX(), 0));
            bubble.setY(topInset + FloatingPosition.pixels(preferences.getFloat(spotKey("y"), -1), roomY(), 0.25f));
        }
        if (quickOpen && !placeQuickActions()) {
            close();
        }
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        leftInset = insets.getStableInsetLeft();
        topInset = insets.getStableInsetTop();
        rightInset = insets.getStableInsetRight();
        bottomInset = insets.getStableInsetBottom();
        if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
            leftInset = Math.max(leftInset, insets.getDisplayCutout().getSafeInsetLeft());
            topInset = Math.max(topInset, insets.getDisplayCutout().getSafeInsetTop());
            rightInset = Math.max(rightInset, insets.getDisplayCutout().getSafeInsetRight());
            bottomInset = Math.max(bottomInset, insets.getDisplayCutout().getSafeInsetBottom());
        }
        placedWidth = 0;
        updateSheetMargins();
        return insets;
    }

    private void updateSheetMargins() {
        LayoutParams params = (LayoutParams) sheet.getLayoutParams();
        params.setMargins(leftInset + dp(16), topInset + dp(16), rightInset + dp(16), visibleBottomInset() + dp(16));
        sheet.setLayoutParams(params);
    }

    private String spotKey(String axis) {
        return (getHeight() > getWidth() ? "portrait_" : "landscape_") + axis;
    }

    private float roomX() {
        return Math.max(0, getWidth() - bubble.getWidth() - leftInset - rightInset);
    }

    private float roomY() {
        return Math.max(0, getHeight() - bubble.getHeight() - topInset - visibleBottomInset());
    }

    private int visibleBottomInset() {
        return Math.max(bottomInset, keyboardOverlap);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int color(int attribute) {
        android.content.res.TypedArray attributes = getContext().getTheme()
                .obtainStyledAttributes(new int[] {attribute});
        int result = attributes.getColor(0, android.graphics.Color.WHITE);
        attributes.recycle();
        return result;
    }

    private int selectable() {
        TypedValue value = new TypedValue();
        getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
        return value.resourceId;
    }

    private GradientDrawable background(int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color(android.R.attr.colorBackground));
        drawable.setCornerRadius(radius);
        return drawable;
    }
}
