package org.levimc.launcher.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.levimc.launcher.R;

public class CenteredNavbarLayout extends LinearLayout {
    private boolean labelsCollapsed;
    private int fullTabsContentWidth;
    private int appNameWidth;
    private TextView appNameView;

    public CenteredNavbarLayout(Context context) {
        this(context, null);
    }

    public CenteredNavbarLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (getChildCount() != 3) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }

        int specWidth = MeasureSpec.getSize(widthMeasureSpec);
        int heightPadding = getPaddingTop() + getPaddingBottom();
        int naturalWidth = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        for (int round = 0; round < 3; round++) {
            boolean changed = measureAndFit(specWidth, heightMeasureSpec, heightPadding, naturalWidth);
            if (!changed) break;
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private boolean measureAndFit(int specWidth, int heightMeasureSpec, int heightPadding, int naturalWidth) {
        View start = getChildAt(0);
        View middle = getChildAt(1);
        View end = getChildAt(2);
        LayoutParams startParams = (LayoutParams) start.getLayoutParams();
        LayoutParams middleParams = (LayoutParams) middle.getLayoutParams();
        LayoutParams endParams = (LayoutParams) end.getLayoutParams();
        start.measure(naturalWidth, getChildMeasureSpec(heightMeasureSpec,
                heightPadding + startParams.topMargin + startParams.bottomMargin, startParams.height));
        end.measure(naturalWidth, getChildMeasureSpec(heightMeasureSpec,
                heightPadding + endParams.topMargin + endParams.bottomMargin, endParams.height));

        if (appNameView == null) appNameView = findViewById(R.id.nav_app_name);
        TextView appName = appNameView;
        boolean nameShown = appName == null || appName.getVisibility() != GONE;
        int nameBlockWidth = 0;
        if (appName != null) {
            LayoutParams nameParams = (LayoutParams) appName.getLayoutParams();
            int nameWidth = nameShown ? appName.getMeasuredWidth() : appNameWidth;
            if (nameShown && appName.getMeasuredWidth() > 0) {
                appNameWidth = appName.getMeasuredWidth();
            }
            nameBlockWidth = nameWidth + nameParams.getMarginStart() + nameParams.getMarginEnd();
        }
        int startInset = getPaddingStart() + startParams.getMarginStart()
                + startParams.getMarginEnd() + middleParams.getMarginStart();
        int endInset = getPaddingEnd() + endParams.getMarginStart()
                + endParams.getMarginEnd() + middleParams.getMarginEnd();
        int startBase = start.getMeasuredWidth() - (nameShown ? nameBlockWidth : 0);
        int sideWidth = nameShown
                ? Math.max(startBase + nameBlockWidth + startInset, end.getMeasuredWidth() + endInset)
                : Math.max(startBase + startInset, end.getMeasuredWidth() + endInset);
        int offset = Math.min(getResources().getDimensionPixelSize(R.dimen.levi_navbar_center_offset),
                sideWidth - endInset - end.getMeasuredWidth());
        startParams.width = sideWidth - startInset + offset;
        endParams.width = sideWidth - endInset - offset;

        int fit = fitTabs(middle, specWidth - 2 * sideWidth, heightMeasureSpec);
        if (appName == null || appNameWidth <= 0) return false;
        if (nameShown && labelsCollapsed && fit == 2) {
            appName.setVisibility(GONE);
            return true;
        }
        if (!nameShown && !labelsCollapsed && fit == 0) {
            appName.setVisibility(VISIBLE);
            return true;
        }
        return false;
    }

    private int fitTabs(View middle, int availableWidth, int heightMeasureSpec) {
        if (!(middle instanceof HorizontalScrollView)) return 2;
        View child = ((HorizontalScrollView) middle).getChildAt(0);
        if (!(child instanceof LinearLayout)) return 2;
        LinearLayout tabs = (LinearLayout) child;
        int count = 0;
        int currentPadding = 0;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            View tab = tabs.getChildAt(i);
            if (tab.getVisibility() == GONE) continue;
            count++;
            currentPadding += tab.getPaddingStart() + tab.getPaddingEnd();
        }
        if (count == 0) return 0;
        int minimum = Math.round(getResources().getDisplayMetrics().density);
        int contentWidth = measureTabs(tabs, heightMeasureSpec) - currentPadding;
        if (!labelsCollapsed) {
            fullTabsContentWidth = contentWidth;
            if (contentWidth + 2 * count * minimum > availableWidth) {
                setLabelsCollapsed(tabs, true);
                contentWidth = measureTabs(tabs, heightMeasureSpec) - currentPadding;
            }
        } else if (fullTabsContentWidth > 0
                && fullTabsContentWidth + 2 * count * minimum <= availableWidth) {
            setLabelsCollapsed(tabs, false);
            contentWidth = fullTabsContentWidth;
        }
        int preferred = getResources().getDimensionPixelSize(R.dimen.levi_navbar_item_padding);
        int minimumPadding = contentWidth <= availableWidth ? 0 : minimum;
        int padding = Math.max(minimumPadding,
                Math.min(preferred, (availableWidth - contentWidth) / (2 * count)));
        for (int i = 0; i < tabs.getChildCount(); i++) {
            View tab = tabs.getChildAt(i);
            if (tab.getVisibility() == GONE) continue;
            if (tab.getPaddingStart() != padding || tab.getPaddingEnd() != padding) {
                tab.setPaddingRelative(padding, tab.getPaddingTop(), padding, tab.getPaddingBottom());
            }
        }
        if (contentWidth > availableWidth) return 2;
        return contentWidth + 2 * count * preferred <= availableWidth ? 0 : 1;
    }

    private int measureTabs(LinearLayout tabs, int heightMeasureSpec) {
        tabs.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                getChildMeasureSpec(heightMeasureSpec, getPaddingTop() + getPaddingBottom(),
                        tabs.getLayoutParams().height));
        return tabs.getMeasuredWidth();
    }

    private void setLabelsCollapsed(LinearLayout tabs, boolean collapsed) {
        if (labelsCollapsed == collapsed) return;
        labelsCollapsed = collapsed;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            View tab = tabs.getChildAt(i);
            if (!(tab instanceof TextView)) continue;
            TextView label = (TextView) tab;
            if (collapsed) {
                CharSequence text = label.getText();
                if (text.length() == 0) continue;
                label.setTag(text);
                label.setText("");
                label.setContentDescription(text);
                label.setTooltipText(text);
            } else if (label.getTag() instanceof CharSequence) {
                CharSequence text = (CharSequence) label.getTag();
                label.setTag(null);
                label.setText(text);
                label.setContentDescription(null);
                label.setTooltipText(null);
            }
        }
    }
}
