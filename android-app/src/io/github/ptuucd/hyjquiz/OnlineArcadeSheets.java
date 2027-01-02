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
                "作答自動扣血・分開統計網頁／App 傷害・討伐獎勵限前 5 名領取"));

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

        // Source Damage Split Pills (Web vs App)
        LinearLayout splitRow = new LinearLayout(activity);
        splitRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = dp(activity, 10);

        final TextView totalWebTv = new TextView(activity);
        totalWebTv.setText("🌐 網頁 0 HP");
        totalWebTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.4f);
        totalWebTv.setTypeface(Typeface.DEFAULT_BOLD);
        totalWebTv.setTextColor(Color.parseColor("#E2E8F0"));
        totalWebTv.setGravity(Gravity.CENTER);
        totalWebTv.setPadding(dp(activity, 8), dp(activity, 6), dp(activity, 8), dp(activity, 6));
        GradientDrawable swBg = new GradientDrawable();
        swBg.setCornerRadius(dp(activity, 10));
        swBg.setColor(Color.parseColor("#24FFFFFF"));
        totalWebTv.setBackground(swBg);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        swLp.rightMargin = dp(activity, 6);
        splitRow.addView(totalWebTv, swLp);

        final TextView totalAppTv = new TextView(activity);
        totalAppTv.setText("📱 App 0 HP");
        totalAppTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.4f);
        totalAppTv.setTypeface(Typeface.DEFAULT_BOLD);
        totalAppTv.setTextColor(Color.parseColor("#FDE68A"));
        totalAppTv.setGravity(Gravity.CENTER);
        totalAppTv.setPadding(dp(activity, 8), dp(activity, 6), dp(activity, 8), dp(activity, 6));
        GradientDrawable saBg = new GradientDrawable();
        saBg.setCornerRadius(dp(activity, 10));
        saBg.setColor(Color.parseColor("#33F59E0B"));
        totalAppTv.setBackground(saBg);
        splitRow.addView(totalAppTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(splitRow, srLp);

        final TextView myStatTv = new TextView(activity);
        myStatTv.setTextColor(Color.parseColor("#E2E8F0"));
        myStatTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.6f);
        myStatTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams msLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        msLp.topMargin = dp(activity, 8);
        hero.addView(myStatTv, msLp);
        body.addView(hero);

        // Rank & Top-5 Eligibility Banner
        final TextView rankBannerTv = new TextView(activity);
        rankBannerTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        rankBannerTv.setTypeface(Typeface.DEFAULT_BOLD);
        rankBannerTv.setPadding(dp(activity, 12), dp(activity, 9), dp(activity, 12), dp(activity, 9));
        rankBannerTv.setText("⏳ 讀取你的排名與領獎資格…");
        LinearLayout.LayoutParams rbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rbLp.topMargin = dp(activity, 10);
        body.addView(rankBannerTv, rbLp);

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
        msgLp.topMargin = dp(activity, 8);
        body.addView(msgTv, msgLp);

        final Button claimBtn = makeFullButton(activity, "🎁 領取前 5 名討伐獎勵（App 專屬）", "#059669");
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
        clLp.topMargin = dp(activity, 10);
        body.addView(claimBtn, clLp);

        final Button refreshBtn = makeFullButton(activity, "🔄 刷新血量與貢獻榜", dark ? "#334155" : "#475569");
        LinearLayout.LayoutParams rfLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 40));
        rfLp.topMargin = dp(activity, 8);
        body.addView(refreshBtn, rfLp);

        final LinearLayout contribBox = new LinearLayout(activity);
        contribBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = dp(activity, 14);
        body.addView(contribBox, cbLp);

        final TextView rewardNote = new TextView(activity);
        rewardNote.setText("📖 活動規則（作答自動扣血・無須手動點擊）\n"
                + "• 答題即自動扣血：每答 1 題自動對世界王造成傷害，並分開統計網頁與 App 傷害來源。\n"
                + "• 傷害加成：網頁版每題固定 50 HP；App 版依 EE 電寶等級加成（50 + (等級-1) × 10，Lv.15 每題 190 HP）。\n"
                + "• 全服血條：Lv.1 為 100,000 HP，每討伐 1 次升階 +20,000 HP。\n"
                + "• 前 5 名限定獎勵：擊倒世界王時，僅「傷害貢獻榜前 5 名」且參與該階者可獲得獎勵（+300 幣／+2 券／+120 EXP／+4 碎片）、背飾「🐉 世界王霸主聖輪」與稱號「全服屠龍者」，限 Android App 領取！");
        rewardNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.4f);
        rewardNote.setLineSpacing(dp(activity, 2), 1.0f);
        rewardNote.setTextColor(Color.parseColor(dark ? "#94A3B8" : "#64748B"));
        LinearLayout.LayoutParams rnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rnLp.topMargin = dp(activity, 10);
        body.addView(rewardNote, rnLp);

        final Runnable[] renderRef = new Runnable[1];
        final OnlineArcadeManager.WorldBossResult[] lastRes = {null};

        final Runnable reload = () -> OnlineArcadeManager.fetchWorldBossStateAsync(activity, res -> {
            if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
            if (!res.ok && res.message != null && !res.message.isEmpty()) {
                msgTv.setText("⚠️ " + res.message);
                msgTv.setVisibility(View.VISIBLE);
            }
            if (res.hasBossData || lastRes[0] == null) {
                lastRes[0] = res;
            }
            renderRef[0].run();
        });

        // Owner-Only World Boss Control Panel (backend enforces strict email-bound primary owner check!)
        if (EEPetManager.isAdminSession(activity)) {
            LinearLayout ownerBox = new LinearLayout(activity);
            ownerBox.setOrientation(LinearLayout.VERTICAL);
            ownerBox.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 12));
            GradientDrawable obBg = new GradientDrawable();
            obBg.setCornerRadius(dp(activity, 14));
            obBg.setColor(Color.parseColor(dark ? "#172554" : "#EFF6FF"));
            obBg.setStroke(dp(activity, 1), Color.parseColor("#3B82F6"));
            ownerBox.setBackground(obBg);

            TextView obTitle = new TextView(activity);
            obTitle.setText("👑 總管理員世界王操作（需已驗證 Email 主總管帳號）");
            obTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            obTitle.setTypeface(Typeface.DEFAULT_BOLD);
            obTitle.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1E3A8A"));
            ownerBox.addView(obTitle);

            LinearLayout btnRow = new LinearLayout(activity);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            brLp.topMargin = dp(activity, 8);

            final Button resetBtn = makeMiniBtn(activity, "🔄 重置", "#0284C7");
            final Button setHpBtn = makeMiniBtn(activity, "🩸 設定血量", "#D97706");
            final Button killBtn = makeMiniBtn(activity, "💀 直接擊殺", "#DC2626");
            LinearLayout.LayoutParams b1Lp = new LinearLayout.LayoutParams(0, dp(activity, 38), 1f);
            b1Lp.rightMargin = dp(activity, 6);
            LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(0, dp(activity, 38), 1f);
            b2Lp.rightMargin = dp(activity, 6);
            btnRow.addView(resetBtn, b1Lp);
            btnRow.addView(setHpBtn, b2Lp);
            btnRow.addView(killBtn, new LinearLayout.LayoutParams(0, dp(activity, 38), 1f));
            ownerBox.addView(btnRow, brLp);

            final java.util.function.Consumer<OnlineArcadeManager.WorldBossResult> handleOwnerResp = res -> {
                resetBtn.setEnabled(true);
                setHpBtn.setEnabled(true);
                killBtn.setEnabled(true);
                if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
                if (res.hasBossData) lastRes[0] = res;
                msgTv.setText(res.ok ? res.message : ("⚠️ " + res.message));
                msgTv.setVisibility(View.VISIBLE);
                if (res.ok) {
                    SoundFxManager.playLevelUp(activity);
                    if (onUpdated != null) onUpdated.run();
                }
                renderRef[0].run();
            };

            resetBtn.setOnClickListener(v -> new android.app.AlertDialog.Builder(activity,
                    dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setTitle("確認重置世界王？")
                    .setMessage("將把世界王重置回 Lv.1（100,000 / 100,000 HP），並清空本期傷害貢獻榜！")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("確認重置", (d, w) -> {
                        resetBtn.setEnabled(false);
                        setHpBtn.setEnabled(false);
                        killBtn.setEnabled(false);
                        OnlineArcadeManager.ownerWorldBossActionAsync(activity, "reset", null, null, handleOwnerResp::accept);
                    }).show());

            killBtn.setOnClickListener(v -> new android.app.AlertDialog.Builder(activity,
                    dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setTitle("確認直接擊殺世界王？")
                    .setMessage("將立即把目前血量歸零並推進下一階，僅發放討伐獎勵給當階傷害前 5 名。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("直接擊殺", (d, w) -> {
                        resetBtn.setEnabled(false);
                        setHpBtn.setEnabled(false);
                        killBtn.setEnabled(false);
                        OnlineArcadeManager.ownerWorldBossActionAsync(activity, "kill", null, null, handleOwnerResp::accept);
                    }).show());

            setHpBtn.setOnClickListener(v -> {
                LinearLayout form = new LinearLayout(activity);
                form.setOrientation(LinearLayout.VERTICAL);
                form.setPadding(dp(activity, 18), dp(activity, 12), dp(activity, 18), dp(activity, 6));
                int curDefault = lastRes[0] != null ? lastRes[0].currentHp : 100_000;
                int maxDefault = lastRes[0] != null ? lastRes[0].maxHp : 100_000;
                form.addView(makeFieldLabel(activity, dark, "目前血量 (0 ～ 最大血量)"));
                EditText curEt = makeStyledInput(activity, dark, String.valueOf(curDefault), android.text.InputType.TYPE_CLASS_NUMBER);
                curEt.setText(String.valueOf(curDefault));
                form.addView(curEt);
                form.addView(makeFieldLabel(activity, dark, "最大血量 (1,000 ～ 10,000,000)"));
                EditText maxEt = makeStyledInput(activity, dark, String.valueOf(maxDefault), android.text.InputType.TYPE_CLASS_NUMBER);
                maxEt.setText(String.valueOf(maxDefault));
                form.addView(maxEt);
                new android.app.AlertDialog.Builder(activity,
                        dark ? android.R.style.Theme_Material_Dialog_Alert : android.R.style.Theme_Material_Light_Dialog_Alert)
                        .setTitle("🩸 設定世界王血量")
                        .setView(form)
                        .setNegativeButton("取消", null)
                        .setPositiveButton("套用", (d, w) -> {
                            int nextMax;
                            int nextCur;
                            try {
                                nextMax = Integer.parseInt(maxEt.getText().toString().trim());
                                nextCur = Integer.parseInt(curEt.getText().toString().trim());
                            } catch (Throwable ignored) {
                                Toast.makeText(activity, "請輸入有效的整數血量", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            if (nextMax < 1000 || nextMax > 10_000_000 || nextCur < 0 || nextCur > nextMax) {
                                Toast.makeText(activity, "數值超出範圍（最大 1,000~10,000,000，目前 0~最大）", Toast.LENGTH_LONG).show();
                                return;
                            }
                            resetBtn.setEnabled(false);
                            setHpBtn.setEnabled(false);
                            killBtn.setEnabled(false);
                            OnlineArcadeManager.ownerWorldBossActionAsync(activity, "setHp", nextCur, nextMax, handleOwnerResp::accept);
                        }).show();
            });

            LinearLayout.LayoutParams obLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            obLp.topMargin = dp(activity, 12);
            body.addView(ownerBox, obLp);
        }

        renderRef[0] = () -> {
            OnlineArcadeManager.WorldBossResult res = lastRes[0];
            if (res == null) return;
            titleTv.setText("🐉 Lv." + res.tier + " " + res.name);
            subTv.setText(String.format(Locale.US, "全服已討伐 %d 次 · 累計自動命中 %,d 擊", res.defeatedCount, res.totalHits));
            float textPct = Math.max(0f, Math.min(1f, res.currentHp / (float) Math.max(1, res.maxHp)));
            float barPct = Math.max(res.currentHp > 0 ? 0.01f : 0f, textPct);
            ((LinearLayout.LayoutParams) hpFill.getLayoutParams()).weight = barPct;
            ((LinearLayout.LayoutParams) hpRest.getLayoutParams()).weight = Math.max(0f, 1f - barPct);
            hpTrack.requestLayout();
            hpTv.setText(String.format(Locale.US, "HP %,d / %,d (%.1f%%)", res.currentHp, res.maxHp, textPct * 100f));
            totalWebTv.setText(String.format(Locale.US, "🌐 網頁 %,d HP", res.totalWebDamage));
            totalAppTv.setText(String.format(Locale.US, "📱 App %,d HP", res.totalAppDamage));

            boolean loggedIn = OnlineArcadeManager.isLoggedIn(activity) && !res.tokenExpired;
            GradientDrawable rbBg = new GradientDrawable();
            rbBg.setCornerRadius(dp(activity, 12));
            if (!OnlineArcadeManager.isLoggedIn(activity)) {
                myStatTv.setText("尚未登入帳號（登入後作答即自動扣血並累計傷害）");
                rbBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
                rbBg.setStroke(dp(activity, 1), Color.parseColor(dark ? "#475569" : "#CBD5E1"));
                rankBannerTv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#334155"));
                rankBannerTv.setText("👤 請先回首頁登入帳號，參加前 5 名討伐獎勵競爭！");
            } else if (res.tokenExpired) {
                myStatTv.setText("🔑 登入憑證已過期，請回首頁重新登入帳號");
                rbBg.setColor(Color.parseColor(dark ? "#450A0A" : "#FEE2E2"));
                rbBg.setStroke(dp(activity, 1), Color.parseColor("#EF4444"));
                rankBannerTv.setTextColor(Color.parseColor(dark ? "#FCA5A5" : "#991B1B"));
                rankBannerTv.setText("🔑 登入憑證已過期，無法讀取你的名次");
            } else {
                myStatTv.setText(String.format(Locale.US,
                        "我的傷害 %,d HP（🌐 %,d / 📱 %,d） · App Lv.%d 每題 %d HP",
                        res.myDamage, res.myWebDamage, res.myAppDamage,
                        res.viewerPetLevel, res.appDamagePerHit));
                if (res.inTop5) {
                    rbBg.setColor(Color.parseColor(dark ? "#064E3B" : "#ECFDF5"));
                    rbBg.setStroke(dp(activity, 1), Color.parseColor("#10B981"));
                    rankBannerTv.setTextColor(Color.parseColor(dark ? "#6EE7B7" : "#065F46"));
                    rankBannerTv.setText("🏆 目前排名第 " + res.myRank + " 名 · ✅ 在前 5 名領獎範圍內！");
                } else {
                    rbBg.setColor(Color.parseColor(dark ? "#451A03" : "#FFFBEB"));
                    rbBg.setStroke(dp(activity, 1), Color.parseColor("#F59E0B"));
                    rankBannerTv.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#92400E"));
                    String rankPrefix = res.myRank > 0 ? ("目前排名第 " + res.myRank + " 名") : "目前尚未上榜";
                    rankBannerTv.setText(String.format(Locale.US,
                            "📊 %s · 未進入前 5 名領獎範圍（距離第 5 名還差 %,d 傷害）",
                            rankPrefix, Math.max(0, res.gapToTop5)));
                }
            }
            rankBannerTv.setBackground(rbBg);

            boolean canClaim = loggedIn && res.inTop5 && res.hasPendingReward;
            claimBtn.setEnabled(canClaim);
            claimBtn.setAlpha(canClaim ? 1f : 0.48f);
            if (canClaim && res.pendingReward != null) {
                claimBtn.setText("🎁 立即領取前 5 名獎勵（" + res.pendingReward.describeShort() + "）");
            } else if (loggedIn && res.inTop5) {
                claimBtn.setText("🎁 已在前 5 名範圍（待世界王被討伐後開放領獎）");
            } else if (loggedIn) {
                claimBtn.setText("🔒 需進入傷害榜前 5 名才能領取獎勵");
            } else {
                claimBtn.setText("🎁 登入並進入前 5 名後可領取獎勵");
            }

            contribBox.removeAllViews();
            TextView ct = new TextView(activity);
            ct.setText("🏆 傷害貢獻榜 Top 10（前 5 名可領討伐獎勵）");
            ct.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            ct.setTypeface(Typeface.DEFAULT_BOLD);
            ct.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
            contribBox.addView(ct);
            if (res.topContributors.isEmpty()) {
                contribBox.addView(makeHintText(activity, dark, "尚未有人造成傷害，快去刷題自動打出第一擊！"));
            } else {
                for (OnlineArcadeManager.WorldBossContrib c : res.topContributors) {
                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(activity, 10), dp(activity, 7), dp(activity, 10), dp(activity, 7));
                    GradientDrawable rBg = new GradientDrawable();
                    rBg.setCornerRadius(dp(activity, 10));
                    rBg.setColor(Color.parseColor(c.inTop5
                            ? (dark ? "#2E240E" : "#FFFBEB")
                            : (dark ? "#1E293B" : "#F8FAFC")));
                    if (c.inTop5) {
                        rBg.setStroke(dp(activity, 1), Color.parseColor("#F59E0B"));
                    }
                    row.setBackground(rBg);

                    TextView left = new TextView(activity);
                    String medal = c.rank == 1 ? "🥇" : (c.rank == 2 ? "🥈" : (c.rank == 3 ? "🥉" : ("#" + c.rank)));
                    left.setText(medal + "  " + c.nickname + (c.inTop5 ? "  🏆前5" : ""));
                    left.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
                    left.setTypeface(c.inTop5 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    left.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
                    row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView right = new TextView(activity);
                    right.setText(String.format(Locale.US, "%,d HP\n🌐%,d / 📱%,d",
                            c.totalDamage, c.webDamage, c.appDamage));
                    right.setGravity(Gravity.END);
                    right.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
                    right.setTextColor(Color.parseColor(dark ? "#FDE68A" : "#B45309"));
                    row.addView(right);

                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rLp.topMargin = dp(activity, 6);
                    contribBox.addView(row, rLp);
                }
            }
        };

        refreshBtn.setOnClickListener(v -> reload.run());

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
        final Dialog dlg = new Dialog(activity,
                dark ? android.R.style.Theme_Material_Dialog : android.R.style.Theme_Material_Light_Dialog);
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
                if (activity.isFinishing() || activity.isDestroyed() || !dlg.isShowing()) return;
                redeemBtn.setEnabled(true);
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

        if (EEPetManager.isAdminSession(activity)) {
            Button ownerMgrBtn = makeFullButton(activity, "👑 總管理員：製作／管理禮包序號", "#0F766E");
            LinearLayout.LayoutParams omLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 42));
            omLp.topMargin = dp(activity, 10);
            ownerMgrBtn.setOnClickListener(v -> {
                dlg.dismiss();
                showOwnerRedeemManagerSheet(activity, dark, onUpdated);
            });
            card.addView(ownerMgrBtn, omLp);
        }

        dlg.setContentView(card);
        if (dlg.getWindow() != null) {
            int w = (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.90f);
            dlg.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, dlg);
        dlg.show();
    }

    /**
     * #30 Strictly Owner-Only Redeem Code Creator & Manager Sheet:
     * Pick exact rewards (coins, tickets, shards, EXP, any of 24 cosmetics, any of 16 badges/titles),
     * generate or customize code, set expiry & max uses, copy code, and toggle active/inactive.
     */
    public static void showOwnerRedeemManagerSheet(final Activity activity, final boolean dark,
                                                   final Runnable onUpdated) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (!EEPetManager.isAdminSession(activity)) {
            Toast.makeText(activity, "此功能僅限總管理員使用", Toast.LENGTH_SHORT).show();
            return;
        }
        final Dialog sheet = makeBottomSheet(activity, dark);
        LinearLayout root = makeRoot(activity, dark);
        root.addView(makeHandle(activity, dark));
        root.addView(makeHeader(activity, dark, "👑 總管理員：製作／管理禮包序號",
                "直接選擇要發放的貨幣、盲盒券、碎片、經驗、限定外觀、轉盤皮膚與稱號並立即生效"));

        final int[] activeTab = {0}; // 0=create, 1=list
        LinearLayout tabBar = new LinearLayout(activity);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(dp(activity, 4), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        GradientDrawable tbBg = new GradientDrawable();
        tbBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F1F5F9"));
        tbBg.setCornerRadius(dp(activity, 14));
        tabBar.setBackground(tbBg);

        final Button tCreate = makeTabBtn(activity, "➕ 製作新序號");
        final Button tList = makeTabBtn(activity, "📋 已發布清單");
        tabBar.addView(tCreate, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabBar.addView(tList, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tbLp.leftMargin = dp(activity, 20);
        tbLp.rightMargin = dp(activity, 20);
        tbLp.bottomMargin = dp(activity, 8);
        root.addView(tabBar, tbLp);

        final ScrollView createScroll = new ScrollView(activity);
        final LinearLayout createBody = new LinearLayout(activity);
        createBody.setOrientation(LinearLayout.VERTICAL);
        createBody.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 24));
        createScroll.addView(createBody);

        final ScrollView listScroll = new ScrollView(activity);
        final LinearLayout listBody = new LinearLayout(activity);
        listBody.setOrientation(LinearLayout.VERTICAL);
        listBody.setPadding(dp(activity, 20), dp(activity, 4), dp(activity, 20), dp(activity, 24));
        listScroll.addView(listBody);

        root.addView(createScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(listScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- Build Create Form ----
        createBody.addView(makeFieldLabel(activity, dark, "序號代碼（3～40 碼英數／留白按隨機產生）"));
        LinearLayout codeRow = new LinearLayout(activity);
        codeRow.setOrientation(LinearLayout.HORIZONTAL);
        codeRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText codeInput = makeStyledInput(activity, dark, "例如：HYJ2027FREE",
                android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        LinearLayout.LayoutParams ciLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ciLp.rightMargin = dp(activity, 8);
        codeRow.addView(codeInput, ciLp);
        Button genBtn = makeMiniBtn(activity, "🎲 隨機", "#0284C7");
        genBtn.setOnClickListener(v -> codeInput.setText(generateRandomRedeemCode()));
        codeRow.addView(genBtn);
        createBody.addView(codeRow);

        createBody.addView(makeFieldLabel(activity, dark, "禮包顯示名稱"));
        final EditText labelInput = makeStyledInput(activity, dark, "例如：段考衝刺加油禮包",
                android.text.InputType.TYPE_CLASS_TEXT);
        createBody.addView(labelInput);

        LinearLayout metaRow = new LinearLayout(activity);
        metaRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout maxCol = new LinearLayout(activity);
        maxCol.setOrientation(LinearLayout.VERTICAL);
        maxCol.addView(makeFieldLabel(activity, dark, "最多兌換次數 (0=不限)"));
        final EditText maxUsesInput = makeStyledInput(activity, dark, "0",
                android.text.InputType.TYPE_CLASS_NUMBER);
        maxUsesInput.setText("0");
        maxCol.addView(maxUsesInput);
        LinearLayout.LayoutParams mcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        mcLp.rightMargin = dp(activity, 8);
        metaRow.addView(maxCol, mcLp);

        LinearLayout expCol = new LinearLayout(activity);
        expCol.setOrientation(LinearLayout.VERTICAL);
        expCol.addView(makeFieldLabel(activity, dark, "到期日 (空白=永久)"));
        final EditText expiresInput = makeStyledInput(activity, dark, "YYYY-MM-DD",
                android.text.InputType.TYPE_CLASS_TEXT);
        expCol.addView(expiresInput);
        metaRow.addView(expCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        createBody.addView(metaRow);

        // Numeric Reward Selectors + Quick Preset Buttons
        final EditText coinsInput = addNumberRewardRow(activity, dark, createBody, "⚡ 電能幣", new int[]{100, 300, 1000});
        final EditText ticketsInput = addNumberRewardRow(activity, dark, createBody, "🎟️ 盲盒抽獎券", new int[]{1, 5, 10});
        final EditText shardsInput = addNumberRewardRow(activity, dark, createBody, "♻️ 量子碎片", new int[]{5, 10, 15});
        final EditText expInput = addNumberRewardRow(activity, dark, createBody, "🧬 電寶經驗 EXP", new int[]{100, 300, 1000});

        // Multi-select Cosmetics (All 24 items)
        final java.util.Set<String> selectedLoots = new java.util.LinkedHashSet<>();
        createBody.addView(makeFieldLabel(activity, dark, "🎨 勾選要附贈的外觀／限定造型（可複選）"));
        final TextView lootCountTv = new TextView(activity);
        lootCountTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        lootCountTv.setTextColor(Color.parseColor("#F59E0B"));
        lootCountTv.setText("已選 0 件外觀");
        createBody.addView(lootCountTv);

        LinearLayout lootGrid = new LinearLayout(activity);
        lootGrid.setOrientation(LinearLayout.VERTICAL);
        for (final GamificationManager.LootItem item : GamificationManager.BLIND_BOX_POOL) {
            final android.widget.CheckBox cb = new android.widget.CheckBox(activity);
            String tag = !item.seriesLabel().isEmpty() ? (" [" + item.seriesLabel() + "]") : (" [" + item.rarityLabel() + "]");
            cb.setText(item.icon + " " + item.name + tag);
            cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            cb.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#1E293B"));
            cb.setOnCheckedChangeListener((btn, checked) -> {
                if (checked) selectedLoots.add(item.id);
                else selectedLoots.remove(item.id);
                lootCountTv.setText("已選 " + selectedLoots.size() + " 件外觀");
            });
            lootGrid.addView(cb);
        }
        LinearLayout lootWrap = wrapSectionBox(activity, dark, lootGrid);
        createBody.addView(lootWrap);

        // Multi-select Wheel / Desktop Widget Skins (IDs 1..6; 0 is default)
        final java.util.Set<Integer> selectedSkins = new java.util.LinkedHashSet<>();
        createBody.addView(makeFieldLabel(activity, dark, "🎡 勾選要附贈的轉盤／桌面皮膚（可複選）"));
        final TextView skinCountTv = new TextView(activity);
        skinCountTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        skinCountTv.setTextColor(Color.parseColor("#A78BFA"));
        skinCountTv.setText("已選 0 款轉盤外觀");
        createBody.addView(skinCountTv);

        LinearLayout skinGrid = new LinearLayout(activity);
        skinGrid.setOrientation(LinearLayout.VERTICAL);
        for (final FunArcadeManager.WidgetSkinDef skin : FunArcadeManager.WIDGET_SKINS) {
            if (skin.id <= 0) continue;
            final android.widget.CheckBox cb = new android.widget.CheckBox(activity);
            cb.setText(skin.emoji + " " + skin.name + " [" + skin.rarityLabel + "]");
            cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            cb.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#1E293B"));
            cb.setOnCheckedChangeListener((btn, checked) -> {
                if (checked) selectedSkins.add(skin.id);
                else selectedSkins.remove(skin.id);
                skinCountTv.setText("已選 " + selectedSkins.size() + " 款轉盤外觀");
            });
            skinGrid.addView(cb);
        }
        createBody.addView(wrapSectionBox(activity, dark, skinGrid));

        // Multi-select Badges / Titles (All 16 badges)
        final java.util.Set<String> selectedBadges = new java.util.LinkedHashSet<>();
        createBody.addView(makeFieldLabel(activity, dark, "🏆 勾選要附贈的成就／稱號（可複選）"));
        final TextView badgeCountTv = new TextView(activity);
        badgeCountTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        badgeCountTv.setTextColor(Color.parseColor("#38BDF8"));
        badgeCountTv.setText("已選 0 個稱號");
        createBody.addView(badgeCountTv);

        LinearLayout badgeGrid = new LinearLayout(activity);
        badgeGrid.setOrientation(LinearLayout.VERTICAL);
        for (final GamificationManager.BadgeDef b : GamificationManager.BADGES) {
            final android.widget.CheckBox cb = new android.widget.CheckBox(activity);
            cb.setText(b.icon + " " + b.name + "（稱號：" + b.titleReward + "）");
            cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
            cb.setTextColor(Color.parseColor(dark ? "#E2E8F0" : "#1E293B"));
            cb.setOnCheckedChangeListener((btn, checked) -> {
                if (checked) selectedBadges.add(b.id);
                else selectedBadges.remove(b.id);
                badgeCountTv.setText("已選 " + selectedBadges.size() + " 個稱號");
            });
            badgeGrid.addView(cb);
        }
        createBody.addView(wrapSectionBox(activity, dark, badgeGrid));

        final TextView createStatusTv = new TextView(activity);
        createStatusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        createStatusTv.setPadding(0, dp(activity, 8), 0, dp(activity, 8));
        createStatusTv.setVisibility(View.GONE);
        createBody.addView(createStatusTv);

        final Button publishBtn = makeFullButton(activity, "🚀 立即發布禮包序號", "#059669");
        LinearLayout.LayoutParams pubLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48));
        pubLp.topMargin = dp(activity, 10);
        createBody.addView(publishBtn, pubLp);

        // ---- Tab Switch + List Loader ----
        final Runnable loadList = () -> {
            listBody.removeAllViews();
            listBody.addView(makeHintText(activity, dark, "⏳ 正在讀取已發布序號…"));
            OnlineArcadeManager.ownerListRedeemCodesAsync(activity, res -> {
                if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
                listBody.removeAllViews();
                if (!res.ok) {
                    listBody.addView(makeHintText(activity, dark, "⚠️ " + res.message));
                    return;
                }
                if (res.codes.isEmpty()) {
                    listBody.addView(makeHintText(activity, dark, "目前尚未建立任何禮包序號，快切到「➕ 製作新序號」建立第一組吧！"));
                    return;
                }
                for (final OnlineArcadeManager.OwnerRedeemCodeEntry entry : res.codes) {
                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(dp(activity, 13), dp(activity, 11), dp(activity, 13), dp(activity, 11));
                    GradientDrawable rBg = new GradientDrawable();
                    rBg.setCornerRadius(dp(activity, 14));
                    rBg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
                    rBg.setStroke(dp(activity, 1), Color.parseColor(
                            entry.active ? "#10B981" : (dark ? "#475569" : "#CBD5E1")));
                    row.setBackground(rBg);

                    TextView head = new TextView(activity);
                    head.setText((entry.active ? "🟢 " : "⏸ ") + entry.code + "  ·  " + entry.label);
                    head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                    head.setTypeface(Typeface.DEFAULT_BOLD);
                    head.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
                    row.addView(head);

                    TextView meta = new TextView(activity);
                    String capTxt = entry.maxUses > 0 ? (entry.usedCount + "/" + entry.maxUses) : (entry.usedCount + "/不限");
                    String expTxt = entry.expiresAt.isEmpty() ? "永久有效" : ("到期 " + entry.expiresAt);
                    meta.setText("已領 " + capTxt + "  ·  " + expTxt + "\n獎勵：" + entry.reward.describeShort());
                    meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.6f);
                    meta.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#475569"));
                    row.addView(meta);

                    LinearLayout actions = new LinearLayout(activity);
                    actions.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    actLp.topMargin = dp(activity, 8);

                    Button copyBtn = makeMiniBtn(activity, "📋 複製序號", "#0284C7");
                    copyBtn.setOnClickListener(v -> copyToClipboard(activity, entry.code));
                    LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    cpLp.rightMargin = dp(activity, 8);
                    actions.addView(copyBtn, cpLp);

                    final Button toggleBtn = makeMiniBtn(activity,
                            entry.active ? "⏸ 停用序號" : "▶️ 重新啟用",
                            entry.active ? "#DC2626" : "#059669");
                    toggleBtn.setOnClickListener(v -> {
                        toggleBtn.setEnabled(false);
                        OnlineArcadeManager.ownerToggleRedeemCodeAsync(activity, entry.code, !entry.active, tr -> {
                            if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
                            Toast.makeText(activity, tr.message, Toast.LENGTH_SHORT).show();
                            if (tr.ok) {
                                listBody.postDelayed(() -> {
                                    if (sheet.isShowing() && activeTab[0] == 1) {
                                        tList.performClick();
                                    }
                                }, 120L);
                            } else {
                                toggleBtn.setEnabled(true);
                            }
                        });
                    });
                    actions.addView(toggleBtn);
                    row.addView(actions, actLp);

                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rLp.bottomMargin = dp(activity, 9);
                    listBody.addView(row, rLp);
                }
            });
        };

        final Runnable applyTab = () -> {
            boolean isCreate = activeTab[0] == 0;
            GradientDrawable onBg = new GradientDrawable();
            onBg.setColor(Color.parseColor(isCreate ? "#0F766E" : "#0284C7"));
            onBg.setCornerRadius(dp(activity, 11));
            GradientDrawable offBg = new GradientDrawable();
            offBg.setColor(Color.TRANSPARENT);
            tCreate.setBackground(isCreate ? onBg : offBg);
            tCreate.setTextColor(isCreate ? Color.WHITE : Color.parseColor(dark ? "#94A3B8" : "#475569"));
            tList.setBackground(!isCreate ? onBg : offBg);
            tList.setTextColor(!isCreate ? Color.WHITE : Color.parseColor(dark ? "#94A3B8" : "#475569"));
            createScroll.setVisibility(isCreate ? View.VISIBLE : View.GONE);
            listScroll.setVisibility(!isCreate ? View.VISIBLE : View.GONE);
            if (!isCreate) loadList.run();
        };

        publishBtn.setOnClickListener(v -> {
            int coins = parseNonNegInt(coinsInput);
            int tickets = parseNonNegInt(ticketsInput);
            int shards = parseNonNegInt(shardsInput);
            int exp = parseNonNegInt(expInput);
            int maxUses = parseNonNegInt(maxUsesInput);
            String rawCode = codeInput.getText().toString().trim().toUpperCase(Locale.ROOT);
            boolean autoGen = rawCode.isEmpty();
            String label = labelInput.getText().toString().trim();
            String expiresAt = expiresInput.getText().toString().trim();

            if (coins == 0 && tickets == 0 && shards == 0 && exp == 0
                    && selectedLoots.isEmpty() && selectedBadges.isEmpty() && selectedSkins.isEmpty()) {
                Toast.makeText(activity, "請至少選擇一項要發放的獎勵！", Toast.LENGTH_SHORT).show();
                return;
            }
            publishBtn.setEnabled(false);
            createStatusTv.setText("⏳ 發布序號中…");
            createStatusTv.setTextColor(Color.parseColor(dark ? "#93C5FD" : "#1D4ED8"));
            createStatusTv.setVisibility(View.VISIBLE);

            OnlineArcadeManager.ownerSaveRedeemCodeAsync(activity, rawCode, autoGen, label, expiresAt, maxUses,
                    coins, tickets, exp, shards,
                    new java.util.ArrayList<>(selectedLoots),
                    new java.util.ArrayList<>(selectedBadges),
                    new java.util.ArrayList<>(selectedSkins),
                    res -> {
                        publishBtn.setEnabled(true);
                        if (activity.isFinishing() || activity.isDestroyed() || !sheet.isShowing()) return;
                        createStatusTv.setText(res.message);
                        createStatusTv.setTextColor(Color.parseColor(res.ok ? "#10B981" : "#EF4444"));
                        if (res.ok && res.entry != null) {
                            SoundFxManager.playLevelUp(activity);
                            copyToClipboard(activity, res.entry.code);
                            codeInput.setText("");
                            labelInput.setText("");
                            expiresInput.setText("");
                            maxUsesInput.setText("0");
                            coinsInput.setText("0");
                            ticketsInput.setText("0");
                            shardsInput.setText("0");
                            expInput.setText("0");
                            selectedLoots.clear();
                            selectedBadges.clear();
                            selectedSkins.clear();
                            lootCountTv.setText("已選 0 件外觀");
                            skinCountTv.setText("已選 0 款轉盤外觀");
                            badgeCountTv.setText("已選 0 個稱號");
                            uncheckAll(createScroll);
                            activeTab[0] = 1;
                            applyTab.run();
                            if (onUpdated != null) onUpdated.run();
                        }
                    });
        });

        tCreate.setOnClickListener(v -> { activeTab[0] = 0; applyTab.run(); });
        tList.setOnClickListener(v -> { activeTab[0] = 1; applyTab.run(); });
        applyTab.run();
        presentSheet(activity, sheet, root, 0.92f);
    }

    private static String generateRandomRedeemCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder("HYJ-");
        for (int i = 0; i < 4; i++) sb.append(chars.charAt(RNG.nextInt(chars.length())));
        sb.append('-');
        for (int i = 0; i < 4; i++) sb.append(chars.charAt(RNG.nextInt(chars.length())));
        return sb.toString();
    }

    private static int parseNonNegInt(EditText et) {
        try {
            String s = et.getText().toString().trim();
            if (s.isEmpty()) return 0;
            long val = Long.parseLong(s);
            if (val <= 0L) return 0;
            return val > 100_000L ? 100_000 : (int) val;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static void copyToClipboard(Context ctx, String text) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("HYJ禮包序號", text));
                Toast.makeText(ctx, "📋 已複製序號：" + text, Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {
        }
    }

    private static TextView makeFieldLabel(Context ctx, boolean dark, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.2f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Color.parseColor(dark ? "#CBD5E1" : "#334155"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 10);
        lp.bottomMargin = dp(ctx, 4);
        tv.setLayoutParams(lp);
        return tv;
    }

    private static EditText makeStyledInput(Context ctx, boolean dark, String hint, int inputType) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        et.setTextColor(Color.parseColor(dark ? "#F8FAFC" : "#0F172A"));
        et.setHintTextColor(Color.parseColor("#94A3B8"));
        et.setPadding(dp(ctx, 12), dp(ctx, 9), dp(ctx, 12), dp(ctx, 9));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 10));
        bg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
        bg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#475569" : "#CBD5E1"));
        et.setBackground(bg);
        return et;
    }

    private static EditText addNumberRewardRow(Activity act, boolean dark, LinearLayout parent,
                                               String label, int[] presets) {
        parent.addView(makeFieldLabel(act, dark, label));
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        final EditText input = makeStyledInput(act, dark, "0", android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText("0");
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        iLp.rightMargin = dp(act, 6);
        row.addView(input, iLp);
        for (final int p : presets) {
            Button chip = makeMiniBtn(act, "+" + p, dark ? "#334155" : "#64748B");
            chip.setOnClickListener(v -> input.setText(String.valueOf(parseNonNegInt(input) + p)));
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.rightMargin = dp(act, 4);
            row.addView(chip, cLp);
        }
        parent.addView(row);
        return input;
    }

    private static LinearLayout wrapSectionBox(Context ctx, boolean dark, View inner) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(ctx, 12));
        bg.setColor(Color.parseColor(dark ? "#1E293B" : "#F8FAFC"));
        bg.setStroke(dp(ctx, 1), Color.parseColor(dark ? "#334155" : "#E2E8F0"));
        box.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 4);
        box.setLayoutParams(lp);
        box.addView(inner);
        return box;
    }

    private static Button makeMiniBtn(Context ctx, String text, String hex) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setStateListAnimator(null);
        b.setPadding(dp(ctx, 10), dp(ctx, 7), dp(ctx, 10), dp(ctx, 7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(hex));
        bg.setCornerRadius(dp(ctx, 999));
        b.setBackground(bg);
        return b;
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

    private static void uncheckAll(View v) {
        if (v instanceof android.widget.CheckBox) {
            ((android.widget.CheckBox) v).setChecked(false);
        } else if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                uncheckAll(vg.getChildAt(i));
            }
        }
    }

    private static void presentSheet(Activity activity, Dialog sheet, LinearLayout root, float heightFrac) {
        sheet.setContentView(BottomSheetDragHelper.wrap(sheet, root, true));
        Window w = sheet.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            int maxH = (int) (activity.getResources().getDisplayMetrics().heightPixels * heightFrac);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, maxH);
        }
        BottomSheetDragHelper.bindAutoDismissOnDestroy(activity, sheet);
        sheet.show();
    }

    private static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }
}
