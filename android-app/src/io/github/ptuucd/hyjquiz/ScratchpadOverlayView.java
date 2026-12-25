package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Translucent floating finger-drawing scratchpad overlay tailored for EE/Math/Digital Logic
 * quizzes (Karnaugh maps, binary conversions, circuit formulas):
 * - Smooth quadratic Bezier ink strokes
 * - 3 canvas backdrop modes: Transparent Overlay (read question underneath), Graph Grid (24dp),
 *   and Clean Paper/Chalkboard
 * - 4 high-contrast ink colors, thin/thick pen toggle, undo, clear, and non-destructive minimize
 */
public class ScratchpadOverlayView extends FrameLayout {

    public interface OnCloseListener {
        void onClose();
    }

    public interface OnCaptureListener {
        void onCaptureMistake();
    }

    private static final int BG_TRANSPARENT = 0;
    private static final int BG_GRID = 1;
    private static final int BG_PAPER = 2;

    private static final String[] BG_LABELS = {"透視題目", "方格紙", "專注板"};

    // Ink palette indices: 0=auto black/white, 1=electric blue, 2=crimson red, 3=amber gold
    private static final int[] LIGHT_INK_COLORS = {
            0xFF0F172A, 0xFF2563EB, 0xFFEF4444, 0xFFD97706
    };
    private static final int[] DARK_INK_COLORS = {
            0xFFF8FAFC, 0xFF60A5FA, 0xFFF87171, 0xFFFACC15
    };

    private static final class Stroke {
        final Path path;
        final int colorIndex;
        final float widthPx;

        Stroke(Path path, int colorIndex, float widthPx) {
            this.path = path;
            this.colorIndex = colorIndex;
            this.widthPx = widthPx;
        }
    }

    private final DrawingCanvasView canvasView;
    private final LinearLayout topPill;
    private final TextView modeTitleTv;
    private final TextView topCloseBtn;
    private final LinearLayout toolbar;
    private final View[] swatchViews = new View[4];
    private final TextView penSizeBtn;
    private final TextView bgModeBtn;
    private final TextView undoBtn;
    private final TextView clearBtn;
    private final TextView captureBtn;
    private final TextView doneBtn;

    private boolean darkMode = false;
    private int selectedColorIndex = 1; // Electric blue by default (pops over both white & dark quiz text!)
    private boolean thickPen = false;
    private int bgMode = BG_GRID; // Start on translucent graph grid (ideal for Karnaugh maps & binary!)
    private OnCloseListener closeListener;
    private OnCaptureListener captureListener;

    public ScratchpadOverlayView(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);

        // 1. Fullscreen drawing canvas
        canvasView = new DrawingCanvasView(context);
        addView(canvasView, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Top floating status pill ("✍️ 草稿板・方格紙" + "收起")
        topPill = new LinearLayout(context);
        topPill.setOrientation(LinearLayout.HORIZONTAL);
        topPill.setGravity(Gravity.CENTER_VERTICAL);
        topPill.setPadding(dp(14), dp(8), dp(10), dp(8));
        topPill.setElevation(dp(8));
        topPill.setClickable(true);

        modeTitleTv = new TextView(context);
        modeTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        modeTitleTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams mtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mtLp.rightMargin = dp(10);
        topPill.addView(modeTitleTv, mtLp);

        topCloseBtn = new TextView(context);
        topCloseBtn.setText("收起 ✕");
        topCloseBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        topCloseBtn.setTypeface(Typeface.DEFAULT_BOLD);
        topCloseBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        topCloseBtn.setOnClickListener(v -> {
            if (closeListener != null) closeListener.onClose();
        });
        topPill.addView(topCloseBtn);

        LayoutParams topLp = new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        topLp.topMargin = dp(12);
        addView(topPill, topLp);

        // 3. Bottom floating glass toolbar
        toolbar = new LinearLayout(context);
        toolbar.setOrientation(LinearLayout.VERTICAL);
        toolbar.setPadding(dp(12), dp(10), dp(12), dp(10));
        toolbar.setElevation(dp(12));
        toolbar.setClickable(true);

        // Row 1: 4 ink swatches + pen thickness + canvas background mode
        LinearLayout row1 = new LinearLayout(context);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            View swatch = new View(context);
            swatch.setOnClickListener(v -> {
                selectedColorIndex = idx;
                refreshToolbarStyle();
            });
            swatchViews[i] = swatch;
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(28), dp(28));
            sLp.rightMargin = dp(9);
            row1.addView(swatch, sLp);
        }

        View spacer = new View(context);
        row1.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        penSizeBtn = createToolChip(context);
        penSizeBtn.setOnClickListener(v -> {
            thickPen = !thickPen;
            refreshToolbarStyle();
        });
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        psLp.rightMargin = dp(6);
        row1.addView(penSizeBtn, psLp);

        bgModeBtn = createToolChip(context);
        bgModeBtn.setOnClickListener(v -> {
            bgMode = (bgMode + 1) % 3;
            refreshToolbarStyle();
            canvasView.invalidate();
        });
        row1.addView(bgModeBtn);

        toolbar.addView(row1, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Row 2: Undo / Clear / Save Mistake / Done
        LinearLayout row2 = new LinearLayout(context);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2Lp.topMargin = dp(8);

        undoBtn = createToolChip(context);
        undoBtn.setText("↶ 復原");
        undoBtn.setGravity(Gravity.CENTER);
        undoBtn.setOnClickListener(v -> canvasView.undo());
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f);
        uLp.rightMargin = dp(5);
        row2.addView(undoBtn, uLp);

        clearBtn = createToolChip(context);
        clearBtn.setText("🗑️ 清空");
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setOnClickListener(v -> {
            canvasView.clear();
            Toast.makeText(getContext(), "已清空草稿板", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f);
        clLp.rightMargin = dp(5);
        row2.addView(clearBtn, clLp);

        captureBtn = createToolChip(context);
        captureBtn.setText("📸 存錯題");
        captureBtn.setGravity(Gravity.CENTER);
        captureBtn.setOnClickListener(v -> {
            if (captureListener != null) captureListener.onCaptureMistake();
        });
        LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f);
        capLp.rightMargin = dp(5);
        row2.addView(captureBtn, capLp);

        doneBtn = createToolChip(context);
        doneBtn.setText("✓ 收起");
        doneBtn.setGravity(Gravity.CENTER);
        doneBtn.setOnClickListener(v -> {
            if (closeListener != null) closeListener.onClose();
        });
        row2.addView(doneBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.95f));

        toolbar.addView(row2, r2Lp);

        LayoutParams barLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        barLp.leftMargin = dp(14);
        barLp.rightMargin = dp(14);
        barLp.bottomMargin = dp(12);
        addView(toolbar, barLp);

        refreshToolbarStyle();
    }

    public void setOnCloseListener(OnCloseListener listener) {
        this.closeListener = listener;
    }

    public void setOnCaptureListener(OnCaptureListener listener) {
        this.captureListener = listener;
    }

    /**
     * Draws ONLY the scratchpad canvas (grid/ink strokes) without floating toolbars,
     * for clean composite screenshots saved to the Mistake Photo Vault.
     */
    public void drawCanvasOnly(Canvas canvas) {
        if (canvas == null || canvasView == null) return;
        canvasView.draw(canvas);
    }

    public void setDarkMode(boolean dark) {
        this.darkMode = dark;
        refreshToolbarStyle();
        canvasView.invalidate();
    }

    public boolean hasStrokes() {
        return canvasView.hasStrokes();
    }

    public void clearCanvas() {
        canvasView.clear();
    }

    private TextView createToolChip(Context ctx) {
        TextView tv = new TextView(ctx);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(11), dp(7), dp(11), dp(7));
        return tv;
    }

    private int resolveInkColor(int colorIndex) {
        int safe = Math.max(0, Math.min(3, colorIndex));
        return darkMode ? DARK_INK_COLORS[safe] : LIGHT_INK_COLORS[safe];
    }

    private void refreshToolbarStyle() {
        // Top pill
        GradientDrawable tpBg = new GradientDrawable();
        tpBg.setColor(darkMode ? Color.argb(228, 17, 24, 39) : Color.argb(235, 255, 255, 255));
        tpBg.setCornerRadius(dp(999));
        tpBg.setStroke(dp(1), darkMode ? Color.argb(65, 148, 163, 184) : Color.parseColor("#CBD5E1"));
        topPill.setBackground(tpBg);
        modeTitleTv.setText("✍️ 手寫算式板・" + BG_LABELS[bgMode]);
        modeTitleTv.setTextColor(Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A"));

        GradientDrawable tcBg = new GradientDrawable();
        tcBg.setColor(darkMode ? Color.argb(55, 59, 130, 246) : Color.parseColor("#EFF6FF"));
        tcBg.setCornerRadius(dp(999));
        topCloseBtn.setBackground(tcBg);
        topCloseBtn.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8"));

        // Bottom glass toolbar
        GradientDrawable tbBg = new GradientDrawable();
        tbBg.setColor(darkMode ? Color.argb(232, 15, 23, 42) : Color.argb(240, 255, 255, 255));
        tbBg.setCornerRadius(dp(22));
        tbBg.setStroke(dp(1), darkMode ? Color.argb(72, 148, 163, 184) : Color.parseColor("#CBD5E1"));
        toolbar.setBackground(tbBg);

        // Ink swatches
        for (int i = 0; i < 4; i++) {
            GradientDrawable swBg = new GradientDrawable();
            swBg.setShape(GradientDrawable.OVAL);
            swBg.setColor(resolveInkColor(i));
            boolean sel = (i == selectedColorIndex);
            swBg.setStroke(dp(sel ? 3 : 1), sel
                    ? Color.parseColor(darkMode ? "#FACC15" : "#2563EB")
                    : Color.argb(70, 148, 163, 184));
            swatchViews[i].setBackground(swBg);
            swatchViews[i].setScaleX(sel ? 1.12f : 0.94f);
            swatchViews[i].setScaleY(sel ? 1.12f : 0.94f);
        }

        penSizeBtn.setText(thickPen ? "● 粗筆" : "• 細筆");
        bgModeBtn.setText("▦ " + BG_LABELS[bgMode]);

        styleSubChip(penSizeBtn, false);
        styleSubChip(bgModeBtn, false);
        styleSubChip(undoBtn, false);
        styleSubChip(clearBtn, true);

        GradientDrawable capBg = new GradientDrawable();
        capBg.setCornerRadius(dp(999));
        if (darkMode) {
            capBg.setColor(Color.argb(56, 245, 158, 11));
            capBg.setStroke(dp(1), Color.argb(120, 251, 191, 36));
            captureBtn.setTextColor(Color.parseColor("#FDE68A"));
        } else {
            capBg.setColor(Color.parseColor("#FEF3C7"));
            capBg.setStroke(dp(1), Color.parseColor("#FCD34D"));
            captureBtn.setTextColor(Color.parseColor("#B45309"));
        }
        captureBtn.setBackground(capBg);

        GradientDrawable doneBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")}
        );
        doneBg.setCornerRadius(dp(999));
        doneBtn.setBackground(doneBg);
        doneBtn.setTextColor(Color.WHITE);
    }

    private void styleSubChip(TextView tv, boolean danger) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(999));
        if (danger) {
            bg.setColor(darkMode ? Color.argb(46, 239, 68, 68) : Color.parseColor("#FEF2F2"));
            bg.setStroke(dp(1), darkMode ? Color.argb(70, 248, 113, 113) : Color.parseColor("#FECACA"));
            tv.setTextColor(Color.parseColor(darkMode ? "#FCA5A5" : "#DC2626"));
        } else {
            bg.setColor(darkMode ? Color.parseColor("#1E293B") : Color.parseColor("#F1F5F9"));
            bg.setStroke(dp(1), darkMode ? Color.argb(36, 255, 255, 255) : Color.parseColor("#E2E8F0"));
            tv.setTextColor(Color.parseColor(darkMode ? "#E2E8F0" : "#334155"));
        }
        tv.setBackground(bg);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private float dpf(float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private final class DrawingCanvasView extends View {
        private final List<Stroke> strokes = new ArrayList<>();
        private final Paint inkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint majorGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Path currentPath;
        private Stroke currentStroke;
        private float lastX;
        private float lastY;

        DrawingCanvasView(Context context) {
            super(context);
            inkPaint.setStyle(Paint.Style.STROKE);
            inkPaint.setStrokeCap(Paint.Cap.ROUND);
            inkPaint.setStrokeJoin(Paint.Join.ROUND);

            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(dpf(0.8f));
            majorGridPaint.setStyle(Paint.Style.STROKE);
            majorGridPaint.setStrokeWidth(dpf(1.2f));
        }

        boolean hasStrokes() {
            return !strokes.isEmpty();
        }

        void undo() {
            if (!strokes.isEmpty()) {
                strokes.remove(strokes.size() - 1);
                invalidate();
            }
        }

        private int activePointerId = MotionEvent.INVALID_POINTER_ID;

        void clear() {
            strokes.clear();
            currentPath = null;
            currentStroke = null;
            activePointerId = MotionEvent.INVALID_POINTER_ID;
            invalidate();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    activePointerId = event.getPointerId(0);
                    float x = event.getX(0);
                    float y = event.getY(0);
                    currentPath = new Path();
                    currentPath.moveTo(x, y);
                    // Draw a tiny dot even on single tap (great for decimal points!)
                    currentPath.lineTo(x + 0.5f, y + 0.5f);
                    currentStroke = new Stroke(currentPath, selectedColorIndex, dpf(thickPen ? 5.0f : 2.6f));
                    strokes.add(currentStroke);
                    lastX = x;
                    lastY = y;
                    invalidate();
                    return true;
                }

                case MotionEvent.ACTION_MOVE: {
                    if (currentPath != null && activePointerId != MotionEvent.INVALID_POINTER_ID) {
                        int idx = event.findPointerIndex(activePointerId);
                        if (idx >= 0) {
                            float x = event.getX(idx);
                            float y = event.getY(idx);
                            float midX = (lastX + x) * 0.5f;
                            float midY = (lastY + y) * 0.5f;
                            currentPath.quadTo(lastX, lastY, midX, midY);
                            lastX = x;
                            lastY = y;
                            invalidate();
                        }
                    }
                    return true;
                }

                case MotionEvent.ACTION_POINTER_UP: {
                    int pointerIdx = event.getActionIndex();
                    if (event.getPointerId(pointerIdx) == activePointerId) {
                        if (currentPath != null) {
                            currentPath.lineTo(event.getX(pointerIdx), event.getY(pointerIdx));
                        }
                        currentPath = null;
                        currentStroke = null;
                        activePointerId = MotionEvent.INVALID_POINTER_ID;
                        invalidate();
                    }
                    return true;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (currentPath != null) {
                        int idx = activePointerId != MotionEvent.INVALID_POINTER_ID
                                ? event.findPointerIndex(activePointerId) : -1;
                        if (idx >= 0) {
                            currentPath.lineTo(event.getX(idx), event.getY(idx));
                        }
                    }
                    currentPath = null;
                    currentStroke = null;
                    activePointerId = MotionEvent.INVALID_POINTER_ID;
                    invalidate();
                    return true;
                }
            }
            return super.onTouchEvent(event);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            // 1. Backdrop tint / engineering graph grid
            if (bgMode == BG_TRANSPARENT) {
                canvas.drawColor(darkMode ? Color.argb(72, 11, 15, 26) : Color.argb(68, 255, 255, 255));
            } else if (bgMode == BG_GRID) {
                canvas.drawColor(darkMode ? Color.argb(148, 11, 15, 26) : Color.argb(165, 248, 250, 252));
                gridPaint.setColor(darkMode ? Color.argb(38, 148, 163, 184) : Color.argb(50, 100, 116, 139));
                majorGridPaint.setColor(darkMode ? Color.argb(70, 96, 165, 250) : Color.argb(72, 37, 99, 235));
                float step = dpf(24f);
                int idx = 0;
                for (float x = 0f; x <= w; x += step, idx++) {
                    canvas.drawLine(x, 0f, x, h, (idx % 4 == 0) ? majorGridPaint : gridPaint);
                }
                idx = 0;
                for (float y = 0f; y <= h; y += step, idx++) {
                    canvas.drawLine(0f, y, w, y, (idx % 4 == 0) ? majorGridPaint : gridPaint);
                }
            } else {
                canvas.drawColor(darkMode ? Color.argb(240, 14, 21, 37) : Color.argb(242, 248, 250, 252));
            }

            // 2. Smooth ink strokes
            for (Stroke s : strokes) {
                inkPaint.setColor(resolveInkColor(s.colorIndex));
                inkPaint.setStrokeWidth(s.widthPx);
                canvas.drawPath(s.path, inkPaint);
            }
        }
    }
}
