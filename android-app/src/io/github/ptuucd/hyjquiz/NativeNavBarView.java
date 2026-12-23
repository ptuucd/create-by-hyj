package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Modern Material-3-style native bottom navigation bar with custom vector-drawn icons,
 * active pill indicator, reminder pending count badge, update dot indicator, and dark mode support.
 */
public class NativeNavBarView extends LinearLayout {

    public static final int TAB_HOME = 0;
    public static final int TAB_REMINDERS = 1;
    public static final int TAB_UPDATE = 2;
    public static final int TAB_TOOLS = 3;

    public interface OnTabSelectedListener {
        void onTabSelected(int tabIndex);
    }

    private final View topDivider;
    private final LinearLayout tabsRow;
    private final FrameLayout[] iconPills = new FrameLayout[4];
    private final NavIconView[] iconViews = new NavIconView[4];
    private final TextView[] labelViews = new TextView[4];
    private final TextView reminderBadge;
    private final View updateDot;

    private int activeTab = TAB_HOME;
    private boolean darkMode = false;
    private OnTabSelectedListener listener;

    private static final String[] TAB_LABELS = {"首頁", "提醒", "檢查更新", "工具"};

    public NativeNavBarView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setElevation(dp(10));

        topDivider = new View(context);
        addView(topDivider, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        tabsRow = new LinearLayout(context);
        tabsRow.setOrientation(HORIZONTAL);
        tabsRow.setGravity(Gravity.CENTER_VERTICAL);
        tabsRow.setPadding(dp(6), dp(6), dp(6), dp(6));
        addView(tabsRow, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));

        TextView remBadgeRef = null;
        View updDotRef = null;

        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            LinearLayout tabItem = new LinearLayout(context);
            tabItem.setOrientation(VERTICAL);
            tabItem.setGravity(Gravity.CENTER);
            tabItem.setClickable(true);
            tabItem.setFocusable(true);
            tabItem.setOnClickListener(v -> {
                v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(75).withEndAction(() ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(110).start()).start();
                if (listener != null) {
                    listener.onTabSelected(tabIdx);
                }
            });

            FrameLayout pill = new FrameLayout(context);
            pill.setClipChildren(false);
            pill.setClipToPadding(false);

            NavIconView icon = new NavIconView(context, tabIdx);
            FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER);
            pill.addView(icon, iconLp);

            if (tabIdx == TAB_REMINDERS) {
                remBadgeRef = new TextView(context);
                remBadgeRef.setTextColor(Color.WHITE);
                remBadgeRef.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                remBadgeRef.setTypeface(Typeface.DEFAULT_BOLD);
                remBadgeRef.setGravity(Gravity.CENTER);
                remBadgeRef.setPadding(dp(4), 0, dp(4), 0);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#EF4444"));
                bg.setCornerRadius(dp(999));
                remBadgeRef.setBackground(bg);
                remBadgeRef.setVisibility(GONE);
                FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(16), Gravity.TOP | Gravity.END);
                bLp.topMargin = -dp(2);
                bLp.rightMargin = dp(4);
                pill.addView(remBadgeRef, bLp);
            } else if (tabIdx == TAB_UPDATE) {
                updDotRef = new View(context);
                GradientDrawable dBg = new GradientDrawable();
                dBg.setShape(GradientDrawable.OVAL);
                dBg.setColor(Color.parseColor("#EF4444"));
                dBg.setStroke(dp(1), Color.WHITE);
                updDotRef.setBackground(dBg);
                updDotRef.setVisibility(GONE);
                FrameLayout.LayoutParams dLp = new FrameLayout.LayoutParams(
                        dp(9), dp(9), Gravity.TOP | Gravity.END);
                dLp.topMargin = dp(1);
                dLp.rightMargin = dp(11);
                pill.addView(updDotRef, dLp);
            }

            iconPills[i] = pill;
            iconViews[i] = icon;
            tabItem.addView(pill, new LayoutParams(dp(56), dp(30)));

            TextView lbl = new TextView(context);
            lbl.setText(TAB_LABELS[i]);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            lbl.setGravity(Gravity.CENTER);
            LayoutParams lLp = new LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.topMargin = dp(2);
            tabItem.addView(lbl, lLp);
            labelViews[i] = lbl;

            tabsRow.addView(tabItem, new LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }

        reminderBadge = remBadgeRef;
        updateDot = updDotRef;
        applyStyle();
    }

    public void setOnTabSelectedListener(OnTabSelectedListener l) {
        this.listener = l;
    }

    public void setActiveTab(int index) {
        if (index < 0 || index >= 4) return;
        this.activeTab = index;
        applyStyle();
    }

    public void setDarkMode(boolean dark) {
        this.darkMode = dark;
        applyStyle();
    }

    public void setReminderBadgeCount(int count) {
        if (reminderBadge == null) return;
        if (count > 0) {
            reminderBadge.setText(count > 9 ? "9+" : String.valueOf(count));
            reminderBadge.setVisibility(VISIBLE);
        } else {
            reminderBadge.setVisibility(GONE);
        }
    }

    public void setUpdateAvailableDot(boolean visible) {
        if (updateDot != null) {
            updateDot.setVisibility(visible ? VISIBLE : GONE);
        }
    }

    private void applyStyle() {
        setBackgroundColor(Color.parseColor(darkMode ? "#0F172A" : "#FFFFFF"));
        topDivider.setBackgroundColor(Color.parseColor(darkMode ? "#1E293B" : "#E2E8F0"));

        int activePillColor = Color.parseColor(darkMode ? "#1E3A8A" : "#DBEAFE");
        int activeTint = Color.parseColor(darkMode ? "#93C5FD" : "#2563EB");
        int inactiveTint = Color.parseColor(darkMode ? "#94A3B8" : "#64748B");

        for (int i = 0; i < 4; i++) {
            boolean isActive = (i == activeTab);
            GradientDrawable pillBg = new GradientDrawable();
            pillBg.setCornerRadius(dp(999));
            pillBg.setColor(isActive ? activePillColor : Color.TRANSPARENT);
            iconPills[i].setBackground(pillBg);

            iconViews[i].setIconState(isActive ? activeTint : inactiveTint, isActive);
            labelViews[i].setTextColor(isActive ? activeTint : inactiveTint);
            labelViews[i].setTypeface(isActive ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    /**
     * Crisp vector Canvas icons for all 4 tabs (zero blurry bitmaps, zero generic emojis).
     */
    private static final class NavIconView extends View {
        private final int tabType;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private boolean active = false;

        NavIconView(Context context, int tabType) {
            super(context);
            this.tabType = tabType;
            float stroke = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 1.9f, context.getResources().getDisplayMetrics());
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(stroke);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);

            fillPaint.setStyle(Paint.Style.FILL);
        }

        void setIconState(int color, boolean isActive) {
            strokePaint.setColor(color);
            fillPaint.setColor(color);
            this.active = isActive;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            switch (tabType) {
                case TAB_HOME:
                    drawHome(canvas, w, h);
                    break;
                case TAB_REMINDERS:
                    drawBell(canvas, w, h);
                    break;
                case TAB_UPDATE:
                    drawUpdateArrow(canvas, w, h);
                    break;
                case TAB_TOOLS:
                    drawToolsGrid(canvas, w, h);
                    break;
            }
        }

        private void drawHome(Canvas c, float w, float h) {
            path.reset();
            path.moveTo(w * 0.14f, h * 0.46f);
            path.lineTo(w * 0.50f, h * 0.14f);
            path.lineTo(w * 0.86f, h * 0.46f);
            path.lineTo(w * 0.86f, h * 0.86f);
            path.lineTo(w * 0.60f, h * 0.86f);
            path.lineTo(w * 0.60f, h * 0.60f);
            path.lineTo(w * 0.40f, h * 0.60f);
            path.lineTo(w * 0.40f, h * 0.86f);
            path.lineTo(w * 0.14f, h * 0.86f);
            path.close();
            if (active) {
                fillPaint.setAlpha(48);
                c.drawPath(path, fillPaint);
                fillPaint.setAlpha(255);
            }
            c.drawPath(path, strokePaint);
        }

        private void drawBell(Canvas c, float w, float h) {
            path.reset();
            path.moveTo(w * 0.50f, h * 0.12f);
            path.lineTo(w * 0.50f, h * 0.19f);
            c.drawPath(path, strokePaint);

            path.reset();
            path.moveTo(w * 0.25f, h * 0.68f);
            path.lineTo(w * 0.25f, h * 0.45f);
            rect.set(w * 0.25f, h * 0.20f, w * 0.75f, h * 0.70f);
            path.arcTo(rect, 180f, 180f, false);
            path.lineTo(w * 0.75f, h * 0.68f);
            path.lineTo(w * 0.84f, h * 0.76f);
            path.lineTo(w * 0.16f, h * 0.76f);
            path.close();
            if (active) {
                fillPaint.setAlpha(48);
                c.drawPath(path, fillPaint);
                fillPaint.setAlpha(255);
            }
            c.drawPath(path, strokePaint);

            rect.set(w * 0.40f, h * 0.76f, w * 0.60f, h * 0.90f);
            c.drawArc(rect, 0f, 180f, false, strokePaint);
        }

        private void drawUpdateArrow(Canvas c, float w, float h) {
            // Circular badge + upward arrow
            rect.set(w * 0.14f, h * 0.14f, w * 0.86f, h * 0.86f);
            if (active) {
                fillPaint.setAlpha(42);
                c.drawOval(rect, fillPaint);
                fillPaint.setAlpha(255);
            }
            c.drawOval(rect, strokePaint);

            // Up arrow inside circle
            c.drawLine(w * 0.50f, h * 0.68f, w * 0.50f, h * 0.33f, strokePaint);
            path.reset();
            path.moveTo(w * 0.35f, h * 0.47f);
            path.lineTo(w * 0.50f, h * 0.32f);
            path.lineTo(w * 0.65f, h * 0.47f);
            c.drawPath(path, strokePaint);
        }

        private void drawToolsGrid(Canvas c, float w, float h) {
            float r = w * 0.08f;
            float[][] boxes = {
                    {0.15f, 0.15f, 0.44f, 0.44f},
                    {0.56f, 0.15f, 0.85f, 0.44f},
                    {0.15f, 0.56f, 0.44f, 0.85f},
                    {0.56f, 0.56f, 0.85f, 0.85f}
            };
            for (float[] b : boxes) {
                rect.set(w * b[0], h * b[1], w * b[2], h * b[3]);
                if (active) {
                    fillPaint.setAlpha(48);
                    c.drawRoundRect(rect, r, r, fillPaint);
                    fillPaint.setAlpha(255);
                }
                c.drawRoundRect(rect, r, r, strokePaint);
            }
        }
    }
}
