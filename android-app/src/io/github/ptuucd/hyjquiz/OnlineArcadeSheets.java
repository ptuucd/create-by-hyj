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
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Native bottom-sheet & dialog UIs for GAS v9 online features:
 * - #28 Global EE Pet Power & Boss Kill Rankings
 * - #29 Shared Global World Boss Co-op (App attacks + strictly App-only reward claim)
 * - #30 Time-Limited Gift / Redeem Codes
 */
public final class OnlineArcadeSheets {

    private static final Random RNG = new Random();

    private OnlineArcadeSheets() {
    }

    // ==================== #28 Global Rankings Sheet ====================

    public static void showRankingsSheet(final Activity activity, final boolean dark) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final Dialog sheet = makeBottomSheet(activity, dark);
        LinearLayout root = makeRoot(activity, dark);
        root.addView(makeHandle(activity, dark));
        root.addView(makeHeader(activity, dark, "🏟️ 全站 EE 電寶戰力榜＆討伐榜",
                "僅公開暱稱、電寶等級／經驗與討伐數（保護個資不顯示信箱）"));

        final int[] tab = {0};
        final OnlineArcadeManager.RankingsResult[] cache = {null};

        LinearLayout tabBar = new LinearLayout(activity);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        GradientDrawable tbBg = new GradientDrawable();
        tbBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
        tbBg.setCornerRadius(dp(activity, 14));
        tabBar.setBackground(tbBg);

        final Button tPower = makeTabBtn(activity, "🏆 戰力榜 (Lv/EXP)");
        final Button tKill = makeTabBtn(activity, "⚔️ 討伐榜 (擊殺數)");
        tabBar.addView(tPower, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabBar.addView(tKill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.leftMargin = dp(activity, 20);
        tbLp.rightMargin = dp(activity, 20);
        tbLp.bottomMargin = dp(activity, 8);
        root.addView(tabBar, tbLp);

        ScrollView sc = new ScrollView(activity);
        final LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 22));
        sc.addView(list);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final Runnable render = () -> {
            GradientDrawable onBg = new GradientDrawable();
            onBg.setColor(Color.parseColor(tab[0] == 0 ? "#D97706" : "#DC2626"));
            onBg.setCornerRadius(dp(activity, 11));
            GradientDrawable offBg = new GradientDrawable();
            offBg.setColor(Color.TRANSPARENT);
            tPower.setBackground(tab[0] == 0 ? onBg : offBg);
            tPower.setTextColor(tab[0] == 0 ? Color.WHITE : Color.parseColor(dark ? "#94A3B8" : "#475569"));
            tKill.setBackground(tab[0] == 1 ? onBg : offBg);
            tKill.setTextColor(tab[0] == 1 ? Color.WHITE : Color.parseColor(dark ? "#94A3B8" : "#475569"));

            list.removeAllViews();
            OnlineArcadeManager.RankingsResult res = cache[0];
            if (res == null) {
                list.addView(makeHintText(activity, dark, "⏳ 正在讀取全站排行榜…"));
                return;
            }
            if (!res.ok) {
                list.addView(makeHintText(activity, dark, "⚠️ " + res.message));
                return;
            }
            List<OnlineArcadeManager.RankingEntry> entries = tab[0] == 0 ? res.powerTop : res.bossKillTop;
            if (entries.isEmpty()) {
                list.addView(makeHintText(activity, dark, "目前還沒有同步上榜的玩家，登入同步即可搶下第 1 名！"));
                return;
            }
            for (OnlineArcadeManager.RankingEntry e : entries) {
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
                GradientDrawable rBg = new GradientDrawable();
                rBg.setCornerRadius(dp(activity, 13));
                rBg.setColor(Color.parseColor(e.rank <= 3
                        ? (dark ? "#2E240E" : "#FFFBEB")
                        : (dark ? "#1E293B" : "#F8FAFC")));
                rBg.setStroke(dp(activity, 1), Color.parseColor(
                        e.rank == 1 ? "#F59E0B" : (dark ? "#334155" : "#E2E8F0")));
                row.setBackground(rBg);

                TextView rk = new TextView(activity);
                String medal = e.rank == 1 ? "🥇" : (e.rank == 2 ? "🥈" : (e.rank == 3 ? "🥉" : ("#" + e.rank)));
                rk.setText(medal);
                rk.setTextSize(TypedValue.COMPLEX_UNIT_SP, e.rank <= 3 ? 19f : 13.5f);
                rk.setTypeface(Typeface.DEFAULT_BOLD);
                rk.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
                rk.setWidth(dp(activity, 40));
                rk.setGravity(Gravity.CENTER);
                row.addView(rk);

                LinearLayout col = new LinearLayout(activity);
                col.setOrientation(LinearLayout.VERTICAL);
                TextView nm = new TextView(activity);
                nm.setText(e.nickname + "  ·  " + e.petName);
                nm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                nm.setTypeface(Typeface.DEFAULT_BOLD);
                nm.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
                col.addView(nm);

                TextView sub = new TextView(activity);
                sub.setText("Lv." + e.petLevel + "  ·  " + String.format(Locale.US, "%,d", e.petExp)
                        + " EXP  ·  討伐 " + e.bossTotalKills + " 次");
                sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
                sub.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
                col.addView(sub);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView score = new TextView(activity);
                score.setText(tab[0] == 0 ? ("Lv." + e.petLevel) : (e.bossTotalKills + " 殺"));
                score.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                score.setTypeface(Typeface.DEFAULT_BOLD);
                score.setTextColor(Color.parseColor(tab[0] == 0 ? "#F59E0B" : "#EF4444"));
                row.addView(score);

                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = dp(activity, 7);
                list.addView(row, rLp);
            }
        };

        tPower.setOnClickListener(v -> { tab[0] = 0; render.run(); });
        tKill.setOnClickListener(v -> { tab[0] = 1; render.run(); });
        render.run();

        OnlineArcadeManager.fetchRankingsAsync(activity, res -> {
            if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
            cache[0] = res;
            render.run();
        });

        presentSheet(activity, sheet, root, 0.86f);
    }

    // ==================== #29 Shared Global World Boss Sheet ====================

    public static void showWorldBossSheet(final Activity activity, final boolean dark, final Runnable onUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final Dialog sheet = makeBottomSheet(activity, dark);
        LinearLayout root = makeRoot(activity, dark);
        root.addView(makeHandle(activity, dark));
        root.addView(makeHeader(activity, dark, "🐉 全服段考世界王共鬥",
                "全服共用 100 萬血條！限定外觀「世界王霸主聖輪」僅限 App 內領取"));

        ScrollView sc = new ScrollView(activity);
        final LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 22));
        sc.addView(body);
        root.addView(sc, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Hero Card
        LinearLayout hero = new LinearLayout(activity);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(dp(activity, 16), dp(activity, 16), dp(activity, 16), dp(activity, 16));
        GradientDrawable hBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#111116"), Color.parseColor("#3B0A18")});
        hBg.setCornerRadius(dp(activity, 18));
        hBg.setStroke(dp(activity, 1), Color.parseColor("#F59E0B"));
        hero.setBackground(hBg);

        final TextView titleTv = new TextView(activity);
        titleTv.setText("🐉 連線中…");
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(Color.parseColor("#FDE68A"));
        hero.addView(titleTv);

        final TextView subTv = new TextView(activity);
        subTv.setTextColor(Color.parseColor("#CBD5E1"));
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        hero.addView(subTv);

        LinearLayout hpTrack = new LinearLayout(activity);
        hpTrack.setOrientation(LinearLayout.HORIZONTAL);
        hpTrack.setWeightSum(1f);
        GradientDrawable trk = new GradientDrawable();
        trk.setColor(Color.parseColor("#33FFFFFF"));
        trk.setCornerRadius(dp(activity, 99));
        hpTrack.setBackground(trk);
        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 15));
        htLp.topMargin = dp(activity, 12);
        final View hpFill = new View(activity);
        GradientDrawable fBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.parseColor("#DC2626"), Color.parseColor("#F59E0B")});
        fBg.setCornerRadius(dp(activity, 99));
        hpFill.setBackground(fBg);
        final View hpRest = new View(activity);
        hpTrack.addView(hpFill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        hpTrack.addView(hpRest, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f));
        hero.addView(hpTrack, htLp);

        final TextView hpTv = new TextView(activity);
        hpTv.setTextColor(Color.parseColor("#FEF08A"));
        hpTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        hpTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams hpLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hpLp.topMargin = dp(activity, 6);
        hero.addView(hpTv, hpLp);

        final TextView myStatTv = new TextView(activity);
        myStatTv.setTextColor(Color.parseColor("#E2E8F0"));
        myStatTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        myStatTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams msLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        msLp.topMargin = dp(activity, 6);
        hero.addView(myStatTv, msLp);
        body.addView(hero);

        final TextView msgTv = new TextView(activity);
        msgTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        msgTv.setTypeface(Typeface.DEFAULT_BOLD);
        msgTv.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        GradientDrawable mBg = new GradientDrawable();
        mBg.setCornerRadius(dp(activity, 12));
        mBg.setColor(Color.parseColor(dark ? "#1E293B" : "#FEF3C7"));
        msgTv.setBackground(mBg);
        msgTv.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#92400E"));
        msgTv.setVisibility(View.GONE);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = dp(activity, 10);
        body.addView(msgTv, msgLp);

        final Button atkBtn = makeFullButton(activity, "⚔️ 轟擊全服世界王", "#DC2626");
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
        aLp.topMargin = dp(activity, 10);
        body.addView(atkBtn, aLp);

        final Button claimBtn = makeFullButton(activity, "🎁 領取帳號綁定獎勵（App 專屬）", "#059669");
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
        clLp.topMargin = dp(activity, 8);
        body.addView(claimBtn, clLp);

        final LinearLayout contribBox = new LinearLayout(activity);
        contribBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = dp(activity, 14);
        body.addView(contribBox, cbLp);

        final TextView rewardNote = new TextView(activity);
        rewardNote.setText("ℹ️ 獨家獎勵：「🐉 世界王霸主聖輪」背飾（無法抽取／購買）＋ 稱號「全服屠龍者」＋ 120~300 電能幣＆盲盒券＆量子碎片。\n網頁版也可以幫忙打世界王，但獎勵會綁定帳號，必須回到 Android App 領取！");
        rewardNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        rewardNote.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        LinearLayout.LayoutParams rnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rnLp.topMargin = dp(activity, 10);
        body.addView(rewardNote, rnLp);

        final Runnable[] renderRef = new Runnable[1];
        final OnlineArcadeManager.WorldBossResult[] lastRes = {null};
        renderRef[0] = () -> {
            OnlineArcadeManager.WorldBossResult res = lastRes[0];
            if (res == null) return;
            if (!res.ok && res.message != null && !res.message.isEmpty()) {
                msgTv.setText("⚠️ " + res.message);
                msgTv.setVisibility(View.VISIBLE);
            }
            titleTv.setText("🐉 Lv." + res.tier + " " + res.name);
            subTv.setText("全服已討伐 " + res.defeatedCount + " 次 · 累計攻擊 " + res.totalHits + " 擊");
            float pct = Math.max(0.01f, Math.min(1f, res.currentHp / (float) Math.max(1, res.maxHp)));
            ((LinearLayout.LayoutParams) hpFill.getLayoutParams()).weight = pct;
            ((LinearLayout.LayoutParams) hpRest.getLayoutParams()).weight = Math.max(0f, 1f - pct);
            hpTrack.requestLayout();
            hpTv.setText(String.format(Locale.US, "HP %,d / %,d (%.1f%%)", res.currentHp, res.maxHp, pct * 100f));

            boolean loggedIn = OnlineArcadeManager.isLoggedIn(activity);
            myStatTv.setText(loggedIn
                    ? String.format(Locale.US, "我的累計傷害 %,d · 今日 App 攻擊 %d / %d 次",
                    res.myDamage, res.myAppHitsToday, res.appDailyLimit)
                    : "尚未登入帳號（請先回首頁登入以綁定獎勵）");

            boolean canAtk = loggedIn && res.myAppHitsToday < res.appDailyLimit;
            atkBtn.setEnabled(canAtk);
            atkBtn.setAlpha(canAtk ? 1f : 0.55f);
            atkBtn.setText(loggedIn
                    ? (res.myAppHitsToday >= res.appDailyLimit
                    ? "✅ 今日 App 攻擊已滿 (" + res.myAppHitsToday + "/" + res.appDailyLimit + ")"
                    : "⚔️ 轟擊世界王 (-30~60 HP · " + res.myAppHitsToday + "/" + res.appDailyLimit + ")")
                    : "🔒 請先回首頁登入帳號");

            claimBtn.setEnabled(res.hasPendingReward);
            claimBtn.setAlpha(res.hasPendingReward ? 1f : 0.48f);
            claimBtn.setText(res.hasPendingReward && res.pendingReward != null
                    ? ("🎁 立即領取綁定獎勵（" + res.pendingReward.describeShort() + "）")
                    : "🎁 目前無待領取獎勵（參與攻擊即可解鎖）");

            contribBox.removeAllViews();
            TextView ct = new TextView(activity);
            ct.setText("🏆 傷害貢獻榜 Top 10");
            ct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            ct.setTypeface(Typeface.DEFAULT_BOLD);
            ct.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
            contribBox.addView(ct);
            if (res.topContributors.isEmpty()) {
                contribBox.addView(makeHintText(activity, dark, "尚未有人造成傷害，搶先開第一炮！"));
            } else {
                for (OnlineArcadeManager.WorldBossContrib c : res.topContributors) {
                    TextView row = new TextView(activity);
                    row.setText(String.format(Locale.US, "#%d  %s   —   %,d 傷害", c.rank, c.nickname, c.totalDamage));
                    row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
                    row.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#334155"));
                    row.setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4));
                    contribBox.addView(row);
                }
            }
        };

        final Runnable reload = () -> OnlineArcadeManager.fetchWorldBossStateAsync(activity, res -> {
            if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
            lastRes[0] = res;
            renderRef[0].run();
        });

        atkBtn.setOnClickListener(v -> {
            atkBtn.setEnabled(false);
            int dmg = 30 + RNG.nextInt(31);
            OnlineArcadeManager.attackWorldBossAsync(activity, dmg, res -> {
                if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
                lastRes[0] = res;
                if (res.message != null && !res.message.isEmpty()) {
                    msgTv.setText(res.message);
                    msgTv.setVisibility(View.VISIBLE);
                }
                if (res.ok) SoundFxManager.playQuizCorrect(activity, 10);
                renderRef[0].run();
            });
        });

        claimBtn.setOnClickListener(v -> {
            claimBtn.setEnabled(false);
            OnlineArcadeManager.claimWorldBossRewardAsync(activity, res -> {
                if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
                msgTv.setText(res.message);
                msgTv.setVisibility(View.VISIBLE);
                if (res.ok) {
                    SoundFxManager.playLevelUp(activity);
                    if (onUpdated != null) onUpdated.run();
                }
                reload.run();
            });
        });

        reload.run();
        presentSheet(activity, sheet, root, 0.90f);
    }

    // ==================== #30 Redeem / Gift Code Dialog ====================

    public static void showRedeemCodeSheet(final Activity activity, final boolean dark, final Runnable onUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final Dialog dlg = new Dialog(activity);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 20), dp(activity, 20), dp(activity, 20), dp(activity, 18));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(activity, 20));
        bg.setColor(Color.parseColor(dark ? "#0F172A" : "#FFFFFF"));
        bg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#334155" : "#CBD5E1"));
        card.setBackground(bg);

        TextView title = new TextView(activity);
        title.setText("🎁 限時禮包序號兌換");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        card.addView(title);

        TextView sub = new TextView(activity);
        sub.setText("輸入活動禮包碼（需先登入帳號，每組序號每帳號限領一次）");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        sub.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(activity, 4);
        sLp.bottomMargin = dp(activity, 12);
        card.addView(sub, sLp);

        final EditText input = new EditText(activity);
        input.setHint("例如：HYJ2027");
        input.setSingleLine(true);
        input.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        input.setHintTextColor(Color.parseColor("#94A3B8"));
        input.setPadding(dp(activity, 14), dp(activity, 11), dp(activity, 14), dp(activity, 11));
        GradientDrawable iBg = new GradientDrawable();
        iBg.setCornerRadius(dp(activity, 12));
        iBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
        iBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#475569" : "#CBD5E1"));
        input.setBackground(iBg);
        card.addView(input);

        final TextView statusTv = new TextView(activity);
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        statusTv.setPadding(0, dp(activity, 8), 0, dp(activity, 8));
        statusTv.setVisibility(View.GONE);
        card.addView(statusTv);

        LinearLayout btnRow = new LinearLayout(activity);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brLp.topMargin = dp(activity, 10);

        Button cancelBtn = makeFullButton(activity, "關閉", "#475569");
        cancelBtn.setOnClickListener(v -> dlg.dismiss());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, dp(activity, 44), 1f);
        cLp.rightMargin = dp(activity, 8);
        btnRow.addView(cancelBtn, cLp);

        final Button redeemBtn = makeFullButton(activity, "🎁 立即兌換", "#D97706");
        redeemBtn.setOnClickListener(v -> {
            String code = input.getText().toString().trim();
            if (code.isEmpty()) {
                Toast.makeText(activity, "請先輸入禮包序號！", Toast.LENGTH_SHORT).show();
                return;
            }
            redeemBtn.setEnabled(false);
            statusTv.setText("⏳ 驗證序號中…");
            statusTv.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
            statusTv.setVisibility(View.VISIBLE);
            OnlineArcadeManager.redeemCodeAsync(activity, code, res -> {
                redeemBtn.setEnabled(true);
                if (activity.isFinishing() || activity.isDestroyed()) return;
                statusTv.setText(res.message);
                statusTv.setTextColor(Color.parseColor(res.ok ? "#10B981" : "#EF4444"));
                if (res.ok) {
                    input.setText("");
                    SoundFxManager.playLevelUp(activity);
                    if (onUpdated != null) onUpdated.run();
                }
            });
        });
        btnRow.addView(redeemBtn, new LinearLayout.LayoutParams(0, dp(activity, 44), 1f));
        card.addView(btnRow, brLp);

        dlg.setContentView(card);
        if (dlg.getWindow() != null) {
            int w = (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.90f);
            dlg.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
    }

    // ==================== Shared UI Helpers ====================

    private static Dialog makeBottomSheet(Activity activity, boolean dark) {
        Dialog d = new Dialog(activity);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        return d;
    }

    private static LinearLayout makeRoot(Activity activity, boolean dark) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rBg = new GradientDrawable();
        rBg.setColor(Color.parseColor(dark ? "#0F172A" : "#FFFFFF"));
        float rad = dp(activity, 24);
        rBg.setCornerRadii(new float[]{rad, rad, rad, rad, 0, 0, 0, 0});
        root.setBackground(rBg);
        return root;
    }

    private static View makeHandle(Activity activity, boolean dark) {
        View v = new View(activity);
        GradientDrawable h = new GradientDrawable();
        h.setColor(Color.parseColor(dark ? "#334155" : "#CBD5E1"));
        h.setCornerRadius(dp(activity, 99));
        v.setBackground(h);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(activity, 42), dp(activity, 4));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(activity, 10);
        lp.bottomMargin = dp(activity, 8);
        v.setLayoutParams(lp);
        return v;
    }

    private static LinearLayout makeHeader(Activity activity, boolean dark, String title, String sub) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(activity, 20), dp(activity, 2), dp(activity, 20), dp(activity, 8));
        TextView t = new TextView(activity);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18.5f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        box.addView(t);
        TextView s = new TextView(activity);
        s.setText(sub);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        s.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        box.addView(s);
        return box;
    }

    private static Button makeTabBtn(Context ctx, String text) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinHeight(dp(ctx, 36));
        b.setMinimumHeight(dp(ctx, 36));
        b.setStateListAnimator(null);
        b.setPadding(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6));
        return b;
    }

    private static Button makeFullButton(Context ctx, String text, String hex) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.2f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(hex));
        bg.setCornerRadius(dp(ctx, 999));
        b.setBackground(bg);
        return b;
    }

    private static TextView makeHintText(Context ctx, boolean dark, String msg) {
        TextView tv = new TextView(ctx);
        tv.setText(msg);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, 10), dp(ctx, 20), dp(ctx, 10), dp(ctx, 20));
        return tv;
    }

    private static void presentSheet(Activity activity, Dialog sheet, LinearLayout root, float heightFrac) {
        sheet.setContentView(root);
        Window w = sheet.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            int maxH = (int) (activity.getResources().getDisplayMetrics().heightPixels * heightFrac);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, maxH);
        }
        sheet.show();
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}
