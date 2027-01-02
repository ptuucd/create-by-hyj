package io.github.ptuucd.hyjquiz;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Native bottom-sheet UI for:
 * - #7 EE Pet Overclock Lab (3 upgradeable chips: Crit, Coin, EXP Lv.0->5)
 * - #12 Interactive Tap Skills Library (buy, equip, and live-preview tap VFX)
 */
public final class PowerupSheets {

    public static final int TAB_LAB = 0;
    public static final int TAB_SKILLS = 1;

    private PowerupSheets() {
    }

    public static void showOverclockAndSkillsSheet(final Activity activity, final boolean dark,
                                                   int initialTab, final Runnable onUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        FunArcadeManager.ensureInitialized(activity);

        final Dialog sheet = new Dialog(activity,
                dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (sheet.getWindow() != null) {
            sheet.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rBg = new GradientDrawable();
        rBg.setColor(Color.parseColor(dark ? "#0F172A" : "#FFFFFF"));
        float rad = dp(activity, 24);
        rBg.setCornerRadii(new float[]{rad, rad, rad, rad, 0, 0, 0, 0});
        root.setBackground(rBg);

        // Handle bar
        View handle = new View(activity);
        GradientDrawable hBg = new GradientDrawable();
        hBg.setColor(Color.parseColor(dark ? "#334155" : "#CBD5E1"));
        hBg.setCornerRadius(dp(activity, 99));
        handle.setBackground(hBg);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(dp(activity, 42), dp(activity, 4));
        hLp.gravity = Gravity.CENTER_HORIZONTAL;
        hLp.topMargin = dp(activity, 10);
        hLp.bottomMargin = dp(activity, 8);
        root.addView(handle, hLp);

        // Header
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(activity, 20), dp(activity, 2), dp(activity, 20), dp(activity, 8));

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView titleTv = new TextView(activity);
        titleTv.setText("🧪 超頻實驗室＆招式庫");
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        titleCol.addView(titleTv);

        TextView subTv = new TextView(activity);
        subTv.setText("升級 3 格超頻晶片強化暴擊／金幣／經驗，或解鎖點擊招式特效！");
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        subTv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        titleCol.addView(subTv);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView coinPill = new TextView(activity);
        coinPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        coinPill.setTypeface(Typeface.DEFAULT_BOLD);
        coinPill.setPadding(dp(activity, 11), dp(activity, 5), dp(activity, 11), dp(activity, 5));
        GradientDrawable cpBg = new GradientDrawable();
        cpBg.setColor(Color.parseColor(dark ? "#3B2806" : "#FEF3C7"));
        cpBg.setStroke(dp(activity, 1), Color.parseColor("#F59E0B"));
        cpBg.setCornerRadius(dp(activity, 999));
        coinPill.setBackground(cpBg);
        coinPill.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
        header.addView(coinPill);
        root.addView(header);

        // Tab Switcher
        final int[] activeTab = {initialTab == TAB_SKILLS ? TAB_SKILLS : TAB_LAB};
        LinearLayout tabBar = new LinearLayout(activity);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        GradientDrawable tbBg = new GradientDrawable();
        tbBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
        tbBg.setCornerRadius(dp(activity, 14));
        tabBar.setBackground(tbBg);

        final Button tabLabBtn = makeTabButton(activity, "🧪 超頻晶片 (3格)");
        final Button tabSkillsBtn = makeTabButton(activity, "🎞️ 互動招式 (5種)");
        tabBar.addView(tabLabBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabBar.addView(tabSkillsBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.leftMargin = dp(activity, 20);
        tbLp.rightMargin = dp(activity, 20);
        tbLp.bottomMargin = dp(activity, 8);
        root.addView(tabBar, tbLp);

        // Embedded preview pet stage (used for #12 live tap VFX preview)
        final EEPetView previewPet = new EEPetView(activity);
        final LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 152));
        pvLp.leftMargin = dp(activity, 20);
        pvLp.rightMargin = dp(activity, 20);
        pvLp.bottomMargin = dp(activity, 8);
        root.addView(previewPet, pvLp);

        ScrollView scroll = new ScrollView(activity);
        final LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 22));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable[] rebuildRef = new Runnable[1];
        rebuildRef[0] = () -> {
            int coins = FunArcadeManager.getCoins(activity);
            coinPill.setText("⚡ " + coins + " 幣");

            boolean isSkills = (activeTab[0] == TAB_SKILLS);
            GradientDrawable activeBg = new GradientDrawable();
            activeBg.setColor(Color.parseColor(isSkills ? "#7C3AED" : "#0284C7"));
            activeBg.setCornerRadius(dp(activity, 11));
            GradientDrawable offBg = new GradientDrawable();
            offBg.setColor(Color.TRANSPARENT);
            offBg.setCornerRadius(dp(activity, 11));
            tabLabBtn.setBackground(!isSkills ? activeBg : offBg);
            tabLabBtn.setTextColor(!isSkills ? Color.WHITE : Color.parseColor(dark ? "#94A3B8" : "#475569"));
            tabSkillsBtn.setBackground(isSkills ? activeBg : offBg);
            tabSkillsBtn.setTextColor(isSkills ? Color.WHITE : Color.parseColor(dark ? "#94A3B8" : "#475569"));

            previewPet.setVisibility(isSkills ? View.VISIBLE : View.GONE);
            if (isSkills) {
                previewPet.setEquippedSkillId(PetPowerupManager.getEquippedSkillId(activity));
                previewPet.updateState(EEPetManager.getState(activity), dark);
            }

            list.removeAllViews();
            if (!isSkills) {
                // #7 Overclock Lab Chips
                for (int chipId = 0; chipId < PetPowerupManager.CHIP_NAMES.length; chipId++) {
                    final int cid = chipId;
                    int lv = PetPowerupManager.getChipLevel(activity, cid);
                    int nextCost = PetPowerupManager.getChipUpgradeCost(lv);
                    boolean isMax = nextCost < 0;
                    boolean canAfford = !isMax && coins >= nextCost;

                    LinearLayout card = new LinearLayout(activity);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
                    GradientDrawable cBg = new GradientDrawable();
                    cBg.setCornerRadius(dp(activity, 16));
                    cBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
                    cBg.setStroke(dp(activity, 1), Color.parseColor(isMax ? "#F59E0B" : (dark ? "#334155" : "#E2E8F0")));
                    card.setBackground(cBg);

                    LinearLayout top = new LinearLayout(activity);
                    top.setOrientation(LinearLayout.HORIZONTAL);
                    top.setGravity(Gravity.CENTER_VERTICAL);

                    TextView emo = new TextView(activity);
                    emo.setText(PetPowerupManager.CHIP_EMOJIS[cid]);
                    emo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f);
                    emo.setPadding(0, 0, dp(activity, 10), 0);
                    top.addView(emo);

                    LinearLayout info = new LinearLayout(activity);
                    info.setOrientation(LinearLayout.VERTICAL);
                    TextView nm = new TextView(activity);
                    nm.setText(PetPowerupManager.CHIP_NAMES[cid] + "  Lv." + lv + " / " + PetPowerupManager.MAX_CHIP_LEVEL);
                    nm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                    nm.setTypeface(Typeface.DEFAULT_BOLD);
                    nm.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
                    info.addView(nm);

                    TextView ds = new TextView(activity);
                    ds.setText(PetPowerupManager.CHIP_DESCS[cid]);
                    ds.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                    ds.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
                    info.addView(ds);
                    top.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    Button upBtn = makePillButton(activity,
                            isMax ? "MAX" : ("⚡ " + nextCost + " 幣"),
                            isMax ? "#B45309" : (canAfford ? "#0284C7" : "#475569"));
                    upBtn.setAlpha(isMax || canAfford ? 1f : 0.6f);
                    upBtn.setOnClickListener(v -> {
                        if (isMax) {
                            Toast.makeText(activity, "此晶片已超頻至最高 Lv.5！", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (PetPowerupManager.upgradeChip(activity, cid)) {
                            SoundFxManager.playLevelUp(activity);
                            Toast.makeText(activity,
                                    "⚡ 升級成功！「" + PetPowerupManager.CHIP_NAMES[cid] + "」升至 Lv." + (lv + 1),
                                    Toast.LENGTH_SHORT).show();
                            rebuildRef[0].run();
                            if (onUpdated != null) onUpdated.run();
                        } else {
                            Toast.makeText(activity,
                                    "電能幣不足（還差 " + (nextCost - FunArcadeManager.getCoins(activity)) + " 幣）",
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                    top.addView(upBtn);
                    card.addView(top);

                    // 5-pip level progress bar
                    LinearLayout pips = new LinearLayout(activity);
                    pips.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams ppLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 6));
                    ppLp.topMargin = dp(activity, 9);
                    for (int i = 0; i < PetPowerupManager.MAX_CHIP_LEVEL; i++) {
                        View seg = new View(activity);
                        GradientDrawable sBg = new GradientDrawable();
                        sBg.setCornerRadius(dp(activity, 99));
                        sBg.setColor(Color.parseColor(i < lv ? "#38BDF8" : (dark ? "#334155" : "#CBD5E1")));
                        seg.setBackground(sBg);
                        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                        if (i < PetPowerupManager.MAX_CHIP_LEVEL - 1) sLp.rightMargin = dp(activity, 5);
                        pips.addView(seg, sLp);
                    }
                    card.addView(pips, ppLp);

                    LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    cLp.bottomMargin = dp(activity, 10);
                    list.addView(card, cLp);
                }

                // Active bonus summary card
                TextView sumTv = new TextView(activity);
                int critBonus = PetPowerupManager.getCritChanceBonusPercent(activity);
                int critDmgPct = Math.round(PetPowerupManager.getCritDamageBonusMultiplier(activity) * 100f);
                int coinPct = PetPowerupManager.getChipLevel(activity, PetPowerupManager.CHIP_COIN) * 8;
                int expPct = PetPowerupManager.getChipLevel(activity, PetPowerupManager.CHIP_EXP) * 6;
                sumTv.setText("🔬 目前總超頻加成：暴擊率 +" + critBonus + "% ・ 暴傷 +" + critDmgPct
                        + "% ・ 電能幣 +" + coinPct + "% ・ 經驗 +" + expPct + "%");
                sumTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                sumTv.setTypeface(Typeface.DEFAULT_BOLD);
                sumTv.setTextColor(Color.parseColor(dark ? "#7DD3FC" : "#0369A1"));
                sumTv.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
                GradientDrawable smBg = new GradientDrawable();
                smBg.setCornerRadius(dp(activity, 12));
                smBg.setColor(Color.parseColor(dark ? "#0C2D48" : "#E0F2FE"));
                sumTv.setBackground(smBg);
                list.addView(sumTv);
            } else {
                // #12 Interactive Tap Skills Library
                int eqSkill = PetPowerupManager.getEquippedSkillId(activity);
                for (final PetPowerupManager.SkillDef sk : PetPowerupManager.SKILLS) {
                    boolean owned = PetPowerupManager.isSkillOwned(activity, sk.id);
                    boolean equipped = owned && (sk.id == eqSkill);

                    LinearLayout card = new LinearLayout(activity);
                    card.setOrientation(LinearLayout.HORIZONTAL);
                    card.setGravity(Gravity.CENTER_VERTICAL);
                    card.setPadding(dp(activity, 13), dp(activity, 11), dp(activity, 13), dp(activity, 11));
                    GradientDrawable cBg = new GradientDrawable();
                    cBg.setCornerRadius(dp(activity, 15));
                    cBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
                    cBg.setStroke(dp(activity, equipped ? 2 : 1), Color.parseColor(
                            equipped ? "#A855F7" : (dark ? "#334155" : "#E2E8F0")));
                    card.setBackground(cBg);

                    TextView emo = new TextView(activity);
                    emo.setText(sk.emoji);
                    emo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25f);
                    emo.setPadding(0, 0, dp(activity, 10), 0);
                    card.addView(emo);

                    LinearLayout info = new LinearLayout(activity);
                    info.setOrientation(LinearLayout.VERTICAL);
                    TextView nm = new TextView(activity);
                    nm.setText(sk.name);
                    nm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                    nm.setTypeface(Typeface.DEFAULT_BOLD);
                    nm.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
                    info.addView(nm);
                    TextView ds = new TextView(activity);
                    ds.setText(sk.desc);
                    ds.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.4f);
                    ds.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
                    info.addView(ds);
                    card.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    Button prevBtn = makePillButton(activity, "試看", "#334155");
                    LinearLayout.LayoutParams pvBtnLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    pvBtnLp.rightMargin = dp(activity, 6);
                    prevBtn.setOnClickListener(v -> {
                        previewPet.setEquippedSkillId(sk.id);
                        previewPet.triggerReaction(EEPetView.REACTION_NORMAL);
                    });
                    card.addView(prevBtn, pvBtnLp);

                    String actLabel = equipped ? "使用中" : (owned ? "裝備" : ("⚡" + sk.coinCost));
                    String actHex = equipped ? "#059669" : (owned ? "#7C3AED" : (coins >= sk.coinCost ? "#D97706" : "#475569"));
                    Button actBtn = makePillButton(activity, actLabel, actHex);
                    actBtn.setOnClickListener(v -> {
                        if (equipped) {
                            previewPet.setEquippedSkillId(sk.id);
                            previewPet.triggerReaction(EEPetView.REACTION_NORMAL);
                            return;
                        }
                        if (owned) {
                            PetPowerupManager.setEquippedSkillId(activity, sk.id);
                            previewPet.setEquippedSkillId(sk.id);
                            previewPet.triggerReaction(EEPetView.REACTION_NORMAL);
                            SoundFxManager.playPetPat(activity);
                            Toast.makeText(activity, "🎞️ 已裝備招式「" + sk.name + "」！", Toast.LENGTH_SHORT).show();
                            rebuildRef[0].run();
                            if (onUpdated != null) onUpdated.run();
                        } else if (PetPowerupManager.buyAndEquipSkill(activity, sk.id)) {
                            previewPet.setEquippedSkillId(sk.id);
                            previewPet.triggerReaction(EEPetView.REACTION_NORMAL);
                            SoundFxManager.playGachaOpen(activity, 1);
                            Toast.makeText(activity, "🎉 已解鎖並裝備「" + sk.name + "」！", Toast.LENGTH_SHORT).show();
                            rebuildRef[0].run();
                            if (onUpdated != null) onUpdated.run();
                        } else {
                            Toast.makeText(activity,
                                    "電能幣不足（還差 " + (sk.coinCost - FunArcadeManager.getCoins(activity)) + " 幣）",
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                    card.addView(actBtn);

                    LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    cLp.bottomMargin = dp(activity, 9);
                    list.addView(card, cLp);
                }
            }
        };

        tabLabBtn.setOnClickListener(v -> {
            if (activeTab[0] != TAB_LAB) {
                activeTab[0] = TAB_LAB;
                rebuildRef[0].run();
            }
        });
        tabSkillsBtn.setOnClickListener(v -> {
            if (activeTab[0] != TAB_SKILLS) {
                activeTab[0] = TAB_SKILLS;
                rebuildRef[0].run();
            }
        });

        rebuildRef[0].run();
        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, root, true));
        Window w = sheet.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            int maxH = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.88f);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, maxH);
        }
        BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, sheet);
        sheet.show();
    }

    private static Button makeTabButton(Context ctx, String text) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.8f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinHeight(dp(ctx, 36));
        b.setMinimumHeight(dp(ctx, 36));
        b.setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6));
        b.setStateListAnimator(null);
        return b;
    }

    private static Button makePillButton(Context ctx, String text, String hex) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setStateListAnimator(null);
        b.setPadding(dp(ctx, 11), dp(ctx, 7), dp(ctx, 11), dp(ctx, 7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(hex));
        bg.setCornerRadius(dp(ctx, 999));
        b.setBackground(bg);
        return b;
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}
