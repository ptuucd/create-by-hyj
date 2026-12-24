package io.github.ptuucd.hyjquiz;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Custom 60fps Canvas animated EE Lightning Pet (v2.0):
 * - 10 visually escalating evolution forms (Lv.1 微電火花 .. Lv.10 終極創世雷皇)
 * - 4 customizable body silhouettes (經典電寶 / 機甲戰核 / 量子晶體 / 電能萌貓)
 * - 6 color themes, 4 eye/visor styles, and 5 gear/accessory presets
 * - Proportionally scaled for both 230dp stage view and 68dp floating quiz companion mode!
 */
public class EEPetView extends View {

    public static final int REACTION_NORMAL = 0;
    public static final int REACTION_CORRECT = 1;
    public static final int REACTION_WRONG = 2;

    public interface OnPetTapListener {
        void onPetTapped();
    }

    // Color themes: {primary, secondary, accent, auraRGB, darkShellTop, darkShellBot, lightShellTop, lightShellBot}
    private static final int[][] THEMES = {
            // 0: 雷霆電藍 (Default)
            {0xFF38BDF8, 0xFF2563EB, 0xFFFACC15, 0xFF38BDF8, 0xFF1E293B, 0xFF0F172A, 0xFFFFFFFF, 0xFFE2E8F0},
            // 1: 緋紅超載
            {0xFFFB7185, 0xFFE11D48, 0xFFFB923C, 0xFFF43F5E, 0xFF2B1422, 0xFF160B14, 0xFFFFF1F2, 0xFFFECDD3},
            // 2: 量子幻紫
            {0xFFC084FC, 0xFF7C3AED, 0xFFF472B6, 0xFFA855F7, 0xFF1E1638, 0xFF110C24, 0xFFFAF5FF, 0xFFE9D5FF},
            // 3: 駭客翡翠
            {0xFF34D399, 0xFF059669, 0xFFA3E635, 0xFF10B981, 0xFF0F2922, 0xFF081915, 0xFFECFDF5, 0xFFD1FAE5},
            // 4: 聖耀黑金
            {0xFFFACC15, 0xFFD97706, 0xFFFEF08A, 0xFFF59E0B, 0xFF1F1C14, 0xFF0F0D09, 0xFFFFFBEB, 0xFFFEF3C7},
            // 5: 冰霜極光
            {0xFF67E8F9, 0xFF6366F1, 0xFFA5F3FC, 0xFF38BDF8, 0xFF132238, 0xFF0A1426, 0xFFF0F9FF, 0xFFE0F2FE}
    };

    private final Paint auraPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chargePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint visorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cheekPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boltPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crownPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wingGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint armorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bladePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF bodyRect = new RectF();
    private final RectF chargeRect = new RectF();
    private final RectF capRect = new RectF();
    private final RectF smileRect = new RectF();
    private final RectF orbitRect = new RectF();
    private final RectF visorRect = new RectF();
    private final Path bodyClipPath = new Path();
    private final Path boltPath = new Path();
    private final Path crownPath = new Path();
    private final Path wingPath = new Path();
    private final Path happyEyePath = new Path();
    private final Path detailPath = new Path();

    private ValueAnimator idleAnim;
    private float phase = 0f;
    private float tapBounce = 0f;
    private int activeReaction = REACTION_NORMAL;

    private int batteryPercent = 65;
    private int level = 1;
    private int colorTheme = 0;
    private int bodyStyle = 0;
    private int eyeStyle = 0;
    private int accessoryStyle = 0;
    private boolean darkMode = false;
    private boolean compactMode = false;
    private OnPetTapListener tapListener;

    private static final float[] SPARK_ANGLES = {
            -2.7f, -2.0f, -1.2f, -0.45f, 0.35f, 1.05f, 1.95f, 2.75f
    };

    public EEPetView(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);

        shadowPaint.setColor(Color.argb(42, 15, 23, 42));
        bodyBorderPaint.setStyle(Paint.Style.STROKE);

        facePaint.setStyle(Paint.Style.FILL);
        facePaint.setStrokeCap(Paint.Cap.ROUND);
        visorPaint.setStyle(Paint.Style.FILL);
        cheekPaint.setColor(Color.argb(110, 251, 113, 133));

        boltPaint.setStyle(Paint.Style.FILL);
        sparkPaint.setStyle(Paint.Style.STROKE);
        sparkPaint.setStrokeCap(Paint.Cap.ROUND);
        crownPaint.setStyle(Paint.Style.FILL);

        wingPaint.setStyle(Paint.Style.STROKE);
        wingPaint.setStrokeCap(Paint.Cap.ROUND);
        wingPaint.setStrokeJoin(Paint.Join.ROUND);

        wingGlowPaint.setStyle(Paint.Style.STROKE);
        wingGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        wingGlowPaint.setStrokeJoin(Paint.Join.ROUND);

        haloPaint.setStyle(Paint.Style.STROKE);
        orbPaint.setStyle(Paint.Style.FILL);
        armorPaint.setStyle(Paint.Style.FILL);
        bladePaint.setStyle(Paint.Style.FILL);

        setOnClickListener(v -> {
            triggerReaction(REACTION_NORMAL);
            try {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            } catch (Throwable ignored) {
            }
            if (tapListener != null) {
                tapListener.onPetTapped();
            }
        });
    }

    public void setCompactMode(boolean compact) {
        this.compactMode = compact;
        setClickable(!compact);
        setFocusable(!compact);
        invalidate();
    }

    public void setOnPetTapListener(OnPetTapListener listener) {
        this.tapListener = listener;
    }

    public void updateState(EEPetManager.PetState state, boolean dark) {
        int dispLv = state != null ? state.effectiveDisplayLevel() : 1;
        updateState(state, dark, dispLv);
    }

    public void updateState(EEPetManager.PetState state, boolean dark, int displayLevel) {
        if (state != null) {
            this.batteryPercent = state.batteryPercent;
            if (state.appearance != null) {
                this.colorTheme = state.appearance.colorTheme;
                this.bodyStyle = state.appearance.bodyStyle;
                this.eyeStyle = state.appearance.eyeStyle;
                this.accessoryStyle = state.appearance.accessoryStyle;
            }
        }
        this.level = Math.max(1, Math.min(EEPetManager.MAX_LEVEL, displayLevel));
        this.darkMode = dark;
        updateShaders(getWidth(), getHeight());
        invalidate();
    }

    public void triggerCelebration() {
        triggerReaction(REACTION_CORRECT);
    }

    public void triggerReaction(int reactionType) {
        this.activeReaction = reactionType;
        this.tapBounce = 1.0f;
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startIdleAnimation();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopIdleAnimation();
        super.onDetachedFromWindow();
    }

    private void startIdleAnimation() {
        stopIdleAnimation();
        idleAnim = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2.0));
        idleAnim.setDuration(2600L);
        idleAnim.setRepeatCount(ValueAnimator.INFINITE);
        idleAnim.setInterpolator(new LinearInterpolator());
        idleAnim.addUpdateListener(a -> {
            phase = (Float) a.getAnimatedValue();
            if (tapBounce > 0.005f) {
                tapBounce *= 0.89f;
            } else {
                tapBounce = 0f;
                activeReaction = REACTION_NORMAL;
            }
            invalidate();
        });
        idleAnim.start();
    }

    private void stopIdleAnimation() {
        if (idleAnim != null) {
            idleAnim.cancel();
            idleAnim = null;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateShaders(w, h);
    }

    private int[] currentTheme() {
        int idx = Math.max(0, Math.min(THEMES.length - 1, colorTheme));
        return THEMES[idx];
    }

    private void updateShaders(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float cx = w * 0.5f;
        float cy = compactMode ? h * 0.52f : h * 0.54f;
        float r = Math.min(w, h) * 0.49f;
        int[] th = currentTheme();

        int auraBase;
        if (level >= 10) {
            auraBase = Color.rgb(168, 85, 247); // Cosmic aurora core
        } else if (level >= 5 && colorTheme == 0) {
            auraBase = Color.rgb(250, 204, 21); // Thunder gold
        } else if (batteryPercent < 30) {
            auraBase = Color.rgb(148, 163, 184);
        } else {
            auraBase = th[3];
        }
        int rC = Color.red(auraBase), gC = Color.green(auraBase), bC = Color.blue(auraBase);
        int coreA = batteryPercent < 30 ? 52 : (level >= 8 ? 130 : (level >= 5 ? 112 : 92));
        int midA = coreA / 3;
        auraPaint.setShader(new RadialGradient(
                cx, cy, r,
                new int[]{Color.argb(coreA, rC, gC, bC), Color.argb(midA, rC, gC, bC), Color.argb(0, rC, gC, bC)},
                new float[]{0f, 0.56f, 1f},
                Shader.TileMode.CLAMP
        ));

        // Body shell: sleek dark metallic look in darkMode, OR for bodyStyle=1 (Mecha) & theme 4 (Black-Gold)
        boolean forceDarkShell = darkMode || bodyStyle == 1 || colorTheme == 4 || level >= 6;
        bodyPaint.setShader(new LinearGradient(
                cx - r * 0.5f, cy - r * 0.5f,
                cx + r * 0.5f, cy + r * 0.6f,
                forceDarkShell
                        ? new int[]{th[4], th[5]}
                        : new int[]{th[6], th[7]},
                null,
                Shader.TileMode.CLAMP
        ));

        int chargeTop = batteryPercent < 30 ? Color.parseColor("#F87171")
                : (colorTheme == 0 && batteryPercent >= 85 ? Color.parseColor("#FACC15") : th[0]);
        int chargeBot = batteryPercent < 30 ? Color.parseColor("#EF4444")
                : (colorTheme == 0 && batteryPercent >= 85 ? Color.parseColor("#F59E0B") : th[1]);
        chargePaint.setShader(new LinearGradient(
                0f, cy - r * 0.42f, 0f, cy + r * 0.55f,
                new int[]{chargeTop, chargeBot},
                null,
                Shader.TileMode.CLAMP
        ));

        capPaint.setColor(level >= 3 ? th[2] : th[0]);
        bodyBorderPaint.setColor(level >= 6 ? th[2] : th[0]);
        boltPaint.setColor(level >= 10 ? Color.WHITE : th[2]);
        crownPaint.setColor(th[2]);
        wingPaint.setColor(level >= 7 ? th[2] : th[0]);
        wingGlowPaint.setColor(Color.argb(85, Color.red(th[0]), Color.green(th[0]), Color.blue(th[0])));
        haloPaint.setColor(Color.argb(165, Color.red(th[2]), Color.green(th[2]), Color.blue(th[2])));
        armorPaint.setColor(th[4]);
        bladePaint.setColor(th[0]);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        int[] th = currentTheme();
        float cx = w * 0.5f;
        float cy = compactMode ? h * 0.52f : h * 0.54f;
        float unit = Math.min(w, h);

        // Scale strokes cleanly for both 230dp stage and 68dp floating mini companion!
        float sBody = Math.max(dpf(1.3f), unit * 0.013f);
        float sWing = Math.max(dpf(1.4f), unit * 0.015f);
        float sHalo = Math.max(dpf(1.1f), unit * 0.011f);
        bodyBorderPaint.setStrokeWidth(sBody);
        wingPaint.setStrokeWidth(sWing);
        wingGlowPaint.setStrokeWidth(sWing * 2.4f);
        haloPaint.setStrokeWidth(sHalo);
        sparkPaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.012f));
        facePaint.setStrokeWidth(Math.max(dpf(1.3f), unit * 0.013f));

        // Effective visual gear flags combining Level + Custom Accessory Style!
        boolean minimalMode = (accessoryStyle == 4);
        boolean showWings = !minimalMode && (level >= 4 || accessoryStyle == 1);
        boolean showSixWings = !minimalMode && level >= 9;
        boolean showCrown = !minimalMode && (level >= 3 || accessoryStyle == 2);
        boolean showHaloRing = !minimalMode && (level >= 5 || accessoryStyle == 2);
        boolean showBlades = !minimalMode && (level >= 6 || accessoryStyle == 3);
        boolean showHexArray = !minimalMode && level >= 7;
        boolean showQuantumRings = !minimalMode && level >= 8;
        boolean showSpears = !minimalMode && level >= 9;
        boolean showGenesisAura = !minimalMode && level >= 10;

        // Idle gentle float + tap/reaction transform
        float bob = (float) Math.sin(phase) * (unit * 0.024f);
        float shakeX = (activeReaction == REACTION_WRONG && tapBounce > 0.05f)
                ? (float) Math.sin(tapBounce * Math.PI * 5f) * (unit * 0.045f) * tapBounce
                : 0f;
        float bounceScaleX = 1f + (float) Math.sin(tapBounce * Math.PI * 2.5f) * 0.13f * tapBounce;
        float bounceScaleY = 1f - (float) Math.sin(tapBounce * Math.PI * 2.5f) * 0.11f * tapBounce;
        float bounceLift = (activeReaction == REACTION_WRONG)
                ? -tapBounce * (unit * 0.02f)
                : -tapBounce * (unit * (activeReaction == REACTION_CORRECT ? 0.075f : 0.05f));

        // 1. Seamless Electric Aura Halo
        canvas.drawCircle(cx, cy, unit * 0.49f, auraPaint);

        // 2. Lv.7+ Rotating Hexagram Electromagnetic Array behind pet!
        if (showHexArray) {
            drawHexagramArray(canvas, cx, cy + bob * 0.35f, unit * 0.38f, th[0], th[2]);
        }

        // 3. Lv.5+ Outer Halo Ring (Lv.10 rotates with prismatic aurora highlight!)
        if (showHaloRing) {
            float ringR = unit * (0.37f + 0.014f * (float) Math.sin(phase * 2f));
            if (showGenesisAura) {
                int auroraColor = blendRgb(th[0], th[2], 0.5f + 0.5f * (float) Math.sin(phase * 2f));
                haloPaint.setColor(Color.argb(190, Color.red(auroraColor), Color.green(auroraColor), Color.blue(auroraColor)));
            } else {
                haloPaint.setColor(Color.argb(135 + (int) (45 * Math.sin(phase * 2f)),
                        Color.red(th[2]), Color.green(th[2]), Color.blue(th[2])));
            }
            canvas.drawCircle(cx, cy + bob * 0.5f, ringR, haloPaint);
        }

        // 4. Lv.8+ Dual Counter-Rotating 3D Tilted Quantum Orbital Rings
        if (showQuantumRings) {
            drawQuantumOrbitals(canvas, cx, cy + bob * 0.4f, unit * 0.41f, unit * 0.16f, th[0], th[2]);
        }

        // 5. Soft ground shadow (full stage mode only)
        if (!compactMode) {
            float shadowW = unit * 0.27f * (1f - (bob / Math.max(1f, unit * 0.15f)));
            canvas.drawOval(cx - shadowW, cy + unit * 0.34f, cx + shadowW, cy + unit * 0.40f, shadowPaint);
        }

        // 6. Pet Body + Wings + Armor + Crown + Face Transform
        canvas.save();
        canvas.translate(shakeX, bob + bounceLift);
        canvas.scale(bounceScaleX, bounceScaleY, cx, cy);

        float bw = unit * 0.40f;
        float bh = unit * 0.47f;
        float left = cx - bw * 0.5f;
        float top = cy - bh * 0.5f;
        float right = cx + bw * 0.5f;
        float bottom = cy + bh * 0.5f;
        float bodyRadius = bw * 0.28f;

        // 6a. Wings (Lv.4+ twin wings, Lv.7+ double-tier dragon wings, Lv.9+ 6-wing seraphic thunder wings!)
        if (showWings) {
            if (showSixWings) {
                drawLightningWing(canvas, left - unit * 0.01f, cy - bh * 0.18f, -1f, bw * 0.42f, -0.35f, th[2], true);
                drawLightningWing(canvas, right + unit * 0.01f, cy - bh * 0.18f, 1f, bw * 0.42f, -0.35f, th[2], true);
                drawLightningWing(canvas, left - unit * 0.015f, cy + bh * 0.02f, -1f, bw * 0.48f, 0f, th[0], true);
                drawLightningWing(canvas, right + unit * 0.015f, cy + bh * 0.02f, 1f, bw * 0.48f, 0f, th[0], true);
                drawLightningWing(canvas, left - unit * 0.01f, cy + bh * 0.20f, -1f, bw * 0.34f, 0.30f, th[2], false);
                drawLightningWing(canvas, right + unit * 0.01f, cy + bh * 0.20f, 1f, bw * 0.34f, 0.30f, th[2], false);
            } else if (level >= 7 && !minimalMode) {
                drawLightningWing(canvas, left - unit * 0.01f, cy - bh * 0.10f, -1f, bw * 0.42f, -0.20f, th[2], true);
                drawLightningWing(canvas, right + unit * 0.01f, cy - bh * 0.10f, 1f, bw * 0.42f, -0.20f, th[2], true);
                drawLightningWing(canvas, left - unit * 0.01f, cy + bh * 0.12f, -1f, bw * 0.34f, 0.22f, th[0], false);
                drawLightningWing(canvas, right + unit * 0.01f, cy + bh * 0.12f, 1f, bw * 0.34f, 0.22f, th[0], false);
            } else {
                drawLightningWing(canvas, left - unit * 0.012f, cy, -1f, bw * 0.34f, 0f, level >= 5 ? th[2] : th[0], level >= 5);
                drawLightningWing(canvas, right + unit * 0.012f, cy, 1f, bw * 0.34f, 0f, level >= 5 ? th[2] : th[0], level >= 5);
            }
        }

        // 6b. Lv.6+ / Blade Accessory: Twin Hovering Plasma Energy Blades + Mecha Pauldrons!
        if (showBlades) {
            drawPlasmaBlade(canvas, left - bw * 0.18f, cy + bh * 0.08f, -1f, bh * 0.42f, th[0], th[2]);
            drawPlasmaBlade(canvas, right + bw * 0.18f, cy + bh * 0.08f, 1f, bh * 0.42f, th[0], th[2]);
        }

        // 6c. Lv.9+ 4 Hovering Thunder Spears flanking upper/lower diagonals
        if (showSpears) {
            drawFloatingSpears(canvas, cx, cy, unit * 0.38f, th[2], th[0]);
        }

        // 6d. Cyber-Cat Lightning Tail behind body if bodyStyle == 3
        if (bodyStyle == 3) {
            float tailWag = (float) Math.sin(phase * 2f) * bw * 0.08f;
            wingPaint.setColor(th[2]);
            detailPath.reset();
            detailPath.moveTo(right - bw * 0.08f, bottom - bh * 0.14f);
            detailPath.lineTo(right + bw * 0.22f, bottom - bh * 0.22f + tailWag);
            detailPath.lineTo(right + bw * 0.14f, bottom - bh * 0.36f + tailWag);
            detailPath.lineTo(right + bw * 0.32f, bottom - bh * 0.48f + tailWag * 1.2f);
            canvas.drawPath(detailPath, wingPaint);
        }

        // 6e. Top Terminal / Cat Ears / Mecha Crest depending on bodyStyle
        float capH = bh * 0.10f;
        if (bodyStyle == 0) {
            float capW = bw * 0.36f;
            capRect.set(cx - capW * 0.5f, top - capH * 0.85f, cx + capW * 0.5f, top + capH * 0.3f);
            canvas.drawRoundRect(capRect, unit * 0.025f, unit * 0.025f, capPaint);
        } else if (bodyStyle == 1) {
            // Mecha armored shoulder pauldrons & top crest
            drawMechaCrestAndPauldrons(canvas, left, top, right, bottom, bw, bh, th[0], th[2]);
        } else if (bodyStyle == 3) {
            // Sharp electric cat ears
            drawCatEars(canvas, left, top, right, bw, bh, th[0], th[2]);
        }

        // 6f. Lv.2 Antenna Spark (when no crown)
        if (level == 2 && !showCrown) {
            float tipY = top - capH * 1.15f;
            float pulse = 0.75f + 0.25f * (float) Math.sin(phase * 3f);
            sparkPaint.setColor(th[0]);
            sparkPaint.setAlpha(235);
            canvas.drawLine(cx, tipY, cx, tipY - unit * 0.042f * pulse, sparkPaint);
            canvas.drawLine(cx - unit * 0.03f * pulse, tipY - unit * 0.015f, cx - unit * 0.056f * pulse, tipY - unit * 0.042f * pulse, sparkPaint);
            canvas.drawLine(cx + unit * 0.03f * pulse, tipY - unit * 0.015f, cx + unit * 0.056f * pulse, tipY - unit * 0.042f * pulse, sparkPaint);
        }

        // 6g. Crown (Lv.3+ 3-spike, Lv.5+ jeweled, Lv.8+ twin superconductor horns, Lv.9+ 5-spike Imperial Crown!)
        if (showCrown) {
            drawEvolutionCrown(canvas, cx, top - (bodyStyle == 0 ? capH * 0.82f : capH * 0.35f), bw, bh, th[0], th[2]);
        }

        // 6h. Main Body Silhouette + Clipped Liquid Energy Gauge
        buildBodySilhouettePath(bodyClipPath, left, top, right, bottom, bodyRadius);
        canvas.drawPath(bodyClipPath, bodyPaint);

        canvas.save();
        canvas.clipPath(bodyClipPath);
        float pad = Math.max(dpf(2f), unit * 0.019f);
        float fillFrac = Math.max(0.16f, Math.min(1f, batteryPercent / 100f));
        float innerH = (bottom - top) - pad * 2f;
        float fillTop = (bottom - pad) - innerH * fillFrac;
        chargeRect.set(left + pad, fillTop, right - pad, bottom - pad);
        float chargeCorner = Math.min(bodyRadius * 0.65f, chargeRect.height() * 0.45f);
        canvas.drawRoundRect(chargeRect, chargeCorner, chargeCorner, chargePaint);

        // Crystal facet highlight lines for bodyStyle == 2
        if (bodyStyle == 2) {
            sparkPaint.setColor(Color.argb(95, 255, 255, 255));
            canvas.drawLine(cx, top, cx - bw * 0.25f, cy, sparkPaint);
            canvas.drawLine(cx, top, cx + bw * 0.25f, cy, sparkPaint);
            canvas.drawLine(cx - bw * 0.25f, cy, cx, bottom, sparkPaint);
            canvas.drawLine(cx + bw * 0.25f, cy, cx, bottom, sparkPaint);
        }
        // Mecha armor tech lines for bodyStyle == 1 or Lv.6+
        if (bodyStyle == 1 || level >= 6) {
            sparkPaint.setColor(Color.argb(115, Color.red(th[2]), Color.green(th[2]), Color.blue(th[2])));
            canvas.drawLine(left + bw * 0.12f, bottom - bh * 0.34f, left + bw * 0.26f, bottom - bh * 0.34f, sparkPaint);
            canvas.drawLine(right - bw * 0.26f, bottom - bh * 0.34f, right - bw * 0.12f, bottom - bh * 0.34f, sparkPaint);
        }
        canvas.restore();

        // Outer luminous rim border
        canvas.drawPath(bodyClipPath, bodyBorderPaint);

        // Chest lightning emblem
        float bCx = cx;
        float bCy = bottom - bh * 0.21f;
        float bS = bw * 0.155f;
        boltPath.reset();
        boltPath.moveTo(bCx + bS * 0.25f, bCy - bS * 0.95f);
        boltPath.lineTo(bCx - bS * 0.55f, bCy + bS * 0.10f);
        boltPath.lineTo(bCx - bS * 0.05f, bCy + bS * 0.10f);
        boltPath.lineTo(bCx - bS * 0.28f, bCy + bS * 0.95f);
        boltPath.lineTo(bCx + bS * 0.55f, bCy - bS * 0.12f);
        boltPath.lineTo(bCx + bS * 0.06f, bCy - bS * 0.12f);
        boltPath.close();
        canvas.drawPath(boltPath, boltPaint);

        // 6i. Customizable Face & Eyes!
        drawFace(canvas, cx, top, bw, bh, th[0], th[2]);

        canvas.restore();

        // 7. Orbiting Electric Spark Orbs (Lv.2: 1 orb, Lv.5+: 2 orbs, Lv.7+: 3 orbs, Lv.10: 4 radiant star cores!)
        if (level >= 2) {
            int orbCount = minimalMode ? 1
                    : (level >= 10 ? 4 : (level >= 7 ? 3 : (level >= 5 ? 2 : 1)));
            float orbitRx = unit * 0.36f;
            float orbitRy = unit * 0.15f;
            float orbR = Math.max(dpf(2.2f), unit * (level >= 6 ? 0.023f : 0.019f));
            for (int i = 0; i < orbCount; i++) {
                double ang = phase + (Math.PI * 2.0 * i / orbCount);
                float ox = cx + (float) Math.cos(ang) * orbitRx;
                float oy = cy + bob * 0.4f + (float) Math.sin(ang) * orbitRy;
                orbPaint.setColor(i % 2 == 0 ? th[2] : th[0]);
                canvas.drawCircle(ox, oy, orbR, orbPaint);
                if (level >= 8) {
                    orbPaint.setColor(Color.WHITE);
                    canvas.drawCircle(ox, oy, orbR * 0.45f, orbPaint);
                }
            }
        }

        // 8. Lv.10 Ambient Genesis Lightning Arcs crackling softly around perimeter!
        if (showGenesisAura && !compactMode) {
            float arcPhase = (phase * 1.5f) % (float) (Math.PI * 2.0);
            float a1 = arcPhase;
            float a2 = arcPhase + 0.55f;
            float rArc = unit * 0.41f;
            float ax1 = cx + (float) Math.cos(a1) * rArc;
            float ay1 = cy + (float) Math.sin(a1) * rArc;
            float amx = cx + (float) Math.cos((a1 + a2) * 0.5f) * (rArc + unit * 0.04f);
            float amy = cy + (float) Math.sin((a1 + a2) * 0.5f) * (rArc + unit * 0.04f);
            float ax2 = cx + (float) Math.cos(a2) * rArc;
            float ay2 = cy + (float) Math.sin(a2) * rArc;
            sparkPaint.setColor(Color.WHITE);
            sparkPaint.setAlpha(185);
            canvas.drawLine(ax1, ay1, amx, amy, sparkPaint);
            canvas.drawLine(amx, amy, ax2, ay2, sparkPaint);
        }

        // 9. Tap / Reaction Electric Spark Burst!
        if (tapBounce > 0.04f) {
            float burst = 1f - tapBounce;
            int burstColor1 = activeReaction == REACTION_CORRECT ? 0xFF4ADE80
                    : (activeReaction == REACTION_WRONG ? 0xFF38BDF8 : th[2]);
            int burstColor2 = activeReaction == REACTION_CORRECT ? 0xFFFACC15 : th[0];
            for (int i = 0; i < SPARK_ANGLES.length; i++) {
                float a = SPARK_ANGLES[i];
                float dist = unit * (0.24f + 0.22f * burst);
                float len = unit * 0.055f * tapBounce;
                float x1 = cx + (float) Math.cos(a) * dist;
                float y1 = cy + (float) Math.sin(a) * dist;
                float x0 = x1 - (float) Math.cos(a) * len;
                float y0 = y1 - (float) Math.sin(a) * len;
                sparkPaint.setColor(i % 2 == 0 ? burstColor1 : burstColor2);
                sparkPaint.setAlpha((int) (255 * tapBounce));
                canvas.drawLine(x0, y0, x1, y1, sparkPaint);
            }
        }
    }

    private void buildBodySilhouettePath(Path p, float left, float top, float right, float bottom, float radius) {
        p.reset();
        float bw = right - left;
        float bh = bottom - top;
        if (bodyStyle == 1) {
            // Armored octagonal Mecha Core
            float ch = bw * 0.22f;
            p.moveTo(left + ch, top);
            p.lineTo(right - ch, top);
            p.lineTo(right, top + ch);
            p.lineTo(right, bottom - ch);
            p.lineTo(right - ch, bottom);
            p.lineTo(left + ch, bottom);
            p.lineTo(left, bottom - ch);
            p.lineTo(left, top + ch);
            p.close();
        } else if (bodyStyle == 2) {
            // Faceted Quantum Energy Crystal
            float cx = (left + right) * 0.5f;
            float cy = (top + bottom) * 0.5f;
            p.moveTo(cx, top - bh * 0.06f);
            p.lineTo(right + bw * 0.05f, cy - bh * 0.14f);
            p.lineTo(right - bw * 0.06f, bottom - bh * 0.08f);
            p.lineTo(cx, bottom + bh * 0.05f);
            p.lineTo(left + bw * 0.06f, bottom - bh * 0.08f);
            p.lineTo(left - bw * 0.05f, cy - bh * 0.14f);
            p.close();
        } else {
            // Classic Battery (0) & Cyber Cat (3) rounded sleek body
            bodyRect.set(left, top, right, bottom);
            p.addRoundRect(bodyRect, radius, radius, Path.Direction.CW);
        }
    }

    private void drawMechaCrestAndPauldrons(Canvas c, float left, float top, float right, float bottom,
                                            float bw, float bh, int primary, int accent) {
        float cx = (left + right) * 0.5f;
        // Left shoulder pauldron
        armorPaint.setColor(Color.parseColor("#1E293B"));
        detailPath.reset();
        detailPath.moveTo(left + bw * 0.05f, top + bh * 0.06f);
        detailPath.lineTo(left - bw * 0.18f, top + bh * 0.16f);
        detailPath.lineTo(left - bw * 0.12f, top + bh * 0.36f);
        detailPath.lineTo(left + bw * 0.04f, top + bh * 0.30f);
        detailPath.close();
        c.drawPath(detailPath, armorPaint);
        bodyBorderPaint.setColor(primary);
        c.drawPath(detailPath, bodyBorderPaint);

        // Right shoulder pauldron
        detailPath.reset();
        detailPath.moveTo(right - bw * 0.05f, top + bh * 0.06f);
        detailPath.lineTo(right + bw * 0.18f, top + bh * 0.16f);
        detailPath.lineTo(right + bw * 0.12f, top + bh * 0.36f);
        detailPath.lineTo(right - bw * 0.04f, top + bh * 0.30f);
        detailPath.close();
        c.drawPath(detailPath, armorPaint);
        c.drawPath(detailPath, bodyBorderPaint);

        // V-fin mecha forehead crest
        wingPaint.setColor(accent);
        c.drawLine(cx, top - bh * 0.02f, cx - bw * 0.24f, top - bh * 0.15f, wingPaint);
        c.drawLine(cx, top - bh * 0.02f, cx + bw * 0.24f, top - bh * 0.15f, wingPaint);
    }

    private void drawCatEars(Canvas c, float left, float top, float right, float bw, float bh, int primary, int accent) {
        armorPaint.setColor(darkMode || colorTheme == 4 ? Color.parseColor("#1E293B") : Color.parseColor("#E2E8F0"));
        // Left ear
        detailPath.reset();
        detailPath.moveTo(left + bw * 0.06f, top + bh * 0.12f);
        detailPath.lineTo(left - bw * 0.04f, top - bh * 0.17f);
        detailPath.lineTo(left + bw * 0.30f, top + bh * 0.02f);
        detailPath.close();
        c.drawPath(detailPath, armorPaint);
        bodyBorderPaint.setColor(primary);
        c.drawPath(detailPath, bodyBorderPaint);

        // Right ear
        detailPath.reset();
        detailPath.moveTo(right - bw * 0.06f, top + bh * 0.12f);
        detailPath.lineTo(right + bw * 0.04f, top - bh * 0.17f);
        detailPath.lineTo(right - bw * 0.30f, top + bh * 0.02f);
        detailPath.close();
        c.drawPath(detailPath, armorPaint);
        c.drawPath(detailPath, bodyBorderPaint);

        // Inner glowing ear triangles
        orbPaint.setColor(accent);
        detailPath.reset();
        detailPath.moveTo(left + bw * 0.09f, top + bh * 0.07f);
        detailPath.lineTo(left + bw * 0.03f, top - bh * 0.09f);
        detailPath.lineTo(left + bw * 0.22f, top + bh * 0.02f);
        detailPath.close();
        c.drawPath(detailPath, orbPaint);

        detailPath.reset();
        detailPath.moveTo(right - bw * 0.09f, top + bh * 0.07f);
        detailPath.lineTo(right - bw * 0.03f, top - bh * 0.09f);
        detailPath.lineTo(right - bw * 0.22f, top + bh * 0.02f);
        detailPath.close();
        c.drawPath(detailPath, orbPaint);
    }

    private void drawEvolutionCrown(Canvas c, float cx, float crY, float bw, float bh, int primary, int accent) {
        crownPaint.setColor(accent);
        float crW = bw * (level >= 9 ? 0.56f : (level >= 5 ? 0.44f : 0.36f));
        float crH = bh * (level >= 9 ? 0.22f : (level >= 5 ? 0.18f : 0.14f));
        crownPath.reset();
        if (level >= 9) {
            // 5-Spike Imperial Thunder Crown
            crownPath.moveTo(cx - crW * 0.50f, crY);
            crownPath.lineTo(cx - crW * 0.52f, crY - crH * 0.72f);
            crownPath.lineTo(cx - crW * 0.32f, crY - crH * 0.32f);
            crownPath.lineTo(cx - crW * 0.22f, crY - crH * 0.90f);
            crownPath.lineTo(cx - crW * 0.09f, crY - crH * 0.40f);
            crownPath.lineTo(cx, crY - crH * 1.15f);
            crownPath.lineTo(cx + crW * 0.09f, crY - crH * 0.40f);
            crownPath.lineTo(cx + crW * 0.22f, crY - crH * 0.90f);
            crownPath.lineTo(cx + crW * 0.32f, crY - crH * 0.32f);
            crownPath.lineTo(cx + crW * 0.52f, crY - crH * 0.72f);
            crownPath.lineTo(cx + crW * 0.50f, crY);
            crownPath.close();
        } else {
            crownPath.moveTo(cx - crW * 0.5f, crY);
            crownPath.lineTo(cx - crW * 0.44f, crY - crH * 0.82f);
            crownPath.lineTo(cx - crW * 0.16f, crY - crH * 0.36f);
            crownPath.lineTo(cx, crY - crH);
            crownPath.lineTo(cx + crW * 0.16f, crY - crH * 0.36f);
            crownPath.lineTo(cx + crW * 0.44f, crY - crH * 0.82f);
            crownPath.lineTo(cx + crW * 0.5f, crY);
            crownPath.close();
        }
        c.drawPath(crownPath, crownPaint);

        if (level >= 5) {
            orbPaint.setColor(primary);
            c.drawCircle(cx, crY - crH * 0.34f, Math.max(dpf(2f), bw * 0.045f), orbPaint);
            if (level >= 9) {
                orbPaint.setColor(Color.WHITE);
                c.drawCircle(cx - crW * 0.22f, crY - crH * 0.28f, Math.max(dpf(1.5f), bw * 0.03f), orbPaint);
                c.drawCircle(cx + crW * 0.22f, crY - crH * 0.28f, Math.max(dpf(1.5f), bw * 0.03f), orbPaint);
            }
        }

        // Lv.8+ Twin Superconductor Horns curving outward from crown base!
        if (level >= 8) {
            wingPaint.setColor(primary);
            detailPath.reset();
            detailPath.moveTo(cx - crW * 0.46f, crY - crH * 0.10f);
            detailPath.quadTo(cx - crW * 0.85f, crY - crH * 0.55f, cx - crW * 0.72f, crY - crH * 1.15f);
            c.drawPath(detailPath, wingPaint);

            detailPath.reset();
            detailPath.moveTo(cx + crW * 0.46f, crY - crH * 0.10f);
            detailPath.quadTo(cx + crW * 0.85f, crY - crH * 0.55f, cx + crW * 0.72f, crY - crH * 1.15f);
            c.drawPath(detailPath, wingPaint);
        }
    }

    private void drawFace(Canvas canvas, float cx, float top, float bw, float bh, int primary, int accent) {
        boolean forceDarkShell = darkMode || bodyStyle == 1 || colorTheme == 4 || level >= 6;
        int faceColor = (batteryPercent >= 68 && !forceDarkShell)
                ? Color.parseColor("#0F172A")
                : (forceDarkShell ? Color.WHITE : Color.parseColor("#0F172A"));

        float eyeY = top + bh * 0.38f;
        float eyeOffsetX = bw * 0.185f;
        float eyeR = bw * 0.056f;
        boolean blinking = (phase > 5.95f);

        if (eyeStyle == 1) {
            // 🕶️ Cyber Tactical Visor with live scanning beam!
            visorRect.set(cx - bw * 0.34f, eyeY - bh * 0.08f, cx + bw * 0.34f, eyeY + bh * 0.075f);
            visorPaint.setColor(Color.parseColor("#090F20"));
            canvas.drawRoundRect(visorRect, bh * 0.05f, bh * 0.05f, visorPaint);
            bodyBorderPaint.setColor(primary);
            canvas.drawRoundRect(visorRect, bh * 0.05f, bh * 0.05f, bodyBorderPaint);

            float scanX = cx + (float) Math.sin(phase * 2f) * (bw * 0.22f);
            orbPaint.setColor(tapBounce > 0.25f ? accent : primary);
            canvas.drawCircle(scanX, eyeY, Math.max(dpf(2f), bw * 0.048f), orbPaint);
            orbPaint.setColor(Color.WHITE);
            canvas.drawCircle(scanX, eyeY, Math.max(dpf(1f), bw * 0.022f), orbPaint);
            return;
        }

        if (eyeStyle == 3) {
            // 😎 Cool Angular Cyber Shades with diagonal reflection!
            visorPaint.setColor(Color.parseColor("#0B1120"));
            float lensW = bw * 0.27f;
            float lensH = bh * 0.125f;
            visorRect.set(cx - lensW - bw * 0.04f, eyeY - lensH * 0.5f, cx - bw * 0.04f, eyeY + lensH * 0.5f);
            canvas.drawRoundRect(visorRect, bh * 0.03f, bh * 0.03f, visorPaint);
            bodyBorderPaint.setColor(accent);
            canvas.drawRoundRect(visorRect, bh * 0.03f, bh * 0.03f, bodyBorderPaint);

            visorRect.set(cx + bw * 0.04f, eyeY - lensH * 0.5f, cx + lensW + bw * 0.04f, eyeY + lensH * 0.5f);
            canvas.drawRoundRect(visorRect, bh * 0.03f, bh * 0.03f, visorPaint);
            canvas.drawRoundRect(visorRect, bh * 0.03f, bh * 0.03f, bodyBorderPaint);
            canvas.drawLine(cx - bw * 0.04f, eyeY - lensH * 0.15f, cx + bw * 0.04f, eyeY - lensH * 0.15f, bodyBorderPaint);

            // Specular glint lines
            sparkPaint.setColor(Color.argb(180, 255, 255, 255));
            canvas.drawLine(cx - lensW * 0.72f, eyeY - lensH * 0.30f, cx - lensW * 0.42f, eyeY + lensH * 0.28f, sparkPaint);
            canvas.drawLine(cx + lensW * 0.32f, eyeY - lensH * 0.30f, cx + lensW * 0.62f, eyeY + lensH * 0.28f, sparkPaint);

            // Confident smirk
            facePaint.setColor(faceColor);
            facePaint.setStyle(Paint.Style.STROKE);
            float mouthY = eyeY + lensH * 0.95f;
            smileRect.set(cx - eyeR * 1.15f, mouthY - eyeR * 0.4f, cx + eyeR * 1.15f, mouthY + eyeR * 0.9f);
            canvas.drawArc(smileRect, 12f, 145f, false, facePaint);
            return;
        }

        if (eyeStyle == 2 && tapBounce <= 0.25f && batteryPercent >= 30 && !blinking) {
            // ⚡ Sharp Fierce Thunder God Eyes!
            orbPaint.setColor(accent);
            detailPath.reset();
            detailPath.moveTo(cx - eyeOffsetX - eyeR * 1.45f, eyeY - eyeR * 0.75f);
            detailPath.lineTo(cx - eyeOffsetX + eyeR * 1.05f, eyeY + eyeR * 0.15f);
            detailPath.lineTo(cx - eyeOffsetX - eyeR * 0.55f, eyeY + eyeR * 0.75f);
            detailPath.close();
            canvas.drawPath(detailPath, orbPaint);

            detailPath.reset();
            detailPath.moveTo(cx + eyeOffsetX + eyeR * 1.45f, eyeY - eyeR * 0.75f);
            detailPath.lineTo(cx + eyeOffsetX - eyeR * 1.05f, eyeY + eyeR * 0.15f);
            detailPath.lineTo(cx + eyeOffsetX + eyeR * 0.55f, eyeY + eyeR * 0.75f);
            detailPath.close();
            canvas.drawPath(detailPath, orbPaint);

            facePaint.setColor(faceColor);
            facePaint.setStyle(Paint.Style.STROKE);
            float mouthY = eyeY + eyeR * 1.7f;
            canvas.drawLine(cx - eyeR * 0.9f, mouthY + eyeR * 0.15f, cx + eyeR * 0.9f, mouthY - eyeR * 0.2f, facePaint);
            return;
        }

        // Classic Expressive Anime Eyes (also used during happy tap/correct reaction!)
        facePaint.setColor(faceColor);
        if (tapBounce > 0.25f && activeReaction != REACTION_WRONG) {
            facePaint.setStyle(Paint.Style.STROKE);
            drawHappyEye(canvas, cx - eyeOffsetX, eyeY, eyeR * 1.4f);
            drawHappyEye(canvas, cx + eyeOffsetX, eyeY, eyeR * 1.4f);
        } else if (batteryPercent < 30 || blinking) {
            facePaint.setStyle(Paint.Style.STROKE);
            canvas.drawLine(cx - eyeOffsetX - eyeR, eyeY, cx - eyeOffsetX + eyeR, eyeY, facePaint);
            canvas.drawLine(cx + eyeOffsetX - eyeR, eyeY, cx + eyeOffsetX + eyeR, eyeY, facePaint);
        } else {
            facePaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx - eyeOffsetX, eyeY, eyeR, facePaint);
            canvas.drawCircle(cx + eyeOffsetX, eyeY, eyeR, facePaint);
            facePaint.setColor(Color.WHITE);
            canvas.drawCircle(cx - eyeOffsetX - eyeR * 0.28f, eyeY - eyeR * 0.28f, eyeR * 0.34f, facePaint);
            canvas.drawCircle(cx + eyeOffsetX - eyeR * 0.28f, eyeY - eyeR * 0.28f, eyeR * 0.34f, facePaint);
            facePaint.setColor(faceColor);
        }

        // Soft cheeks
        canvas.drawCircle(cx - eyeOffsetX * 1.45f, eyeY + eyeR * 1.55f, eyeR * 0.85f, cheekPaint);
        canvas.drawCircle(cx + eyeOffsetX * 1.45f, eyeY + eyeR * 1.55f, eyeR * 0.85f, cheekPaint);

        // Mouth
        facePaint.setStyle(Paint.Style.STROKE);
        float mouthY = eyeY + eyeR * 1.4f;
        if ((batteryPercent < 30 && tapBounce <= 0.2f) || (activeReaction == REACTION_WRONG && tapBounce > 0.15f)) {
            canvas.drawLine(cx - eyeR * 0.75f, mouthY + eyeR * 0.45f, cx + eyeR * 0.75f, mouthY + eyeR * 0.45f, facePaint);
        } else {
            smileRect.set(cx - eyeR * 1.1f, mouthY - eyeR * 0.5f, cx + eyeR * 1.1f, mouthY + eyeR * 1.1f);
            canvas.drawArc(smileRect, 15f, 150f, false, facePaint);
        }
    }

    private void drawPlasmaBlade(Canvas c, float x, float y, float dir, float len, int primary, int accent) {
        float hover = (float) Math.sin(phase * 2.5f + dir) * (len * 0.08f);
        bladePaint.setColor(Color.argb(210, Color.red(primary), Color.green(primary), Color.blue(primary)));
        detailPath.reset();
        detailPath.moveTo(x, y + hover - len * 0.52f);
        detailPath.lineTo(x + dir * len * 0.32f, y + hover - len * 0.15f);
        detailPath.lineTo(x + dir * len * 0.18f, y + hover + len * 0.48f);
        detailPath.lineTo(x - dir * len * 0.06f, y + hover + len * 0.22f);
        detailPath.close();
        c.drawPath(detailPath, bladePaint);

        // Glowing hot core edge
        sparkPaint.setColor(accent);
        sparkPaint.setAlpha(235);
        c.drawLine(x + dir * len * 0.04f, y + hover - len * 0.45f,
                x + dir * len * 0.14f, y + hover + len * 0.38f, sparkPaint);
    }

    private void drawHexagramArray(Canvas c, float cx, float cy, float r, int primary, int accent) {
        c.save();
        c.rotate((float) Math.toDegrees(phase * 0.35f), cx, cy);
        haloPaint.setColor(Color.argb(95, Color.red(primary), Color.green(primary), Color.blue(primary)));
        drawEquilateralTri(c, cx, cy, r, 0f);
        haloPaint.setColor(Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent)));
        drawEquilateralTri(c, cx, cy, r, 180f);
        c.restore();
    }

    private void drawEquilateralTri(Canvas c, float cx, float cy, float r, float startDeg) {
        detailPath.reset();
        for (int i = 0; i < 3; i++) {
            double rad = Math.toRadians(startDeg + i * 120.0 - 90.0);
            float px = cx + (float) Math.cos(rad) * r;
            float py = cy + (float) Math.sin(rad) * r;
            if (i == 0) detailPath.moveTo(px, py);
            else detailPath.lineTo(px, py);
        }
        detailPath.close();
        c.drawPath(detailPath, haloPaint);
    }

    private void drawQuantumOrbitals(Canvas c, float cx, float cy, float rx, float ry, int primary, int accent) {
        orbitRect.set(cx - rx, cy - ry, cx + rx, cy + ry);

        c.save();
        c.rotate(30f, cx, cy);
        haloPaint.setColor(Color.argb(130, Color.red(primary), Color.green(primary), Color.blue(primary)));
        c.drawOval(orbitRect, haloPaint);
        float e1x = cx + (float) Math.cos(phase * 1.5f) * rx;
        float e1y = cy + (float) Math.sin(phase * 1.5f) * ry;
        orbPaint.setColor(primary);
        c.drawCircle(e1x, e1y, Math.max(dpf(2f), rx * 0.06f), orbPaint);
        c.restore();

        c.save();
        c.rotate(-30f, cx, cy);
        haloPaint.setColor(Color.argb(130, Color.red(accent), Color.green(accent), Color.blue(accent)));
        c.drawOval(orbitRect, haloPaint);
        float e2x = cx + (float) Math.cos(-phase * 1.5f + 1.2f) * rx;
        float e2y = cy + (float) Math.sin(-phase * 1.5f + 1.2f) * ry;
        orbPaint.setColor(accent);
        c.drawCircle(e2x, e2y, Math.max(dpf(2f), rx * 0.06f), orbPaint);
        c.restore();
    }

    private void drawFloatingSpears(Canvas c, float cx, float cy, float dist, int accent, int primary) {
        float[] angles = {-2.45f, -0.69f, 0.69f, 2.45f};
        float pulse = (float) Math.sin(phase * 2.5f) * (dist * 0.06f);
        for (int i = 0; i < angles.length; i++) {
            float a = angles[i];
            float cos = (float) Math.cos(a);
            float sin = (float) Math.sin(a);
            float rIn = dist * 0.86f + pulse;
            float rOut = dist * 1.15f + pulse;
            sparkPaint.setColor(i % 2 == 0 ? accent : primary);
            sparkPaint.setAlpha(220);
            c.drawLine(cx + cos * rIn, cy + sin * rIn, cx + cos * rOut, cy + sin * rOut, sparkPaint);
            orbPaint.setColor(Color.WHITE);
            c.drawCircle(cx + cos * rOut, cy + sin * rOut, Math.max(dpf(1.5f), dist * 0.032f), orbPaint);
        }
    }

    private void drawLightningWing(Canvas canvas, float anchorX, float anchorY, float dir,
                                   float span, float tilt, int color, boolean withGlow) {
        float jitter = (float) Math.sin(phase * 3f + tilt * 4f) * (span * 0.08f);
        float yShift = span * tilt;
        wingPath.reset();
        wingPath.moveTo(anchorX, anchorY - span * 0.35f + yShift);
        wingPath.lineTo(anchorX + dir * span * 0.72f, anchorY - span * 0.80f + yShift + jitter);
        wingPath.lineTo(anchorX + dir * span * 0.42f, anchorY - span * 0.04f + yShift);
        wingPath.lineTo(anchorX + dir * span * 0.98f, anchorY + span * 0.24f + yShift - jitter);
        wingPath.lineTo(anchorX + dir * span * 0.25f, anchorY + span * 0.62f + yShift);
        if (withGlow) {
            wingGlowPaint.setColor(Color.argb(75, Color.red(color), Color.green(color), Color.blue(color)));
            canvas.drawPath(wingPath, wingGlowPaint);
        }
        wingPaint.setColor(color);
        canvas.drawPath(wingPath, wingPaint);
    }

    private void drawHappyEye(Canvas canvas, float ex, float ey, float r) {
        happyEyePath.reset();
        happyEyePath.moveTo(ex - r, ey + r * 0.2f);
        happyEyePath.quadTo(ex, ey - r * 0.9f, ex + r, ey + r * 0.2f);
        canvas.drawPath(happyEyePath, facePaint);
    }

    private static int blendRgb(int c1, int c2, float t) {
        float inv = 1f - t;
        int r = (int) (Color.red(c1) * inv + Color.red(c2) * t);
        int g = (int) (Color.green(c1) * inv + Color.green(c2) * t);
        int b = (int) (Color.blue(c1) * inv + Color.blue(c2) * t);
        return Color.rgb(r, g, b);
    }

    private float dpf(float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
