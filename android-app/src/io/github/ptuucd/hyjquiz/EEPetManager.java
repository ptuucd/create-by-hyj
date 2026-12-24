package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Random;

/**
 * Virtual "EE 閃電電子寵物" companion engine:
 * - Charges battery & earns EXP automatically from active study time, daily check-ins, and checklist wins
 * - Evolves across 5 EE-themed stages from Lv.1 微電火花 to Lv.5 電機雷神
 * - Gently drains battery after days of inactivity (never dies, just gets sleepy!)
 */
public final class EEPetManager {

    private static final String PREFS_NAME = "hyj_ee_pet_prefs";
    private static final String KEY_NAME = "pet_name";
    private static final String KEY_BONUS_EXP = "pet_bonus_exp";
    private static final String KEY_BONUS_CHARGE = "pet_bonus_charge";
    private static final String KEY_PATS = "pet_total_pats";
    private static final String KEY_LAST_INTERACT_MS = "pet_last_interact_ms";

    private static final int MAX_BONUS_CHARGE = 45;
    private static final int[] LEVEL_EXP_THRESHOLDS = {0, 60, 180, 420, 850};
    private static final String[] STAGE_TITLES = {
            "微電火花",
            "閃電學徒",
            "高壓工程師",
            "超載電能體",
            "電機雷神"
    };

    private static final String[] QUOTES_HIGH = {
            "⚡ 電力爆棚！趁手感火熱再多刷幾題！",
            "🔋 滿電狀態超載中～這次段考穩拿高分！",
            "✨ 嘿嘿被你充到發光了，一起把錯題清光吧！",
            "⚡ 第摩根定理記得嗎？(A+B)' = A'·B' 喔！",
            "💪 你的專注力直接幫我升壓到 220V 啦！"
    };

    private static final String[] QUOTES_MID = {
            "⚡ 穩定供電中～再刷個 10 分鐘就能充飽電！",
            "📝 畫卡諾圖時別忘記 2 的次方相鄰化簡喔～",
            "🔋 電力還不錯！把待辦複習清單打勾能幫我加速充電！",
            "💡 刷累了記得喝口水、眨眨眼睛休息一下～",
            "✨ 每多刷一分鐘，我就離下個進化形態更近一步！"
    };

    private static final String[] QUOTES_LOW = {
            "🪫 好睏喔…電力偏低，快刷幾題幫我充個電嘛…",
            "💤 電池剩一點點了…點題庫刷 5 分鐘我就醒過來！",
            "🔋 只要打卡或完成一項複習清單，我馬上滿血復活⚡"
    };

    private static final Random RANDOM = new Random();

    private EEPetManager() {
    }

    public static final class PetState {
        public final String name;
        public final int level; // 1..5
        public final String stageTitle;
        public final int totalExp;
        public final int currentLevelExp;
        public final int nextLevelExp;
        public final int batteryPercent; // 15..100
        public final int totalPats;
        public final boolean sleepy;
        public final boolean supercharged;

        PetState(String name, int level, String stageTitle, int totalExp,
                 int currentLevelExp, int nextLevelExp, int batteryPercent, int totalPats) {
            this.name = name;
            this.level = level;
            this.stageTitle = stageTitle;
            this.totalExp = totalExp;
            this.currentLevelExp = currentLevelExp;
            this.nextLevelExp = nextLevelExp;
            this.batteryPercent = batteryPercent;
            this.totalPats = totalPats;
            this.sleepy = batteryPercent < 30;
            this.supercharged = batteryPercent >= 85;
        }
    }

    public static synchronized PetState getState(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String name = prefs.getString(KEY_NAME, "EE 電寶");
        int bonusExp = prefs.getInt(KEY_BONUS_EXP, 0);
        int bonusCharge = prefs.getInt(KEY_BONUS_CHARGE, 0);
        int pats = prefs.getInt(KEY_PATS, 0);

        StudyStatsManager.StatsSnapshot study = StudyStatsManager.getSnapshot(ctx);
        // EXP = 3 per active study minute + 15 per check-in day + bonus from checklist/interactions
        int totalExp = Math.max(0, study.totalMinutes * 3 + study.totalCheckInDays * 15 + bonusExp);

        int level = computeLevel(totalExp);
        int curBase = LEVEL_EXP_THRESHOLDS[level - 1];
        int nextTarget = level < LEVEL_EXP_THRESHOLDS.length
                ? LEVEL_EXP_THRESHOLDS[level]
                : (curBase + 500);

        // Battery: base 38% + today's study minutes*3 + streak*5 + bonusCharge (up to 45), capped 15..100
        long lastInteract = prefs.getLong(KEY_LAST_INTERACT_MS, System.currentTimeMillis());
        long idleHours = Math.max(0L, (System.currentTimeMillis() - lastInteract) / 3_600_000L);
        int decay = (int) Math.min(35L, idleHours / 4L);
        int rawBattery = 38 + Math.min(45, study.todayMinutes * 3) + Math.min(25, study.currentStreak * 5)
                + Math.min(MAX_BONUS_CHARGE, bonusCharge) - decay;
        int battery = Math.max(15, Math.min(100, rawBattery));

        return new PetState(
                name,
                level,
                STAGE_TITLES[level - 1],
                totalExp,
                Math.max(0, totalExp - curBase),
                Math.max(1, nextTarget - curBase),
                battery,
                pats
        );
    }

    static int computeLevel(int totalExp) {
        int lv = 1;
        for (int i = LEVEL_EXP_THRESHOLDS.length - 1; i >= 0; i--) {
            if (totalExp >= LEVEL_EXP_THRESHOLDS[i]) {
                lv = i + 1;
                break;
            }
        }
        return lv;
    }

    public static synchronized void renamePet(Context ctx, String newName) {
        if (newName == null || newName.trim().isEmpty()) return;
        String clean = newName.trim();
        if (clean.length() > 14) clean = clean.substring(0, 14);
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_NAME, clean)
                .apply();
    }

    /**
     * Awards bonus EXP & battery when user completes a checklist task or reminder.
     */
    public static synchronized void rewardStudyMilestone(Context ctx, int expGain, int chargeGain) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int curExp = prefs.getInt(KEY_BONUS_EXP, 0);
        int curCharge = prefs.getInt(KEY_BONUS_CHARGE, 0);
        prefs.edit()
                .putInt(KEY_BONUS_EXP, curExp + Math.max(0, expGain))
                .putInt(KEY_BONUS_CHARGE, Math.min(MAX_BONUS_CHARGE, curCharge + Math.max(0, chargeGain)))
                .putLong(KEY_LAST_INTERACT_MS, System.currentTimeMillis())
                .apply();
    }

    /**
     * Records a playful pat/tap on the EE Pet and returns a contextual quote.
     */
    public static synchronized String onPetTapped(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int pats = prefs.getInt(KEY_PATS, 0) + 1;
        int curCharge = prefs.getInt(KEY_BONUS_CHARGE, 0);
        int curExp = prefs.getInt(KEY_BONUS_EXP, 0);
        // Gentle reward for interacting (+1 exp every 3 pats; charge never decreases)
        int addExp = (pats % 3 == 0) ? 1 : 0;
        int nextCharge = Math.max(curCharge, Math.min(MAX_BONUS_CHARGE, curCharge + 2));
        prefs.edit()
                .putInt(KEY_PATS, pats)
                .putInt(KEY_BONUS_EXP, curExp + addExp)
                .putInt(KEY_BONUS_CHARGE, nextCharge)
                .putLong(KEY_LAST_INTERACT_MS, System.currentTimeMillis())
                .apply();

        PetState s = getState(ctx);
        String[] pool = s.sleepy ? QUOTES_LOW : (s.supercharged ? QUOTES_HIGH : QUOTES_MID);
        return pool[RANDOM.nextInt(pool.length)];
    }

    public static String getAmbientGreeting(PetState s) {
        if (s.sleepy) return "🪫 電量不足想睡覺…快去刷題幫我充電吧！";
        if (s.supercharged) return "⚡ 電力滿載超進化中！今天也火力全開刷題吧！";
        return "⚡ 狀態穩定！戳戳我互動，刷題或完成清單都能幫我升級喔～";
    }
}
