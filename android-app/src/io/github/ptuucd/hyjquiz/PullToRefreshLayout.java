package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Lightweight, dependency-free Material-style pull-to-refresh container for WebView.
 * Uses only API 21+ platform classes for maximum compatibility and minimal APK size.
 */
public class PullToRefreshLayout extends FrameLayout {

    public interface OnRefreshListener {
        void onRefresh();
    }

    public interface CanScrollUpCallback {
        boolean canScrollUp();
    }

    private static final float DRAG_RESISTANCE = 0.45f;
    private static final long SAFETY_TIMEOUT_MS = 10000L;

    private final int touchSlop;
    private final float triggerDistance;
    private final float maxPullDistance;
    private final float hiddenOffsetY;
    private final float restingOffsetY;

    private final LinearLayout indicatorPill;
    private final SpinnerView spinnerView;
    private final TextView statusLabel;

    private OnRefreshListener onRefreshListener;
    private CanScrollUpCallback canScrollUpCallback;

    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private float downX = 0f;
    private float downY = 0f;
    private float currentDrag = 0f;
    private boolean isDragging = false;
    private boolean isRefreshing = false;
    private boolean reachedThreshold = false;

    private final Runnable timeoutRunnable = () -> setRefreshing(false);

    public PullToRefreshLayout(Context context) {
        super(context);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        triggerDistance = dp(76);
        maxPullDistance = dp(116);
        hiddenOffsetY = -dp(64);
        restingOffsetY = dp(16);

        // Floating rounded pill indicator
        indicatorPill = new LinearLayout(context);
        indicatorPill.setOrientation(LinearLayout.HORIZONTAL);
        indicatorPill.setGravity(Gravity.CENTER_VERTICAL);
        indicatorPill.setPadding(dp(14), dp(9), dp(16), dp(9));
        indicatorPill.setElevation(dp(6));

        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.WHITE);
        pillBg.setCornerRadius(dp(999));
        pillBg.setStroke(dp(1), Color.parseColor("#E2E8F0"));
        indicatorPill.setBackground(pillBg);

        spinnerView = new SpinnerView(context);
        LinearLayout.LayoutParams spinLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        spinLp.rightMargin = dp(8);
        indicatorPill.addView(spinnerView, spinLp);

        statusLabel = new TextView(context);
        statusLabel.setText("下拉重新整理");
        statusLabel.setTextColor(Color.parseColor("#1E293B"));
        statusLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusLabel.setTypeface(Typeface.DEFAULT_BOLD);
        indicatorPill.addView(statusLabel);

        indicatorPill.setTranslationY(hiddenOffsetY);
        indicatorPill.setAlpha(0f);
        indicatorPill.setVisibility(View.GONE);

        LayoutParams pillParams = new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        super.addView(indicatorPill, pillParams);
    }

    public void setContentView(View child) {
        // Insert content below the floating indicator pill
        super.addView(child, 0, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        indicatorPill.bringToFront();
    }

    public void setOnRefreshListener(OnRefreshListener listener) {
        this.onRefreshListener = listener;
    }

    public void setCanScrollUpCallback(CanScrollUpCallback callback) {
        this.canScrollUpCallback = callback;
    }

    public void setDarkMode(boolean dark) {
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(Color.parseColor(dark ? "#131B2E" : "#FFFFFF"));
        pillBg.setCornerRadius(dp(999));
        pillBg.setStroke(dp(1), dark ? Color.argb(38, 226, 232, 240) : Color.parseColor("#E2E8F0"));
        indicatorPill.setBackground(pillBg);
        statusLabel.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#1E293B"));
    }

    public boolean isRefreshing() {
        return isRefreshing;
    }

    public void setRefreshing(boolean refreshing) {
        removeCallbacks(timeoutRunnable);
        if (refreshing) {
            isRefreshing = true;
            isDragging = false;
            indicatorPill.animate().cancel();
            indicatorPill.setVisibility(View.VISIBLE);
            statusLabel.setText("正在重新整理...");
            spinnerView.setSpinning(true);
            indicatorPill.animate()
                    .translationY(restingOffsetY)
                    .alpha(1f)
                    .setDuration(180)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
            postDelayed(timeoutRunnable, SAFETY_TIMEOUT_MS);
        } else {
            isRefreshing = false;
            isDragging = false;
            currentDrag = 0f;
            reachedThreshold = false;
            spinnerView.setSpinning(false);
            if (indicatorPill.getVisibility() == View.VISIBLE) {
                indicatorPill.animate().cancel();
                indicatorPill.animate()
                        .translationY(hiddenOffsetY)
                        .alpha(0f)
                        .setDuration(200)
                        .setInterpolator(new DecelerateInterpolator())
                        .withEndAction(() -> {
                            if (!isRefreshing && !isDragging) {
                                indicatorPill.setVisibility(View.GONE);
                            }
                        })
                        .start();
            }
        }
    }

    private boolean canChildScrollUp() {
        return canScrollUpCallback != null && canScrollUpCallback.canScrollUp();
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!isEnabled() || isRefreshing) {
            return false;
        }

        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                activePointerId = ev.getPointerId(0);
                downX = ev.getX();
                downY = ev.getY();
                isDragging = false;
                reachedThreshold = false;
                currentDrag = 0f;
                return false;

            case MotionEvent.ACTION_POINTER_DOWN:
                // Never intercept multi-touch (pinch-to-zoom)
                isDragging = false;
                return false;

            case MotionEvent.ACTION_MOVE: {
                if (ev.getPointerCount() > 1 || activePointerId == MotionEvent.INVALID_POINTER_ID) {
                    return false;
                }
                int idx = ev.findPointerIndex(activePointerId);
                if (idx < 0) return false;

                float dx = ev.getX(idx) - downX;
                float dy = ev.getY(idx) - downY;

                // Only intercept a clear, vertical downward pull while strictly at the top
                if (dy > touchSlop && dy > Math.abs(dx) * 1.5f && !canChildScrollUp()) {
                    isDragging = true;
                    downY = ev.getY(idx);
                    indicatorPill.animate().cancel();
                    indicatorPill.setVisibility(View.VISIBLE);
                    statusLabel.setText("下拉重新整理");
                    spinnerView.setSpinning(false);
                    return true;
                }
                return false;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                isDragging = false;
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                return false;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (!isDragging || isRefreshing) {
            return super.onTouchEvent(ev);
        }

        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_MOVE: {
                int idx = ev.findPointerIndex(activePointerId);
                if (idx < 0) {
                    finishDrag(false);
                    return false;
                }
                float rawDy = ev.getY(idx) - downY;
                if (rawDy <= 0f) {
                    currentDrag = 0f;
                    updateIndicatorForDrag(0f);
                } else {
                    currentDrag = Math.min(maxPullDistance, rawDy * DRAG_RESISTANCE);
                    updateIndicatorForDrag(currentDrag);
                }
                return true;
            }

            case MotionEvent.ACTION_POINTER_UP: {
                int pointerIndex = ev.getActionIndex();
                int pointerId = ev.getPointerId(pointerIndex);
                if (pointerId == activePointerId) {
                    int newIndex = pointerIndex == 0 ? 1 : 0;
                    if (newIndex < ev.getPointerCount()) {
                        activePointerId = ev.getPointerId(newIndex);
                        downY = ev.getY(newIndex) - (currentDrag / DRAG_RESISTANCE);
                    }
                }
                return true;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                finishDrag(action == MotionEvent.ACTION_UP);
                return true;
        }
        return super.onTouchEvent(ev);
    }

    private void updateIndicatorForDrag(float drag) {
        float progress = Math.max(0f, Math.min(1f, drag / triggerDistance));
        float translateY = hiddenOffsetY + (restingOffsetY - hiddenOffsetY + dp(22)) * progress;
        indicatorPill.setTranslationY(translateY);
        indicatorPill.setAlpha(Math.min(1f, progress * 1.35f));
        spinnerView.setProgress(progress);

        boolean nowReady = drag >= triggerDistance;
        if (nowReady != reachedThreshold) {
            reachedThreshold = nowReady;
            if (nowReady) {
                statusLabel.setText("放開立即重新整理");
                try {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                } catch (Throwable ignored) {
                }
            } else {
                statusLabel.setText("下拉重新整理");
            }
        }
    }

    private void finishDrag(boolean allowTrigger) {
        boolean shouldTrigger = allowTrigger && currentDrag >= triggerDistance;
        isDragging = false;
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        currentDrag = 0f;
        reachedThreshold = false;

        if (shouldTrigger && onRefreshListener != null) {
            setRefreshing(true);
            onRefreshListener.onRefresh();
        } else {
            setRefreshing(false);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(timeoutRunnable);
        indicatorPill.animate().cancel();
        spinnerView.setSpinning(false);
        super.onDetachedFromWindow();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    /**
     * Minimal custom vector-drawn Material arc spinner (zero drawable/asset overhead).
     */
    private static final class SpinnerView extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private float progress = 0f;
        private boolean spinning = false;
        private long spinStartMs = 0L;

        SpinnerView(Context context) {
            super(context);
            float stroke = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 2.4f, context.getResources().getDisplayMetrics());

            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(stroke);
            trackPaint.setColor(Color.parseColor("#DBEAFE"));

            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeWidth(stroke);
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
            arcPaint.setColor(Color.parseColor("#2563EB"));
        }

        void setProgress(float p) {
            progress = Math.max(0f, Math.min(1f, p));
            invalidate();
        }

        void setSpinning(boolean spin) {
            if (spinning == spin) return;
            spinning = spin;
            if (spin) {
                spinStartMs = SystemClock.uptimeMillis();
                postInvalidateOnAnimation();
            } else {
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float pad = arcPaint.getStrokeWidth();
            oval.set(pad, pad, getWidth() - pad, getHeight() - pad);

            canvas.drawOval(oval, trackPaint);

            if (spinning) {
                long elapsed = SystemClock.uptimeMillis() - spinStartMs;
                float angle = (elapsed % 850L) * (360f / 850f);
                canvas.drawArc(oval, angle - 90f, 250f, false, arcPaint);
                postInvalidateOnAnimation();
            } else {
                float sweep = 30f + 270f * progress;
                float startAngle = -90f + progress * 140f;
                canvas.drawArc(oval, startAngle, sweep, false, arcPaint);
            }
        }
    }
}
