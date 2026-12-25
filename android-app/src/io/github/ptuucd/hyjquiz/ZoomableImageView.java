package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.ViewParent;
import android.widget.ImageView;

/**
 * Lightweight native pinch-to-zoom, pan, and double-tap ImageView for inspecting
 * blackboard and exam mistake photos in full detail (API 24+, zero external dependencies).
 */
public class ZoomableImageView extends ImageView {

    private static final float MIN_ZOOM = 1.0f;
    private static final float MAX_ZOOM = 4.5f;
    private static final float DOUBLE_TAP_ZOOM = 2.5f;

    private final Matrix matrix = new Matrix();
    private final float[] matrixValues = new float[9];

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    private float baseScale = 1.0f;
    private float currentZoom = 1.0f;

    private float lastTouchX = 0f;
    private float lastTouchY = 0f;
    private boolean dragging = false;
    private boolean initialized = false;

    public ZoomableImageView(Context context) {
        super(context);
        setScaleType(ScaleType.MATRIX);

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float scaleFactor = detector.getScaleFactor();
                if (Float.isNaN(scaleFactor) || Float.isInfinite(scaleFactor) || scaleFactor <= 0f) {
                    return true;
                }
                float targetZoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, currentZoom * scaleFactor));
                float appliedFactor = targetZoom / currentZoom;
                currentZoom = targetZoom;

                matrix.postScale(appliedFactor, appliedFactor, detector.getFocusX(), detector.getFocusY());
                clampAndApplyMatrix();
                return true;
            }
        });
        scaleDetector.setQuickScaleEnabled(false);

        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (currentZoom > 1.15f) {
                    fitImageToView();
                } else {
                    float factor = DOUBLE_TAP_ZOOM / currentZoom;
                    currentZoom = DOUBLE_TAP_ZOOM;
                    matrix.postScale(factor, factor, e.getX(), e.getY());
                    clampAndApplyMatrix();
                }
                return true;
            }
        });
    }

    @Override
    public void setImageBitmap(Bitmap bm) {
        super.setImageBitmap(bm);
        initialized = false;
        post(this::fitImageToView);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            fitImageToView();
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (!initialized && getWidth() > 0 && getHeight() > 0) {
            fitImageToView();
        }
    }

    public void resetZoom() {
        fitImageToView();
    }

    private void fitImageToView() {
        Drawable d = getDrawable();
        int viewW = getWidth();
        int viewH = getHeight();
        if (d == null || viewW <= 0 || viewH <= 0) return;

        int imgW = d.getIntrinsicWidth();
        int imgH = d.getIntrinsicHeight();
        if (imgW <= 0 || imgH <= 0) return;

        float scaleX = (float) viewW / imgW;
        float scaleY = (float) viewH / imgH;
        baseScale = Math.min(scaleX, scaleY);
        currentZoom = MIN_ZOOM;

        float dx = (viewW - imgW * baseScale) * 0.5f;
        float dy = (viewH - imgH * baseScale) * 0.5f;

        matrix.reset();
        matrix.postScale(baseScale, baseScale);
        matrix.postTranslate(dx, dy);
        setImageMatrix(matrix);
        initialized = true;
    }

    private void clampAndApplyMatrix() {
        Drawable d = getDrawable();
        int viewW = getWidth();
        int viewH = getHeight();
        if (d == null || viewW <= 0 || viewH <= 0) return;

        matrix.getValues(matrixValues);
        float transX = matrixValues[Matrix.MTRANS_X];
        float transY = matrixValues[Matrix.MTRANS_Y];
        float scaleX = matrixValues[Matrix.MSCALE_X];
        float scaleY = matrixValues[Matrix.MSCALE_Y];

        float contentW = d.getIntrinsicWidth() * scaleX;
        float contentH = d.getIntrinsicHeight() * scaleY;

        float fixX = 0f;
        if (contentW <= viewW) {
            fixX = (viewW - contentW) * 0.5f - transX;
        } else {
            if (transX > 0f) fixX = -transX;
            else if (transX + contentW < viewW) fixX = viewW - (transX + contentW);
        }

        float fixY = 0f;
        if (contentH <= viewH) {
            fixY = (viewH - contentH) * 0.5f - transY;
        } else {
            if (transY > 0f) fixY = -transY;
            else if (transY + contentH < viewH) fixY = viewH - (transY + contentH);
        }

        if (fixX != 0f || fixY != 0f) {
            matrix.postTranslate(fixX, fixY);
        }
        setImageMatrix(matrix);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (getDrawable() == null) return super.onTouchEvent(event);

        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);

        ViewParent parent = getParent();
        if (parent != null && (currentZoom > 1.02f || event.getPointerCount() > 1)) {
            parent.requestDisallowInterceptTouchEvent(true);
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                dragging = true;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                dragging = false;
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerCount() == 2) {
                    int remainingIdx = event.getActionIndex() == 0 ? 1 : 0;
                    lastTouchX = event.getX(remainingIdx);
                    lastTouchY = event.getY(remainingIdx);
                    dragging = true;
                } else {
                    dragging = false;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (dragging && !scaleDetector.isInProgress() && event.getPointerCount() == 1 && currentZoom > 1.02f) {
                    float dx = event.getX() - lastTouchX;
                    float dy = event.getY() - lastTouchY;
                    matrix.postTranslate(dx, dy);
                    clampAndApplyMatrix();
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                } else if (event.getPointerCount() == 1) {
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                break;
        }
        return true;
    }
}
