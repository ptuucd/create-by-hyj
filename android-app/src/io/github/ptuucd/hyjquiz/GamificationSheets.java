package io.github.ptuucd.hyjquiz;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Native Bottom Sheets for HYJ Quiz Gamification (v1.6.0):
 * 1. Lightning Blind Box Gacha Drawer (with shake/flash reveal animation, live EEPetView preview,
 *    1-tap equip, collection catalog, and unlimited pulls for logged-in administrators)
 * 2. Daily Quests + 14-Badge Achievement Wall & Equippable Title Picker + Battle Card trigger
 */
public final class GamificationSheets {

    public static final int SECTION_QUESTS = 0;
    public static final int SECTION_BADGES = 1;

    private static final java.util.WeakHashMap<Activity, Dialog> ACTIVE_SHEETS =
            new java.util.WeakHashMap<>();

    private static void registerActiveSheet(Activity activity, Dialog sheet) {
        if (activity == null || sheet == null) return;
        Dialog prev = ACTIVE_SHEETS.put(activity, sheet);
        if (prev != null && prev != sheet && prev.isShowing()) {
            try {
                prev.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    private GamificationSheets() {
    }

    // ==================== 1. Lightning Blind Box Gacha Sheet ====================

    public static void showBlindBoxSheet(Activity activity, boolean dark, Runnable onPetUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        GamificationManager.ensureInitialized(activity);

        final Handler handler = new Handler(Looper.getMainLooper());
        final AnimatorSet[] activeShakeAnim = {null};
        final Dialog sheet = new Dialog(activity,
                dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        registerActiveSheet(activity, sheet);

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

        // Top Handle & Header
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
        titleTv.setText("⚡ 雷電盲盒轉蛋機");
        titleTv.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView ticketPill = new TextView(activity);
        ticketPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        ticketPill.setTypeface(Typeface.DEFAULT_BOLD);
        ticketPill.setPadding(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4));
        titleRow.addView(ticketPill);
        topHead.addView(titleRow);

        final TextView collectionSubTv = new TextView(activity);
        collectionSubTv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        collectionSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(activity, 4);
        topHead.addView(collectionSubTv, subLp);
        outerRoot.addView(topHead);

        // Scrollable Body
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 20));

        // Gacha Stage Box (Animated Mystery Box -> Reveal Preview)
        final LinearLayout stageBox = new LinearLayout(activity);
        stageBox.setOrientation(LinearLayout.VERTICAL);
        stageBox.setGravity(Gravity.CENTER_HORIZONTAL);
        stageBox.setPadding(dp(activity, 16), dp(activity, 18), dp(activity, 16), dp(activity, 18));
        GradientDrawable stBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#0B132B"), Color.parseColor("#1E1B4B"), Color.parseColor("#312E81")}
        );
        stBg.setCornerRadius(dp(activity, 20));
        stBg.setStroke(dp(activity, 1), Color.argb(95, 250, 204, 21));
        stageBox.setBackground(stBg);

        final TextView rarityBadgeTv = new TextView(activity);
        rarityBadgeTv.setText("🎰 機率：造型 60%（含重複轉能量）｜未中獎 40%");
        rarityBadgeTv.setTextColor(Color.parseColor("#FEF08A"));
        rarityBadgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        rarityBadgeTv.setTypeface(Typeface.DEFAULT_BOLD);
        rarityBadgeTv.setPadding(dp(activity, 10), dp(activity, 4), dp(activity, 10), dp(activity, 4));
        GradientDrawable rbBg = new GradientDrawable();
        rbBg.setColor(Color.argb(56, 250, 204, 21));
        rbBg.setCornerRadius(dp(activity, 999));
        rarityBadgeTv.setBackground(rbBg);
        stageBox.addView(rarityBadgeTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView bigEmojiTv = new TextView(activity);
        bigEmojiTv.setText("🎁");
        bigEmojiTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 58f);
        bigEmojiTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams beLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        beLp.topMargin = dp(activity, 12);
        beLp.bottomMargin = dp(activity, 6);
        stageBox.addView(bigEmojiTv, beLp);

        // Live Pet Preview (shown right after drawing a cosmetic!)
        final EEPetView revealPetView = new EEPetView(activity);
        revealPetView.setClickable(false);
        revealPetView.setVisibility(View.GONE);
        LinearLayout.LayoutParams rpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 172));
        rpLp.topMargin = dp(activity, 10);
        rpLp.bottomMargin = dp(activity, 8);
        stageBox.addView(revealPetView, rpLp);

        final TextView revealNameTv = new TextView(activity);
        revealNameTv.setText("點擊下方開啟雷電盲盒！");
        revealNameTv.setTextColor(Color.WHITE);
        revealNameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        revealNameTv.setTypeface(Typeface.DEFAULT_BOLD);
        revealNameTv.setGravity(Gravity.CENTER);
        stageBox.addView(revealNameTv);

        final TextView revealDescTv = new TextView(activity);
        revealDescTv.setText("內含 🎆 2027 曜黑赤金限定、SSR／SR 造型共 "
                + GamificationManager.getActiveGachaPoolCount()
                + " 款！每次抽到重複造型可獲 +1 量子碎片（10/12/15 片可熔爐換指定造型）。");
        revealDescTv.setTextColor(Color.parseColor("#BFDBFE"));
        revealDescTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        revealDescTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rdLp.topMargin = dp(activity, 4);
        stageBox.addView(revealDescTv, rdLp);

        // Multi-Pull Results Breakdown Container (hidden on single pull, shown on 5/10 pulls!)
        final LinearLayout multiResultsBox = new LinearLayout(activity);
        multiResultsBox.setOrientation(LinearLayout.VERTICAL);
        multiResultsBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrLp.topMargin = dp(activity, 10);
        stageBox.addView(multiResultsBox, mrLp);

        final Button quickEquipBtn = createPrimaryPillButton(activity, "✨ 立即裝備到 EE 寵物", "#059669", "#10B981");
        quickEquipBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams qeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qeLp.topMargin = dp(activity, 12);
        stageBox.addView(quickEquipBtn, qeLp);

        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.bottomMargin = dp(activity, 12);
        body.addView(stageBox, stLp);

        // 3-Button Consecutive Multi-Pull Bar: 1x / 5x / 10x
        LinearLayout drawRow = new LinearLayout(activity);
        drawRow.setOrientation(LinearLayout.HORIZONTAL);
        drawRow.setGravity(Gravity.CENTER_VERTICAL);

        final Button drawBtn1 = createPrimaryPillButton(activity, "⚡ 單抽", "#D97706", "#EA580C");
        final Button drawBtn5 = createPrimaryPillButton(activity, "🔥 5 連抽", "#7C3AED", "#DB2777");
        final Button drawBtn10 = createPrimaryPillButton(activity, "🌟 10 連抽", "#F59E0B", "#EF4444");
        Button[] drawButtons = {drawBtn1, drawBtn5, drawBtn10};
        for (int i = 0; i < drawButtons.length; i++) {
            Button b = drawButtons[i];
            b.setSingleLine(true);
            b.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            b.setPadding(dp(activity, 4), dp(activity, 11), dp(activity, 4), dp(activity, 11));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < drawButtons.length - 1) {
                bLp.rightMargin = dp(activity, 6);
            }
            drawRow.addView(b, bLp);
        }
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drLp.bottomMargin = dp(activity, 6);
        body.addView(drawRow, drLp);

        final TextView drawHintTv = new TextView(activity);
        drawHintTv.setGravity(Gravity.CENTER);
        drawHintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        drawHintTv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        LinearLayout.LayoutParams dhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dhLp.bottomMargin = dp(activity, 8);
        body.addView(drawHintTv, dhLp);

        final Button shardForgeBtn = createPrimaryPillButton(activity, "♻️ 量子碎片熔爐（0 片）", "#0F766E", "#0D9488");
        shardForgeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams sfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sfLp.bottomMargin = dp(activity, 14);
        body.addView(shardForgeBtn, sfLp);

        // Catalog Header & Container
        TextView catTitle = new TextView(activity);
        catTitle.setText("📖 當期盲盒圖鑑（共 " + GamificationManager.getActiveGachaPoolCount() + " 款・含 2027 曜黑赤金限定）");
        catTitle.setTextColor(Color.parseColor(dark ? "#F1F5F9" : "#0F172A"));
        catTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        catTitle.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams ctLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ctLp.bottomMargin = dp(activity, 8);
        body.addView(catTitle, ctLp);

        final LinearLayout catalogBox = new LinearLayout(activity);
        catalogBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(catalogBox);

        scroll.addView(body);
        outerRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final boolean[] isAnimating = {false};
        final GamificationManager.LootItem[] lastDrawn = {null};

        final Runnable[] refreshUiRef = {null};
        refreshUiRef[0] = () -> {
            boolean isAdmin = EEPetManager.isAdminSession(activity);
            int tickets = GamificationManager.getGachaTickets(activity);
            int ownedCount = GamificationManager.getUnlockedActivePoolCount(activity);
            int totalPool = GamificationManager.getActiveGachaPoolCount();

            GradientDrawable tpBg = new GradientDrawable();
            tpBg.setCornerRadius(dp(activity, 999));
            if (isAdmin) {
                tpBg.setColor(Color.parseColor(dark ? "#3B2806" : "#FEF3C7"));
                tpBg.setStroke(dp(activity, 1), Color.parseColor("#F59E0B"));
                ticketPill.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
                ticketPill.setText("👑 無限抽");
            } else {
                tpBg.setColor(Color.parseColor(dark ? "#1E293B" : "#EFF6FF"));
                tpBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#334155" : "#BFDBFE"));
                ticketPill.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
                ticketPill.setText("🎟️ 剩餘 " + tickets + " 抽");
            }
            ticketPill.setBackground(tpBg);

            collectionSubTv.setText("當期圖鑑進度：" + ownedCount + " / " + totalPool
                    + (ownedCount >= totalPool ? "（🎉 當期全制霸！）" : "・完成今日全部 3 項任務可領 1 抽！"));

            boolean can1 = GamificationManager.canOpenBlindBoxCount(activity, 1);
            boolean can5 = GamificationManager.canOpenBlindBoxCount(activity, 5);
            boolean can10 = GamificationManager.canOpenBlindBoxCount(activity, 10);

            drawBtn1.setEnabled(can1 && !isAnimating[0]);
            drawBtn1.setAlpha(can1 ? 1f : 0.42f);
            drawBtn5.setEnabled(can5 && !isAnimating[0]);
            drawBtn5.setAlpha(can5 ? 1f : 0.42f);
            drawBtn10.setEnabled(can10 && !isAnimating[0]);
            drawBtn10.setAlpha(can10 ? 1f : 0.42f);

            if (isAdmin) {
                drawHintTv.setText("👑 無限抽模式已開啟・單抽／5 連／10 連隨時開抽！");
            } else if (tickets >= 10) {
                drawHintTv.setText("🎟️ 目前擁有 " + tickets + " 抽・單抽／5 連／10 連皆可使用！");
            } else if (tickets >= 5) {
                drawHintTv.setText("🎟️ 目前擁有 " + tickets + " 抽・可使用單抽或 5 連抽（再存 " + (10 - tickets) + " 張開 10 連）");
            } else if (tickets > 0) {
                drawHintTv.setText("🎟️ 目前擁有 " + tickets + " 抽・集滿 5 張解鎖 5 連抽、10 張解鎖 10 連抽！");
            } else {
                drawHintTv.setText("🔒 抽獎券已用完・完成今日全部 3 項每日任務即可領取 1 抽！");
            }

            int shards = PetPowerupManager.getQuantumShards(activity);
            shardForgeBtn.setText("♻️ 量子碎片熔爐（目前 " + shards + " 片・10/12/15 片換指定造型）");
            shardForgeBtn.setOnClickListener(v -> showShardForgeDialog(activity, dark, () -> {
                if (refreshUiRef[0] != null) refreshUiRef[0].run();
                if (onPetUpdated != null) onPetUpdated.run();
            }));

            // Rebuild catalog items: Active gacha pool first (18 items)
            catalogBox.removeAllViews();
            Set<String> ownedIds = GamificationManager.getUnlockedLootIds(activity);
            List<GamificationManager.LootItem> ownedLegacyItems = new ArrayList<>();
            for (GamificationManager.LootItem item : GamificationManager.BLIND_BOX_POOL) {
                boolean owned = ownedIds.contains(item.id);
                if (!item.inGachaPool) {
                    if (owned) ownedLegacyItems.add(item);
                    continue;
                }
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
                GradientDrawable rBg = new GradientDrawable();
                rBg.setCornerRadius(dp(activity, 13));
                if (owned) {
                    rBg.setColor(dark ? Color.argb(38, 16, 185, 129) : Color.parseColor("#ECFDF5"));
                    rBg.setStroke(dp(activity, 1), dark ? Color.argb(80, 52, 211, 153) : Color.parseColor("#A7F3D0"));
                } else if (item.rarity == GamificationManager.RARITY_NY27) {
                    rBg.setColor(dark ? Color.argb(42, 245, 158, 11) : Color.parseColor("#FFFBEB"));
                    rBg.setStroke(dp(activity, 1), dark ? Color.argb(110, 250, 204, 21) : Color.parseColor("#FCD34D"));
                } else {
                    rBg.setColor(Color.parseColor(dark ? "#162035" : "#F8FAFC"));
                    rBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#26334D" : "#E2E8F0"));
                }
                row.setBackground(rBg);

                TextView iconTv = new TextView(activity);
                iconTv.setText(item.icon);
                iconTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
                LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(
                        dp(activity, 36), ViewGroup.LayoutParams.WRAP_CONTENT);
                icLp.rightMargin = dp(activity, 8);
                row.addView(iconTv, icLp);

                LinearLayout col = new LinearLayout(activity);
                col.setOrientation(LinearLayout.VERTICAL);

                TextView nm = new TextView(activity);
                nm.setText(item.name + "  [" + item.rarityLabel() + "]");
                nm.setTextColor(Color.parseColor(dark ? (owned ? "#F8FAFC" : "#CBD5E1") : (owned ? "#0F172A" : "#334155")));
                nm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                nm.setTypeface(Typeface.DEFAULT_BOLD);
                col.addView(nm);

                TextView ds = new TextView(activity);
                ds.setText(item.slotLabel() + "・" + item.desc);
                ds.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
                ds.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
                col.addView(ds);

                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView st = new TextView(activity);
                st.setText(owned ? "✨ 裝備" : "🔒 盲盒");
                st.setTextColor(Color.parseColor(owned
                        ? (dark ? "#6EE7B7" : "#047857")
                        : (dark ? "#94A3B8" : "#64748B")));
                st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                st.setTypeface(Typeface.DEFAULT_BOLD);
                row.addView(st);

                if (owned) {
                    row.setOnClickListener(v -> {
                        GamificationManager.equipLootItem(activity, item);
                        HYJHomeWidgetProvider.requestUpdate(activity);
                        if (onPetUpdated != null) onPetUpdated.run();
                        Toast.makeText(activity, "✨ 已立即裝備「" + item.icon + " " + item.name + "」！", Toast.LENGTH_SHORT).show();
                    });
                }

                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rowLp.bottomMargin = dp(activity, 7);
                catalogBox.addView(row, rowLp);
            }

            // Owned retired seasonal items remain permanently accessible & equippable here!
            if (!ownedLegacyItems.isEmpty()) {
                TextView legTitle = new TextView(activity);
                legTitle.setText("⏳ 已收藏絕版限定（" + ownedLegacyItems.size() + " 件・點擊即可裝備）");
                legTitle.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
                legTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                legTitle.setTypeface(Typeface.DEFAULT_BOLD);
                LinearLayout.LayoutParams ltLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                ltLp.topMargin = dp(activity, 10);
                ltLp.bottomMargin = dp(activity, 6);
                catalogBox.addView(legTitle, ltLp);

                for (final GamificationManager.LootItem item : ownedLegacyItems) {
                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
                    GradientDrawable rBg = new GradientDrawable();
                    rBg.setCornerRadius(dp(activity, 13));
                    rBg.setColor(dark ? Color.argb(34, 245, 158, 11) : Color.parseColor("#FFFBEB"));
                    rBg.setStroke(dp(activity, 1), dark ? Color.argb(85, 250, 204, 21) : Color.parseColor("#FDE68A"));
                    row.setBackground(rBg);

                    TextView iconTv = new TextView(activity);
                    iconTv.setText(item.icon);
                    iconTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
                    LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(
                            dp(activity, 36), ViewGroup.LayoutParams.WRAP_CONTENT);
                    icLp.rightMargin = dp(activity, 8);
                    row.addView(iconTv, icLp);

                    LinearLayout col = new LinearLayout(activity);
                    col.setOrientation(LinearLayout.VERTICAL);
                    TextView nm = new TextView(activity);
                    nm.setText(item.name + "  [" + item.rarityLabel() + "]");
                    nm.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
                    nm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    nm.setTypeface(Typeface.DEFAULT_BOLD);
                    col.addView(nm);
                    TextView ds = new TextView(activity);
                    ds.setText(item.slotLabel() + "・" + item.desc);
                    ds.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
                    ds.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
                    col.addView(ds);
                    row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView st = new TextView(activity);
                    st.setText("✨ 裝備");
                    st.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
                    st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                    st.setTypeface(Typeface.DEFAULT_BOLD);
                    row.addView(st);

                    row.setOnClickListener(v -> {
                        GamificationManager.equipLootItem(activity, item);
                        HYJHomeWidgetProvider.requestUpdate(activity);
                        if (onPetUpdated != null) onPetUpdated.run();
                        Toast.makeText(activity, "✨ 已立即裝備「" + item.icon + " " + item.name + "」！", Toast.LENGTH_SHORT).show();
                    });

                    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rowLp.bottomMargin = dp(activity, 7);
                    catalogBox.addView(row, rowLp);
                }
            }

            // Promo entry card to Legacy Limited Shop (preview & buy retired seasonal items with coins)
            LinearLayout legacyCta = new LinearLayout(activity);
            legacyCta.setOrientation(LinearLayout.HORIZONTAL);
            legacyCta.setGravity(Gravity.CENTER_VERTICAL);
            legacyCta.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
            GradientDrawable lcBg = new GradientDrawable();
            lcBg.setCornerRadius(dp(activity, 14));
            lcBg.setColor(dark ? Color.argb(46, 217, 119, 6) : Color.parseColor("#FFF7ED"));
            lcBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#D97706" : "#FDBA74"));
            legacyCta.setBackground(lcBg);

            LinearLayout lcCol = new LinearLayout(activity);
            lcCol.setOrientation(LinearLayout.VERTICAL);
            TextView lcTitle = new TextView(activity);
            lcTitle.setText("⏳ 錯過往期限定？逛逛「絕版限定返場商店」");
            lcTitle.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#9A3412"));
            lcTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.8f);
            lcTitle.setTypeface(Typeface.DEFAULT_BOLD);
            lcCol.addView(lcTitle);
            TextView lcSub = new TextView(activity);
            lcSub.setText("可用電能幣預覽試穿並收藏往期限定造型、家具與桌面皮膚");
            lcSub.setTextColor(Color.parseColor(dark ? "#FDBA74" : "#C2410C"));
            lcSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            lcCol.addView(lcSub);
            legacyCta.addView(lcCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView lcArrow = new TextView(activity);
            lcArrow.setText("前往 →");
            lcArrow.setTextColor(Color.parseColor(dark ? "#FEF08A" : "#B45309"));
            lcArrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            lcArrow.setTypeface(Typeface.DEFAULT_BOLD);
            legacyCta.addView(lcArrow);

            legacyCta.setOnClickListener(v -> {
                sheet.dismiss();
                FunArcadeSheets.showSnackShopSheet(activity, dark,
                        FunArcadeSheets.SHOP_TAB_LEGACY, null, onPetUpdated);
            });
            LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lcLp.topMargin = dp(activity, 8);
            catalogBox.addView(legacyCta, lcLp);
        };

        quickEquipBtn.setOnClickListener(v -> {
            if (lastDrawn[0] != null) {
                GamificationManager.equipLootItem(activity, lastDrawn[0]);
                HYJHomeWidgetProvider.requestUpdate(activity);
                if (onPetUpdated != null) onPetUpdated.run();
                Toast.makeText(activity, "✨ 已裝備「" + lastDrawn[0].icon + " " + lastDrawn[0].name + "」⚡", Toast.LENGTH_SHORT).show();
                quickEquipBtn.setText("✓ 已裝備中");
                quickEquipBtn.setEnabled(false);
            }
        });

        final View.OnClickListener drawClickHandler = v -> {
            final int pullCount = (v == drawBtn10) ? 10 : ((v == drawBtn5) ? 5 : 1);
            if (isAnimating[0] || !GamificationManager.canOpenBlindBoxCount(activity, pullCount)) return;
            isAnimating[0] = true;
            drawBtn1.setEnabled(false);
            drawBtn5.setEnabled(false);
            drawBtn10.setEnabled(false);
            quickEquipBtn.setVisibility(View.GONE);
            multiResultsBox.setVisibility(View.GONE);
            multiResultsBox.removeAllViews();
            revealPetView.setVisibility(View.GONE);
            bigEmojiTv.setVisibility(View.VISIBLE);
            bigEmojiTv.setText(pullCount >= 10 ? "🌟" : (pullCount >= 5 ? "🔥" : "🎁"));
            revealNameTv.setText(pullCount > 1
                    ? ("⚡ " + pullCount + " 連高壓盲盒充能開箱中…")
                    : "⚡ 高壓能量充能開箱中…");
            revealDescTv.setText("正在解鎖限定電能膠囊！");

            if (SoundFxManager.shouldVibrate(activity)) {
                try {
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                } catch (Throwable ignored) {
                }
            }

            // Exciting shake animation on mystery box
            ObjectAnimator shake = ObjectAnimator.ofFloat(bigEmojiTv, "rotation",
                    0f, -16f, 16f, -14f, 14f, -10f, 10f, 0f);
            ObjectAnimator scaleX = ObjectAnimator.ofFloat(bigEmojiTv, "scaleX", 1f, 1.25f, 0.92f, 1.30f, 1f);
            ObjectAnimator scaleY = ObjectAnimator.ofFloat(bigEmojiTv, "scaleY", 1f, 0.88f, 1.22f, 0.90f, 1f);
            if (activeShakeAnim[0] != null) {
                try { activeShakeAnim[0].cancel(); } catch (Throwable ignored) {}
            }
            AnimatorSet anim = new AnimatorSet();
            anim.playTogether(shake, scaleX, scaleY);
            anim.setDuration(620L);
            activeShakeAnim[0] = anim;
            anim.start();

            handler.postDelayed(() -> {
                isAnimating[0] = false;
                if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;

                GamificationManager.MultiGachaResult res = GamificationManager.openBlindBoxMulti(activity, pullCount);
                if (!res.success || res.rolls.isEmpty()) {
                    refreshUiRef[0].run();
                    return;
                }

                // Play celebratory gacha reveal sound scaled by best newly unlocked rarity!
                int soundTier = 0;
                if (res.newCount > 0 && res.highlightItem != null) {
                    soundTier = (res.highlightItem.rarity >= GamificationManager.RARITY_SSR) ? 2 : 1;
                }
                SoundFxManager.playGachaOpen(activity, soundTier);

                if (pullCount == 1) {
                    GamificationManager.GachaRoll single = res.rolls.get(0);
                    multiResultsBox.setVisibility(View.GONE);
                    if (single.outcome == GamificationManager.OUTCOME_MISS || single.item == null) {
                        lastDrawn[0] = null;
                        bigEmojiTv.setVisibility(View.VISIBLE);
                        bigEmojiTv.setText("💨");
                        revealPetView.setVisibility(View.GONE);

                        GradientDrawable missRb = new GradientDrawable();
                        missRb.setColor(Color.parseColor("#334155"));
                        missRb.setCornerRadius(dp(activity, 999));
                        rarityBadgeTv.setBackground(missRb);
                        rarityBadgeTv.setTextColor(Color.parseColor("#CBD5E1"));
                        rarityBadgeTv.setText("💨 銘謝惠顧  ·  本次未中獎");

                        revealNameTv.setText(single.missHeadline.isEmpty() ? "💨 哎呀！本次沒有抽中造型" : single.missHeadline);
                        revealDescTv.setText("沒關係再接再厲！盲盒附贈微電安慰能量：+" + res.totalBonusExp + " EXP ⚡");
                        quickEquipBtn.setVisibility(View.GONE);
                    } else {
                        GamificationManager.LootItem loot = single.item;
                        boolean isDup = (single.outcome == GamificationManager.OUTCOME_DUPLICATE);
                        lastDrawn[0] = loot;
                        bigEmojiTv.setVisibility(View.GONE);
                        revealPetView.setVisibility(View.VISIBLE);
                        previewLootOnPetView(activity, revealPetView, loot,
                                isDup ? EEPetView.REACTION_WRONG : EEPetView.REACTION_COMBO);

                        GradientDrawable winRb = new GradientDrawable();
                        winRb.setCornerRadius(dp(activity, 999));
                        if (isDup) {
                            winRb.setColor(Color.parseColor("#B45309"));
                            rarityBadgeTv.setBackground(winRb);
                            rarityBadgeTv.setTextColor(Color.parseColor("#FEF08A"));
                            rarityBadgeTv.setText("♻️ 重複造型  ·  +1 量子碎片");

                            revealNameTv.setText("♻️ 重複抽中：" + loot.icon + " " + loot.name);
                            revealDescTv.setText("你已經擁有這款造型！自動分解獲 +1 量子碎片 ＋ " + res.totalBonusExp + " EXP ⚡");
                            quickEquipBtn.setText("✨ 直接換上此造型");
                        } else {
                            winRb.setColor(Color.parseColor(loot.rarityColorHex()));
                            rarityBadgeTv.setBackground(winRb);
                            rarityBadgeTv.setTextColor(Color.WHITE);
                            rarityBadgeTv.setText("✨ NEW！ " + loot.rarityLabel() + "  ·  " + loot.slotLabel());

                            revealNameTv.setText("🎉 " + loot.icon + " " + loot.name);
                            revealDescTv.setText(loot.desc + "（額外贈送 +" + res.totalBonusExp + " EXP）");
                            quickEquipBtn.setText("✨ 立即裝備到 EE 寵物");
                        }
                        quickEquipBtn.setEnabled(true);
                        quickEquipBtn.setVisibility(View.VISIBLE);
                    }
                } else {
                    // 5-Pull / 10-Pull Multi-Draw Summary & Full Breakdown List!
                    GradientDrawable multiRb = new GradientDrawable();
                    multiRb.setCornerRadius(dp(activity, 999));
                    if (res.newCount > 0) {
                        multiRb.setColor(Color.parseColor("#7C3AED"));
                        rarityBadgeTv.setTextColor(Color.WHITE);
                        rarityBadgeTv.setText("🎉 " + pullCount + " 連抽大豐收  ·  ✨ 新解鎖 " + res.newCount + " 款！");
                    } else if (res.dupCount > 0) {
                        multiRb.setColor(Color.parseColor("#B45309"));
                        rarityBadgeTv.setTextColor(Color.parseColor("#FEF08A"));
                        rarityBadgeTv.setText("♻️ " + pullCount + " 連抽結算  ·  重複轉高壓能量");
                    } else {
                        multiRb.setColor(Color.parseColor("#334155"));
                        rarityBadgeTv.setTextColor(Color.parseColor("#CBD5E1"));
                        rarityBadgeTv.setText("💨 " + pullCount + " 連抽結算  ·  全數未中獎");
                    }
                    rarityBadgeTv.setBackground(multiRb);

                    if (res.highlightItem != null) {
                        lastDrawn[0] = res.highlightItem;
                        bigEmojiTv.setVisibility(View.GONE);
                        revealPetView.setVisibility(View.VISIBLE);
                        previewLootOnPetView(activity, revealPetView, res.highlightItem,
                                res.highlightIsNew ? EEPetView.REACTION_COMBO : EEPetView.REACTION_CORRECT);
                        revealNameTv.setText((res.highlightIsNew ? "✨ 焦點新造型：" : "♻️ 最高稀有度：")
                                + res.highlightItem.icon + " " + res.highlightItem.name);
                        quickEquipBtn.setText("✨ 立即裝備「" + res.highlightItem.name + "」");
                        quickEquipBtn.setEnabled(true);
                        quickEquipBtn.setVisibility(View.VISIBLE);
                    } else {
                        lastDrawn[0] = null;
                        bigEmojiTv.setVisibility(View.VISIBLE);
                        bigEmojiTv.setText("💨");
                        revealPetView.setVisibility(View.GONE);
                        revealNameTv.setText("💨 哎呀！" + pullCount + " 連抽都與造型擦肩而過");
                        quickEquipBtn.setVisibility(View.GONE);
                    }

                    revealDescTv.setText("✨ 新造型 " + res.newCount
                            + " · ♻️ 重複 " + res.dupCount
                            + " · 💨 未中 " + res.missCount
                            + " ｜ 共獲得 +" + res.totalBonusExp + " EXP ⚡");

                    // Populate clickable breakdown rows inside stageBox
                    multiResultsBox.removeAllViews();
                    multiResultsBox.setVisibility(View.VISIBLE);
                    for (int idx = 0; idx < res.rolls.size(); idx++) {
                        final GamificationManager.GachaRoll roll = res.rolls.get(idx);
                        LinearLayout itemRow = new LinearLayout(activity);
                        itemRow.setOrientation(LinearLayout.HORIZONTAL);
                        itemRow.setGravity(Gravity.CENTER_VERTICAL);
                        itemRow.setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 10), dp(activity, 6));

                        GradientDrawable irBg = new GradientDrawable();
                        irBg.setCornerRadius(dp(activity, 10));
                        if (roll.outcome == GamificationManager.OUTCOME_NEW_ITEM) {
                            irBg.setColor(Color.argb(65, 16, 185, 129));
                            irBg.setStroke(dp(activity, 1), Color.argb(140, 52, 211, 153));
                        } else if (roll.outcome == GamificationManager.OUTCOME_DUPLICATE) {
                            irBg.setColor(Color.argb(46, 245, 158, 11));
                            irBg.setStroke(dp(activity, 1), Color.argb(90, 251, 191, 36));
                        } else {
                            irBg.setColor(Color.argb(42, 148, 163, 184));
                        }
                        itemRow.setBackground(irBg);

                        TextView numTv = new TextView(activity);
                        numTv.setText("#" + (idx + 1));
                        numTv.setTextColor(Color.parseColor("#94A3B8"));
                        numTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                        numTv.setTypeface(Typeface.DEFAULT_BOLD);
                        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                                dp(activity, 26), ViewGroup.LayoutParams.WRAP_CONTENT);
                        itemRow.addView(numTv, nLp);

                        TextView tagTv = new TextView(activity);
                        tagTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
                        tagTv.setTypeface(Typeface.DEFAULT_BOLD);
                        tagTv.setPadding(dp(activity, 5), dp(activity, 1), dp(activity, 5), dp(activity, 1));
                        GradientDrawable tagBg = new GradientDrawable();
                        tagBg.setCornerRadius(dp(activity, 6));
                        if (roll.outcome == GamificationManager.OUTCOME_NEW_ITEM) {
                            tagTv.setText("NEW");
                            tagTv.setTextColor(Color.WHITE);
                            tagBg.setColor(Color.parseColor("#10B981"));
                        } else if (roll.outcome == GamificationManager.OUTCOME_DUPLICATE) {
                            tagTv.setText("重複");
                            tagTv.setTextColor(Color.parseColor("#FEF08A"));
                            tagBg.setColor(Color.parseColor("#B45309"));
                        } else {
                            tagTv.setText("未中");
                            tagTv.setTextColor(Color.parseColor("#CBD5E1"));
                            tagBg.setColor(Color.parseColor("#475569"));
                        }
                        tagTv.setBackground(tagBg);
                        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        tLp.rightMargin = dp(activity, 7);
                        itemRow.addView(tagTv, tLp);

                        TextView labelTv = new TextView(activity);
                        labelTv.setSingleLine(true);
                        labelTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        labelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                        if (roll.item != null) {
                            labelTv.setText(roll.item.icon + " " + roll.item.name + " (" + roll.item.rarityLabel() + ")");
                            labelTv.setTextColor(Color.WHITE);
                            labelTv.setTypeface(Typeface.DEFAULT_BOLD);
                        } else {
                            labelTv.setText("💨 未中獎（+5 EXP）");
                            labelTv.setTextColor(Color.parseColor("#CBD5E1"));
                        }
                        itemRow.addView(labelTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                        if (roll.item != null) {
                            final GamificationManager.LootItem rowLoot = roll.item;
                            TextView tapTv = new TextView(activity);
                            tapTv.setText("預覽");
                            tapTv.setTextColor(Color.parseColor("#93C5FD"));
                            tapTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                            tapTv.setTypeface(Typeface.DEFAULT_BOLD);
                            itemRow.addView(tapTv);

                            itemRow.setOnClickListener(rv -> {
                                lastDrawn[0] = rowLoot;
                                bigEmojiTv.setVisibility(View.GONE);
                                revealPetView.setVisibility(View.VISIBLE);
                                previewLootOnPetView(activity, revealPetView, rowLoot, EEPetView.REACTION_COMBO);
                                revealNameTv.setText("👀 試穿中：" + rowLoot.icon + " " + rowLoot.name);
                                quickEquipBtn.setText("✨ 立即裝備「" + rowLoot.name + "」");
                                quickEquipBtn.setEnabled(true);
                                quickEquipBtn.setVisibility(View.VISIBLE);
                            });
                        }

                        LinearLayout.LayoutParams irLp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        irLp.bottomMargin = dp(activity, 4);
                        multiResultsBox.addView(itemRow, irLp);
                    }
                }

                if (res.newlyUnlockedBadges != null && !res.newlyUnlockedBadges.isEmpty()) {
                    GamificationManager.BadgeDef b = res.newlyUnlockedBadges.get(0);
                    Toast.makeText(activity, "🏆 解鎖新成就「" + b.icon + " " + b.name + "」！", Toast.LENGTH_LONG).show();
                }

                HYJHomeWidgetProvider.requestUpdate(activity);
                if (onPetUpdated != null) onPetUpdated.run();
                refreshUiRef[0].run();
            }, 640L);
        };

        drawBtn1.setOnClickListener(drawClickHandler);
        drawBtn5.setOnClickListener(drawClickHandler);
        drawBtn10.setOnClickListener(drawClickHandler);

        refreshUiRef[0].run();

        sheet.setOnDismissListener(d -> {
            if (ACTIVE_SHEETS.get(activity) == sheet) {
                ACTIVE_SHEETS.remove(activity);
            }
            handler.removeCallbacksAndMessages(null);
            if (activeShakeAnim[0] != null) {
                try { activeShakeAnim[0].cancel(); } catch (Throwable ignored) {}
                activeShakeAnim[0] = null;
            }
        });
        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, outerRoot, true));
        Window w = sheet.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.88f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxH);
        }
        BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, sheet);
        sheet.show();
    }

    private static void previewLootOnPetView(Activity activity, EEPetView revealPetView,
                                             GamificationManager.LootItem loot, int reactionType) {
        if (activity == null || revealPetView == null || loot == null) return;
        EEPetManager.PetState pet = EEPetManager.getState(activity);
        EEPetManager.PetAppearance ap = pet.appearance;
        int dispLv = pet.effectiveDisplayLevel();
        int pColor = (loot.slotType == GamificationManager.SLOT_COLOR) ? loot.styleIndex : ap.colorTheme;
        int pBg = (loot.slotType == GamificationManager.SLOT_BACKDROP) ? loot.styleIndex : pet.effectiveBackdropLevel();
        int pHead = (loot.slotType == GamificationManager.SLOT_HEAD) ? loot.styleIndex : pet.effectiveHeadStyle();
        int pBack = (loot.slotType == GamificationManager.SLOT_BACK) ? loot.styleIndex : pet.effectiveBackStyle();
        EEPetManager.PetAppearance previewAp = new EEPetManager.PetAppearance(
                pColor, ap.bodyStyle, ap.eyeStyle, 0, ap.equippedFormLv, pBg, pHead, pBack);
        EEPetManager.PetState previewState = new EEPetManager.PetState(
                pet.name, pet.level, pet.stageTitle, pet.totalExp, pet.currentLevelExp,
                pet.nextLevelExp, pet.batteryPercent, pet.totalPats,
                pet.dailyPatRewardsUsed, pet.dailyQuizExpEarned, previewAp);
        revealPetView.updateStateForPreview(previewState, true, dispLv, pBg, pHead, pBack);
        revealPetView.triggerReaction(reactionType);
    }

    // ==================== 2. Daily Quests & Achievements Wall Sheet ====================

    public static void showQuestsAndBadgesSheet(Activity activity, boolean dark,
                                                int initialSection, Runnable onUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        GamificationManager.ensureInitialized(activity);
        GamificationManager.evaluateAndUnlockAchievements(activity);

        final Dialog sheet = new Dialog(activity,
                dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);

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
        hLp.bottomMargin = dp(activity, 12);
        topHead.addView(handle, hLp);

        // 2-Segment Toggle Bar (Daily Quests vs Achievement Wall)
        LinearLayout segBar = new LinearLayout(activity);
        segBar.setOrientation(LinearLayout.HORIZONTAL);
        segBar.setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        GradientDrawable segBg = new GradientDrawable();
        segBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
        segBg.setCornerRadius(dp(activity, 999));
        segBar.setBackground(segBg);

        final TextView tabQuests = new TextView(activity);
        tabQuests.setText("📋 每日小任務");
        tabQuests.setGravity(Gravity.CENTER);
        tabQuests.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tabQuests.setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8));

        final TextView tabBadges = new TextView(activity);
        tabBadges.setText("🏆 成就徽章牆");
        tabBadges.setGravity(Gravity.CENTER);
        tabBadges.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tabBadges.setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8));

        segBar.addView(tabQuests, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        segBar.addView(tabBadges, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topHead.addView(segBar);
        outerRoot.addView(topHead);

        ScrollView scroll = new ScrollView(activity);
        final LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(activity, 20), dp(activity, 6), dp(activity, 20), dp(activity, 22));
        scroll.addView(content);
        outerRoot.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final int[] activeSec = {initialSection == SECTION_BADGES ? SECTION_BADGES : SECTION_QUESTS};
        final Runnable[] renderRef = {null};

        renderRef[0] = () -> {
            styleSegmentTab(activity, tabQuests, activeSec[0] == SECTION_QUESTS, dark);
            styleSegmentTab(activity, tabBadges, activeSec[0] == SECTION_BADGES, dark);
            content.removeAllViews();

            if (activeSec[0] == SECTION_QUESTS) {
                renderQuestsContent(activity, content, dark, sheet, onUpdated, renderRef[0]);
            } else {
                renderBadgesContent(activity, content, dark, sheet, onUpdated, renderRef[0]);
            }
        };

        tabQuests.setOnClickListener(v -> {
            activeSec[0] = SECTION_QUESTS;
            renderRef[0].run();
        });
        tabBadges.setOnClickListener(v -> {
            activeSec[0] = SECTION_BADGES;
            renderRef[0].run();
        });

        renderRef[0].run();

        registerActiveSheet(activity, sheet);
        sheet.setOnDismissListener(d -> {
            if (ACTIVE_SHEETS.get(activity) == sheet) {
                ACTIVE_SHEETS.remove(activity);
            }
        });
        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, outerRoot, true));
        Window w = sheet.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.86f);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, maxH);
        }
        BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, sheet);
        sheet.show();
    }

    private static void renderQuestsContent(Activity activity, LinearLayout parent, boolean dark,
                                            Dialog sheet, Runnable onUpdated, Runnable rerender) {
        boolean isAdmin = EEPetManager.isAdminSession(activity);
        int tickets = GamificationManager.getGachaTickets(activity);

        // Blind-Box Banner Card
        LinearLayout gachaHero = new LinearLayout(activity);
        gachaHero.setOrientation(LinearLayout.HORIZONTAL);
        gachaHero.setGravity(Gravity.CENTER_VERTICAL);
        gachaHero.setPadding(dp(activity, 14), dp(activity, 14), dp(activity, 14), dp(activity, 14));
        GradientDrawable ghBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#1E1B4B"), Color.parseColor("#3B0764")}
        );
        ghBg.setCornerRadius(dp(activity, 16));
        ghBg.setStroke(dp(activity, 1), Color.argb(110, 250, 204, 21));
        gachaHero.setBackground(ghBg);

        LinearLayout ghCol = new LinearLayout(activity);
        ghCol.setOrientation(LinearLayout.VERTICAL);
        TextView ghTitle = new TextView(activity);
        ghTitle.setText("🎁 雷電盲盒（含🎆 2027 限定！）");
        ghTitle.setTextColor(Color.WHITE);
        ghTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        ghTitle.setTypeface(Typeface.DEFAULT_BOLD);
        ghCol.addView(ghTitle);

        TextView ghSub = new TextView(activity);
        ghSub.setText((isAdmin ? "👑 總管理員無限抽模式" : ("目前擁有 🎟️ " + tickets + " 張抽獎券"))
                + " · 當期圖鑑 " + GamificationManager.getUnlockedActivePoolCount(activity)
                + "/" + GamificationManager.getActiveGachaPoolCount());
        ghSub.setTextColor(Color.parseColor("#FDE68A"));
        ghSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        ghCol.addView(ghSub);
        gachaHero.addView(ghCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button openGachaBtn = createPrimaryPillButton(activity, "⚡ 開抽", "#D97706", "#EF4444");
        openGachaBtn.setPadding(dp(activity, 14), dp(activity, 8), dp(activity, 14), dp(activity, 8));
        openGachaBtn.setOnClickListener(v -> {
            sheet.dismiss();
            showBlindBoxSheet(activity, dark, onUpdated);
        });
        gachaHero.addView(openGachaBtn);

        LinearLayout.LayoutParams ghLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ghLp.bottomMargin = dp(activity, 12);
        parent.addView(gachaHero, ghLp);

        // 3 Daily Quests
        List<GamificationManager.DailyQuest> quests = GamificationManager.getDailyQuests(activity);
        for (GamificationManager.DailyQuest q : quests) {
            LinearLayout card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
            GradientDrawable cBg = new GradientDrawable();
            cBg.setCornerRadius(dp(activity, 15));
            if (q.isClaimable()) {
                cBg.setColor(dark ? Color.argb(46, 245, 158, 11) : Color.parseColor("#FFFBEB"));
                cBg.setStroke(dp(activity, 1), Color.parseColor("#F59E0B"));
            } else if (q.claimed) {
                cBg.setColor(dark ? Color.argb(30, 16, 185, 129) : Color.parseColor("#ECFDF5"));
                cBg.setStroke(dp(activity, 1), dark ? Color.argb(72, 52, 211, 153) : Color.parseColor("#A7F3D0"));
            } else {
                cBg.setColor(Color.parseColor(dark ? "#162035" : "#F8FAFC"));
                cBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#26334D" : "#E2E8F0"));
            }
            card.setBackground(cBg);

            LinearLayout col = new LinearLayout(activity);
            col.setOrientation(LinearLayout.VERTICAL);

            TextView qt = new TextView(activity);
            qt.setText(q.icon + " " + q.title);
            qt.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
            qt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            qt.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(qt);

            TextView qp = new TextView(activity);
            qp.setText("進度 " + q.progress + " / " + q.target + "  ·  獎勵 +" + q.expReward + " EXP ＋ ⚡15 幣 ＋ 🔋充能");
            qp.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            qp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            col.addView(qp);

            // Progress bar
            LinearLayout track = new LinearLayout(activity);
            track.setOrientation(LinearLayout.HORIZONTAL);
            GradientDrawable trBg = new GradientDrawable();
            trBg.setColor(Color.parseColor(dark ? "#1E293B" : "#E2E8F0"));
            trBg.setCornerRadius(dp(activity, 99));
            track.setBackground(trBg);
            float frac = Math.min(1f, q.progress / (float) q.target);
            View fill = new View(activity);
            GradientDrawable fBg = new GradientDrawable();
            fBg.setColor(Color.parseColor(q.isCompleted() ? "#10B981" : "#3B82F6"));
            fBg.setCornerRadius(dp(activity, 99));
            fill.setBackground(fBg);
            track.addView(fill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, Math.max(0.03f, frac)));
            if (frac < 1f) {
                track.addView(new View(activity), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f - frac));
            }
            LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 6));
            trLp.topMargin = dp(activity, 6);
            trLp.rightMargin = dp(activity, 10);
            col.addView(track, trLp);

            card.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (q.isClaimable()) {
                Button claimBtn = createPrimaryPillButton(activity, "⚡ 領取", "#D97706", "#F59E0B");
                claimBtn.setPadding(dp(activity, 14), dp(activity, 8), dp(activity, 14), dp(activity, 8));
                claimBtn.setOnClickListener(v -> {
                    if (GamificationManager.claimQuestReward(activity, q.slotIndex)) {
                        Toast.makeText(activity, "🎉 領取成功！獲得 +" + q.expReward + " EXP ＋ ⚡15 幣與寵物充能（3 項全完成送盲盒券！）",
                                Toast.LENGTH_SHORT).show();
                        HYJHomeWidgetProvider.requestUpdate(activity);
                        if (onUpdated != null) onUpdated.run();
                        rerender.run();
                    }
                });
                card.addView(claimBtn);
            } else {
                TextView statusTv = new TextView(activity);
                statusTv.setText(q.claimed ? "✅ 已領取" : "進行中");
                statusTv.setTextColor(Color.parseColor(q.claimed
                        ? (dark ? "#6EE7B7" : "#047857")
                        : (dark ? "#94A3B8" : "#64748B")));
                statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                statusTv.setTypeface(Typeface.DEFAULT_BOLD);
                card.addView(statusTv);
            }

            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.bottomMargin = dp(activity, 9);
            parent.addView(card, cLp);
        }

        // All-Clear 3/3 Bonus Row (Sole daily blind-box ticket source: 1 ticket/day!)
        boolean allClaimed = GamificationManager.isAllClearBonusClaimed(activity);
        boolean allClaimable = GamificationManager.isAllClearBonusClaimable(activity);
        LinearLayout bonusCard = new LinearLayout(activity);
        bonusCard.setOrientation(LinearLayout.HORIZONTAL);
        bonusCard.setGravity(Gravity.CENTER_VERTICAL);
        bonusCard.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
        GradientDrawable bcBg = new GradientDrawable();
        bcBg.setCornerRadius(dp(activity, 15));
        bcBg.setColor(dark ? Color.argb(40, 139, 92, 246) : Color.parseColor("#F5F3FF"));
        bcBg.setStroke(dp(activity, 1), Color.parseColor(allClaimable ? "#F59E0B" : (dark ? "#6D28D9" : "#DDD6FE")));
        bonusCard.setBackground(bcBg);

        LinearLayout bCol = new LinearLayout(activity);
        bCol.setOrientation(LinearLayout.VERTICAL);
        TextView bt = new TextView(activity);
        bt.setText("🌟 今日 3 項全制霸大獎（每日 1 抽）");
        bt.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        bt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        bt.setTypeface(Typeface.DEFAULT_BOLD);
        bCol.addView(bt);

        TextView bs = new TextView(activity);
        bs.setText("完成全部 3 項每日小任務，即可獲得 🎟️ 1 張盲盒券 ＋ ⚡40 幣 ＋ +30 EXP！");
        bs.setTextColor(Color.parseColor(dark ? "#C4B5FD" : "#6D28D9"));
        bs.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        bCol.addView(bs);
        bonusCard.addView(bCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (allClaimable) {
            Button bBtn = createPrimaryPillButton(activity, "🌟 領大獎", "#7C3AED", "#EC4899");
            bBtn.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
            bBtn.setOnClickListener(v -> {
                if (GamificationManager.claimAllClearBonus(activity)) {
                    Toast.makeText(activity, "🌟 全任務制霸！獲得 +30 EXP ＋ ⚡40 幣 ＋ 🎟️ 1 抽！", Toast.LENGTH_SHORT).show();
                    HYJHomeWidgetProvider.requestUpdate(activity);
                    if (onUpdated != null) onUpdated.run();
                    rerender.run();
                }
            });
            bonusCard.addView(bBtn);
        } else {
            TextView st = new TextView(activity);
            st.setText(allClaimed ? "✅ 已領取" : "未完成");
            st.setTextColor(Color.parseColor(allClaimed
                    ? (dark ? "#6EE7B7" : "#047857")
                    : (dark ? "#94A3B8" : "#64748B")));
            st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            st.setTypeface(Typeface.DEFAULT_BOLD);
            bonusCard.addView(st);
        }
        parent.addView(bonusCard);
    }

    private static void renderBadgesContent(Activity activity, LinearLayout parent, boolean dark,
                                            Dialog sheet, Runnable onUpdated, Runnable rerender) {
        Set<String> unlocked = GamificationManager.getUnlockedBadgeIds(activity);
        String equippedId = GamificationManager.getEquippedTitleBadgeId(activity);
        String equippedLabel = GamificationManager.getEquippedTitleLabel(activity);

        // Top Summary + Share Battle Card Banner
        LinearLayout topCard = new LinearLayout(activity);
        topCard.setOrientation(LinearLayout.VERTICAL);
        topCard.setPadding(dp(activity, 14), dp(activity, 14), dp(activity, 14), dp(activity, 14));
        GradientDrawable tcBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#0F172A"), Color.parseColor("#1E3A8A")}
        );
        tcBg.setCornerRadius(dp(activity, 16));
        tcBg.setStroke(dp(activity, 1), Color.argb(95, 96, 165, 250));
        topCard.setBackground(tcBg);

        TextView sumTv = new TextView(activity);
        sumTv.setText("🏆 已解鎖 " + unlocked.size() + " / " + GamificationManager.BADGES.length + " 枚成就徽章");
        sumTv.setTextColor(Color.WHITE);
        sumTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        sumTv.setTypeface(Typeface.DEFAULT_BOLD);
        topCard.addView(sumTv);

        TextView titleInfo = new TextView(activity);
        titleInfo.setText(equippedLabel.isEmpty()
                ? "點擊下方已解鎖的徽章即可配戴專屬稱號（同步顯示在寵物頁、桌面小工具與戰績圖卡）！"
                : ("👑 目前配戴稱號：「" + equippedLabel + "」· 同步顯示於桌面小工具與戰績圖卡"));
        titleInfo.setTextColor(Color.parseColor("#BFDBFE"));
        titleInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams tiLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tiLp.topMargin = dp(activity, 4);
        tiLp.bottomMargin = dp(activity, 10);
        topCard.addView(titleInfo, tiLp);

        Button cardBtn = createPrimaryPillButton(activity, "🖼️ 一鍵生成並分享我的刷題戰績圖卡", "#2563EB", "#4F46E5");
        cardBtn.setOnClickListener(v -> {
            sheet.dismiss();
            StudyCardGenerator.showShareCardSheet(activity, dark);
        });
        topCard.addView(cardBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tcLp.bottomMargin = dp(activity, 12);
        parent.addView(topCard, tcLp);

        // 14 Achievement Cards
        for (GamificationManager.BadgeDef b : GamificationManager.BADGES) {
            boolean isUnlocked = unlocked.contains(b.id);
            boolean isEquipped = isUnlocked && b.id.equals(equippedId);

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(activity, 12), dp(activity, 11), dp(activity, 12), dp(activity, 11));
            GradientDrawable rBg = new GradientDrawable();
            rBg.setCornerRadius(dp(activity, 14));
            if (isEquipped) {
                rBg.setColor(dark ? Color.argb(54, 245, 158, 11) : Color.parseColor("#FFFBEB"));
                rBg.setStroke(dp(activity, 1), Color.parseColor("#F59E0B"));
            } else if (isUnlocked) {
                rBg.setColor(dark ? Color.argb(34, 59, 130, 246) : Color.parseColor("#EFF6FF"));
                rBg.setStroke(dp(activity, 1), dark ? Color.argb(72, 96, 165, 250) : Color.parseColor("#BFDBFE"));
            } else {
                rBg.setColor(Color.parseColor(dark ? "#162035" : "#F8FAFC"));
                rBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#26334D" : "#E2E8F0"));
            }
            row.setBackground(rBg);

            TextView ic = new TextView(activity);
            ic.setText(isUnlocked ? b.icon : "🔒");
            ic.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
            LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(
                    dp(activity, 36), ViewGroup.LayoutParams.WRAP_CONTENT);
            icLp.rightMargin = dp(activity, 8);
            row.addView(ic, icLp);

            LinearLayout col = new LinearLayout(activity);
            col.setOrientation(LinearLayout.VERTICAL);

            TextView nm = new TextView(activity);
            nm.setText(b.name + "  ·  稱號「" + b.titleReward + "」");
            nm.setTextColor(Color.parseColor(dark ? (isUnlocked ? "#F8FAFC" : "#94A3B8") : (isUnlocked ? "#0F172A" : "#64748B")));
            nm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.2f);
            nm.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(nm);

            TextView cond = new TextView(activity);
            cond.setText(b.condition);
            cond.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            cond.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            col.addView(cond);

            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView actionTv = new TextView(activity);
            if (isEquipped) {
                actionTv.setText("👑 配戴中");
                actionTv.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
            } else if (isUnlocked) {
                actionTv.setText("配戴稱號");
                actionTv.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
            } else {
                actionTv.setText("未解鎖");
                actionTv.setTextColor(Color.parseColor(dark ? "#64748B" : "#94A3B8"));
            }
            actionTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            actionTv.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(actionTv);

            if (isUnlocked) {
                row.setOnClickListener(v -> {
                    GamificationManager.setEquippedTitleBadge(activity, isEquipped ? "" : b.id);
                    HYJHomeWidgetProvider.requestUpdate(activity);
                    if (onUpdated != null) onUpdated.run();
                    Toast.makeText(activity, isEquipped
                            ? "已卸下稱號"
                            : ("👑 已配戴稱號「" + b.icon + " " + b.titleReward + "」！"), Toast.LENGTH_SHORT).show();
                    rerender.run();
                });
            }

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(activity, 7);
            parent.addView(row, rowLp);
        }
    }

    private static void styleSegmentTab(Context ctx, TextView tv, boolean active, boolean dark) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 999));
        if (active) {
            bg.setColors(new int[]{Color.parseColor("#2563EB"), Color.parseColor("#4F46E5")});
            bg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            tv.setTextColor(Color.WHITE);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            bg.setColor(Color.TRANSPARENT);
            tv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
            tv.setTypeface(Typeface.DEFAULT);
        }
        tv.setBackground(bg);
    }

    private static Button createPrimaryPillButton(Context ctx, String text, String c1, String c2) {
        Button btn = new Button(ctx);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setStateListAnimator(null);
        btn.setPadding(dp(ctx, 18), dp(ctx, 11), dp(ctx, 18), dp(ctx, 11));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor(c1), Color.parseColor(c2)}
        );
        bg.setCornerRadius(dp(ctx, 999));
        btn.setBackground(bg);
        return btn;
    }

    // ==================== #8 Quantum Shard Forge Dialog ====================

    public static void showShardForgeDialog(final Activity activity, final boolean dark, final Runnable onForged) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final Dialog dlg = new Dialog(activity);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 18), dp(activity, 18), dp(activity, 18), dp(activity, 16));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(activity, 20));
        bg.setColor(Color.parseColor(dark ? "#0F172A" : "#FFFFFF"));
        bg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#334155" : "#CBD5E1"));
        card.setBackground(bg);

        TextView title = new TextView(activity);
        title.setText("♻️ 量子碎片熔爐");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        card.addView(title);

        final TextView sub = new TextView(activity);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        sub.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(activity, 4);
        subLp.bottomMargin = dp(activity, 10);
        card.addView(sub, subLp);

        ScrollView sc = new ScrollView(activity);
        final LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        sc.addView(list);
        int maxListH = Math.min(dp(activity, 340),
                Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.50f));
        card.addView(sc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, maxListH));

        final Runnable[] rebuildRef = new Runnable[1];
        rebuildRef[0] = () -> {
            int shards = PetPowerupManager.getQuantumShards(activity);
            sub.setText("目前持有：" + shards + " 片量子碎片（每抽到 1 次重複造型獲得 +1 片）\n鍛造門檻：SR 10 片 ・ SSR 12 片 ・ 2027 限定 15 片");
            list.removeAllViews();
            Set<String> ownedIds = GamificationManager.getUnlockedLootIds(activity);
            int availCount = 0;
            for (final GamificationManager.LootItem item : GamificationManager.getActiveGachaPool()) {
                if (ownedIds.contains(item.id)) continue;
                availCount++;
                final int cost = PetPowerupManager.shardCostForLoot(item);
                boolean canAfford = shards >= cost;

                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(activity, 11), dp(activity, 9), dp(activity, 11), dp(activity, 9));
                GradientDrawable rBg = new GradientDrawable();
                rBg.setCornerRadius(dp(activity, 13));
                rBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
                rBg.setStroke(dp(activity, 1), Color.parseColor(canAfford ? "#10B981" : (dark ? "#334155" : "#E2E8F0")));
                row.setBackground(rBg);

                TextView ic = new TextView(activity);
                ic.setText(item.icon);
                ic.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f);
                LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(
                        dp(activity, 32), ViewGroup.LayoutParams.WRAP_CONTENT);
                icLp.rightMargin = dp(activity, 8);
                row.addView(ic, icLp);

                LinearLayout info = new LinearLayout(activity);
                info.setOrientation(LinearLayout.VERTICAL);
                TextView nm = new TextView(activity);
                nm.setText(item.name + " [" + item.rarityLabel() + "]");
                nm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.8f);
                nm.setTypeface(Typeface.DEFAULT_BOLD);
                nm.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
                info.addView(nm);

                TextView ds = new TextView(activity);
                ds.setText(item.slotLabel() + "・需 " + cost + " 片碎片");
                ds.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
                ds.setTextColor(Color.parseColor(canAfford ? "#10B981" : (dark ? "#94A3B8" : "#64748B")));
                info.addView(ds);
                row.addView(info, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                Button forgeBtn = createPrimaryPillButton(activity, "♻️ " + cost + "片",
                        canAfford ? "#059669" : "#475569", canAfford ? "#0D9488" : "#64748B");
                forgeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                forgeBtn.setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 10), dp(activity, 6));
                forgeBtn.setAlpha(canAfford ? 1f : 0.62f);
                forgeBtn.setOnClickListener(v -> {
                    FunArcadeManager.LegacyPurchaseResult res = PetPowerupManager.forgeLootWithShards(activity, item.id);
                    Toast.makeText(activity, res.message, Toast.LENGTH_SHORT).show();
                    if (res.success) {
                        SoundFxManager.playGachaOpen(activity, 2);
                        rebuildRef[0].run();
                        if (onForged != null) onForged.run();
                    }
                });
                row.addView(forgeBtn);

                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = dp(activity, 8);
                list.addView(row, rLp);
            }
            if (availCount == 0) {
                TextView empty = new TextView(activity);
                empty.setText("🎉 太強了！當期所有盲盒造型都已集滿，碎片將持續保留供未來新限定使用！");
                empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                empty.setTextColor(Color.parseColor(dark ? "#6EE7B7" : "#047857"));
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(dp(activity, 10), dp(activity, 30), dp(activity, 10), dp(activity, 30));
                list.addView(empty);
            }
        };
        rebuildRef[0].run();

        Button closeBtn = createPrimaryPillButton(activity, "關閉熔爐", "#334155", "#475569");
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = dp(activity, 10);
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        card.addView(closeBtn, cLp);

        dlg.setContentView(card);
        if (dlg.getWindow() != null) {
            int w = (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.92f);
            dlg.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, dlg);
        dlg.show();
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}
