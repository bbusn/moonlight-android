package com.limelight.preferences;

import android.content.Context;
import android.preference.Preference;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

import com.limelight.R;

public final class PerformancePreference extends Preference {
    public PerformancePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.preference_performance);
        setSelectable(false);
        setPersistent(false);
    }

    public void refresh() {
        notifyChanged();
    }

    @Override
    protected void onBindView(View view) {
        super.onBindView(view);
        Context context = getContext();
        PreferenceConfiguration prefs = PreferenceConfiguration.readPreferences(context);
        PerformanceEstimate estimate = new PerformanceEstimate(prefs.width, prefs.height, prefs.fps, prefs.bitrate, prefs.enableHdr);
        PerformanceGaugeView gauge = view.findViewById(R.id.performance_gauge);
        gauge.setPosition(estimate.position);
        gauge.setContentDescription(context.getString(R.string.performance_gauge_description, estimate.position));

        SettingEffects.bindLegend((TextView) view.findViewById(R.id.performance_label), false);
        SettingEffects.bindLegend((TextView) view.findViewById(R.id.quality_label), true);
    }
}
