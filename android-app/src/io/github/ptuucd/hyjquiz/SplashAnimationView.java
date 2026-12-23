package io.github.ptuucd.hyjquiz;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Custom 60fps vector-drawn splash screen animation:
 * 1) High-voltage lightning bolt strikes down from the top of the screen
 * 2) Impact shockwave + electric sparks burst at center
 * 3) Bold 3D-styled "EE" springs/bounces out in front of the glowing bolt with metallic sheen
 * 4) "HYJ 刷題" reveals cleanly at the very bottom
 */
public class SplashAnimationView extends View {

    private static final long TOTAL_ANIM_DURATION_MS = 1500L;

    // Normalized timeline progress [0.0 .. 1.0]
    private float progress = 0f;
    private ValueAnimator animator;

    // Pre-allocated paints & paths (zero allocations in onDraw for locked 60/120fps)
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint flashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shockwavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint boltOuterGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boltMidGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boltCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boltHotCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint branchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint eeShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eeStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eeFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eeSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint bottomTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bottomAccentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path skyBoltPath = new Path();
    private final Path heroBoltPolyPath = new Path();
    private final Path heroBoltSpinePath = new Path();
    private final Path branchLeftPath = new Path();
    private final Path branchRightPath = new Path();
    private final Path drawSegmentPath = new Path();
    private final Path eeTextPath = new Path();
    private final PathMeasure skyBoltMeasure = new PathMeasure();
    private final PathMeasure branchLeftMeasure = new PathMeasure();
    private final PathMeasure branchRightMeasure = new PathMeasure();
    private final Paint heroBoltFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect textBounds = new Rect();

    // Deterministic spark trajectories (angle rad, speed factor, length factor, isGold)
    private static final float[][] SPARKS = {
            {-2.75f, 1.05f, 1.0f, 1f},
            {-2.30f, 0.82f, 0.8f, 0f},
            {-1.85f, 1.15f, 1.1f, 1f},
            {-1.25f, 0.90f, 0.7f, 0f},
            {-0.75f, 1.20f, 1.0f, 1f},
            {-0.35f, 0.85f, 0.8f, 1f},
            {0.18f, 1.12f, 1.0f, 0f},
            {0.62f, 0.95f, 0.9f, 1f},
            {1.10f, 1.22f, 1.1f, 1f},
            {1.58f, 0.80f, 0.7f, 0f},
            {2.05f, 1.08f, 1.0f, 1f},
            {2.48f, 0.88f, 0.8f, 0f},
            {2.92f, 1.16f, 0.9f, 1f},
            {-3.05f, 0.76f, 0.7f, 0f}
    };

    private int cachedW = 0;
    private int cachedH = 0;
    private float centerX = 0f;
    private float centerY = 0f;
    private float heroScale = 1f;
    private float boltTopY = 0f;
    private float boltBottomY = 0f;
    private float eeDrawX = 0f;
    private float eeBaselineY = 0f;
    private float eeWidth = 0f;

    public SplashAnimationView(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        initPaints();
    }

    private void initPaints() {
        shockwavePaint.setStyle(Paint.Style.STROKE);
        sparkPaint.setStyle(Paint.Style.STROKE);
        sparkPaint.setStrokeCap(Paint.Cap.ROUND);

        setupBoltPaint(boltOuterGlowPaint, Color.parseColor("#38BDF8"));
        setupBoltPaint(boltMidGlowPaint, Color.parseColor("#F59E0B"));
        setupBoltPaint(boltCorePaint, Color.parseColor("#FACC15"));
        setupBoltPaint(boltHotCorePaint, Color.parseColor("#FEFCE8"));
        setupBoltPaint(branchPaint, Color.parseColor("#7DD3FC"));
        heroBoltFillPaint.setStyle(Paint.Style.FILL);

        Typeface eeTypeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC);

        eeShadowPaint.setTypeface(eeTypeface);
        eeShadowPaint.setColor(Color.parseColor("#080E21"));
        eeShadowPaint.setStyle(Paint.Style.FILL);
        eeShadowPaint.setLetterSpacing(-0.04f);

        eeStrokePaint.setTypeface(eeTypeface);
        eeStrokePaint.setColor(Color.parseColor("#0F172A"));
        eeStrokePaint.setStyle(Paint.Style.STROKE);
        eeStrokePaint.setStrokeJoin(Paint.Join.ROUND);
        eeStrokePaint.setLetterSpacing(-0.04f);

        eeFillPaint.setTypeface(eeTypeface);
        eeFillPaint.setStyle(Paint.Style.FILL);
        eeFillPaint.setLetterSpacing(-0.04f);

        eeSheenPaint.setStyle(Paint.Style.FILL);

        bottomTextPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        bottomTextPaint.setColor(Color.WHITE);
        bottomTextPaint.setTextAlign(Paint.Align.CENTER);
        bottomTextPaint.setTextSize(sp(20));
        bottomTextPaint.setLetterSpacing(0.16f);

        bottomAccentPaint.setColor(Color.parseColor("#FACC15"));
        bottomAccentPaint.setStyle(Paint.Style.FILL);
    }

    private void setupBoltPaint(Paint p, int color) {
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.MITER);
    }

    public void startAnimation() {
        stopAnimation();
        progress = 0f;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(TOTAL_ANIM_DURATION_MS);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(a -> {
            progress = (Float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    public void stopAnimation() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        cachedW = w;
        cachedH = h;
        centerX = w * 0.5f;
        centerY = h * 0.45f;
        heroScale = Math.min(w, h) * 0.38f;

        // Deep midnight navy radial gradient background
        bgPaint.setShader(new RadialGradient(
                centerX, centerY, Math.max(w, h) * 0.72f,
                new int[]{
                        Color.parseColor("#172D6B"),
                        Color.parseColor("#0D1838"),
                        Color.parseColor("#070C1D")
                },
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP
        ));

        // Central electric impact halo
        haloPaint.setShader(new RadialGradient(
                centerX, centerY, heroScale * 1.65f,
                new int[]{
                        Color.parseColor("#8838BDF8"),
                        Color.parseColor("#44FACC15"),
                        Color.parseColor("#000D1838")
                },
                new float[]{0f, 0.42f, 1f},
                Shader.TileMode.CLAMP
        ));

        // 1. Sky strike bolt (zig-zags violently from top of screen down into hero bolt tip)
        skyBoltPath.reset();
        float topY = -dp(12);
        float heroTopX = centerX + heroScale * 0.46f;
        boltTopY = centerY - heroScale * 0.92f;
        boltBottomY = centerY + heroScale * 0.94f;
        skyBoltPath.moveTo(centerX + heroScale * 0.20f, topY);
        skyBoltPath.lineTo(centerX + heroScale * 0.02f, topY + (boltTopY - topY) * 0.30f);
        skyBoltPath.lineTo(centerX + heroScale * 0.38f, topY + (boltTopY - topY) * 0.58f);
        skyBoltPath.lineTo(centerX + heroScale * 0.22f, topY + (boltTopY - topY) * 0.80f);
        skyBoltPath.lineTo(heroTopX, boltTopY);
        skyBoltMeasure.setPath(skyBoltPath, false);

        // 2. Hero tapered sharp-tipped lightning polygon (matches the EE app icon!)
        heroBoltPolyPath.reset();
        heroBoltPolyPath.moveTo(heroTopX, boltTopY);                                     // Razor top tip
        heroBoltPolyPath.lineTo(centerX - heroScale * 0.46f, centerY + heroScale * 0.12f); // Mid-left corner
        heroBoltPolyPath.lineTo(centerX - heroScale * 0.06f, centerY + heroScale * 0.12f); // Inner-left notch
        heroBoltPolyPath.lineTo(centerX - heroScale * 0.46f, boltBottomY);                 // Razor bottom tip
        heroBoltPolyPath.lineTo(centerX + heroScale * 0.46f, centerY - heroScale * 0.12f); // Mid-right corner
        heroBoltPolyPath.lineTo(centerX + heroScale * 0.08f, centerY - heroScale * 0.12f); // Inner-right notch
        heroBoltPolyPath.close();

        // Bright internal electric spine down the middle of the polygon bolt
        heroBoltSpinePath.reset();
        heroBoltSpinePath.moveTo(heroTopX - heroScale * 0.04f, boltTopY + heroScale * 0.09f);
        heroBoltSpinePath.lineTo(centerX - heroScale * 0.14f, centerY + heroScale * 0.02f);
        heroBoltSpinePath.lineTo(centerX + heroScale * 0.14f, centerY - heroScale * 0.02f);
        heroBoltSpinePath.lineTo(centerX - heroScale * 0.40f, boltBottomY - heroScale * 0.10f);

        heroBoltFillPaint.setShader(new LinearGradient(
                centerX + heroScale * 0.3f, boltTopY,
                centerX - heroScale * 0.3f, boltBottomY,
                new int[]{
                        Color.parseColor("#FEF08A"),
                        Color.parseColor("#FACC15"),
                        Color.parseColor("#F59E0B"),
                        Color.parseColor("#FDE047")
                },
                new float[]{0f, 0.35f, 0.72f, 1f},
                Shader.TileMode.CLAMP
        ));

        // 3. Electric side branches crackling during strike
        branchLeftPath.reset();
        branchLeftPath.moveTo(centerX + heroScale * 0.02f, centerY - heroScale * 0.38f);
        branchLeftPath.lineTo(centerX - heroScale * 0.40f, centerY - heroScale * 0.50f);
        branchLeftPath.lineTo(centerX - heroScale * 0.58f, centerY - heroScale * 0.30f);
        branchLeftMeasure.setPath(branchLeftPath, false);

        branchRightPath.reset();
        branchRightPath.moveTo(centerX + heroScale * 0.16f, centerY + heroScale * 0.08f);
        branchRightPath.lineTo(centerX + heroScale * 0.54f, centerY + heroScale * 0.22f);
        branchRightPath.lineTo(centerX + heroScale * 0.66f, centerY + heroScale * 0.46f);
        branchRightMeasure.setPath(branchRightPath, false);

        // Configure "EE" typography and gradient shader
        float eeTextSize = heroScale * 0.86f;
        eeShadowPaint.setTextSize(eeTextSize);
        eeStrokePaint.setTextSize(eeTextSize);
        eeStrokePaint.setStrokeWidth(Math.max(dp(5), eeTextSize * 0.095f));
        eeFillPaint.setTextSize(eeTextSize);

        eeFillPaint.getTextBounds("EE", 0, 2, textBounds);
        eeWidth = eeFillPaint.measureText("EE");
        eeDrawX = centerX - eeWidth * 0.5f - dp(3);
        eeBaselineY = centerY - (textBounds.top + textBounds.bottom) * 0.5f;

        eeFillPaint.setShader(new LinearGradient(
                0f, centerY - eeTextSize * 0.45f,
                0f, centerY + eeTextSize * 0.45f,
                new int[]{
                        Color.parseColor("#FFFFFF"),
                        Color.parseColor("#F1F5F9"),
                        Color.parseColor("#CBD5E1")
                },
                new float[]{0f, 0.58f, 1f},
                Shader.TileMode.CLAMP
        ));

        eeTextPath.reset();
        eeFillPaint.getTextPath("EE", 0, 2, eeDrawX, eeBaselineY, eeTextPath);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (cachedW <= 0 || cachedH <= 0) return;

        // 1. Background
        canvas.drawRect(0f, 0f, cachedW, cachedH, bgPaint);

        // Subtle crisp camera shake right on lightning impact (0.26 -> 0.40)
        boolean shaken = false;
        if (progress > 0.26f && progress < 0.40f) {
            float shT = clamp01((progress - 0.26f) / 0.14f);
            float amp = dp(5.5f) * (1f - shT) * (1f - shT);
            float sx = (float) Math.sin(shT * 38f) * amp;
            float sy = (float) Math.cos(shT * 46f) * amp * 0.75f;
            canvas.save();
            canvas.translate(sx, sy);
            shaken = true;
        }

        // 2. Central electric halo glow (intensifies on strike, settles into steady hero glow)
        float haloAlpha = 0f;
        if (progress > 0.16f) {
            float ramp = clamp01((progress - 0.16f) / 0.16f);
            float pulse = progress < 0.50f
                    ? (1f + 0.45f * (float) Math.sin(clamp01((progress - 0.24f) / 0.26f) * Math.PI))
                    : 0.72f;
            haloAlpha = clamp01(ramp * pulse);
        }
        if (haloAlpha > 0.01f) {
            haloPaint.setAlpha((int) (215 * haloAlpha));
            canvas.drawCircle(centerX, centerY, heroScale * 1.58f, haloPaint);
        }

        // 3. Sky lightning bolt striking down (0.00 -> 0.18 draw down, 0.26 -> 0.46 sky tail fades)
        float skyDrawT = clamp01(progress / 0.18f);
        float skyFade = progress < 0.26f ? 1f : (1f - clamp01((progress - 0.26f) / 0.20f));
        if (skyDrawT > 0f && skyFade > 0.01f) {
            drawPartialPath(canvas, skyBoltMeasure, 0f, skyDrawT, dp(20), dp(10), dp(5), dp(2.2f), skyFade);
        }

        // 4. Hero sharp-tipped golden lightning polygon blasting down through center (0.14 -> 0.30)
        float heroRevealT = clamp01((progress - 0.14f) / 0.16f);
        if (heroRevealT > 0f) {
            float flicker = 1f;
            if (progress > 0.28f && progress < 0.52f) {
                flicker = 0.85f + 0.15f * (float) Math.abs(Math.sin(progress * 55f));
            }
            float clipBottom = boltTopY + (boltBottomY - boltTopY + dp(24)) * heroRevealT;
            canvas.save();
            canvas.clipRect(0f, boltTopY - dp(24), cachedW, clipBottom);

            // Outer electric cyan glow around bolt contour
            boltOuterGlowPaint.setStrokeWidth(dp(18));
            boltOuterGlowPaint.setAlpha((int) (68 * flicker));
            canvas.drawPath(heroBoltPolyPath, boltOuterGlowPaint);

            // Warm golden outer rim glow
            boltMidGlowPaint.setStrokeWidth(dp(8));
            boltMidGlowPaint.setAlpha((int) (130 * flicker));
            canvas.drawPath(heroBoltPolyPath, boltMidGlowPaint);

            // Solid razor-sharp golden gradient lightning fill
            heroBoltFillPaint.setAlpha((int) (255 * flicker));
            canvas.drawPath(heroBoltPolyPath, heroBoltFillPaint);

            // Bright hot white-yellow core highlight spine
            boltHotCorePaint.setStrokeWidth(dp(3.2f));
            boltHotCorePaint.setAlpha((int) (220 * flicker));
            canvas.drawPath(heroBoltSpinePath, boltHotCorePaint);

            canvas.restore();
        }

        // 5. Electric side arcs crackling off the bolt during strike (0.20 -> 0.52)
        if (progress > 0.20f && progress < 0.54f) {
            float arcT = clamp01((progress - 0.20f) / 0.10f);
            float arcFade = 1f - clamp01((progress - 0.32f) / 0.22f);
            drawArcBranch(canvas, branchLeftMeasure, arcT, arcFade);
            drawArcBranch(canvas, branchRightMeasure, arcT, arcFade);
        }

        // 6. Impact shockwave ring & sparks bursting outward at t = 0.28
        if (progress > 0.27f && progress < 0.72f) {
            float impT = clamp01((progress - 0.27f) / 0.43f);
            float easeOut = 1f - (1f - impT) * (1f - impT) * (1f - impT);

            // Expanding ring
            float radius = heroScale * (0.22f + 1.32f * easeOut);
            float ringAlpha = 1f - impT;
            shockwavePaint.setColor(Color.parseColor("#7DD3FC"));
            shockwavePaint.setAlpha((int) (185 * ringAlpha));
            shockwavePaint.setStrokeWidth(dp(5) * (1f - impT * 0.75f));
            canvas.drawCircle(centerX, centerY, radius, shockwavePaint);

            // Bursting electric sparks
            float sparkFade = 1f - clamp01((impT - 0.25f) / 0.75f);
            for (float[] s : SPARKS) {
                float angle = s[0];
                float dist = heroScale * (0.18f + 1.22f * s[1] * easeOut);
                float len = dp(16) * s[2] * (1f - impT * 0.55f);
                float cos = (float) Math.cos(angle);
                float sin = (float) Math.sin(angle);
                float x1 = centerX + cos * dist;
                float y1 = centerY + sin * dist;
                float x0 = x1 - cos * len;
                float y0 = y1 - sin * len;

                sparkPaint.setColor(s[3] > 0.5f ? Color.parseColor("#FDE047") : Color.parseColor("#7DD3FC"));
                sparkPaint.setAlpha((int) (245 * sparkFade));
                sparkPaint.setStrokeWidth(dp(2.6f));
                canvas.drawLine(x0, y0, x1, y1, sparkPaint);
            }
        }

        // 7. Full-screen crisp lightning impact flash pulse (0.26 -> 0.42)
        if (progress > 0.25f && progress < 0.43f) {
            float fT = clamp01((progress - 0.25f) / 0.18f);
            float flashStrength = fT < 0.25f ? (fT / 0.25f) : (1f - (fT - 0.25f) / 0.75f);
            flashPaint.setColor(Color.parseColor("#E0F2FE"));
            flashPaint.setAlpha((int) (115 * flashStrength));
            canvas.drawRect(0f, 0f, cachedW, cachedH, flashPaint);
        }

        // 8. "EE" pops/bounces out dramatically right on lightning strike (0.30 -> 0.72)
        if (progress >= 0.29f) {
            float popT = clamp01((progress - 0.29f) / 0.42f);
            float scale = springBounce(popT);
            float alpha = clamp01(popT / 0.18f);

            canvas.save();
            canvas.scale(scale, scale, centerX, centerY);

            int aInt = (int) (255 * alpha);
            eeShadowPaint.setAlpha((int) (220 * alpha));
            eeStrokePaint.setAlpha(aInt);
            eeFillPaint.setAlpha(aInt);

            // Extruded 3D drop shadow
            float shOff = dp(5);
            canvas.drawText("EE", eeDrawX + shOff, eeBaselineY + shOff, eeShadowPaint);
            // Crisp dark navy outline
            canvas.drawText("EE", eeDrawX, eeBaselineY, eeStrokePaint);
            // Bright metallic-white fill
            canvas.drawText("EE", eeDrawX, eeBaselineY, eeFillPaint);

            // Quick glossy light sweep across "EE" (0.60 -> 0.88)
            if (progress > 0.58f && progress < 0.90f) {
                float sheenT = clamp01((progress - 0.58f) / 0.30f);
                float sweepX = (eeDrawX - eeWidth * 0.4f) + (eeWidth * 1.8f) * sheenT;
                canvas.save();
                canvas.clipPath(eeTextPath);
                eeSheenPaint.setShader(new LinearGradient(
                        sweepX - dp(26), centerY - dp(40),
                        sweepX + dp(26), centerY + dp(40),
                        new int[]{
                                Color.parseColor("#00FFFFFF"),
                                Color.parseColor("#CCFFFFFF"),
                                Color.parseColor("#00FFFFFF")
                        },
                        new float[]{0f, 0.5f, 1f},
                        Shader.TileMode.CLAMP
                ));
                canvas.drawRect(eeDrawX - dp(20), centerY - heroScale * 0.6f,
                        eeDrawX + eeWidth + dp(20), centerY + heroScale * 0.6f, eeSheenPaint);
                canvas.restore();
            }

            canvas.restore();
        }

        if (shaken) {
            canvas.restore();
        }

        // 9. Bottom title "HYJ刷題" slides up & fades in at the very bottom (0.48 -> 0.78)
        if (progress >= 0.48f) {
            float botT = clamp01((progress - 0.48f) / 0.30f);
            float ease = 1f - (1f - botT) * (1f - botT) * (1f - botT);
            float yBase = cachedH - dp(46) + dp(18) * (1f - ease);

            // Small golden accent bar above text
            float barW = dp(30) * ease;
            float barH = dp(3);
            bottomAccentPaint.setAlpha((int) (240 * ease));
            canvas.drawRoundRect(
                    centerX - barW * 0.5f,
                    yBase - dp(28),
                    centerX + barW * 0.5f,
                    yBase - dp(28) + barH,
                    barH * 0.5f,
                    barH * 0.5f,
                    bottomAccentPaint
            );

            bottomTextPaint.setAlpha((int) (255 * ease));
            canvas.drawText("HYJ 刷題", centerX, yBase, bottomTextPaint);
        }
    }

    private void drawPartialPath(Canvas canvas, PathMeasure pm, float startFrac, float endFrac,
                                 float outerW, float midW, float coreW, float hotW, float alphaFactor) {
        float len = pm.getLength();
        if (len <= 0f) return;
        drawSegmentPath.reset();
        pm.getSegment(len * startFrac, len * endFrac, drawSegmentPath, true);

        boltOuterGlowPaint.setStrokeWidth(outerW);
        boltOuterGlowPaint.setAlpha((int) (75 * alphaFactor));
        canvas.drawPath(drawSegmentPath, boltOuterGlowPaint);

        boltMidGlowPaint.setStrokeWidth(midW);
        boltMidGlowPaint.setAlpha((int) (175 * alphaFactor));
        canvas.drawPath(drawSegmentPath, boltMidGlowPaint);

        boltCorePaint.setStrokeWidth(coreW);
        boltCorePaint.setAlpha((int) (255 * alphaFactor));
        canvas.drawPath(drawSegmentPath, boltCorePaint);

        boltHotCorePaint.setStrokeWidth(hotW);
        boltHotCorePaint.setAlpha((int) (245 * alphaFactor));
        canvas.drawPath(drawSegmentPath, boltHotCorePaint);
    }

    private void drawArcBranch(Canvas canvas, PathMeasure pm, float endFrac, float alphaFactor) {
        float len = pm.getLength();
        if (len <= 0f || endFrac <= 0f || alphaFactor <= 0.01f) return;
        drawSegmentPath.reset();
        pm.getSegment(0f, len * endFrac, drawSegmentPath, true);
        branchPaint.setStrokeWidth(dp(2.6f));
        branchPaint.setAlpha((int) (210 * alphaFactor));
        canvas.drawPath(drawSegmentPath, branchPaint);
    }

    /**
     * Elastic spring overshoot curve: bursts from 0 -> ~1.24 -> 0.94 -> 1.03 -> 1.0
     */
    private static float springBounce(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        return (float) (1.0 - Math.exp(-6.2 * t) * Math.cos(10.5 * t));
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private float dp(float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private float sp(float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, value, getResources().getDisplayMetrics());
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimation();
        super.onDetachedFromWindow();
    }
}
