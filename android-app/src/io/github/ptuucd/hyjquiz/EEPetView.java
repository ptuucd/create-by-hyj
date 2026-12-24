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
 * Custom 60fps Canvas animated EE Lightning Pet (v3.0 — Clean Hero + 10 Unlockable Scenic Backdrops):
 * - Clean, glossy, iconic pet silhouette with zero tangled wireframe clutter
 * - 10 progressive unlockable animated scenic stage backgrounds (Lv.1 Studio .. Lv.10 Genesis Sanctuary)
 * - 4 body silhouettes, 6 color themes, 4 expressive eye/visor styles, and 5 clean accessory styles
 * - Transparent compact mode for the 68dp floating quiz companion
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
            {0xFFFB7185, 0xFFE11D48, 0xFFFBBF24, 0xFFF43F5E, 0xFF2B1422, 0xFF160B14, 0xFFFFF1F2, 0xFFFECDD3},
            // 2: 量子幻紫
            {0xFFC084FC, 0xFF7C3AED, 0xFFF472B6, 0xFFA855F7, 0xFF1E1638, 0xFF110C24, 0xFFFAF5FF, 0xFFE9D5FF},
            // 3: 駭客翡翠
            {0xFF34D399, 0xFF059669, 0xFFA3E635, 0xFF10B981, 0xFF0F2922, 0xFF081915, 0xFFECFDF5, 0xFFD1FAE5},
            // 4: 聖耀黑金
            {0xFFFACC15, 0xFFD97706, 0xFFFEF08A, 0xFFF59E0B, 0xFF1F1C14, 0xFF0F0D09, 0xFFFFFBEB, 0xFFFEF3C7},
            // 5: 冰霜極光
            {0xFF67E8F9, 0xFF6366F1, 0xFFA5F3FC, 0xFF38BDF8, 0xFF132238, 0xFF0A1426, 0xFFF0F9FF, 0xFFE0F2FE}
    };

    // Scenic backdrop top/mid/bottom sky gradients for Lv.1..Lv.10 (index 0..9)
    private static final int[][] BACKDROP_SKIES = {
            {0xFF0E172A, 0xFF15233E, 0xFF1D2F52}, // 1: ⚡ 靜謐電室 (dark mode)
            {0xFF1B1E42, 0xFF6B3960, 0xFFD97746}, // 2: 🌅 晨曦微光
            {0xFF090D24, 0xFF141D48, 0xFF1E2D5F}, // 3: 🌃 霓虹夜景
            {0xFF060B1A, 0xFF0E1938, 0xFF17274E}, // 4: 🌙 靜謐星空
            {0xFF061326, 0xFF0D2842, 0xFF133A52}, // 5: 🏔️ 極光雪峰
            {0xFF0C1124, 0xFF1B2444, 0xFF243054}, // 6: ⛈️ 雷霆雲海
            {0xFF171333, 0xFF2D1E4C, 0xFF4C2B5C}, // 7: 🌸 月下櫻庭
            {0xFF070C1F, 0xFF10193A, 0xFF1B1648}, // 8: 💠 量子視界
            {0xFF07071A, 0xFF160E38, 0xFF0F2040}, // 9: 🪐 深空星雲
            {0xFF0B0E1D, 0xFF1B1A33, 0xFF332619}  // 10: 👑 創世極光殿
    };

    private static final float[] SPARK_ANGLES = {
            -2.7f, -2.0f, -1.2f, -0.45f, 0.35f, 1.05f, 1.95f, 2.75f
    };

    // Fixed star coordinates (xFrac, yFrac, sizeMul, phaseOffset) — zero alloc in onDraw
    private static final float[][] STARS = {
            {0.08f, 0.14f, 1.1f, 0.2f}, {0.17f, 0.28f, 0.8f, 1.3f}, {0.24f, 0.11f, 1.3f, 2.4f},
            {0.34f, 0.22f, 0.7f, 0.8f}, {0.43f, 0.10f, 1.0f, 3.1f}, {0.56f, 0.15f, 0.9f, 4.2f},
            {0.66f, 0.24f, 1.2f, 1.7f}, {0.74f, 0.12f, 0.8f, 5.0f}, {0.86f, 0.20f, 1.0f, 2.9f},
            {0.92f, 0.34f, 0.9f, 0.5f}, {0.12f, 0.46f, 0.7f, 3.7f}, {0.83f, 0.48f, 0.8f, 4.8f},
            {0.29f, 0.38f, 0.6f, 2.1f}, {0.71f, 0.36f, 0.7f, 1.1f}, {0.50f, 0.08f, 1.1f, 5.5f}
    };

    // City skyline bars (xFrac, widthFrac, heightFrac)
    private static final float[][] SKYLINE = {
            {0.00f, 0.08f, 0.26f}, {0.07f, 0.09f, 0.36f}, {0.15f, 0.07f, 0.22f},
            {0.21f, 0.10f, 0.30f}, {0.30f, 0.08f, 0.19f}, {0.64f, 0.08f, 0.21f},
            {0.71f, 0.10f, 0.34f}, {0.80f, 0.08f, 0.25f}, {0.87f, 0.09f, 0.38f},
            {0.94f, 0.07f, 0.24f}
    };

    private final Paint bgSkyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgAccentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgAccentPaint2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgDetailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stageBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint auraPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chargePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint visorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cheekPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boltPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crownPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wingFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wingStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint armorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF stageRect = new RectF();
    private final RectF bodyRect = new RectF();
    private final RectF chargeRect = new RectF();
    private final RectF capRect = new RectF();
    private final RectF smileRect = new RectF();
    private final RectF visorRect = new RectF();
    private final RectF haloOval = new RectF();
    private final Path stageClipPath = new Path();
    private final Path bodyClipPath = new Path();
    private final Path boltPath = new Path();
    private final Path crownPath = new Path();
    private final Path wingPath = new Path();
    private final Path happyEyePath = new Path();
    private final Path detailPath = new Path();
    private final Path scenePath = new Path();

    private ValueAnimator idleAnim;
    private float phase = 0f;
    private float tapBounce = 0f;
    private int activeReaction = REACTION_NORMAL;

    private int batteryPercent = 65;
    private int level = 1;
    private int backdropLevel = 1;
    private int colorTheme = 0;
    private int bodyStyle = 0;
    private int eyeStyle = 0;
    private int headGear = 1; // 1=none, 2=headphones, 3=crown, 4=v-fin, 5=cyber horns, 6=quantum halo
    private int backGear = 1; // 1=none, 2=cape, 3=mecha wings, 4=twin katanas, 5=fin funnels, 6=raijin ring
    private boolean darkMode = false;
    private boolean compactMode = false;
    private OnPetTapListener tapListener;

    public EEPetView(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);

        bgStrokePaint.setStyle(Paint.Style.STROKE);
        bgStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        stageBorderPaint.setStyle(Paint.Style.STROKE);
        stageBorderPaint.setStrokeWidth(dpf(1f));

        shadowPaint.setColor(Color.argb(60, 4, 9, 22));
        bodyBorderPaint.setStyle(Paint.Style.STROKE);

        sheenPaint.setStyle(Paint.Style.FILL);
        facePaint.setStyle(Paint.Style.FILL);
        facePaint.setStrokeCap(Paint.Cap.ROUND);
        visorPaint.setStyle(Paint.Style.FILL);
        cheekPaint.setColor(Color.argb(115, 251, 113, 133));

        boltPaint.setStyle(Paint.Style.FILL);
        sparkPaint.setStyle(Paint.Style.STROKE);
        sparkPaint.setStrokeCap(Paint.Cap.ROUND);
        crownPaint.setStyle(Paint.Style.FILL);

        wingFillPaint.setStyle(Paint.Style.FILL);
        wingStrokePaint.setStyle(Paint.Style.STROKE);
        wingStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        wingStrokePaint.setStrokeJoin(Paint.Join.ROUND);

        haloPaint.setStyle(Paint.Style.STROKE);
        haloPaint.setStrokeCap(Paint.Cap.ROUND);
        orbPaint.setStyle(Paint.Style.FILL);
        armorPaint.setStyle(Paint.Style.FILL);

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
        updateShaders(getWidth(), getHeight());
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
        int bgLv = state != null ? state.effectiveBackdropLevel() : displayLevel;
        int effHead = state != null
                ? state.appearance.resolveEffectiveHead(state.level, displayLevel)
                : EEPetManager.defaultHeadForLevel(displayLevel);
        int effBack = state != null
                ? state.appearance.resolveEffectiveBack(state.level, displayLevel)
                : EEPetManager.defaultBackForLevel(displayLevel);
        updateStateForPreview(state, dark, displayLevel, bgLv, effHead, effBack);
    }

    public void updateStateForPreview(EEPetManager.PetState state, boolean dark,
                                      int displayLevel, int stageBackdropLevel,
                                      int resolvedHeadGear, int resolvedBackGear) {
        if (state != null) {
            this.batteryPercent = state.batteryPercent;
            if (state.appearance != null) {
                this.colorTheme = state.appearance.colorTheme;
                this.bodyStyle = state.appearance.bodyStyle;
                this.eyeStyle = state.appearance.eyeStyle;
            }
        }
        this.level = Math.max(1, Math.min(EEPetManager.MAX_LEVEL, displayLevel));
        this.backdropLevel = Math.max(1, Math.min(EEPetManager.MAX_LEVEL, stageBackdropLevel));
        this.headGear = Math.max(1, Math.min(6, resolvedHeadGear));
        this.backGear = Math.max(1, Math.min(6, resolvedBackGear));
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
        idleAnim.setDuration(4200L);
        idleAnim.setRepeatCount(ValueAnimator.INFINITE);
        idleAnim.setInterpolator(new LinearInterpolator());
        idleAnim.addUpdateListener(a -> {
            phase = (Float) a.getAnimatedValue();
            if (tapBounce > 0.005f) {
                tapBounce *= 0.88f;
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
        float cy = compactMode ? h * 0.53f : h * 0.56f;
        float unit = Math.min(w, h);
        float r = unit * 0.45f;
        int[] th = currentTheme();

        // Rounded clip path for panoramic stage card
        float cornerR = dpf(18f);
        stageRect.set(0f, 0f, w, h);
        stageClipPath.reset();
        stageClipPath.addRoundRect(stageRect, cornerR, cornerR, Path.Direction.CW);

        // Panoramic Backdrop Sky & Ambient Gradients
        if (!compactMode) {
            int bgIdx = Math.max(0, Math.min(BACKDROP_SKIES.length - 1, backdropLevel - 1));
            int[] sky = BACKDROP_SKIES[bgIdx];
            if (backdropLevel == 1 && !darkMode) {
                bgSkyPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, h,
                        new int[]{0xFFE8F1FC, 0xFFF4F8FF, 0xFFE2EBF8},
                        new float[]{0f, 0.55f, 1f},
                        Shader.TileMode.CLAMP
                ));
                stageBorderPaint.setColor(Color.parseColor("#CBD5E1"));
            } else {
                bgSkyPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, h,
                        sky,
                        new float[]{0f, 0.54f, 1f},
                        Shader.TileMode.CLAMP
                ));
                stageBorderPaint.setColor(backdropLevel >= 10
                        ? Color.argb(120, 250, 204, 21)
                        : Color.argb(55, 226, 232, 240));
            }

            // Secondary ambient glow shaders per backdrop (cached, zero alloc in onDraw)
            if (backdropLevel == 2) {
                // Warm rising sun glow on bottom horizon
                bgAccentPaint.setShader(new RadialGradient(
                        cx, h * 0.88f, w * 0.55f,
                        new int[]{0x99FDE68A, 0x44FB923C, 0x00FB923C},
                        new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            } else if (backdropLevel == 9) {
                // Dual cosmic nebula clouds
                bgAccentPaint.setShader(new RadialGradient(
                        w * 0.22f, h * 0.28f, w * 0.44f,
                        new int[]{0x66A855F7, 0x226366F1, 0x006366F1},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
                bgAccentPaint2.setShader(new RadialGradient(
                        w * 0.78f, h * 0.68f, w * 0.42f,
                        new int[]{0x5538BDF8, 0x1E0EA5E9, 0x000EA5E9},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            } else if (backdropLevel == 10) {
                // Genesis Sanctuary golden zenith spotlight + aurora mist
                bgAccentPaint.setShader(new RadialGradient(
                        cx, h * 0.12f, w * 0.62f,
                        new int[]{0x58FEF08A, 0x24F59E0B, 0x00F59E0B},
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
                bgAccentPaint2.setShader(new RadialGradient(
                        cx, h * 0.86f, w * 0.46f,
                        new int[]{0x48A855F7, 0x2238BDF8, 0x0038BDF8},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            } else {
                // Clean soft central spotlight for all other backdrops
                int spotColor = (backdropLevel == 5) ? 0xFF2DD4BF
                        : (backdropLevel == 7) ? 0xFFF472B6
                        : (backdropLevel == 8) ? 0xFF38BDF8
                        : th[3];
                bgAccentPaint.setShader(new RadialGradient(
                        cx, cy, unit * 0.58f,
                        new int[]{Color.argb(56, Color.red(spotColor), Color.green(spotColor), Color.blue(spotColor)),
                                Color.argb(0, Color.red(spotColor), Color.green(spotColor), Color.blue(spotColor))},
                        null, Shader.TileMode.CLAMP));
            }
        }

        // Soft luminous aura directly behind pet (subtle & clean, never harsh!)
        int auraBase = (batteryPercent < 30) ? Color.rgb(148, 163, 184)
                : (level >= 10 && colorTheme == 0 ? Color.rgb(250, 204, 21) : th[3]);
        int rC = Color.red(auraBase), gC = Color.green(auraBase), bC = Color.blue(auraBase);
        int coreA = compactMode ? 68 : (batteryPercent < 30 ? 38 : (level >= 7 ? 88 : 66));
        auraPaint.setShader(new RadialGradient(
                cx, cy, r * 0.92f,
                new int[]{Color.argb(coreA, rC, gC, bC), Color.argb(coreA / 3, rC, gC, bC), Color.argb(0, rC, gC, bC)},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP
        ));

        // Pet Body Shell
        boolean forceDarkShell = darkMode || bodyStyle == 1 || colorTheme == 4 || (!compactMode && backdropLevel >= 2);
        bodyPaint.setShader(new LinearGradient(
                cx - r * 0.45f, cy - r * 0.45f,
                cx + r * 0.45f, cy + r * 0.55f,
                forceDarkShell
                        ? new int[]{th[4], th[5]}
                        : new int[]{th[6], th[7]},
                null,
                Shader.TileMode.CLAMP
        ));

        // Liquid Energy Fill
        int chargeTop = batteryPercent < 30 ? Color.parseColor("#F87171")
                : (colorTheme == 0 && batteryPercent >= 85 ? Color.parseColor("#FDE047") : th[0]);
        int chargeBot = batteryPercent < 30 ? Color.parseColor("#EF4444")
                : (colorTheme == 0 && batteryPercent >= 85 ? Color.parseColor("#F59E0B") : th[1]);
        chargePaint.setShader(new LinearGradient(
                0f, cy - r * 0.42f, 0f, cy + r * 0.52f,
                new int[]{chargeTop, chargeBot},
                null,
                Shader.TileMode.CLAMP
        ));

        // Glossy glass sheen across top-left of body
        sheenPaint.setShader(new LinearGradient(
                cx - r * 0.42f, cy - r * 0.45f,
                cx + r * 0.15f, cy + r * 0.05f,
                new int[]{Color.argb(95, 255, 255, 255), Color.argb(0, 255, 255, 255)},
                null,
                Shader.TileMode.CLAMP
        ));

        capPaint.setColor(level >= 3 ? th[2] : th[0]);
        bodyBorderPaint.setColor(level >= 6 ? th[2] : th[0]);
        boltPaint.setColor(isBrightChargeFill() ? Color.parseColor("#0F172A") : Color.WHITE);
        crownPaint.setColor(th[2]);
        armorPaint.setColor(th[4]);
    }

    private boolean isBrightChargeFill() {
        if (batteryPercent < 30) return false;
        if (colorTheme == 0 && batteryPercent >= 85) return true; // Bright Thunder Yellow
        return colorTheme == 4 || colorTheme == 5; // Bright Gold or Ice Cyan
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        int[] th = currentTheme();
        float cx = w * 0.5f;
        float cy = compactMode ? h * 0.53f : h * 0.56f;
        float unit = Math.min(w, h);

        // 0. Full Panoramic Scenic Stage Backdrop (clipped to rounded corners, stage mode only)
        if (!compactMode) {
            canvas.save();
            canvas.clipPath(stageClipPath);
            drawScenicBackdrop(canvas, w, h, cx, cy, th);
        }

        // Stroke widths scaled cleanly for both 235dp stage and 68dp floating companion
        float sBody = Math.max(dpf(1.4f), unit * 0.013f);
        bodyBorderPaint.setStrokeWidth(sBody);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.011f));
        haloPaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
        sparkPaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.011f));
        facePaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));

        // Idle gentle float + tap/reaction transform
        float bob = (float) Math.sin(phase) * (unit * 0.022f);
        float shakeX = (activeReaction == REACTION_WRONG && tapBounce > 0.05f)
                ? (float) Math.sin(tapBounce * Math.PI * 5f) * (unit * 0.042f) * tapBounce
                : 0f;
        float bounceScaleX = 1f + (float) Math.sin(tapBounce * Math.PI * 2.5f) * 0.12f * tapBounce;
        float bounceScaleY = 1f - (float) Math.sin(tapBounce * Math.PI * 2.5f) * 0.10f * tapBounce;
        float bounceLift = (activeReaction == REACTION_WRONG)
                ? -tapBounce * (unit * 0.018f)
                : -tapBounce * (unit * (activeReaction == REACTION_CORRECT ? 0.07f : 0.048f));

        // 1. Soft Luminous Aura directly behind pet
        canvas.drawCircle(cx, cy + bob * 0.4f, unit * 0.42f, auraPaint);

        // 2. Soft grounded shadow on stage floor
        if (!compactMode) {
            float shadowW = unit * 0.25f * (1f - (bob / Math.max(1f, unit * 0.16f)));
            canvas.drawOval(cx - shadowW, cy + unit * 0.295f, cx + shadowW, cy + unit * 0.345f, shadowPaint);
        }

        // 3. Pet Character Foreground Group
        canvas.save();
        canvas.translate(shakeX, bob + bounceLift);
        canvas.scale(bounceScaleX, bounceScaleY, cx, cy);

        float bw = compactMode ? unit * 0.40f : unit * 0.35f;
        float bh = compactMode ? unit * 0.47f : unit * 0.42f;
        float left = cx - bw * 0.5f;
        float top = cy - bh * 0.5f;
        float right = cx + bw * 0.5f;
        float bottom = cy + bh * 0.5f;
        float bodyRadius = bw * 0.30f;

        // 3a. Customizable Back Gear / Energy Weapons (ALWAYS cleanly behind body!)
        drawBackGear(canvas, cx, cy, left, top, right, bottom, bw, bh, unit, th[0], th[2]);

        // 3b. Cyber-Cat Lightning Tail behind body (bodyStyle == 3)
        if (bodyStyle == 3) {
            float tailWag = (float) Math.sin(phase * 2f) * bw * 0.07f;
            wingStrokePaint.setColor(th[2]);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(2f), unit * 0.016f));
            detailPath.reset();
            detailPath.moveTo(right - bw * 0.08f, bottom - bh * 0.14f);
            detailPath.lineTo(right + bw * 0.20f, bottom - bh * 0.21f + tailWag);
            detailPath.lineTo(right + bw * 0.13f, bottom - bh * 0.34f + tailWag);
            detailPath.lineTo(right + bw * 0.28f, bottom - bh * 0.45f + tailWag * 1.2f);
            canvas.drawPath(detailPath, wingStrokePaint);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.011f));
        }

        // 3c. Top Terminal / Mecha Pauldrons / Cat Ears
        float capH = bh * 0.095f;
        if (bodyStyle == 0) {
            float capW = bw * 0.34f;
            capRect.set(cx - capW * 0.5f, top - capH * 0.80f, cx + capW * 0.5f, top + capH * 0.25f);
            canvas.drawRoundRect(capRect, unit * 0.024f, unit * 0.024f, capPaint);
        } else if (bodyStyle == 1) {
            drawMechaCrestAndPauldrons(canvas, left, top, right, bottom, bw, bh, th[0], th[2]);
        } else if (bodyStyle == 3) {
            drawCatEars(canvas, left, top, right, bw, bh, th[0], th[2]);
        }

        // 3d. Back-anchored Headgear (Crown / Cyber Horns / Quantum Halo)
        if (headGear == 3 || headGear == 5 || headGear == 6) {
            drawHeadGear(canvas, cx, top, left, right, bw, bh, capH, unit, th[0], th[2]);
        }

        // 3e. Main Body Silhouette + Clipped Liquid Energy Gauge + Glossy Glass Sheen
        buildBodySilhouettePath(bodyClipPath, left, top, right, bottom, bodyRadius);
        canvas.drawPath(bodyClipPath, bodyPaint);

        canvas.save();
        canvas.clipPath(bodyClipPath);
        float pad = Math.max(dpf(2f), unit * 0.018f);
        float fillFrac = Math.max(0.18f, Math.min(1f, batteryPercent / 100f));
        float innerH = (bottom - top) - pad * 2f;
        float fillTop = (bottom - pad) - innerH * fillFrac;
        chargeRect.set(left + pad, fillTop, right - pad, bottom - pad);
        float chargeCorner = Math.min(bodyRadius * 0.65f, chargeRect.height() * 0.45f);
        canvas.drawRoundRect(chargeRect, chargeCorner, chargeCorner, chargePaint);

        // Crystal facet lines for bodyStyle == 2
        if (bodyStyle == 2) {
            sparkPaint.setColor(Color.argb(85, 255, 255, 255));
            canvas.drawLine(cx, top, cx - bw * 0.24f, cy, sparkPaint);
            canvas.drawLine(cx, top, cx + bw * 0.24f, cy, sparkPaint);
            canvas.drawLine(cx - bw * 0.24f, cy, cx, bottom, sparkPaint);
            canvas.drawLine(cx + bw * 0.24f, cy, cx, bottom, sparkPaint);
        }

        // Subtle 3D glossy glass highlight at top-left
        canvas.drawOval(left - bw * 0.10f, top - bh * 0.14f, right - bw * 0.22f, top + bh * 0.40f, sheenPaint);
        canvas.restore();

        // Crisp luminous rim border
        bodyBorderPaint.setColor(level >= 6 ? th[2] : th[0]);
        canvas.drawPath(bodyClipPath, bodyBorderPaint);

        // Crisp Chest Lightning Emblem
        float bCx = cx;
        float bCy = bottom - bh * 0.21f;
        float bS = bw * 0.145f;
        boltPath.reset();
        boltPath.moveTo(bCx + bS * 0.25f, bCy - bS * 0.95f);
        boltPath.lineTo(bCx - bS * 0.55f, bCy + bS * 0.10f);
        boltPath.lineTo(bCx - bS * 0.05f, bCy + bS * 0.10f);
        boltPath.lineTo(bCx - bS * 0.28f, bCy + bS * 0.95f);
        boltPath.lineTo(bCx + bS * 0.55f, bCy - bS * 0.12f);
        boltPath.lineTo(bCx + bS * 0.06f, bCy - bS * 0.12f);
        boltPath.close();
        canvas.drawPath(boltPath, boltPaint);

        // 3f. High-Contrast Expressive Face & Eyes
        drawFace(canvas, cx, top, bw, bh, th[0], th[2]);

        // 3g. Front-hugging Headgear (Gaming Headphones / Gundam V-Fin Forehead Crest)
        if (headGear == 2 || headGear == 4) {
            drawHeadGear(canvas, cx, top, left, right, bw, bh, capH, unit, th[0], th[2]);
        }

        canvas.restore();

        // 4. Tap / Quiz Reaction Spark Burst
        if (tapBounce > 0.04f) {
            float burst = 1f - tapBounce;
            int burstColor1 = activeReaction == REACTION_CORRECT ? 0xFF4ADE80
                    : (activeReaction == REACTION_WRONG ? 0xFF38BDF8 : th[2]);
            int burstColor2 = activeReaction == REACTION_CORRECT ? 0xFFFACC15 : th[0];
            for (int i = 0; i < SPARK_ANGLES.length; i++) {
                float a = SPARK_ANGLES[i];
                float dist = unit * (0.24f + 0.19f * burst);
                float len = unit * 0.048f * tapBounce;
                float x1 = cx + (float) Math.cos(a) * dist;
                float y1 = cy + (float) Math.sin(a) * dist;
                float x0 = x1 - (float) Math.cos(a) * len;
                float y0 = y1 - (float) Math.sin(a) * len;
                sparkPaint.setColor(i % 2 == 0 ? burstColor1 : burstColor2);
                sparkPaint.setAlpha((int) (255 * tapBounce));
                canvas.drawLine(x0, y0, x1, y1, sparkPaint);
            }
        }

        // 6. Close panoramic stage clip & draw clean rounded border frame
        if (!compactMode) {
            canvas.restore();
            canvas.drawPath(stageClipPath, stageBorderPaint);
        }
    }

    // ==================== 10 UNLOCKABLE SCENIC ANIMATED BACKDROPS ====================

    private void drawScenicBackdrop(Canvas c, int w, int h, float cx, float cy, int[] th) {
        // Base Sky Gradient
        c.drawRect(0f, 0f, w, h, bgSkyPaint);

        switch (backdropLevel) {
            case 1:
                drawBackdropStudio(c, w, h, cx, cy);
                break;
            case 2:
                drawBackdropDawn(c, w, h, cx);
                break;
            case 3:
                drawBackdropNeonCity(c, w, h);
                break;
            case 4:
                drawBackdropStarryNight(c, w, h);
                break;
            case 5:
                drawBackdropAuroraPeaks(c, w, h);
                break;
            case 6:
                drawBackdropStormClouds(c, w, h);
                break;
            case 7:
                drawBackdropSakuraMoon(c, w, h);
                break;
            case 8:
                drawBackdropQuantumGrid(c, w, h, cx);
                break;
            case 9:
                drawBackdropCosmicNebula(c, w, h);
                break;
            case 10:
            default:
                drawBackdropGenesisSanctuary(c, w, h, cx);
                break;
        }
    }

    // Lv.1 ⚡ 靜謐電室 — Clean minimalist studio spotlight + subtle floor glow
    private void drawBackdropStudio(Canvas c, int w, int h, float cx, float cy) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        // Subtle architectural dot grid on edges
        bgDetailPaint.setColor(darkMode ? Color.argb(26, 148, 163, 184) : Color.argb(38, 100, 116, 139));
        float step = dpf(24f);
        for (float x = step * 0.7f; x < w; x += step) {
            for (float y = step * 0.7f; y < h; y += step) {
                if (Math.hypot(x - cx, y - cy) > Math.min(w, h) * 0.34f) {
                    c.drawCircle(x, y, dpf(1.1f), bgDetailPaint);
                }
            }
        }
        // Soft studio floor reflection oval
        bgDetailPaint.setColor(darkMode ? Color.argb(34, 56, 189, 248) : Color.argb(45, 59, 130, 246));
        c.drawOval(cx - w * 0.30f, h * 0.80f, cx + w * 0.30f, h * 0.94f, bgDetailPaint);
    }

    // Lv.2 🌅 晨曦微光 — Warm golden sunrise over soft hills + drifting sun motes
    private void drawBackdropDawn(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        // Glowing sun peeking at horizon
        bgDetailPaint.setColor(Color.argb(115, 254, 240, 138));
        c.drawCircle(cx, h * 0.84f, h * 0.24f, bgDetailPaint);

        // Two clean rolling hill layers at bottom
        bgDetailPaint.setColor(Color.argb(145, 56, 29, 68));
        scenePath.reset();
        scenePath.moveTo(0f, h);
        scenePath.lineTo(0f, h * 0.80f);
        scenePath.quadTo(w * 0.28f, h * 0.69f, w * 0.56f, h * 0.82f);
        scenePath.quadTo(w * 0.80f, h * 0.72f, w, h * 0.78f);
        scenePath.lineTo(w, h);
        scenePath.close();
        c.drawPath(scenePath, bgDetailPaint);

        bgDetailPaint.setColor(Color.argb(215, 34, 19, 48));
        scenePath.reset();
        scenePath.moveTo(0f, h);
        scenePath.lineTo(0f, h * 0.88f);
        scenePath.quadTo(w * 0.35f, h * 0.79f, w * 0.68f, h * 0.88f);
        scenePath.quadTo(w * 0.88f, h * 0.82f, w, h * 0.86f);
        scenePath.lineTo(w, h);
        scenePath.close();
        c.drawPath(scenePath, bgDetailPaint);

        // Soft drifting warm light motes
        for (int i = 0; i < 8; i++) {
            float t = ((phase / (float) (Math.PI * 2.0)) + i * 0.13f) % 1f;
            float mx = w * (0.08f + ((i * 0.137f) % 0.84f)) + (float) Math.sin(phase + i) * dpf(8f);
            float my = h * (0.90f - t * 0.78f);
            int alpha = (int) (Math.sin(t * Math.PI) * 145f);
            bgDetailPaint.setColor(Color.argb(alpha, 254, 240, 138));
            c.drawCircle(mx, my, dpf(1.6f + (i % 2) * 0.9f), bgDetailPaint);
        }
    }

    // Lv.3 🌃 霓虹夜景 — Clean minimalist dark skyline + glowing windows + cyan mist
    private void drawBackdropNeonCity(Canvas c, int w, int h) {
        drawTwinklingStars(c, w, h, 8, 0.48f);
        // Cyan horizon mist
        bgDetailPaint.setColor(Color.argb(42, 56, 189, 248));
        c.drawRect(0f, h * 0.68f, w, h, bgDetailPaint);

        // Distant soft skyline silhouette
        for (int i = 0; i < SKYLINE.length; i++) {
            float bx = SKYLINE[i][0] * w;
            float bw = SKYLINE[i][1] * w;
            float bh = SKYLINE[i][2] * h;
            float top = h - bh;
            bgDetailPaint.setColor(i % 2 == 0 ? 0xFF0A1024 : 0xFF0E1733);
            c.drawRect(bx, top, bx + bw, h, bgDetailPaint);

            // Subtle roof neon rim
            bgDetailPaint.setColor(i % 3 == 0 ? Color.argb(120, 56, 189, 248) : Color.argb(100, 168, 85, 247));
            c.drawRect(bx, top, bx + bw, top + dpf(1.4f), bgDetailPaint);

            // Clean sparse lit windows
            float winW = dpf(3.2f);
            float winH = dpf(2.2f);
            float colStep = Math.max(dpf(7f), bw * 0.30f);
            float rowStep = dpf(9f);
            int idx = 0;
            for (float wy = top + dpf(7f); wy < h - dpf(8f); wy += rowStep) {
                for (float wx = bx + dpf(4f); wx < bx + bw - dpf(5f); wx += colStep) {
                    if ((i + idx) % 3 != 0) {
                        int pulse = 135 + (int) (55 * Math.sin(phase + i * 1.1f + idx));
                        bgDetailPaint.setColor((idx % 2 == 0)
                                ? Color.argb(pulse, 253, 224, 71)
                                : Color.argb(pulse, 125, 211, 252));
                        c.drawRect(wx, wy, wx + winW, wy + winH, bgDetailPaint);
                    }
                    idx++;
                }
            }
        }
    }

    // Lv.4 🌙 靜謐星空 — Twinkling stars + glowing crescent moon + gentle shooting star
    private void drawBackdropStarryNight(Canvas c, int w, int h) {
        drawTwinklingStars(c, w, h, STARS.length, 0.78f);

        // Crescent moon in upper-right corner
        float mx = w * 0.84f;
        float my = h * 0.22f;
        float mr = dpf(16f);
        bgDetailPaint.setColor(Color.argb(38, 254, 240, 138));
        c.drawCircle(mx, my, mr * 1.85f, bgDetailPaint);
        bgDetailPaint.setColor(Color.parseColor("#FEF3C7"));
        c.drawCircle(mx, my, mr, bgDetailPaint);
        // Carve crescent using sky color
        bgDetailPaint.setColor(0xFF0A142D);
        c.drawCircle(mx + mr * 0.42f, my - mr * 0.20f, mr * 0.88f, bgDetailPaint);

        // Periodic graceful shooting star across upper sky
        float cycle = phase / (float) (Math.PI * 2.0);
        if (cycle > 0.15f && cycle < 0.42f) {
            float prog = (cycle - 0.15f) / 0.27f;
            float sx = w * (0.14f + prog * 0.40f);
            float sy = h * (0.12f + prog * 0.18f);
            float tail = dpf(30f) * (float) Math.sin(prog * Math.PI);
            int a = (int) (210 * Math.sin(prog * Math.PI));
            bgStrokePaint.setColor(Color.argb(a, 224, 242, 254));
            bgStrokePaint.setStrokeWidth(dpf(1.6f));
            c.drawLine(sx, sy, sx - tail, sy - tail * 0.45f, bgStrokePaint);
        }

        // Minimal dark horizon silhouette
        bgDetailPaint.setColor(Color.argb(145, 7, 13, 28));
        scenePath.reset();
        scenePath.moveTo(0f, h);
        scenePath.lineTo(0f, h * 0.87f);
        scenePath.quadTo(w * 0.50f, h * 0.81f, w, h * 0.88f);
        scenePath.lineTo(w, h);
        scenePath.close();
        c.drawPath(scenePath, bgDetailPaint);
    }

    // Lv.5 🏔️ 極光雪峰 — Flowing aurora ribbons + crisp alpine peaks
    private void drawBackdropAuroraPeaks(Canvas c, int w, int h) {
        drawTwinklingStars(c, w, h, 10, 0.55f);

        // Two silky undulating aurora ribbons in upper sky
        drawAuroraRibbon(c, w, h, h * 0.24f, dpf(24f), 0f, Color.argb(82, 45, 212, 191));
        drawAuroraRibbon(c, w, h, h * 0.34f, dpf(18f), 1.6f, Color.argb(62, 139, 92, 246));

        // Layered minimalist mountain silhouettes
        bgDetailPaint.setColor(0xFF0E2138);
        scenePath.reset();
        scenePath.moveTo(0f, h);
        scenePath.lineTo(0f, h * 0.78f);
        scenePath.lineTo(w * 0.18f, h * 0.62f);
        scenePath.lineTo(w * 0.36f, h * 0.78f);
        scenePath.lineTo(w * 0.72f, h * 0.76f);
        scenePath.lineTo(w * 0.86f, h * 0.58f);
        scenePath.lineTo(w, h * 0.74f);
        scenePath.lineTo(w, h);
        scenePath.close();
        c.drawPath(scenePath, bgDetailPaint);

        // Foreground darker ridge
        bgDetailPaint.setColor(0xFF081526);
        scenePath.reset();
        scenePath.moveTo(0f, h);
        scenePath.lineTo(0f, h * 0.85f);
        scenePath.lineTo(w * 0.24f, h * 0.76f);
        scenePath.lineTo(w * 0.52f, h * 0.88f);
        scenePath.lineTo(w * 0.79f, h * 0.74f);
        scenePath.lineTo(w, h * 0.84f);
        scenePath.lineTo(w, h);
        scenePath.close();
        c.drawPath(scenePath, bgDetailPaint);
    }

    private void drawAuroraRibbon(Canvas c, int w, int h, float baseY, float thickness, float offset, int color) {
        bgStrokePaint.setColor(color);
        bgStrokePaint.setStrokeWidth(thickness);
        scenePath.reset();
        int steps = 10;
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            float x = t * w;
            float y = baseY + (float) Math.sin(t * Math.PI * 2.2 + phase + offset) * dpf(14f);
            if (i == 0) scenePath.moveTo(x, y);
            else scenePath.lineTo(x, y);
        }
        c.drawPath(scenePath, bgStrokePaint);
    }

    // Lv.6 ⛈️ 雷霆雲海 — Layered storm clouds + soft distant lightning glow + light rain
    private void drawBackdropStormClouds(Canvas c, int w, int h) {
        // Soft periodic distant lightning illumination behind clouds
        float flashPulse = (float) Math.pow(Math.max(0f, Math.sin(phase * 2f)), 10.0);
        if (flashPulse > 0.05f) {
            bgDetailPaint.setColor(Color.argb((int) (flashPulse * 78f), 147, 197, 253));
            c.drawCircle(w * 0.22f, h * 0.20f, w * 0.42f, bgDetailPaint);
        }

        // Top billowing storm cloud silhouettes
        bgDetailPaint.setColor(Color.argb(185, 14, 21, 44));
        c.drawCircle(w * 0.12f, h * 0.04f, dpf(42f), bgDetailPaint);
        c.drawCircle(w * 0.34f, h * 0.01f, dpf(38f), bgDetailPaint);
        c.drawCircle(w * 0.66f, h * 0.02f, dpf(40f), bgDetailPaint);
        c.drawCircle(w * 0.90f, h * 0.05f, dpf(44f), bgDetailPaint);

        // Subtle falling rain streaks along left/right periphery
        bgStrokePaint.setStrokeWidth(dpf(1.1f));
        bgStrokePaint.setColor(Color.argb(58, 147, 197, 253));
        for (int i = 0; i < 10; i++) {
            float prog = ((phase / (float) (Math.PI * 2.0)) * 2f + i * 0.17f) % 1f;
            float rx = (i < 5) ? (w * (0.06f + i * 0.065f)) : (w * (0.68f + (i - 5) * 0.065f));
            float ry = h * (0.08f + prog * 0.82f);
            c.drawLine(rx, ry, rx - dpf(4f), ry + dpf(13f), bgStrokePaint);
        }

        // Bottom misty cloud sea
        bgDetailPaint.setColor(Color.argb(165, 22, 33, 62));
        c.drawCircle(w * 0.14f, h * 0.96f, dpf(46f), bgDetailPaint);
        c.drawCircle(w * 0.45f, h * 0.99f, dpf(52f), bgDetailPaint);
        c.drawCircle(w * 0.84f, h * 0.96f, dpf(48f), bgDetailPaint);
    }

    // Lv.7 🌸 月下櫻庭 — Luminous full moon + twilight blossom petals drifting softly
    private void drawBackdropSakuraMoon(Canvas c, int w, int h) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        drawTwinklingStars(c, w, h, 8, 0.50f);

        // Luminous warm full moon in upper-left
        float mx = w * 0.18f;
        float my = h * 0.24f;
        float mr = dpf(20f);
        bgDetailPaint.setColor(Color.argb(38, 254, 243, 199));
        c.drawCircle(mx, my, mr * 1.9f, bgDetailPaint);
        bgDetailPaint.setColor(Color.argb(235, 255, 247, 237));
        c.drawCircle(mx, my, mr, bgDetailPaint);

        // Minimalist dark branch framing top-right corner
        bgStrokePaint.setColor(Color.argb(150, 26, 15, 38));
        bgStrokePaint.setStrokeWidth(dpf(3.2f));
        scenePath.reset();
        scenePath.moveTo(w, h * 0.14f);
        scenePath.quadTo(w * 0.84f, h * 0.16f, w * 0.72f, h * 0.07f);
        c.drawPath(scenePath, bgStrokePaint);

        // Soft drifting sakura petals
        for (int i = 0; i < 11; i++) {
            float prog = ((phase / (float) (Math.PI * 2.0)) + i * 0.093f) % 1f;
            float px = w * (0.95f - prog * 0.90f) + (float) Math.sin(phase * 2f + i) * dpf(10f);
            float py = h * (((i * 0.19f) + prog * 0.88f) % 1f);
            int a = (int) (170 * Math.sin(prog * Math.PI));
            bgDetailPaint.setColor(Color.argb(Math.max(40, a), 251, 207, 232));
            c.save();
            c.rotate((float) Math.toDegrees(phase + i * 1.3f), px, py);
            c.drawOval(px - dpf(4.2f), py - dpf(2.2f), px + dpf(4.2f), py + dpf(2.2f), bgDetailPaint);
            c.restore();
        }
    }

    // Lv.8 💠 量子視界 — Sleek receding perspective synthwave grid + floating diamonds
    private void drawBackdropQuantumGrid(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        float horizonY = h * 0.66f;

        // Glowing horizon line
        bgStrokePaint.setStrokeWidth(dpf(1.4f));
        bgStrokePaint.setColor(Color.argb(155, 56, 189, 248));
        c.drawLine(0f, horizonY, w, horizonY, bgStrokePaint);

        // Perspective radiating floor lines
        bgStrokePaint.setStrokeWidth(dpf(1f));
        bgStrokePaint.setColor(Color.argb(72, 56, 189, 248));
        for (int i = -5; i <= 5; i++) {
            float topX = cx + i * (w * 0.07f);
            float botX = cx + i * (w * 0.24f);
            c.drawLine(topX, horizonY, botX, h, bgStrokePaint);
        }

        // Smoothly advancing horizontal depth lines
        float shift = (phase / (float) (Math.PI * 2.0));
        for (int i = 0; i < 6; i++) {
            float t = (i / 6f + shift) % 1f;
            float y = horizonY + (t * t) * (h - horizonY);
            bgStrokePaint.setColor(Color.argb((int) (35 + t * 85), 99, 102, 241));
            c.drawLine(0f, y, w, y, bgStrokePaint);
        }

        // Clean floating translucent diamonds in upper corners
        float[][] diamonds = {{0.14f, 0.26f, 8f}, {0.85f, 0.24f, 9f}, {0.22f, 0.50f, 6f}, {0.79f, 0.48f, 6.5f}};
        for (int i = 0; i < diamonds.length; i++) {
            float dx = w * diamonds[i][0];
            float dy = h * diamonds[i][1] + (float) Math.sin(phase + i * 1.4f) * dpf(5f);
            float ds = dpf(diamonds[i][2]);
            bgDetailPaint.setColor(i % 2 == 0 ? Color.argb(68, 56, 189, 248) : Color.argb(68, 168, 85, 247));
            scenePath.reset();
            scenePath.moveTo(dx, dy - ds);
            scenePath.lineTo(dx + ds * 0.72f, dy);
            scenePath.lineTo(dx, dy + ds);
            scenePath.lineTo(dx - ds * 0.72f, dy);
            scenePath.close();
            c.drawPath(scenePath, bgDetailPaint);
        }
    }

    // Lv.9 🪐 深空星雲 — Rich nebula clouds + crisp ringed planet + starfield
    private void drawBackdropCosmicNebula(Canvas c, int w, int h) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        c.drawRect(0f, 0f, w, h, bgAccentPaint2);
        drawTwinklingStars(c, w, h, STARS.length, 0.90f);

        // Sleek ringed planet in upper-right corner
        float px = w * 0.82f;
        float py = h * 0.24f;
        float pr = dpf(14f);
        bgDetailPaint.setColor(0xFF4C1D95);
        c.drawCircle(px, py, pr, bgDetailPaint);
        bgDetailPaint.setColor(Color.argb(115, 192, 132, 252));
        c.drawCircle(px - pr * 0.24f, py - pr * 0.24f, pr * 0.65f, bgDetailPaint);

        c.save();
        c.rotate(-22f, px, py);
        bgStrokePaint.setColor(Color.argb(175, 125, 211, 252));
        bgStrokePaint.setStrokeWidth(dpf(2.2f));
        haloOval.set(px - pr * 1.9f, py - pr * 0.45f, px + pr * 1.9f, py + pr * 0.45f);
        c.drawOval(haloOval, bgStrokePaint);
        c.restore();
    }

    // Lv.10 👑 創世極光殿 — Regal golden sunbeams + framing distant crystal obelisks + golden stardust
    private void drawBackdropGenesisSanctuary(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        c.drawRect(0f, 0f, w, h, bgAccentPaint2);
        drawTwinklingStars(c, w, h, 10, 0.56f);

        // 3 Soft Golden God-Rays descending gracefully from above
        float rayPulse = 0.85f + 0.15f * (float) Math.sin(phase * 1.5f);
        bgDetailPaint.setColor(Color.argb((int) (26 * rayPulse), 254, 240, 138));
        for (int i = -1; i <= 1; i++) {
            float topX = cx + i * w * 0.14f;
            float botX = cx + i * w * 0.34f;
            scenePath.reset();
            scenePath.moveTo(topX - dpf(10f), 0f);
            scenePath.lineTo(topX + dpf(10f), 0f);
            scenePath.lineTo(botX + dpf(28f), h);
            scenePath.lineTo(botX - dpf(28f), h);
            scenePath.close();
            c.drawPath(scenePath, bgDetailPaint);
        }

        // Minimalist golden-rimmed floating crystal obelisks framing far left & right (center stays 100% open!)
        float floatL = (float) Math.sin(phase) * dpf(4f);
        float floatR = (float) Math.sin(phase + 1.8f) * dpf(4f);
        drawCrystalPillar(c, w * 0.11f, h * 0.56f + floatL, dpf(12f), dpf(44f));
        drawCrystalPillar(c, w * 0.89f, h * 0.54f + floatR, dpf(12f), dpf(44f));

        // Clean radiant sanctuary dais ring beneath pet
        bgStrokePaint.setColor(Color.argb(120, 250, 204, 21));
        bgStrokePaint.setStrokeWidth(dpf(1.4f));
        haloOval.set(cx - w * 0.28f, h * 0.81f, cx + w * 0.28f, h * 0.91f);
        c.drawOval(haloOval, bgStrokePaint);

        // Gently rising golden stardust
        for (int i = 0; i < 9; i++) {
            float t = ((phase / (float) (Math.PI * 2.0)) + i * 0.111f) % 1f;
            float sx = (i % 2 == 0)
                    ? w * (0.08f + ((i * 0.08f) % 0.26f))
                    : w * (0.68f + ((i * 0.08f) % 0.26f));
            float sy = h * (0.90f - t * 0.80f);
            int alpha = (int) (Math.sin(t * Math.PI) * 185f);
            bgDetailPaint.setColor(Color.argb(alpha, 254, 240, 138));
            c.drawCircle(sx, sy, dpf(1.5f + (i % 2) * 0.8f), bgDetailPaint);
        }
    }

    private void drawCrystalPillar(Canvas c, float x, float y, float halfW, float halfH) {
        scenePath.reset();
        scenePath.moveTo(x, y - halfH);
        scenePath.lineTo(x + halfW, y - halfH * 0.35f);
        scenePath.lineTo(x + halfW * 0.72f, y + halfH * 0.65f);
        scenePath.lineTo(x, y + halfH);
        scenePath.lineTo(x - halfW * 0.72f, y + halfH * 0.65f);
        scenePath.lineTo(x - halfW, y - halfH * 0.35f);
        scenePath.close();
        bgDetailPaint.setColor(Color.argb(115, 30, 27, 46));
        c.drawPath(scenePath, bgDetailPaint);
        bgStrokePaint.setColor(Color.argb(135, 250, 204, 21));
        bgStrokePaint.setStrokeWidth(dpf(1.1f));
        c.drawPath(scenePath, bgStrokePaint);
    }

    private void drawTwinklingStars(Canvas c, int w, int h, int count, float maxYFrac) {
        int n = Math.min(count, STARS.length);
        for (int i = 0; i < n; i++) {
            float sy = STARS[i][1] * h;
            if (sy > h * maxYFrac) continue;
            float sx = STARS[i][0] * w;
            float twinkle = 0.45f + 0.55f * (float) Math.sin(phase * 2f + STARS[i][3]);
            bgDetailPaint.setColor(Color.argb((int) (twinkle * 215f), 241, 245, 249));
            c.drawCircle(sx, sy, dpf(1.25f) * STARS[i][2], bgDetailPaint);
        }
    }

    // ==================== 5 BADASS BACK GEARS (CLEANLY BEHIND PET) ====================

    private void drawBackGear(Canvas c, float cx, float cy, float left, float top, float right, float bottom,
                              float bw, float bh, float unit, int primary, int accent) {
        switch (backGear) {
            case 2: // 🧣 幻能披風 (Heroic Flowing Cyber Cape)
                drawHeroicCape(c, cx, cy, left, top, right, bottom, bw, bh, primary, accent);
                break;
            case 3: // 🪽 機械光翼 (3-Blade Layered Gundam Mecha Wings)
                drawMechaBladeWings(c, left, right, cy, bw, bh, primary, accent);
                break;
            case 4: // ⚔️ 雙雷光刃 (Twin Crossed Plasma Katanas)
                drawTwinPlasmaKatanas(c, cx, cy, bw, bh, unit, primary, accent);
                break;
            case 5: // 💠 浮游光翼砲 (4 Symmetric Hovering Cyber Fin-Funnels)
                drawCyberFinFunnels(c, cx, cy, bw, bh, primary, accent);
                break;
            case 6: // ⭕ 雷紋神輪 (Clean Raijin Thunder-God Halo Ring + 6 Nodes)
                drawRaijinRing(c, cx, cy, bw, bh, unit, primary, accent);
                break;
            default:
                break;
        }
    }

    private void drawHeroicCape(Canvas c, float cx, float cy, float left, float top, float right, float bottom,
                                float bw, float bh, int primary, int accent) {
        float wave1 = (float) Math.sin(phase * 2.2f) * bw * 0.11f;
        float wave2 = (float) Math.cos(phase * 2.2f + 0.8f) * bw * 0.08f;

        // Sweeping dark metallic cape silhouette billowing to the right & bottom
        wingPath.reset();
        wingPath.moveTo(left + bw * 0.10f, top + bh * 0.14f);
        wingPath.quadTo(left - bw * 0.34f, cy + bh * 0.08f, left - bw * 0.24f + wave2 * 0.4f, bottom + bh * 0.18f);
        wingPath.quadTo(cx + bw * 0.10f, bottom + bh * 0.28f + wave1 * 0.35f,
                right + bw * 0.62f + wave1, bottom + bh * 0.14f + wave2 * 0.4f);
        wingPath.quadTo(right + bw * 0.42f + wave2 * 0.5f, cy + bh * 0.02f,
                right - bw * 0.05f, top + bh * 0.14f);
        wingPath.close();

        armorPaint.setColor(0xE0131C38);
        c.drawPath(wingPath, armorPaint);

        // Glowing neon energy trim along cape edges
        wingStrokePaint.setColor(primary);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.8f), bw * 0.025f));
        c.drawPath(wingPath, wingStrokePaint);

        // Secondary accent energy ribbon near bottom hem
        detailPath.reset();
        detailPath.moveTo(left - bw * 0.16f + wave2 * 0.3f, bottom + bh * 0.09f);
        detailPath.quadTo(cx + bw * 0.12f, bottom + bh * 0.18f + wave1 * 0.28f,
                right + bw * 0.48f + wave1 * 0.85f, bottom + bh * 0.06f + wave2 * 0.3f);
        wingStrokePaint.setColor(Color.argb(195, Color.red(accent), Color.green(accent), Color.blue(accent)));
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.3f), bw * 0.017f));
        c.drawPath(detailPath, wingStrokePaint);
    }

    private void drawMechaBladeWings(Canvas c, float left, float right, float cy,
                                     float bw, float bh, int primary, int accent) {
        float breath = (float) Math.sin(phase * 1.8f) * 3.5f;
        for (int side = -1; side <= 1; side += 2) {
            float ax = (side < 0) ? (left + bw * 0.06f) : (right - bw * 0.06f);
            float ay = cy - bh * 0.04f;
            // 3 crisp fanned mecha wing blades per side (upper, mid, lower)
            float[] angles = {-28f + breath, -4f + breath * 0.6f, 20f + breath * 0.3f};
            float[] lengths = {bw * 0.86f, bw * 0.96f, bw * 0.72f};
            float[] widths = {bh * 0.17f, bh * 0.15f, bh * 0.13f};

            for (int b = 0; b < 3; b++) {
                c.save();
                c.translate(ax, ay + (b - 1) * bh * 0.07f);
                c.rotate(side * angles[b]);

                float len = lengths[b];
                float wHalf = widths[b] * 0.5f;

                // Translucent glowing plasma feather blade
                wingPath.reset();
                wingPath.moveTo(0f, -wHalf * 0.55f);
                wingPath.lineTo(side * len * 0.76f, -wHalf * 0.95f);
                wingPath.lineTo(side * len, -wHalf * 0.15f);
                wingPath.lineTo(side * len * 0.68f, wHalf * 0.85f);
                wingPath.lineTo(0f, wHalf * 0.50f);
                wingPath.close();

                int bladeCol = (b == 1) ? accent : primary;
                wingFillPaint.setColor(Color.argb(b == 1 ? 105 : 125,
                        Color.red(bladeCol), Color.green(bladeCol), Color.blue(bladeCol)));
                c.drawPath(wingPath, wingFillPaint);

                wingStrokePaint.setColor(Color.argb(235,
                        Color.red(bladeCol), Color.green(bladeCol), Color.blue(bladeCol)));
                wingStrokePaint.setStrokeWidth(Math.max(dpf(1.2f), bw * 0.015f));
                c.drawPath(wingPath, wingStrokePaint);

                // Sleek dark metallic armor spine near wing root
                detailPath.reset();
                detailPath.moveTo(0f, -wHalf * 0.45f);
                detailPath.lineTo(side * len * 0.42f, -wHalf * 0.60f);
                detailPath.lineTo(side * len * 0.32f, wHalf * 0.35f);
                detailPath.lineTo(0f, wHalf * 0.35f);
                detailPath.close();
                armorPaint.setColor(0xEB111827);
                c.drawPath(detailPath, armorPaint);

                c.restore();
            }
        }
    }

    private void drawTwinPlasmaKatanas(Canvas c, float cx, float cy, float bw, float bh,
                                       float unit, int primary, int accent) {
        float hover = (float) Math.sin(phase * 2.2f) * bh * 0.025f;
        float swordHalfLen = bh * 0.86f;
        float bladeW = bw * 0.095f;

        for (int side = -1; side <= 1; side += 2) {
            c.save();
            c.translate(cx, cy + hover);
            c.rotate(side * 36f);

            // Outer luminous blade aura
            wingPath.reset();
            wingPath.moveTo(-bladeW * 0.55f, -swordHalfLen * 0.48f);
            wingPath.lineTo(bladeW * 0.55f, -swordHalfLen * 0.48f);
            wingPath.lineTo(bladeW * 0.42f, swordHalfLen * 0.86f);
            wingPath.lineTo(0f, swordHalfLen * 1.06f);
            wingPath.lineTo(-bladeW * 0.42f, swordHalfLen * 0.86f);
            wingPath.close();

            int col = (side < 0) ? primary : accent;
            wingFillPaint.setColor(Color.argb(175, Color.red(col), Color.green(col), Color.blue(col)));
            c.drawPath(wingPath, wingFillPaint);

            // Bright razor white energy core line
            sparkPaint.setColor(Color.WHITE);
            sparkPaint.setAlpha(235);
            sparkPaint.setStrokeWidth(Math.max(dpf(1.3f), unit * 0.011f));
            c.drawLine(0f, -swordHalfLen * 0.44f, 0f, swordHalfLen * 0.96f, sparkPaint);

            // Glowing diamond tsuba crossguard above shoulder
            armorPaint.setColor(col);
            detailPath.reset();
            detailPath.moveTo(-bladeW * 1.65f, -swordHalfLen * 0.50f);
            detailPath.lineTo(0f, -swordHalfLen * 0.59f);
            detailPath.lineTo(bladeW * 1.65f, -swordHalfLen * 0.50f);
            detailPath.lineTo(0f, -swordHalfLen * 0.41f);
            detailPath.close();
            c.drawPath(detailPath, armorPaint);

            // Sleek dark katana grip handle + pommel
            armorPaint.setColor(0xFF0F172A);
            visorRect.set(-bladeW * 0.55f, -swordHalfLen * 0.92f, bladeW * 0.55f, -swordHalfLen * 0.50f);
            c.drawRoundRect(visorRect, bladeW * 0.3f, bladeW * 0.3f, armorPaint);
            wingStrokePaint.setColor(col);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1.1f), unit * 0.009f));
            c.drawRoundRect(visorRect, bladeW * 0.3f, bladeW * 0.3f, wingStrokePaint);

            orbPaint.setColor(accent);
            c.drawCircle(0f, -swordHalfLen * 0.94f, bladeW * 0.48f, orbPaint);
            c.restore();
        }
    }

    private void drawCyberFinFunnels(Canvas c, float cx, float cy, float bw, float bh, int primary, int accent) {
        // 4 clean futuristic drone pods arranged in an open symmetrical V-arc (zero center clutter!)
        float[][] pods = {
                {-0.96f, -0.34f, -24f, 0f},
                {-0.88f,  0.26f, -10f, 1.4f},
                { 0.96f, -0.34f,  24f, 0.7f},
                { 0.88f,  0.26f,  10f, 2.1f}
        };
        float podW = bw * 0.21f;
        float podH = bh * 0.34f;

        for (int i = 0; i < pods.length; i++) {
            float hoverY = (float) Math.sin(phase * 2.2f + pods[i][3]) * bh * 0.045f;
            float px = cx + pods[i][0] * bw;
            float py = cy + pods[i][1] * bh + hoverY;
            int col = (i % 2 == 0) ? primary : accent;

            c.save();
            c.translate(px, py);
            c.rotate(pods[i][2]);

            // Hexagonal mecha drone casing
            detailPath.reset();
            detailPath.moveTo(0f, -podH * 0.55f);
            detailPath.lineTo(podW * 0.52f, -podH * 0.22f);
            detailPath.lineTo(podW * 0.46f, podH * 0.32f);
            detailPath.lineTo(0f, podH * 0.55f);
            detailPath.lineTo(-podW * 0.46f, podH * 0.32f);
            detailPath.lineTo(-podW * 0.52f, -podH * 0.22f);
            detailPath.close();

            armorPaint.setColor(0xEB0F172A);
            c.drawPath(detailPath, armorPaint);
            wingStrokePaint.setColor(col);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1.3f), bw * 0.016f));
            c.drawPath(detailPath, wingStrokePaint);

            // Inner glowing energy core bar
            orbPaint.setColor(col);
            c.drawCircle(0f, -podH * 0.06f, podW * 0.22f, orbPaint);
            orbPaint.setColor(Color.WHITE);
            c.drawCircle(0f, -podH * 0.06f, podW * 0.10f, orbPaint);

            // Subtle energy thruster glint at tip
            int glowA = 110 + (int) (75 * Math.sin(phase * 3f + i));
            orbPaint.setColor(Color.argb(glowA, Color.red(col), Color.green(col), Color.blue(col)));
            c.drawCircle(0f, -podH * 0.62f, podW * 0.26f, orbPaint);
            c.restore();
        }
    }

    private void drawRaijinRing(Canvas c, float cx, float cy, float bw, float bh, float unit, int primary, int accent) {
        float ringR = Math.max(bw, bh) * 0.84f;

        // Soft outer luminous glow ring
        haloPaint.setColor(Color.argb(65, Color.red(accent), Color.green(accent), Color.blue(accent)));
        haloPaint.setStrokeWidth(Math.max(dpf(6f), unit * 0.036f));
        c.drawCircle(cx, cy, ringR, haloPaint);

        // Crisp main metallic thunder-god ring
        haloPaint.setColor(Color.argb(210, Color.red(accent), Color.green(accent), Color.blue(accent)));
        haloPaint.setStrokeWidth(Math.max(dpf(2.0f), unit * 0.015f));
        c.drawCircle(cx, cy, ringR, haloPaint);

        // 6 cleanly spaced rotating diamond/drum emblem nodes around the ring
        float nodeR = Math.max(dpf(4.2f), unit * 0.034f);
        double rot = phase * 0.35;
        for (int i = 0; i < 6; i++) {
            double ang = rot + i * (Math.PI / 3.0) - Math.PI / 2.0;
            float nx = cx + (float) Math.cos(ang) * ringR;
            float ny = cy + (float) Math.sin(ang) * ringR;
            int nodeCol = (i % 2 == 0) ? accent : primary;

            c.save();
            c.translate(nx, ny);
            c.rotate((float) Math.toDegrees(ang) + 90f);

            // Dark beveled outer medallion
            armorPaint.setColor(0xF00F172A);
            c.drawCircle(0f, 0f, nodeR, armorPaint);
            wingStrokePaint.setColor(nodeCol);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1.3f), unit * 0.010f));
            c.drawCircle(0f, 0f, nodeR, wingStrokePaint);

            // Inner bright diamond emblem
            detailPath.reset();
            detailPath.moveTo(0f, -nodeR * 0.56f);
            detailPath.lineTo(nodeR * 0.44f, 0f);
            detailPath.lineTo(0f, nodeR * 0.56f);
            detailPath.lineTo(-nodeR * 0.44f, 0f);
            detailPath.close();
            orbPaint.setColor(nodeCol);
            c.drawPath(detailPath, orbPaint);
            c.restore();
        }
    }

    // ==================== 5 BADASS HEADPIECES (CLEANLY FITTED TO HEAD) ====================

    private void drawHeadGear(Canvas c, float cx, float top, float left, float right,
                              float bw, float bh, float capH, float unit, int primary, int accent) {
        switch (headGear) {
            case 2: // 🎧 電競耳機 (Cyber Gaming Headphones)
                drawCyberHeadphones(c, cx, top, left, right, bw, bh, unit, primary, accent);
                break;
            case 3: // 👑 雷皇王冠 (Sculpted Imperial Thunder Crown)
                float crownY = top - (bodyStyle == 0 ? capH * 0.78f : capH * 0.25f);
                drawImperialCrown(c, cx, crownY, bw, bh, primary, accent);
                break;
            case 4: // ⚡ 雷神額飾 (Gundam V-Fin Mecha Forehead Crest)
                drawMechaVFinCrest(c, cx, top, bw, bh, primary, accent);
                break;
            case 5: // 😈 賽博電角 (Swept Neon Cyber Horns)
                drawCyberHorns(c, left, top, right, bw, bh, primary, accent);
                break;
            case 6: // 💫 量子光環 (Floating Segmented Cyber Halo)
                drawQuantumTopHalo(c, cx, top, bw, bh, unit, primary, accent);
                break;
            default:
                break;
        }
    }

    private void drawCyberHeadphones(Canvas c, float cx, float top, float left, float right,
                                     float bw, float bh, float unit, int primary, int accent) {
        // Sleek dark metallic headband arching smoothly over top
        haloOval.set(left - bw * 0.08f, top - bh * 0.22f, right + bw * 0.08f, top + bh * 0.50f);
        haloPaint.setColor(0xFF0F172A);
        haloPaint.setStrokeWidth(Math.max(dpf(4.2f), unit * 0.032f));
        c.drawArc(haloOval, 194f, 152f, false, haloPaint);

        haloPaint.setColor(primary);
        haloPaint.setStrokeWidth(Math.max(dpf(1.4f), unit * 0.011f));
        c.drawArc(haloOval, 200f, 140f, false, haloPaint);

        // Left & Right glowing cyber earcups hugging upper sides
        float cupW = bw * 0.16f;
        float cupH = bh * 0.28f;
        float cupY = top + bh * 0.34f;
        for (int side = -1; side <= 1; side += 2) {
            float ex = (side < 0) ? (left - cupW * 0.45f) : (right + cupW * 0.45f);
            visorRect.set(ex - cupW * 0.5f, cupY - cupH * 0.5f, ex + cupW * 0.5f, cupY + cupH * 0.5f);
            armorPaint.setColor(0xFF0F172A);
            c.drawRoundRect(visorRect, cupW * 0.45f, cupW * 0.45f, armorPaint);
            wingStrokePaint.setColor(primary);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1.4f), unit * 0.012f));
            c.drawRoundRect(visorRect, cupW * 0.45f, cupW * 0.45f, wingStrokePaint);

            // Neon LED accent strip on earcup
            orbPaint.setColor(accent);
            c.drawCircle(ex, cupY, cupW * 0.22f, orbPaint);
        }
    }

    private void drawImperialCrown(Canvas c, float cx, float crY, float bw, float bh, int primary, int accent) {
        float crW = bw * 0.48f;
        float crH = bh * 0.19f;

        crownPath.reset();
        crownPath.moveTo(cx - crW * 0.48f, crY);
        crownPath.lineTo(cx - crW * 0.52f, crY - crH * 0.78f);
        crownPath.lineTo(cx - crW * 0.26f, crY - crH * 0.36f);
        crownPath.lineTo(cx - crW * 0.16f, crY - crH * 0.88f);
        crownPath.lineTo(cx - crW * 0.06f, crY - crH * 0.42f);
        crownPath.lineTo(cx, crY - crH * 1.08f);
        crownPath.lineTo(cx + crW * 0.06f, crY - crH * 0.42f);
        crownPath.lineTo(cx + crW * 0.16f, crY - crH * 0.88f);
        crownPath.lineTo(cx + crW * 0.26f, crY - crH * 0.36f);
        crownPath.lineTo(cx + crW * 0.52f, crY - crH * 0.78f);
        crownPath.lineTo(cx + crW * 0.48f, crY);
        crownPath.close();

        crownPaint.setColor(accent);
        c.drawPath(crownPath, crownPaint);
        wingStrokePaint.setColor(0xCC0F172A);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.1f), bw * 0.013f));
        c.drawPath(crownPath, wingStrokePaint);

        // Glowing central diamond jewel
        float jr = Math.max(dpf(2.6f), bw * 0.048f);
        detailPath.reset();
        detailPath.moveTo(cx, crY - crH * 0.34f - jr);
        detailPath.lineTo(cx + jr * 0.78f, crY - crH * 0.34f);
        detailPath.lineTo(cx, crY - crH * 0.34f + jr);
        detailPath.lineTo(cx - jr * 0.78f, crY - crH * 0.34f);
        detailPath.close();
        orbPaint.setColor(primary);
        c.drawPath(detailPath, orbPaint);
        orbPaint.setColor(Color.WHITE);
        c.drawCircle(cx, crY - crH * 0.34f, jr * 0.34f, orbPaint);
    }

    private void drawMechaVFinCrest(Canvas c, float cx, float top, float bw, float bh, int primary, int accent) {
        float baseY = top + bh * 0.08f;
        // Iconic Gundam golden V-fin blades sweeping sharply out & up
        for (int side = -1; side <= 1; side += 2) {
            crownPath.reset();
            crownPath.moveTo(cx, baseY + bh * 0.02f);
            crownPath.lineTo(cx + side * bw * 0.56f, baseY - bh * 0.26f);
            crownPath.lineTo(cx + side * bw * 0.44f, baseY - bh * 0.11f);
            crownPath.lineTo(cx + side * bw * 0.08f, baseY + bh * 0.06f);
            crownPath.close();

            crownPaint.setColor(accent);
            c.drawPath(crownPath, crownPaint);
            wingStrokePaint.setColor(0xDD0F172A);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1f), bw * 0.012f));
            c.drawPath(crownPath, wingStrokePaint);

            // Smaller secondary upper fin
            detailPath.reset();
            detailPath.moveTo(cx + side * bw * 0.04f, baseY - bh * 0.02f);
            detailPath.lineTo(cx + side * bw * 0.26f, baseY - bh * 0.24f);
            detailPath.lineTo(cx + side * bw * 0.20f, baseY - bh * 0.12f);
            detailPath.close();
            orbPaint.setColor(primary);
            c.drawPath(detailPath, orbPaint);
        }

        // Center glowing hexagonal forehead sensor gem
        float gr = Math.max(dpf(3.5f), bw * 0.075f);
        detailPath.reset();
        detailPath.moveTo(cx, baseY - gr);
        detailPath.lineTo(cx + gr * 0.85f, baseY);
        detailPath.lineTo(cx, baseY + gr);
        detailPath.lineTo(cx - gr * 0.85f, baseY);
        detailPath.close();
        armorPaint.setColor(0xFF0F172A);
        c.drawPath(detailPath, armorPaint);
        orbPaint.setColor(primary);
        c.drawCircle(cx, baseY, gr * 0.56f, orbPaint);
        orbPaint.setColor(Color.WHITE);
        c.drawCircle(cx, baseY, gr * 0.24f, orbPaint);
    }

    private void drawCyberHorns(Canvas c, float left, float top, float right,
                                float bw, float bh, int primary, int accent) {
        for (int side = -1; side <= 1; side += 2) {
            float bx = (side < 0) ? (left + bw * 0.16f) : (right - bw * 0.16f);
            float by = top + bh * 0.05f;

            // Sleek dark curved cyber demon horn silhouette
            detailPath.reset();
            detailPath.moveTo(bx - side * bw * 0.06f, by + bh * 0.03f);
            detailPath.quadTo(bx + side * bw * 0.28f, by - bh * 0.08f,
                    bx + side * bw * 0.30f, by - bh * 0.36f);
            detailPath.quadTo(bx + side * bw * 0.12f, by - bh * 0.16f,
                    bx + side * bw * 0.06f, by - bh * 0.02f);
            detailPath.close();

            armorPaint.setColor(0xF2111827);
            c.drawPath(detailPath, armorPaint);

            // Glowing neon inner ridge along the horn curve
            wingStrokePaint.setColor(primary);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1.5f), bw * 0.019f));
            c.drawPath(detailPath, wingStrokePaint);

            // Bright tip energy gleam
            orbPaint.setColor(accent);
            c.drawCircle(bx + side * bw * 0.29f, by - bh * 0.34f, Math.max(dpf(1.8f), bw * 0.024f), orbPaint);
        }
    }

    private void drawQuantumTopHalo(Canvas c, float cx, float top, float bw, float bh,
                                    float unit, int primary, int accent) {
        float haloY = top - bh * 0.24f + (float) Math.sin(phase * 2f) * (bh * 0.025f);
        float rx = bw * 0.44f;
        float ry = bh * 0.085f;
        haloOval.set(cx - rx, haloY - ry, cx + rx, haloY + ry);

        c.save();
        c.rotate(-6f, cx, haloY);

        // Soft outer luminous bloom
        haloPaint.setColor(Color.argb(85, Color.red(primary), Color.green(primary), Color.blue(primary)));
        haloPaint.setStrokeWidth(Math.max(dpf(4.8f), unit * 0.032f));
        c.drawOval(haloOval, haloPaint);

        // Crisp segmented main ring
        haloPaint.setColor(accent);
        haloPaint.setStrokeWidth(Math.max(dpf(1.9f), unit * 0.014f));
        c.drawArc(haloOval, 15f, 150f, false, haloPaint);
        haloPaint.setColor(primary);
        c.drawArc(haloOval, 195f, 150f, false, haloPaint);

        // 2 tiny orbiting light glints on the halo
        for (int i = 0; i < 2; i++) {
            double a = phase * 1.4 + i * Math.PI;
            float gx = cx + (float) Math.cos(a) * rx;
            float gy = haloY + (float) Math.sin(a) * ry;
            orbPaint.setColor(Color.WHITE);
            c.drawCircle(gx, gy, Math.max(dpf(1.8f), unit * 0.013f), orbPaint);
        }
        c.restore();
    }

    private void buildBodySilhouettePath(Path p, float left, float top, float right, float bottom, float radius) {
        p.reset();
        float bw = right - left;
        float bh = bottom - top;
        if (bodyStyle == 1) {
            // Sleek Octagonal Mecha Core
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
            p.moveTo(cx, top - bh * 0.05f);
            p.lineTo(right + bw * 0.04f, cy - bh * 0.14f);
            p.lineTo(right - bw * 0.06f, bottom - bh * 0.08f);
            p.lineTo(cx, bottom + bh * 0.05f);
            p.lineTo(left + bw * 0.06f, bottom - bh * 0.08f);
            p.lineTo(left - bw * 0.04f, cy - bh * 0.14f);
            p.close();
        } else {
            // Classic Battery (0) & Cyber Cat (3) rounded sleek body
            bodyRect.set(left, top, right, bottom);
            p.addRoundRect(bodyRect, radius, radius, Path.Direction.CW);
        }
    }

    private void drawMechaCrestAndPauldrons(Canvas c, float left, float top, float right, float bottom,
                                            float bw, float bh, int primary, int accent) {
        armorPaint.setColor(Color.parseColor("#1E293B"));

        detailPath.reset();
        detailPath.moveTo(left + bw * 0.05f, top + bh * 0.08f);
        detailPath.lineTo(left - bw * 0.15f, top + bh * 0.17f);
        detailPath.lineTo(left - bw * 0.10f, top + bh * 0.34f);
        detailPath.lineTo(left + bw * 0.04f, top + bh * 0.29f);
        detailPath.close();
        c.drawPath(detailPath, armorPaint);
        bodyBorderPaint.setColor(primary);
        c.drawPath(detailPath, bodyBorderPaint);

        detailPath.reset();
        detailPath.moveTo(right - bw * 0.05f, top + bh * 0.08f);
        detailPath.lineTo(right + bw * 0.15f, top + bh * 0.17f);
        detailPath.lineTo(right + bw * 0.10f, top + bh * 0.34f);
        detailPath.lineTo(right - bw * 0.04f, top + bh * 0.29f);
        detailPath.close();
        c.drawPath(detailPath, armorPaint);
        c.drawPath(detailPath, bodyBorderPaint);
    }

    private void drawCatEars(Canvas c, float left, float top, float right, float bw, float bh, int primary, int accent) {
        armorPaint.setColor(darkMode || colorTheme == 4 || (!compactMode && backdropLevel >= 2)
                ? Color.parseColor("#1E293B") : Color.parseColor("#E2E8F0"));
        detailPath.reset();
        detailPath.moveTo(left + bw * 0.06f, top + bh * 0.12f);
        detailPath.lineTo(left - bw * 0.03f, top - bh * 0.16f);
        detailPath.lineTo(left + bw * 0.29f, top + bh * 0.02f);
        detailPath.close();
        c.drawPath(detailPath, armorPaint);
        bodyBorderPaint.setColor(primary);
        c.drawPath(detailPath, bodyBorderPaint);

        detailPath.reset();
        detailPath.moveTo(right - bw * 0.06f, top + bh * 0.12f);
        detailPath.lineTo(right + bw * 0.03f, top - bh * 0.16f);
        detailPath.lineTo(right - bw * 0.29f, top + bh * 0.02f);
        detailPath.close();
        c.drawPath(detailPath, armorPaint);
        c.drawPath(detailPath, bodyBorderPaint);

        orbPaint.setColor(accent);
        detailPath.reset();
        detailPath.moveTo(left + bw * 0.09f, top + bh * 0.07f);
        detailPath.lineTo(left + bw * 0.04f, top - bh * 0.08f);
        detailPath.lineTo(left + bw * 0.21f, top + bh * 0.02f);
        detailPath.close();
        c.drawPath(detailPath, orbPaint);

        detailPath.reset();
        detailPath.moveTo(right - bw * 0.09f, top + bh * 0.07f);
        detailPath.lineTo(right - bw * 0.04f, top - bh * 0.08f);
        detailPath.lineTo(right - bw * 0.21f, top + bh * 0.02f);
        detailPath.close();
        c.drawPath(detailPath, orbPaint);
    }

    private void drawFace(Canvas canvas, float cx, float top, float bw, float bh, int primary, int accent) {
        // Ensure crisp razor-sharp contrast on bright fills (yellow/gold/ice-cyan) vs dark fills!
        boolean brightFillCoversEyes = batteryPercent >= 62 && isBrightChargeFill();
        boolean lightEmptyShell = batteryPercent < 62 && !darkMode && bodyStyle != 1 && colorTheme != 4
                && (compactMode || backdropLevel == 1);
        int faceColor = (brightFillCoversEyes || lightEmptyShell)
                ? Color.parseColor("#0F172A")
                : Color.WHITE;

        float eyeY = top + bh * 0.39f;
        float eyeOffsetX = bw * 0.185f;
        float eyeR = bw * 0.058f;
        boolean blinking = (phase > 5.95f);

        if (eyeStyle == 1) {
            visorRect.set(cx - bw * 0.34f, eyeY - bh * 0.08f, cx + bw * 0.34f, eyeY + bh * 0.075f);
            visorPaint.setColor(Color.parseColor("#090F20"));
            canvas.drawRoundRect(visorRect, bh * 0.05f, bh * 0.05f, visorPaint);
            bodyBorderPaint.setColor(primary);
            canvas.drawRoundRect(visorRect, bh * 0.05f, bh * 0.05f, bodyBorderPaint);

            float scanX = cx + (float) Math.sin(phase * 2f) * (bw * 0.22f);
            orbPaint.setColor(tapBounce > 0.25f ? accent : primary);
            canvas.drawCircle(scanX, eyeY, Math.max(dpf(2f), bw * 0.046f), orbPaint);
            orbPaint.setColor(Color.WHITE);
            canvas.drawCircle(scanX, eyeY, Math.max(dpf(1f), bw * 0.022f), orbPaint);
            return;
        }

        if (eyeStyle == 3) {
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

            sparkPaint.setColor(Color.argb(180, 255, 255, 255));
            canvas.drawLine(cx - lensW * 0.72f, eyeY - lensH * 0.30f, cx - lensW * 0.42f, eyeY + lensH * 0.28f, sparkPaint);
            canvas.drawLine(cx + lensW * 0.32f, eyeY - lensH * 0.30f, cx + lensW * 0.62f, eyeY + lensH * 0.28f, sparkPaint);

            facePaint.setColor(faceColor);
            facePaint.setStyle(Paint.Style.STROKE);
            float mouthY = eyeY + lensH * 0.95f;
            smileRect.set(cx - eyeR * 1.15f, mouthY - eyeR * 0.4f, cx + eyeR * 1.15f, mouthY + eyeR * 0.9f);
            canvas.drawArc(smileRect, 12f, 145f, false, facePaint);
            return;
        }

        if (eyeStyle == 2 && tapBounce <= 0.25f && batteryPercent >= 30 && !blinking) {
            orbPaint.setColor(brightFillCoversEyes ? Color.parseColor("#0F172A") : accent);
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

        // Classic Expressive Cute Eyes
        facePaint.setColor(faceColor);
        if (tapBounce > 0.25f && activeReaction != REACTION_WRONG) {
            facePaint.setStyle(Paint.Style.STROKE);
            drawHappyEye(canvas, cx - eyeOffsetX, eyeY, eyeR * 1.35f);
            drawHappyEye(canvas, cx + eyeOffsetX, eyeY, eyeR * 1.35f);
        } else if (batteryPercent < 30 || blinking) {
            facePaint.setStyle(Paint.Style.STROKE);
            canvas.drawLine(cx - eyeOffsetX - eyeR, eyeY, cx - eyeOffsetX + eyeR, eyeY, facePaint);
            canvas.drawLine(cx + eyeOffsetX - eyeR, eyeY, cx + eyeOffsetX + eyeR, eyeY, facePaint);
        } else {
            facePaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx - eyeOffsetX, eyeY, eyeR, facePaint);
            canvas.drawCircle(cx + eyeOffsetX, eyeY, eyeR, facePaint);
            facePaint.setColor(Color.WHITE);
            canvas.drawCircle(cx - eyeOffsetX - eyeR * 0.26f, eyeY - eyeR * 0.26f, eyeR * 0.34f, facePaint);
            canvas.drawCircle(cx + eyeOffsetX - eyeR * 0.26f, eyeY - eyeR * 0.26f, eyeR * 0.34f, facePaint);
            facePaint.setColor(faceColor);
        }

        // Soft cheeks
        canvas.drawCircle(cx - eyeOffsetX * 1.45f, eyeY + eyeR * 1.50f, eyeR * 0.82f, cheekPaint);
        canvas.drawCircle(cx + eyeOffsetX * 1.45f, eyeY + eyeR * 1.50f, eyeR * 0.82f, cheekPaint);

        // Mouth
        facePaint.setStyle(Paint.Style.STROKE);
        float mouthY = eyeY + eyeR * 1.38f;
        if ((batteryPercent < 30 && tapBounce <= 0.2f) || (activeReaction == REACTION_WRONG && tapBounce > 0.15f)) {
            canvas.drawLine(cx - eyeR * 0.75f, mouthY + eyeR * 0.45f, cx + eyeR * 0.75f, mouthY + eyeR * 0.45f, facePaint);
        } else {
            smileRect.set(cx - eyeR * 1.05f, mouthY - eyeR * 0.45f, cx + eyeR * 1.05f, mouthY + eyeR * 1.05f);
            canvas.drawArc(smileRect, 15f, 150f, false, facePaint);
        }
    }

    private void drawHappyEye(Canvas canvas, float ex, float ey, float r) {
        happyEyePath.reset();
        happyEyePath.moveTo(ex - r, ey + r * 0.2f);
        happyEyePath.quadTo(ex, ey - r * 0.9f, ex + r, ey + r * 0.2f);
        canvas.drawPath(happyEyePath, facePaint);
    }

    private float dpf(float value) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
