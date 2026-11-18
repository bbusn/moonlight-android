package com.limelight.preferences;

import android.content.Context;
import android.preference.CheckBoxPreference;
import android.util.AttributeSet;
import android.view.View;

public final class EffectCheckBoxPreference extends CheckBoxPreference {
    public EffectCheckBoxPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onBindView(View view) {
        super.onBindView(view);
        SettingEffects.bind(this, view);
    }
}
