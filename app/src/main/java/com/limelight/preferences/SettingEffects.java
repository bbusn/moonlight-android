package com.limelight.preferences;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.preference.ListPreference;
import android.preference.Preference;
import android.preference.PreferenceManager;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import com.limelight.R;

/** Compact effect symbols in native preference summaries, with spoken equivalents. */
final class SettingEffects {
    private SettingEffects() {}

    static void bind(Preference preference, View view) {
        TextView summary = view.findViewById(android.R.id.summary);
        if (summary == null) {
            return;
        }
        // Clear accessibility text when Android recycles this row for another preference.
        summary.setContentDescription(null);
        if (summary.getVisibility() != View.VISIBLE) {
            return;
        }
        String key = preference.getKey();
        // A setting that does not apply here has no effect to show. One that a
        // mode has locked still has its effect: the symbol stays, dimmed with the row.
        boolean locked = !preference.isEnabled();
        if (locked && !(PerformancePresets.decides(key) && PerformancePresets.isPreset(
                PreferenceManager.getDefaultSharedPreferences(preference.getContext())
                        .getString(PerformancePresets.PREFERENCE, PerformancePresets.CUSTOM)))) {
            return;
        }
        boolean quality;
        boolean up = true;
        int description;
        switch (key == null ? "" : key) {
            case "list_resolution":
            case "list_fps":
            case "seekbar_bitrate_kbps":
            case "list_audio_config":
                quality = true;
                description = R.string.effect_quality_increased;
                break;
            case "checkbox_enable_hdr":
            case "checkbox_full_range":
            case "checkbox_enable_sops":
                quality = true;
                description = R.string.effect_quality_enabled;
                break;
            case "frame_pacing":
                quality = !"latency".equals(((ListPreference) preference).getValue());
                description = quality ? R.string.effect_quality_selected : R.string.effect_performance_selected;
                break;
            case "video_format":
                quality = false;
                description = R.string.effect_codec_performance;
                break;
            case "list_vsync":
            case "checkbox_reduce_refresh_rate":
            case "checkbox_enable_audiofx":
                quality = false;
                up = false;
                description = R.string.effect_performance_down_enabled;
                break;
            case "checkbox_async_lfr":
            case "checkbox_ultra_low_latency":
            case "checkbox_unlock_fps":
            case "checkbox_adaptive_bitrate":
                quality = false;
                description = R.string.effect_performance_up_enabled;
                break;
            case "checkbox_adaptive_resolution":
            case "checkbox_microphone_opus":
                // Fewer bits for the same stream: what a narrow connection has left goes to latency.
                quality = false;
                description = R.string.effect_data_saved_enabled;
                break;
            case "list_quality_cap":
                // The one setting here that gives up picture quality, on purpose.
                quality = true;
                up = false;
                description = R.string.effect_quality_capped;
                break;
            default:
                return;
        }
        CharSequence text = summary.getText();
        if (locked) {
            // The dialog that shows a list's value cannot be opened while a mode
            // holds the setting: say here what the mode chose.
            CharSequence value = preference instanceof ListPreference ? ((ListPreference) preference).getEntry() :
                    preference instanceof SeekBarPreference ? ((SeekBarPreference) preference).valueText() : null;
            if (value != null) {
                text = value + " — " + text;
            }
        }
        SpannableStringBuilder decorated = new SpannableStringBuilder("\uFFFC ");
        int arrow = preference.getContext().getResources().getColor(
                up ? R.color.performance_green : R.color.performance_red);
        if (locked) {
            arrow = Color.argb(110, Color.red(arrow), Color.green(arrow), Color.blue(arrow));
        }
        decorated.setSpan(new EffectSymbols(quality, up ? 1 : -1, arrow),
                0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        decorated.append(text);
        summary.setText(decorated);
        summary.setContentDescription(preference.getContext().getString(description) + " " + text);
    }

    static void bindLegend(TextView label, boolean quality) {
        CharSequence title = label.getContext().getText(quality ? R.string.performance_quality : R.string.performance_faster);
        SpannableStringBuilder text = new SpannableStringBuilder("\uFFFC ").append(title);
        // Preserve the icons' size and color while the labels use summary text.
        float iconSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16,
                label.getResources().getDisplayMetrics());
        text.setSpan(new EffectSymbols(quality, 0, 0, iconSize), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setText(text);
        label.setContentDescription(title);
    }

    /** Draw vectors rather than font arrows/emoji, so the arrow stays thick on every device. */
    private static final class EffectSymbols extends ReplacementSpan {
        private final boolean quality;
        private final int direction;
        private final int arrowColor;
        private final float legendSize;
        private final Paint drawing = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape = new Path();

        EffectSymbols(boolean quality, int direction, int arrowColor) {
            this(quality, direction, arrowColor, 0);
        }

        EffectSymbols(boolean quality, int direction, int arrowColor, float legendSize) {
            this.quality = quality;
            this.direction = direction;
            this.arrowColor = arrowColor;
            this.legendSize = legendSize;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            float size = legendSize > 0 ? legendSize : paint.getTextSize();
            return Math.round(size * (direction == 0 ? 1.05f : 2.1f));
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, Paint paint) {
            float size = legendSize > 0 ? legendSize : paint.getTextSize();
            float center = y + (paint.ascent() + paint.descent()) / 2;
            int save = canvas.save();
            canvas.translate(x, center - size / 2);
            canvas.scale(size / 16f, size / 16f);
            drawing.setColor(legendSize > 0 ? Color.WHITE : paint.getColor());
            drawing.setAlpha(legendSize > 0 ? 255 : paint.getAlpha());
            shape.reset();
            if (quality) {
                drawing.setStyle(Paint.Style.STROKE);
                drawing.setStrokeWidth(1.6f);
                canvas.drawRect(1, 2, 15, 14, drawing);
                drawing.setStyle(Paint.Style.FILL);
                canvas.drawCircle(11.5f, 5.5f, 1.3f, drawing);
                shape.moveTo(2.5f, 12.5f);
                shape.lineTo(6, 7.5f);
                shape.lineTo(9, 10.5f);
                shape.lineTo(11, 8.5f);
                shape.lineTo(13.5f, 12.5f);
                shape.close();
            } else {
                shape.moveTo(9, 0.5f);
                shape.lineTo(3, 9);
                shape.lineTo(7, 9);
                shape.lineTo(6, 15.5f);
                shape.lineTo(13, 6);
                shape.lineTo(9, 6);
                shape.close();
                drawing.setStyle(Paint.Style.FILL);
            }
            canvas.drawPath(shape, drawing);
            if (direction != 0) {
                canvas.translate(19, 0);
                if (direction < 0) {
                    canvas.translate(0, 16);
                    canvas.scale(1, -1);
                }
                drawing.setColor(arrowColor);
                drawing.setAlpha(Color.alpha(arrowColor) * paint.getAlpha() / 255);
                drawing.setStyle(Paint.Style.FILL);
                shape.reset();
                shape.moveTo(6, 0);
                shape.lineTo(12, 6.5f);
                shape.lineTo(8, 6.5f);
                shape.lineTo(8, 16);
                shape.lineTo(4, 16);
                shape.lineTo(4, 6.5f);
                shape.lineTo(0, 6.5f);
                shape.close();
                canvas.drawPath(shape, drawing);
            }
            canvas.restoreToCount(save);
        }
    }
}
