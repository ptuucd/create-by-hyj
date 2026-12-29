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
 * - 5 precision tools: Smooth Bezier Pen (thin/thick), Translucent Highlighter, Straight Line,
 *   K-Map Rounded Selection Box, and Stroke-Level Eraser (with full Undo support!)
 * - 3 canvas backdrop modes: Transparent Overlay, Graph Grid (24dp), and Focus Board
 * - 4 high-contrast ink colors, 1-tap Share to classmates, and 1-tap Save to Mistake Photo Vault
 */
public class ScratchpadOverlayView extends FrameLayout {

    public interface OnCloseListener {
        void onClose();
    }

    public interface OnCaptureListener {
        void onCaptureMistake();
    }

    public interface OnShareListener {
        void onShareScratchpad();
    }

    private static final int BG_TRANSPARENT = 0;
    private static final int BG_GRID = 1;
    private static final int BG_PAPER = 2;

    static final int TOOL_PEN = 0;
    static final int TOOL_HIGHLIGHTER = 1;
    static final int TOOL_LINE = 2;
    static final int TOOL_BOX = 3;
    static final int TOOL_ERASER = 4;

    private static final String[] BG_LABELS = {"透視題目", "方格紙", "專注板"};
    private static final String[] TOOL_LABELS = {"✏️ 畫筆", "🖍️ 螢光", "📐 直線", "⬜ 圈選", "🧹 橡皮"};

    // Ink palette indices: 0=auto black/white, 1=electric blue, 2=crimson red, 3=amber gold
    private static final int[] LIGHT_INK_COLORS = {
            0xFF0F172A, 0xFF2563EB, 0xFFEF4444, 0xFFD97706
    };
    private static final int[] DARK_INK_COLORS = {
            0xFFF8FAFC, 0xFF60A5FA, 0xFFF87171, 0xFFFACC15
    };
    // Vibrant highlighter tint palette (drawn translucent over quiz text)
    private static final int[] HIGHLIGHTER_COLORS = {
            0xFF38BDF8, 0xFF60A5FA, 0xFFFB7185, 0xFFFACC15
    };

    static final class Stroke {
        final int toolType; // TOOL_PEN, TOOL_HIGHLIGHTER, TOOL_LINE, TOOL_BOX
        final Path path;
        final int colorIndex;
        final float widthPx;
        final int alpha;
        // Sampled points for freehand/highlighter hit-testing: [x0,y0, x1,y1, ...]
        final List<Float> pts;
        // Endpoints for LINE / BOX
        float x0, y0, x1, y1;

        Stroke(int toolType, Path path, int colorIndex, float widthPx, int alpha, float sx, float sy) {
            this.toolType = toolType;
            this.path = path;
            this.colorIndex = colorIndex;
            this.widthPx = widthPx;
            this.alpha = alpha;
            this.x0 = sx;
            this.y0 = sy;
            this.x1 = sx;
            this.y1 = sy;
            this.pts = (toolType == TOOL_PEN || toolType == TOOL_HIGHLIGHTER) ? new ArrayList<>() : null;
            if (this.pts != null) {
                this.pts.add(sx);
                this.pts.add(sy);
            }
        }

        void addPoint(float x, float y) {
            this.x1 = x;
            this.y1 = y;
            if (pts != null) {
                int sz = pts.size();
                if (sz >= 2) {
                    float dx = x - pts.get(sz - 2);
                    float dy = y - pts.get(sz - 1);
                    if (dx * dx + dy * dy < 16f) return; // downsample < 4px for fast hit-test
                }
                pts.add(x);
                pts.add(y);
            }
        }

        boolean hitTest(float px, float py, float tolerancePx) {
            float r = tolerancePx + widthPx * 0.5f;
            float rSq = r * r;
            if (toolType == TOOL_LINE) {
                return distToSegmentSq(px, py, x0, y0, x1, y1) <= rSq;
            }
            if (toolType == TOOL_BOX) {
                float l = Math.min(x0, x1);
                float t = Math.min(y0, y1);
                float ri = Math.max(x0, x1);
                float b = Math.max(y0, y1);
                return distToSegmentSq(px, py, l, t, ri, t) <= rSq
                        || distToSegmentSq(px, py, ri, t, ri, b) <= rSq
                        || distToSegmentSq(px, py, ri, b, l, b) <= rSq
                        || distToSegmentSq(px, py, l, b, l, t) <= rSq;
            }
            if (pts == null || pts.isEmpty()) return false;
            if (pts.size() == 2) {
                float dx = px - pts.get(0);
                float dy = py - pts.get(1);
                return dx * dx + dy * dy <= rSq;
            }
            for (int i = 0; i + 3 < pts.size(); i += 2) {
                if (distToSegmentSq(px, py, pts.get(i), pts.get(i + 1), pts.get(i + 2), pts.get(i + 3)) <= rSq) {
                    return true;
                }
            }
            return false;
        }
    }

    static float distToSegmentSq(float px, float py, float ax, float ay, float bx, float by) {
        float abx = bx - ax;
        float aby = by - ay;
        float lenSq = abx * abx + aby * aby;
        if (lenSq <= 0.0001f) {
            float dx = px - ax;
            float dy = py - ay;
            return dx * dx + dy * dy;
        }
        float t = ((px - ax) * abx + (py - ay) * aby) / lenSq;
        t = Math.max(0f, Math.min(1f, t));
        float cx = ax + t * abx;
        float cy = ay + t * aby;
        float dx = px - cx;
        float dy = py - cy;
        return dx * dx + dy * dy;
    }

    private static final class UndoAction {
        final boolean isErase;
        final List<Stroke> strokes = new ArrayList<>();
        final List<Integer> indices = new ArrayList<>();

        UndoAction(boolean isErase) {
            this.isErase = isErase;
        }
    }

    private final DrawingCanvasView canvasView;
    private final LinearLayout topPill;
    private final TextView modeTitleTv;
    private final TextView topCloseBtn;
    private final LinearLayout toolbar;
    private final View[] swatchViews = new View[4];
    private final TextView[] toolModeBtns = new TextView[5];
    private final TextView penSizeBtn;
    private final TextView bgModeBtn;
    private final TextView undoBtn;
    private final TextView clearBtn;
    private final TextView shareBtn;
    private final TextView captureBtn;

    private boolean darkMode = false;
    private int selectedColorIndex = 1; // Electric blue by default
    private boolean thickPen = false;
    private int activeTool = TOOL_PEN;
    private int bgMode = BG_GRID;
    private OnCloseListener closeListener;
    private OnCaptureListener captureListener;
    private OnShareListener shareListener;

    public ScratchpadOverlayView(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setMotionEventSplittingEnabled(false);

        // 1. Fullscreen drawing canvas
        canvasView = new DrawingCanvasView(context);
        addView(canvasView, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2. Top floating status pill ("✍️ 草稿板・方格紙" + "收起 ✕")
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
            canvasView.finishActiveGesture();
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
                canvasView.finishActiveGesture();
                selectedColorIndex = idx;
                if (activeTool == TOOL_ERASER) {
                    activeTool = TOOL_PEN;
                }
                refreshToolbarStyle();
            });
            swatchViews[i] = swatch;
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dp(26), dp(26));
            sLp.rightMargin = dp(9);
            row1.addView(swatch, sLp);
        }

        View spacer = new View(context);
        row1.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        penSizeBtn = createToolChip(context);
        penSizeBtn.setOnClickListener(v -> {
            canvasView.finishActiveGesture();
            thickPen = !thickPen;
            if (activeTool == TOOL_ERASER) {
                activeTool = TOOL_PEN;
            }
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

        // Row 2: 5 Precision Drawing Tools (Pen / Highlighter / Line / K-Map Box / Eraser)
        LinearLayout toolRow = new LinearLayout(context);
        toolRow.setOrientation(LinearLayout.HORIZONTAL);
        toolRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = dp(8);

        for (int i = 0; i < TOOL_LABELS.length; i++) {
            final int toolIdx = i;
            TextView tb = createToolChip(context);
            tb.setText(TOOL_LABELS[i]);
            tb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            tb.setPadding(dp(4), dp(6), dp(4), dp(6));
            tb.setGravity(Gravity.CENTER);
            tb.setSingleLine(true);
            tb.setOnClickListener(v -> {
                canvasView.finishActiveGesture();
                activeTool = toolIdx;
                refreshToolbarStyle();
            });
            toolModeBtns[i] = tb;
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < TOOL_LABELS.length - 1) bLp.rightMargin = dp(4);
            toolRow.addView(tb, bLp);
        }
        toolbar.addView(toolRow, trLp);

        // Row 3: Undo / Clear / Share to Classmates / Save to Mistake Vault
        LinearLayout row3 = new LinearLayout(context);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r3Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3Lp.topMargin = dp(8);

        undoBtn = createToolChip(context);
        undoBtn.setText("↶ 復原");
        undoBtn.setGravity(Gravity.CENTER);
        undoBtn.setOnClickListener(v -> canvasView.undo());
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f);
        uLp.rightMargin = dp(5);
        row3.addView(undoBtn, uLp);

        clearBtn = createToolChip(context);
        clearBtn.setText("🗑️ 清空");
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setOnClickListener(v -> {
            canvasView.clear();
            Toast.makeText(getContext(), "已清空草稿板", Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.9f);
        clLp.rightMargin = dp(5);
        row3.addView(clearBtn, clLp);

        shareBtn = createToolChip(context);
        shareBtn.setText("📤 分享");
        shareBtn.setGravity(Gravity.CENTER);
        shareBtn.setOnClickListener(v -> {
            canvasView.finishActiveGesture();
            if (shareListener != null) shareListener.onShareScratchpad();
        });
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        shLp.rightMargin = dp(5);
        row3.addView(shareBtn, shLp);

        captureBtn = createToolChip(context);
        captureBtn.setText("📸 存錯題");
        captureBtn.setGravity(Gravity.CENTER);
        captureBtn.setOnClickListener(v -> {
            canvasView.finishActiveGesture();
            if (captureListener != null) captureListener.onCaptureMistake();
        });
        row3.addView(captureBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f));

        toolbar.addView(row3, r3Lp);

        LayoutParams barLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        barLp.leftMargin = dp(12);
        barLp.rightMargin = dp(12);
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

    public void setOnShareListener(OnShareListener listener) {
        this.shareListener = listener;
    }

    /**
     * Draws ONLY the scratchpad canvas (grid/ink strokes) without floating toolbars,
     * for clean composite screenshots saved to the Mistake Photo Vault or shared with classmates.
     */
    public void drawCanvasOnly(Canvas canvas) {
        if (canvas == null || canvasView == null) return;
        canvasView.finishActiveGesture();
        canvasView.draw(canvas);
    }

    /**
     * Composites only grid lines (if in grid mode) and ink/highlighter strokes WITHOUT the opaque
     * BG_PAPER backdrop fill, so the underlying WebView quiz question remains 100% legible.
     */
    public void drawInkForComposite(Canvas canvas) {
        if (canvas == null || canvasView == null) return;
        canvasView.finishActiveGesture();
        canvasView.drawForComposite(canvas);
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
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(9), dp(7), dp(9), dp(7));
        return tv;
    }

    private int resolveStrokeColor(int colorIndex, int toolType) {
        int safe = Math.max(0, Math.min(3, colorIndex));
        if (toolType == TOOL_HIGHLIGHTER) {
            return HIGHLIGHTER_COLORS[safe];
        }
        return darkMode ? DARK_INK_COLORS[safe] : LIGHT_INK_COLORS[safe];
    }

    private void refreshToolbarStyle() {
        // Top pill
        GradientDrawable tpBg = new GradientDrawable();
        tpBg.setColor(darkMode ? Color.argb(228, 17, 24, 39) : Color.argb(235, 255, 255, 255));
        tpBg.setCornerRadius(dp(999));
        tpBg.setStroke(dp(1), darkMode ? Color.argb(65, 148, 163, 184) : Color.parseColor("#CBD5E1"));
        topPill.setBackground(tpBg);
        modeTitleTv.setText("✍️ " + TOOL_LABELS[activeTool] + " · " + BG_LABELS[bgMode]);
        modeTitleTv.setTextColor(Color.parseColor(darkMode ? "#F1F5F9" : "#0F172A"));

        GradientDrawable tcBg = new GradientDrawable();
        tcBg.setColor(darkMode ? Color.argb(55, 59, 130, 246) : Color.parseColor("#EFF6FF"));
        tcBg.setCornerRadius(dp(999));
        topCloseBtn.setBackground(tcBg);
        topCloseBtn.setTextColor(Color.parseColor(darkMode ? "#93C5FD" : "#1D4ED8"));

        // Bottom glass toolbar
        GradientDrawable tbBg = new GradientDrawable();
        tbBg.setColor(darkMode ? Color.argb(234, 15, 23, 42) : Color.argb(242, 255, 255, 255));
        tbBg.setCornerRadius(dp(22));
        tbBg.setStroke(dp(1), darkMode ? Color.argb(72, 148, 163, 184) : Color.parseColor("#CBD5E1"));
        toolbar.setBackground(tbBg);

        // Ink swatches
        for (int i = 0; i < 4; i++) {
            GradientDrawable swBg = new GradientDrawable();
            swBg.setShape(GradientDrawable.OVAL);
            swBg.setColor(resolveStrokeColor(i, activeTool == TOOL_HIGHLIGHTER ? TOOL_HIGHLIGHTER : TOOL_PEN));
            boolean sel = (i == selectedColorIndex && activeTool != TOOL_ERASER);
            swBg.setStroke(dp(sel ? 3 : 1), sel
                    ? Color.parseColor(darkMode ? "#FACC15" : "#2563EB")
                    : Color.argb(70, 148, 163, 184));
            swatchViews[i].setBackground(swBg);
            swatchViews[i].setScaleX(sel ? 1.12f : 0.94f);
            swatchViews[i].setScaleY(sel ? 1.12f : 0.94f);
            swatchViews[i].setAlpha(activeTool == TOOL_ERASER ? 0.55f : 1f);
        }

        // 5 Tool Mode buttons
        for (int i = 0; i < toolModeBtns.length; i++) {
            boolean sel = (i == activeTool);
            GradientDrawable tBg = new GradientDrawable();
            tBg.setCornerRadius(dp(12));
            if (sel) {
                tBg.setColor(Color.parseColor(i == TOOL_ERASER ? "#EF4444" : "#2563EB"));
                toolModeBtns[i].setTextColor(Color.WHITE);
            } else {
                tBg.setColor(darkMode ? Color.parseColor("#1E293B") : Color.parseColor("#F1F5F9"));
                tBg.setStroke(dp(1), darkMode ? Color.argb(36, 255, 255, 255) : Color.parseColor("#E2E8F0"));
                toolModeBtns[i].setTextColor(Color.parseColor(darkMode ? "#CBD5E1" : "#334155"));
            }
            toolModeBtns[i].setBackground(tBg);
        }

        penSizeBtn.setText(thickPen ? "● 粗筆" : "• 細筆");
        bgModeBtn.setText("▦ " + BG_LABELS[bgMode]);

        styleSubChip(penSizeBtn, false);
        styleSubChip(bgModeBtn, false);
        styleSubChip(undoBtn, false);
        styleSubChip(clearBtn, true);

        // Share button (sky-indigo pill)
        GradientDrawable shBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#0284C7"), Color.parseColor("#2563EB")}
        );
        shBg.setCornerRadius(dp(999));
        shareBtn.setBackground(shBg);
        shareBtn.setTextColor(Color.WHITE);

        // Save to Mistake Vault button (warm amber highlight)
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
        private static final int MAX_UNDO_STEPS = 50;
        private final List<Stroke> strokes = new ArrayList<>();
        private final List<UndoAction> undoStack = new ArrayList<>();
        private final Paint inkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint majorGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint eraserRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF boxRect = new RectF();

        private Path currentPath;
        private Stroke currentStroke;
        private UndoAction activeEraseAction;
        private int gestureTool = TOOL_PEN;
        private boolean showEraserCursor = false;
        private float eraserX;
        private float eraserY;
        private float lastX;
        private float lastY;
        private int activePointerId = MotionEvent.INVALID_POINTER_ID;

        DrawingCanvasView(Context context) {
            super(context);
            inkPaint.setStyle(Paint.Style.STROKE);
            inkPaint.setStrokeCap(Paint.Cap.ROUND);
            inkPaint.setStrokeJoin(Paint.Join.ROUND);

            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(dpf(0.8f));
            majorGridPaint.setStyle(Paint.Style.STROKE);
            majorGridPaint.setStrokeWidth(dpf(1.2f));

            eraserRingPaint.setStyle(Paint.Style.STROKE);
            eraserRingPaint.setStrokeWidth(dpf(1.8f));
            eraserRingPaint.setColor(0xCCEF4444);
        }

        private void pushUndo(UndoAction act) {
            if (act == null) return;
            undoStack.add(act);
            while (undoStack.size() > MAX_UNDO_STEPS) {
                undoStack.remove(0);
            }
        }

        void finishActiveGesture() {
            if (activePointerId != MotionEvent.INVALID_POINTER_ID
                    || currentStroke != null
                    || activeEraseAction != null
                    || showEraserCursor) {
                finishActiveTouch(lastX, lastY, false, false);
            }
        }

        boolean hasStrokes() {
            return !strokes.isEmpty();
        }

        void undo() {
            finishActiveGesture();
            if (undoStack.isEmpty()) {
                if (!strokes.isEmpty()) {
                    strokes.remove(strokes.size() - 1);
                    invalidate();
                }
                return;
            }
            UndoAction act = undoStack.remove(undoStack.size() - 1);
            if (!act.isErase) {
                for (int i = act.strokes.size() - 1; i >= 0; i--) {
                    strokes.remove(act.strokes.get(i));
                }
            } else {
                // Restore erased strokes back in reverse removal order to preserve original z-order
                for (int i = act.strokes.size() - 1; i >= 0; i--) {
                    int idx = Math.max(0, Math.min(strokes.size(), act.indices.get(i)));
                    strokes.add(idx, act.strokes.get(i));
                }
            }
            invalidate();
        }

        void clear() {
            finishActiveGesture();
            if (!strokes.isEmpty()) {
                UndoAction clearAct = new UndoAction(true);
                for (int i = strokes.size() - 1; i >= 0; i--) {
                    clearAct.strokes.add(strokes.get(i));
                    clearAct.indices.add(i);
                }
                pushUndo(clearAct);
                strokes.clear();
            }
            currentPath = null;
            currentStroke = null;
            activeEraseAction = null;
            showEraserCursor = false;
            activePointerId = MotionEvent.INVALID_POINTER_ID;
            invalidate();
        }

        private void eraseAt(float px, float py) {
            float tol = dpf(18f);
            for (int i = strokes.size() - 1; i >= 0; i--) {
                Stroke st = strokes.get(i);
                if (st.hitTest(px, py, tol)) {
                    strokes.remove(i);
                    if (activeEraseAction == null) {
                        activeEraseAction = new UndoAction(true);
                    }
                    activeEraseAction.strokes.add(st);
                    activeEraseAction.indices.add(i);
                }
            }
        }

        private void rebuildShapePath(Stroke st) {
            if (st == null || st.path == null) return;
            st.path.reset();
            if (st.toolType == TOOL_LINE) {
                st.path.moveTo(st.x0, st.y0);
                st.path.lineTo(st.x1, st.y1);
            } else if (st.toolType == TOOL_BOX) {
                float l = Math.min(st.x0, st.x1);
                float t = Math.min(st.y0, st.y1);
                float ri = Math.max(st.x0, st.x1);
                float b = Math.max(st.y0, st.y1);
                float rad = Math.min(dpf(14f), Math.min(ri - l, b - t) * 0.35f);
                boxRect.set(l, t, ri, b);
                st.path.addRoundRect(boxRect, rad, rad, Path.Direction.CW);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    finishActiveGesture();
                    activePointerId = event.getPointerId(0);
                    gestureTool = activeTool;
                    float x = event.getX(0);
                    float y = event.getY(0);
                    lastX = x;
                    lastY = y;
                    if (gestureTool == TOOL_ERASER) {
                        showEraserCursor = true;
                        eraserX = x;
                        eraserY = y;
                        activeEraseAction = null;
                        eraseAt(x, y);
                        invalidate();
                        return true;
                    }
                    currentPath = new Path();
                    float width;
                    int alpha;
                    if (gestureTool == TOOL_HIGHLIGHTER) {
                        width = dpf(thickPen ? 24f : 16f);
                        alpha = 96;
                    } else if (gestureTool == TOOL_LINE || gestureTool == TOOL_BOX) {
                        width = dpf(thickPen ? 4.8f : 2.8f);
                        alpha = 255;
                    } else {
                        width = dpf(thickPen ? 5.0f : 2.6f);
                        alpha = 255;
                    }
                    currentStroke = new Stroke(gestureTool, currentPath, selectedColorIndex, width, alpha, x, y);
                    if (gestureTool == TOOL_PEN || gestureTool == TOOL_HIGHLIGHTER) {
                        currentPath.moveTo(x, y);
                        currentPath.lineTo(x + 0.5f, y + 0.5f);
                    } else {
                        rebuildShapePath(currentStroke);
                    }
                    strokes.add(currentStroke);
                    UndoAction addAct = new UndoAction(false);
                    addAct.strokes.add(currentStroke);
                    pushUndo(addAct);
                    invalidate();
                    return true;
                }

                case MotionEvent.ACTION_MOVE: {
                    if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                        int idx = event.findPointerIndex(activePointerId);
                        if (idx >= 0) {
                            float x = event.getX(idx);
                            float y = event.getY(idx);
                            if (gestureTool == TOOL_ERASER) {
                                eraserX = x;
                                eraserY = y;
                                lastX = x;
                                lastY = y;
                                eraseAt(x, y);
                                invalidate();
                            } else if (currentStroke != null && currentPath != null) {
                                if (currentStroke.toolType == TOOL_LINE || currentStroke.toolType == TOOL_BOX) {
                                    currentStroke.x1 = x;
                                    currentStroke.y1 = y;
                                    rebuildShapePath(currentStroke);
                                } else {
                                    float midX = (lastX + x) * 0.5f;
                                    float midY = (lastY + y) * 0.5f;
                                    currentPath.quadTo(lastX, lastY, midX, midY);
                                    currentStroke.addPoint(x, y);
                                }
                                lastX = x;
                                lastY = y;
                                invalidate();
                            }
                        }
                    }
                    return true;
                }

                case MotionEvent.ACTION_POINTER_UP: {
                    int pointerIdx = event.getActionIndex();
                    if (event.getPointerId(pointerIdx) == activePointerId) {
                        finishActiveTouch(event.getX(pointerIdx), event.getY(pointerIdx), true, false);
                    }
                    return true;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    boolean isCancel = (event.getActionMasked() == MotionEvent.ACTION_CANCEL);
                    int idx = activePointerId != MotionEvent.INVALID_POINTER_ID
                            ? event.findPointerIndex(activePointerId) : -1;
                    float ex = idx >= 0 ? event.getX(idx) : lastX;
                    float ey = idx >= 0 ? event.getY(idx) : lastY;
                    finishActiveTouch(ex, ey, idx >= 0, isCancel);
                    return true;
                }
            }
            return super.onTouchEvent(event);
        }

        private void discardStrokeIfPresent(Stroke st) {
            if (st == null) return;
            strokes.remove(st);
            for (int i = undoStack.size() - 1; i >= 0; i--) {
                UndoAction act = undoStack.get(i);
                if (!act.isErase && act.strokes.size() == 1 && act.strokes.get(0) == st) {
                    undoStack.remove(i);
                    break;
                }
            }
        }

        private void finishActiveTouch(float x, float y, boolean hasCoords, boolean isCancel) {
            if (gestureTool == TOOL_ERASER || activeEraseAction != null || showEraserCursor) {
                if (activeEraseAction != null && !activeEraseAction.strokes.isEmpty()) {
                    pushUndo(activeEraseAction);
                }
                activeEraseAction = null;
                showEraserCursor = false;
            }
            if (currentStroke != null && currentPath != null) {
                if (currentStroke.toolType == TOOL_LINE || currentStroke.toolType == TOOL_BOX) {
                    if (hasCoords) {
                        currentStroke.x1 = x;
                        currentStroke.y1 = y;
                        rebuildShapePath(currentStroke);
                    }
                    double span = Math.hypot(currentStroke.x1 - currentStroke.x0, currentStroke.y1 - currentStroke.y0);
                    if (span < dpf(3f) || (isCancel && span < dpf(8f))) {
                        discardStrokeIfPresent(currentStroke);
                    }
                } else {
                    if (hasCoords && !isCancel) {
                        currentPath.lineTo(x, y);
                        currentStroke.addPoint(x, y);
                    }
                    if (isCancel && currentStroke.pts.size() <= 4) {
                        discardStrokeIfPresent(currentStroke);
                    }
                }
            }
            currentPath = null;
            currentStroke = null;
            activePointerId = MotionEvent.INVALID_POINTER_ID;
            invalidate();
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
                canvas.drawColor(darkMode ? Color.argb(232, 11, 15, 26) : Color.argb(240, 255, 255, 255));
            }

            // 2. Render highlighters underneath crisp ink/shape strokes for maximum legibility
            for (Stroke s : strokes) {
                if (s.toolType != TOOL_HIGHLIGHTER) continue;
                drawStroke(canvas, s);
            }
            for (Stroke s : strokes) {
                if (s.toolType == TOOL_HIGHLIGHTER) continue;
                drawStroke(canvas, s);
            }

            // 3. Live eraser cursor ring while dragging eraser
            if (showEraserCursor) {
                canvas.drawCircle(eraserX, eraserY, dpf(18f), eraserRingPaint);
            }
        }

        void drawForComposite(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            if (bgMode == BG_GRID) {
                gridPaint.setColor(darkMode ? Color.argb(34, 148, 163, 184) : Color.argb(44, 100, 116, 139));
                majorGridPaint.setColor(darkMode ? Color.argb(62, 96, 165, 250) : Color.argb(64, 37, 99, 235));
                float step = dpf(24f);
                int idx = 0;
                for (float x = 0f; x <= w; x += step, idx++) {
                    canvas.drawLine(x, 0f, x, h, (idx % 4 == 0) ? majorGridPaint : gridPaint);
                }
                idx = 0;
                for (float y = 0f; y <= h; y += step, idx++) {
                    canvas.drawLine(0f, y, w, y, (idx % 4 == 0) ? majorGridPaint : gridPaint);
                }
            }

            for (Stroke s : strokes) {
                if (s.toolType != TOOL_HIGHLIGHTER) continue;
                drawStroke(canvas, s);
            }
            for (Stroke s : strokes) {
                if (s.toolType == TOOL_HIGHLIGHTER) continue;
                drawStroke(canvas, s);
            }
        }

        private void drawStroke(Canvas canvas, Stroke s) {
            int baseColor = resolveStrokeColor(s.colorIndex, s.toolType);
            inkPaint.setColor(Color.argb(s.alpha,
                    Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor)));
            inkPaint.setStrokeWidth(s.widthPx);
            inkPaint.setStrokeCap(s.toolType == TOOL_HIGHLIGHTER ? Paint.Cap.SQUARE : Paint.Cap.ROUND);
            canvas.drawPath(s.path, inkPaint);
        }
    }
}
