package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.os.Build;
import android.os.Bundle;
import android.content.Context;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ScrollView;

/**
 * Wraps any bottom-sheet Dialog root view in a lightweight gesture container that supports
 * smooth, natural swipe-down-to-dismiss (from the top drag handle/header anywhere, or from
 * the sheet content whenever nested ScrollViews are already at the top).
 *
 * Pure Android SDK (minSdk 24), zero AndroidX dependencies.
 */
public final class BottomSheetDragHelper {

    private BottomSheetDragHelper() {
    }

    /**
     * Wraps {@code sheetContent} inside a swipe-to-dismiss container bound to {@code sheet}.
     * Also applies Android 15 (targetSdk 35) edge-to-edge bottom navigation-bar & IME insets
     * to {@code sheetContent} so pinned footers and bottom buttons are never clipped.
     *
     * @param sheet             The target bottom-sheet Dialog.
     * @param sheetContent      The visible rounded sheet view that slides downward with the finger.
     * @param matchParentHeight True when the Dialog window uses a fixed height (e.g. 80% screen),
     *                          false when the Dialog window uses WRAP_CONTENT.
     */
    public static FrameLayout wrap(Dialog sheet, View sheetContent, boolean matchParentHeight) {
        DraggableSheetContainer container = new DraggableSheetContainer(
                sheetContent.getContext(), sheet, sheetContent);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                matchParentHeight ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT
        );
        container.addView(sheetContent, lp);
        applyBottomSystemInsets(sheetContent, true);
        return container;
    }

    /**
     * Applies bottom system navigation-bar (and optionally IME keyboard) insets onto {@code target}
     * without accumulating across repeated inset dispatches. Safe for API 24-35.
     */
    @SuppressWarnings("deprecation")
    public static void applyBottomSystemInsets(View target, final boolean includeIme) {
        if (target == null) return;
        final int baseLeft = target.getPaddingLeft();
        final int baseTop = target.getPaddingTop();
        final int baseRight = target.getPaddingRight();
        final int baseBottom = target.getPaddingBottom();
        if (target instanceof ScrollView) {
            ((ScrollView) target).setClipToPadding(false);
        }
        target.setOnApplyWindowInsetsListener((v, insets) -> {
            if (insets == null) return null;
            int bottomInset;
            if (Build.VERSION.SDK_INT >= 30) {
                bottomInset = Api30InsetsHelper.getBottomInset(insets, includeIme);
            } else {
                bottomInset = Math.max(0, insets.getSystemWindowInsetBottom());
            }
            v.setPadding(baseLeft, baseTop, baseRight, baseBottom + bottomInset);
            return insets;
        });
        target.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                v.requestApplyInsets();
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
            }
        });
        if (target.isAttachedToWindow()) {
            target.requestApplyInsets();
        }
    }

    private static final class Api30InsetsHelper {
        static int getBottomInset(WindowInsets insets, boolean includeIme) {
            int mask = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout();
            if (includeIme) {
                mask |= WindowInsets.Type.ime();
            }
            return Math.max(0, insets.getInsets(mask).bottom);
        }
    }

    private static final class DraggableSheetContainer extends FrameLayout {

        private final Dialog sheet;
        private final View sheetContent;
        private final int touchSlop;
        private final int[] locBuf = new int[2];

        private VelocityTracker velocityTracker;
        private int activePointerId = MotionEvent.INVALID_POINTER_ID;
        private float downX;
        private float downY;
        private float downRawX;
        private float downRawY;
        private float dragStartY;
        private boolean isDragging = false;
        private boolean rejectedGesture = false;
        private boolean dismissing = false;

        DraggableSheetContainer(Context context, Dialog sheet, View sheetContent) {
            super(context);
            this.sheet = sheet;
            this.sheetContent = sheetContent;
            this.touchSlop = Math.max(dp(8), ViewConfiguration.get(context).getScaledTouchSlop());
            setClipChildren(false);
            setClipToPadding(false);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (dismissing) return true;

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    resetVelocityTracker();
                    velocityTracker = VelocityTracker.obtain();
                    velocityTracker.addMovement(ev);
                    activePointerId = ev.getPointerId(0);
                    downX = ev.getX(0);
                    downY = ev.getY(0);
                    downRawX = ev.getRawX();
                    downRawY = ev.getRawY();
                    dragStartY = downY;
                    isDragging = false;
                    rejectedGesture = false;
                    return false;

                case MotionEvent.ACTION_MOVE: {
                    if (velocityTracker != null) {
                        velocityTracker.addMovement(ev);
                    }
                    if (rejectedGesture) {
                        return false;
                    }
                    if (isDragging) {
                        return true;
                    }
                    int idx = ev.findPointerIndex(activePointerId);
                    if (idx < 0) return false;
                    float x = ev.getX(idx);
                    float y = ev.getY(idx);
                    float dx = x - downX;
                    float dy = y - downY;
                    // Reject if the user clearly intends horizontal swipe or upward scroll
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) >= Math.abs(dy)) {
                        rejectedGesture = true;
                        return false;
                    }
                    if (dy < -touchSlop) {
                        rejectedGesture = true;
                        return false;
                    }
                    if (dy > touchSlop && dy > Math.abs(dx) * 1.15f) {
                        if (!canAnyChildScrollUp(sheetContent, downRawX, downRawY)) {
                            isDragging = true;
                            dragStartY = y;
                            sheetContent.animate().cancel();
                            return true;
                        } else {
                            rejectedGesture = true;
                        }
                    }
                    return false;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    activePointerId = MotionEvent.INVALID_POINTER_ID;
                    isDragging = false;
                    rejectedGesture = false;
                    resetVelocityTracker();
                    return false;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (dismissing) return true;

            if (velocityTracker == null) {
                velocityTracker = VelocityTracker.obtain();
            }

            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    activePointerId = ev.getPointerId(0);
                    downX = ev.getX(0);
                    downY = ev.getY(0);
                    downRawX = ev.getRawX();
                    downRawY = ev.getRawY();
                    dragStartY = downY;
                    isDragging = false;
                    rejectedGesture = false;
                    return true;

                case MotionEvent.ACTION_POINTER_UP: {
                    int actionIdx = ev.getActionIndex();
                    if (ev.getPointerId(actionIdx) == activePointerId) {
                        int newIdx = (actionIdx == 0) ? 1 : 0;
                        if (newIdx < ev.getPointerCount()) {
                            activePointerId = ev.getPointerId(newIdx);
                            float curTranslation = sheetContent.getTranslationY();
                            dragStartY = ev.getY(newIdx) - curTranslation;
                            downX = ev.getX(newIdx);
                            downY = ev.getY(newIdx);
                        }
                    }
                    return true;
                }

                case MotionEvent.ACTION_MOVE: {
                    velocityTracker.addMovement(ev);
                    int idx = ev.findPointerIndex(activePointerId);
                    if (idx < 0) {
                        idx = 0;
                        activePointerId = ev.getPointerId(0);
                    }
                    float x = ev.getX(idx);
                    float y = ev.getY(idx);
                    if (!isDragging) {
                        float dx = x - downX;
                        float dy = y - downY;
                        if (dy > touchSlop && dy > Math.abs(dx) * 1.1f) {
                            isDragging = true;
                            dragStartY = y;
                            sheetContent.animate().cancel();
                        }
                    }
                    if (isDragging) {
                        float offset = Math.max(0f, y - dragStartY);
                        sheetContent.setTranslationY(offset);
                    }
                    return true;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    velocityTracker.addMovement(ev);
                    velocityTracker.computeCurrentVelocity(1000);
                    float vy = activePointerId != MotionEvent.INVALID_POINTER_ID
                            ? velocityTracker.getYVelocity(activePointerId)
                            : velocityTracker.getYVelocity();
                    resetVelocityTracker();

                    boolean wasDragging = isDragging;
                    activePointerId = MotionEvent.INVALID_POINTER_ID;
                    isDragging = false;
                    rejectedGesture = false;

                    if (!wasDragging) {
                        return true;
                    }

                    float currentDy = sheetContent.getTranslationY();
                    float sheetHeight = Math.max(sheetContent.getHeight(), dp(260));
                    float dismissDistance = Math.min(dp(96), Math.max(dp(64), sheetHeight * 0.22f));
                    boolean isUp = (ev.getActionMasked() == MotionEvent.ACTION_UP);
                    boolean shouldDismiss = isUp && (currentDy >= dismissDistance || (vy > 900f && currentDy >= dp(26)));

                    if (shouldDismiss) {
                        animateDismiss(sheetHeight);
                    } else {
                        sheetContent.animate()
                                .translationY(0f)
                                .setDuration(200L)
                                .setInterpolator(new DecelerateInterpolator(1.6f))
                                .start();
                    }
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }

        private void animateDismiss(float sheetHeight) {
            if (dismissing) return;
            dismissing = true;
            sheetContent.animate().cancel();
            sheetContent.animate()
                    .translationY(sheetHeight + dp(24))
                    .setDuration(180L)
                    .setInterpolator(new DecelerateInterpolator(1.2f))
                    .withEndAction(() -> {
                        try {
                            if (sheet != null && sheet.isShowing()) {
                                sheet.dismiss();
                            }
                        } catch (Throwable ignored) {
                        }
                    })
                    .start();
        }

        private boolean canAnyChildScrollUp(View v, float rawX, float rawY) {
            if (v == null || v.getVisibility() != View.VISIBLE) return false;
            v.getLocationOnScreen(locBuf);
            if (rawX < locBuf[0] || rawX > locBuf[0] + v.getWidth()
                    || rawY < locBuf[1] || rawY > locBuf[1] + v.getHeight()) {
                return false;
            }
            if (v instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) v;
                for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                    if (canAnyChildScrollUp(vg.getChildAt(i), rawX, rawY)) {
                        return true;
                    }
                }
            }
            return v.canScrollVertically(-1);
        }

        private void resetVelocityTracker() {
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            resetVelocityTracker();
            sheetContent.animate().cancel();
            super.onDetachedFromWindow();
        }

        private int dp(int value) {
            return Math.round(TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
        }
    }

    /** Automatically dismisses {@code dialog} if its host Activity is destroyed (prevents WindowLeaked). */
    public static void bindAutoDismissOnDestroy(Activity activity, Dialog dialog) {
        if (activity == null || dialog == null) return;
        final Application app = activity.getApplication();
        if (app == null) return;
        final Application.ActivityLifecycleCallbacks cb = new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityResumed(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override
            public void onActivityDestroyed(Activity a) {
                if (a == activity) {
                    try {
                        if (dialog.isShowing()) dialog.dismiss();
                    } catch (Throwable ignored) {
                    }
                    try {
                        app.unregisterActivityLifecycleCallbacks(this);
                    } catch (Throwable ignored) {
                    }
                }
            }
        };
        app.registerActivityLifecycleCallbacks(cb);
        try {
            dialog.setOnCancelListener(d -> {
                try { app.unregisterActivityLifecycleCallbacks(cb); } catch (Throwable ignored) {}
            });
            // Chain cleanup via window decor detach so existing onDismissListeners are never overwritten!
            android.view.Window w = dialog.getWindow();
            if (w != null && w.getDecorView() != null) {
                w.getDecorView().addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(android.view.View v) {}
                    @Override public void onViewDetachedFromWindow(android.view.View v) {
                        v.removeOnAttachStateChangeListener(this);
                        try { app.unregisterActivityLifecycleCallbacks(cb); } catch (Throwable ignored) {}
                    }
                });
            }
        } catch (Throwable ignored) {
        }
    }
}
