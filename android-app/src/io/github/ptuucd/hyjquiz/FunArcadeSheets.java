package io.github.ptuucd.hyjquiz;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Native Material Glass Bottom Sheets for HYJ Quiz Fun Arcade:
 * 1. Daily EE Exam Fortune Slip (with lifecycle-safe ShakeDetector + async atomic Poster PNG Share)
 *    & 8-Slice Animated Lucky Spin Wheel (spoiler-free spin, unlocks 5 active Widget Skins!)
 * 2. Energy Coin Shop: Pet Snack Shop + Legacy Limited Shop with pre-purchase live preview
 * 3. Weekly EE Boss Raid Arena (smooth weight-based animated HP bar, daily free ultimate,
 *    overdrive strikes, and verified head-admin direct boss attack controls)
 * 4. EE Pet Secret Room Decor Studio (live EEPetView preview + 6 toggleable Canvas furniture items)
 * 5. Home Screen Widget Customizer (7 Skins + 12-frame Live Animated Pet toggle + Fortune ticker)
 */
public final class FunArcadeSheets {

    public static final int TAB_FORTUNE = 0;
    public static final int TAB_WHEEL = 1;
    public static final int SHOP_TAB_SNACKS = 0;
    public static final int SHOP_TAB_LEGACY = 1;

    private static final Map<Activity, Dialog> ACTIVE_SHEETS = new WeakHashMap<>();

    public interface OnSnackFedListener {
        void onSnackFed(String petQuote, boolean leveledUp);
    }

    private FunArcadeSheets() {
    }

    // ==================== Reusable Accelerometer Shake Detector ====================

    public static final class ShakeDetector implements SensorEventListener {
        private static final float SHAKE_THRESHOLD_G = 2.35f;
        private static final long COOLDOWN_MS = 1200L;

        private final SensorManager sensorManager;
        private final Sensor accelerometer;
        private final Runnable onShake;
        private boolean started = false;
        private long lastShakeElapsedMs = 0L;

        public ShakeDetector(Context ctx, Runnable onShake) {
            this.onShake = onShake;
            SensorManager sm = null;
            Sensor acc = null;
            if (ctx != null) {
                try {
                    sm = (SensorManager) ctx.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
                    if (sm != null) {
                        acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
                    }
                } catch (Throwable ignored) {
                }
            }
            this.sensorManager = sm;
            this.accelerometer = acc;
        }

        public boolean start() {
            if (started || sensorManager == null || accelerometer == null) return started;
            try {
                started = sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI);
            } catch (Throwable ignored) {
                started = false;
            }
            return started;
        }

        public void stop() {
            if (!started || sensorManager == null) return;
            try {
                sensorManager.unregisterListener(this);
            } catch (Throwable ignored) {
            }
            started = false;
        }

        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length < 3) return;
            float gx = event.values[0] / SensorManager.GRAVITY_EARTH;
            float gy = event.values[1] / SensorManager.GRAVITY_EARTH;
            float gz = event.values[2] / SensorManager.GRAVITY_EARTH;
            double gForce = Math.sqrt(gx * gx + gy * gy + gz * gz);
            if (gForce >= SHAKE_THRESHOLD_G) {
                long now = SystemClock.elapsedRealtime();
                if (lastShakeElapsedMs == 0L || (now - lastShakeElapsedMs) >= COOLDOWN_MS) {
                    lastShakeElapsedMs = now;
                    if (onShake != null) onShake.run();
                }
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
        }
    }

    // ==================== Custom Animated Canvas Lucky Spin Wheel ====================

    public static final class LuckyWheelView extends View {
        private final Paint slicePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bulbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint centerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hubTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF wheelOval = new RectF();
        private final Path pointerPath = new Path();
        private final Random rng = new Random();

        private float wheelAngle = 0f;
        private boolean spinning = false;
        private ValueAnimator spinAnim;

        public LuckyWheelView(Context context) {
            super(context);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setColor(Color.argb(180, 255, 255, 255));

            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setColor(Color.parseColor("#1E293B"));

            textPaint.setColor(Color.WHITE);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextAlign(Paint.Align.RIGHT);

            hubTextPaint.setColor(Color.parseColor("#0F172A"));
            hubTextPaint.setTextAlign(Paint.Align.CENTER);
            hubTextPaint.setTypeface(Typeface.DEFAULT_BOLD);

            pointerPaint.setStyle(Paint.Style.FILL);
        }

        public boolean isSpinning() {
            return spinning;
        }

        public void cancelAnimation() {
            if (spinAnim != null) {
                spinAnim.cancel();
                spinAnim = null;
            }
            spinning = false;
        }

        @Override
        protected void onDetachedFromWindow() {
            cancelAnimation();
            super.onDetachedFromWindow();
        }

        /**
         * Smoothly spins the 8-slice wheel for ~3.2s so the top 12-o'clock pointer lands squarely
         * inside targetSliceIndex (0..7).
         */
        public void spinToSlice(int targetSliceIndex, Runnable onComplete) {
            cancelAnimation();
            int count = FunArcadeManager.WHEEL_SLICES.length;
            int safeIdx = ((targetSliceIndex % count) + count) % count;
            float sweep = 360f / count;
            float sliceCenter = safeIdx * sweep + sweep * 0.5f;
            float desiredMod = ((270f - sliceCenter) % 360f + 360f) % 360f;
            float jitter = (rng.nextFloat() * 18f) - 9f; // safely inside ±22.5 deg wedge
            float currentMod = ((wheelAngle % 360f) + 360f) % 360f;
            float delta = ((desiredMod + jitter - currentMod) % 360f + 360f) % 360f;
            float endAngle = wheelAngle + 360f * 5f + delta;

            spinning = true;
            final boolean[] canceled = {false};
            spinAnim = ValueAnimator.ofFloat(wheelAngle, endAngle);
            spinAnim.setDuration(3200L);
            spinAnim.setInterpolator(new DecelerateInterpolator(2.8f));
            spinAnim.addUpdateListener(anim -> {
                wheelAngle = (Float) anim.getAnimatedValue();
                invalidate();
            });
            spinAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationCancel(Animator animation) {
                    canceled[0] = true;
                    spinning = false;
                }

                @Override
                public void onAnimationEnd(Animator animation) {
                    spinning = false;
                    if (!canceled[0] && onComplete != null) {
                        onComplete.run();
                    }
                }
            });
            spinAnim.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            float d = getResources().getDisplayMetrics().density;
            float cx = w * 0.5f;
            float topOffset = 10f * d;
            float cy = h * 0.5f + topOffset * 0.35f;
            float maxR = Math.min(w, h - topOffset) * 0.46f;
            float rimWidth = Math.max(8f * d, maxR * 0.095f);
            float wheelR = maxR - rimWidth * 0.55f;
            float hubR = wheelR * 0.20f;

            // 1. Soft Outer Shadow & Golden Rim Ring
            centerPaint.setStyle(Paint.Style.FILL);
            centerPaint.setColor(Color.argb(45, 15, 23, 42));
            canvas.drawCircle(cx, cy + 4f * d, maxR + 3f * d, centerPaint);

            rimPaint.setStrokeWidth(rimWidth);
            rimPaint.setColor(Color.parseColor("#0F172A"));
            canvas.drawCircle(cx, cy, maxR - rimWidth * 0.4f, rimPaint);

            strokePaint.setStrokeWidth(2f * d);
            strokePaint.setColor(Color.parseColor("#FACC15"));
            canvas.drawCircle(cx, cy, maxR, strokePaint);

            // 16 twinkling rim bulbs
            int bulbs = 16;
            float bulbR = Math.max(2.3f * d, rimWidth * 0.24f);
            int phaseTick = Math.abs((int) (wheelAngle / 22f)) % 2;
            for (int i = 0; i < bulbs; i++) {
                double rad = Math.toRadians(i * (360.0 / bulbs));
                float bx = cx + (float) Math.cos(rad) * (maxR - rimWidth * 0.42f);
                float by = cy + (float) Math.sin(rad) * (maxR - rimWidth * 0.42f);
                boolean lit = ((i + phaseTick) % 2 == 0);
                bulbPaint.setColor(lit ? Color.parseColor("#FEF08A") : Color.parseColor("#64748B"));
                canvas.drawCircle(bx, by, bulbR, bulbPaint);
            }

            // 2. Rotating 8 Colored Prize Slices (auto-fit label text so it NEVER overlaps center hub!)
            FunArcadeManager.WheelSlice[] slices = FunArcadeManager.WHEEL_SLICES;
            float sweep = 360f / slices.length;
            wheelOval.set(cx - wheelR, cy - wheelR, cx + wheelR, cy + wheelR);

            canvas.save();
            canvas.rotate(wheelAngle, cx, cy);

            strokePaint.setStrokeWidth(1.6f * d);
            strokePaint.setColor(Color.argb(170, 255, 255, 255));
            float baseTextSize = Math.max(9.5f * d, wheelR * 0.108f);
            float maxLabelW = Math.max(24f * d, (wheelR * 0.89f) - (hubR + 7f * d));

            for (int i = 0; i < slices.length; i++) {
                FunArcadeManager.WheelSlice s = slices[i];
                float startDeg = i * sweep;
                slicePaint.setStyle(Paint.Style.FILL);
                slicePaint.setColor(Color.parseColor(s.colorHex));
                canvas.drawArc(wheelOval, startDeg, sweep, true, slicePaint);
                canvas.drawArc(wheelOval, startDeg, sweep, true, strokePaint);

                textPaint.setTextSize(baseTextSize);
                float measured = textPaint.measureText(s.shortLabel);
                if (measured > maxLabelW && measured > 1f) {
                    textPaint.setTextSize(baseTextSize * (maxLabelW / measured));
                }
                Paint.FontMetrics fm = textPaint.getFontMetrics();
                float textCenterOffset = -(fm.ascent + fm.descent) * 0.5f;

                canvas.save();
                canvas.rotate(startDeg + sweep * 0.5f, cx, cy);
                canvas.drawText(s.shortLabel, cx + wheelR * 0.89f, cy + textCenterOffset, textPaint);
                canvas.restore();
            }
            canvas.restore();

            // 3. Center Electric Medallion Hub
            centerPaint.setColor(Color.parseColor("#0F172A"));
            canvas.drawCircle(cx, cy, hubR + 3f * d, centerPaint);
            centerPaint.setColor(Color.parseColor("#FACC15"));
            canvas.drawCircle(cx, cy, hubR, centerPaint);
            centerPaint.setColor(Color.parseColor("#FEF9C3"));
            canvas.drawCircle(cx, cy, hubR * 0.72f, centerPaint);

            hubTextPaint.setTextSize(hubR * 1.05f);
            Paint.FontMetrics bfm = hubTextPaint.getFontMetrics();
            canvas.drawText("⚡", cx, cy - (bfm.ascent + bfm.descent) * 0.5f, hubTextPaint);

            // 4. Stationary 12-o'clock Golden Crimson Pointer Triangle
            float ptrTop = cy - maxR - 7f * d;
            float ptrTip = cy - wheelR + 12f * d;
            float halfW = 11f * d;
            pointerPath.reset();
            pointerPath.moveTo(cx - halfW, ptrTop);
            pointerPath.lineTo(cx + halfW, ptrTop);
            pointerPath.lineTo(cx, ptrTip);
            pointerPath.close();

            pointerPaint.setColor(Color.parseColor("#EF4444"));
            canvas.drawPath(pointerPath, pointerPaint);
            strokePaint.setStrokeWidth(2f * d);
            strokePaint.setColor(Color.parseColor("#FEF08A"));
            canvas.drawPath(pointerPath, strokePaint);
        }
    }

    // ==================== 1. Fortune Slip + Lucky Spin Wheel Sheet ====================

    public static void showFortuneAndWheelSheet(Activity activity, boolean dark,
                                                int initialTab, Runnable onUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        FunArcadeManager.ensureInitialized(activity);

        final Handler handler = new Handler(Looper.getMainLooper());
        final Dialog sheet = createBottomSheetDialog(activity, dark);
        LinearLayout outerRoot = createSheetRoot(activity, dark);

        final TextView coinPill = createCoinPill(activity, dark);
        outerRoot.addView(createSheetHeader(activity, dark, "🏮 考運靈籤＆幸運轉盤",
                "每日搖出專屬考運靈籤，再轉轉盤收集 4 款限定桌面皮膚！", coinPill));

        // 2-Tab Pill Switcher
        LinearLayout tabRow = new LinearLayout(activity);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 8));

        final TextView tabFortuneBtn = createSegmentButton(activity, "🏮 每日電神靈籤");
        final TextView tabWheelBtn = createSegmentButton(activity, "🎡 幸運簽到轉盤");
        LinearLayout.LayoutParams tLp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tLp1.rightMargin = dp(activity, 8);
        tabRow.addView(tabFortuneBtn, tLp1);
        tabRow.addView(tabWheelBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        outerRoot.addView(tabRow);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 20), dp(activity, 6), dp(activity, 20), dp(activity, 22));

        final LinearLayout fortunePane = new LinearLayout(activity);
        fortunePane.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout wheelPane = new LinearLayout(activity);
        wheelPane.setOrientation(LinearLayout.VERTICAL);

        body.addView(fortunePane);
        body.addView(wheelPane);
        scroll.addView(body);
        outerRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // --- Build Tab 1: Daily Exam Fortune Slip ---
        final LinearLayout fortuneCard = new LinearLayout(activity);
        fortuneCard.setOrientation(LinearLayout.VERTICAL);
        fortuneCard.setGravity(Gravity.CENTER_HORIZONTAL);
        fortuneCard.setPadding(dp(activity, 18), dp(activity, 18), dp(activity, 18), dp(activity, 18));
        GradientDrawable fcBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{Color.parseColor("#1E1B4B"), Color.parseColor("#0F172A")}
                     : new int[]{Color.parseColor("#FFFBEB"), Color.parseColor("#FEF3C7")});
        fcBg.setCornerRadius(dp(activity, 20));
        fcBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#4F46E5" : "#F59E0B"));
        fortuneCard.setBackground(fcBg);

        final TextView fortuneIconTv = new TextView(activity);
        fortuneIconTv.setText("🎋");
        fortuneIconTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 48f);
        fortuneIconTv.setGravity(Gravity.CENTER);
        fortuneCard.addView(fortuneIconTv);

        final TextView fortuneTierTv = new TextView(activity);
        fortuneTierTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        fortuneTierTv.setTypeface(Typeface.DEFAULT_BOLD);
        fortuneTierTv.setPadding(dp(activity, 12), dp(activity, 4), dp(activity, 12), dp(activity, 4));
        LinearLayout.LayoutParams ftLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ftLp.topMargin = dp(activity, 6);
        fortuneCard.addView(fortuneTierTv, ftLp);

        final TextView fortuneTitleTv = new TextView(activity);
        fortuneTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        fortuneTitleTv.setTypeface(Typeface.DEFAULT_BOLD);
        fortuneTitleTv.setGravity(Gravity.CENTER);
        fortuneTitleTv.setTextColor(Color.parseColor(dark ? "#FEF9C3" : "#78350F"));
        LinearLayout.LayoutParams fTitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fTitleLp.topMargin = dp(activity, 8);
        fortuneCard.addView(fortuneTitleTv, fTitleLp);

        final TextView fortunePoemTv = new TextView(activity);
        fortunePoemTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        fortunePoemTv.setGravity(Gravity.CENTER);
        fortunePoemTv.setLineSpacing(dp(activity, 3), 1f);
        fortunePoemTv.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#451A03"));
        LinearLayout.LayoutParams fPoemLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fPoemLp.topMargin = dp(activity, 8);
        fortuneCard.addView(fortunePoemTv, fPoemLp);

        final TextView fortuneAdviceTv = new TextView(activity);
        fortuneAdviceTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        fortuneAdviceTv.setTypeface(Typeface.DEFAULT_BOLD);
        fortuneAdviceTv.setGravity(Gravity.CENTER);
        fortuneAdviceTv.setPadding(dp(activity, 12), dp(activity, 7), dp(activity, 12), dp(activity, 7));
        GradientDrawable advBg = new GradientDrawable();
        advBg.setColor(Color.parseColor(dark ? "#26F59E0B" : "#33F59E0B"));
        advBg.setCornerRadius(dp(activity, 12));
        fortuneAdviceTv.setBackground(advBg);
        fortuneAdviceTv.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#92400E"));
        LinearLayout.LayoutParams fAdvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fAdvLp.topMargin = dp(activity, 12);
        fortuneCard.addView(fortuneAdviceTv, fAdvLp);

        fortunePane.addView(fortuneCard);

        final Button drawFortuneBtn = createPrimaryButton(activity, "🏮 搖一搖手機／點此抽今日靈籤 (+10 幣)", "#D97706");
        LinearLayout.LayoutParams dfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48));
        dfLp.topMargin = dp(activity, 12);
        fortunePane.addView(drawFortuneBtn, dfLp);

        final Button shareFortuneBtn = createPrimaryButton(activity, "📤 分享今日靈籤圖卡給同學", "#2563EB");
        LinearLayout.LayoutParams sfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
        sfLp.topMargin = dp(activity, 10);
        fortunePane.addView(shareFortuneBtn, sfLp);

        final Button jumpWheelFromFortuneBtn = createOutlineButton(activity, dark, "🎡 順便去轉幸運轉盤（抽限定桌面皮膚）");
        LinearLayout.LayoutParams jwLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 44));
        jwLp.topMargin = dp(activity, 8);
        fortunePane.addView(jumpWheelFromFortuneBtn, jwLp);

        // --- Build Tab 2: Animated Lucky Spin Wheel ---
        final TextView wheelSkinStatTv = new TextView(activity);
        wheelSkinStatTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        wheelSkinStatTv.setTypeface(Typeface.DEFAULT_BOLD);
        wheelSkinStatTv.setGravity(Gravity.CENTER);
        wheelSkinStatTv.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));
        GradientDrawable wsBg = new GradientDrawable();
        wsBg.setColor(Color.parseColor(dark ? "#1E293B" : "#EFF6FF"));
        wsBg.setCornerRadius(dp(activity, 99));
        wheelSkinStatTv.setBackground(wsBg);
        wheelSkinStatTv.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
        wheelPane.addView(wheelSkinStatTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final LuckyWheelView wheelView = new LuckyWheelView(activity);
        int wheelPx = dp(activity, 266);
        LinearLayout.LayoutParams wvLp = new LinearLayout.LayoutParams(wheelPx, wheelPx);
        wvLp.gravity = Gravity.CENTER_HORIZONTAL;
        wvLp.topMargin = dp(activity, 10);
        wvLp.bottomMargin = dp(activity, 10);
        wheelPane.addView(wheelView, wvLp);

        final Button spinBtn = createPrimaryButton(activity, "🎡 立即免費轉一次！", "#7C3AED");
        wheelPane.addView(spinBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48)));

        final LinearLayout wheelResultBox = new LinearLayout(activity);
        wheelResultBox.setOrientation(LinearLayout.VERTICAL);
        wheelResultBox.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
        GradientDrawable wrBg = new GradientDrawable();
        wrBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
        wrBg.setCornerRadius(dp(activity, 16));
        wrBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#334155" : "#CBD5E1"));
        wheelResultBox.setBackground(wrBg);
        wheelResultBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams wrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrLp.topMargin = dp(activity, 12);
        wheelPane.addView(wheelResultBox, wrLp);

        final TextView wheelResHeadlineTv = new TextView(activity);
        wheelResHeadlineTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        wheelResHeadlineTv.setTypeface(Typeface.DEFAULT_BOLD);
        wheelResHeadlineTv.setTextColor(Color.parseColor(dark ? "#FEF08A" : "#0F172A"));
        wheelResultBox.addView(wheelResHeadlineTv);

        final TextView wheelResDetailTv = new TextView(activity);
        wheelResDetailTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        wheelResDetailTv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
        LinearLayout.LayoutParams wrdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wrdLp.topMargin = dp(activity, 4);
        wheelResultBox.addView(wheelResDetailTv, wrdLp);

        final Button applyWonSkinBtn = createPrimaryButton(activity, "🎨 立即套用此款桌面皮膚", "#059669");
        applyWonSkinBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams awsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 42));
        awsLp.topMargin = dp(activity, 10);
        wheelResultBox.addView(applyWonSkinBtn, awsLp);

        final Button manageWidgetSkinsBtn = createOutlineButton(activity, dark, "🎨 查看全部 5 款桌面皮膚＆動態電寶設定");
        LinearLayout.LayoutParams mwsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 44));
        mwsLp.topMargin = dp(activity, 10);
        wheelPane.addView(manageWidgetSkinsBtn, mwsLp);

        // --- State Refresh Helpers (spoiler-free while wheel is spinning!) ---
        final int[] activeTabRef = {initialTab == TAB_WHEEL ? TAB_WHEEL : TAB_FORTUNE};
        final boolean[] drawingAnim = {false};
        final boolean[] spinCommittedPendingNotify = {false};
        final boolean[] sharingPoster = {false};
        final boolean[] hostForeground = {true};
        final ObjectAnimator[] rattleAnimRef = {null};

        final Runnable refreshCoinsAndWheelUi = () -> {
            if (wheelView.isSpinning()) return; // never spoil prize mid-spin!
            coinPill.setText("⚡ " + FunArcadeManager.getCoins(activity) + " 幣");
            Set<Integer> ownedSkins = FunArcadeManager.getUnlockedWidgetSkinIds(activity);
            wheelSkinStatTv.setText("🎨 桌面皮膚圖鑑：" + ownedSkins.size() + " / "
                    + FunArcadeManager.WIDGET_SKINS.length + " 款（轉中「🎨 桌面皮膚」隨機解鎖未擁有款！）");
            boolean canSpin = FunArcadeManager.canSpinWheelToday(activity);
            spinBtn.setEnabled(canSpin);
            spinBtn.setAlpha(canSpin ? 1f : 0.5f);
            spinBtn.setText(canSpin ? "🎡 立即轉動幸運轉盤！" : "✅ 今日免費轉盤已抽過（明天 00:00 重置）");
        };

        final Runnable refreshFortuneUi = () -> {
            if (!wheelView.isSpinning()) {
                coinPill.setText("⚡ " + FunArcadeManager.getCoins(activity) + " 幣");
            }
            FunArcadeManager.FortuneDef f = FunArcadeManager.getTodayFortuneOrNull(activity);
            if (f == null) {
                fortuneIconTv.setText("🎋");
                fortuneTierTv.setText("📱 搖一搖手機 立即抽籤");
                GradientDrawable tb = new GradientDrawable();
                tb.setColor(Color.parseColor("#D97706"));
                tb.setCornerRadius(dp(activity, 99));
                fortuneTierTv.setBackground(tb);
                fortuneTierTv.setTextColor(Color.WHITE);
                fortuneTitleTv.setText("今日電神考運靈籤尚未抽出");
                fortunePoemTv.setText("輕輕搖晃手機，或點下方按鈕搖出你的今日專屬考運籤詩與幸運行動建議！");
                fortuneAdviceTv.setText("✨ 抽籤即送 +10 電能幣 · +8 EXP，還能同步到桌面小工具！");
                drawFortuneBtn.setVisibility(View.VISIBLE);
                shareFortuneBtn.setVisibility(View.GONE);
            } else {
                fortuneIconTv.setText("🏮");
                fortuneTierTv.setText(f.tierBadge);
                GradientDrawable tb = new GradientDrawable();
                tb.setColor(Color.parseColor(f.accentHex));
                tb.setCornerRadius(dp(activity, 99));
                fortuneTierTv.setBackground(tb);
                fortuneTierTv.setTextColor(Color.WHITE);
                fortuneTitleTv.setText(f.headline);
                fortunePoemTv.setText(f.poem);
                fortuneAdviceTv.setText("💡 " + f.luckyAdvice + "\n📌 桌面金句：「" + f.widgetQuote + "」");
                drawFortuneBtn.setVisibility(View.GONE);
                shareFortuneBtn.setVisibility(View.VISIBLE);
            }
        };

        final Runnable triggerFortuneDraw = () -> {
            if (drawingAnim[0] || wheelView.isSpinning() || !hostForeground[0]
                    || activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
            FunArcadeManager.FortuneDef existing = FunArcadeManager.getTodayFortuneOrNull(activity);
            if (existing != null) {
                if (rattleAnimRef[0] != null) rattleAnimRef[0].cancel();
                ObjectAnimator rattle = ObjectAnimator.ofFloat(fortuneIconTv, "rotation", 0f, -12f, 12f, -6f, 6f, 0f);
                rattle.setDuration(420L);
                rattleAnimRef[0] = rattle;
                rattle.start();
                SoundFxManager.playPetPat(activity);
                return;
            }
            drawingAnim[0] = true;
            drawFortuneBtn.setEnabled(false);
            drawFortuneBtn.setText("🎋 正在搖籤中...");
            maybeHaptic(activity, fortuneIconTv);
            if (rattleAnimRef[0] != null) rattleAnimRef[0].cancel();
            ObjectAnimator rattle = ObjectAnimator.ofFloat(
                    fortuneIconTv, "rotation", 0f, -18f, 18f, -15f, 15f, -8f, 8f, 0f);
            rattle.setDuration(560L);
            rattleAnimRef[0] = rattle;
            rattle.start();

            handler.postDelayed(() -> {
                drawingAnim[0] = false;
                if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
                FunArcadeManager.FortuneDrawResult res = FunArcadeManager.drawOrGetTodayFortune(activity);
                if (res == null) return;
                int tierSound = res.fortune.id < 4 ? 2 : (res.fortune.id < 8 ? 1 : 0);
                SoundFxManager.playGachaOpen(activity, tierSound);
                refreshFortuneUi.run();
                if (res.newlyDrawnToday) {
                    Toast.makeText(activity,
                            "🏮 抽出【" + res.fortune.tierBadge + "】" + res.fortune.headline
                                    + " (+" + res.bonusCoins + " 幣)",
                            Toast.LENGTH_SHORT).show();
                }
                if (onUpdated != null) onUpdated.run();
            }, 560L);
        };

        final ShakeDetector shakeDetector = new ShakeDetector(activity, () -> {
            if (hostForeground[0] && activeTabRef[0] == TAB_FORTUNE && sheet.isShowing()) {
                handler.post(triggerFortuneDraw);
            }
        });

        final Runnable applyActiveTab = () -> {
            boolean isFortune = (activeTabRef[0] == TAB_FORTUNE);
            fortunePane.setVisibility(isFortune ? View.VISIBLE : View.GONE);
            wheelPane.setVisibility(isFortune ? View.GONE : View.VISIBLE);
            styleSegmentButton(activity, tabFortuneBtn, dark, isFortune);
            styleSegmentButton(activity, tabWheelBtn, dark, !isFortune);
            if (isFortune && hostForeground[0]) {
                shakeDetector.start();
                refreshFortuneUi.run();
            } else {
                shakeDetector.stop();
                refreshCoinsAndWheelUi.run();
            }
        };

        tabFortuneBtn.setOnClickListener(v -> {
            if (wheelView.isSpinning()) {
                Toast.makeText(activity, "🎡 轉盤轉動中，請等開獎結束！", Toast.LENGTH_SHORT).show();
                return;
            }
            activeTabRef[0] = TAB_FORTUNE;
            applyActiveTab.run();
        });
        tabWheelBtn.setOnClickListener(v -> {
            if (drawingAnim[0]) return;
            activeTabRef[0] = TAB_WHEEL;
            applyActiveTab.run();
        });
        jumpWheelFromFortuneBtn.setOnClickListener(v -> {
            if (drawingAnim[0]) return;
            activeTabRef[0] = TAB_WHEEL;
            applyActiveTab.run();
        });
        drawFortuneBtn.setOnClickListener(v -> triggerFortuneDraw.run());

        shareFortuneBtn.setOnClickListener(v -> {
            if (sharingPoster[0]) return;
            FunArcadeManager.FortuneDef f = FunArcadeManager.getTodayFortuneOrNull(activity);
            if (f == null) return;
            sharingPoster[0] = true;
            shareFortuneBtn.setEnabled(false);
            shareFortuneBtn.setText("⏳ 正在產生高畫質靈籤海報...");
            shareFortuneSlipPosterAsync(activity, f, () -> {
                sharingPoster[0] = false;
                if (!activity.isFinishing() && !activity.isDestroyed() && sheet.isShowing()) {
                    shareFortuneBtn.setEnabled(true);
                    shareFortuneBtn.setText("📤 分享今日靈籤圖卡給同學");
                }
            });
        });

        spinBtn.setOnClickListener(v -> {
            if (wheelView.isSpinning() || drawingAnim[0]) return;
            if (!FunArcadeManager.canSpinWheelToday(activity)) {
                Toast.makeText(activity, "今日免費轉盤已抽過，明天 00:00 重置喔！", Toast.LENGTH_SHORT).show();
                return;
            }
            maybeHaptic(activity, v);
            FunArcadeManager.WheelSpinResult res = FunArcadeManager.spinLuckyWheel(activity);
            if (!res.success) {
                Toast.makeText(activity, res.headline, Toast.LENGTH_SHORT).show();
                refreshCoinsAndWheelUi.run();
                return;
            }
            spinCommittedPendingNotify[0] = true;
            spinBtn.setEnabled(false);
            spinBtn.setAlpha(0.65f);
            spinBtn.setText("🎡 命運齒輪轉動中...");
            wheelResultBox.setVisibility(View.GONE);
            applyWonSkinBtn.setVisibility(View.GONE);

            wheelView.spinToSlice(res.sliceIndex, () -> {
                spinCommittedPendingNotify[0] = false;
                if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) {
                    if (onUpdated != null) onUpdated.run();
                    return;
                }
                int fxTier = (res.unlockedWidgetSkinId >= 0 || res.sliceIndex == 7) ? 2
                        : (res.ticketsDelta > 0 || res.coinsDelta >= 50 ? 1 : 0);
                SoundFxManager.playGachaOpen(activity, fxTier);

                wheelResHeadlineTv.setText(res.headline);
                wheelResDetailTv.setText(res.detail);
                wheelResultBox.setVisibility(View.VISIBLE);

                if (res.unlockedWidgetSkinId >= 0) {
                    final int wonSkinId = res.unlockedWidgetSkinId;
                    FunArcadeManager.WidgetSkinDef sk = FunArcadeManager.findWidgetSkin(wonSkinId);
                    applyWonSkinBtn.setText("🎨 立即套用「" + sk.emoji + " " + sk.name + "」到手機桌面");
                    applyWonSkinBtn.setVisibility(View.VISIBLE);
                    applyWonSkinBtn.setOnClickListener(btn -> {
                        FunArcadeManager.setSelectedWidgetSkin(activity, wonSkinId);
                        SoundFxManager.playLevelUp(activity);
                        Toast.makeText(activity,
                                "✨ 已套用「" + sk.emoji + " " + sk.name + "」桌面小工具皮膚！",
                                Toast.LENGTH_SHORT).show();
                        if (onUpdated != null) onUpdated.run();
                    });
                } else {
                    applyWonSkinBtn.setVisibility(View.GONE);
                }

                refreshCoinsAndWheelUi.run();
                if (onUpdated != null) onUpdated.run();
            });
        });

        manageWidgetSkinsBtn.setOnClickListener(v -> {
            if (wheelView.isSpinning()) {
                Toast.makeText(activity, "🎡 轉盤轉動中，請等開獎結束！", Toast.LENGTH_SHORT).show();
                return;
            }
            sheet.dismiss();
            showWidgetCustomizerSheet(activity, dark, onUpdated);
        });

        applyActiveTab.run();
        showSheet(activity, sheet, outerRoot, 0.90f,
                () -> {
                    hostForeground[0] = false;
                    shakeDetector.stop();
                },
                () -> {
                    hostForeground[0] = true;
                    if (activeTabRef[0] == TAB_FORTUNE && sheet.isShowing()) {
                        shakeDetector.start();
                    }
                },
                () -> {
                    hostForeground[0] = false;
                    shakeDetector.stop();
                    wheelView.cancelAnimation();
                    if (rattleAnimRef[0] != null) rattleAnimRef[0].cancel();
                    handler.removeCallbacksAndMessages(null);
                    if (spinCommittedPendingNotify[0]) {
                        spinCommittedPendingNotify[0] = false;
                        if (onUpdated != null) onUpdated.run();
                    }
                });
    }

    // ==================== 2. Pet Snack Shop Sheet ====================

    public static void showSnackShopSheet(Activity activity, boolean dark, OnSnackFedListener onFed) {
        showSnackShopSheet(activity, dark, SHOP_TAB_SNACKS, onFed, null);
    }

    public static void showSnackShopSheet(Activity activity, boolean dark, int initialTab,
                                          OnSnackFedListener onFed, Runnable onLegacyUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        FunArcadeManager.ensureInitialized(activity);

        final Dialog sheet = createBottomSheetDialog(activity, dark);
        LinearLayout outerRoot = createSheetRoot(activity, dark);

        final TextView coinPill = createCoinPill(activity, dark);
        final TextView subStatusTv = new TextView(activity);
        subStatusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        subStatusTv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));

        LinearLayout headerWrap = new LinearLayout(activity);
        headerWrap.setOrientation(LinearLayout.VERTICAL);
        headerWrap.addView(createSheetHeader(activity, dark, "🛍️ 電能幣商店・補給＆返場",
                "購買補給食糧快速充能，或在絕版返場商店先預覽再收藏往期限定！", coinPill));

        // 2-Tab Switcher: Snacks vs Legacy Limited Shop
        final int[] activeTab = {initialTab == SHOP_TAB_LEGACY ? SHOP_TAB_LEGACY : SHOP_TAB_SNACKS};
        final String[] activeSeriesFilter = {"ALL"};

        LinearLayout tabBar = new LinearLayout(activity);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        GradientDrawable tbBg = new GradientDrawable();
        tbBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
        tbBg.setCornerRadius(dp(activity, 14));
        tabBar.setBackground(tbBg);

        final Button tabSnacksBtn = new Button(activity);
        tabSnacksBtn.setAllCaps(false);
        tabSnacksBtn.setText("🍰 補給食糧");
        tabSnacksBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tabSnacksBtn.setTypeface(Typeface.DEFAULT_BOLD);
        tabSnacksBtn.setMinHeight(dp(activity, 38));
        tabSnacksBtn.setPadding(dp(activity, 8), dp(activity, 6), dp(activity, 8), dp(activity, 6));

        final Button tabLegacyBtn = new Button(activity);
        tabLegacyBtn.setAllCaps(false);
        tabLegacyBtn.setText("⏳ 絕版限定返場");
        tabLegacyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tabLegacyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        tabLegacyBtn.setMinHeight(dp(activity, 38));
        tabLegacyBtn.setPadding(dp(activity, 8), dp(activity, 6), dp(activity, 8), dp(activity, 6));

        tabBar.addView(tabSnacksBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabBar.addView(tabLegacyBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.leftMargin = dp(activity, 20);
        tbLp.rightMargin = dp(activity, 20);
        tbLp.bottomMargin = dp(activity, 8);
        headerWrap.addView(tabBar, tbLp);

        LinearLayout.LayoutParams ssLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ssLp.leftMargin = dp(activity, 20);
        ssLp.rightMargin = dp(activity, 20);
        ssLp.bottomMargin = dp(activity, 8);
        headerWrap.addView(subStatusTv, ssLp);
        outerRoot.addView(headerWrap);

        ScrollView scroll = new ScrollView(activity);
        final LinearLayout listContainer = new LinearLayout(activity);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 22));
        scroll.addView(listContainer);
        outerRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final TextView reactionBanner = new TextView(activity);
        reactionBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        reactionBanner.setTypeface(Typeface.DEFAULT_BOLD);
        reactionBanner.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10));
        GradientDrawable rbBg = new GradientDrawable();
        rbBg.setColor(Color.parseColor(dark ? "#1E293B" : "#FEF3C7"));
        rbBg.setCornerRadius(dp(activity, 14));
        reactionBanner.setBackground(rbBg);
        reactionBanner.setTextColor(Color.parseColor(dark ? "#FEF08A" : "#92400E"));
        reactionBanner.setVisibility(View.GONE);

        final String[] lastFedQuote = {null};
        final boolean[] lastFedLevelUp = {false};

        final Runnable[] rebuildRef = new Runnable[1];
        rebuildRef[0] = () -> {
            int coins = FunArcadeManager.getCoins(activity);
            coinPill.setText("⚡ " + coins + " 幣");

            // Style tab buttons
            boolean isLegacyTab = (activeTab[0] == SHOP_TAB_LEGACY);
            GradientDrawable activeTabBg = new GradientDrawable();
            activeTabBg.setColor(Color.parseColor(isLegacyTab ? "#D97706" : "#2563EB"));
            activeTabBg.setCornerRadius(dp(activity, 11));
            GradientDrawable inactiveTabBg = new GradientDrawable();
            inactiveTabBg.setColor(Color.TRANSPARENT);
            inactiveTabBg.setCornerRadius(dp(activity, 11));

            tabSnacksBtn.setBackground(!isLegacyTab ? activeTabBg : inactiveTabBg);
            tabSnacksBtn.setTextColor(!isLegacyTab ? Color.WHITE : Color.parseColor(dark ? "#94A3B8" : "#475569"));
            tabLegacyBtn.setBackground(isLegacyTab ? activeTabBg : inactiveTabBg);
            tabLegacyBtn.setTextColor(isLegacyTab ? Color.WHITE : Color.parseColor(dark ? "#94A3B8" : "#475569"));

            listContainer.removeAllViews();

            if (!isLegacyTab) {
                int remExp = FunArcadeManager.getRemainingDailySnackExp(activity);
                int freeCandy = FunArcadeManager.getFreeCandyCount(activity);
                subStatusTv.setText("今日餵食經驗額度剩餘：" + remExp + " / " + FunArcadeManager.MAX_DAILY_SNACK_EXP + " EXP"
                        + (freeCandy > 0 ? ("  ·  🍬 持有免費歐趴糖 ×" + freeCandy) : ""));

                if (reactionBanner.getVisibility() == View.VISIBLE) {
                    if (reactionBanner.getParent() instanceof ViewGroup) {
                        ((ViewGroup) reactionBanner.getParent()).removeView(reactionBanner);
                    }
                    LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    bLp.bottomMargin = dp(activity, 10);
                    listContainer.addView(reactionBanner, bLp);
                }

                for (final FunArcadeManager.SnackDef snack : FunArcadeManager.SNACKS) {
                    LinearLayout card = new LinearLayout(activity);
                    card.setOrientation(LinearLayout.HORIZONTAL);
                    card.setGravity(Gravity.CENTER_VERTICAL);
                    card.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
                    GradientDrawable cBg = new GradientDrawable();
                    cBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
                    cBg.setCornerRadius(dp(activity, 16));
                    cBg.setStroke(dp(activity, 1), Color.parseColor(
                            snack.grantsBossCrit ? "#F59E0B" : (dark ? "#334155" : "#E2E8F0")));
                    card.setBackground(cBg);

                    TextView emojiTv = new TextView(activity);
                    emojiTv.setText(snack.emoji);
                    emojiTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f);
                    emojiTv.setPadding(0, 0, dp(activity, 12), 0);
                    card.addView(emojiTv);

                    LinearLayout info = new LinearLayout(activity);
                    info.setOrientation(LinearLayout.VERTICAL);
                    TextView nameTv = new TextView(activity);
                    nameTv.setText(snack.name);
                    nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                    nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                    nameTv.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
                    info.addView(nameTv);

                    TextView descTv = new TextView(activity);
                    descTv.setText(snack.desc);
                    descTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                    descTv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
                    info.addView(descTv);
                    card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    boolean canFree = (snack.id == 0 && freeCandy > 0);
                    boolean affordable = canFree || coins >= snack.coinCost;
                    Button buyBtn = createCompactPillButton(activity,
                            canFree ? "免費餵食" : ("⚡ " + snack.coinCost + " 幣"),
                            canFree ? "#059669" : (affordable ? "#2563EB" : "#64748B"));
                    buyBtn.setAlpha(affordable ? 1f : 0.6f);
                    buyBtn.setOnClickListener(v -> {
                        maybeHaptic(activity, v);
                        FunArcadeManager.FeedResult res = FunArcadeManager.buyAndFeedSnack(activity, snack.id);
                        if (!res.success) {
                            Toast.makeText(activity, res.message, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (res.leveledUp) {
                            SoundFxManager.playLevelUp(activity);
                        } else {
                            SoundFxManager.playPetPat(activity);
                        }
                        lastFedQuote[0] = res.message;
                        lastFedLevelUp[0] = lastFedLevelUp[0] || res.leveledUp;
                        reactionBanner.setText(snack.emoji + " " + res.message);
                        reactionBanner.setVisibility(View.VISIBLE);
                        rebuildRef[0].run();
                        if (onFed != null) {
                            onFed.onSnackFed(res.message, res.leveledUp);
                        }
                    });
                    card.addView(buyBtn);

                    LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    cLp.bottomMargin = dp(activity, 10);
                    listContainer.addView(card, cLp);
                }
                return;
            }

            // ===== TAB 2: Legacy Limited Shop (Retired Seasonal Items + Live Preview Before Buying!) =====
            List<GamificationManager.LootItem> legacyLoots = GamificationManager.getLegacyShopLootItems();
            List<FunArcadeManager.RoomDecorDef> legacyDecors = FunArcadeManager.getLegacyShopDecors();
            List<FunArcadeManager.WidgetSkinDef> legacySkins = FunArcadeManager.getLegacyShopWidgetSkins();

            // Discover unique series tags dynamically so future seasonal series auto-appear as filters
            List<String> seriesKeys = new ArrayList<>();
            seriesKeys.add("ALL");
            for (GamificationManager.LootItem it : legacyLoots) {
                if (!it.seriesTag.isEmpty() && !seriesKeys.contains(it.seriesTag)) seriesKeys.add(it.seriesTag);
            }
            for (FunArcadeManager.RoomDecorDef d : legacyDecors) {
                if (!d.seriesTag.isEmpty() && !seriesKeys.contains(d.seriesTag)) seriesKeys.add(d.seriesTag);
            }
            for (FunArcadeManager.WidgetSkinDef sk : legacySkins) {
                if (!sk.seriesTag.isEmpty() && !seriesKeys.contains(sk.seriesTag)) seriesKeys.add(sk.seriesTag);
            }

            int totalLegacyCount = legacyLoots.size() + legacyDecors.size() + legacySkins.size();
            subStatusTv.setText("共 " + totalLegacyCount + " 件往期限定返場・點擊任一商品可先「👀 即時試穿預覽」再決定購買！");

            // Series Filter Strip
            HorizontalScrollView filterScroll = new HorizontalScrollView(activity);
            filterScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout filterRow = new LinearLayout(activity);
            filterRow.setOrientation(LinearLayout.HORIZONTAL);
            for (final String sKey : seriesKeys) {
                boolean selected = sKey.equals(activeSeriesFilter[0]);
                String label = "ALL".equals(sKey) ? "✨ 全部系列"
                        : (GamificationManager.SERIES_XMAS_2026.equals(sKey) ? "🎄 2026 聖誕限定"
                        : (GamificationManager.SERIES_NY_2027.equals(sKey) ? "🎆 2027 曜黑赤金" : sKey));
                TextView chip = new TextView(activity);
                chip.setText(label);
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                chip.setTypeface(Typeface.DEFAULT_BOLD);
                chip.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));
                GradientDrawable chBg = new GradientDrawable();
                chBg.setCornerRadius(dp(activity, 99));
                chBg.setColor(Color.parseColor(selected
                        ? "#D97706"
                        : (dark ? "#1E293B" : "#F1F5F9")));
                chBg.setStroke(dp(activity, 1), Color.parseColor(selected
                        ? "#F59E0B"
                        : (dark ? "#334155" : "#CBD5E1")));
                chip.setBackground(chBg);
                chip.setTextColor(selected ? Color.WHITE : Color.parseColor(dark ? "#CBD5E1" : "#334155"));
                chip.setOnClickListener(v -> {
                    activeSeriesFilter[0] = sKey;
                    rebuildRef[0].run();
                });
                LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                chLp.rightMargin = dp(activity, 8);
                filterRow.addView(chip, chLp);
            }
            filterScroll.addView(filterRow);
            LinearLayout.LayoutParams fsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            fsLp.bottomMargin = dp(activity, 12);
            listContainer.addView(filterScroll, fsLp);

            final Runnable afterLegacyMutated = () -> {
                rebuildRef[0].run();
                if (onLegacyUpdated != null) onLegacyUpdated.run();
            };

            Set<String> ownedLootIds = GamificationManager.getUnlockedLootIds(activity);
            Set<Integer> ownedSkinIds = FunArcadeManager.getUnlockedWidgetSkinIds(activity);

            // Section A: Retired Blind-Box Cosmetics (600-1,000 coins)
            for (final GamificationManager.LootItem item : legacyLoots) {
                if (!"ALL".equals(activeSeriesFilter[0]) && !activeSeriesFilter[0].equals(item.seriesTag)) continue;
                boolean owned = ownedLootIds.contains(item.id);
                LinearLayout card = buildLegacyShopCard(activity, dark,
                        item.icon,
                        item.name + "  [" + item.seriesLabel() + "]",
                        item.slotLabel() + "・" + item.desc,
                        item.legacyShopPriceCoins,
                        coins,
                        owned,
                        "✨ 裝備",
                        v -> showLegacyLootPreviewDialog(activity, dark, item, afterLegacyMutated),
                        v -> {
                            maybeHaptic(activity, v);
                            if (owned) {
                                GamificationManager.equipLootItem(activity, item);
                                HYJHomeWidgetProvider.requestUpdate(activity);
                                SoundFxManager.playPetPat(activity);
                                Toast.makeText(activity, "✨ 已立即裝備「" + item.icon + " " + item.name + "」！", Toast.LENGTH_SHORT).show();
                                afterLegacyMutated.run();
                            } else {
                                showLegacyLootPreviewDialog(activity, dark, item, afterLegacyMutated);
                            }
                        });
                listContainer.addView(card);
            }

            // Section B: Retired Secret Room Furniture (Neon Xmas Tree 700 coins)
            for (final FunArcadeManager.RoomDecorDef decor : legacyDecors) {
                if (!"ALL".equals(activeSeriesFilter[0]) && !activeSeriesFilter[0].equals(decor.seriesTag)) continue;
                boolean owned = FunArcadeManager.isDecorOwned(activity, decor.bitFlag);
                boolean equipped = FunArcadeManager.isDecorEquipped(activity, decor.bitFlag);
                LinearLayout card = buildLegacyShopCard(activity, dark,
                        decor.emoji,
                        decor.name + "  [" + decor.seriesLabel() + "]",
                        "秘密基地家具（" + decor.zoneLabel + "）・" + decor.desc,
                        decor.legacyShopPriceCoins,
                        coins,
                        owned,
                        equipped ? "✅ 已擺設" : "⬜ 擺出來",
                        v -> showLegacyDecorPreviewDialog(activity, dark, decor, afterLegacyMutated),
                        v -> {
                            maybeHaptic(activity, v);
                            if (owned) {
                                boolean nowOn = FunArcadeManager.toggleRoomDecor(activity, decor.bitFlag);
                                SoundFxManager.playPetPat(activity);
                                Toast.makeText(activity,
                                        nowOn ? ("✨ 已擺出「" + decor.name + "」") : ("📦 已收納「" + decor.name + "」"),
                                        Toast.LENGTH_SHORT).show();
                                afterLegacyMutated.run();
                            } else {
                                showLegacyDecorPreviewDialog(activity, dark, decor, afterLegacyMutated);
                            }
                        });
                listContainer.addView(card);
            }

            // Section C: Retired Widget Skins (Xmas Polar 900 coins)
            int selectedSkin = FunArcadeManager.getSelectedWidgetSkin(activity);
            for (final FunArcadeManager.WidgetSkinDef skin : legacySkins) {
                if (!"ALL".equals(activeSeriesFilter[0]) && !activeSeriesFilter[0].equals(skin.seriesTag)) continue;
                boolean owned = ownedSkinIds.contains(skin.id);
                boolean inUse = owned && (selectedSkin == skin.id);
                LinearLayout card = buildLegacyShopCard(activity, dark,
                        skin.emoji,
                        skin.name + "  [" + skin.seriesLabel() + "]",
                        "桌面小工具皮膚・" + skin.desc,
                        skin.legacyShopPriceCoins,
                        coins,
                        owned,
                        inUse ? "✅ 使用中" : "🎨 套用",
                        v -> showLegacyWidgetSkinPreviewDialog(activity, dark, skin, afterLegacyMutated),
                        v -> {
                            maybeHaptic(activity, v);
                            if (owned) {
                                if (!inUse) {
                                    FunArcadeManager.setSelectedWidgetSkin(activity, skin.id);
                                    SoundFxManager.playGachaOpen(activity, 1);
                                    Toast.makeText(activity, "🎨 已套用「" + skin.emoji + " " + skin.name + "」桌面皮膚！", Toast.LENGTH_SHORT).show();
                                    afterLegacyMutated.run();
                                }
                            } else {
                                showLegacyWidgetSkinPreviewDialog(activity, dark, skin, afterLegacyMutated);
                            }
                        });
                listContainer.addView(card);
            }
        };

        tabSnacksBtn.setOnClickListener(v -> {
            if (activeTab[0] != SHOP_TAB_SNACKS) {
                maybeHaptic(activity, v);
                activeTab[0] = SHOP_TAB_SNACKS;
                rebuildRef[0].run();
            }
        });
        tabLegacyBtn.setOnClickListener(v -> {
            if (activeTab[0] != SHOP_TAB_LEGACY) {
                maybeHaptic(activity, v);
                activeTab[0] = SHOP_TAB_LEGACY;
                rebuildRef[0].run();
            }
        });

        rebuildRef[0].run();
        showSheet(activity, sheet, outerRoot, 0.88f, null, null, () -> {
            // Replay happy munch animation on pet stage right after sheet closes so the user sees it!
            if (lastFedQuote[0] != null && onFed != null) {
                onFed.onSnackFed(lastFedQuote[0], lastFedLevelUp[0]);
            }
        });
    }

    private static LinearLayout buildLegacyShopCard(Activity activity, boolean dark,
                                                    String emoji, String title, String desc,
                                                    int priceCoins, int userCoins, boolean owned,
                                                    String ownedBtnLabel,
                                                    View.OnClickListener onPreviewClick,
                                                    View.OnClickListener onActionClick) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
        GradientDrawable cBg = new GradientDrawable();
        cBg.setColor(Color.parseColor(dark ? "#1E293B" : "#FFFBEB"));
        cBg.setCornerRadius(dp(activity, 16));
        cBg.setStroke(dp(activity, 1), Color.parseColor(
                owned ? "#10B981" : (dark ? "#92400E" : "#FDE68A")));
        card.setBackground(cBg);

        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView emojiTv = new TextView(activity);
        emojiTv.setText(emoji);
        emojiTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f);
        emojiTv.setPadding(0, 0, dp(activity, 10), 0);
        topRow.addView(emojiTv);

        LinearLayout info = new LinearLayout(activity);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView nameTv = new TextView(activity);
        nameTv.setText(title);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        nameTv.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        info.addView(nameTv);

        TextView descTv = new TextView(activity);
        descTv.setText(desc);
        descTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        descTv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#64748B"));
        info.addView(descTv);
        topRow.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(topRow);

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(activity, 10);

        Button previewBtn = createOutlineButton(activity, dark, "👀 預覽試穿");
        previewBtn.setMinHeight(dp(activity, 36));
        previewBtn.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));
        previewBtn.setOnClickListener(onPreviewClick);
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pvLp.rightMargin = dp(activity, 8);
        btnRow.addView(previewBtn, pvLp);

        boolean affordable = owned || userCoins >= priceCoins;
        String actionText = owned ? ownedBtnLabel : ("⚡ " + priceCoins + " 幣購買");
        String actionHex = owned ? "#059669" : (affordable ? "#D97706" : "#64748B");
        Button actionBtn = createCompactPillButton(activity, actionText, actionHex);
        actionBtn.setMinHeight(dp(activity, 36));
        actionBtn.setAlpha(affordable ? 1f : 0.72f);
        actionBtn.setOnClickListener(onActionClick);
        btnRow.addView(actionBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f));

        card.addView(btnRow, brLp);
        card.setOnClickListener(onPreviewClick);

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(activity, 10);
        card.setLayoutParams(cLp);
        return card;
    }

    /**
     * Non-destructive live preview & purchase modal for a retired blind-box cosmetic (head / back / backdrop / color).
     */
    private static void showLegacyLootPreviewDialog(Activity activity, boolean dark,
                                                    final GamificationManager.LootItem item,
                                                    final Runnable onChanged) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || item == null) return;
        final Dialog dlg = createBottomSheetDialog(activity, dark);
        LinearLayout root = createSheetRoot(activity, dark);

        final TextView coinPill = createCoinPill(activity, dark);
        root.addView(createSheetHeader(activity, dark,
                "👀 購買前試穿預覽",
                item.icon + " " + item.name + "  [" + item.seriesLabel() + "] · " + item.slotLabel(),
                coinPill));

        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 20));

        final EEPetView previewView = new EEPetView(activity);
        previewView.setClickable(false);
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 204));
        pvLp.bottomMargin = dp(activity, 10);
        body.addView(previewView, pvLp);

        // Mode toggle: With current outfit vs Spotlight solo item
        final boolean[] soloMode = {false};
        LinearLayout modeRow = new LinearLayout(activity);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        final Button mixBtn = createCompactPillButton(activity, "⚡ 搭配目前造型", "#2563EB");
        final Button soloBtn = createCompactPillButton(activity, "🎯 僅看此配件效果", "#475569");
        LinearLayout.LayoutParams m1Lp = new LinearLayout.LayoutParams(0, dp(activity, 36), 1f);
        m1Lp.rightMargin = dp(activity, 8);
        modeRow.addView(mixBtn, m1Lp);
        modeRow.addView(soloBtn, new LinearLayout.LayoutParams(0, dp(activity, 36), 1f));
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrLp.bottomMargin = dp(activity, 12);
        body.addView(modeRow, mrLp);

        TextView descTv = new TextView(activity);
        descTv.setText(item.desc + "\n💡 此為即時預覽，不會更動你目前的實際穿搭或桌面小工具。");
        descTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        descTv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.bottomMargin = dp(activity, 12);
        body.addView(descTv, dLp);

        final TextView balanceHintTv = new TextView(activity);
        balanceHintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        balanceHintTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams bhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bhLp.bottomMargin = dp(activity, 10);
        body.addView(balanceHintTv, bhLp);

        final Button buyOrEquipBtn = createPrimaryButton(activity, "", "#D97706");
        body.addView(buyOrEquipBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46)));

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable refreshPreview = () -> {
            EEPetManager.PetState pet = EEPetManager.getState(activity);
            int dispLv = pet.effectiveDisplayLevel();
            int bgLv = soloMode[0] ? 1 : pet.effectiveBackdropLevel();
            int head = soloMode[0] ? 1 : pet.appearance.resolveEffectiveHead(pet.level, dispLv);
            int back = soloMode[0] ? 1 : pet.appearance.resolveEffectiveBack(pet.level, dispLv);
            int colorTheme = soloMode[0] ? 0 : pet.appearance.colorTheme;

            switch (item.slotType) {
                case GamificationManager.SLOT_HEAD:
                    head = item.styleIndex;
                    break;
                case GamificationManager.SLOT_BACK:
                    back = item.styleIndex;
                    break;
                case GamificationManager.SLOT_BACKDROP:
                    bgLv = item.styleIndex;
                    break;
                case GamificationManager.SLOT_COLOR:
                    colorTheme = item.styleIndex;
                    break;
                default:
                    break;
            }
            previewView.setRoomDecorMask(soloMode[0] ? 0 : FunArcadeManager.getEquippedDecorMask(activity));
            previewView.updateStateForPreview(pet, dark, dispLv, bgLv, head, back, colorTheme);

            GradientDrawable onBg = new GradientDrawable();
            onBg.setColor(Color.parseColor("#2563EB"));
            onBg.setCornerRadius(dp(activity, 99));
            GradientDrawable offBg = new GradientDrawable();
            offBg.setColor(Color.parseColor(dark ? "#334155" : "#CBD5E1"));
            offBg.setCornerRadius(dp(activity, 99));
            mixBtn.setBackground(!soloMode[0] ? onBg : offBg);
            mixBtn.setTextColor(!soloMode[0] ? Color.WHITE : Color.parseColor(dark ? "#CBD5E1" : "#334155"));
            soloBtn.setBackground(soloMode[0] ? onBg : offBg);
            soloBtn.setTextColor(soloMode[0] ? Color.WHITE : Color.parseColor(dark ? "#CBD5E1" : "#334155"));

            int coins = FunArcadeManager.getCoins(activity);
            coinPill.setText("⚡ " + coins + " 幣");
            boolean owned = GamificationManager.isLootOwned(activity, item.id);
            if (owned) {
                balanceHintTv.setText("✅ 你已擁有此絕版限定造型，可隨時免費裝備！");
                balanceHintTv.setTextColor(Color.parseColor(dark ? "#6EE7B7" : "#047857"));
                buyOrEquipBtn.setText("✨ 立即裝備到電寶");
                buyOrEquipBtn.setEnabled(true);
                buyOrEquipBtn.setAlpha(1f);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#059669"));
                bg.setCornerRadius(dp(activity, 14));
                buyOrEquipBtn.setBackground(bg);
            } else if (coins >= item.legacyShopPriceCoins) {
                balanceHintTv.setText("🏷️ 絕版返場價：⚡ " + item.legacyShopPriceCoins + " 幣（目前持有 ⚡ " + coins + " 幣）");
                balanceHintTv.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
                buyOrEquipBtn.setText("🛒 確認花費 ⚡ " + item.legacyShopPriceCoins + " 幣購買");
                buyOrEquipBtn.setEnabled(true);
                buyOrEquipBtn.setAlpha(1f);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#D97706"));
                bg.setCornerRadius(dp(activity, 14));
                buyOrEquipBtn.setBackground(bg);
            } else {
                int diff = item.legacyShopPriceCoins - coins;
                balanceHintTv.setText("🏷️ 絕版返場價：⚡ " + item.legacyShopPriceCoins + " 幣（還差 " + diff + " 幣）");
                balanceHintTv.setTextColor(Color.parseColor(dark ? "#FCA5A5" : "#DC2626"));
                buyOrEquipBtn.setText("🔒 電能幣不足（還差 " + diff + " 幣）");
                buyOrEquipBtn.setEnabled(false);
                buyOrEquipBtn.setAlpha(0.55f);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#64748B"));
                bg.setCornerRadius(dp(activity, 14));
                buyOrEquipBtn.setBackground(bg);
            }
        };

        mixBtn.setOnClickListener(v -> {
            soloMode[0] = false;
            refreshPreview.run();
        });
        soloBtn.setOnClickListener(v -> {
            soloMode[0] = true;
            refreshPreview.run();
        });

        buyOrEquipBtn.setOnClickListener(v -> {
            maybeHaptic(activity, v);
            if (GamificationManager.isLootOwned(activity, item.id)) {
                GamificationManager.equipLootItem(activity, item);
                HYJHomeWidgetProvider.requestUpdate(activity);
                SoundFxManager.playPetPat(activity);
                Toast.makeText(activity, "✨ 已立即裝備「" + item.icon + " " + item.name + "」！", Toast.LENGTH_SHORT).show();
                if (onChanged != null) onChanged.run();
                dlg.dismiss();
                return;
            }
            FunArcadeManager.LegacyPurchaseResult res =
                    FunArcadeManager.purchaseLegacyLimitedLoot(activity, item.id);
            Toast.makeText(activity, res.message, Toast.LENGTH_LONG).show();
            if (res.success) {
                SoundFxManager.playLevelUp(activity);
                previewView.triggerCelebration();
                refreshPreview.run();
                if (onChanged != null) onChanged.run();
            }
        });

        refreshPreview.run();
        showNestedPreviewDialog(activity, dlg, root, 0.82f);
    }

    /**
     * Non-destructive live preview & purchase modal for retired Secret Room furniture (e.g., Neon Xmas Tree).
     */
    private static void showLegacyDecorPreviewDialog(Activity activity, boolean dark,
                                                     final FunArcadeManager.RoomDecorDef decor,
                                                     final Runnable onChanged) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || decor == null) return;
        final Dialog dlg = createBottomSheetDialog(activity, dark);
        LinearLayout root = createSheetRoot(activity, dark);

        final TextView coinPill = createCoinPill(activity, dark);
        root.addView(createSheetHeader(activity, dark,
                "👀 基地家具實景預覽",
                decor.emoji + " " + decor.name + "  [" + decor.seriesLabel() + "] · " + decor.zoneLabel,
                coinPill));

        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 20));

        final EEPetView previewView = new EEPetView(activity);
        previewView.setClickable(false);
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 204));
        pvLp.bottomMargin = dp(activity, 12);
        body.addView(previewView, pvLp);

        TextView descTv = new TextView(activity);
        descTv.setText(decor.desc + "\n💡 上方已模擬擺放於你目前秘密基地右側前景的效果，購買後將立即解鎖並可自由開關擺設。");
        descTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        descTv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.bottomMargin = dp(activity, 12);
        body.addView(descTv, dLp);

        final TextView balanceHintTv = new TextView(activity);
        balanceHintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        balanceHintTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams bhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bhLp.bottomMargin = dp(activity, 10);
        body.addView(balanceHintTv, bhLp);

        final Button buyBtn = createPrimaryButton(activity, "", "#D97706");
        body.addView(buyBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46)));

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable refreshPreview = () -> {
            EEPetManager.PetState pet = EEPetManager.getState(activity);
            previewView.setRoomDecorMask(FunArcadeManager.getEquippedDecorMask(activity) | decor.bitFlag);
            previewView.updateState(pet, dark);

            int coins = FunArcadeManager.getCoins(activity);
            coinPill.setText("⚡ " + coins + " 幣");
            boolean owned = FunArcadeManager.isDecorOwned(activity, decor.bitFlag);
            boolean equipped = FunArcadeManager.isDecorEquipped(activity, decor.bitFlag);
            if (owned) {
                balanceHintTv.setText("✅ 你已擁有此絕版基地家具！");
                balanceHintTv.setTextColor(Color.parseColor(dark ? "#6EE7B7" : "#047857"));
                buyBtn.setText(equipped ? "✅ 已擺設於秘密基地（點此收納）" : "✨ 立即擺設於秘密基地");
                buyBtn.setEnabled(true);
                buyBtn.setAlpha(1f);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor(equipped ? "#475569" : "#059669"));
                bg.setCornerRadius(dp(activity, 14));
                buyBtn.setBackground(bg);
            } else if (coins >= decor.legacyShopPriceCoins) {
                balanceHintTv.setText("🏷️ 絕版返場價：⚡ " + decor.legacyShopPriceCoins + " 幣（目前持有 ⚡ " + coins + " 幣）");
                balanceHintTv.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
                buyBtn.setText("🛒 確認花費 ⚡ " + decor.legacyShopPriceCoins + " 幣購買並擺設");
                buyBtn.setEnabled(true);
                buyBtn.setAlpha(1f);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#D97706"));
                bg.setCornerRadius(dp(activity, 14));
                buyBtn.setBackground(bg);
            } else {
                int diff = decor.legacyShopPriceCoins - coins;
                balanceHintTv.setText("🏷️ 絕版返場價：⚡ " + decor.legacyShopPriceCoins + " 幣（還差 " + diff + " 幣）");
                balanceHintTv.setTextColor(Color.parseColor(dark ? "#FCA5A5" : "#DC2626"));
                buyBtn.setText("🔒 電能幣不足（還差 " + diff + " 幣）");
                buyBtn.setEnabled(false);
                buyBtn.setAlpha(0.55f);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#64748B"));
                bg.setCornerRadius(dp(activity, 14));
                buyBtn.setBackground(bg);
            }
        };

        buyBtn.setOnClickListener(v -> {
            maybeHaptic(activity, v);
            if (FunArcadeManager.isDecorOwned(activity, decor.bitFlag)) {
                boolean nowOn = FunArcadeManager.toggleRoomDecor(activity, decor.bitFlag);
                SoundFxManager.playPetPat(activity);
                Toast.makeText(activity,
                        nowOn ? ("✨ 已擺出「" + decor.name + "」") : ("📦 已收納「" + decor.name + "」"),
                        Toast.LENGTH_SHORT).show();
                refreshPreview.run();
                if (onChanged != null) onChanged.run();
                return;
            }
            FunArcadeManager.LegacyPurchaseResult res =
                    FunArcadeManager.purchaseLegacyRoomDecor(activity, decor.bitFlag);
            Toast.makeText(activity, res.message, Toast.LENGTH_LONG).show();
            if (res.success) {
                SoundFxManager.playLevelUp(activity);
                previewView.triggerCelebration();
                refreshPreview.run();
                if (onChanged != null) onChanged.run();
            }
        });

        refreshPreview.run();
        showNestedPreviewDialog(activity, dlg, root, 0.78f);
    }

    /**
     * Non-destructive live preview & purchase modal for retired Home Screen Widget skins (e.g., Xmas Polar).
     * Renders an accurate miniature Home Screen Widget mockup using the real drawable resources + live EEPetView!
     */
    private static void showLegacyWidgetSkinPreviewDialog(Activity activity, boolean dark,
                                                          final FunArcadeManager.WidgetSkinDef skin,
                                                          final Runnable onChanged) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed() || skin == null) return;
        final Dialog dlg = createBottomSheetDialog(activity, dark);
        LinearLayout root = createSheetRoot(activity, dark);

        final TextView coinPill = createCoinPill(activity, dark);
        root.addView(createSheetHeader(activity, dark,
                "👀 桌面小工具皮膚預覽",
                skin.emoji + " " + skin.name + "  [" + skin.seriesLabel() + "]",
                coinPill));

        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 20), dp(activity, 6), dp(activity, 20), dp(activity, 20));

        // Faithful miniature Home Screen Widget mockup using actual skin drawables
        LinearLayout widgetCard = new LinearLayout(activity);
        widgetCard.setOrientation(LinearLayout.HORIZONTAL);
        widgetCard.setGravity(Gravity.CENTER_VERTICAL);
        widgetCard.setPadding(dp(activity, 14), dp(activity, 14), dp(activity, 14), dp(activity, 14));
        int bgRes = R.drawable.widget_bg_xmas;
        int innerRes = R.drawable.widget_inner_xmas;
        int petFrameRes = R.drawable.widget_pet_frame_xmas;
        String subHex = "#A7F3D0";
        if (skin.id == FunArcadeManager.WIDGET_SKIN_NY27_OBSIDIAN) {
            bgRes = R.drawable.widget_bg_ny27_obsidian;
            innerRes = R.drawable.widget_inner_ny27_obsidian;
            petFrameRes = R.drawable.widget_pet_frame_ny27_obsidian;
            subHex = "#FDBA74";
        } else if (skin.id == FunArcadeManager.WIDGET_SKIN_NY27_LANTERN) {
            bgRes = R.drawable.widget_bg_ny27_lantern;
            innerRes = R.drawable.widget_inner_ny27_lantern;
            petFrameRes = R.drawable.widget_pet_frame_ny27_lantern;
            subHex = "#FECDD3";
        }
        widgetCard.setBackgroundResource(bgRes);

        LinearLayout leftCol = new LinearLayout(activity);
        leftCol.setOrientation(LinearLayout.VERTICAL);

        TextView pill = new TextView(activity);
        pill.setText("⚡ HYJ 刷題小工具");
        pill.setTextColor(Color.parseColor("#FEF08A"));
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setPadding(dp(activity, 8), dp(activity, 3), dp(activity, 8), dp(activity, 3));
        pill.setBackgroundResource(R.drawable.widget_pill_amber);
        LinearLayout.LayoutParams plLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plLp.bottomMargin = dp(activity, 8);
        leftCol.addView(pill, plLp);

        LinearLayout innerCard = new LinearLayout(activity);
        innerCard.setOrientation(LinearLayout.VERTICAL);
        innerCard.setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8));
        innerCard.setBackgroundResource(innerRes);

        TextView cdTitle = new TextView(activity);
        cdTitle.setText("段考衝刺倒數 · 14 天");
        cdTitle.setTextColor(Color.WHITE);
        cdTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        cdTitle.setTypeface(Typeface.DEFAULT_BOLD);
        innerCard.addView(cdTitle);

        TextView cdSub = new TextView(activity);
        cdSub.setText("❄️ " + skin.name + " 主題實機樣式預覽");
        cdSub.setTextColor(Color.parseColor(subHex));
        cdSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        innerCard.addView(cdSub);
        leftCol.addView(innerCard);

        LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lcLp.rightMargin = dp(activity, 12);
        widgetCard.addView(leftCol, lcLp);

        FrameLayout petBox = new FrameLayout(activity);
        petBox.setBackgroundResource(petFrameRes);
        petBox.setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        EEPetView miniPet = new EEPetView(activity);
        miniPet.setClickable(false);
        miniPet.updateState(EEPetManager.getState(activity), true);
        petBox.addView(miniPet, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        widgetCard.addView(petBox, new LinearLayout.LayoutParams(dp(activity, 98), dp(activity, 112)));

        LinearLayout.LayoutParams wcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wcLp.bottomMargin = dp(activity, 14);
        body.addView(widgetCard, wcLp);

        TextView descTv = new TextView(activity);
        descTv.setText(skin.desc + "\n💡 上方呈現實際套用至 Android 桌面小工具的漸層底色、邊框與內卡質感。");
        descTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        descTv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.bottomMargin = dp(activity, 12);
        body.addView(descTv, dLp);

        final TextView balanceHintTv = new TextView(activity);
        balanceHintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        balanceHintTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams bhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bhLp.bottomMargin = dp(activity, 10);
        body.addView(balanceHintTv, bhLp);

        final Button buyBtn = createPrimaryButton(activity, "", "#D97706");
        body.addView(buyBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46)));

        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable refreshPreview = () -> {
            int coins = FunArcadeManager.getCoins(activity);
            coinPill.setText("⚡ " + coins + " 幣");
            boolean owned = FunArcadeManager.isWidgetSkinUnlocked(activity, skin.id);
            boolean inUse = owned && FunArcadeManager.getSelectedWidgetSkin(activity) == skin.id;
            if (owned) {
                balanceHintTv.setText(inUse ? "✅ 目前桌面小工具正使用此皮膚！" : "✅ 你已擁有此絕版桌面皮膚，可隨時套用！");
                balanceHintTv.setTextColor(Color.parseColor(dark ? "#6EE7B7" : "#047857"));
                buyBtn.setText(inUse ? "✅ 目前使用中" : "🎨 立即套用到桌面小工具");
                buyBtn.setEnabled(!inUse);
                buyBtn.setAlpha(inUse ? 0.65f : 1f);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#059669"));
                bg.setCornerRadius(dp(activity, 14));
                buyBtn.setBackground(bg);
            } else if (coins >= skin.legacyShopPriceCoins) {
                balanceHintTv.setText("🏷️ 絕版返場價：⚡ " + skin.legacyShopPriceCoins + " 幣（目前持有 ⚡ " + coins + " 幣）");
                balanceHintTv.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
                buyBtn.setText("🛒 確認花費 ⚡ " + skin.legacyShopPriceCoins + " 幣購買");
                buyBtn.setEnabled(true);
                buyBtn.setAlpha(1f);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#D97706"));
                bg.setCornerRadius(dp(activity, 14));
                buyBtn.setBackground(bg);
            } else {
                int diff = skin.legacyShopPriceCoins - coins;
                balanceHintTv.setText("🏷️ 絕版返場價：⚡ " + skin.legacyShopPriceCoins + " 幣（還差 " + diff + " 幣）");
                balanceHintTv.setTextColor(Color.parseColor(dark ? "#FCA5A5" : "#DC2626"));
                buyBtn.setText("🔒 電能幣不足（還差 " + diff + " 幣）");
                buyBtn.setEnabled(false);
                buyBtn.setAlpha(0.55f);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#64748B"));
                bg.setCornerRadius(dp(activity, 14));
                buyBtn.setBackground(bg);
            }
        };

        buyBtn.setOnClickListener(v -> {
            maybeHaptic(activity, v);
            if (FunArcadeManager.isWidgetSkinUnlocked(activity, skin.id)) {
                FunArcadeManager.setSelectedWidgetSkin(activity, skin.id);
                SoundFxManager.playGachaOpen(activity, 1);
                Toast.makeText(activity, "🎨 已套用「" + skin.emoji + " " + skin.name + "」桌面皮膚！", Toast.LENGTH_SHORT).show();
                refreshPreview.run();
                if (onChanged != null) onChanged.run();
                dlg.dismiss();
                return;
            }
            FunArcadeManager.LegacyPurchaseResult res =
                    FunArcadeManager.purchaseLegacyWidgetSkin(activity, skin.id);
            Toast.makeText(activity, res.message, Toast.LENGTH_LONG).show();
            if (res.success) {
                SoundFxManager.playLevelUp(activity);
                refreshPreview.run();
                if (onChanged != null) onChanged.run();
            }
        });

        refreshPreview.run();
        showNestedPreviewDialog(activity, dlg, root, 0.72f);
    }

    /**
     * Shows a child preview bottom sheet WITHOUT replacing or dismissing the parent shop sheet in ACTIVE_SHEETS.
     */
    private static void showNestedPreviewDialog(Activity activity, Dialog dlg, View content, float maxHeightRatio) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        dlg.setContentView(BottomSheetDragHelper.wrap(dlg, content, true));
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * maxHeightRatio);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxH);
        }
        BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, dlg);
        dlg.show();
    }

    // ==================== 3. Weekly EE Boss Raid Arena Sheet ====================

    public static void showBossRaidSheet(Activity activity, boolean dark, Runnable onUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        FunArcadeManager.ensureInitialized(activity);

        final Dialog sheet = createBottomSheetDialog(activity, dark);
        LinearLayout outerRoot = createSheetRoot(activity, dark);

        final TextView coinPill = createCoinPill(activity, dark);
        outerRoot.addView(createSheetHeader(activity, dark, "⚔️ 每週考前魔王討伐戰",
                "刷題答對、連擊暴擊與每日必殺技都能重創魔王，擊倒贏豐厚獎勵！", coinPill));

        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 20), dp(activity, 6), dp(activity, 20), dp(activity, 22));

        // Arena Card
        final LinearLayout arenaCard = new LinearLayout(activity);
        arenaCard.setOrientation(LinearLayout.VERTICAL);
        arenaCard.setGravity(Gravity.CENTER_HORIZONTAL);
        arenaCard.setPadding(dp(activity, 18), dp(activity, 18), dp(activity, 18), dp(activity, 18));
        GradientDrawable aBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#1E1B4B"), Color.parseColor("#31103F")});
        aBg.setCornerRadius(dp(activity, 22));
        aBg.setStroke(dp(activity, 1), Color.parseColor("#A855F7"));
        arenaCard.setBackground(aBg);

        final TextView bossTierBadge = new TextView(activity);
        bossTierBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        bossTierBadge.setTypeface(Typeface.DEFAULT_BOLD);
        bossTierBadge.setTextColor(Color.WHITE);
        bossTierBadge.setPadding(dp(activity, 10), dp(activity, 3), dp(activity, 10), dp(activity, 3));
        GradientDrawable btBg = new GradientDrawable();
        btBg.setColor(Color.parseColor("#E11D48"));
        btBg.setCornerRadius(dp(activity, 99));
        bossTierBadge.setBackground(btBg);
        arenaCard.addView(bossTierBadge);

        final TextView bossEmojiTv = new TextView(activity);
        bossEmojiTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 56f);
        bossEmojiTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams beLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        beLp.topMargin = dp(activity, 8);
        arenaCard.addView(bossEmojiTv, beLp);

        final TextView bossNameTv = new TextView(activity);
        bossNameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        bossNameTv.setTypeface(Typeface.DEFAULT_BOLD);
        bossNameTv.setTextColor(Color.WHITE);
        bossNameTv.setGravity(Gravity.CENTER);
        arenaCard.addView(bossNameTv);

        final TextView bossSubTv = new TextView(activity);
        bossSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        bossSubTv.setTextColor(Color.parseColor("#DDD6FE"));
        bossSubTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bsubLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bsubLp.topMargin = dp(activity, 4);
        arenaCard.addView(bossSubTv, bsubLp);

        // Weight-based Smooth Animated HP Bar (NEVER collapses to 0px & adapts automatically to any width/rotation!)
        LinearLayout hpTrack = new LinearLayout(activity);
        hpTrack.setOrientation(LinearLayout.HORIZONTAL);
        hpTrack.setWeightSum(1f);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setColor(Color.parseColor("#33FFFFFF"));
        trackBg.setCornerRadius(dp(activity, 99));
        hpTrack.setBackground(trackBg);
        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 16));
        htLp.topMargin = dp(activity, 14);

        final View hpFill = new View(activity);
        GradientDrawable fillBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#EF4444"), Color.parseColor("#F59E0B")});
        fillBg.setCornerRadius(dp(activity, 99));
        hpFill.setBackground(fillBg);
        final View hpRest = new View(activity);
        hpTrack.addView(hpFill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        hpTrack.addView(hpRest, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f));
        arenaCard.addView(hpTrack, htLp);

        final TextView hpTextTv = new TextView(activity);
        hpTextTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        hpTextTv.setTypeface(Typeface.DEFAULT_BOLD);
        hpTextTv.setTextColor(Color.parseColor("#FEF08A"));
        hpTextTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hpTxtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hpTxtLp.topMargin = dp(activity, 6);
        arenaCard.addView(hpTextTv, hpTxtLp);

        final float totalCritMult = 1.85f + PetPowerupManager.getCritDamageBonusMultiplier(activity);
        final TextView critBuffTv = new TextView(activity);
        critBuffTv.setText(String.format(Locale.US, "🔥 滿分蛋糕必暴擊 Buff 生效中！下次強攻保證 %.2f× 超級暴擊！", totalCritMult));
        critBuffTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        critBuffTv.setTypeface(Typeface.DEFAULT_BOLD);
        critBuffTv.setTextColor(Color.parseColor("#FDE68A"));
        critBuffTv.setGravity(Gravity.CENTER);
        critBuffTv.setVisibility(View.GONE);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = dp(activity, 6);
        arenaCard.addView(critBuffTv, cbLp);

        body.addView(arenaCard);

        final TextView battleLogTv = new TextView(activity);
        battleLogTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        battleLogTv.setTypeface(Typeface.DEFAULT_BOLD);
        battleLogTv.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10));
        GradientDrawable blBg = new GradientDrawable();
        blBg.setColor(Color.parseColor(dark ? "#1E293B" : "#FEF2F2"));
        blBg.setCornerRadius(dp(activity, 14));
        battleLogTv.setBackground(blBg);
        battleLogTv.setTextColor(Color.parseColor(dark ? "#FCA5A5" : "#B91C1C"));
        battleLogTv.setVisibility(View.GONE);
        LinearLayout.LayoutParams blLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blLp.topMargin = dp(activity, 12);
        body.addView(battleLogTv, blLp);

        final Button ultBtn = createPrimaryButton(activity, "⚡ 施放每日免費必殺技 (-32 HP)", "#E11D48");
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48));
        uLp.topMargin = dp(activity, 12);
        body.addView(ultBtn, uLp);

        final Button overdriveBtn = createPrimaryButton(activity, "🔥 高壓超載轟炸 (-42 HP · 20 幣)", "#EA580C");
        LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
        oLp.topMargin = dp(activity, 8);
        body.addView(overdriveBtn, oLp);

        final float[] displayedHpRatio = {1f};
        final ValueAnimator[] hpAnimRef = {null};
        final ObjectAnimator[] bossShakeRef = {null};

        final Runnable refreshBossUi = () -> {
            FunArcadeManager.BossState bs = FunArcadeManager.getBossState(activity);
            int coins = FunArcadeManager.getCoins(activity);
            coinPill.setText("⚡ " + coins + " 幣");
            bossTierBadge.setText("本週魔王 · Lv." + bs.tier + "  |  累計討伐 " + bs.totalKills + " 次");
            bossEmojiTv.setText(bs.boss.emoji);
            bossNameTv.setText(bs.boss.name);
            bossSubTv.setText(bs.boss.subtitle);
            hpTextTv.setText("❤️ HP " + bs.currentHp + " / " + bs.maxHp);
            critBuffTv.setVisibility(bs.critBuffReady ? View.VISIBLE : View.GONE);

            final float targetRatio = Math.max(0.03f, Math.min(1f, bs.currentHp / (float) Math.max(1, bs.maxHp)));
            if (hpAnimRef[0] != null) hpAnimRef[0].cancel();
            ValueAnimator hpAnim = ValueAnimator.ofFloat(displayedHpRatio[0], targetRatio);
            hpAnim.setDuration(260L);
            hpAnim.setInterpolator(new DecelerateInterpolator(2f));
            hpAnim.addUpdateListener(a -> {
                float r = (Float) a.getAnimatedValue();
                displayedHpRatio[0] = r;
                ((LinearLayout.LayoutParams) hpFill.getLayoutParams()).weight = r;
                ((LinearLayout.LayoutParams) hpRest.getLayoutParams()).weight = Math.max(0f, 1f - r);
                hpTrack.requestLayout();
            });
            hpAnimRef[0] = hpAnim;
            hpAnim.start();

            ultBtn.setEnabled(bs.dailyUltAvailable);
            ultBtn.setAlpha(bs.dailyUltAvailable ? 1f : 0.48f);
            ultBtn.setText(bs.dailyUltAvailable ? "⚡ 施放每日免費必殺技 (-32 HP)" : "✅ 今日免費必殺技已施放");

            boolean canPaid = bs.remainingPaidStrikes > 0 && coins >= FunArcadeManager.PAID_BOSS_STRIKE_COST;
            overdriveBtn.setEnabled(bs.remainingPaidStrikes > 0);
            overdriveBtn.setAlpha(canPaid ? 1f : 0.55f);
            overdriveBtn.setText(bs.remainingPaidStrikes > 0
                    ? ("🔥 高壓超載轟炸 (-42 HP · " + FunArcadeManager.PAID_BOSS_STRIKE_COST
                    + " 幣，剩 " + bs.remainingPaidStrikes + "/" + FunArcadeManager.MAX_DAILY_PAID_BOSS_STRIKES + " 次)")
                    : "✅ 今日高壓超載次數已用完");
        };

        final Runnable shakeBoss = () -> {
            if (bossShakeRef[0] != null) bossShakeRef[0].cancel();
            ObjectAnimator hitShake = ObjectAnimator.ofFloat(
                    bossEmojiTv, "translationX", 0f, -18f, 18f, -12f, 12f, -5f, 5f, 0f);
            hitShake.setDuration(400L);
            bossShakeRef[0] = hitShake;
            hitShake.start();
        };

        // Admin-only direct Boss Raid controls (shown ONLY when logged into a verified website admin account!)
        if (EEPetManager.isAdminSession(activity)) {
            LinearLayout adminBossRow = new LinearLayout(activity);
            adminBossRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            abLp.topMargin = dp(activity, 10);

            Button adminHitBtn = createPrimaryButton(activity, "👑 直接重擊 (-100 HP)", "#0D9488");
            adminHitBtn.setOnClickListener(v -> {
                maybeHaptic(activity, v);
                FunArcadeManager.BossAttackResult res = FunArcadeManager.adminStrikeBoss(activity, 100, false);
                if (res == null) return;
                shakeBoss.run();
                if (res.defeated) SoundFxManager.playLevelUp(activity);
                else SoundFxManager.playQuizCorrect(activity, res.critical ? 10 : 5);
                battleLogTv.setText(res.summaryText);
                battleLogTv.setVisibility(View.VISIBLE);
                refreshBossUi.run();
                if (onUpdated != null) onUpdated.run();
            });
            LinearLayout.LayoutParams ahLp = new LinearLayout.LayoutParams(0, dp(activity, 44), 1f);
            ahLp.rightMargin = dp(activity, 8);
            adminBossRow.addView(adminHitBtn, ahLp);

            Button adminKillBtn = createPrimaryButton(activity, "💥 一鍵擊倒魔王", "#0F766E");
            adminKillBtn.setOnClickListener(v -> {
                maybeHaptic(activity, v);
                FunArcadeManager.BossAttackResult res = FunArcadeManager.adminStrikeBoss(activity, 0, true);
                if (res == null) return;
                shakeBoss.run();
                SoundFxManager.playLevelUp(activity);
                battleLogTv.setText(res.summaryText);
                battleLogTv.setVisibility(View.VISIBLE);
                refreshBossUi.run();
                if (onUpdated != null) onUpdated.run();
            });
            adminBossRow.addView(adminKillBtn, new LinearLayout.LayoutParams(0, dp(activity, 44), 1f));
            body.addView(adminBossRow, abLp);
        }

        // Combat Guide Card
        TextView guideTv = new TextView(activity);
        guideTv.setText(String.format(Locale.US, "📖 討伐指南\n"
                + "• 刷題答對：每題自動攻擊魔王（連擊 3 題以上有機率觸發 %.2f× 暴擊！）\n"
                + "• 複習里程碑：勾選考前清單 (-18 HP) 與拍錯題入圖庫 (-15 HP)\n"
                + "• 討伐成功獎勵：+100~180 電能幣 ＋ 盲盒抽獎券 ×1 ＋ +55~100 EXP，並解鎖更強 Lv. 魔王！", totalCritMult));
        guideTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        guideTv.setLineSpacing(dp(activity, 3), 1f);
        guideTv.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
        GradientDrawable gBg = new GradientDrawable();
        gBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
        gBg.setCornerRadius(dp(activity, 14));
        guideTv.setBackground(gBg);
        guideTv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gLp.topMargin = dp(activity, 12);
        body.addView(guideTv, gLp);

        scroll.addView(body);
        outerRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        ultBtn.setOnClickListener(v -> {
            maybeHaptic(activity, v);
            FunArcadeManager.BossAttackResult res = FunArcadeManager.triggerDailyBossUltimate(activity);
            if (res == null) {
                Toast.makeText(activity, "今日免費必殺技已經用過囉！", Toast.LENGTH_SHORT).show();
                refreshBossUi.run();
                return;
            }
            shakeBoss.run();
            if (res.defeated) SoundFxManager.playLevelUp(activity);
            else SoundFxManager.playQuizCorrect(activity, res.critical ? 5 : 3);
            battleLogTv.setText(res.summaryText);
            battleLogTv.setVisibility(View.VISIBLE);
            refreshBossUi.run();
            if (onUpdated != null) onUpdated.run();
        });

        overdriveBtn.setOnClickListener(v -> {
            maybeHaptic(activity, v);
            int coins = FunArcadeManager.getCoins(activity);
            if (coins < FunArcadeManager.PAID_BOSS_STRIKE_COST) {
                Toast.makeText(activity,
                        "電能幣不足（需要 " + FunArcadeManager.PAID_BOSS_STRIKE_COST + " 幣）",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            FunArcadeManager.BossAttackResult res = FunArcadeManager.triggerPaidBossOverdrive(activity);
            if (res == null) {
                Toast.makeText(activity, "今日超載轟炸次數已達上限！", Toast.LENGTH_SHORT).show();
                refreshBossUi.run();
                return;
            }
            shakeBoss.run();
            if (res.defeated) SoundFxManager.playLevelUp(activity);
            else SoundFxManager.playQuizCorrect(activity, res.critical ? 10 : 5);
            battleLogTv.setText(res.summaryText);
            battleLogTv.setVisibility(View.VISIBLE);
            refreshBossUi.run();
            if (onUpdated != null) onUpdated.run();
        });

        // Set initial HP weight immediately before showing
        FunArcadeManager.BossState initBs = FunArcadeManager.getBossState(activity);
        displayedHpRatio[0] = Math.max(0.03f, Math.min(1f, initBs.currentHp / (float) Math.max(1, initBs.maxHp)));
        ((LinearLayout.LayoutParams) hpFill.getLayoutParams()).weight = displayedHpRatio[0];
        ((LinearLayout.LayoutParams) hpRest.getLayoutParams()).weight = Math.max(0f, 1f - displayedHpRatio[0]);
        refreshBossUi.run();

        showSheet(activity, sheet, outerRoot, 0.88f, null, null, () -> {
            if (hpAnimRef[0] != null) hpAnimRef[0].cancel();
            if (bossShakeRef[0] != null) bossShakeRef[0].cancel();
        });
    }

    // ==================== 4. Secret Room Decor Studio Sheet ====================

    public static void showRoomDecorSheet(Activity activity, boolean dark, Runnable onUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        FunArcadeManager.ensureInitialized(activity);

        final Dialog sheet = createBottomSheetDialog(activity, dark);
        LinearLayout outerRoot = createSheetRoot(activity, dark);

        final TextView coinPill = createCoinPill(activity, dark);
        outerRoot.addView(createSheetHeader(activity, dark, "🏠 電寶秘密基地裝潢",
                "切換牆地材質、拖曳排版家具、儲存 3 套房型藍圖，並同步到桌面小工具！", coinPill));

        final EEPetView previewPet = new EEPetView(activity);
        LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 184));
        pvLp.leftMargin = dp(activity, 20);
        pvLp.rightMargin = dp(activity, 20);
        pvLp.bottomMargin = dp(activity, 6);
        outerRoot.addView(previewPet, pvLp);

        final boolean[] dragMode = {false};
        final int[] selectedDragBit = {0};
        final float[] touchStart = {0f, 0f, 0f, 0f};

        previewPet.setOnTouchListener((v, ev) -> {
            if (!dragMode[0] || selectedDragBit[0] == 0) return false;
            int w = Math.max(1, v.getWidth());
            int h = Math.max(1, v.getHeight());
            int act = ev.getActionMasked();
            if (act == android.view.MotionEvent.ACTION_DOWN) {
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                float[] cur = PetPowerupManager.getDecorOffset(activity, selectedDragBit[0]);
                touchStart[0] = ev.getX();
                touchStart[1] = ev.getY();
                touchStart[2] = cur[0];
                touchStart[3] = cur[1];
                return true;
            } else if (act == android.view.MotionEvent.ACTION_MOVE) {
                float dx = touchStart[2] + (ev.getX() - touchStart[0]) / w;
                float dy = touchStart[3] + (ev.getY() - touchStart[1]) / h;
                previewPet.setDecorOffsetLocal(selectedDragBit[0], dx, dy);
                return true;
            } else if (act == android.view.MotionEvent.ACTION_CANCEL) {
                previewPet.setDecorOffsetLocal(selectedDragBit[0], touchStart[2], touchStart[3]);
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            } else if (act == android.view.MotionEvent.ACTION_UP) {
                float dx = touchStart[2] + (ev.getX() - touchStart[0]) / w;
                float dy = touchStart[3] + (ev.getY() - touchStart[1]) / h;
                if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(false);
                if (Math.abs(dx - touchStart[2]) > 0.001f || Math.abs(dy - touchStart[3]) > 0.001f) {
                    PetPowerupManager.setDecorOffset(activity, selectedDragBit[0], dx, dy);
                    if (onUpdated != null) onUpdated.run();
                }
                return true;
            }
            return false;
        });

        ScrollView scroll = new ScrollView(activity);
        final LinearLayout listContainer = new LinearLayout(activity);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 22));
        scroll.addView(listContainer);
        outerRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] rebuildRef = new Runnable[1];
        rebuildRef[0] = () -> {
            int coins = FunArcadeManager.getCoins(activity);
            coinPill.setText("⚡ " + coins + " 幣");
            int equippedMask = FunArcadeManager.getEquippedDecorMask(activity);
            int curTheme = PetPowerupManager.getSelectedRoomTheme(activity);
            previewPet.setRoomDecorMask(equippedMask);
            previewPet.setRoomThemeId(curTheme);
            previewPet.setDecorOffsetsFromJson(PetPowerupManager.getDecorOffsetsJson(activity));
            previewPet.updateState(EEPetManager.getState(activity), dark);

            // Auto-pick first equipped item if selectedDragBit is invalid
            if (selectedDragBit[0] == 0 || (equippedMask & selectedDragBit[0]) == 0) {
                selectedDragBit[0] = 0;
                for (FunArcadeManager.RoomDecorDef d : FunArcadeManager.ROOM_DECORS) {
                    if ((equippedMask & d.bitFlag) != 0) {
                        selectedDragBit[0] = d.bitFlag;
                        break;
                    }
                }
            }

            listContainer.removeAllViews();

            // ---- Section 1: Drag-to-Place Control Strip ----
            LinearLayout dragBar = new LinearLayout(activity);
            dragBar.setOrientation(LinearLayout.HORIZONTAL);
            dragBar.setGravity(Gravity.CENTER_VERTICAL);
            Button toggleDragBtn = createCompactPillButton(activity,
                    dragMode[0] ? "🖐 拖曳中（點此結束）" : "🖐 開啟拖曳排版",
                    dragMode[0] ? "#059669" : "#2563EB");
            toggleDragBtn.setOnClickListener(v -> {
                dragMode[0] = !dragMode[0];
                Toast.makeText(activity,
                        dragMode[0] ? "請選下方一件已擺設家具，直接在上方舞台拖曳位置！" : "已關閉拖曳排版模式",
                        Toast.LENGTH_SHORT).show();
                rebuildRef[0].run();
            });
            LinearLayout.LayoutParams tdLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tdLp.rightMargin = dp(activity, 8);
            dragBar.addView(toggleDragBtn, tdLp);

            Button resetPosBtn = createCompactPillButton(activity, "↺ 重置位置", "#475569");
            resetPosBtn.setOnClickListener(v -> {
                PetPowerupManager.resetAllDecorOffsets(activity);
                Toast.makeText(activity, "已將所有家具重置回預設位置", Toast.LENGTH_SHORT).show();
                rebuildRef[0].run();
                if (onUpdated != null) onUpdated.run();
            });
            dragBar.addView(resetPosBtn);
            LinearLayout.LayoutParams dbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dbLp.bottomMargin = dp(activity, 6);
            listContainer.addView(dragBar, dbLp);

            if (dragMode[0]) {
                HorizontalScrollView hs = new HorizontalScrollView(activity);
                hs.setHorizontalScrollBarEnabled(false);
                LinearLayout pickRow = new LinearLayout(activity);
                pickRow.setOrientation(LinearLayout.HORIZONTAL);
                int countEq = 0;
                for (final FunArcadeManager.RoomDecorDef d : FunArcadeManager.ROOM_DECORS) {
                    if ((equippedMask & d.bitFlag) == 0) continue;
                    countEq++;
                    boolean sel = (selectedDragBit[0] == d.bitFlag);
                    Button ch = createCompactPillButton(activity, d.emoji + " " + d.name,
                            sel ? "#D97706" : (dark ? "#334155" : "#64748B"));
                    LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    cLp.rightMargin = dp(activity, 6);
                    ch.setOnClickListener(v -> {
                        selectedDragBit[0] = d.bitFlag;
                        rebuildRef[0].run();
                    });
                    pickRow.addView(ch, cLp);
                }
                if (countEq == 0) {
                    TextView hint = new TextView(activity);
                    hint.setText("目前沒有已擺設的家具，請先購買並擺出家具後再拖曳！");
                    hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                    hint.setTextColor(Color.parseColor("#F59E0B"));
                    pickRow.addView(hint);
                }
                hs.addView(pickRow);
                LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                hsLp.bottomMargin = dp(activity, 8);
                listContainer.addView(hs, hsLp);
            }

            // ---- Section 2: 4 Wall/Floor Themes ----
            TextView themeLabel = new TextView(activity);
            themeLabel.setText("🧱 牆面／地板材質主題");
            themeLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            themeLabel.setTypeface(Typeface.DEFAULT_BOLD);
            themeLabel.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
            LinearLayout.LayoutParams tlLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlLp.bottomMargin = dp(activity, 6);
            listContainer.addView(themeLabel, tlLp);

            HorizontalScrollView themeScroll = new HorizontalScrollView(activity);
            themeScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout themeRow = new LinearLayout(activity);
            themeRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int t = 0; t < PetPowerupManager.ROOM_THEME_NAMES.length; t++) {
                final int tid = t;
                boolean tOwned = PetPowerupManager.isRoomThemeOwned(activity, tid);
                boolean tSel = (curTheme == tid);
                int cost = PetPowerupManager.ROOM_THEME_COSTS[tid];
                String label = PetPowerupManager.ROOM_THEME_NAMES[tid]
                        + (tSel ? " ✓" : (tOwned ? "" : (" (⚡" + cost + ")")));
                Button tBtn = createCompactPillButton(activity, label,
                        tSel ? "#7C3AED" : (tOwned ? "#334155" : (coins >= cost ? "#D97706" : "#64748B")));
                tBtn.setOnClickListener(v -> {
                    if (PetPowerupManager.buyOrSelectRoomTheme(activity, tid)) {
                        SoundFxManager.playPetPat(activity);
                        Toast.makeText(activity, "🧱 已切換材質「" + PetPowerupManager.ROOM_THEME_NAMES[tid] + "」",
                                Toast.LENGTH_SHORT).show();
                        rebuildRef[0].run();
                        if (onUpdated != null) onUpdated.run();
                    } else {
                        Toast.makeText(activity, "電能幣不足（需要 " + cost + " 幣）", Toast.LENGTH_SHORT).show();
                    }
                });
                LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tbLp.rightMargin = dp(activity, 6);
                themeRow.addView(tBtn, tbLp);
            }
            themeScroll.addView(themeRow);
            LinearLayout.LayoutParams tsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tsLp.bottomMargin = dp(activity, 10);
            listContainer.addView(themeScroll, tsLp);

            // ---- Section 3: 3 Saved Room Blueprints (A/B/C) ----
            TextView bpLabel = new TextView(activity);
            bpLabel.setText("📐 房型藍圖（最多 3 套一鍵儲存／套用）");
            bpLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            bpLabel.setTypeface(Typeface.DEFAULT_BOLD);
            bpLabel.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
            LinearLayout.LayoutParams blLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blLp.bottomMargin = dp(activity, 6);
            listContainer.addView(bpLabel, blLp);

            LinearLayout bpRow = new LinearLayout(activity);
            bpRow.setOrientation(LinearLayout.HORIZONTAL);
            String[] slotNames = {"藍圖 A", "藍圖 B", "藍圖 C"};
            for (int s = 0; s < 3; s++) {
                final int slot = s;
                boolean saved = PetPowerupManager.hasBlueprint(activity, slot);
                LinearLayout bpCol = new LinearLayout(activity);
                bpCol.setOrientation(LinearLayout.VERTICAL);
                bpCol.setPadding(dp(activity, 6), dp(activity, 6), dp(activity, 6), dp(activity, 6));
                GradientDrawable bpBg = new GradientDrawable();
                bpBg.setCornerRadius(dp(activity, 12));
                bpBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
                bpBg.setStroke(dp(activity, 1), Color.parseColor(saved ? "#F59E0B" : (dark ? "#334155" : "#CBD5E1")));
                bpCol.setBackground(bpBg);

                Button saveBtn = createCompactPillButton(activity, "💾 存" + slotNames[slot], "#0284C7");
                saveBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                saveBtn.setOnClickListener(v -> {
                    PetPowerupManager.saveRoomBlueprint(activity, slot);
                    Toast.makeText(activity, "已將目前裝潢儲存至「" + slotNames[slot] + "」！", Toast.LENGTH_SHORT).show();
                    rebuildRef[0].run();
                });
                bpCol.addView(saveBtn, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                Button loadBtn = createCompactPillButton(activity, saved ? "✨ 套用" : "尚無存檔",
                        saved ? "#059669" : "#64748B");
                loadBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                loadBtn.setAlpha(saved ? 1f : 0.55f);
                loadBtn.setOnClickListener(v -> {
                    if (!saved) {
                        Toast.makeText(activity, "請先按「存" + slotNames[slot] + "」建立藍圖！", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (PetPowerupManager.loadRoomBlueprint(activity, slot)) {
                        SoundFxManager.playGachaOpen(activity, 1);
                        Toast.makeText(activity, "已套用「" + slotNames[slot] + "」裝潢配置！", Toast.LENGTH_SHORT).show();
                        rebuildRef[0].run();
                        if (onUpdated != null) onUpdated.run();
                    }
                });
                LinearLayout.LayoutParams lBtnLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lBtnLp.topMargin = dp(activity, 4);
                bpCol.addView(loadBtn, lBtnLp);

                LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (s < 2) colLp.rightMargin = dp(activity, 6);
                bpRow.addView(bpCol, colLp);
            }
            LinearLayout.LayoutParams bprLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bprLp.bottomMargin = dp(activity, 12);
            listContainer.addView(bpRow, bprLp);

            // ---- Section 4: Furniture List ----
            for (final FunArcadeManager.RoomDecorDef decor : FunArcadeManager.ROOM_DECORS) {
                boolean owned = FunArcadeManager.isDecorOwned(activity, decor.bitFlag);
                boolean equipped = FunArcadeManager.isDecorEquipped(activity, decor.bitFlag);

                LinearLayout card = new LinearLayout(activity);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
                GradientDrawable cBg = new GradientDrawable();
                cBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
                cBg.setCornerRadius(dp(activity, 16));
                cBg.setStroke(dp(activity, 1), Color.parseColor(
                        equipped ? "#10B981" : (dark ? "#334155" : "#E2E8F0")));
                card.setBackground(cBg);

                TextView emojiTv = new TextView(activity);
                emojiTv.setText(decor.emoji);
                emojiTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f);
                emojiTv.setPadding(0, 0, dp(activity, 12), 0);
                card.addView(emojiTv);

                LinearLayout info = new LinearLayout(activity);
                info.setOrientation(LinearLayout.VERTICAL);
                TextView nameTv = new TextView(activity);
                nameTv.setText(decor.name + " · " + decor.zoneLabel
                        + (decor.isLegacyShopItem() ? "  [🎄 絕版限定]" : ""));
                nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                nameTv.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
                info.addView(nameTv);

                TextView descTv = new TextView(activity);
                descTv.setText(decor.desc);
                descTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                descTv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
                info.addView(descTv);
                card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                String btnLabel;
                String btnHex;
                if (!owned) {
                    if (decor.isLegacyShopItem()) {
                        btnLabel = "⏳ 返場";
                        btnHex = "#B45309";
                    } else {
                        btnLabel = "⚡ " + decor.coinCost + " 幣";
                        btnHex = coins >= decor.coinCost ? "#2563EB" : "#64748B";
                    }
                } else if (equipped) {
                    btnLabel = "✅ 已擺設";
                    btnHex = "#059669";
                } else {
                    btnLabel = "⬜ 擺出來";
                    btnHex = "#475569";
                }

                Button actionBtn = createCompactPillButton(activity, btnLabel, btnHex);
                actionBtn.setOnClickListener(v -> {
                    maybeHaptic(activity, v);
                    if (!owned) {
                        if (decor.isLegacyShopItem()) {
                            sheet.dismiss();
                            showSnackShopSheet(activity, dark, SHOP_TAB_LEGACY, null, onUpdated);
                            return;
                        }
                        if (FunArcadeManager.buyRoomDecor(activity, decor.bitFlag)) {
                            SoundFxManager.playGachaOpen(activity, 1);
                            previewPet.triggerReaction(EEPetView.REACTION_EAT);
                            Toast.makeText(activity, "🏠 已購買並擺設「" + decor.name + "」！", Toast.LENGTH_SHORT).show();
                            rebuildRef[0].run();
                            if (onUpdated != null) onUpdated.run();
                        } else {
                            Toast.makeText(activity,
                                    "電能幣不足（還差 " + (decor.coinCost - FunArcadeManager.getCoins(activity)) + " 幣）",
                                    Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        boolean nowOn = FunArcadeManager.toggleRoomDecor(activity, decor.bitFlag);
                        SoundFxManager.playPetPat(activity);
                        Toast.makeText(activity,
                                nowOn ? ("✨ 已擺出「" + decor.name + "」") : ("📦 已暫時收納「" + decor.name + "」"),
                                Toast.LENGTH_SHORT).show();
                        rebuildRef[0].run();
                        if (onUpdated != null) onUpdated.run();
                    }
                });
                card.addView(actionBtn);

                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cLp.bottomMargin = dp(activity, 9);
                listContainer.addView(card, cLp);
            }
        };

        rebuildRef[0].run();
        showSheet(activity, sheet, outerRoot, 0.90f, null, null, null);
    }

    // ==================== 5. Home Screen Widget Skins & Live Pet Sheet ====================

    public static void showWidgetCustomizerSheet(Activity activity, boolean dark, Runnable onUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        FunArcadeManager.ensureInitialized(activity);

        final Dialog sheet = createBottomSheetDialog(activity, dark);
        LinearLayout outerRoot = createSheetRoot(activity, dark);

        final TextView unlockPill = createCoinPill(activity, dark);
        outerRoot.addView(createSheetHeader(activity, dark, "🎨 桌面動態電寶＆皮膚設定",
                "開啟 12 幀流暢動態電寶，並替換從幸運轉盤抽到的專屬桌面皮膚！", unlockPill));

        ScrollView scroll = new ScrollView(activity);
        final LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 22));
        scroll.addView(body);
        outerRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] rebuildRef = new Runnable[1];
        rebuildRef[0] = () -> {
            Set<Integer> unlocked = FunArcadeManager.getUnlockedWidgetSkinIds(activity);
            int selected = FunArcadeManager.getSelectedWidgetSkin(activity);
            unlockPill.setText("🎨 " + unlocked.size() + " / " + FunArcadeManager.WIDGET_SKINS.length + " 款");

            body.removeAllViews();

            body.addView(createToggleRow(activity, dark,
                    "✨ 桌面高畫質動態 EE 電寶（12 幀無縫循環）",
                    "開啟後以 Retina 全彩高畫質流暢漂浮、自然眨眼與電光閃動（關閉則切換為完全零耗電高畫質靜態圖）",
                    FunArcadeManager.isWidgetAnimEnabled(activity),
                    checked -> {
                        FunArcadeManager.setWidgetAnimEnabled(activity, checked);
                        SoundFxManager.playPetPat(activity);
                        Toast.makeText(activity,
                                checked ? "✨ 已開啟高畫質 12 幀動態電寶並刷新小工具！" : "🔋 已切換為省電高畫質靜態電寶模式",
                                Toast.LENGTH_SHORT).show();
                        if (onUpdated != null) onUpdated.run();
                    }));

            body.addView(createToggleRow(activity, dark,
                    "🔧 桌面電寶相容模式（桌面顯示空白時開啟）",
                    "少數廠牌桌面若阻擋跨程序高畫質圖檔讀取導致電寶空白，開啟此項將改採內嵌點陣圖傳送確保正常顯示",
                    FunArcadeManager.isWidgetCompatBitmapMode(activity),
                    checked -> {
                        FunArcadeManager.setWidgetCompatBitmapMode(activity, checked);
                        SoundFxManager.playPetPat(activity);
                        Toast.makeText(activity,
                                checked ? "🔧 已切換為桌面相容模式並強制刷新小工具" : "💎 已切回 Retina 高畫質模式並刷新小工具",
                                Toast.LENGTH_SHORT).show();
                        if (onUpdated != null) onUpdated.run();
                    }));

            body.addView(createToggleRow(activity, dark,
                    "🏮 桌面顯示今日考運靈籤金句",
                    "每日抽完考運靈籤後，同步在桌面小工具顯示專屬好運短句",
                    FunArcadeManager.isWidgetFortuneEnabled(activity),
                    checked -> {
                        FunArcadeManager.setWidgetFortuneEnabled(activity, checked);
                        SoundFxManager.playPetPat(activity);
                        if (onUpdated != null) onUpdated.run();
                    }));

            TextView sectionTv = new TextView(activity);
            sectionTv.setText("🎨 選擇桌面小工具皮膚（5 款轉盤限定含 2027 曜黑赤金＋絕版返場）");
            sectionTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            sectionTv.setTypeface(Typeface.DEFAULT_BOLD);
            sectionTv.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(activity, 8);
            sLp.bottomMargin = dp(activity, 8);
            body.addView(sectionTv, sLp);

            for (final FunArcadeManager.WidgetSkinDef skin : FunArcadeManager.WIDGET_SKINS) {
                boolean isUnlocked = unlocked.contains(skin.id);
                boolean isSelected = (skin.id == selected);

                LinearLayout card = new LinearLayout(activity);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
                GradientDrawable cBg = new GradientDrawable();
                cBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
                cBg.setCornerRadius(dp(activity, 16));
                cBg.setStroke(dp(activity, isSelected ? 2 : 1), Color.parseColor(
                        isSelected ? "#3B82F6" : (dark ? "#334155" : "#E2E8F0")));
                card.setBackground(cBg);

                TextView swatch = new TextView(activity);
                swatch.setText(skin.emoji);
                swatch.setGravity(Gravity.CENTER);
                swatch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
                GradientDrawable swBg = new GradientDrawable();
                swBg.setShape(GradientDrawable.OVAL);
                swBg.setColor(Color.parseColor(skin.previewHex));
                swBg.setStroke(dp(activity, 1), Color.parseColor("#94A3B8"));
                swatch.setBackground(swBg);
                LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 40));
                swLp.rightMargin = dp(activity, 12);
                card.addView(swatch, swLp);

                LinearLayout info = new LinearLayout(activity);
                info.setOrientation(LinearLayout.VERTICAL);
                TextView nameTv = new TextView(activity);
                nameTv.setText(skin.name + "  [" + skin.rarityLabel + "]");
                nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                nameTv.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
                info.addView(nameTv);

                TextView descTv = new TextView(activity);
                descTv.setText(skin.desc);
                descTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                descTv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
                info.addView(descTv);
                card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                String btnLabel = isSelected ? "✅ 使用中"
                        : (isUnlocked ? "套用" : (skin.isLegacyShopItem() ? "⏳ 返場" : "🎡 去抽"));
                String btnHex = isSelected ? "#059669"
                        : (isUnlocked ? "#2563EB" : (skin.isLegacyShopItem() ? "#B45309" : "#D97706"));
                Button pickBtn = createCompactPillButton(activity, btnLabel, btnHex);
                pickBtn.setOnClickListener(v -> {
                    maybeHaptic(activity, v);
                    if (!isUnlocked) {
                        sheet.dismiss();
                        if (skin.isLegacyShopItem()) {
                            showSnackShopSheet(activity, dark, SHOP_TAB_LEGACY, null, onUpdated);
                        } else {
                            showFortuneAndWheelSheet(activity, dark, TAB_WHEEL, onUpdated);
                        }
                        return;
                    }
                    if (!isSelected) {
                        FunArcadeManager.setSelectedWidgetSkin(activity, skin.id);
                        SoundFxManager.playGachaOpen(activity, 1);
                        Toast.makeText(activity,
                                "🎨 已套用「" + skin.emoji + " " + skin.name + "」桌面皮膚！",
                                Toast.LENGTH_SHORT).show();
                        rebuildRef[0].run();
                        if (onUpdated != null) onUpdated.run();
                    }
                });
                card.addView(pickBtn);

                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cLp.bottomMargin = dp(activity, 9);
                body.addView(card, cLp);
            }

            LinearLayout footerRow = new LinearLayout(activity);
            footerRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            frLp.topMargin = dp(activity, 8);

            Button pinBtn = createPrimaryButton(activity, "📌 新增到桌面", "#2563EB");
            pinBtn.setOnClickListener(v -> {
                boolean launched = HYJHomeWidgetProvider.requestPinWidget(activity);
                if (!launched) {
                    Toast.makeText(activity,
                            "請長按手機桌面空白處 → 小工具 → 找到「HYJ 刷題」即可新增！",
                            Toast.LENGTH_LONG).show();
                }
            });
            LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(0, dp(activity, 44), 1f);
            pbLp.rightMargin = dp(activity, 8);
            footerRow.addView(pinBtn, pbLp);

            Button refreshBtn = createOutlineButton(activity, dark, "🔄 立即刷新");
            refreshBtn.setOnClickListener(v -> {
                HYJHomeWidgetProvider.requestForceUpdate(activity);
                SoundFxManager.playPetPat(activity);
                Toast.makeText(activity, "✨ 已立即強制重繪並刷新高畫質桌面小工具！", Toast.LENGTH_SHORT).show();
            });
            footerRow.addView(refreshBtn, new LinearLayout.LayoutParams(0, dp(activity, 44), 1f));
            body.addView(footerRow, frLp);

            Button pinMiniBtn = createPrimaryButton(activity, "📌 新增迷你 2×1 倒數／連勝小工具", "#0F766E");
            pinMiniBtn.setOnClickListener(v -> {
                boolean launched = HYJMiniWidgetProvider.requestPinWidget(activity);
                if (!launched) {
                    Toast.makeText(activity,
                            "請長按手機桌面空白處 → 小工具 → 找到「HYJ 迷你倒數」即可新增！",
                            Toast.LENGTH_LONG).show();
                }
            });
            LinearLayout.LayoutParams pmLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 44));
            pmLp.topMargin = dp(activity, 8);
            body.addView(pinMiniBtn, pmLp);
        };

        rebuildRef[0].run();
        showSheet(activity, sheet, outerRoot, 0.90f, null, null, null);
    }

    // ==================== Fortune Slip Canvas Poster PNG Export & Share (Async & Atomic) ====================

    private static void shareFortuneSlipPosterAsync(Activity activity,
                                                    FunArcadeManager.FortuneDef fortune,
                                                    Runnable onFinished) {
        final Context appCtx = activity.getApplicationContext();
        // Render pet snapshot safely on UI Looper first (320x320 takes <8ms), then composite & PNG-encode off main thread!
        Bitmap petSnapLocal = null;
        try {
            EEPetManager.PetState pet = EEPetManager.getState(appCtx);
            petSnapLocal = EEPetView.renderSnapshot(appCtx, pet, true, false, 320, 320);
        } catch (Throwable ignored) {
        }
        final Bitmap petSnap = petSnapLocal;

        Thread worker = new Thread(() -> {
            Bitmap poster = null;
            File tmp = null;
            Throwable err = null;
            try {
                poster = renderFortuneSlipPoster(fortune, petSnap);
                File outFile = ApkFileProvider.getFortuneSlipFile(appCtx);
                tmp = ApkFileProvider.createAtomicTempFile(outFile);
                boolean ok;
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    ok = poster.compress(Bitmap.CompressFormat.PNG, 95, fos);
                    fos.flush();
                }
                if (!ok || tmp.length() <= 0L) {
                    throw new IOException("PNG compression failed");
                }
                ApkFileProvider.commitAtomicTempFile(tmp, outFile);
                tmp = null;
            } catch (Throwable t) {
                err = t;
            } finally {
                if (poster != null && !poster.isRecycled()) {
                    poster.recycle();
                }
                if (petSnap != null && !petSnap.isRecycled()) {
                    petSnap.recycle();
                }
                if (tmp != null && tmp.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
            }

            final Throwable finalErr = err;
            activity.runOnUiThread(() -> {
                if (onFinished != null) onFinished.run();
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (finalErr != null) {
                    Toast.makeText(activity, "無法產生靈籤分享圖：" + finalErr.getMessage(), Toast.LENGTH_SHORT).show();
                    return;
                }
                try {
                    Uri uri = ApkFileProvider.getFortuneSlipUri(activity);
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("image/png");
                    share.putExtra(Intent.EXTRA_STREAM, uri);
                    share.putExtra(Intent.EXTRA_TEXT,
                            "🏮 我今天在 HYJ 刷題抽到【" + fortune.tierBadge + "】" + fortune.headline
                                    + "！\n" + fortune.poem);
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    share.setClipData(ClipData.newRawUri("HYJ 考運靈籤", uri));
                    Intent chooser = Intent.createChooser(share, "分享今日電神考運靈籤");
                    chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    activity.startActivity(chooser);
                } catch (Throwable e) {
                    Toast.makeText(activity, "開啟分享視窗失敗：" + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        }, "hyj-fortune-poster");
        worker.setDaemon(true);
        worker.start();
    }

    static Bitmap renderFortuneSlipPoster(FunArcadeManager.FortuneDef fortune, Bitmap petSnap) {
        final int W = 900;
        final int H = 1260;
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);

        // Rich Deep Shrine Indigo-Gold Background
        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setShader(new LinearGradient(0, 0, W, H,
                new int[]{Color.parseColor("#0B1120"), Color.parseColor("#1E1B4B"), Color.parseColor("#2E1065")},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, bg);

        int accent = Color.parseColor(fortune.accentHex);

        // Outer Double Golden Shrine Frame
        Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
        frame.setStyle(Paint.Style.STROKE);
        frame.setColor(accent);
        frame.setStrokeWidth(6f);
        c.drawRoundRect(new RectF(36, 36, W - 36, H - 36), 34, 34, frame);
        frame.setStrokeWidth(2f);
        frame.setAlpha(130);
        c.drawRoundRect(new RectF(54, 54, W - 54, H - 54), 24, 24, frame);

        // Header Brand + Date
        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setColor(Color.parseColor("#FDE68A"));
        text.setTextSize(34f);
        c.drawText("⚡ HYJ 刷題 · 每日電神考運靈籤", W * 0.5f, 126f, text);

        text.setTypeface(Typeface.DEFAULT);
        text.setColor(Color.parseColor("#CBD5E1"));
        text.setTextSize(24f);
        String dateStr = new SimpleDateFormat("yyyy / MM / dd", Locale.US).format(Calendar.getInstance().getTime());
        c.drawText(dateStr, W * 0.5f, 168f, text);

        // Embedded Centered Customized EE Pet Portrait (includes ALL 6 Room Decors!)
        if (petSnap != null && !petSnap.isRecycled()) {
            RectF dst = new RectF(W * 0.5f - 140f, 204f, W * 0.5f + 140f, 484f);
            Path clip = new Path();
            clip.addRoundRect(dst, 32f, 32f, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            c.drawBitmap(petSnap, null, dst, null);
            c.restore();

            Paint petRim = new Paint(Paint.ANTI_ALIAS_FLAG);
            petRim.setStyle(Paint.Style.STROKE);
            petRim.setColor(accent);
            petRim.setStrokeWidth(4f);
            c.drawRoundRect(dst, 32f, 32f, petRim);
        }

        // Tier Stamp Pill
        Paint pillBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        pillBg.setColor(accent);
        RectF pillRect = new RectF(W * 0.5f - 170f, 520f, W * 0.5f + 170f, 590f);
        c.drawRoundRect(pillRect, 35f, 35f, pillBg);

        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setColor(Color.WHITE);
        text.setTextSize(36f);
        c.drawText(fortune.tierBadge, W * 0.5f, 568f, text);

        // Big Fortune Headline (auto-shrink to guarantee zero frame overflow on wide CJK fonts!)
        text.setColor(Color.parseColor("#FEF9C3"));
        drawAutoFitCenteredText(c, fortune.headline, W * 0.5f, 676f, 54f, W - 150f, text);

        // Code-point-safe Wrapped Poem Lines
        Paint poemPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        poemPaint.setColor(Color.parseColor("#E2E8F0"));
        poemPaint.setTextSize(32f);
        poemPaint.setTextAlign(Paint.Align.CENTER);
        List<String> poemLines = wrapChineseText(fortune.poem, poemPaint, W - 180f);
        float py = 758f;
        for (String line : poemLines) {
            c.drawText(line, W * 0.5f, py, poemPaint);
            py += 48f;
        }

        // Lucky Action Card (auto-shrink inside box)
        Paint boxBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        boxBg.setColor(Color.argb(65, 250, 204, 21));
        RectF advBox = new RectF(96f, 972f, W - 96f, 1086f);
        c.drawRoundRect(advBox, 24f, 24f, boxBg);

        text.setColor(Color.parseColor("#FEF08A"));
        drawAutoFitCenteredText(c, "💡 " + fortune.luckyAdvice, W * 0.5f, 1040f, 30f, W - 240f, text);

        // Footer
        text.setTypeface(Typeface.DEFAULT);
        text.setColor(Color.parseColor("#94A3B8"));
        text.setTextSize(23f);
        c.drawText("HYJ 刷題 Android App · 搖一搖抽你的今日電神好運！", W * 0.5f, 1172f, text);
        return bmp;
    }

    private static void drawAutoFitCenteredText(Canvas c, String str, float cx, float y,
                                                float desiredSize, float maxWidth, Paint paint) {
        if (str == null) return;
        paint.setTextSize(desiredSize);
        float w = paint.measureText(str);
        if (w > maxWidth && w > 1f) {
            paint.setTextSize(Math.max(18f, desiredSize * (maxWidth / w)));
        }
        c.drawText(str, cx, y, paint);
    }

    private static List<String> wrapChineseText(String text, Paint paint, float maxWidth) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) return lines;
        StringBuilder cur = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            String unit = text.substring(i, i + charCount);
            if (paint.measureText(cur.toString() + unit) > maxWidth && cur.length() > 0) {
                lines.add(cur.toString());
                cur.setLength(0);
            }
            cur.append(unit);
            i += charCount;
        }
        if (cur.length() > 0) lines.add(cur.toString());
        return lines;
    }

    // ==================== Shared Native Bottom Sheet UI Helpers ====================

    private static void maybeHaptic(Context ctx, View v) {
        if (v != null && SoundFxManager.shouldVibrate(ctx)) {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
    }

    private interface BooleanCallback {
        void onChanged(boolean checked);
    }

    private static LinearLayout createToggleRow(Activity activity, boolean dark,
                                                String title, String subtitle,
                                                boolean initialValue, BooleanCallback listener) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
        bg.setCornerRadius(dp(activity, 16));
        bg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#334155" : "#E2E8F0"));
        card.setBackground(bg);

        LinearLayout info = new LinearLayout(activity);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView tTv = new TextView(activity);
        tTv.setText(title);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        tTv.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        info.addView(tTv);

        TextView sTv = new TextView(activity);
        sTv.setText(subtitle);
        sTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        sTv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(activity, 2);
        info.addView(sTv, sLp);
        card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(activity);
        sw.setChecked(initialValue);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (listener != null) listener.onChanged(isChecked);
        });
        card.addView(sw);

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(activity, 10);
        card.setLayoutParams(cLp);
        return card;
    }

    private static Dialog createBottomSheetDialog(Activity activity, boolean dark) {
        Dialog sheet = new Dialog(activity,
                dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return sheet;
    }

    private static LinearLayout createSheetRoot(Activity activity, boolean dark) {
        LinearLayout outerRoot = new LinearLayout(activity);
        outerRoot.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(Color.parseColor(dark ? "#111827" : "#FFFFFF"));
        float r = dp(activity, 24);
        rootBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        if (dark) {
            rootBg.setStroke(dp(activity, 1), Color.argb(40, 226, 232, 240));
        }
        outerRoot.setBackground(rootBg);
        return outerRoot;
    }

    private static LinearLayout createSheetHeader(Activity activity, boolean dark,
                                                  String title, String subtitle, TextView rightPill) {
        LinearLayout topHead = new LinearLayout(activity);
        topHead.setOrientation(LinearLayout.VERTICAL);
        topHead.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 10));

        View handle = new View(activity);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(Color.parseColor(dark ? "#475569" : "#CBD5E1"));
        hBg.setCornerRadius(dp(activity, 99));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.bottomMargin = dp(activity, 10);
        topHead.addView(handle, hLp);

        LinearLayout titleRow = new LinearLayout(activity);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleTv = new TextView(activity);
        titleTv.setText(title);
        titleTv.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (rightPill != null) {
            titleRow.addView(rightPill);
        }
        topHead.addView(titleRow);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView subTv = new TextView(activity);
            subTv.setText(subtitle);
            subTv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(activity, 4);
            topHead.addView(subTv, sLp);
        }
        return topHead;
    }

    private static TextView createCoinPill(Activity activity, boolean dark) {
        TextView pill = new TextView(activity);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setPadding(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#33FACC15" : "#FEF3C7"));
        bg.setCornerRadius(dp(activity, 99));
        bg.setStroke(dp(activity, 1), Color.parseColor("#F59E0B"));
        pill.setBackground(bg);
        pill.setTextColor(Color.parseColor(dark ? "#FEF08A" : "#B45309"));
        return pill;
    }

    private static TextView createSegmentButton(Activity activity, String label) {
        TextView tv = new TextView(activity);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(activity, 10), dp(activity, 9), dp(activity, 10), dp(activity, 9));
        return tv;
    }

    private static void styleSegmentButton(Activity activity, TextView tv, boolean dark, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(activity, 14));
        if (active) {
            bg.setColor(Color.parseColor("#2563EB"));
            tv.setTextColor(Color.WHITE);
        } else {
            bg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
            tv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
        }
        tv.setBackground(bg);
    }

    private static Button createPrimaryButton(Activity activity, String label, String colorHex) {
        Button btn = new Button(activity);
        btn.setAllCaps(false);
        btn.setText(label);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.2f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setMinHeight(dp(activity, 42));
        btn.setMinimumHeight(dp(activity, 42));
        btn.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
        btn.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(colorHex));
        bg.setCornerRadius(dp(activity, 14));
        btn.setBackground(bg);
        return btn;
    }

    private static Button createOutlineButton(Activity activity, boolean dark, String label) {
        Button btn = new Button(activity);
        btn.setAllCaps(false);
        btn.setText(label);
        btn.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#1E293B"));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.8f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setMinHeight(dp(activity, 42));
        btn.setMinimumHeight(dp(activity, 42));
        btn.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
        btn.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
        bg.setCornerRadius(dp(activity, 14));
        bg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#475569" : "#CBD5E1"));
        btn.setBackground(bg);
        return btn;
    }

    private static Button createCompactPillButton(Activity activity, String label, String colorHex) {
        Button btn = new Button(activity);
        btn.setAllCaps(false);
        btn.setText(label);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setMinHeight(0);
        btn.setMinimumHeight(dp(activity, 34));
        btn.setStateListAnimator(null);
        btn.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(colorHex));
        bg.setCornerRadius(dp(activity, 99));
        btn.setBackground(bg);
        return btn;
    }

    private static void showSheet(Activity activity, Dialog sheet, View content, float maxHeightRatio,
                                  Runnable onActivityPause, Runnable onActivityResume, Runnable onDismissClean) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        // Dismiss any existing Fun Arcade sheet on the same Activity to prevent stacked duplicates
        Dialog prev = ACTIVE_SHEETS.remove(activity);
        if (prev != null && prev.isShowing()) {
            try {
                prev.dismiss();
            } catch (Throwable ignored) {
            }
        }
        ACTIVE_SHEETS.put(activity, sheet);

        final Application app = activity.getApplication();
        final Application.ActivityLifecycleCallbacks[] cbRef = {null};
        if (app != null) {
            cbRef[0] = new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity a, Bundle b) {}
                @Override public void onActivityStarted(Activity a) {}
                @Override public void onActivityResumed(Activity a) {
                    if (a == activity && onActivityResume != null) onActivityResume.run();
                }
                @Override public void onActivityPaused(Activity a) {
                    if (a == activity && onActivityPause != null) onActivityPause.run();
                }
                @Override public void onActivityStopped(Activity a) {}
                @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
                @Override public void onActivityDestroyed(Activity a) {
                    if (a == activity) {
                        try {
                            if (sheet.isShowing()) sheet.dismiss();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            };
            app.registerActivityLifecycleCallbacks(cbRef[0]);
        }

        sheet.setOnDismissListener(d -> {
            if (ACTIVE_SHEETS.get(activity) == sheet) {
                ACTIVE_SHEETS.remove(activity);
            }
            if (app != null && cbRef[0] != null) {
                try {
                    app.unregisterActivityLifecycleCallbacks(cbRef[0]);
                } catch (Throwable ignored) {
                }
                cbRef[0] = null;
            }
            if (onDismissClean != null) {
                onDismissClean.run();
            }
        });

        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, content, true));
        Window win = sheet.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenH = activity.getResources().getDisplayMetrics().heightPixels;
            int maxH = Math.round(screenH * maxHeightRatio);
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxH);
            win.setGravity(Gravity.BOTTOM);
        }
        sheet.show();
    }

    private static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }
}
