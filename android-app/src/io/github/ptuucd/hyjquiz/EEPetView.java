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
 * Custom 60fps Canvas animated EE Lightning Pet ("EE 電寶"):
 * - Seamless glowing rounded electric battery spirit with floating idle bob & blinking expressive eyes
 * - Live liquid energy fill gauge inside its body reflecting current charge %
 * - 5 visually distinct evolution forms:
 *     Lv.1 微電火花  - Core battery spirit
 *     Lv.2 閃電學徒  - Orbiting spark orb + cap antenna spark
 *     Lv.3 高壓工程師 - Golden lightning crown + orbiting spark
 *     Lv.4 超載電能體 - Twin electric lightning wings + golden crown
 *     Lv.5 電機雷神  - Jeweled Thunder God crown + orbital thunder halo + twin wings + dual orbs
 * - Spring bounce & golden spark burst when tapped!
 */
public class EEPetView extends View {

    public interface OnPetTapListener {
        void onPetTapped();
    }

    private final Paint auraPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bodyBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint chargePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cheekPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boltPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crownPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF bodyRect = new RectF();
    private final RectF chargeRect = new RectF();
    private final RectF capRect = new RectF();
    private final RectF smileRect = new RectF();
    private final Path boltPath = new Path();
    private final Path crownPath = new Path();
    private final Path wingPath = new Path();
    private final Path happyEyePath = new Path();

    private ValueAnimator idleAnim;
    private float phase = 0f;
    private float tapBounce = 0f;

    private int batteryPercent = 65;
    private int level = 1;
    private boolean darkMode = false;
    private OnPetTapListener tapListener;

    private static final float[] SPARK_ANGLES = {
            -2.6f, -1.9f, -1.1f, -0.4f, 0.35f, 1.0f, 2.1f, 2.8f
    };

    public EEPetView(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);

        shadowPaint.setColor(Color.argb(42, 15, 23, 42));
        bodyBorderPaint.setStyle(Paint.Style.STROKE);
        bodyBorderPaint.setStrokeWidth(dpf(2.6f));

        facePaint.setStyle(Paint.Style.FILL);
        facePaint.setStrokeCap(Paint.Cap.ROUND);
        facePaint.setStrokeWidth(dpf(2.6f));

        cheekPaint.setColor(Color.argb(115, 251, 113, 133));
        boltPaint.setStyle(Paint.Style.FILL);
        sparkPaint.setStyle(Paint.Style.STROKE);
        sparkPaint.setStrokeCap(Paint.Cap.ROUND);
        sparkPaint.setStrokeWidth(dpf(2.5f));
        crownPaint.setStyle(Paint.Style.FILL);

        wingPaint.setStyle(Paint.Style.STROKE);
        wingPaint.setStrokeCap(Paint.Cap.ROUND);
        wingPaint.setStrokeJoin(Paint.Join.ROUND);
        wingPaint.setStrokeWidth(dpf(3.0f));

        haloPaint.setStyle(Paint.Style.STROKE);
        haloPaint.setStrokeWidth(dpf(2.2f));
        orbPaint.setStyle(Paint.Style.FILL);

        setOnClickListener(v -> {
            tapBounce = 1.0f;
            try {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            } catch (Throwable ignored) {
            }
            if (tapListener != null) {
                tapListener.onPetTapped();
            }
        });
    }

    public void setOnPetTapListener(OnPetTapListener listener) {
        this.tapListener = listener;
    }

    public void updateState(EEPetManager.PetState state, boolean dark) {
        updateState(state, dark, state != null ? state.level : 1);
    }

    public void updateState(EEPetManager.PetState state, boolean dark, int displayLevel) {
        if (state != null) {
            this.batteryPercent = state.batteryPercent;
        }
        this.level = Math.max(1, Math.min(5, displayLevel));
        this.darkMode = dark;
        updateShaders(getWidth(), getHeight());
        invalidate();
    }

    public void triggerCelebration() {
        tapBounce = 1.0f;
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

    private void updateShaders(int w, int h) {
        if (w <= 0 || h <= 0) return;
        float cx = w * 0.5f;
        float cy = h * 0.54f;
        float r = Math.min(w, h) * 0.49f;

        // Same-RGB 3-stop radial falloff eliminates any muddy or hard outer halo ring
        int rgb;
        if (level >= 5 || batteryPercent >= 80) {
            rgb = Color.rgb(250, 204, 21); // Golden thunder glow
        } else if (batteryPercent < 30) {
            rgb = Color.rgb(148, 163, 184); // Sleepy slate glow
        } else {
            rgb = Color.rgb(56, 189, 248); // Electric cyan glow
        }
        int rC = Color.red(rgb), gC = Color.green(rgb), bC = Color.blue(rgb);
        int coreA = batteryPercent < 30 ? 55 : (level >= 5 ? 115 : 95);
        int midA = coreA / 3;
        auraPaint.setShader(new RadialGradient(
                cx, cy, r,
                new int[]{Color.argb(coreA, rC, gC, bC), Color.argb(midA, rC, gC, bC), Color.argb(0, rC, gC, bC)},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP
        ));

        bodyPaint.setShader(new LinearGradient(
                cx - r * 0.5f, cy - r * 0.5f,
                cx + r * 0.5f, cy + r * 0.6f,
                darkMode
                        ? new int[]{Color.parseColor("#1E293B"), Color.parseColor("#0F172A")}
                        : new int[]{Color.parseColor("#FFFFFF"), Color.parseColor("#E2E8F0")},
                null,
                Shader.TileMode.CLAMP
        ));

        int chargeTop = batteryPercent >= 80
                ? Color.parseColor("#FACC15")
                : (batteryPercent < 30 ? Color.parseColor("#F87171") : Color.parseColor("#38BDF8"));
        int chargeBot = batteryPercent >= 80
                ? Color.parseColor("#F59E0B")
                : (batteryPercent < 30 ? Color.parseColor("#EF4444") : Color.parseColor("#2563EB"));
        chargePaint.setShader(new LinearGradient(
                0f, cy - r * 0.4f, 0f, cy + r * 0.55f,
                new int[]{chargeTop, chargeBot},
                null,
                Shader.TileMode.CLAMP
        ));

        capPaint.setColor(Color.parseColor(batteryPercent >= 80 || level >= 3 ? "#FACC15" : "#60A5FA"));
        bodyBorderPaint.setColor(level >= 5
                ? Color.parseColor("#FDE047")
                : (batteryPercent >= 80
                ? Color.parseColor("#FACC15")
                : (darkMode ? Color.parseColor("#60A5FA") : Color.parseColor("#2563EB"))));
        boltPaint.setColor(Color.parseColor("#FEF08A"));
        crownPaint.setColor(Color.parseColor("#FACC15"));
        wingPaint.setColor(level >= 5 ? Color.parseColor("#FACC15") : Color.parseColor("#38BDF8"));
        haloPaint.setColor(Color.argb(150, 250, 204, 21));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float cy = h * 0.54f;
        float unit = Math.min(w, h);

        // Idle gentle float + tap elastic pop
        float bob = (float) Math.sin(phase) * dpf(4.5f);
        float bounceScaleX = 1f + (float) Math.sin(tapBounce * Math.PI * 2.5f) * 0.14f * tapBounce;
        float bounceScaleY = 1f - (float) Math.sin(tapBounce * Math.PI * 2.5f) * 0.12f * tapBounce;
        float bounceLift = -tapBounce * dpf(10f);

        // 1. Seamless Electric Aura Halo
        canvas.drawCircle(cx, cy, unit * 0.49f, auraPaint);

        // Lv.5 Thunder God Outer Energy Ring
        if (level >= 5) {
            float ringR = unit * (0.37f + 0.015f * (float) Math.sin(phase * 2f));
            haloPaint.setAlpha(135 + (int) (45 * Math.sin(phase * 2f)));
            canvas.drawCircle(cx, cy + bob * 0.5f, ringR, haloPaint);
        }

        // 2. Soft ground shadow
        float shadowW = unit * 0.27f * (1f - (bob / dpf(30f)));
        canvas.drawOval(cx - shadowW, cy + unit * 0.34f, cx + shadowW, cy + unit * 0.40f, shadowPaint);

        // 3. Pet Body Transform
        canvas.save();
        canvas.translate(0f, bob + bounceLift);
        canvas.scale(bounceScaleX, bounceScaleY, cx, cy);

        float bw = unit * 0.44f;
        float bh = unit * 0.52f;
        float left = cx - bw * 0.5f;
        float top = cy - bh * 0.5f;
        float right = cx + bw * 0.5f;
        float bottom = cy + bh * 0.5f;
        float bodyRadius = bw * 0.28f;

        // Lv.4+ Twin Crackling Electric Lightning Wings flanking the body
        if (level >= 4) {
            drawLightningWing(canvas, left - dpf(4f), cy, -1f, bw * 0.26f);
            drawLightningWing(canvas, right + dpf(4f), cy, 1f, bw * 0.26f);
        }

        // Top battery terminal cap
        float capW = bw * 0.36f;
        float capH = bh * 0.10f;
        capRect.set(cx - capW * 0.5f, top - capH * 0.85f, cx + capW * 0.5f, top + capH * 0.3f);
        canvas.drawRoundRect(capRect, dpf(6f), dpf(6f), capPaint);

        // Lv.2 Antenna Spark above cap (before crown unlocks at Lv.3)
        if (level == 2) {
            float tipY = top - capH * 1.15f;
            float pulse = 0.75f + 0.25f * (float) Math.sin(phase * 3f);
            sparkPaint.setColor(Color.parseColor("#38BDF8"));
            sparkPaint.setAlpha(230);
            canvas.drawLine(cx, tipY, cx, tipY - dpf(9f) * pulse, sparkPaint);
            canvas.drawLine(cx - dpf(7f) * pulse, tipY - dpf(3f), cx - dpf(13f) * pulse, tipY - dpf(9f) * pulse, sparkPaint);
            canvas.drawLine(cx + dpf(7f) * pulse, tipY - dpf(3f), cx + dpf(13f) * pulse, tipY - dpf(9f) * pulse, sparkPaint);
        }

        // Lv.3+ Golden Evolution Crown (Lv.5 adds glowing thunder gem!)
        if (level >= 3) {
            crownPath.reset();
            float crY = top - capH * 0.85f;
            float crW = bw * (level >= 5 ? 0.42f : 0.35f);
            float crH = bh * (level >= 5 ? 0.17f : 0.14f);
            crownPath.moveTo(cx - crW * 0.5f, crY);
            crownPath.lineTo(cx - crW * 0.44f, crY - crH * 0.82f);
            crownPath.lineTo(cx - crW * 0.16f, crY - crH * 0.36f);
            crownPath.lineTo(cx, crY - crH);
            crownPath.lineTo(cx + crW * 0.16f, crY - crH * 0.36f);
            crownPath.lineTo(cx + crW * 0.44f, crY - crH * 0.82f);
            crownPath.lineTo(cx + crW * 0.5f, crY);
            crownPath.close();
            canvas.drawPath(crownPath, crownPaint);

            if (level >= 5) {
                orbPaint.setColor(Color.parseColor("#38BDF8"));
                canvas.drawCircle(cx, crY - crH * 0.32f, dpf(3.5f), orbPaint);
            }
        }

        // Main rounded battery body shell
        bodyRect.set(left, top, right, bottom);
        canvas.drawRoundRect(bodyRect, bodyRadius, bodyRadius, bodyPaint);

        // Inner liquid charge meter fill (clipped cleanly to body shape)
        float pad = dpf(4.5f);
        float fillFrac = Math.max(0.14f, Math.min(1f, batteryPercent / 100f));
        float innerH = (bottom - top) - pad * 2f;
        float fillTop = (bottom - pad) - innerH * fillFrac;
        chargeRect.set(left + pad, fillTop, right - pad, bottom - pad);
        float chargeCorner = Math.min(bodyRadius * 0.72f, (chargeRect.height()) * 0.45f);
        canvas.drawRoundRect(chargeRect, chargeCorner, chargeCorner, chargePaint);

        // Outer luminous rim border
        canvas.drawRoundRect(bodyRect, bodyRadius, bodyRadius, bodyBorderPaint);

        // Mini glowing lightning mark on chest
        float bCx = cx;
        float bCy = bottom - bh * 0.22f;
        float bS = bw * 0.16f;
        boltPath.reset();
        boltPath.moveTo(bCx + bS * 0.25f, bCy - bS * 0.95f);
        boltPath.lineTo(bCx - bS * 0.55f, bCy + bS * 0.10f);
        boltPath.lineTo(bCx - bS * 0.05f, bCy + bS * 0.10f);
        boltPath.lineTo(bCx - bS * 0.28f, bCy + bS * 0.95f);
        boltPath.lineTo(bCx + bS * 0.55f, bCy - bS * 0.12f);
        boltPath.lineTo(bCx + bS * 0.06f, bCy - bS * 0.12f);
        boltPath.close();
        canvas.drawPath(boltPath, boltPaint);

        // Expressive face (eyes sit at 62% from bottom -> high contrast whether over fill or shell)
        int faceColor = (batteryPercent >= 68) ? Color.parseColor("#0F172A")
                : (darkMode ? Color.WHITE : Color.parseColor("#0F172A"));
        facePaint.setColor(faceColor);
        float eyeY = top + bh * 0.38f;
        float eyeOffsetX = bw * 0.18f;
        float eyeR = bw * 0.055f;
        boolean blinking = (phase > 5.95f);

        if (tapBounce > 0.25f) {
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
            canvas.drawCircle(cx - eyeOffsetX - eyeR * 0.28f, eyeY - eyeR * 0.28f, eyeR * 0.32f, facePaint);
            canvas.drawCircle(cx + eyeOffsetX - eyeR * 0.28f, eyeY - eyeR * 0.28f, eyeR * 0.32f, facePaint);
            facePaint.setColor(faceColor);
        }

        // Rosy cheeks
        canvas.drawCircle(cx - eyeOffsetX * 1.45f, eyeY + eyeR * 1.6f, eyeR * 0.9f, cheekPaint);
        canvas.drawCircle(cx + eyeOffsetX * 1.45f, eyeY + eyeR * 1.6f, eyeR * 0.9f, cheekPaint);

        // Mouth
        facePaint.setStyle(Paint.Style.STROKE);
        float mouthY = eyeY + eyeR * 1.4f;
        if (batteryPercent < 30 && tapBounce <= 0.2f) {
            canvas.drawLine(cx - eyeR * 0.8f, mouthY + eyeR * 0.5f, cx + eyeR * 0.8f, mouthY + eyeR * 0.5f, facePaint);
        } else {
            smileRect.set(cx - eyeR * 1.1f, mouthY - eyeR * 0.5f, cx + eyeR * 1.1f, mouthY + eyeR * 1.1f);
            canvas.drawArc(smileRect, 15f, 150f, false, facePaint);
        }

        canvas.restore();

        // 4. Orbiting Electric Spark Orbs (Lv.2+ gets 1 orb, Lv.5 gets dual opposite orbs!)
        if (level >= 2) {
            float orbitRx = unit * 0.35f;
            float orbitRy = unit * 0.14f;
            float ox1 = cx + (float) Math.cos(phase) * orbitRx;
            float oy1 = cy + bob * 0.4f + (float) Math.sin(phase) * orbitRy;
            orbPaint.setColor(level >= 3 ? Color.parseColor("#FACC15") : Color.parseColor("#38BDF8"));
            canvas.drawCircle(ox1, oy1, dpf(level >= 4 ? 4.8f : 4.0f), orbPaint);

            if (level >= 5) {
                float ox2 = cx + (float) Math.cos(phase + Math.PI) * orbitRx;
                float oy2 = cy + bob * 0.4f + (float) Math.sin(phase + Math.PI) * orbitRy;
                orbPaint.setColor(Color.parseColor("#38BDF8"));
                canvas.drawCircle(ox2, oy2, dpf(4.8f), orbPaint);
            }
        }

        // 5. Tap electric spark burst particles!
        if (tapBounce > 0.04f) {
            float burst = 1f - tapBounce;
            for (int i = 0; i < SPARK_ANGLES.length; i++) {
                float a = SPARK_ANGLES[i];
                float dist = unit * (0.24f + 0.22f * burst);
                float len = dpf(11f) * tapBounce;
                float x1 = cx + (float) Math.cos(a) * dist;
                float y1 = cy + (float) Math.sin(a) * dist;
                float x0 = x1 - (float) Math.cos(a) * len;
                float y0 = y1 - (float) Math.sin(a) * len;
                sparkPaint.setColor(i % 2 == 0 ? Color.parseColor("#FACC15") : Color.parseColor("#38BDF8"));
                sparkPaint.setAlpha((int) (255 * tapBounce));
                canvas.drawLine(x0, y0, x1, y1, sparkPaint);
            }
        }
    }

    private void drawLightningWing(Canvas canvas, float anchorX, float anchorY, float dir, float span) {
        float jitter = (float) Math.sin(phase * 3f) * dpf(2f);
        wingPath.reset();
        wingPath.moveTo(anchorX, anchorY - span * 0.45f);
        wingPath.lineTo(anchorX + dir * span * 0.72f, anchorY - span * 0.85f + jitter);
        wingPath.lineTo(anchorX + dir * span * 0.42f, anchorY - span * 0.05f);
        wingPath.lineTo(anchorX + dir * span * 0.95f, anchorY + span * 0.25f - jitter);
        wingPath.lineTo(anchorX + dir * span * 0.25f, anchorY + span * 0.65f);
        canvas.drawPath(wingPath, wingPaint);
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
