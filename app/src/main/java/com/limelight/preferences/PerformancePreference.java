package com.limelight.preferences;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.Preference;
import android.preference.PreferenceManager;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

import com.limelight.R;

import java.util.Locale;
import java.util.Map;

/** The balance gauge and, under it, the five modes that set the quality and performance settings. */
public final class PerformancePreference extends Preference {
    /** Told when the user picks a mode; the settings screen applies it. */
    public interface ModeListener {
        void onModeChosen(String mode);

        /** A long press on the custom mode: bring back the custom values a preset replaced. */
        void onRestoreCustomValues();
    }

    private static final int[] MODE_BUTTONS = {
            R.id.mode_turbo, R.id.mode_performance, R.id.mode_quality, R.id.mode_max_quality, R.id.mode_custom};
    private static final int[] MODE_SUMMARIES = {
            R.string.mode_summary_turbo, R.string.mode_summary_performance, R.string.mode_summary_quality,
            R.string.mode_summary_max_quality, R.string.mode_summary_custom};

    private ModeListener modeListener;
    /** Scores of the four presets on this device (PerformancePresets.anchors), once the screen knows it. */
    private double[] gaugeAnchors;

    public PerformancePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.preference_performance);
        setSelectable(false);
        setPersistent(false);
    }

    public void setModeListener(ModeListener listener) {
        modeListener = listener;
    }

    public void setGaugeAnchors(double[] anchors) {
        gaugeAnchors = anchors;
    }

    public void refresh() {
        notifyChanged();
    }

    @Override
    protected void onBindView(View view) {
        super.onBindView(view);
        Context context = getContext();
        PreferenceConfiguration prefs = PreferenceConfiguration.readPreferences(context);
        SharedPreferences stored = PreferenceManager.getDefaultSharedPreferences(context);
        // Every quality and performance setting moves the marker; the presets mark the scale.
        Map<String, Object> current = StreamSettings.SettingsFragment.presetSettings(stored, context);
        int position = gaugeAnchors != null ?
                PerformancePresets.position(PerformancePresets.score(current), gaugeAnchors) :
                new PerformanceEstimate(prefs.width, prefs.height, prefs.fps, prefs.bitrate, prefs.enableHdr).position;
        PerformanceGaugeView gauge = view.findViewById(R.id.performance_gauge);
        gauge.setPosition(position);
        gauge.setContentDescription(context.getString(R.string.performance_gauge_description, position));

        SettingEffects.bindLegend((TextView) view.findViewById(R.id.performance_label), false);
        SettingEffects.bindLegend((TextView) view.findViewById(R.id.quality_label), true);

        String mode = PerformancePresets.normalise(stored.getString(PerformancePresets.PREFERENCE, PerformancePresets.CUSTOM));
        boolean custom = PerformancePresets.CUSTOM.equals(mode);
        boolean restorable = custom && stored.contains(PerformancePresets.SAVED_CUSTOM_PREFERENCE);
        int summary = R.string.mode_summary_custom;
        for (int i = 0; i < MODE_BUTTONS.length; i++) {
            final String buttonMode = PerformancePresets.MODES[i];
            View button = view.findViewById(MODE_BUTTONS[i]);
            boolean selected = buttonMode.equals(mode);
            button.setSelected(selected);
            if (selected) {
                summary = MODE_SUMMARIES[i];
            }
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (modeListener != null) {
                        modeListener.onModeChosen(buttonMode);
                    }
                }
            });
            if (PerformancePresets.CUSTOM.equals(buttonMode)) {
                button.setOnLongClickListener(!restorable ? null : new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        if (modeListener != null) {
                            modeListener.onRestoreCustomValues();
                        }
                        return true;
                    }
                });
                button.setLongClickable(restorable);
            }
        }

        StringBuilder text = new StringBuilder(context.getString(summary));
        text.append('\n').append(context.getString(R.string.mode_values,
                prefs.width + "x" + prefs.height, prefs.fps, megabits(prefs.bitrate)));
        text.append('\n').append(context.getString(custom ?
                (restorable ? R.string.mode_summary_restore : R.string.mode_summary_free) :
                R.string.mode_summary_locked));
        ((TextView) view.findViewById(R.id.performance_mode_summary)).setText(text);
    }

    private static String megabits(int kbps) {
        return kbps % 1000 == 0 ? Integer.toString(kbps / 1000) : String.format((Locale) null, "%.1f", kbps / 1000f);
    }
}
