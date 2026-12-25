package io.github.ptuucd.hyjquiz;

import android.animation.ValueAnimator;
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
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Floating translucent Liquid-Glass bottom navigation dock with:
 * - Translucent frosted glass capsule body (content subtly shows through as you scroll!)
 * - Directional light-refracting glass rim stroke & upper specular sheen highlight
 * - Interactive sliding glass lens pill: tap OR slide your finger horizontally across
 *   the bottom bar to smoothly glide the glowing lens between tabs with haptic feedback!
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

    // Pre-allocated glass surface & sliding lens paints
    private final Paint glassFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glassBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lensFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lensBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lensSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF capsuleRect = new RectF();
    private final RectF sheenRect = new RectF();
    private final RectF lensRect = new RectF();
    private final RectF lensSheenRect = new RectF();

    private int activeTab = TAB_HOME;
    private int highlightedTab = TAB_HOME;
    private float lensPos = 0f; // Continuous 0.0 .. 3.0 index for smooth glide
    private ValueAnimator lensAnim;

    // Interactive horizontal finger-slide state
    private final int touchSlop;
    private boolean isDragging = false;
    private float downX = 0f;
    private float downY = 0f;
    private int downTab = TAB_HOME;
    private float dragStretch = 0f; // Subtle plump/brighten feedback while sliding finger

    private boolean darkMode = false;
    private OnTabSelectedListener listener;

    private static final String[] TAB_LABELS = {"首頁", "提醒", "檢查更新", "工具"};

    public NativeNavBarView(Context context) {
        super(context);
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        setElevation(dp(12));
        setClickable(true);

        touchSlop = Math.max(dp(8), ViewConfiguration.get(context).getScaledTouchSlop() / 2);

        glassFillPaint.setStyle(Paint.Style.FILL);
        glassSheenPaint.setStyle(Paint.Style.FILL);
        glassBorderPaint.setStyle(Paint.Style.STROKE);
        glassBorderPaint.setStrokeWidth(dpf(1.2f));

        lensFillPaint.setStyle(Paint.Style.FILL);
        lensBorderPaint.setStyle(Paint.Style.STROKE);
        lensBorderPaint.setStrokeWidth(dpf(1.1f));
        lensSheenPaint.setStyle(Paint.Style.FILL);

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
            tabItem.setClickable(false);
            tabItem.setFocusable(false);
            tabItem.setPadding(dp(4), dp(5), dp(4), dp(5));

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
        this.highlightedTab = index;
        animateLensTo(index, 220L);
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
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        // Handle all taps and horizontal drags cleanly at dock level so finger slides never break
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int w = getWidth();
        if (w <= 0) return true;

        float x = ev.getX();
        float y = ev.getY();

        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelLensAnim();
                downX = x;
                downY = y;
                downTab = xToTabIndex(x);
                isDragging = false;
                dragStretch = 0f;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                float dx = x - downX;
                if (!isDragging && Math.abs(dx) >= touchSlop) {
                    isDragging = true;
                }
                if (isDragging) {
                    dragStretch = 1f;
                    float targetPos = xToContinuousPos(x);
                    lensPos = targetPos;
                    int hovered = Math.max(0, Math.min(3, Math.round(targetPos)));
                    if (hovered != highlightedTab) {
                        highlightedTab = hovered;
                        applyStyle();
                        try {
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        } catch (Throwable ignored) {
                        }
                    }
                    invalidate();
                }
                return true;

            case MotionEvent.ACTION_UP: {
                int targetTab;
                if (isDragging) {
                    int nearest = Math.max(0, Math.min(3, Math.round(lensPos)));
                    float totalDx = x - downX;
                    // Support quick short swipe left/right even if finger didn't cross full tab width
                    if (nearest == downTab && Math.abs(totalDx) >= dp(26)) {
                        targetTab = Math.max(0, Math.min(3, downTab + (totalDx > 0 ? 1 : -1)));
                    } else {
                        targetTab = nearest;
                    }
                } else {
                    if (y < -touchSlop || y > getHeight() + touchSlop || x < -touchSlop || x > w + touchSlop) {
                        isDragging = false;
                        dragStretch = 0f;
                        highlightedTab = activeTab;
                        applyStyle();
                        animateLensTo(activeTab, 180L);
                        return true;
                    }
                    targetTab = xToTabIndex(x);
                }
                isDragging = false;
                dragStretch = 0f;
                selectAndTrigger(targetTab);
                return true;
            }

            case MotionEvent.ACTION_CANCEL:
                isDragging = false;
                dragStretch = 0f;
                highlightedTab = activeTab;
                applyStyle();
                animateLensTo(activeTab, 180L);
                return true;
        }
        return super.onTouchEvent(ev);
    }

    private void selectAndTrigger(int targetTab) {
        if (targetTab < 0 || targetTab >= 4) return;
        highlightedTab = targetTab;
        applyStyle();
        animateLensTo(targetTab, 210L);

        View tabView = tabContainers[targetTab];
        if (tabView != null) {
            tabView.animate().scaleX(0.93f).scaleY(0.93f).setDuration(70).withEndAction(() ->
                    tabView.animate().scaleX(1f).scaleY(1f).setDuration(130).start()).start();
        }
        if (listener != null) {
            listener.onTabSelected(targetTab);
        }
    }

    private float xToContinuousPos(float x) {
        float pad = dp(8);
        float innerW = Math.max(1f, getWidth() - pad * 2f);
        float slotW = innerW / 4f;
        float pos = (x - pad - slotW * 0.5f) / slotW;
        return Math.max(0f, Math.min(3f, pos));
    }

    private int xToTabIndex(float x) {
        float pad = dp(8);
        float innerW = Math.max(1f, getWidth() - pad * 2f);
        int idx = (int) ((x - pad) / (innerW / 4f));
        return Math.max(0, Math.min(3, idx));
    }

    private void animateLensTo(int targetIndex, long durationMs) {
        cancelLensAnim();
        float start = lensPos;
        float end = (float) targetIndex;
        if (Math.abs(end - start) < 0.002f) {
            lensPos = end;
            invalidate();
            return;
        }
        lensAnim = ValueAnimator.ofFloat(start, end);
        lensAnim.setDuration(durationMs);
        lensAnim.setInterpolator(new DecelerateInterpolator(1.6f));
        lensAnim.addUpdateListener(a -> {
            lensPos = (Float) a.getAnimatedValue();
            invalidate();
        });
        lensAnim.start();
    }

    private void cancelLensAnim() {
        if (lensAnim != null) {
            lensAnim.cancel();
            lensAnim = null;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelLensAnim();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateGlassShaders(w, h);
    }

    private void updateGlassShaders(int w, int h) {
        if (w <= 0 || h <= 0) return;

        if (darkMode) {
            glassFillPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{
                            Color.argb(208, 22, 32, 54),
                            Color.argb(230, 12, 18, 34)
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
            glassSheenPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h * 0.48f,
                    new int[]{
                            Color.argb(46, 255, 255, 255),
                            Color.argb(0, 255, 255, 255)
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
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
            lensFillPaint.setShader(new LinearGradient(
                    0f, dp(6), 0f, h - dp(6),
                    new int[]{
                            Color.argb(82, 96, 165, 250),
                            Color.argb(44, 37, 99, 235)
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
            lensBorderPaint.setColor(Color.argb(110, 147, 197, 253));
            lensSheenPaint.setShader(new LinearGradient(
                    0f, dp(6), 0f, h * 0.5f,
                    new int[]{Color.argb(58, 255, 255, 255), Color.argb(0, 255, 255, 255)},
                    null,
                    Shader.TileMode.CLAMP
            ));
        } else {
            glassFillPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[]{
                            Color.argb(226, 255, 255, 255),
                            Color.argb(206, 241, 245, 249)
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
            lensFillPaint.setShader(new LinearGradient(
                    0f, dp(6), 0f, h - dp(6),
                    new int[]{
                            Color.argb(54, 37, 99, 235),
                            Color.argb(30, 79, 70, 229)
                    },
                    null,
                    Shader.TileMode.CLAMP
            ));
            lensBorderPaint.setColor(Color.argb(72, 37, 99, 235));
            lensSheenPaint.setShader(new LinearGradient(
                    0f, dp(6), 0f, h * 0.5f,
                    new int[]{Color.argb(115, 255, 255, 255), Color.argb(0, 255, 255, 255)},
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

        // 3. Smoothly sliding Liquid-Glass Active Lens Pill
        float padH = dp(8);
        float padV = dp(6) - dragStretch * dpf(1.5f);
        float innerW = w - padH * 2f;
        float slotW = innerW / 4f;
        float extraW = dragStretch * dpf(4f);
        float lensLeft = padH + lensPos * slotW - extraW * 0.5f;
        float lensRight = lensLeft + slotW + extraW;
        if (lensLeft < padH - dpf(2f)) {
            lensLeft = padH - dpf(2f);
            lensRight = lensLeft + slotW + extraW;
        }
        if (lensRight > w - padH + dpf(2f)) {
            lensRight = w - padH + dpf(2f);
            lensLeft = lensRight - slotW - extraW;
        }
        lensRect.set(lensLeft, padV, lensRight, h - padV);
        float lensRadius = lensRect.height() * 0.5f;
        canvas.drawRoundRect(lensRect, lensRadius, lensRadius, lensFillPaint);

        lensSheenRect.set(lensLeft + dp(4), padV + dpf(1f), lensRight - dp(4), padV + lensRect.height() * 0.46f);
        canvas.drawRoundRect(lensSheenRect, lensRadius * 0.65f, lensRadius * 0.65f, lensSheenPaint);
        canvas.drawRoundRect(lensRect, lensRadius, lensRadius, lensBorderPaint);

        // 4. Outer light-catching glass border rim
        canvas.drawRoundRect(capsuleRect, radius, radius, glassBorderPaint);

        super.onDraw(canvas);
    }

    private void applyStyle() {
        int activeTint = Color.parseColor(darkMode ? "#93C5FD" : "#2563EB");
        int inactiveTint = Color.parseColor(darkMode ? "#94A3B8" : "#64748B");

        for (int i = 0; i < 4; i++) {
            boolean isHighlighted = (i == highlightedTab);
            iconViews[i].setIconState(isHighlighted ? activeTint : inactiveTint, isHighlighted);
            labelViews[i].setTextColor(isHighlighted ? activeTint : inactiveTint);
            labelViews[i].setTypeface(isHighlighted ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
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
