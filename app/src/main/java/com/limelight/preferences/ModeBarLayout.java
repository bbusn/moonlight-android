package com.limelight.preferences;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * A row of buttons that share the width equally when they fit on one line, and
 * wrap onto further lines when they do not (a phone in portrait, a large font).
 * Every line is stretched to the full width.
 */
public final class ModeBarLayout extends ViewGroup {
    private final int gap;
    private int[] left = new int[0];
    private int[] top = new int[0];

    public ModeBarLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        gap = Math.round(6 * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int count = getChildCount();
        boolean bounded = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED;
        int available = bounded ?
                Math.max(0, MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight()) :
                Integer.MAX_VALUE;
        int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        if (left.length != count) {
            left = new int[count];
            top = new int[count];
        }

        int y = getPaddingTop();
        int widest = 0;
        int index = 0;
        while (index < count) {
            // Take as many buttons as fit at their natural width.
            int end = index;
            int natural = 0;
            int visible = 0;
            while (end < count) {
                View child = getChildAt(end);
                if (child.getVisibility() != GONE) {
                    child.measure(free, free);
                    int wanted = natural + (visible > 0 ? gap : 0) + child.getMeasuredWidth();
                    if (visible > 0 && wanted > available) {
                        break;
                    }
                    natural = wanted;
                    visible++;
                }
                end++;
            }
            // Share what is left of the line between them.
            int spare = bounded ? Math.max(0, available - natural) : 0;
            int x = getPaddingLeft();
            int lineHeight = 0;
            int seen = 0;
            for (int i = index; i < end; i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) {
                    continue;
                }
                int extra = spare / visible + (seen < spare % visible ? 1 : 0);
                int width = Math.min(child.getMeasuredWidth() + extra, available);
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), free);
                lineHeight = Math.max(lineHeight, child.getMeasuredHeight());
                left[i] = x;
                top[i] = y;
                x += width + gap;
                seen++;
            }
            for (int i = index; i < end; i++) {
                View child = getChildAt(i);
                if (child.getVisibility() != GONE && child.getMeasuredHeight() != lineHeight) {
                    child.measure(MeasureSpec.makeMeasureSpec(child.getMeasuredWidth(), MeasureSpec.EXACTLY),
                            MeasureSpec.makeMeasureSpec(lineHeight, MeasureSpec.EXACTLY));
                }
            }
            widest = Math.max(widest, x - gap - getPaddingLeft());
            if (visible > 0) {
                y += lineHeight + gap;
            }
            index = end;
        }
        int height = Math.max(getPaddingTop(), y - gap) + getPaddingBottom();
        int width = bounded ? MeasureSpec.getSize(widthMeasureSpec) : widest + getPaddingLeft() + getPaddingRight();
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        for (int i = 0; i < getChildCount() && i < left.length; i++) {
            View child = getChildAt(i);
            if (child.getVisibility() != GONE) {
                child.layout(left[i], top[i], left[i] + child.getMeasuredWidth(), top[i] + child.getMeasuredHeight());
            }
        }
    }
}
