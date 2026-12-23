package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Floating translucent Liquid-Glass bottom navigation dock with:
 * - Translucent frosted glass capsule body (content subtly shows through as you scroll!)
 * - Directional light-refracting glass rim stroke & upper specular sheen highlight
 * - Glossy active inner glass lens pill + custom crisp vector Canvas icons
 * - Reminder pending counter badge & update availability dot
 */
public class NativeNavBarView extends FrameLayout {

    public static final int TAB_HOME = 0;
    public static final int TAB_REMINDERS = 1;
    public static final int TAB_UPDATE = 2;
    public static final int TAB_TOOLS = 3;

    public interface OnTabSelectedListener {
        void onTabSelected(int tabIndex);
    }

    private final LinearLayout tabsRow;
    private final LinearLayout[] tabContainers = new LinearLayout[4];
    private final NavIconView[] iconViews = new NavIconView[4];
    private final TextView[] labelViews = new TextView[4];
    private final TextView reminderBadge;
    private final View updateDot;

    // Pre-allocated glass surface paints
    private final Paint glassFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF capsuleRect = new RectF();
    private final RectF sheenRect = new RectF();

    private int activeTab = TAB_HOME;
    private boolean darkMode = false;
    private OnTabSelectedListener listener;

    private static final String[] TAB_LABELS = {"首頁", "提醒", "檢查更新", "工具"};

    public NativeNavBarView(Context context) {
        super(context);
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        setElevation(dp(12));

        glassFillPaint.setStyle(Paint.Style.FILL);
        glassSheenPaint.setStyle(Paint.Style.FILL);
        glassBorderPaint.setStyle(Paint.Style.STROKE);
        glassBorderPaint.setStrokeWidth(dpf(1.2f));

        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int r = view.getHeight() / 2;
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
                outline.setAlpha(0.55f);
            }
        });

        tabsRow = new LinearLayout(context);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        tabsRow.setGravity(Gravity.CENTER_VERTICAL);
        tabsRow.setPadding(dp(8), dp(6), dp(8), dp(6));
        addView(tabsRow, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(62)));

        TextView remBadgeRef = null;
        View updDotRef = null;

        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            LinearLayout tabItem = new LinearLayout(context);
            tabItem.setOrientation(LinearLayout.VERTICAL);
            tabItem.setGravity(Gravity.CENTER);
            tabItem.setClickable(true);
            tabItem.setFocusable(true);
            tabItem.setPadding(dp(4), dp(5), dp(4), dp(5));
            tabItem.setOnClickListener(v -> {
                v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(75).withEndAction(() ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()).start();
                if (listener != null) {
                    listener.onTabSelected(tabIdx);
                }
            });

            FrameLayout iconBox = new FrameLayout(context);
            iconBox.setClipChildren(false);
            iconBox.setClipToPadding(false);

            NavIconView icon = new NavIconView(context, tabIdx);
            iconBox.addView(icon, new LayoutParams(dp(21), dp(21), Gravity.CENTER));

            if (tabIdx == TAB_REMINDERS) {
                remBadgeRef = new TextView(context);
                remBadgeRef.setTextColor(Color.WHITE);
                remBadgeRef.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
                remBadgeRef.setTypeface(Typeface.DEFAULT_BOLD);
                remBadgeRef.setGravity(Gravity.CENTER);
                remBadgeRef.setPadding(dp(4), 0, dp(4), 0);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#EF4444"));
                bg.setCornerRadius(dp(999));
                remBadgeRef.setBackground(bg);
                remBadgeRef.setVisibility(GONE);
                LayoutParams bLp = new LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(15), Gravity.TOP | Gravity.END);
                bLp.topMargin = -dp(3);
                bLp.rightMargin = dp(2);
                iconBox.addView(remBadgeRef, bLp);
            } else if (tabIdx == TAB_UPDATE) {
                updDotRef = new View(context);
                GradientDrawable dBg = new GradientDrawable();
                dBg.setShape(GradientDrawable.OVAL);
                dBg.setColor(Color.parseColor("#EF4444"));
                dBg.setStroke(dp(1), Color.WHITE);
                updDotRef.setBackground(dBg);
                updDotRef.setVisibility(GONE);
                LayoutParams dLp = new LayoutParams(
                        dp(8), dp(8), Gravity.TOP | Gravity.END);
                dLp.topMargin = -dp(1);
                dLp.rightMargin = dp(8);
                iconBox.addView(updDotRef, dLp);
            }

            iconViews[i] = icon;
            tabItem.addView(iconBox, new LinearLayout.LayoutParams(dp(44), dp(24)));

            TextView lbl = new TextView(context);
            lbl.setText(TAB_LABELS[i]);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            lbl.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lLp.topMargin = dp(2);
            tabItem.addView(lbl, lLp);
            labelViews[i] = lbl;
            tabContainers[i] = tabItem;

            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i < 3) itemLp.rightMargin = dp(2);
            tabsRow.addView(tabItem, itemLp);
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
        updateGlassShaders(getWidth(), getHeight());
        applyStyle();
        invalidate();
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

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateGlassShaders(w, h);
    }

    private void updateGlassShaders(int w, int h) {
        if (w <= 0 || h <= 0) return;

        if (darkMode) {
            // Smoked translucent obsidian liquid-glass gradient
            glassFillPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{
                            Color.argb(205, 22, 32, 54),  // Translucent frosted midnight top
                            Color.argb(226, 12, 18, 34)   // Deep smoked glass base
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
            // Subtle top specular light reflection across glass
            glassSheenPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h * 0.48f,
                    new int[]{
                            Color.argb(46, 255, 255, 255),
                            Color.argb(0, 255, 255, 255)
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
            // Luminous frosted rim (brighter along top-left light catch, softer at bottom)
            glassBorderPaint.setShader(new LinearGradient(
                    0f, 0f, w * 0.25f, h,
                    new int[]{
                            Color.argb(110, 226, 232, 240),
                            Color.argb(42, 148, 163, 184),
                            Color.argb(65, 96, 165, 250)
                    },
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP
            ));
        } else {
            // Frosted ice-white translucent liquid-glass gradient
            glassFillPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{
                            Color.argb(224, 255, 255, 255),
                            Color.argb(204, 241, 245, 249)
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
            glassSheenPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h * 0.45f,
                    new int[]{
                            Color.argb(140, 255, 255, 255),
                            Color.argb(0, 255, 255, 255)
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
            glassBorderPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{
                            Color.argb(235, 255, 255, 255),
                            Color.argb(48, 15, 23, 42)
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float inset = dpf(0.8f);
        float radius = h * 0.5f;
        capsuleRect.set(inset, inset, w - inset, h - inset);

        // 1. Translucent frosted glass body
        canvas.drawRoundRect(capsuleRect, radius, radius, glassFillPaint);

        // 2. Top glossy specular glass reflection band
        float sheenPad = dp(3);
        sheenRect.set(sheenPad, dpf(1.5f), w - sheenPad, h * 0.46f);
        canvas.drawRoundRect(sheenRect, radius * 0.7f, radius * 0.7f, glassSheenPaint);

        // 3. Light-catching glass border rim
        canvas.drawRoundRect(capsuleRect, radius, radius, glassBorderPaint);

        super.onDraw(canvas);
    }

    private void applyStyle() {
        int activeTint = Color.parseColor(darkMode ? "#93C5FD" : "#2563EB");
        int inactiveTint = Color.parseColor(darkMode ? "#94A3B8" : "#64748B");

        for (int i = 0; i < 4; i++) {
            boolean isActive = (i == activeTab);
            if (isActive) {
                GradientDrawable lensBg = new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        darkMode
                                ? new int[]{Color.argb(66, 96, 165, 250), Color.argb(38, 37, 99, 235)}
                                : new int[]{Color.argb(46, 37, 99, 235), Color.argb(26, 79, 70, 229)}
                );
                lensBg.setCornerRadius(dp(999));
                lensBg.setStroke(dp(1), darkMode
                        ? Color.argb(85, 147, 197, 253)
                        : Color.argb(55, 37, 99, 235));
                tabContainers[i].setBackground(lensBg);
            } else {
                tabContainers[i].setBackground(null);
            }

            iconViews[i].setIconState(isActive ? activeTint : inactiveTint, isActive);
            labelViews[i].setTextColor(isActive ? activeTint : inactiveTint);
            labelViews[i].setTypeface(isActive ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private float dpf(float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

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
                    TypedValue.COMPLEX_UNIT_DIP, 1.85f, context.getResources().getDisplayMetrics());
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
                fillPaint.setAlpha(45);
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
                fillPaint.setAlpha(45);
                c.drawPath(path, fillPaint);
                fillPaint.setAlpha(255);
            }
            c.drawPath(path, strokePaint);

            rect.set(w * 0.40f, h * 0.76f, w * 0.60f, h * 0.90f);
            c.drawArc(rect, 0f, 180f, false, strokePaint);
        }

        private void drawUpdateArrow(Canvas c, float w, float h) {
            rect.set(w * 0.14f, h * 0.14f, w * 0.86f, h * 0.86f);
            if (active) {
                fillPaint.setAlpha(40);
                c.drawOval(rect, fillPaint);
                fillPaint.setAlpha(255);
            }
            c.drawOval(rect, strokePaint);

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
                    fillPaint.setAlpha(45);
                    c.drawRoundRect(rect, r, r, fillPaint);
                    fillPaint.setAlpha(255);
                }
                c.drawRoundRect(rect, r, r, strokePaint);
            }
        }
    }
}
