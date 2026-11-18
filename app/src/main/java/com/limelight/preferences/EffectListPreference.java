package com.limelight.preferences;

import android.content.Context;
import android.preference.ListPreference;
import android.util.AttributeSet;
import android.view.View;

/** Preserve the native row and ListPreference's entry formatting. */
public final class EffectListPreference extends ListPreference {
    public EffectListPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onBindView(View view) {
        super.onBindView(view);
        SettingEffects.bind(this, view);
    }
}
