package com.limelight.preferences;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.limelight.R;

/** Three solid color zones with a raised white marker and native settings geometry. */
public final class PerformanceGaugeView extends View {
    private final Paint spectrum = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF track = new RectF();
    private final Path trackClip = new Path();
    private final float density;
    private final int[] zoneColors;
    private int position;

    public PerformanceGaugeView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        marker.setColor(Color.WHITE);
        zoneColors = new int[] { getResources().getColor(R.color.performance_green),
                getResources().getColor(R.color.performance_amber),
                getResources().getColor(R.color.performance_red) };
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    public void setPosition(int position) {
        this.position = Math.max(0, Math.min(100, position));
        invalidate();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        track.set(getPaddingLeft(), height / 2f - 4 * density,
                width - getPaddingRight(), height / 2f + 4 * density);
        trackClip.reset();
        trackClip.addRoundRect(track, density, density, Path.Direction.CW);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int save = canvas.save();
        canvas.clipPath(trackClip);
        float zoneWidth = track.width() / zoneColors.length;
        for (int i = 0; i < zoneColors.length; i++) {
            spectrum.setColor(zoneColors[i]);
            float right = i == zoneColors.length - 1 ? track.right : track.left + (i + 1) * zoneWidth;
            canvas.drawRect(track.left + i * zoneWidth, track.top, right, track.bottom, spectrum);
        }
        canvas.restoreToCount(save);
        // Draw outside the track clip so the marker extends above and below the bar.
        float markerWidth = 8 * density;
        float markerHalfHeight = 8 * density;
        float left = track.left + (track.width() - markerWidth) * position / 100f;
        canvas.drawRect(left, track.centerY() - markerHalfHeight,
                left + markerWidth, track.centerY() + markerHalfHeight, marker);
    }
}
