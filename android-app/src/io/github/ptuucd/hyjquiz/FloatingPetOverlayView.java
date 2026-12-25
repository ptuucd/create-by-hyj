package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Draggable edge-snapping floating EE Pet companion that stays alongside the user
 * during quiz sessions, reacts live to right/wrong answers, and supports tap cheers
 * (with anti-spam XP protection) & long-press quick menu.
 *
 * Non-clickable container: touches outside the 72dp pet pod pass straight to the WebView.
 */
public class FloatingPetOverlayView extends FrameLayout {

    public interface OnCompanionActionListener {
        void onLongPressCompanion();
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final FrameLayout petPod;
    private final EEPetView petView;
    private final TextView levelBadge;
    private final TextView comboBadge;
    private final TextView speechBubble;
    private final int touchSlop;
    private final int podSize;

    private boolean darkMode = false;
    private boolean snapRight = true;
    private float yRatio = 0.62f;
    private boolean positionedOnce = false;
    private boolean sessionGreeted = false;
    private OnCompanionActionListener actionListener;

    // Drag & long-press state
    private float downRawX;
    private float downRawY;
    private float startTransX;
    private float startTransY;
    private boolean dragging = false;
    private boolean longPressTriggered = false;

    private final Runnable hideBubbleRunnable = this::hideSpeechBubble;
    private final Runnable longPressRunnable = () -> {
        longPressTriggered = true;
        dragging = false;
        if (SoundFxManager.shouldVibrate(getContext())) {
            try {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            } catch (Throwable ignored) {
            }
        }
        if (actionListener != null) {
            actionListener.onLongPressCompanion();
        }
    };

    public FloatingPetOverlayView(Context context) {
        super(context);
        setClickable(false);
        setFocusable(false);
        setClipChildren(false);
        setClipToPadding(false);

        touchSlop = Math.max(dp(8), ViewConfiguration.get(context).getScaledTouchSlop());
        podSize = dp(74);

        snapRight = EEPetManager.isCompanionSnappedRight(context);
        yRatio = EEPetManager.getCompanionYRatio(context);

        // Compact speech bubble (pops beside the pet pod, auto-hides after ~3.2s)
        speechBubble = new TextView(context);
        speechBubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        speechBubble.setTypeface(Typeface.DEFAULT_BOLD);
        speechBubble.setMaxWidth(dp(215));
        speechBubble.setPadding(dp(12), dp(8), dp(12), dp(8));
        speechBubble.setElevation(dp(8));
        speechBubble.setVisibility(GONE);
        speechBubble.setOnClickListener(v -> hideSpeechBubble());
        addView(speechBubble, new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Floating draggable Pet Pod
        petPod = new FrameLayout(context);
        petPod.setClipChildren(false);
        petPod.setClipToPadding(false);
        petPod.setElevation(dp(8));

        petView = new EEPetView(context);
        petView.setCompactMode(true);
        petPod.addView(petView, new LayoutParams(podSize, podSize, Gravity.CENTER));

        // Live Quiz Combo Pill Badge (floats at top of pet pod on 2+ answer streaks!)
        comboBadge = new TextView(context);
        comboBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        comboBadge.setTypeface(Typeface.DEFAULT_BOLD);
        comboBadge.setTextColor(Color.WHITE);
        comboBadge.setPadding(dp(7), dp(2), dp(7), dp(2));
        comboBadge.setGravity(Gravity.CENTER);
        comboBadge.setVisibility(GONE);
        comboBadge.setElevation(dp(4));
        LayoutParams cbLp = new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        cbLp.topMargin = -dp(11);
        petPod.addView(comboBadge, cbLp);

        levelBadge = new TextView(context);
        levelBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        levelBadge.setTypeface(Typeface.DEFAULT_BOLD);
        levelBadge.setTextColor(Color.WHITE);
        levelBadge.setPadding(dp(6), dp(1), dp(6), dp(1));
        levelBadge.setGravity(Gravity.CENTER);
        LayoutParams lbLp = new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lbLp.bottomMargin = -dp(2);
        petPod.addView(levelBadge, lbLp);

        petPod.setOnTouchListener(this::handlePodTouch);
        addView(petPod, new LayoutParams(podSize, podSize));

        applyThemeStyles();
        refreshFromStore(false);
    }

    public void setOnCompanionActionListener(OnCompanionActionListener listener) {
        this.actionListener = listener;
    }

    public void setDarkMode(boolean dark) {
        this.darkMode = dark;
        applyThemeStyles();
        refreshFromStore(dark);
    }

    public void refreshFromStore(boolean dark) {
        this.darkMode = dark;
        EEPetManager.PetState state = EEPetManager.getState(getContext());
        petView.updateState(state, dark, state.effectiveDisplayLevel());
        int liveCombo = GamificationManager.getCurrentSessionCombo();
        petView.setComboAuraTier(GamificationManager.computeComboTier(liveCombo));
        updateComboBadge(liveCombo, false);
        levelBadge.setText("Lv." + state.level);
        applyThemeStyles();
    }

    public void showQuizArrivalGreetingIfNeeded() {
        if (sessionGreeted) return;
        sessionGreeted = true;
        EEPetManager.PetState s = EEPetManager.getState(getContext());
        showSpeechBubble("⚡ " + s.name + " 陪你寫題目！拖曳可移動・長按可換裝", 3600L);
    }

    public void onQuizAnswered(boolean correct) {
        int levelBefore = EEPetManager.getState(getContext()).level;
        EEPetManager.QuizRewardResult res = EEPetManager.rewardQuizAnswer(getContext(), correct);
        FunArcadeManager.BossAttackResult bossHit =
                FunArcadeManager.onQuizAnswerForArcade(getContext(), correct, res.comboCount);
        int levelAfter = EEPetManager.getState(getContext()).level;
        boolean anyLevelUp = res.leveledUp || levelAfter > levelBefore;

        refreshFromStore(darkMode);
        petView.setComboAuraTier(res.comboTier);
        updateComboBadge(res.comboCount, true);

        if (anyLevelUp || (bossHit != null && bossHit.defeated)) {
            SoundFxManager.playLevelUp(getContext());
        } else if (correct) {
            SoundFxManager.playQuizCorrect(getContext(), res.comboCount);
        } else {
            SoundFxManager.playQuizWrong(getContext());
        }

        if ((bossHit != null && bossHit.defeated) || (correct && res.comboTier >= 1)) {
            petView.triggerReaction(EEPetView.REACTION_COMBO);
        } else {
            petView.triggerReaction(correct ? EEPetView.REACTION_CORRECT : EEPetView.REACTION_WRONG);
        }

        String bubbleMsg = res.message;
        long dur = (anyLevelUp || (res.newlyUnlockedBadgeLabel != null && !res.newlyUnlockedBadgeLabel.isEmpty()))
                ? 4400L : (res.comboTier >= 1 ? 3500L : 2900L);
        if (bossHit != null && bossHit.defeated) {
            if (anyLevelUp) {
                bubbleMsg = "🎉 進化 Lv." + levelAfter + "！\n" + bossHit.summaryText;
            } else if (res.newlyUnlockedBadgeLabel != null && !res.newlyUnlockedBadgeLabel.isEmpty()) {
                bubbleMsg = "🏆 解鎖「" + res.newlyUnlockedBadgeLabel + "」！\n" + bossHit.summaryText;
            } else {
                bubbleMsg = bossHit.summaryText;
            }
            dur = 4800L;
        } else if (bossHit != null && bossHit.critical) {
            bubbleMsg = res.message + " · 💥魔王暴擊 -" + bossHit.damage;
            dur = Math.max(dur, 3600L);
        }
        showSpeechBubble(bubbleMsg, dur);
    }

    private void updateComboBadge(int combo, boolean animatePop) {
        if (combo < 2) {
            if (comboBadge.getVisibility() == VISIBLE) {
                comboBadge.animate().cancel();
                comboBadge.animate()
                        .alpha(0f)
                        .scaleX(0.75f)
                        .scaleY(0.75f)
                        .setDuration(160L)
                        .withEndAction(() -> comboBadge.setVisibility(GONE))
                        .start();
            }
            return;
        }
        String label = combo >= 10 ? ("👑 " + combo + "連神")
                : (combo >= 5 ? ("🔥 " + combo + "連殺") : ("⚡ " + combo + "連擊"));
        comboBadge.setText(label);

        GradientDrawable cbBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                combo >= 10
                        ? new int[]{Color.parseColor("#EAB308"), Color.parseColor("#DC2626")}
                        : (combo >= 5
                        ? new int[]{Color.parseColor("#F97316"), Color.parseColor("#EF4444")}
                        : new int[]{Color.parseColor("#0284C7"), Color.parseColor("#4F46E5")})
        );
        cbBg.setCornerRadius(dp(999));
        cbBg.setStroke(dp(1), Color.argb(210, 255, 255, 255));
        comboBadge.setBackground(cbBg);

        comboBadge.animate().cancel();
        comboBadge.setVisibility(VISIBLE);
        comboBadge.setAlpha(1f);
        if (animatePop) {
            comboBadge.setScaleX(1.32f);
            comboBadge.setScaleY(1.32f);
            comboBadge.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(240L)
                    .setInterpolator(new DecelerateInterpolator(1.8f))
                    .start();
        } else {
            comboBadge.setScaleX(1f);
            comboBadge.setScaleY(1f);
        }
    }

    private void applyThemeStyles() {
        GradientDrawable podBg = new GradientDrawable();
        podBg.setShape(GradientDrawable.OVAL);
        if (darkMode) {
            podBg.setColor(Color.argb(185, 19, 27, 46));
            podBg.setStroke(dp(1), Color.argb(95, 147, 197, 253));
        } else {
            podBg.setColor(Color.argb(215, 255, 255, 255));
            podBg.setStroke(dp(1), Color.argb(110, 59, 130, 246));
        }
        petPod.setBackground(podBg);

        GradientDrawable lbBg = new GradientDrawable();
        lbBg.setColor(Color.parseColor(darkMode ? "#1D4ED8" : "#2563EB"));
        lbBg.setCornerRadius(dp(999));
        lbBg.setStroke(dp(1), Color.argb(180, 255, 255, 255));
        levelBadge.setBackground(lbBg);

        GradientDrawable bBg = new GradientDrawable();
        if (darkMode) {
            bBg.setColor(Color.argb(242, 22, 32, 56));
            bBg.setStroke(dp(1), Color.argb(120, 96, 165, 250));
            speechBubble.setTextColor(Color.parseColor("#F1F5F9"));
        } else {
            bBg.setColor(Color.argb(248, 255, 255, 255));
            bBg.setStroke(dp(1), Color.parseColor("#BFDBFE"));
            speechBubble.setTextColor(Color.parseColor("#0F172A"));
        }
        bBg.setCornerRadius(dp(14));
        speechBubble.setBackground(bBg);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            positionPodForSavedState(false);
        }
    }

    private void positionPodForSavedState(boolean animate) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float marginX = dp(8);
        float minY = dp(56);
        float maxY = Math.max(minY, h - podSize - dp(104));
        float targetX = snapRight ? Math.max(marginX, w - podSize - marginX) : marginX;
        float targetY = Math.max(minY, Math.min(maxY, h * yRatio));

        if (animate && positionedOnce) {
            petPod.animate()
                    .translationX(targetX)
                    .translationY(targetY)
                    .setDuration(220L)
                    .setInterpolator(new DecelerateInterpolator(1.6f))
                    .withEndAction(this::repositionSpeechBubble)
                    .start();
        } else {
            petPod.setTranslationX(targetX);
            petPod.setTranslationY(targetY);
            repositionSpeechBubble();
        }
        positionedOnce = true;
    }

    private boolean handlePodTouch(View v, MotionEvent ev) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return true;

        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                petPod.animate().cancel();
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                startTransX = petPod.getTranslationX();
                startTransY = petPod.getTranslationY();
                dragging = false;
                longPressTriggered = false;
                handler.removeCallbacks(longPressRunnable);
                handler.postDelayed(longPressRunnable, 480L);
                return true;

            case MotionEvent.ACTION_MOVE: {
                float dx = ev.getRawX() - downRawX;
                float dy = ev.getRawY() - downRawY;
                if (!dragging && !longPressTriggered
                        && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                    dragging = true;
                    handler.removeCallbacks(longPressRunnable);
                    hideSpeechBubble();
                }
                if (dragging) {
                    float minX = dp(4);
                    float maxX = Math.max(minX, w - podSize - dp(4));
                    float minY = dp(48);
                    float maxY = Math.max(minY, h - podSize - dp(96));
                    float nx = Math.max(minX, Math.min(maxX, startTransX + dx));
                    float ny = Math.max(minY, Math.min(maxY, startTransY + dy));
                    petPod.setTranslationX(nx);
                    petPod.setTranslationY(ny);
                }
                return true;
            }

            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(longPressRunnable);
                if (longPressTriggered) {
                    longPressTriggered = false;
                    return true;
                }
                if (dragging) {
                    dragging = false;
                    float centerX = petPod.getTranslationX() + podSize * 0.5f;
                    snapRight = centerX >= (w * 0.5f);
                    yRatio = Math.max(0.14f, Math.min(0.76f, petPod.getTranslationY() / Math.max(1f, (float) h)));
                    EEPetManager.saveCompanionPosition(getContext(), snapRight, yRatio);
                    positionPodForSavedState(true);
                } else {
                    handleShortTap();
                }
                return true;

            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(longPressRunnable);
                dragging = false;
                longPressTriggered = false;
                positionPodForSavedState(true);
                return true;
        }
        return false;
    }

    private void handleShortTap() {
        EEPetManager.TapResult res = EEPetManager.onPetTappedDetailed(getContext());
        if (res.leveledUp) {
            SoundFxManager.playLevelUp(getContext());
        } else {
            SoundFxManager.playPetPat(getContext());
        }
        refreshFromStore(darkMode);
        petView.triggerReaction(res.leveledUp ? EEPetView.REACTION_CORRECT
                : (res.spamBlocked ? EEPetView.REACTION_WRONG : EEPetView.REACTION_NORMAL));
        showSpeechBubble(res.quote, res.leveledUp ? 4200L : 3200L);
    }

    private boolean bubbleShowing = false;
    private final Runnable showBubbleAnimRunnable = this::runShowBubbleAnim;

    private void runShowBubbleAnim() {
        if (!bubbleShowing) return;
        repositionSpeechBubble();
        speechBubble.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(180L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    public void showSpeechBubble(String text, long durationMs) {
        if (text == null || text.isEmpty()) return;
        handler.removeCallbacks(hideBubbleRunnable);
        speechBubble.removeCallbacks(showBubbleAnimRunnable);
        speechBubble.animate().cancel();
        bubbleShowing = true;
        speechBubble.setText(text);
        speechBubble.setVisibility(VISIBLE);
        speechBubble.setAlpha(0f);
        speechBubble.setScaleX(0.92f);
        speechBubble.setScaleY(0.92f);
        speechBubble.post(showBubbleAnimRunnable);
        handler.postDelayed(hideBubbleRunnable, durationMs);
    }

    private void repositionSpeechBubble() {
        if (speechBubble.getVisibility() != VISIBLE) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        speechBubble.measure(
                MeasureSpec.makeMeasureSpec(dp(215), MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(dp(140), MeasureSpec.AT_MOST));
        int bw = speechBubble.getMeasuredWidth();
        int bh = speechBubble.getMeasuredHeight();
        if (bw <= 0 || bh <= 0) {
            bw = speechBubble.getWidth();
            bh = speechBubble.getHeight();
        }

        float podX = petPod.getTranslationX();
        float podY = petPod.getTranslationY();
        float bx;
        if (snapRight) {
            bx = Math.max(dp(10), podX - bw - dp(8));
        } else {
            bx = Math.min(w - bw - dp(10), podX + podSize + dp(8));
        }
        float by = Math.max(dp(48), Math.min(h - bh - dp(104), podY + (podSize - bh) * 0.5f));
        speechBubble.setTranslationX(bx);
        speechBubble.setTranslationY(by);
    }

    public void hideSpeechBubble() {
        bubbleShowing = false;
        handler.removeCallbacks(hideBubbleRunnable);
        speechBubble.removeCallbacks(showBubbleAnimRunnable);
        if (speechBubble.getVisibility() != VISIBLE) return;
        speechBubble.animate().cancel();
        speechBubble.animate()
                .alpha(0f)
                .setDuration(160L)
                .withEndAction(() -> {
                    if (!bubbleShowing) {
                        speechBubble.setVisibility(GONE);
                    }
                })
                .start();
    }

    @Override
    protected void onDetachedFromWindow() {
        bubbleShowing = false;
        handler.removeCallbacksAndMessages(null);
        speechBubble.removeCallbacks(showBubbleAnimRunnable);
        petPod.animate().cancel();
        comboBadge.animate().cancel();
        speechBubble.animate().cancel();
        super.onDetachedFromWindow();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
