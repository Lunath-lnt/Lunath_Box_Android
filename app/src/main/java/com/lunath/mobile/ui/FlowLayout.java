package com.lunath.mobile.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;

public class FlowLayout extends ViewGroup {
    private final int hSpacing;
    private final int vSpacing;

    public FlowLayout(Context context) {
        super(context);
        hSpacing = Views.dp(context, 8);
        vSpacing = Views.dp(context, 8);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int lineWidth = 0;
        int lineHeight = 0;
        int totalHeight = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            measureChildWithMargins(child, widthMeasureSpec, 0, heightMeasureSpec, totalHeight);
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            if (lineWidth > 0 && lineWidth + hSpacing + cw > width - getPaddingLeft() - getPaddingRight()) {
                totalHeight += lineHeight + vSpacing;
                lineWidth = cw;
                lineHeight = ch;
            } else {
                lineWidth += (lineWidth > 0 ? hSpacing : 0) + cw;
                lineHeight = Math.max(lineHeight, ch);
            }
        }
        totalHeight += lineHeight;
        int resolvedH = resolveSize(totalHeight + getPaddingTop() + getPaddingBottom(), heightMeasureSpec);
        setMeasuredDimension(resolveSize(width, widthMeasureSpec), resolvedH);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int availW = r - l - getPaddingLeft() - getPaddingRight();
        int x = getPaddingLeft();
        int y = getPaddingTop();
        int lineHeight = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) {
                continue;
            }
            int cw = child.getMeasuredWidth();
            int ch = child.getMeasuredHeight();
            if (x > getPaddingLeft() && (x - getPaddingLeft()) + cw > availW) {
                x = getPaddingLeft();
                y += lineHeight + vSpacing;
                lineHeight = 0;
            }
            child.layout(x, y, x + cw, y + ch);
            x += cw + hSpacing;
            lineHeight = Math.max(lineHeight, ch);
        }
    }

    @Override
    public LayoutParams generateLayoutParams(android.util.AttributeSet attrs) {
        return new MarginLayoutParams(getContext(), attrs);
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }
}
