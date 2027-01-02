package io.github.ptuucd.hyjquiz;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Custom 60fps Canvas animated EE Lightning Pet (v3.6 — 15 Scenic Backdrops + 20 Blind-Box Cosmetics + Widget Showcase):
 * - Clean, glossy, iconic pet silhouette with zero tangled wireframe clutter
 * - 10 progressive unlockable animated scenic stage backgrounds + 5 exclusive Blind-Box/Christmas backdrops
 * - 4 body silhouettes, 9 color themes, 4 expressive eye/visor styles, 12 headpieces & 12 back gear styles
 * - Transparent compact mode for floating companion + Scenic Widget Showcase & Share Card Bitmap snapshot renderers
 */
public class EEPetView extends View {

    public static final int REACTION_NORMAL = 0;
    public static final int REACTION_CORRECT = 1;
    public static final int REACTION_WRONG = 2;
    public static final int REACTION_COMBO = 3;
    public static final int REACTION_EAT = 4;
    public static final int REACTION_DIZZY = 5;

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
            {0xFF67E8F9, 0xFF6366F1, 0xFFA5F3FC, 0xFF38BDF8, 0xFF132238, 0xFF0A1426, 0xFFF0F9FF, 0xFFE0F2FE},
            // 6: 🎄 聖誕暖紅金 (Christmas Limited)
            {0xFFEF4444, 0xFFB91C1C, 0xFFFDE047, 0xFFEF4444, 0xFF2D1216, 0xFF18090C, 0xFFFFF5F5, 0xFFFEE2E2},
            // 7: 🌈 幻彩全息霓虹 (SSR Blind-Box)
            {0xFF22D3EE, 0xFFD946EF, 0xFFFDE047, 0xFFD946EF, 0xFF181432, 0xFF0C0A1E, 0xFFFDF4FF, 0xFFE0F2FE},
            // 8: 🌸 櫻吹雪幻粉 (SR Blind-Box)
            {0xFFF472B6, 0xFFEC4899, 0xFFFDE047, 0xFFF472B6, 0xFF2B1429, 0xFF170B19, 0xFFFFF1F7, 0xFFFCE7F3}
    };

    // Scenic backdrop top/mid/bottom sky gradients for 1..15 (index 0..14)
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
            {0xFF0B0E1D, 0xFF1B1A33, 0xFF332619}, // 10: 👑 創世極光殿
            {0xFF07152B, 0xFF0F2744, 0xFF1A3A5C}, // 11: ❄️ 極光聖誕雪夜 (Christmas Limited)
            {0xFF09071A, 0xFF160D33, 0xFF0F1D3A}, // 12: 🌌 賽博雨夜霓虹 (Blind-Box SR)
            {0xFF170709, 0xFF320E14, 0xFF5A1D12}, // 13: 🌋 雷霆熔岩殿堂 (Blind-Box SSR)
            {0xFF031424, 0xFF062942, 0xFF0A435C}, // 14: 🌊 深海電磁遺跡 (Blind-Box SR)
            {0xFF14091D, 0xFF2B1033, 0xFF4A1829}, // 15: 🏯 雷鳴神社鳥居 (Blind-Box SSR)
            {0xFF1A0A2E, 0xFF3B1554, 0xFF6B2A1E}, // 16: 🌟 超新星耀殿 (Lv.11)
            {0xFF06162E, 0xFF0F2F54, 0xFF261E54}, // 17: 🌀 時空裂隙門 (Lv.12)
            {0xFF090F26, 0xFF17274E, 0xFF243B6B}, // 18: ⚡ 蒼穹雷霆塔 (Lv.13)
            {0xFF04030D, 0xFF130B2E, 0xFF291342}, // 19: 🌌 黑洞奇點海 (Lv.14)
            {0xFF0D0B1E, 0xFF221A3D, 0xFF423118}, // 20: 👑 永恆神域天穹 (Lv.15)
            {0xFF07070D, 0xFF140C18, 0xFF281214}  // 21: 🌃 跨年極光煙火城 (2027 Limited)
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

    private final Paint bgSkyPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint bgAccentPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint bgAccentPaint2 = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint bgDetailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stageBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint auraPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint bodyBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chargePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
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
    private int comboAuraTier = 0; // 0=none, 1=3+ combo, 2=5+ overload, 3=10+ god-mode

    private int batteryPercent = 65;
    private int level = 1;
    private int backdropLevel = 1;
    private int colorTheme = 0;
    private int bodyStyle = 0;
    private int eyeStyle = 0;
    private int headGear = 1; // 1=none, 2..6=level, 7..12=blind-box
    private int backGear = 1; // 1=none, 2..6=level, 7..12=blind-box
    private static final int[] XMAS_LED_COLORS = {0xFFEF4444, 0xFF38BDF8, 0xFFFACC15, 0xFFF472B6};
    private static final float[][] XMAS_LED_COORDS = {
            {-0.26f, 0.20f}, {0.24f, 0.25f}, {-0.14f, 0.48f}, {0.18f, 0.56f}
    };

    private int roomDecorMask = 0;
    private boolean customRoomDecorOverride = false;
    private int roomThemeId = 0;
    private boolean customRoomThemeOverride = false;
    private int equippedSkillId = 0;
    private boolean customSkillOverride = false;
    private final float[] decorOffsetX = new float[6];
    private final float[] decorOffsetY = new float[6];
    private boolean customDecorOffsetsOverride = false;
    private boolean forceBlinkEyes = false;
    private boolean offscreenMode = false;
    private long reactionStartUptimeMs = 0L;
    private boolean darkMode = false;
    private boolean compactMode = false;
    private boolean widgetShowcaseMode = false;
    private float dpfScaleOverride = 0f;
    private OnPetTapListener tapListener;

    public EEPetView(Context context) {
        this(context, false);
    }

    private EEPetView(Context context, boolean offscreen) {
        super(context);
        this.offscreenMode = offscreen;
        if (!offscreen) {
            setClickable(true);
            setFocusable(true);
        }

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

        if (!offscreen) {
            setOnClickListener(v -> {
                triggerReaction(REACTION_NORMAL);
                if (tapListener != null) {
                    tapListener.onPetTapped();
                }
            });
        }
    }

    /**
     * Renders a crisp offscreen Bitmap snapshot of the user's current customized EE Pet
     * for exported Study Battle Cards, Fortune Posters, or compact transparent previews.
     */
    public static Bitmap renderSnapshot(Context ctx, EEPetManager.PetState state,
                                        boolean dark, boolean compact, int widthPx, int heightPx) {
        int safeW = Math.max(64, Math.min(1024, widthPx));
        int safeH = Math.max(64, Math.min(1024, heightPx));
        Bitmap bmp = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        EEPetView view = new EEPetView(ctx, true);
        view.dpfScaleOverride = Math.min(safeW, safeH) / (compact ? 140f : 210f);
        view.stageBorderPaint.setStrokeWidth(view.dpf(1f));
        view.compactMode = compact;
        view.phase = 0.85f;
        view.updateState(state, dark);
        view.measure(
                MeasureSpec.makeMeasureSpec(safeW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(safeH, MeasureSpec.EXACTLY));
        view.layout(0, 0, safeW, safeH);
        view.draw(canvas);
        return bmp;
    }

    /**
     * Renders a rich full-scenic-stage offscreen Bitmap specifically framed for the Android
     * Home Screen Widget's right showcase card (Static Mode).
     */
    public static Bitmap renderWidgetShowcaseSnapshot(Context ctx, EEPetManager.PetState state,
                                                      int widthPx, int heightPx) {
        return renderWidgetShowcaseFrame(ctx, state, widthPx, heightPx, 0.85f, false);
    }

    /**
     * Renders a single animation frame (phase in [0, 2*PI], optional natural eye blink).
     */
    public static Bitmap renderWidgetShowcaseFrame(Context ctx, EEPetManager.PetState state,
                                                   int widthPx, int heightPx,
                                                   float animPhase, boolean blinkEyes) {
        int safeW = Math.max(84, Math.min(512, widthPx));
        int safeH = Math.max(84, Math.min(640, heightPx));
        Bitmap bmp = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        EEPetView view = new EEPetView(ctx, true);
        view.dpfScaleOverride = Math.min(safeW, safeH) / 185f;
        view.stageBorderPaint.setStrokeWidth(view.dpf(1f));
        view.compactMode = false;
        view.widgetShowcaseMode = true;
        view.phase = animPhase;
        view.forceBlinkEyes = blinkEyes;
        view.updateState(state, true);
        view.measure(
                MeasureSpec.makeMeasureSpec(safeW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(safeH, MeasureSpec.EXACTLY));
        view.layout(0, 0, safeW, safeH);
        view.draw(canvas);
        return bmp;
    }

    public interface WidgetFrameConsumer {
        boolean onFrameRendered(int frameIndex, Bitmap frameBitmap);
    }

    /**
     * Streams a seamless Retina HD ARGB_8888 animation cycle (or 1-frame static HD render)
     * reusing ONE offscreen EEPetView and ONE reusable Bitmap buffer (peak RAM = 1 frame!).
     * Clears to transparent before each frame so rounded widget corners stay razor-sharp.
     */
    public static int renderWidgetShowcaseFramesStreaming(Context ctx, EEPetManager.PetState state,
                                                          int widthPx, int heightPx,
                                                          int frameCount, int roomDecorMask,
                                                          WidgetFrameConsumer consumer) {
        return renderWidgetShowcaseFramesStreaming(ctx, state, widthPx, heightPx, frameCount,
                roomDecorMask, PetPowerupManager.getSelectedRoomTheme(ctx),
                PetPowerupManager.getDecorOffsetsJson(ctx), consumer);
    }

    public static int renderWidgetShowcaseFramesStreaming(Context ctx, EEPetManager.PetState state,
                                                          int widthPx, int heightPx,
                                                          int frameCount, int roomDecorMask,
                                                          int roomThemeId, String decorOffsetsJson,
                                                          WidgetFrameConsumer consumer) {
        if (ctx == null || consumer == null) return 0;
        int count = Math.max(1, Math.min(16, frameCount));
        int safeW = Math.max(120, Math.min(400, widthPx));
        int safeH = Math.max(120, Math.min(640, heightPx));

        EEPetView view = new EEPetView(ctx, true);
        view.dpfScaleOverride = Math.min(safeW, safeH) / 185f;
        view.stageBorderPaint.setStrokeWidth(view.dpf(1f));
        view.compactMode = false;
        view.widgetShowcaseMode = true;
        view.customRoomDecorOverride = true;
        view.roomDecorMask = roomDecorMask;
        view.customRoomThemeOverride = true;
        view.roomThemeId = Math.max(0, Math.min(3, roomThemeId));
        view.setDecorOffsetsFromJson(decorOffsetsJson);
        view.updateState(state, true);
        view.measure(
                MeasureSpec.makeMeasureSpec(safeW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(safeH, MeasureSpec.EXACTLY));
        view.layout(0, 0, safeW, safeH);

        Bitmap sharedBmp = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sharedBmp);
        int blinkFrameIdx = (count >= 8) ? (count * 3) / 4 : Math.max(0, count - 2);
        int rendered = 0;
        try {
            for (int i = 0; i < count; i++) {
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
                view.phase = (count == 1) ? 0.85f : (float) (i * (Math.PI * 2.0 / count));
                view.forceBlinkEyes = (count > 1) && (i == blinkFrameIdx);
                view.draw(canvas);
                if (!consumer.onFrameRendered(i, sharedBmp)) {
                    break;
                }
                rendered++;
            }
        } finally {
            if (!sharedBmp.isRecycled()) {
                sharedBmp.recycle();
            }
        }
        return rendered;
    }

    /**
     * Compact in-memory RGB_565 fallback animation renderer (used only if storage I/O fails).
     */
    public static Bitmap[] renderWidgetShowcaseFrames(Context ctx, EEPetManager.PetState state,
                                                      int widthPx, int heightPx,
                                                      int frameCount, int cornerBgColor,
                                                      int roomDecorMask) {
        int count = Math.max(1, Math.min(16, frameCount));
        int safeW = Math.max(84, Math.min(320, widthPx));
        int safeH = Math.max(84, Math.min(320, heightPx));
        Bitmap[] frames = new Bitmap[count];

        EEPetView view = new EEPetView(ctx, true);
        view.dpfScaleOverride = Math.min(safeW, safeH) / 185f;
        view.stageBorderPaint.setStrokeWidth(view.dpf(1f));
        view.compactMode = false;
        view.widgetShowcaseMode = true;
        view.customRoomDecorOverride = true;
        view.roomDecorMask = roomDecorMask;
        view.customRoomThemeOverride = true;
        view.roomThemeId = PetPowerupManager.getSelectedRoomTheme(ctx);
        view.setDecorOffsetsFromJson(PetPowerupManager.getDecorOffsetsJson(ctx));
        view.updateState(state, true);
        view.measure(
                MeasureSpec.makeMeasureSpec(safeW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(safeH, MeasureSpec.EXACTLY));
        view.layout(0, 0, safeW, safeH);

        int blinkFrameIdx = (count >= 8) ? (count * 3) / 4 : Math.max(0, count - 2);
        for (int i = 0; i < count; i++) {
            Bitmap bmp = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.RGB_565);
            Canvas canvas = new Canvas(bmp);
            canvas.drawColor(cornerBgColor);
            view.phase = (float) (i * (Math.PI * 2.0 / count));
            view.forceBlinkEyes = (i == blinkFrameIdx);
            view.draw(canvas);
            frames[i] = bmp;
        }
        return frames;
    }

    public void setRoomDecorMask(int mask) {
        this.customRoomDecorOverride = true;
        this.roomDecorMask = mask;
        if (!offscreenMode) {
            invalidate();
        }
    }

    public void setRoomThemeId(int themeId) {
        this.customRoomThemeOverride = true;
        this.roomThemeId = Math.max(0, Math.min(3, themeId));
        if (!offscreenMode) {
            invalidate();
        }
    }

    public void setEquippedSkillId(int skillId) {
        this.customSkillOverride = true;
        this.equippedSkillId = Math.max(0, Math.min(PetPowerupManager.SKILLS.length - 1, skillId));
    }

    public void setDecorOffsetLocal(int bitFlag, float dxFrac, float dyFrac) {
        int idx = decorBitIndex(bitFlag);
        if (idx < 0) return;
        this.customDecorOffsetsOverride = true;
        float safeDx = (Float.isNaN(dxFrac) || Float.isInfinite(dxFrac)) ? 0f : dxFrac;
        float safeDy = (Float.isNaN(dyFrac) || Float.isInfinite(dyFrac)) ? 0f : dyFrac;
        decorOffsetX[idx] = Math.max(-0.45f, Math.min(0.45f, safeDx));
        decorOffsetY[idx] = Math.max(-0.40f, Math.min(0.40f, safeDy));
        if (!offscreenMode) {
            invalidate();
        }
    }

    public void setDecorOffsetsFromJson(String json) {
        this.customDecorOffsetsOverride = true;
        for (int i = 0; i < 6; i++) {
            decorOffsetX[i] = 0f;
            decorOffsetY[i] = 0f;
        }
        if (json == null || json.trim().isEmpty()) {
            if (!offscreenMode) invalidate();
            return;
        }
        try {
            org.json.JSONObject obj = new org.json.JSONObject(json);
            for (int i = 0; i < 6; i++) {
                int bit = 1 << i;
                org.json.JSONArray arr = obj.optJSONArray(String.valueOf(bit));
                if (arr != null && arr.length() >= 2) {
                    float rawX = (float) arr.optDouble(0, 0.0);
                    float rawY = (float) arr.optDouble(1, 0.0);
                    decorOffsetX[i] = (Float.isNaN(rawX) || Float.isInfinite(rawX)) ? 0f : Math.max(-0.45f, Math.min(0.45f, rawX));
                    decorOffsetY[i] = (Float.isNaN(rawY) || Float.isInfinite(rawY)) ? 0f : Math.max(-0.40f, Math.min(0.40f, rawY));
                }
            }
        } catch (Throwable ignored) {
        }
        if (!offscreenMode) {
            invalidate();
        }
    }

    private static int decorBitIndex(int bitFlag) {
        switch (bitFlag) {
            case FunArcadeManager.DECOR_OSCILLOSCOPE: return 0;
            case FunArcadeManager.DECOR_NEON_SIGN: return 1;
            case FunArcadeManager.DECOR_TROPHY_SHELF: return 2;
            case FunArcadeManager.DECOR_XMAS_TREE: return 3;
            case FunArcadeManager.DECOR_ENERGY_CRYSTAL: return 4;
            case FunArcadeManager.DECOR_GAMING_CHAIR: return 5;
            default: return -1;
        }
    }

    public void setCompactMode(boolean compact) {
        this.compactMode = compact;
        if (!offscreenMode) {
            setClickable(!compact);
            setFocusable(!compact);
            updateShaders(getWidth(), getHeight());
            invalidate();
        }
    }

    public void setComboAuraTier(int tier) {
        this.comboAuraTier = Math.max(0, Math.min(3, tier));
        if (!offscreenMode) {
            invalidate();
        }
    }

    public void setOnPetTapListener(OnPetTapListener listener) {
        this.tapListener = listener;
    }

    public void updateState(EEPetManager.PetState state, boolean dark) {
        int dispLv = state != null ? state.effectiveDisplayLevel() : 1;
        updateState(state, dark, dispLv);
    }

    public void updateState(EEPetManager.PetState state, boolean dark, int displayLevel) {
        int bgLv = state != null ? state.effectiveBackdropLevel() : EEPetManager.defaultBackdropForLevel(displayLevel);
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
        updateStateForPreview(state, dark, displayLevel, stageBackdropLevel,
                resolvedHeadGear, resolvedBackGear, -1);
    }

    public void updateStateForPreview(EEPetManager.PetState state, boolean dark,
                                      int displayLevel, int stageBackdropLevel,
                                      int resolvedHeadGear, int resolvedBackGear,
                                      int overrideColorTheme) {
        if (state != null) {
            this.batteryPercent = state.batteryPercent;
            if (state.appearance != null) {
                this.colorTheme = state.appearance.colorTheme;
                this.bodyStyle = state.appearance.bodyStyle;
                this.eyeStyle = state.appearance.eyeStyle;
            }
        }
        if (overrideColorTheme >= 0) {
            this.colorTheme = Math.max(0, Math.min(THEMES.length - 1, overrideColorTheme));
        }
        this.level = Math.max(1, Math.min(EEPetManager.MAX_LEVEL, displayLevel));
        this.backdropLevel = Math.max(1, Math.min(EEPetManager.MAX_BACKDROP_ID, stageBackdropLevel));
        this.headGear = Math.max(1, Math.min(EEPetManager.HEAD_STYLE_NAMES.length - 1, resolvedHeadGear));
        this.backGear = Math.max(1, Math.min(EEPetManager.BACK_STYLE_NAMES.length - 1, resolvedBackGear));
        if (!customRoomDecorOverride) {
            this.roomDecorMask = FunArcadeManager.getEquippedDecorMask(getContext());
        }
        if (!customRoomThemeOverride) {
            this.roomThemeId = PetPowerupManager.getSelectedRoomTheme(getContext());
        }
        if (!customSkillOverride) {
            this.equippedSkillId = PetPowerupManager.getEquippedSkillId(getContext());
        }
        if (!customDecorOffsetsOverride) {
            setDecorOffsetsFromJson(PetPowerupManager.getDecorOffsetsJson(getContext()));
            this.customDecorOffsetsOverride = false;
        }
        this.darkMode = dark;
        if (!offscreenMode) {
            updateShaders(getWidth(), getHeight());
            invalidate();
        }
    }

    public void triggerCelebration() {
        triggerReaction(REACTION_CORRECT);
    }

    public void triggerReaction(int reactionType) {
        this.activeReaction = reactionType;
        this.tapBounce = 1.0f;
        this.reactionStartUptimeMs = SystemClock.uptimeMillis();
        if (!offscreenMode) {
            invalidate();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!offscreenMode) {
            syncIdleAnimation();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopIdleAnimation();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (!offscreenMode) {
            syncIdleAnimation();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (!offscreenMode) {
            syncIdleAnimation();
        }
    }

    private void syncIdleAnimation() {
        if (offscreenMode) return;
        boolean shouldAnimate = isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown();
        if (shouldAnimate) {
            if (idleAnim == null || !idleAnim.isRunning()) {
                startIdleAnimation();
            }
        } else {
            stopIdleAnimation();
        }
    }

    private void startIdleAnimation() {
        stopIdleAnimation();
        idleAnim = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2.0));
        idleAnim.setDuration(4200L);
        idleAnim.setRepeatCount(ValueAnimator.INFINITE);
        idleAnim.setInterpolator(new LinearInterpolator());
        idleAnim.addUpdateListener(a -> {
            phase = (Float) a.getAnimatedValue();
            if (tapBounce > 0f) {
                float durationMs = (activeReaction == REACTION_DIZZY || activeReaction == REACTION_EAT)
                        ? 1750f : 480f;
                long elapsed = Math.max(0L, SystemClock.uptimeMillis() - reactionStartUptimeMs);
                float remaining = 1f - (elapsed / durationMs);
                if (remaining > 0.005f) {
                    tapBounce = remaining;
                } else {
                    tapBounce = 0f;
                    activeReaction = REACTION_NORMAL;
                }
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
        float cy = widgetShowcaseMode ? h * 0.48f : (compactMode ? h * 0.53f : h * 0.56f);
        float unit = Math.min(w, h);
        float r = unit * 0.45f;
        int[] th = currentTheme();

        // Rounded clip path for panoramic stage card (exact 15dp/106dp inner radius match to widget_pet_frame)
        float cornerR = widgetShowcaseMode
                ? (w * 0.1415f)
                : Math.min(dpf(18f), unit * 0.18f);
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
            } else if (backdropLevel == 10 || backdropLevel == 20) {
                // Genesis Sanctuary (10) & Eternal Sovereign Domain (20) golden zenith + cosmic mist
                bgAccentPaint.setShader(new RadialGradient(
                        cx, h * 0.12f, w * 0.62f,
                        backdropLevel == 20
                                ? new int[]{0x6AFEF08A, 0x2CF59E0B, 0x00F59E0B}
                                : new int[]{0x58FEF08A, 0x24F59E0B, 0x00F59E0B},
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
                bgAccentPaint2.setShader(new RadialGradient(
                        cx, h * 0.86f, w * 0.48f,
                        backdropLevel == 20
                                ? new int[]{0x5838BDF8, 0x28A855F7, 0x00A855F7}
                                : new int[]{0x48A855F7, 0x2238BDF8, 0x0038BDF8},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            } else if (backdropLevel == 11) {
                // ❄️ Christmas Aurora Snow Night — emerald aurora + warm festive glow
                bgAccentPaint.setShader(new RadialGradient(
                        cx, h * 0.22f, w * 0.65f,
                        new int[]{0x5534D399, 0x2238BDF8, 0x0038BDF8},
                        new float[]{0f, 0.50f, 1f}, Shader.TileMode.CLAMP));
                bgAccentPaint2.setShader(new RadialGradient(
                        cx, h * 0.88f, w * 0.52f,
                        new int[]{0x48FDE047, 0x1CEF4444, 0x00EF4444},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            } else if (backdropLevel == 12) {
                // 🌌 Cyber Neon Rain — cyan & magenta neon mist
                bgAccentPaint.setShader(new RadialGradient(
                        w * 0.20f, h * 0.30f, w * 0.48f,
                        new int[]{0x58D946EF, 0x1E7C3AED, 0x007C3AED},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
                bgAccentPaint2.setShader(new RadialGradient(
                        w * 0.80f, h * 0.72f, w * 0.48f,
                        new int[]{0x5522D3EE, 0x1E0EA5E9, 0x000EA5E9},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            } else if (backdropLevel == 13) {
                // 🌋 Volcanic Magma Core — blazing magma floor + crimson zenith
                bgAccentPaint.setShader(new RadialGradient(
                        cx, h * 0.92f, w * 0.64f,
                        new int[]{0x88FB923C, 0x44EF4444, 0x00EF4444},
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
                bgAccentPaint2.setShader(new RadialGradient(
                        cx, h * 0.20f, w * 0.50f,
                        new int[]{0x40FACC15, 0x18DC2626, 0x00DC2626},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            } else if (backdropLevel == 14) {
                // 🌊 Abyssal Electric Ruins — bioluminescent cyan caustics + Atlantis core floor
                bgAccentPaint.setShader(new RadialGradient(
                        cx, h * 0.10f, w * 0.68f,
                        new int[]{0x582DD4BF, 0x240EA5E9, 0x000EA5E9},
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
                bgAccentPaint2.setShader(new RadialGradient(
                        cx, h * 0.88f, w * 0.54f,
                        new int[]{0x6638BDF8, 0x242DD4BF, 0x002DD4BF},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            } else if (backdropLevel == 15) {
                // 🏯 Thunder Shrine Torii — crimson moon halo + warm lantern floor mist
                bgAccentPaint.setShader(new RadialGradient(
                        cx, h * 0.24f, w * 0.58f,
                        new int[]{0x64FB7185, 0x28F59E0B, 0x00F59E0B},
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
                bgAccentPaint2.setShader(new RadialGradient(
                        cx, h * 0.90f, w * 0.56f,
                        new int[]{0x58FDE047, 0x24EF4444, 0x00EF4444},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            } else if (backdropLevel == 21) {
                // 🌃 2027 Obsidian-Gold Fireworks Skyline — warm gold zenith burst glow + crimson city haze
                bgAccentPaint.setShader(new RadialGradient(
                        cx, h * 0.22f, w * 0.62f,
                        new int[]{0x58FDE047, 0x24F59E0B, 0x00F59E0B},
                        new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
                bgAccentPaint2.setShader(new RadialGradient(
                        cx, h * 0.90f, w * 0.58f,
                        new int[]{0x58EF4444, 0x24B91C1C, 0x00B91C1C},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
            } else {
                // Clean soft central spotlight for all other backdrops (including Lv.11-14 backdrops 16..19)
                int spotColor = (backdropLevel == 5) ? 0xFF2DD4BF
                        : (backdropLevel == 7) ? 0xFFF472B6
                        : (backdropLevel == 8) ? 0xFF38BDF8
                        : (backdropLevel == 16) ? 0xFFFBBF24
                        : (backdropLevel == 17) ? 0xFF38BDF8
                        : (backdropLevel == 18) ? 0xFF60A5FA
                        : (backdropLevel == 19) ? 0xFFC084FC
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
        boolean forceDarkShell = usesDarkShell();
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

    private boolean usesDarkShell() {
        return darkMode || bodyStyle == 1 || colorTheme == 4 || colorTheme == 7
                || (!compactMode && backdropLevel >= 2);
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
        float cy = widgetShowcaseMode ? h * 0.48f : (compactMode ? h * 0.53f : h * 0.56f);
        float unit = Math.min(w, h);

        // 0. Full Panoramic Scenic Stage Backdrop + Secret Room Back Decor (stage mode only)
        if (!compactMode) {
            canvas.save();
            canvas.clipPath(stageClipPath);
            drawScenicBackdrop(canvas, w, h, cx, cy, th);
            if (roomThemeId > 0) {
                drawRoomThemeOverlay(canvas, w, h);
            }
            if (roomDecorMask != 0) {
                drawRoomDecorBack(canvas, w, h, cx, cy, unit, th);
            }
        }

        // Stroke widths scaled cleanly for both 235dp stage and 68dp floating companion
        float sBody = Math.max(dpf(1.4f), unit * 0.013f);
        bodyBorderPaint.setStrokeWidth(sBody);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.011f));
        haloPaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
        sparkPaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.011f));
        facePaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));

        // Idle gentle float + tap/reaction transform (all phase multipliers are exact integers for seamless looping)
        float bob = (float) Math.sin(phase) * (unit * 0.022f);
        float shakeX = 0f;
        if (activeReaction == REACTION_WRONG && tapBounce > 0.05f) {
            shakeX = (float) Math.sin(tapBounce * Math.PI * 5f) * (unit * 0.042f) * tapBounce;
        } else if (activeReaction == REACTION_DIZZY && tapBounce > 0.05f) {
            shakeX = (float) Math.sin(phase * 6f) * (unit * 0.055f) * tapBounce;
        }
        float dizzyRotDeg = (activeReaction == REACTION_DIZZY && tapBounce > 0.04f)
                ? (float) Math.sin(phase * 5f) * 14f * tapBounce : 0f;
        float bounceScaleX = 1f + (float) Math.sin(tapBounce * Math.PI * 2.5f)
                * (activeReaction == REACTION_COMBO ? 0.16f : (activeReaction == REACTION_EAT ? 0.14f : 0.12f)) * tapBounce;
        float bounceScaleY = 1f - (float) Math.sin(tapBounce * Math.PI * 2.5f)
                * (activeReaction == REACTION_COMBO ? 0.13f : (activeReaction == REACTION_EAT ? 0.12f : 0.10f)) * tapBounce;
        float bounceLift = (activeReaction == REACTION_WRONG || activeReaction == REACTION_DIZZY)
                ? -tapBounce * (unit * 0.016f)
                : -tapBounce * (unit * (activeReaction == REACTION_COMBO ? 0.095f
                        : (activeReaction == REACTION_CORRECT || activeReaction == REACTION_EAT ? 0.072f : 0.048f)));

        // 1. Soft Luminous Aura directly behind pet
        canvas.drawCircle(cx, cy + bob * 0.4f, unit * 0.42f, auraPaint);

        // 1b. Live Quiz Combo Overload Ring (glowing spinning electric arc when on 3+/5+/10+ streak!)
        if (comboAuraTier >= 1) {
            float ringR = unit * (compactMode ? 0.41f : 0.37f);
            int ringColor = comboAuraTier >= 3 ? 0xFFFACC15
                    : (comboAuraTier == 2 ? 0xFFFB923C : 0xFF38BDF8);
            float pulse = 0.65f + 0.35f * (float) Math.sin(phase * 3f);
            haloOval.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
            haloPaint.setColor(Color.argb((int) (170 * pulse),
                    Color.red(ringColor), Color.green(ringColor), Color.blue(ringColor)));
            haloPaint.setStrokeWidth(Math.max(dpf(1.6f), unit * (comboAuraTier >= 2 ? 0.024f : 0.017f)));
            float sweepStart = (float) Math.toDegrees(phase * 2f);
            canvas.drawArc(haloOval, sweepStart, 110f, false, haloPaint);
            canvas.drawArc(haloOval, sweepStart + 180f, 110f, false, haloPaint);
            if (comboAuraTier >= 2) {
                haloPaint.setColor(Color.argb((int) (200 * pulse), 255, 255, 255));
                haloPaint.setStrokeWidth(Math.max(dpf(1f), unit * 0.011f));
                canvas.drawArc(haloOval, -sweepStart, 65f, false, haloPaint);
                canvas.drawArc(haloOval, -sweepStart + 180f, 65f, false, haloPaint);
            }
            haloPaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
        }

        // 2. Soft grounded shadow on stage floor
        if (!compactMode) {
            float shadowW = unit * (widgetShowcaseMode ? 0.21f : 0.25f) * (1f - (bob / Math.max(1f, unit * 0.16f)));
            float shadowTop = widgetShowcaseMode ? (cy + unit * 0.24f) : (cy + unit * 0.295f);
            canvas.drawOval(cx - shadowW, shadowTop, cx + shadowW, shadowTop + unit * 0.045f, shadowPaint);
        }

        // 3. Pet Character Foreground Group
        canvas.save();
        canvas.translate(shakeX, bob + bounceLift);
        if (dizzyRotDeg != 0f) {
            canvas.rotate(dizzyRotDeg, cx, cy);
        }
        canvas.scale(bounceScaleX, bounceScaleY, cx, cy);

        float bw = widgetShowcaseMode ? unit * 0.31f : (compactMode ? unit * 0.40f : unit * 0.35f);
        float bh = widgetShowcaseMode ? unit * 0.37f : (compactMode ? unit * 0.47f : unit * 0.42f);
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

        // 3d. Back-anchored Headgear (Crown / Cyber Horns / Quantum Halo / Reindeer Antlers / Holo Sound Crown / Cyber Fox Ears / Sovereign Horn Bases)
        if (headGear == 3 || headGear == 5 || headGear == 6 || headGear == 8 || headGear == 9 || headGear == 11) {
            drawHeadGear(canvas, cx, top, left, right, bw, bh, capH, unit, th[0], th[2]);
        } else if (headGear == 14) {
            drawCyberHorns(canvas, left, top, right, bw, bh, 0xFF38BDF8, 0xFFFDE047);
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
            sparkPaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.011f));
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

        // 3g. Front-hugging Headgear (Headphones / V-Fin Crest / Santa Hat / Wizard Hat / Samurai Kasa / Lv.11-15 / 2027 Limited)
        if (headGear == 2 || headGear == 4 || headGear == 7 || headGear == 10 || headGear == 12
                || headGear == 13 || headGear == 14 || headGear == 15 || headGear == 16) {
            drawHeadGear(canvas, cx, top, left, right, bw, bh, capH, unit, th[0], th[2]);
        }

        canvas.restore();

        // 3h. Secret Room Foreground Side Decor (Oscilloscope Bench & Cyber Xmas Tree, stage mode)
        if (!compactMode && roomDecorMask != 0) {
            drawRoomDecorFront(canvas, w, h, unit);
        }

        // 4. Tap / Quiz / Eat / Dizzy Reaction Effects
        if (tapBounce > 0.04f) {
            float burst = 1f - tapBounce;
            if (activeReaction == REACTION_DIZZY) {
                // Orbiting golden dizzy stars above pet's head!
                float orbitRx = unit * 0.25f;
                float orbitRy = unit * 0.065f;
                float orbitCy = cy - unit * 0.30f;
                int starAlpha = (int) (245 * Math.min(1f, tapBounce * 1.5f));
                for (int i = 0; i < 4; i++) {
                    double ang = phase * 4.0 + i * (Math.PI * 0.5);
                    float sx = cx + (float) Math.cos(ang) * orbitRx;
                    float sy = orbitCy + (float) Math.sin(ang) * orbitRy;
                    float sr = unit * (i % 2 == 0 ? 0.032f : 0.024f);
                    orbPaint.setColor(i % 2 == 0
                            ? Color.argb(starAlpha, 250, 204, 21)
                            : Color.argb(starAlpha, 56, 189, 248));
                    drawFourPointStar(canvas, sx, sy, sr, orbPaint);
                }
            } else if (activeReaction == REACTION_EAT) {
                // Rising cheerful pink/gold energy hearts & sugar sparkles!
                int eatAlpha = (int) (245 * Math.min(1f, tapBounce * 1.4f));
                float[] offsetsX = {-0.26f, -0.11f, 0.13f, 0.27f, 0.0f};
                for (int i = 0; i < offsetsX.length; i++) {
                    float px = cx + unit * offsetsX[i] + (float) Math.sin(phase * 3f + i) * unit * 0.025f;
                    float py = cy - unit * (0.06f + 0.36f * burst + (i % 3) * 0.055f);
                    float rPt = unit * (i % 2 == 0 ? 0.030f : 0.022f);
                    orbPaint.setColor(i % 2 == 0
                            ? Color.argb(eatAlpha, 244, 114, 182)
                            : Color.argb(eatAlpha, 250, 204, 21));
                    if (i % 2 == 0) {
                        drawMiniHeart(canvas, px, py, rPt, orbPaint);
                    } else {
                        drawFourPointStar(canvas, px, py, rPt, orbPaint);
                    }
                }
            } else if (activeReaction == REACTION_NORMAL && equippedSkillId > 0) {
                drawEquippedSkillVfx(canvas, cx, cy, unit, burst, tapBounce, equippedSkillId);
            } else {
                if (activeReaction == REACTION_COMBO) {
                    float shockR = unit * (0.20f + 0.28f * burst);
                    haloPaint.setColor(Color.argb((int) (220 * tapBounce), 250, 204, 21));
                    haloPaint.setStrokeWidth(Math.max(dpf(2f), unit * 0.025f * tapBounce));
                    canvas.drawCircle(cx, cy, shockR, haloPaint);
                    haloPaint.setColor(Color.argb((int) (180 * tapBounce), 56, 189, 248));
                    haloPaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.015f * tapBounce));
                    canvas.drawCircle(cx, cy, shockR * 0.78f, haloPaint);
                    haloPaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
                }
                int burstColor1 = activeReaction == REACTION_COMBO ? 0xFFFACC15
                        : (activeReaction == REACTION_CORRECT ? 0xFF4ADE80
                        : (activeReaction == REACTION_WRONG ? 0xFF38BDF8 : th[2]));
                int burstColor2 = activeReaction == REACTION_COMBO ? 0xFF38BDF8
                        : (activeReaction == REACTION_CORRECT ? 0xFFFACC15 : th[0]);
                sparkPaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.011f));
                for (int i = 0; i < SPARK_ANGLES.length; i++) {
                    float a = SPARK_ANGLES[i];
                    float dist = unit * (0.24f + (activeReaction == REACTION_COMBO ? 0.24f : 0.19f) * burst);
                    float len = unit * (activeReaction == REACTION_COMBO ? 0.072f : 0.048f) * tapBounce;
                    float x1 = cx + (float) Math.cos(a) * dist;
                    float y1 = cy + (float) Math.sin(a) * dist;
                    float x0 = x1 - (float) Math.cos(a) * len;
                    float y0 = y1 - (float) Math.sin(a) * len;
                    sparkPaint.setColor(i % 2 == 0 ? burstColor1 : burstColor2);
                    sparkPaint.setAlpha((int) (255 * tapBounce));
                    canvas.drawLine(x0, y0, x1, y1, sparkPaint);
                }
                sparkPaint.setAlpha(255);
            }
        }

        // 6. Close panoramic stage clip & draw clean rounded border frame
        if (!compactMode) {
            canvas.restore();
            if (!widgetShowcaseMode) {
                canvas.drawPath(stageClipPath, stageBorderPaint);
            }
        }
    }

    // ==================== 15 SCENIC ANIMATED BACKDROPS (10 LEVEL + 5 BLIND-BOX) ====================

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
                drawBackdropGenesisSanctuary(c, w, h, cx);
                break;
            case 11:
                drawBackdropChristmasSnow(c, w, h, cx);
                break;
            case 12:
                drawBackdropCyberRain(c, w, h);
                break;
            case 13:
                drawBackdropVolcanicCore(c, w, h, cx);
                break;
            case 14:
                drawBackdropAbyssalRuins(c, w, h, cx);
                break;
            case 15:
                drawBackdropShrineTorii(c, w, h, cx);
                break;
            case 16:
                drawBackdropSupernova(c, w, h, cx);
                break;
            case 17:
                drawBackdropTimeRift(c, w, h, cx);
                break;
            case 18:
                drawBackdropThunderSpire(c, w, h, cx);
                break;
            case 19:
                drawBackdropSingularity(c, w, h, cx);
                break;
            case 20:
                drawBackdropEternalDomain(c, w, h, cx);
                break;
            case 21:
                drawBackdropNy27Skyline(c, w, h, cx);
                break;
            default:
                drawBackdropGenesisSanctuary(c, w, h, cx);
                break;
        }
    }

    // 21: 🌃 跨年極光煙火城 (2027 Obsidian-Gold Limited) — Dark obsidian skyline + golden-crimson fireworks
    private void drawBackdropNy27Skyline(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        c.drawRect(0f, 0f, w, h, bgAccentPaint2);
        drawTwinklingStars(c, w, h, 10, 0.52f, 0xFFFEF08A, 195);

        // 3 animated electronic gold-crimson fireworks (exact integer phase cycle -> seamless 12-frame loop)
        float normPhase = (float) ((phase / (Math.PI * 2.0)) % 1.0);
        float[][] bursts = {
                {0.22f, 0.24f, 0.00f, 0.16f},
                {0.78f, 0.22f, 0.33f, 0.17f},
                {0.50f, 0.16f, 0.66f, 0.14f}
        };
        for (int b = 0; b < bursts.length; b++) {
            float t = (normPhase + bursts[b][2]) % 1.0f;
            float fx = w * bursts[b][0];
            float fy = h * bursts[b][1];
            float maxR = Math.min(w, h) * bursts[b][3];
            float expand = (float) Math.sin(t * Math.PI);
            if (expand <= 0.05f) continue;
            int alpha = (int) (220f * expand);
            float rCur = maxR * (0.28f + 0.72f * t);
            bgStrokePaint.setStrokeWidth(dpf(1.35f));
            for (int k = 0; k < 10; k++) {
                double ang = k * (Math.PI * 2.0 / 10.0) + b * 0.35;
                float x0 = fx + (float) Math.cos(ang) * (rCur * 0.38f);
                float y0 = fy + (float) Math.sin(ang) * (rCur * 0.38f);
                float x1 = fx + (float) Math.cos(ang) * rCur;
                float y1 = fy + (float) Math.sin(ang) * rCur;
                bgStrokePaint.setColor((k + b) % 2 == 0
                        ? Color.argb(alpha, 253, 224, 71)
                        : Color.argb(alpha, 251, 113, 133));
                c.drawLine(x0, y0, x1, y1, bgStrokePaint);
                bgDetailPaint.setColor(Color.argb(alpha, 254, 249, 195));
                c.drawCircle(x1, y1, dpf(1.3f), bgDetailPaint);
            }
            bgDetailPaint.setColor(Color.argb((int) (130f * expand), 251, 191, 36));
            c.drawCircle(fx, fy, rCur * 0.22f, bgDetailPaint);
        }

        // Matte obsidian skyline silhouette with crisp gold/crimson roof lines & warm windows
        for (int i = 0; i < SKYLINE.length; i++) {
            float bx = SKYLINE[i][0] * w;
            float bw = SKYLINE[i][1] * w;
            float bh = SKYLINE[i][2] * h;
            float top = h - bh;
            bgDetailPaint.setColor(i % 2 == 0 ? 0xFF0A0A10 : 0xFF14101A);
            c.drawRect(bx, top, bx + bw, h, bgDetailPaint);

            bgDetailPaint.setColor(i % 2 == 0 ? Color.argb(175, 250, 204, 21) : Color.argb(150, 239, 68, 68));
            c.drawRect(bx, top, bx + bw, top + dpf(1.6f), bgDetailPaint);

            float winW = dpf(3.0f);
            float winH = dpf(2.0f);
            float colStep = Math.max(dpf(7f), bw * 0.30f);
            float rowStep = dpf(9f);
            int idx = 0;
            for (float wy = top + dpf(7f); wy < h - dpf(8f); wy += rowStep) {
                for (float wx = bx + dpf(4f); wx < bx + bw - dpf(5f); wx += colStep) {
                    if ((i + idx) % 3 != 0) {
                        int winA = 140 + (int) (60 * Math.sin(phase * 2f + i * 1.1f + idx));
                        bgDetailPaint.setColor(idx % 3 == 0
                                ? Color.argb(winA, 251, 113, 133)
                                : Color.argb(winA, 253, 224, 71));
                        c.drawRect(wx, wy, wx + winW, wy + winH, bgDetailPaint);
                    }
                    idx++;
                }
            }
        }
    }

    // Lv.11 🌟 超新星耀殿 — Radiant golden-magenta supernova burst rays + starfield
    private void drawBackdropSupernova(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        drawTwinklingStars(c, w, h, STARS.length, 0.85f, 0xFFFDE68A, 190);
        float sy = h * 0.42f;
        float pulse = 0.92f + 0.08f * (float) Math.sin(phase * 2f);
        bgDetailPaint.setColor(Color.argb(46, 251, 191, 36));
        c.drawCircle(cx, sy, Math.min(w, h) * 0.40f * pulse, bgDetailPaint);
        bgDetailPaint.setColor(Color.argb(36, 244, 114, 182));
        c.drawCircle(cx, sy, Math.min(w, h) * 0.56f * pulse, bgDetailPaint);
        bgStrokePaint.setStrokeWidth(dpf(1.6f));
        for (int i = 0; i < 12; i++) {
            double ang = (i * Math.PI / 6.0) + phase / 6.0;
            float r1 = Math.min(w, h) * 0.14f;
            float r2 = Math.min(w, h) * ((i % 2 == 0) ? 0.62f : 0.46f);
            bgStrokePaint.setColor(Color.argb(i % 2 == 0 ? 74 : 46, 254, 240, 138));
            c.drawLine(cx + (float) Math.cos(ang) * r1, sy + (float) Math.sin(ang) * r1,
                    cx + (float) Math.cos(ang) * r2, sy + (float) Math.sin(ang) * r2, bgStrokePaint);
        }
    }

    // Lv.12 🌀 時空裂隙門 — Concentric glowing cyan-violet chrono rings & floating clock ticks
    private void drawBackdropTimeRift(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        drawTwinklingStars(c, w, h, STARS.length, 0.85f, 0xFF7DD3FC, 165);
        float sy = h * 0.48f;
        float baseR = Math.min(w, h) * 0.34f;
        for (int i = 0; i < 3; i++) {
            float r = baseR * (0.72f + i * 0.34f);
            bgStrokePaint.setStrokeWidth(dpf(i == 1 ? 2.2f : 1.3f));
            bgStrokePaint.setColor(i == 1 ? Color.argb(95, 56, 189, 248) : Color.argb(60, 167, 139, 250));
            c.drawCircle(cx, sy, r, bgStrokePaint);
        }
        // Rotating clock tick markers around middle ring (12-fold symmetry -> phase/6 loops seamlessly)
        bgStrokePaint.setStrokeWidth(dpf(2.0f));
        bgStrokePaint.setColor(Color.argb(120, 125, 211, 252));
        for (int i = 0; i < 12; i++) {
            double ang = (i * Math.PI / 6.0) + phase / 6.0;
            float rIn = baseR * 0.96f;
            float rOut = baseR * 1.12f;
            c.drawLine(cx + (float) Math.cos(ang) * rIn, sy + (float) Math.sin(ang) * rIn,
                    cx + (float) Math.cos(ang) * rOut, sy + (float) Math.sin(ang) * rOut, bgStrokePaint);
        }
    }

    // Lv.13 ⚡ 蒼穹雷霆塔 — Twin sky-citadel spires & periodic silver-blue lightning arcs
    private void drawBackdropThunderSpire(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        drawTwinklingStars(c, w, h, STARS.length, 0.80f, 0xFFBAE6FD, 170);
        // Silhouetted twin thunder pylons flanking left and right
        bgDetailPaint.setColor(0x990B132B);
        c.drawRect(w * 0.08f, h * 0.28f, w * 0.16f, h, bgDetailPaint);
        c.drawRect(w * 0.84f, h * 0.28f, w * 0.92f, h, bgDetailPaint);
        bgDetailPaint.setColor(Color.argb(150, 96, 165, 250));
        c.drawCircle(w * 0.12f, h * 0.26f, dpf(7f), bgDetailPaint);
        c.drawCircle(w * 0.88f, h * 0.26f, dpf(7f), bgDetailPaint);

        // Glowing electric arc bridging the two spires above the pet
        float flick = 0.55f + 0.45f * (float) Math.sin(phase * 5f);
        bgStrokePaint.setColor(Color.argb((int) (135 * flick), 125, 211, 252));
        bgStrokePaint.setStrokeWidth(dpf(2.2f));
        float yArc = h * 0.24f;
        float midJitter = (float) Math.sin(phase * 7f) * dpf(8f);
        c.drawLine(w * 0.12f, yArc, w * 0.34f, yArc - dpf(10f) + midJitter, bgStrokePaint);
        c.drawLine(w * 0.34f, yArc - dpf(10f) + midJitter, cx, yArc + dpf(6f) - midJitter, bgStrokePaint);
        c.drawLine(cx, yArc + dpf(6f) - midJitter, w * 0.68f, yArc - dpf(8f) + midJitter, bgStrokePaint);
        c.drawLine(w * 0.68f, yArc - dpf(8f) + midJitter, w * 0.88f, yArc, bgStrokePaint);
    }

    // Lv.14 🌌 黑洞奇點海 — Deep-space singularity core with tilted luminous accretion disk
    private void drawBackdropSingularity(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        drawTwinklingStars(c, w, h, STARS.length, 0.88f, 0xFFE9D5FF, 200);
        float sy = h * 0.46f;
        float rx = Math.min(w, h) * 0.46f;
        float ry = Math.min(w, h) * 0.14f;
        c.save();
        c.rotate(-14f, cx, sy);
        haloOval.set(cx - rx, sy - ry, cx + rx, sy + ry);
        bgStrokePaint.setColor(Color.argb(120, 192, 132, 252));
        bgStrokePaint.setStrokeWidth(dpf(5f));
        c.drawOval(haloOval, bgStrokePaint);
        haloOval.set(cx - rx * 0.82f, sy - ry * 0.72f, cx + rx * 0.82f, sy + ry * 0.72f);
        bgStrokePaint.setColor(Color.argb(165, 251, 146, 60));
        bgStrokePaint.setStrokeWidth(dpf(2.6f));
        c.drawOval(haloOval, bgStrokePaint);
        c.restore();
        // Dark event horizon halo behind pet
        bgDetailPaint.setColor(Color.argb(120, 4, 3, 15));
        c.drawCircle(cx, sy, Math.min(w, h) * 0.22f, bgDetailPaint);
        bgStrokePaint.setColor(Color.argb(115, 253, 224, 71));
        bgStrokePaint.setStrokeWidth(dpf(1.8f));
        c.drawCircle(cx, sy, Math.min(w, h) * 0.23f, bgStrokePaint);
    }

    // Lv.15 👑 永恆神域天穹 — Grand celestial temple pillars, golden divine halo & stardust
    private void drawBackdropEternalDomain(Canvas c, int w, int h, float cx) {
        drawBackdropGenesisSanctuary(c, w, h, cx);
        float sy = h * 0.44f;
        float outerR = Math.min(w, h) * 0.44f;
        bgStrokePaint.setColor(Color.argb(125, 253, 224, 71));
        bgStrokePaint.setStrokeWidth(dpf(2.0f));
        c.drawCircle(cx, sy, outerR, bgStrokePaint);
        // 12 celestial star nodes (4-fold symmetry via i % 3 == 0 -> phase/4 loops seamlessly)
        bgDetailPaint.setColor(Color.argb(200, 254, 240, 138));
        for (int i = 0; i < 12; i++) {
            double ang = (i * Math.PI / 6.0) + phase / 4.0;
            float nx = cx + (float) Math.cos(ang) * outerR;
            float ny = sy + (float) Math.sin(ang) * outerR;
            c.drawCircle(nx, ny, dpf(i % 3 == 0 ? 3.6f : 2.1f), bgDetailPaint);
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
        float rayPulse = 0.85f + 0.15f * (float) Math.sin(phase * 2f);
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

    // 11: ❄️ 極光聖誕雪夜 (Christmas Limited) — Aurora ribbons, animated snow, glowing mini holiday trees
    private void drawBackdropChristmasSnow(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        c.drawRect(0f, 0f, w, h, bgAccentPaint2);
        drawTwinklingStars(c, w, h, 10, 0.48f);

        // Soft emerald & icy cyan northern aurora ribbons
        drawAuroraRibbon(c, w, h, h * 0.23f, dpf(24f), 0.3f, 0x4534D399);
        drawAuroraRibbon(c, w, h, h * 0.31f, dpf(18f), 2.1f, 0x3A38BDF8);

        // Soft snow hills on bottom
        bgDetailPaint.setColor(0xD8E2E8F0);
        c.drawOval(-w * 0.18f, h * 0.80f, w * 0.62f, h * 1.18f, bgDetailPaint);
        bgDetailPaint.setColor(0xE8F8FAFC);
        c.drawOval(w * 0.42f, h * 0.82f, w * 1.18f, h * 1.20f, bgDetailPaint);

        // Glowing miniature Christmas trees framing left & right edges
        drawMiniChristmasTree(c, w * 0.14f, h * 0.84f, dpf(24f), dpf(54f));
        drawMiniChristmasTree(c, w * 0.86f, h * 0.85f, dpf(22f), dpf(50f));

        // Gently drifting snowflakes across stage
        for (int i = 0; i < 16; i++) {
            float t = ((phase / (float) (Math.PI * 2.0)) * (1 + (i % 2)) + i * 0.067f) % 1f;
            float baseX = ((i * 73) % 94 + 3) / 100f;
            float sway = (float) Math.sin(phase * 2f + i) * dpf(8f);
            float sx = w * baseX + sway;
            float sy = h * t;
            int alpha = (int) (Math.sin(t * Math.PI) * 225f);
            bgDetailPaint.setColor(Color.argb(alpha, 255, 255, 255));
            c.drawCircle(sx, sy, dpf(1.4f + (i % 3) * 0.8f), bgDetailPaint);
        }
    }

    private void drawMiniChristmasTree(Canvas c, float baseX, float baseY, float halfW, float treeH) {
        // Tree trunk
        bgDetailPaint.setColor(0xFF78350F);
        c.drawRect(baseX - halfW * 0.16f, baseY - treeH * 0.12f, baseX + halfW * 0.16f, baseY + dpf(4f), bgDetailPaint);

        // 3 Layered pine tiers
        bgDetailPaint.setColor(0xFF0F5132);
        for (int tier = 0; tier < 3; tier++) {
            float tyTop = baseY - treeH * (0.48f + tier * 0.24f);
            float tyBot = baseY - treeH * (0.10f + tier * 0.22f);
            float tw = halfW * (1.0f - tier * 0.22f);
            scenePath.reset();
            scenePath.moveTo(baseX, tyTop);
            scenePath.lineTo(baseX + tw, tyBot);
            scenePath.lineTo(baseX - tw, tyBot);
            scenePath.close();
            c.drawPath(scenePath, bgDetailPaint);
        }

        // Twinkling festive ornaments & star topper
        int[] bulbs = {0xFFFDE047, 0xFFEF4444, 0xFF38BDF8, 0xFFF472B6};
        for (int i = 0; i < 4; i++) {
            float pulse = 0.55f + 0.45f * (float) Math.sin(phase * 3f + i * 1.4f);
            int col = bulbs[i];
            bgDetailPaint.setColor(Color.argb((int) (255 * pulse), Color.red(col), Color.green(col), Color.blue(col)));
            float ox = baseX + ((i % 2 == 0) ? -1f : 1f) * halfW * (0.35f - i * 0.05f);
            float oy = baseY - treeH * (0.24f + i * 0.16f);
            c.drawCircle(ox, oy, dpf(2.2f), bgDetailPaint);
        }
        // Star on top
        bgDetailPaint.setColor(0xFFFDE047);
        c.drawCircle(baseX, baseY - treeH * 0.98f, dpf(3.2f), bgDetailPaint);
    }

    // 12: 🌌 賽博雨夜霓虹 (Blind-Box SR) — Neon Tokyo skyline + slanted holographic digital rain
    private void drawBackdropCyberRain(Canvas c, int w, int h) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        c.drawRect(0f, 0f, w, h, bgAccentPaint2);

        // Distant neon cityscape framing sides
        for (int i = 0; i < SKYLINE.length; i++) {
            float bx = SKYLINE[i][0] * w;
            float bw = SKYLINE[i][1] * w;
            float bh = SKYLINE[i][2] * h * 1.15f;
            bgDetailPaint.setColor(0xD80A1024);
            c.drawRect(bx, h - bh, bx + bw, h, bgDetailPaint);
            // Glowing neon rooftop trim
            int neonCol = (i % 2 == 0) ? 0xFF22D3EE : 0xFFE879F9;
            bgStrokePaint.setColor(Color.argb(175, Color.red(neonCol), Color.green(neonCol), Color.blue(neonCol)));
            bgStrokePaint.setStrokeWidth(dpf(1.5f));
            c.drawLine(bx, h - bh, bx + bw, h - bh, bgStrokePaint);
        }

        // Animated slanted cyber rain streaks
        bgStrokePaint.setStrokeWidth(dpf(1.2f));
        for (int i = 0; i < 18; i++) {
            float t = ((phase / (float) (Math.PI * 2.0)) * 2f + i * 0.137f) % 1f;
            float rx = w * (((i * 61) % 96 + 2) / 100f);
            float ry = h * t;
            int col = (i % 3 == 0) ? 0xFFE879F9 : 0xFF22D3EE;
            bgStrokePaint.setColor(Color.argb(120, Color.red(col), Color.green(col), Color.blue(col)));
            c.drawLine(rx, ry, rx - dpf(4f), ry + dpf(14f), bgStrokePaint);
        }
    }

    // 13: 🌋 雷霆熔岩殿堂 (Blind-Box SSR) — Molten floor glow, dark basalt spires, rising embers
    private void drawBackdropVolcanicCore(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        c.drawRect(0f, 0f, w, h, bgAccentPaint2);

        // Jagged obsidian spires framing left & right
        bgDetailPaint.setColor(0xDD1A0A0E);
        scenePath.reset();
        scenePath.moveTo(0f, h);
        scenePath.lineTo(0f, h * 0.42f);
        scenePath.lineTo(w * 0.14f, h * 0.62f);
        scenePath.lineTo(w * 0.24f, h * 0.48f);
        scenePath.lineTo(w * 0.34f, h);
        scenePath.close();
        c.drawPath(scenePath, bgDetailPaint);

        scenePath.reset();
        scenePath.moveTo(w, h);
        scenePath.lineTo(w, h * 0.40f);
        scenePath.lineTo(w * 0.85f, h * 0.58f);
        scenePath.lineTo(w * 0.74f, h * 0.46f);
        scenePath.lineTo(w * 0.65f, h);
        scenePath.close();
        c.drawPath(scenePath, bgDetailPaint);

        // Glowing magma fissure arc beneath pet
        bgStrokePaint.setColor(0xCCFB923C);
        bgStrokePaint.setStrokeWidth(dpf(2.0f));
        haloOval.set(cx - w * 0.32f, h * 0.82f, cx + w * 0.32f, h * 0.94f);
        c.drawOval(haloOval, bgStrokePaint);

        // Rising incandescent magma embers
        for (int i = 0; i < 14; i++) {
            float t = ((phase / (float) (Math.PI * 2.0)) * 1f + i * 0.083f) % 1f;
            float ex = w * (((i * 47) % 90 + 5) / 100f) + (float) Math.sin(phase * 2f + i) * dpf(6f);
            float ey = h * (0.95f - t * 0.88f);
            int alpha = (int) (Math.sin(t * Math.PI) * 235f);
            bgDetailPaint.setColor(Color.argb(alpha, 253, i % 2 == 0 ? 186 : 115, 45));
            c.drawCircle(ex, ey, dpf(1.4f + (i % 3) * 0.7f), bgDetailPaint);
        }
    }

    // 14: 🌊 深海電磁遺跡 (Blind-Box SR) — Underwater caustics, glowing Atlantis pillars, rising bubbles
    private void drawBackdropAbyssalRuins(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        c.drawRect(0f, 0f, w, h, bgAccentPaint2);

        // 3 diagonal bioluminescent water caustic sunbeams
        float rayPulse = 0.80f + 0.20f * (float) Math.sin(phase * 2f);
        bgDetailPaint.setColor(Color.argb((int) (28 * rayPulse), 103, 232, 249));
        for (int i = -1; i <= 1; i++) {
            float topX = cx + i * w * 0.22f + (float) Math.sin(phase + i) * dpf(6f);
            float botX = topX + w * 0.14f;
            scenePath.reset();
            scenePath.moveTo(topX - dpf(10f), 0f);
            scenePath.lineTo(topX + dpf(12f), 0f);
            scenePath.lineTo(botX + dpf(24f), h);
            scenePath.lineTo(botX - dpf(20f), h);
            scenePath.close();
            c.drawPath(scenePath, bgDetailPaint);
        }

        // Sunken Atlantis stone pillars with glowing cyan runic circuits framing left & right
        float pilW = Math.max(dpf(14f), w * 0.10f);
        bgDetailPaint.setColor(0xCC062238);
        c.drawRect(w * 0.05f, h * 0.36f, w * 0.05f + pilW, h, bgDetailPaint);
        c.drawRect(w * 0.95f - pilW, h * 0.42f, w * 0.95f, h, bgDetailPaint);
        // Pillar cap stones
        c.drawRect(w * 0.03f, h * 0.34f, w * 0.07f + pilW, h * 0.40f, bgDetailPaint);
        c.drawRect(w * 0.93f - pilW, h * 0.40f, w * 0.97f, h * 0.46f, bgDetailPaint);

        // Glowing electric runic veins down pillars
        int runeAlpha = 135 + (int) (75 * Math.sin(phase * 2f));
        bgStrokePaint.setColor(Color.argb(runeAlpha, 45, 212, 191));
        bgStrokePaint.setStrokeWidth(dpf(1.5f));
        c.drawLine(w * 0.05f + pilW * 0.5f, h * 0.43f, w * 0.05f + pilW * 0.5f, h * 0.92f, bgStrokePaint);
        c.drawLine(w * 0.95f - pilW * 0.5f, h * 0.49f, w * 0.95f - pilW * 0.5f, h * 0.92f, bgStrokePaint);

        // Glowing underwater electromagnetic ruin dais
        bgStrokePaint.setColor(Color.argb(135, 56, 189, 248));
        bgStrokePaint.setStrokeWidth(dpf(1.6f));
        haloOval.set(cx - w * 0.30f, h * 0.81f, cx + w * 0.30f, h * 0.92f);
        c.drawOval(haloOval, bgStrokePaint);

        // Rising translucent sea bubbles & glowing plankton
        for (int i = 0; i < 14; i++) {
            float t = ((phase / (float) (Math.PI * 2.0)) * (1 + (i % 2)) + i * 0.077f) % 1f;
            float bx = w * (((i * 53) % 90 + 5) / 100f) + (float) Math.sin(phase * 2f + i) * dpf(6f);
            float by = h * (0.96f - t * 0.92f);
            int alpha = (int) (Math.sin(t * Math.PI) * 195f);
            float br = dpf(1.4f + (i % 3) * 0.9f);
            if (i % 2 == 0) {
                bgStrokePaint.setColor(Color.argb(alpha, 165, 243, 252));
                bgStrokePaint.setStrokeWidth(dpf(1.0f));
                c.drawCircle(bx, by, br, bgStrokePaint);
            } else {
                bgDetailPaint.setColor(Color.argb(alpha, 45, 212, 191));
                c.drawCircle(bx, by, br * 0.72f, bgDetailPaint);
            }
        }
    }

    // 15: 🏯 雷鳴神社鳥居 (Blind-Box SSR) — Mystic Torii shrine archway, hanging lanterns & spirit fireflies
    private void drawBackdropShrineTorii(Canvas c, int w, int h, float cx) {
        c.drawRect(0f, 0f, w, h, bgAccentPaint);
        c.drawRect(0f, 0f, w, h, bgAccentPaint2);
        drawTwinklingStars(c, w, h, 9, 0.45f);

        // Luminous crimson-gold full moon behind upper archway
        bgDetailPaint.setColor(Color.argb(42, 251, 113, 133));
        c.drawCircle(cx, h * 0.30f, Math.min(w, h) * 0.28f, bgDetailPaint);

        // Iconic Vermilion Torii Gate framing left & right edges (center remains cleanly open!)
        float pillarL = w * 0.14f;
        float pillarR = w * 0.86f;
        float pillarW = Math.max(dpf(6.5f), w * 0.048f);
        float topBeamY = h * 0.14f;
        float subBeamY = h * 0.24f;

        // Vertical shrine pillars
        bgDetailPaint.setColor(0xE8B91C1C);
        c.drawRect(pillarL - pillarW * 0.5f, topBeamY, pillarL + pillarW * 0.5f, h, bgDetailPaint);
        c.drawRect(pillarR - pillarW * 0.5f, topBeamY, pillarR + pillarW * 0.5f, h, bgDetailPaint);
        // Dark pedestal bases
        bgDetailPaint.setColor(0xEE111827);
        c.drawRect(pillarL - pillarW * 0.72f, h * 0.88f, pillarL + pillarW * 0.72f, h, bgDetailPaint);
        c.drawRect(pillarR - pillarW * 0.72f, h * 0.88f, pillarR + pillarW * 0.72f, h, bgDetailPaint);

        // Secondary horizontal Nuki beam
        bgDetailPaint.setColor(0xE8DC2626);
        c.drawRect(w * 0.05f, subBeamY - dpf(3.2f), w * 0.95f, subBeamY + dpf(3.2f), bgDetailPaint);

        // Sweeping curved upper Kasagi lintel beam
        scenePath.reset();
        scenePath.moveTo(w * 0.02f, topBeamY - dpf(5f));
        scenePath.quadTo(cx, topBeamY + dpf(3f), w * 0.98f, topBeamY - dpf(5f));
        scenePath.lineTo(w * 0.95f, topBeamY + dpf(6f));
        scenePath.quadTo(cx, topBeamY + dpf(11f), w * 0.05f, topBeamY + dpf(6f));
        scenePath.close();
        bgDetailPaint.setColor(0xF0DC2626);
        c.drawPath(scenePath, bgDetailPaint);

        // Dark charcoal cap along top ridge of Torii
        bgStrokePaint.setColor(0xF20F172A);
        bgStrokePaint.setStrokeWidth(dpf(3.0f));
        scenePath.reset();
        scenePath.moveTo(w * 0.01f, topBeamY - dpf(5.5f));
        scenePath.quadTo(cx, topBeamY + dpf(2.5f), w * 0.99f, topBeamY - dpf(5.5f));
        c.drawPath(scenePath, bgStrokePaint);

        // Central shrine plaque with golden rim
        bgDetailPaint.setColor(0xF00F172A);
        c.drawRect(cx - dpf(7f), topBeamY + dpf(4f), cx + dpf(7f), subBeamY + dpf(1f), bgDetailPaint);
        bgStrokePaint.setColor(0xCCFACC15);
        bgStrokePaint.setStrokeWidth(dpf(1.1f));
        c.drawRect(cx - dpf(7f), topBeamY + dpf(4f), cx + dpf(7f), subBeamY + dpf(1f), bgStrokePaint);

        // Twin warm glowing paper lanterns hanging beside pillars
        float lanGlow = 0.78f + 0.22f * (float) Math.sin(phase * 2f);
        for (int side = 0; side < 2; side++) {
            float lx = (side == 0) ? (pillarL + pillarW * 1.15f) : (pillarR - pillarW * 1.15f);
            float ly = subBeamY + dpf(14f);
            bgDetailPaint.setColor(Color.argb((int) (80 * lanGlow), 253, 224, 71));
            c.drawCircle(lx, ly, dpf(11f), bgDetailPaint);
            bgDetailPaint.setColor(Color.argb(230, 254, 240, 138));
            c.drawOval(lx - dpf(4.2f), ly - dpf(5.8f), lx + dpf(4.2f), ly + dpf(5.8f), bgDetailPaint);
        }

        // Drifting golden-crimson spirit fireflies
        for (int i = 0; i < 10; i++) {
            float t = ((phase / (float) (Math.PI * 2.0)) + i * 0.107f) % 1f;
            float fx = w * (((i * 67) % 86 + 7) / 100f) + (float) Math.sin(phase * 2f + i) * dpf(7f);
            float fy = h * (0.90f - t * 0.72f);
            int alpha = (int) (Math.sin(t * Math.PI) * 215f);
            bgDetailPaint.setColor(i % 2 == 0
                    ? Color.argb(alpha, 253, 224, 71)
                    : Color.argb(alpha, 251, 113, 133));
            c.drawCircle(fx, fy, dpf(1.5f + (i % 2) * 0.8f), bgDetailPaint);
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
        drawTwinklingStars(c, w, h, count, maxYFrac, 0xFFF1F5F9, 215);
    }

    private void drawTwinklingStars(Canvas c, int w, int h, int count, float maxYFrac, int tintRgb, int maxAlpha) {
        int n = Math.max(0, Math.min(count, STARS.length));
        int r = Color.red(tintRgb);
        int g = Color.green(tintRgb);
        int b = Color.blue(tintRgb);
        for (int i = 0; i < n; i++) {
            float sy = STARS[i][1] * h;
            if (sy > h * maxYFrac) continue;
            float sx = STARS[i][0] * w;
            float twinkle = 0.45f + 0.55f * (float) Math.sin(phase * 2f + STARS[i][3]);
            bgDetailPaint.setColor(Color.argb((int) (twinkle * maxAlpha), r, g, b));
            c.drawCircle(sx, sy, dpf(1.25f) * STARS[i][2], bgDetailPaint);
        }
    }

    // ==================== 11 BADASS BACK GEARS (CLEANLY BEHIND PET) ====================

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
            case 7: // 🎄 聖誕星願光環 (Christmas Limited)
                drawChristmasStarRing(c, cx, cy, bw, bh, unit);
                break;
            case 8: // 🦋 量子電漿蝶翼 (Blind-Box SSR)
                drawPlasmaButterflyWings(c, left, right, cy, bw, bh, primary, accent);
                break;
            case 9: // ⚔️ 雷神六劍陣 (Blind-Box SSR)
                drawSixThunderSwords(c, cx, cy, bw, bh, unit, primary, accent);
                break;
            case 10: // 🐉 蒼藍雷龍尾 (Blind-Box SSR)
                drawBlueDragonTail(c, cx, cy, right, bottom, bw, bh, unit, primary, accent);
                break;
            case 11: // ☄️ 軌道行星環 (Blind-Box SR)
                drawOrbitalPlanetRing(c, cx, cy, bw, bh, unit, primary, accent);
                break;
            case 12: // 🪽 熾天使六光翼 (Blind-Box SSR)
                drawSeraphimSixWings(c, left, right, cy, bw, bh, unit);
                break;
            case 13: // 🌀 時空光環陣 (Lv.12)
                drawChronoRings(c, cx, cy, bw, bh, unit, primary, accent);
                break;
            case 14: // 🌌 星環神翼矩陣 (Lv.14)
                drawAstralWingMatrix(c, left, right, cx, cy, bw, bh, unit, primary, accent);
                break;
            case 15: // ✨ 創世十二光輪 (Lv.15)
                drawGenesisTwelveWheel(c, cx, cy, bw, bh, unit);
                break;
            case 16: // 💥 曜金星火光輪 (2027 Limited)
                drawNy27StarfireWheel(c, cx, cy, bw, bh, unit);
                break;
            case 17: // 🐉 世界王霸主聖輪 (World Boss Exclusive — App claim only!)
                drawWorldBossSovereignHalo(c, cx, cy, bw, bh, unit);
                break;
            default:
                break;
        }
    }

    // 17: 🐉 世界王霸主聖輪 (World Boss Exclusive) — Twin obsidian-crimson dragon-scale rings + orbiting sovereign fangs
    private void drawWorldBossSovereignHalo(Canvas c, float cx, float cy, float bw, float bh, float unit) {
        float rOuter = Math.max(bw, bh) * 0.78f;
        float rInner = Math.max(bw, bh) * 0.59f;
        float pulse = 0.72f + 0.28f * (float) Math.sin(phase * 2f);

        // Deep crimson outer aura glow
        wingStrokePaint.setColor(Color.argb((int) (85 * pulse), 220, 38, 38));
        wingStrokePaint.setStrokeWidth(Math.max(dpf(8f), unit * 0.055f));
        c.drawCircle(cx, cy, rOuter, wingStrokePaint);

        // Obsidian forged ring + molten gold rim
        wingStrokePaint.setColor(0xEE111116);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(5f), unit * 0.036f));
        c.drawCircle(cx, cy, rOuter, wingStrokePaint);
        wingStrokePaint.setColor(0xFFFACC15);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.8f), unit * 0.014f));
        c.drawCircle(cx, cy, rOuter, wingStrokePaint);

        // Inner scarlet dragon rune ring
        wingStrokePaint.setColor(Color.argb((int) (220 * pulse), 239, 68, 68));
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.6f), unit * 0.013f));
        c.drawCircle(cx, cy, rInner, wingStrokePaint);

        // 8 outward sovereign dragon-blade spikes rotating seamlessly
        for (int i = 0; i < 8; i++) {
            double ang = (i * Math.PI / 4.0) + phase / 4.0;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            float perpX = -sin;
            float perpY = cos;
            float baseR = rOuter * 0.92f;
            float tipR = rOuter * (i % 2 == 0 ? 1.24f : 1.12f);
            float hw = unit * (i % 2 == 0 ? 0.026f : 0.018f);
            detailPath.reset();
            detailPath.moveTo(cx + cos * tipR, cy + sin * tipR);
            detailPath.lineTo(cx + cos * baseR + perpX * hw, cy + sin * baseR + perpY * hw);
            detailPath.lineTo(cx + cos * baseR - perpX * hw, cy + sin * baseR - perpY * hw);
            detailPath.close();
            armorPaint.setColor(i % 2 == 0 ? 0xFFDC2626 : 0xFFFACC15);
            c.drawPath(detailPath, armorPaint);
            orbPaint.setColor(0xFFFEF08A);
            c.drawCircle(cx + cos * rOuter, cy + sin * rOuter, Math.max(dpf(2.0f), unit * 0.015f), orbPaint);
        }
    }

    // 16: 💥 曜金星火光輪 (2027 Obsidian-Gold Limited) — Dual counter-rotating obsidian-gold gear rings + starfire rays
    private void drawNy27StarfireWheel(Canvas c, float cx, float cy, float bw, float bh, float unit) {
        float rOuter = Math.max(bw, bh) * 0.80f;
        float rInner = Math.max(bw, bh) * 0.60f;
        float pulse = 0.70f + 0.30f * (float) Math.sin(phase * 2f);

        // Outer obsidian-gold precision gear ring
        wingStrokePaint.setColor(0xE018181B);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(5.2f), unit * 0.042f));
        c.drawCircle(cx, cy, rOuter, wingStrokePaint);
        wingStrokePaint.setColor(0xE6F59E0B);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.8f), unit * 0.015f));
        c.drawCircle(cx, cy, rOuter, wingStrokePaint);

        // Inner crimson-gold energy ring
        wingStrokePaint.setColor(Color.argb((int) (205 * pulse), 239, 68, 68));
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
        c.drawCircle(cx, cy, rInner, wingStrokePaint);

        // 8 rotating mechanical gear teeth & golden starfire sparks (8-fold symmetric -> phase/4 seamless loop)
        sparkPaint.setStrokeWidth(Math.max(dpf(1.6f), unit * 0.013f));
        for (int i = 0; i < 8; i++) {
            double ang = (i * Math.PI / 4.0) + phase / 4.0;
            float cos = (float) Math.cos(ang);
            float sin = (float) Math.sin(ang);
            float x1 = cx + cos * (rInner * 0.96f);
            float y1 = cy + sin * (rInner * 0.96f);
            float x2 = cx + cos * (rOuter * 1.15f);
            float y2 = cy + sin * (rOuter * 1.15f);
            sparkPaint.setColor(i % 2 == 0 ? 0xFFFDE047 : 0xFFFB7185);
            c.drawLine(x1, y1, x2, y2, sparkPaint);

            float nx = cx + cos * rOuter;
            float ny = cy + sin * rOuter;
            armorPaint.setColor(0xFF111116);
            c.drawCircle(nx, ny, Math.max(dpf(3.8f), unit * 0.028f), armorPaint);
            armorPaint.setColor(i % 2 == 0 ? 0xFFFACC15 : 0xFFEF4444);
            c.drawCircle(nx, ny, Math.max(dpf(2.1f), unit * 0.016f), armorPaint);
        }

        // Counter-rotating inner 4-point crimson-gold spark nodes
        for (int i = 0; i < 4; i++) {
            double ang = (i * Math.PI / 2.0) - phase / 2.0 + Math.PI / 4.0;
            float sx = cx + (float) Math.cos(ang) * (rOuter * 1.07f);
            float sy = cy + (float) Math.sin(ang) * (rOuter * 1.07f);
            orbPaint.setColor(Color.argb((int) (220 * pulse), 254, 240, 138));
            drawFourPointStar(c, sx, sy, unit * 0.026f * pulse, orbPaint);
        }
    }

    // 13: 🌀 時空光環陣 (Lv.12) — Dual counter-rotating cyan & violet chrono rings with 8 glowing runes
    private void drawChronoRings(Canvas c, float cx, float cy, float bw, float bh,
                                 float unit, int primary, int accent) {
        float rOuter = Math.max(bw, bh) * 0.78f;
        float rInner = Math.max(bw, bh) * 0.58f;
        wingStrokePaint.setColor(0xD038BDF8);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(2.0f), unit * 0.018f));
        c.drawCircle(cx, cy, rOuter, wingStrokePaint);
        wingStrokePaint.setColor(0xC0A855F7);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
        c.drawCircle(cx, cy, rInner, wingStrokePaint);
        for (int i = 0; i < 8; i++) {
            double a = (i * Math.PI / 4.0) + phase / 4.0;
            float nx = cx + (float) Math.cos(a) * rOuter;
            float ny = cy + (float) Math.sin(a) * rOuter;
            armorPaint.setColor(i % 2 == 0 ? 0xFF38BDF8 : 0xFFFDE047);
            c.drawCircle(nx, ny, Math.max(dpf(3.0f), unit * 0.028f), armorPaint);
        }
    }

    // 14: 🌌 星環神翼矩陣 (Lv.14) — Celestial mecha wings + orbiting cosmic star ring
    private void drawAstralWingMatrix(Canvas c, float left, float right, float cx, float cy,
                                      float bw, float bh, float unit, int primary, int accent) {
        drawMechaBladeWings(c, left, right, cy, bw, bh, 0xFFA855F7, 0xFF38BDF8);
        c.save();
        c.rotate(-18f + (float) Math.sin(phase) * 5f, cx, cy);
        haloOval.set(cx - bw * 0.92f, cy - bh * 0.28f, cx + bw * 0.92f, cy + bh * 0.28f);
        wingStrokePaint.setColor(0xE0C084FC);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(2.2f), unit * 0.020f));
        c.drawOval(haloOval, wingStrokePaint);
        c.restore();
    }

    // 15: ✨ 創世十二光輪 (Lv.15) — Supreme golden 12-star divine wheel + radiant seraphic aura
    private void drawGenesisTwelveWheel(Canvas c, float cx, float cy, float bw, float bh, float unit) {
        float rOuter = Math.max(bw, bh) * 0.84f;
        float rInner = Math.max(bw, bh) * 0.64f;
        wingStrokePaint.setColor(0xF0FACC15);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(2.6f), unit * 0.022f));
        c.drawCircle(cx, cy, rOuter, wingStrokePaint);
        wingStrokePaint.setColor(0xC0FEF08A);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.4f), unit * 0.012f));
        c.drawCircle(cx, cy, rInner, wingStrokePaint);
        for (int i = 0; i < 12; i++) {
            double a = (i * Math.PI / 6.0) + phase / 6.0;
            float x1 = cx + (float) Math.cos(a) * rInner;
            float y1 = cy + (float) Math.sin(a) * rInner;
            float x2 = cx + (float) Math.cos(a) * (rOuter * 1.12f);
            float y2 = cy + (float) Math.sin(a) * (rOuter * 1.12f);
            wingStrokePaint.setColor(i % 2 == 0 ? 0xFFFDE047 : 0xFF38BDF8);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1.8f), unit * 0.016f));
            c.drawLine(x1, y1, x2, y2, wingStrokePaint);
            armorPaint.setColor(i % 2 == 0 ? 0xFFFEF08A : 0xFF7DD3FC);
            c.drawCircle(x2, y2, Math.max(dpf(3.2f), unit * 0.030f), armorPaint);
        }
    }

    private void drawHeroicCape(Canvas c, float cx, float cy, float left, float top, float right, float bottom,
                                float bw, float bh, int primary, int accent) {
        float wave1 = (float) Math.sin(phase * 2f) * bw * 0.11f;
        float wave2 = (float) Math.cos(phase * 2f + 0.8f) * bw * 0.08f;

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
        float breath = (float) Math.sin(phase * 2f) * 3.5f;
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
        float hover = (float) Math.sin(phase * 2f) * bh * 0.025f;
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
            float hoverY = (float) Math.sin(phase * 2f + pods[i][3]) * bh * 0.045f;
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
        double rot = phase * 1.0;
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

    // 7: 🎄 聖誕星願光環 (Christmas Limited) — Festive glowing holiday halo with orbiting snowflakes & stars
    private void drawChristmasStarRing(Canvas c, float cx, float cy, float bw, float bh, float unit) {
        float ringR = Math.max(bw, bh) * 0.84f;
        // Soft warm golden glow ring
        haloPaint.setColor(Color.argb(72, 253, 224, 71));
        haloPaint.setStrokeWidth(Math.max(dpf(6f), unit * 0.036f));
        c.drawCircle(cx, cy, ringR, haloPaint);

        // Festive pine-emerald & crimson twin arcs
        haloOval.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
        float rotDeg = (float) Math.toDegrees(phase * 1.0);
        haloPaint.setStrokeWidth(Math.max(dpf(2.2f), unit * 0.016f));
        haloPaint.setColor(0xEEEF4444);
        c.drawArc(haloOval, rotDeg, 155f, false, haloPaint);
        haloPaint.setColor(0xEE22C55E);
        c.drawArc(haloOval, rotDeg + 180f, 155f, false, haloPaint);

        // 6 orbiting snowflake / gold-star ornaments
        float orbR = Math.max(dpf(4.2f), unit * 0.034f);
        for (int i = 0; i < 6; i++) {
            double ang = phase * 1.0 + i * (Math.PI / 3.0) - Math.PI / 2.0;
            float nx = cx + (float) Math.cos(ang) * ringR;
            float ny = cy + (float) Math.sin(ang) * ringR;
            if (i % 2 == 0) {
                // Crisp 4-point golden star
                detailPath.reset();
                detailPath.moveTo(nx, ny - orbR * 1.15f);
                detailPath.lineTo(nx + orbR * 0.35f, ny - orbR * 0.35f);
                detailPath.lineTo(nx + orbR * 1.15f, ny);
                detailPath.lineTo(nx + orbR * 0.35f, ny + orbR * 0.35f);
                detailPath.lineTo(nx, ny + orbR * 1.15f);
                detailPath.lineTo(nx - orbR * 0.35f, ny + orbR * 0.35f);
                detailPath.lineTo(nx - orbR * 1.15f, ny);
                detailPath.lineTo(nx - orbR * 0.35f, ny - orbR * 0.35f);
                detailPath.close();
                orbPaint.setColor(0xFFFDE047);
                c.drawPath(detailPath, orbPaint);
            } else {
                // Crisp white crystalline snowflake cross
                wingStrokePaint.setColor(0xFFF0F9FF);
                wingStrokePaint.setStrokeWidth(Math.max(dpf(1.4f), unit * 0.011f));
                float r = orbR * 0.85f;
                c.drawLine(nx - r, ny, nx + r, ny, wingStrokePaint);
                c.drawLine(nx, ny - r, nx, ny + r, wingStrokePaint);
                c.drawLine(nx - r * 0.68f, ny - r * 0.68f, nx + r * 0.68f, ny + r * 0.68f, wingStrokePaint);
                c.drawLine(nx - r * 0.68f, ny + r * 0.68f, nx + r * 0.68f, ny - r * 0.68f, wingStrokePaint);
            }
        }
    }

    // 8: 🦋 量子電漿蝶翼 (Blind-Box SSR) — Translucent iridescent cyber butterfly wings
    private void drawPlasmaButterflyWings(Canvas c, float left, float right, float cy,
                                          float bw, float bh, int primary, int accent) {
        float flutter = (float) Math.sin(phase * 2f) * 6.5f;
        for (int side = -1; side <= 1; side += 2) {
            float ax = (side < 0) ? (left + bw * 0.08f) : (right - bw * 0.08f);
            float ay = cy - bh * 0.04f;
            c.save();
            c.translate(ax, ay);
            c.rotate(side * flutter);

            // Upper iridescent wing lobe
            wingPath.reset();
            wingPath.moveTo(0f, -bh * 0.04f);
            wingPath.cubicTo(
                    side * bw * 0.42f, -bh * 0.66f,
                    side * bw * 1.05f, -bh * 0.46f,
                    side * bw * 0.84f, bh * 0.06f);
            wingPath.quadTo(side * bw * 0.45f, bh * 0.14f, 0f, bh * 0.04f);
            wingPath.close();

            wingFillPaint.setColor(Color.argb(128, Color.red(primary), Color.green(primary), Color.blue(primary)));
            c.drawPath(wingPath, wingFillPaint);
            wingStrokePaint.setColor(accent);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1.6f), bw * 0.022f));
            c.drawPath(wingPath, wingStrokePaint);

            // Inner glowing eyespot accent on upper wing
            orbPaint.setColor(Color.argb(185, Color.red(accent), Color.green(accent), Color.blue(accent)));
            c.drawCircle(side * bw * 0.54f, -bh * 0.18f, bw * 0.09f, orbPaint);

            // Lower wing lobe
            wingPath.reset();
            wingPath.moveTo(0f, bh * 0.04f);
            wingPath.cubicTo(
                    side * bw * 0.68f, bh * 0.08f,
                    side * bw * 0.72f, bh * 0.56f,
                    side * bw * 0.28f, bh * 0.52f);
            wingPath.quadTo(side * bw * 0.10f, bh * 0.36f, 0f, bh * 0.14f);
            wingPath.close();

            wingFillPaint.setColor(Color.argb(115, Color.red(accent), Color.green(accent), Color.blue(accent)));
            c.drawPath(wingPath, wingFillPaint);
            wingStrokePaint.setColor(primary);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1.4f), bw * 0.018f));
            c.drawPath(wingPath, wingStrokePaint);
            c.restore();
        }
    }

    // 9: ⚔️ 雷神六劍陣 (Blind-Box SSR) — 6 floating high-voltage energy swords fanned behind pet
    private void drawSixThunderSwords(Canvas c, float cx, float cy, float bw, float bh,
                                      float unit, int primary, int accent) {
        float radius = Math.max(bw, bh) * 0.76f;
        // Clean symmetric 6-sword celestial fan around upper & side arcs
        float[] symAngles = {-155f, -125f, -95f, -85f, -55f, -25f};
        float bladeLen = Math.max(dpf(18f), unit * 0.23f);
        float bladeW = Math.max(dpf(3.2f), unit * 0.028f);

        for (int i = 0; i < 6; i++) {
            float deg = symAngles[i] + (float) Math.sin(phase * 2f + i * 0.8f) * 3.5f;
            double rad = Math.toRadians(deg);
            float sx = cx + (float) Math.cos(rad) * radius;
            float sy = cy + (float) Math.sin(rad) * radius;
            int bladeCol = (i % 2 == 0) ? primary : accent;

            c.save();
            c.translate(sx, sy);
            c.rotate(deg + 90f);

            // Outer glowing blade aura
            wingPath.reset();
            wingPath.moveTo(0f, -bladeLen * 0.72f);
            wingPath.lineTo(bladeW, -bladeLen * 0.18f);
            wingPath.lineTo(bladeW * 0.55f, bladeLen * 0.25f);
            wingPath.lineTo(-bladeW * 0.55f, bladeLen * 0.25f);
            wingPath.lineTo(-bladeW, -bladeLen * 0.18f);
            wingPath.close();

            wingFillPaint.setColor(Color.argb(190, Color.red(bladeCol), Color.green(bladeCol), Color.blue(bladeCol)));
            c.drawPath(wingPath, wingFillPaint);
            wingStrokePaint.setColor(0xE6FFFFFF);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1f), unit * 0.008f));
            c.drawPath(wingPath, wingStrokePaint);

            // Dark cyber hilt crossguard
            armorPaint.setColor(0xFF0F172A);
            c.drawRect(-bladeW * 1.25f, bladeLen * 0.22f, bladeW * 1.25f, bladeLen * 0.34f, armorPaint);
            c.drawRect(-bladeW * 0.35f, bladeLen * 0.34f, bladeW * 0.35f, bladeLen * 0.56f, armorPaint);
            c.restore();
        }
    }

    // 10: 🐉 蒼藍雷龍尾 (Blind-Box SSR) — Sinuous cyber azure dragon tail with dorsal thunder fins & blazing tip
    private void drawBlueDragonTail(Canvas c, float cx, float cy, float right, float bottom,
                                    float bw, float bh, float unit, int primary, int accent) {
        float wag = (float) Math.sin(phase * 2f) * bh * 0.08f;
        float sway = (float) Math.cos(phase * 2f) * bw * 0.05f;
        float baseX = right - bw * 0.14f;
        float baseY = bottom - bh * 0.14f;
        float midX = right + bw * 0.44f + sway;
        float midY = bottom + bh * 0.04f + wag * 0.5f;
        float tipX = right + bw * 0.72f + sway;
        float tipY = cy - bh * 0.26f + wag;

        // Thick sculpted dark-azure dragon tail body
        wingPath.reset();
        wingPath.moveTo(baseX, baseY - bh * 0.10f);
        wingPath.cubicTo(
                right + bw * 0.38f, baseY - bh * 0.04f,
                midX + bw * 0.20f, midY - bh * 0.16f,
                tipX, tipY);
        wingPath.cubicTo(
                midX + bw * 0.32f, midY + bh * 0.06f,
                right + bw * 0.44f, baseY + bh * 0.20f,
                baseX, baseY + bh * 0.10f);
        wingPath.close();

        armorPaint.setColor(0xEE0C2446);
        c.drawPath(wingPath, armorPaint);
        wingStrokePaint.setColor(0xFF38BDF8);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.8f), unit * 0.016f));
        c.drawPath(wingPath, wingStrokePaint);

        // Glowing cyan spine energy vein running through the tail
        detailPath.reset();
        detailPath.moveTo(baseX + bw * 0.04f, baseY);
        detailPath.quadTo(midX + bw * 0.12f, midY - bh * 0.02f, tipX, tipY);
        wingStrokePaint.setColor(0xFF7DD3FC);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
        c.drawPath(detailPath, wingStrokePaint);

        // 3 sharp dorsal thunder-scale fins along the outer bend
        float[][] finPts = {
                {right + bw * 0.28f, baseY + bh * 0.05f, 35f},
                {midX + bw * 0.14f, midY - bh * 0.04f, -15f},
                {tipX - bw * 0.08f, tipY + bh * 0.22f, -45f}
        };
        float finS = bw * 0.14f;
        for (int i = 0; i < finPts.length; i++) {
            c.save();
            c.translate(finPts[i][0], finPts[i][1]);
            c.rotate(finPts[i][2]);
            detailPath.reset();
            detailPath.moveTo(-finS * 0.5f, 0f);
            detailPath.lineTo(0f, -finS * 1.15f);
            detailPath.lineTo(finS * 0.55f, 0f);
            detailPath.close();
            orbPaint.setColor(i == 1 ? 0xFFFACC15 : 0xFF38BDF8);
            c.drawPath(detailPath, orbPaint);
            c.restore();
        }

        // Blazing forked dragon lightning spade at tip
        float sp = bw * 0.22f;
        detailPath.reset();
        detailPath.moveTo(tipX, tipY);
        detailPath.lineTo(tipX - sp * 0.55f, tipY - sp * 0.72f);
        detailPath.lineTo(tipX + sp * 0.10f, tipY - sp * 1.32f);
        detailPath.lineTo(tipX + sp * 0.65f, tipY - sp * 0.52f);
        detailPath.close();
        wingFillPaint.setColor(0xCC38BDF8);
        c.drawPath(detailPath, wingFillPaint);
        wingStrokePaint.setColor(0xFFFDE047);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.3f), unit * 0.011f));
        c.drawPath(detailPath, wingStrokePaint);
    }

    // 11: ☄️ 軌道行星環 (Blind-Box SR) — Dual tilted glowing cosmic orbital rings + mini orbiting planets & comet
    private void drawOrbitalPlanetRing(Canvas c, float cx, float cy, float bw, float bh,
                                       float unit, int primary, int accent) {
        float rx = Math.max(bw, bh) * 0.94f;
        float ry = Math.max(bw, bh) * 0.34f;

        // Ring 1 (tilted -24 deg)
        c.save();
        c.rotate(-24f, cx, cy);
        haloOval.set(cx - rx, cy - ry, cx + rx, cy + ry);
        haloPaint.setColor(Color.argb(58, Color.red(primary), Color.green(primary), Color.blue(primary)));
        haloPaint.setStrokeWidth(Math.max(dpf(5f), unit * 0.030f));
        c.drawOval(haloOval, haloPaint);
        haloPaint.setColor(Color.argb(205, Color.red(primary), Color.green(primary), Color.blue(primary)));
        haloPaint.setStrokeWidth(Math.max(dpf(1.6f), unit * 0.013f));
        c.drawOval(haloOval, haloPaint);

        // Orbiting fiery comet on Ring 1
        double a1 = phase * 1f;
        float px1 = cx + (float) Math.cos(a1) * rx;
        float py1 = cy + (float) Math.sin(a1) * ry;
        float px1Tail = cx + (float) Math.cos(a1 - 0.38) * rx;
        float py1Tail = cy + (float) Math.sin(a1 - 0.38) * ry;
        wingStrokePaint.setColor(0xBBFB923C);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(2.4f), unit * 0.018f));
        c.drawLine(px1, py1, px1Tail, py1Tail, wingStrokePaint);
        orbPaint.setColor(0xFFFDE047);
        c.drawCircle(px1, py1, Math.max(dpf(3.6f), unit * 0.028f), orbPaint);
        orbPaint.setColor(Color.WHITE);
        c.drawCircle(px1, py1, Math.max(dpf(1.6f), unit * 0.012f), orbPaint);
        c.restore();

        // Ring 2 (tilted +22 deg)
        c.save();
        c.rotate(22f, cx, cy);
        haloOval.set(cx - rx * 0.88f, cy - ry * 0.95f, cx + rx * 0.88f, cy + ry * 0.95f);
        haloPaint.setColor(Color.argb(175, Color.red(accent), Color.green(accent), Color.blue(accent)));
        haloPaint.setStrokeWidth(Math.max(dpf(1.4f), unit * 0.011f));
        c.drawOval(haloOval, haloPaint);

        // Orbiting ringed violet planet + cyan moon on Ring 2
        double a2 = -phase * 1f + 2.2;
        float px2 = cx + (float) Math.cos(a2) * (rx * 0.88f);
        float py2 = cy + (float) Math.sin(a2) * (ry * 0.95f);
        float pr = Math.max(dpf(4.2f), unit * 0.032f);
        orbPaint.setColor(0xFFA855F7);
        c.drawCircle(px2, py2, pr, orbPaint);
        wingStrokePaint.setColor(0xFFE0F2FE);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.1f), unit * 0.009f));
        c.drawLine(px2 - pr * 1.65f, py2 + pr * 0.35f, px2 + pr * 1.65f, py2 - pr * 0.35f, wingStrokePaint);

        double a3 = a2 + Math.PI;
        float px3 = cx + (float) Math.cos(a3) * (rx * 0.88f);
        float py3 = cy + (float) Math.sin(a3) * (ry * 0.95f);
        orbPaint.setColor(0xFF38BDF8);
        c.drawCircle(px3, py3, pr * 0.68f, orbPaint);
        c.restore();
    }

    // 12: 🪽 熾天使六光翼 (Blind-Box SSR) — 6 majestic radiant angelic golden-white feathered light wings
    private void drawSeraphimSixWings(Canvas c, float left, float right, float cy,
                                      float bw, float bh, float unit) {
        float breath = (float) Math.sin(phase * 2f) * 4.5f;
        float[] pairAngles = {-34f + breath, -2f + breath * 0.65f, 28f + breath * 0.35f};
        float[] pairLen = {bw * 1.02f, bw * 0.94f, bw * 0.78f};
        float[] pairY = {-bh * 0.14f, bh * 0.02f, bh * 0.16f};

        for (int side = -1; side <= 1; side += 2) {
            float ax = (side < 0) ? (left + bw * 0.08f) : (right - bw * 0.08f);
            for (int p = 0; p < 3; p++) {
                c.save();
                c.translate(ax, cy + pairY[p]);
                c.rotate(side * pairAngles[p]);

                float len = pairLen[p];
                float wH = bh * (0.20f - p * 0.022f);

                // Sweeping feathered angelic wing silhouette
                wingPath.reset();
                wingPath.moveTo(0f, -wH * 0.25f);
                wingPath.cubicTo(
                        side * len * 0.38f, -wH * 1.10f,
                        side * len * 0.82f, -wH * 0.72f,
                        side * len, -wH * 0.15f);
                wingPath.quadTo(side * len * 0.78f, wH * 0.45f, side * len * 0.56f, wH * 0.28f);
                wingPath.quadTo(side * len * 0.42f, wH * 0.62f, side * len * 0.22f, wH * 0.38f);
                wingPath.quadTo(side * len * 0.10f, wH * 0.48f, 0f, wH * 0.22f);
                wingPath.close();

                // Soft radiant golden-white light fill
                wingFillPaint.setColor(p == 1 ? 0xD8FFFBEB : 0xCCFEF08A);
                c.drawPath(wingPath, wingFillPaint);

                // Crisp luminous golden edge
                wingStrokePaint.setColor(p == 0 ? 0xFFFACC15 : 0xFFFFFFFF);
                wingStrokePaint.setStrokeWidth(Math.max(dpf(1.3f), unit * 0.012f));
                c.drawPath(wingPath, wingStrokePaint);

                // Inner white light feather quill accent
                sparkPaint.setColor(0xEEFFFFFF);
                sparkPaint.setStrokeWidth(Math.max(dpf(1.0f), unit * 0.009f));
                c.drawLine(side * len * 0.12f, 0f, side * len * 0.82f, -wH * 0.22f, sparkPaint);
                c.restore();
            }
        }
    }

    // ==================== 11 BADASS HEADPIECES (CLEANLY FITTED TO HEAD) ====================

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
            case 7: // 🎅 聖誕雷電帽 (Christmas Limited)
                drawSantaHat(c, cx, top, left, right, bw, bh, unit);
                break;
            case 8: // 🦌 極光馴鹿角 (Christmas Limited)
                drawReindeerAntlers(c, cx, top, left, right, bw, bh, unit);
                break;
            case 9: // 🕶️ 全息電音冠 (Blind-Box SR)
                drawHoloSoundCrown(c, cx, top, bw, bh, unit, primary, accent);
                break;
            case 10: // 🧙 星辰法師帽 (Blind-Box SR)
                drawWizardHat(c, cx, top, left, right, bw, bh, unit);
                break;
            case 11: // 🦊 賽博九尾耳 (Blind-Box SSR)
                drawCyberFoxEars(c, left, top, right, bw, bh, unit, primary, accent);
                break;
            case 12: // 👒 雷霆武士斗笠 (Blind-Box SSR)
                drawSamuraiKasa(c, cx, top, left, right, bw, bh, unit, primary, accent);
                break;
            case 13: // 🌟 星耀冠冕 (Lv.11)
                drawStellarCrown(c, cx, top, bw, bh, unit);
                break;
            case 14: // ⚡ 聖王雙雷角 (Lv.13)
                drawSovereignHorns(c, left, top, right, bw, bh, unit);
                break;
            case 15: // 👑 創世星神冠 (Lv.15)
                drawGenesisStarCrown(c, cx, top, bw, bh, capH, unit);
                break;
            case 16: // 🎆 2027 星火脈衝冠 (2027 Limited)
                drawNy27PulseVisorCrown(c, cx, top, bw, bh, unit);
                break;
            default:
                break;
        }
    }

    // 16: 🎆 2027 星火脈衝冠 (2027 Obsidian-Gold Limited) — Matte obsidian cyber tiara + liquid gold rim + pulsing starfire arc
    private void drawNy27PulseVisorCrown(Canvas c, float cx, float top, float bw, float bh, float unit) {
        float y = top - bh * 0.11f + (float) Math.sin(phase * 2f) * dpf(1.6f);
        float wHalf = bw * 0.36f;
        // Obsidian angular cyber crown silhouette
        crownPath.reset();
        crownPath.moveTo(cx - wHalf, y + bh * 0.09f);
        crownPath.lineTo(cx - wHalf * 0.86f, y - bh * 0.10f);
        crownPath.lineTo(cx - wHalf * 0.38f, y - bh * 0.01f);
        crownPath.lineTo(cx, y - bh * 0.22f);
        crownPath.lineTo(cx + wHalf * 0.38f, y - bh * 0.01f);
        crownPath.lineTo(cx + wHalf * 0.86f, y - bh * 0.10f);
        crownPath.lineTo(cx + wHalf, y + bh * 0.09f);
        crownPath.close();
        armorPaint.setColor(0xFF121218);
        c.drawPath(crownPath, armorPaint);

        // Liquid-gold beveled trim
        wingStrokePaint.setColor(0xFFFACC15);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.6f), unit * 0.013f));
        c.drawPath(crownPath, wingStrokePaint);

        // Crimson-gold center core gem
        float gemR = Math.max(dpf(2.8f), bw * 0.068f);
        armorPaint.setColor(0xFFEF4444);
        c.drawCircle(cx, y - bh * 0.06f, gemR, armorPaint);
        armorPaint.setColor(0xFFFEF08A);
        c.drawCircle(cx, y - bh * 0.06f, gemR * 0.45f, armorPaint);

        // Pulsing golden starfire micro-sparks radiating above apex (exact integer phase multiplier = seamless loop)
        float pulse = 0.55f + 0.45f * (float) Math.sin(phase * 3f);
        float apexY = y - bh * 0.26f;
        sparkPaint.setStrokeWidth(Math.max(dpf(1.3f), unit * 0.010f));
        for (int i = -2; i <= 2; i++) {
            float ang = (float) (-Math.PI * 0.5 + i * 0.34f);
            float rIn = unit * 0.025f;
            float rOut = unit * (0.062f + (i == 0 ? 0.022f : 0f)) * (0.82f + 0.28f * pulse);
            sparkPaint.setColor((i % 2 == 0)
                    ? Color.argb((int) (235 * pulse), 253, 224, 71)
                    : Color.argb((int) (215 * pulse), 248, 113, 113));
            c.drawLine(cx + (float) Math.cos(ang) * rIn, apexY + (float) Math.sin(ang) * rIn,
                    cx + (float) Math.cos(ang) * rOut, apexY + (float) Math.sin(ang) * rOut, sparkPaint);
        }
        orbPaint.setColor(Color.argb((int) (220 * pulse), 254, 240, 138));
        drawFourPointStar(c, cx, apexY - unit * 0.025f, unit * 0.026f * pulse, orbPaint);
    }

    // 13: 🌟 星耀冠冕 (Lv.11) — Floating golden-pink stellar tiara with 3 glowing star gems
    private void drawStellarCrown(Canvas c, float cx, float top, float bw, float bh, float unit) {
        float y = top - bh * 0.14f + (float) Math.sin(phase * 2f) * dpf(2f);
        crownPath.reset();
        crownPath.moveTo(cx - bw * 0.30f, y + bh * 0.08f);
        crownPath.lineTo(cx - bw * 0.22f, y - bh * 0.12f);
        crownPath.lineTo(cx - bw * 0.09f, y);
        crownPath.lineTo(cx, y - bh * 0.20f);
        crownPath.lineTo(cx + bw * 0.09f, y);
        crownPath.lineTo(cx + bw * 0.22f, y - bh * 0.12f);
        crownPath.lineTo(cx + bw * 0.30f, y + bh * 0.08f);
        crownPath.close();
        armorPaint.setColor(0xFFFACC15);
        c.drawPath(crownPath, armorPaint);
        wingStrokePaint.setColor(0xFFF472B6);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.4f), unit * 0.013f));
        c.drawPath(crownPath, wingStrokePaint);
        armorPaint.setColor(0xFFFEF08A);
        c.drawCircle(cx, y - bh * 0.22f, Math.max(dpf(3.2f), unit * 0.032f), armorPaint);
    }

    // 14: ⚡ 聖王雙雷角 (Lv.13) — Forehead crystal (swept sovereign horns rendered behind body in pass 3d)
    private void drawSovereignHorns(Canvas c, float left, float top, float right,
                                    float bw, float bh, float unit) {
        float cx = (left + right) * 0.5f;
        float cy = top - bh * 0.06f;
        crownPath.reset();
        crownPath.moveTo(cx, cy - bh * 0.14f);
        crownPath.lineTo(cx + bw * 0.09f, cy);
        crownPath.lineTo(cx, cy + bh * 0.09f);
        crownPath.lineTo(cx - bw * 0.09f, cy);
        crownPath.close();
        armorPaint.setColor(0xFF38BDF8);
        c.drawPath(crownPath, armorPaint);
        wingStrokePaint.setColor(0xFFFFFFFF);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.011f));
        c.drawPath(crownPath, wingStrokePaint);
    }

    // 15: 👑 創世星神冠 (Lv.15) — Imperial crown + floating golden double-halo crown
    private void drawGenesisStarCrown(Canvas c, float cx, float top, float bw, float bh,
                                      float capH, float unit) {
        float crownY = top - (bodyStyle == 0 ? capH * 0.78f : capH * 0.25f);
        drawImperialCrown(c, cx, crownY, bw, bh, 0xFFFACC15, 0xFF38BDF8);
        float haloY = crownY - bh * 0.26f + (float) Math.sin(phase * 2.0f) * dpf(2.2f);
        haloOval.set(cx - bw * 0.36f, haloY - bh * 0.06f, cx + bw * 0.36f, haloY + bh * 0.06f);
        wingStrokePaint.setColor(0xFFFDE047);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(2.0f), unit * 0.018f));
        c.drawOval(haloOval, wingStrokePaint);
        armorPaint.setColor(0xFFFFFFFF);
        c.drawCircle(cx, haloY - bh * 0.07f, Math.max(dpf(3.0f), unit * 0.030f), armorPaint);
    }

    // 10: 🧙 星辰法師帽 (Blind-Box SR) — Midnight starry pointed wizard hat with golden brim band & spark tip
    private void drawWizardHat(Canvas c, float cx, float top, float left, float right,
                               float bw, float bh, float unit) {
        float sway = (float) Math.sin(phase * 2f) * bw * 0.035f;
        float brimY = top + bh * 0.05f;

        // Wide curved dark-indigo wizard hat brim
        haloOval.set(left - bw * 0.22f, brimY - bh * 0.08f, right + bw * 0.22f, brimY + bh * 0.09f);
        armorPaint.setColor(0xFF1E1B4B);
        c.drawOval(haloOval, armorPaint);
        wingStrokePaint.setColor(0xFFFACC15);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.3f), unit * 0.011f));
        c.drawOval(haloOval, wingStrokePaint);

        // Tall bent magical cone
        float tipX = cx + bw * 0.24f + sway;
        float tipY = top - bh * 0.44f;
        crownPath.reset();
        crownPath.moveTo(left + bw * 0.08f, brimY);
        crownPath.cubicTo(
                cx - bw * 0.20f, top - bh * 0.28f,
                cx + bw * 0.02f, top - bh * 0.42f,
                tipX, tipY);
        crownPath.quadTo(cx + bw * 0.18f, top - bh * 0.22f, right - bw * 0.08f, brimY);
        crownPath.close();

        armorPaint.setColor(0xFF312E81);
        c.drawPath(crownPath, armorPaint);
        wingStrokePaint.setColor(0xFF818CF8);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.010f));
        c.drawPath(crownPath, wingStrokePaint);

        // Golden hatband + glowing star buckle
        visorRect.set(left + bw * 0.11f, brimY - bh * 0.065f, right - bw * 0.11f, brimY + bh * 0.01f);
        orbPaint.setColor(0xFFF59E0B);
        c.drawRoundRect(visorRect, bh * 0.03f, bh * 0.03f, orbPaint);
        orbPaint.setColor(0xFFFEF08A);
        c.drawCircle(cx, brimY - bh * 0.03f, Math.max(dpf(2.6f), bw * 0.055f), orbPaint);

        // Tiny glowing stars on cone + magic gleam at tip
        orbPaint.setColor(0xFFFDE047);
        c.drawCircle(cx - bw * 0.08f, top - bh * 0.16f, Math.max(dpf(1.6f), bw * 0.03f), orbPaint);
        c.drawCircle(cx + bw * 0.08f, top - bh * 0.25f, Math.max(dpf(1.3f), bw * 0.024f), orbPaint);
        float tipPulse = 0.75f + 0.25f * (float) Math.sin(phase * 3f);
        orbPaint.setColor(Color.argb((int) (130 * tipPulse), 56, 189, 248));
        c.drawCircle(tipX, tipY, Math.max(dpf(4.2f), bw * 0.095f), orbPaint);
        orbPaint.setColor(0xFFFDE047);
        c.drawCircle(tipX, tipY, Math.max(dpf(2.1f), bw * 0.048f), orbPaint);
    }

    // 11: 🦊 賽博九尾耳 (Blind-Box SSR) — Tall sleek cyber kitsune ears + floating spirit-fire wisps
    private void drawCyberFoxEars(Canvas c, float left, float top, float right,
                                  float bw, float bh, float unit, int primary, int accent) {
        for (int side = -1; side <= 1; side += 2) {
            float bx = (side < 0) ? (left + bw * 0.12f) : (right - bw * 0.12f);
            float by = top + bh * 0.08f;
            float tipX = bx + side * bw * 0.18f;
            float tipY = top - bh * 0.36f;

            // Sleek tall dark-obsidian kitsune outer ear
            detailPath.reset();
            detailPath.moveTo(bx - side * bw * 0.08f, by);
            detailPath.quadTo(bx + side * bw * 0.02f, top - bh * 0.22f, tipX, tipY);
            detailPath.quadTo(bx + side * bw * 0.24f, top - bh * 0.14f, bx + side * bw * 0.20f, by + bh * 0.02f);
            detailPath.close();

            armorPaint.setColor(0xF5111827);
            c.drawPath(detailPath, armorPaint);
            wingStrokePaint.setColor(0xFFFB7185);
            wingStrokePaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
            c.drawPath(detailPath, wingStrokePaint);

            // Luminous inner neon sakura-gold triangle
            detailPath.reset();
            detailPath.moveTo(bx, by - bh * 0.02f);
            detailPath.lineTo(tipX - side * bw * 0.03f, tipY + bh * 0.09f);
            detailPath.lineTo(bx + side * bw * 0.13f, by - bh * 0.01f);
            detailPath.close();
            orbPaint.setColor(0xFFF43F5E);
            c.drawPath(detailPath, orbPaint);

            // Floating cyber kitsune spirit-fire orb dancing beside each ear tip
            float wispY = tipY + bh * 0.04f + (float) Math.sin(phase * 3f + side) * bh * 0.035f;
            float wispX = tipX + side * bw * 0.16f;
            float wr = Math.max(dpf(2.6f), unit * 0.022f);
            orbPaint.setColor(0x6638BDF8);
            c.drawCircle(wispX, wispY, wr * 1.6f, orbPaint);
            orbPaint.setColor(0xFF38BDF8);
            c.drawCircle(wispX, wispY, wr, orbPaint);
            orbPaint.setColor(Color.WHITE);
            c.drawCircle(wispX, wispY, wr * 0.45f, orbPaint);
        }
    }

    // 12: 👒 雷霆武士斗笠 (Blind-Box SSR) — Wide dark-lacquer conical Ronin hat + gold rim & swaying tassels
    private void drawSamuraiKasa(Canvas c, float cx, float top, float left, float right,
                                 float bw, float bh, float unit, int primary, int accent) {
        float brimY = top + bh * 0.11f;
        float halfW = bw * 0.86f;
        float peakY = top - bh * 0.25f;

        // Broad dark-lacquer bamboo conical silhouette
        crownPath.reset();
        crownPath.moveTo(cx - halfW, brimY);
        crownPath.quadTo(cx - halfW * 0.35f, peakY + bh * 0.04f, cx, peakY);
        crownPath.quadTo(cx + halfW * 0.35f, peakY + bh * 0.04f, cx + halfW, brimY);
        crownPath.quadTo(cx, brimY + bh * 0.09f, cx - halfW, brimY);
        crownPath.close();

        armorPaint.setColor(0xF5111827);
        c.drawPath(crownPath, armorPaint);

        // Glowing golden-cyan samurai brim outline
        wingStrokePaint.setColor(0xFFFACC15);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.6f), unit * 0.014f));
        c.drawPath(crownPath, wingStrokePaint);

        // Crisp concentric neon weave ribs
        sparkPaint.setColor(Color.argb(145, Color.red(primary), Color.green(primary), Color.blue(primary)));
        sparkPaint.setStrokeWidth(Math.max(dpf(1.0f), unit * 0.009f));
        c.drawLine(cx, peakY + bh * 0.02f, cx - halfW * 0.62f, brimY + bh * 0.01f, sparkPaint);
        c.drawLine(cx, peakY + bh * 0.02f, cx + halfW * 0.62f, brimY + bh * 0.01f, sparkPaint);
        c.drawLine(cx, peakY + bh * 0.02f, cx, brimY + bh * 0.04f, sparkPaint);

        // Metallic golden apex finial cap
        orbPaint.setColor(0xFFFACC15);
        c.drawCircle(cx, peakY, Math.max(dpf(2.6f), bw * 0.055f), orbPaint);

        // Twin fluttering crimson samurai cord tassels hanging from brim edges
        float sway = (float) Math.sin(phase * 2f) * bw * 0.06f;
        wingStrokePaint.setColor(0xFFEF4444);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.8f), unit * 0.015f));
        for (int side = -1; side <= 1; side += 2) {
            float tx = cx + side * halfW * 0.78f;
            float ty = brimY + bh * 0.02f;
            detailPath.reset();
            detailPath.moveTo(tx, ty);
            detailPath.quadTo(tx + sway * 0.6f, ty + bh * 0.14f, tx + sway, ty + bh * 0.26f);
            c.drawPath(detailPath, wingStrokePaint);
            orbPaint.setColor(0xFFFDE047);
            c.drawCircle(tx + sway, ty + bh * 0.27f, Math.max(dpf(1.8f), bw * 0.036f), orbPaint);
        }
    }

    // 7: 🎅 聖誕雷電帽 (Christmas Limited) — Red velvet Santa hat with fluffy white trim & glowing pom-pom
    private void drawSantaHat(Canvas c, float cx, float top, float left, float right,
                              float bw, float bh, float unit) {
        float sway = (float) Math.sin(phase * 2f) * bw * 0.04f;
        float hatBaseY = top + bh * 0.06f;

        // Swept crimson hat cone drooping playfully to the right
        crownPath.reset();
        crownPath.moveTo(left + bw * 0.05f, hatBaseY);
        crownPath.cubicTo(
                cx - bw * 0.14f, top - bh * 0.42f,
                cx + bw * 0.34f, top - bh * 0.40f,
                right + bw * 0.22f + sway, top - bh * 0.04f);
        crownPath.quadTo(
                cx + bw * 0.24f, top - bh * 0.06f,
                right - bw * 0.04f, hatBaseY);
        crownPath.close();

        orbPaint.setColor(0xFFDC2626);
        c.drawPath(crownPath, orbPaint);
        wingStrokePaint.setColor(0xFF991B1B);
        wingStrokePaint.setStrokeWidth(Math.max(dpf(1.2f), unit * 0.010f));
        c.drawPath(crownPath, wingStrokePaint);

        // Plush white fur brim resting across top of head
        float brimH = bh * 0.135f;
        visorRect.set(left - bw * 0.03f, hatBaseY - brimH * 0.62f, right + bw * 0.03f, hatBaseY + brimH * 0.42f);
        orbPaint.setColor(0xFFF8FAFC);
        c.drawRoundRect(visorRect, brimH * 0.5f, brimH * 0.5f, orbPaint);
        wingStrokePaint.setColor(0xFFCBD5E1);
        c.drawRoundRect(visorRect, brimH * 0.5f, brimH * 0.5f, wingStrokePaint);

        // Glowing golden-white lightning pom-pom ball at drooping tip
        float pomX = right + bw * 0.23f + sway;
        float pomY = top - bh * 0.02f;
        float pomR = bw * 0.115f;
        orbPaint.setColor(0x66FDE047);
        c.drawCircle(pomX, pomY, pomR * 1.45f, orbPaint);
        orbPaint.setColor(0xFFFFFFFF);
        c.drawCircle(pomX, pomY, pomR, orbPaint);
        orbPaint.setColor(0xFFFACC15);
        c.drawCircle(pomX, pomY, pomR * 0.45f, orbPaint);
    }

    // 8: 🦌 極光馴鹿角 (Christmas Limited) — Glowing golden-cyan cyber reindeer antlers + festive star
    private void drawReindeerAntlers(Canvas c, float cx, float top, float left, float right,
                                     float bw, float bh, float unit) {
        float strokeW = Math.max(dpf(2.6f), unit * 0.024f);
        for (int side = -1; side <= 1; side += 2) {
            float bx = (side < 0) ? (left + bw * 0.24f) : (right - bw * 0.24f);
            float by = top + bh * 0.03f;

            // Main curved antler branch
            detailPath.reset();
            detailPath.moveTo(bx, by);
            detailPath.quadTo(bx + side * bw * 0.22f, top - bh * 0.18f, bx + side * bw * 0.34f, top - bh * 0.38f);
            // Outer tine
            detailPath.moveTo(bx + side * bw * 0.17f, top - bh * 0.15f);
            detailPath.lineTo(bx + side * bw * 0.36f, top - bh * 0.16f);
            // Inner tine
            detailPath.moveTo(bx + side * bw * 0.24f, top - bh * 0.25f);
            detailPath.lineTo(bx + side * bw * 0.14f, top - bh * 0.39f);

            // Warm bronze-gold core + luminous aurora tip glow
            wingStrokePaint.setColor(0xFFD97706);
            wingStrokePaint.setStrokeWidth(strokeW);
            c.drawPath(detailPath, wingStrokePaint);
            wingStrokePaint.setColor(0xFFFDE047);
            wingStrokePaint.setStrokeWidth(strokeW * 0.42f);
            c.drawPath(detailPath, wingStrokePaint);

            // Glowing aurora bulb on antler tip
            orbPaint.setColor(side < 0 ? 0xFF34D399 : 0xFF38BDF8);
            c.drawCircle(bx + side * bw * 0.34f, top - bh * 0.38f, Math.max(dpf(2.2f), unit * 0.018f), orbPaint);
        }
        // Tiny red holiday berry badge between antlers
        orbPaint.setColor(0xFFEF4444);
        c.drawCircle(cx, top - bh * 0.03f, Math.max(dpf(2.6f), bw * 0.055f), orbPaint);
    }

    // 9: 🕶️ 全息電音冠 (Blind-Box SR) — Floating animated neon equalizer cyber crown
    private void drawHoloSoundCrown(Canvas c, float cx, float top, float bw, float bh,
                                    float unit, int primary, int accent) {
        float baseY = top - bh * 0.13f;
        float totalW = bw * 0.72f;
        int bars = 7;
        float barW = totalW / (bars * 1.7f);
        float gap = totalW / bars;

        // Luminous holo base arc
        haloPaint.setColor(Color.argb(180, Color.red(primary), Color.green(primary), Color.blue(primary)));
        haloPaint.setStrokeWidth(Math.max(dpf(1.6f), unit * 0.014f));
        c.drawLine(cx - totalW * 0.52f, baseY, cx + totalW * 0.52f, baseY, haloPaint);

        for (int i = 0; i < bars; i++) {
            float x = cx - totalW * 0.5f + gap * (i + 0.5f);
            float centerWeight = 1f - Math.abs(i - 3) * 0.22f;
            float wave = 0.55f + 0.45f * (float) Math.sin(phase * 4.0f + i * 0.9f);
            float barH = bh * (0.10f + 0.22f * centerWeight * wave);
            orbPaint.setColor(i % 2 == 0 ? primary : accent);
            visorRect.set(x - barW * 0.5f, baseY - barH, x + barW * 0.5f, baseY - dpf(1.5f));
            c.drawRoundRect(visorRect, barW * 0.45f, barW * 0.45f, orbPaint);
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
            double a = phase * 2.0 + i * Math.PI;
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
        armorPaint.setColor(usesDarkShell()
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
        boolean lightEmptyShell = batteryPercent < 62 && !usesDarkShell();
        int faceColor = (brightFillCoversEyes || lightEmptyShell)
                ? Color.parseColor("#0F172A")
                : Color.WHITE;

        float eyeY = top + bh * 0.39f;
        float eyeOffsetX = bw * 0.185f;
        float eyeR = bw * 0.058f;
        boolean blinking = forceBlinkEyes || (phase > 5.95f);

        // Dizzy spiral eyes override ALL eye styles when user shakes phone!
        if (activeReaction == REACTION_DIZZY && tapBounce > 0.12f) {
            facePaint.setColor(faceColor);
            facePaint.setStyle(Paint.Style.STROKE);
            drawSpiralEye(canvas, cx - eyeOffsetX, eyeY, eyeR * 1.45f, phase * 4f);
            drawSpiralEye(canvas, cx + eyeOffsetX, eyeY, eyeR * 1.45f, -phase * 4f);
            canvas.drawCircle(cx - eyeOffsetX * 1.45f, eyeY + eyeR * 1.50f, eyeR * 0.85f, cheekPaint);
            canvas.drawCircle(cx + eyeOffsetX * 1.45f, eyeY + eyeR * 1.50f, eyeR * 0.85f, cheekPaint);
            // Wavy dizzy mouth (~)
            float mouthY = eyeY + eyeR * 1.65f;
            happyEyePath.reset();
            happyEyePath.moveTo(cx - eyeR * 1.1f, mouthY);
            happyEyePath.quadTo(cx - eyeR * 0.55f, mouthY - eyeR * 0.55f, cx, mouthY);
            happyEyePath.quadTo(cx + eyeR * 0.55f, mouthY + eyeR * 0.55f, cx + eyeR * 1.1f, mouthY);
            canvas.drawPath(happyEyePath, facePaint);
            return;
        }

        // Cheerful eating expression override when fed a snack!
        if (activeReaction == REACTION_EAT && tapBounce > 0.14f) {
            facePaint.setColor(faceColor);
            facePaint.setStyle(Paint.Style.STROKE);
            drawHappyEye(canvas, cx - eyeOffsetX, eyeY, eyeR * 1.4f);
            drawHappyEye(canvas, cx + eyeOffsetX, eyeY, eyeR * 1.4f);
            canvas.drawCircle(cx - eyeOffsetX * 1.45f, eyeY + eyeR * 1.45f, eyeR * 1.05f, cheekPaint);
            canvas.drawCircle(cx + eyeOffsetX * 1.45f, eyeY + eyeR * 1.45f, eyeR * 1.05f, cheekPaint);
            // Open munching mouth (high-contrast berry tone so visible even on crimson Theme 1!)
            float mouthY = eyeY + eyeR * 1.50f;
            boolean munchOpen = Math.sin(phase * 10f) > 0;
            if (munchOpen) {
                orbPaint.setColor(0xFF9F1239);
                canvas.drawOval(cx - eyeR * 0.92f, mouthY - eyeR * 0.35f,
                        cx + eyeR * 0.92f, mouthY + eyeR * 1.05f, orbPaint);
                orbPaint.setColor(0xFFFDA4AF);
                canvas.drawOval(cx - eyeR * 0.52f, mouthY + eyeR * 0.30f,
                        cx + eyeR * 0.52f, mouthY + eyeR * 0.92f, orbPaint);
            } else {
                smileRect.set(cx - eyeR * 1.05f, mouthY - eyeR * 0.45f, cx + eyeR * 1.05f, mouthY + eyeR * 1.05f);
                canvas.drawArc(smileRect, 15f, 150f, false, facePaint);
            }
            return;
        }

        if (eyeStyle == 1) {
            visorRect.set(cx - bw * 0.34f, eyeY - bh * 0.08f, cx + bw * 0.34f, eyeY + bh * 0.075f);
            visorPaint.setColor(Color.parseColor("#090F20"));
            canvas.drawRoundRect(visorRect, bh * 0.05f, bh * 0.05f, visorPaint);
            bodyBorderPaint.setColor(primary);
            canvas.drawRoundRect(visorRect, bh * 0.05f, bh * 0.05f, bodyBorderPaint);

            if (blinking) {
                sparkPaint.setStrokeWidth(Math.max(dpf(1.4f), bh * 0.024f));
                sparkPaint.setColor(accent);
                canvas.drawLine(cx - bw * 0.25f, eyeY, cx + bw * 0.25f, eyeY, sparkPaint);
            } else {
                float scanX = cx + (float) Math.sin(phase * 2f) * (bw * 0.22f);
                orbPaint.setColor(tapBounce > 0.25f ? accent : primary);
                canvas.drawCircle(scanX, eyeY, Math.max(dpf(2f), bw * 0.046f), orbPaint);
                orbPaint.setColor(Color.WHITE);
                canvas.drawCircle(scanX, eyeY, Math.max(dpf(1f), bw * 0.022f), orbPaint);
            }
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

            sparkPaint.setStrokeWidth(Math.max(dpf(1.2f), bw * 0.032f));
            sparkPaint.setColor(Color.argb(blinking ? 255 : 180, 255, 255, 255));
            float glShift = blinking ? lensW * 0.12f : 0f;
            canvas.drawLine(cx - lensW * 0.72f + glShift, eyeY - lensH * 0.30f, cx - lensW * 0.42f + glShift, eyeY + lensH * 0.28f, sparkPaint);
            canvas.drawLine(cx + lensW * 0.32f + glShift, eyeY - lensH * 0.30f, cx + lensW * 0.62f + glShift, eyeY + lensH * 0.28f, sparkPaint);

            facePaint.setColor(faceColor);
            facePaint.setStyle(Paint.Style.STROKE);
            float mouthY = eyeY + lensH * 0.95f;
            smileRect.set(cx - eyeR * 1.15f, mouthY - eyeR * 0.4f, cx + eyeR * 1.15f, mouthY + eyeR * 0.9f);
            canvas.drawArc(smileRect, 12f, 145f, false, facePaint);
            return;
        }

        if (eyeStyle == 2 && tapBounce <= 0.25f && batteryPercent >= 30) {
            if (blinking) {
                facePaint.setColor(brightFillCoversEyes ? Color.parseColor("#0F172A") : accent);
                facePaint.setStyle(Paint.Style.STROKE);
                canvas.drawLine(cx - eyeOffsetX - eyeR * 1.35f, eyeY - eyeR * 0.22f,
                        cx - eyeOffsetX + eyeR * 0.95f, eyeY + eyeR * 0.16f, facePaint);
                canvas.drawLine(cx + eyeOffsetX + eyeR * 1.35f, eyeY - eyeR * 0.22f,
                        cx + eyeOffsetX - eyeR * 0.95f, eyeY + eyeR * 0.16f, facePaint);
            } else {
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
            }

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

        // Cute animated blue sweat-drop beside forehead when answering wrong (encouraging reaction!)
        if (activeReaction == REACTION_WRONG && tapBounce > 0.08f) {
            float dropX = cx + bw * 0.28f;
            float dropY = top + bh * (0.24f + (1f - tapBounce) * 0.10f);
            float dropR = Math.max(dpf(2.2f), bw * 0.068f);
            detailPath.reset();
            detailPath.moveTo(dropX, dropY - dropR * 1.45f);
            detailPath.quadTo(dropX + dropR * 1.15f, dropY + dropR * 0.35f, dropX, dropY + dropR * 0.95f);
            detailPath.quadTo(dropX - dropR * 1.15f, dropY + dropR * 0.35f, dropX, dropY - dropR * 1.45f);
            detailPath.close();
            orbPaint.setColor(Color.argb((int) (235 * Math.min(1f, tapBounce * 1.4f)), 56, 189, 248));
            canvas.drawPath(detailPath, orbPaint);
        }
    }

    private void drawHappyEye(Canvas canvas, float ex, float ey, float r) {
        happyEyePath.reset();
        happyEyePath.moveTo(ex - r, ey + r * 0.2f);
        happyEyePath.quadTo(ex, ey - r * 0.9f, ex + r, ey + r * 0.2f);
        canvas.drawPath(happyEyePath, facePaint);
    }

    private void drawSpiralEye(Canvas canvas, float ex, float ey, float maxR, float spinOffset) {
        happyEyePath.reset();
        int steps = 18;
        for (int i = 0; i <= steps; i++) {
            float frac = i / (float) steps;
            double ang = spinOffset + frac * Math.PI * 3.4;
            float rr = maxR * frac;
            float px = ex + (float) Math.cos(ang) * rr;
            float py = ey + (float) Math.sin(ang) * rr;
            if (i == 0) happyEyePath.moveTo(px, py);
            else happyEyePath.lineTo(px, py);
        }
        canvas.drawPath(happyEyePath, facePaint);
    }

    private void drawFourPointStar(Canvas c, float cx, float cy, float r, Paint p) {
        detailPath.reset();
        detailPath.moveTo(cx, cy - r);
        detailPath.lineTo(cx + r * 0.28f, cy - r * 0.28f);
        detailPath.lineTo(cx + r, cy);
        detailPath.lineTo(cx + r * 0.28f, cy + r * 0.28f);
        detailPath.lineTo(cx, cy + r);
        detailPath.lineTo(cx - r * 0.28f, cy + r * 0.28f);
        detailPath.lineTo(cx - r, cy);
        detailPath.lineTo(cx - r * 0.28f, cy - r * 0.28f);
        detailPath.close();
        c.drawPath(detailPath, p);
    }

    private void drawMiniHeart(Canvas c, float cx, float cy, float r, Paint p) {
        detailPath.reset();
        detailPath.moveTo(cx, cy + r * 0.85f);
        detailPath.cubicTo(cx - r * 1.35f, cy + r * 0.05f, cx - r * 1.15f, cy - r * 0.95f, cx, cy - r * 0.28f);
        detailPath.cubicTo(cx + r * 1.15f, cy - r * 0.95f, cx + r * 1.35f, cy + r * 0.05f, cx, cy + r * 0.85f);
        detailPath.close();
        c.drawPath(detailPath, p);
    }

    // ==================== 6 Secret Room Decor Canvas Renderers ====================

    private void drawRoomDecorBack(Canvas c, int w, int h, float cx, float cy, float unit, int[] th) {
        // 1. Cyber RGB Gaming Chair directly behind pet (bit 5)
        if ((roomDecorMask & FunArcadeManager.DECOR_GAMING_CHAIR) != 0) {
            c.save();
            c.translate(decorOffsetX[5] * w, decorOffsetY[5] * h);
            float cw = unit * (widgetShowcaseMode ? 0.40f : 0.48f);
            float ch = unit * (widgetShowcaseMode ? 0.50f : 0.62f);
            float cl = cx - cw * 0.5f;
            float ct = cy - ch * 0.52f;
            float cr = cx + cw * 0.5f;
            float cb = cy + ch * 0.48f;
            visorRect.set(cl, ct, cr, cb);
            bgDetailPaint.setColor(0xCC0F172A);
            c.drawRoundRect(visorRect, unit * 0.08f, unit * 0.08f, bgDetailPaint);
            // Smooth RGB cyan <-> magenta breathing side edge rails (exact 2x integer phase)
            float rgbT = 0.5f + 0.5f * (float) Math.sin(phase * 2f);
            int rr = (int) (56 + (217 - 56) * rgbT);
            int gg = (int) (189 + (70 - 189) * rgbT);
            int bb = (int) (248 + (239 - 248) * rgbT);
            bgStrokePaint.setColor(Color.argb(200, rr, gg, bb));
            bgStrokePaint.setStrokeWidth(Math.max(dpf(1.6f), unit * 0.015f));
            c.drawRoundRect(visorRect, unit * 0.08f, unit * 0.08f, bgStrokePaint);
            // Headrest cushion pill
            visorRect.set(cx - cw * 0.28f, ct + ch * 0.07f, cx + cw * 0.28f, ct + ch * 0.20f);
            bgDetailPaint.setColor(0xEE1E293B);
            c.drawRoundRect(visorRect, unit * 0.03f, unit * 0.03f, bgDetailPaint);
            c.restore();
        }

        // 2. Upper-left Golden Trophy Shelf (bit 2, stays left-top, clear of widget battery pill!)
        if ((roomDecorMask & FunArcadeManager.DECOR_TROPHY_SHELF) != 0) {
            c.save();
            c.translate(decorOffsetX[2] * w, decorOffsetY[2] * h);
            float sl = w * 0.05f;
            float sr = w * (widgetShowcaseMode ? 0.34f : 0.26f);
            float sy = h * (widgetShowcaseMode ? 0.22f : 0.28f);
            float sc = widgetShowcaseMode ? 0.72f : 1.0f;
            visorRect.set(sl, sy, sr, sy + dpf(4.5f * sc));
            bgDetailPaint.setColor(0xCC334155);
            c.drawRoundRect(visorRect, dpf(2f), dpf(2f), bgDetailPaint);
            // Golden cup
            float tx = sl + (sr - sl) * 0.36f;
            float ty = sy - dpf(14f * sc);
            orbPaint.setColor(0xFFFACC15);
            visorRect.set(tx - dpf(7f * sc), ty, tx + dpf(7f * sc), ty + dpf(10f * sc));
            c.drawRoundRect(visorRect, dpf(3f * sc), dpf(5f * sc), orbPaint);
            c.drawRect(tx - dpf(1.8f * sc), ty + dpf(9.5f * sc), tx + dpf(1.8f * sc), sy, orbPaint);
            c.drawRect(tx - dpf(5.5f * sc), sy - dpf(2.2f * sc), tx + dpf(5.5f * sc), sy, orbPaint);
            // Silver star medal next to cup
            float mx = sl + (sr - sl) * 0.74f;
            orbPaint.setColor(0xFF93C5FD);
            drawFourPointStar(c, mx, sy - dpf(7.5f * sc), dpf(6.5f * sc), orbPaint);
            c.restore();
        }

        // 3. Glowing EE Neon Sign (bit 1, shifted below battery chip on widget so it is always clearly visible!)
        if ((roomDecorMask & FunArcadeManager.DECOR_NEON_SIGN) != 0) {
            c.save();
            c.translate(decorOffsetX[1] * w, decorOffsetY[1] * h);
            float nl = w * (widgetShowcaseMode ? 0.64f : 0.73f);
            float nr = w * (widgetShowcaseMode ? 0.95f : 0.94f);
            float nt = h * (widgetShowcaseMode ? 0.24f : 0.14f);
            float nb = h * (widgetShowcaseMode ? 0.38f : 0.28f);
            float pulse = 0.72f + 0.28f * (float) Math.sin(phase * 2f);
            visorRect.set(nl, nt, nr, nb);
            bgDetailPaint.setColor(0xBB090D20);
            c.drawRoundRect(visorRect, dpf(7f), dpf(7f), bgDetailPaint);
            bgStrokePaint.setColor(Color.argb((int) (235 * pulse), 56, 189, 248));
            bgStrokePaint.setStrokeWidth(Math.max(dpf(1.2f), (nb - nt) * 0.06f));
            c.drawRoundRect(visorRect, dpf(7f), dpf(7f), bgStrokePaint);
            // Glowing yellow mini bolt + twin neon bars ("EE"), strictly clamped to inner box width
            float midX = (nl + nr) * 0.5f;
            float midY = (nt + nb) * 0.5f;
            float bs = Math.min((nb - nt) * 0.30f, (nr - nl) / 5.2f);
            boltPath.reset();
            boltPath.moveTo(midX - bs * 1.4f, midY - bs * 0.9f);
            boltPath.lineTo(midX - bs * 2.1f, midY + bs * 0.1f);
            boltPath.lineTo(midX - bs * 1.6f, midY + bs * 0.1f);
            boltPath.lineTo(midX - bs * 1.8f, midY + bs * 0.95f);
            boltPath.lineTo(midX - bs * 1.0f, midY - bs * 0.1f);
            boltPath.lineTo(midX - bs * 1.5f, midY - bs * 0.1f);
            boltPath.close();
            orbPaint.setColor(Color.argb((int) (250 * pulse), 250, 204, 21));
            c.drawPath(boltPath, orbPaint);
            // Stylized neon "EE" lines
            bgStrokePaint.setColor(Color.argb((int) (245 * pulse), 244, 114, 182));
            bgStrokePaint.setStrokeWidth(Math.max(dpf(1.1f), bs * 0.24f));
            for (int eIdx = 0; eIdx < 2; eIdx++) {
                float ex = midX + bs * (0.10f + eIdx * 1.25f);
                c.drawLine(ex, midY - bs * 0.62f, ex, midY + bs * 0.62f, bgStrokePaint);
                c.drawLine(ex, midY - bs * 0.62f, ex + bs * 0.80f, midY - bs * 0.62f, bgStrokePaint);
                c.drawLine(ex, midY, ex + bs * 0.65f, midY, bgStrokePaint);
                c.drawLine(ex, midY + bs * 0.62f, ex + bs * 0.80f, midY + bs * 0.62f, bgStrokePaint);
            }
            c.restore();
        }

        // 4. Left-Back Floating Superconducting Plasma Crystal Pillar (bit 4)
        if ((roomDecorMask & FunArcadeManager.DECOR_ENERGY_CRYSTAL) != 0) {
            c.save();
            c.translate(decorOffsetX[4] * w, decorOffsetY[4] * h);
            float kx = w * (widgetShowcaseMode ? 0.13f : 0.17f);
            float ky = h * (widgetShowcaseMode ? 0.45f : 0.51f) + (float) Math.sin(phase * 2f) * dpf(widgetShowcaseMode ? 3f : 4.5f);
            float kw = dpf(widgetShowcaseMode ? 8.5f : 11f);
            float kh = dpf(widgetShowcaseMode ? 18f : 24f);
            scenePath.reset();
            scenePath.moveTo(kx, ky - kh * 0.55f);
            scenePath.lineTo(kx + kw * 0.55f, ky - kh * 0.15f);
            scenePath.lineTo(kx + kw * 0.45f, ky + kh * 0.35f);
            scenePath.lineTo(kx, ky + kh * 0.58f);
            scenePath.lineTo(kx - kw * 0.45f, ky + kh * 0.35f);
            scenePath.lineTo(kx - kw * 0.55f, ky - kh * 0.15f);
            scenePath.close();
            orbPaint.setColor(0xBB38BDF8);
            c.drawPath(scenePath, orbPaint);
            bgStrokePaint.setColor(0xEEBAE6FD);
            bgStrokePaint.setStrokeWidth(dpf(1.1f));
            c.drawPath(scenePath, bgStrokePaint);
            orbPaint.setColor(0xFFFDE047);
            c.drawCircle(kx, ky, dpf(widgetShowcaseMode ? 1.8f : 2.4f), orbPaint);
            c.restore();
        }
    }

    private void drawRoomDecorFront(Canvas c, int w, int h, float unit) {
        // 5. Left Foreground Digital Oscilloscope Lab Bench (bit 0)
        if ((roomDecorMask & FunArcadeManager.DECOR_OSCILLOSCOPE) != 0) {
            c.save();
            c.translate(decorOffsetX[0] * w, decorOffsetY[0] * h);
            float ol = w * 0.045f;
            float or = w * (widgetShowcaseMode ? 0.33f : 0.245f);
            float ot = h * (widgetShowcaseMode ? 0.62f : 0.70f);
            float ob = h * (widgetShowcaseMode ? 0.79f : 0.90f);
            float ow = Math.max(1f, or - ol);
            float oh = Math.max(1f, ob - ot);

            visorRect.set(ol, ot, or, ob);
            bgDetailPaint.setColor(0xE81E293B);
            c.drawRoundRect(visorRect, Math.min(dpf(7f), oh * 0.22f), Math.min(dpf(7f), oh * 0.22f), bgDetailPaint);
            bgStrokePaint.setColor(0x9994A3B8);
            bgStrokePaint.setStrokeWidth(dpf(1.1f));
            c.drawRoundRect(visorRect, Math.min(dpf(7f), oh * 0.22f), Math.min(dpf(7f), oh * 0.22f), bgStrokePaint);

            // Proportional Phosphor CRT screen (never inverts on narrow views!)
            float sl = ol + ow * 0.09f;
            float sr = or - ow * 0.29f;
            float st = ot + oh * 0.14f;
            float sb = ob - oh * 0.14f;
            if (sr > sl + 2f && sb > st + 2f) {
                visorRect.set(sl, st, sr, sb);
                bgDetailPaint.setColor(0xFF042F2E);
                c.drawRoundRect(visorRect, Math.min(dpf(4f), oh * 0.12f), Math.min(dpf(4f), oh * 0.12f), bgDetailPaint);

                // Live scrolling sine wave (exact integer 2x phase for seamless wrap!)
                scenePath.reset();
                int pts = 14;
                float padX = (sr - sl) * 0.08f;
                float waveW = Math.max(1f, (sr - sl) - padX * 2f);
                float midY = (st + sb) * 0.5f;
                float amp = (sb - st) * 0.32f;
                for (int i = 0; i <= pts; i++) {
                    float f = i / (float) pts;
                    float px = sl + padX + f * waveW;
                    float py = midY + (float) Math.sin(f * Math.PI * 2.0 + phase * 2.0) * amp;
                    if (i == 0) scenePath.moveTo(px, py);
                    else scenePath.lineTo(px, py);
                }
                bgStrokePaint.setColor(0xFF34D399);
                bgStrokePaint.setStrokeWidth(Math.max(dpf(1.2f), oh * 0.06f));
                c.drawPath(scenePath, bgStrokePaint);
            }

            // 2 tiny rotary knobs on right panel
            float kx = or - ow * 0.145f;
            float kr = Math.max(dpf(1.4f), Math.min(dpf(2.6f), ow * 0.06f));
            orbPaint.setColor(0xFF38BDF8);
            c.drawCircle(kx, ot + oh * 0.34f, kr, orbPaint);
            orbPaint.setColor(0xFFFACC15);
            c.drawCircle(kx, ot + oh * 0.68f, kr, orbPaint);
            c.restore();
        }

        // 6. Right Foreground Cyber Christmas Tree (bit 3)
        if ((roomDecorMask & FunArcadeManager.DECOR_XMAS_TREE) != 0) {
            c.save();
            c.translate(decorOffsetX[3] * w, decorOffsetY[3] * h);
            float tx = w * (widgetShowcaseMode ? 0.85f : 0.86f);
            float baseY = h * (widgetShowcaseMode ? 0.79f : 0.90f);
            float treeH = h * (widgetShowcaseMode ? 0.24f : 0.30f);
            float treeW = w * (widgetShowcaseMode ? 0.22f : 0.14f);
            float trunkH = treeH * 0.14f;
            float trunkHalfW = Math.max(dpf(1.8f), treeW * 0.10f);
            // Trunk
            bgDetailPaint.setColor(0xFF78350F);
            c.drawRect(tx - trunkHalfW, baseY - trunkH, tx + trunkHalfW, baseY, bgDetailPaint);
            // 3 pine tiers
            for (int tier = 0; tier < 3; tier++) {
                float tierBot = baseY - trunkH * 0.85f - tier * (treeH * 0.25f);
                float tierTop = tierBot - treeH * 0.40f;
                float halfW = treeW * (0.56f - tier * 0.12f);
                scenePath.reset();
                scenePath.moveTo(tx, tierTop);
                scenePath.lineTo(tx + halfW, tierBot);
                scenePath.lineTo(tx - halfW, tierBot);
                scenePath.close();
                bgDetailPaint.setColor(tier == 0 ? 0xFF047857 : (tier == 1 ? 0xFF059669 : 0xFF10B981));
                c.drawPath(scenePath, bgDetailPaint);
            }
            // Top glowing star
            float starY = baseY - trunkH * 0.85f - treeH * 0.90f;
            orbPaint.setColor(0xFFFDE047);
            drawFourPointStar(c, tx, starY, Math.max(dpf(3.2f), treeW * 0.16f), orbPaint);
            // Twinkling LED ornaments (zero allocation using static arrays + exact 3x integer phase)
            float ledR = Math.max(dpf(1.4f), treeW * 0.06f);
            for (int i = 0; i < XMAS_LED_COORDS.length; i++) {
                float blink = 0.55f + 0.45f * (float) Math.sin(phase * 3f + i * 1.57f);
                int col = XMAS_LED_COLORS[i];
                orbPaint.setColor(Color.argb((int) (255 * blink), Color.red(col), Color.green(col), Color.blue(col)));
                c.drawCircle(tx + treeW * XMAS_LED_COORDS[i][0],
                        baseY - trunkH * 0.85f - treeH * XMAS_LED_COORDS[i][1], ledR, orbPaint);
            }
            c.restore();
        }
    }

    // ==================== #13 Secret Room Wall/Floor Material Themes ====================

    private void drawRoomThemeOverlay(Canvas c, int w, int h) {
        float floorY = h * 0.72f;
        int wallTint;
        int floorTint;
        int lineCol;
        if (roomThemeId == 1) { // 曜石黑金室
            wallTint = 0x550A0A0E;
            floorTint = 0x8814120E;
            lineCol = 0x66FACC15;
        } else if (roomThemeId == 2) { // 駭客矩陣房
            wallTint = 0x55041B14;
            floorTint = 0x88032319;
            lineCol = 0x6634D399;
        } else { // 量子紫晶殿
            wallTint = 0x55180B2C;
            floorTint = 0x88240E3D;
            lineCol = 0x66C084FC;
        }
        bgDetailPaint.setColor(wallTint);
        c.drawRect(0f, 0f, w, floorY, bgDetailPaint);
        bgDetailPaint.setColor(floorTint);
        c.drawRect(0f, floorY, w, h, bgDetailPaint);

        // Perspective grid floor lines + horizon molding
        bgStrokePaint.setColor(lineCol);
        bgStrokePaint.setStrokeWidth(dpf(1.4f));
        c.drawLine(0f, floorY, w, floorY, bgStrokePaint);
        bgStrokePaint.setStrokeWidth(dpf(0.9f));
        for (int i = -4; i <= 4; i++) {
            float topX = w * 0.5f + i * (w * 0.09f);
            float botX = w * 0.5f + i * (w * 0.22f);
            c.drawLine(topX, floorY, botX, h, bgStrokePaint);
        }
        float midFloor = floorY + (h - floorY) * 0.42f;
        c.drawLine(0f, midFloor, w, midFloor, bgStrokePaint);
    }

    // ==================== #12 Interactive Tap Skill VFX ====================

    private void drawEquippedSkillVfx(Canvas c, float cx, float cy, float unit,
                                      float burst, float alphaFrac, int skillId) {
        int a = Math.max(0, Math.min(255, (int) (245 * alphaFrac)));
        if (skillId == PetPowerupManager.SKILL_EMP_WAVE) {
            float r1 = unit * (0.18f + 0.36f * burst);
            float r2 = unit * (0.10f + 0.26f * burst);
            haloPaint.setColor(Color.argb(a, 34, 211, 238));
            haloPaint.setStrokeWidth(Math.max(dpf(2.4f), unit * 0.026f * alphaFrac));
            c.drawCircle(cx, cy, r1, haloPaint);
            haloPaint.setColor(Color.argb((int) (a * 0.78f), 125, 211, 252));
            haloPaint.setStrokeWidth(Math.max(dpf(1.4f), unit * 0.015f * alphaFrac));
            c.drawCircle(cx, cy, r2, haloPaint);
            haloPaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
        } else if (skillId == PetPowerupManager.SKILL_THUNDER_SLASH) {
            float reach = unit * (0.28f + 0.22f * burst);
            sparkPaint.setStrokeWidth(Math.max(dpf(3.0f), unit * 0.032f * alphaFrac));
            sparkPaint.setColor(Color.argb(a, 254, 240, 138));
            c.drawLine(cx - reach, cy - reach * 0.65f, cx + reach, cy + reach * 0.65f, sparkPaint);
            sparkPaint.setColor(Color.argb(a, 255, 255, 255));
            sparkPaint.setStrokeWidth(Math.max(dpf(1.6f), unit * 0.014f * alphaFrac));
            c.drawLine(cx + reach * 0.85f, cy - reach * 0.65f, cx - reach * 0.85f, cy + reach * 0.65f, sparkPaint);
            sparkPaint.setAlpha(255);
        } else if (skillId == PetPowerupManager.SKILL_OVERCLOCK_NOVA) {
            float r = unit * (0.14f + 0.34f * burst);
            orbPaint.setColor(Color.argb((int) (a * 0.35f), 239, 68, 68));
            c.drawCircle(cx, cy, r, orbPaint);
            haloPaint.setColor(Color.argb(a, 250, 204, 21));
            haloPaint.setStrokeWidth(Math.max(dpf(2.4f), unit * 0.025f * alphaFrac));
            c.drawCircle(cx, cy, r * 0.85f, haloPaint);
            float ray = r * 1.25f;
            sparkPaint.setColor(Color.argb(a, 253, 224, 71));
            sparkPaint.setStrokeWidth(Math.max(dpf(2.0f), unit * 0.020f * alphaFrac));
            c.drawLine(cx - ray, cy, cx + ray, cy, sparkPaint);
            c.drawLine(cx, cy - ray, cx, cy + ray, sparkPaint);
            sparkPaint.setAlpha(255);
            haloPaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
        } else if (skillId == PetPowerupManager.SKILL_ASTRAL_STORM) {
            float ringR = unit * (0.24f + 0.24f * burst);
            haloPaint.setColor(Color.argb(a, 250, 204, 21));
            haloPaint.setStrokeWidth(Math.max(dpf(2.0f), unit * 0.018f));
            c.drawCircle(cx, cy, ringR, haloPaint);
            // 8-point astral star spikes + falling pillar
            sparkPaint.setStrokeWidth(Math.max(dpf(1.8f), unit * 0.016f));
            sparkPaint.setColor(Color.argb(a, 254, 240, 138));
            for (int i = 0; i < 8; i++) {
                double ang = (i * Math.PI / 4.0) + burst * 1.2f;
                float cos = (float) Math.cos(ang);
                float sin = (float) Math.sin(ang);
                c.drawLine(cx + cos * ringR * 0.45f, cy + sin * ringR * 0.45f,
                        cx + cos * ringR * 1.08f, cy + sin * ringR * 1.08f, sparkPaint);
                float sx = cx + cos * ringR * 1.15f;
                float sy = cy + sin * ringR * 1.15f;
                orbPaint.setColor(i % 2 == 0 ? Color.argb(a, 250, 204, 21) : Color.argb(a, 192, 132, 252));
                drawFourPointStar(c, sx, sy, unit * 0.032f * alphaFrac, orbPaint);
            }
            sparkPaint.setColor(Color.argb((int) (a * 0.85f), 255, 255, 255));
            sparkPaint.setStrokeWidth(Math.max(dpf(3.2f), unit * 0.028f * alphaFrac));
            c.drawLine(cx, cy - unit * 0.48f, cx, cy + unit * 0.22f, sparkPaint);
            sparkPaint.setAlpha(255);
            haloPaint.setStrokeWidth(Math.max(dpf(1.5f), unit * 0.013f));
        }
    }

    private float dpf(float value) {
        if (dpfScaleOverride > 0f) {
            return value * dpfScaleOverride;
        }
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
