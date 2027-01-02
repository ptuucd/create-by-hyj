package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Unified native Gamification Engine for HYJ Quiz App (v1.6.0):
 * - Live quiz answer streak (Combo) tracker & milestone hype tiers (3 / 5 / 10+)
 * - Auto-rotating Daily Quests (3 per day) with 1-tap rewards & full-clear bonus
 * - Lightning Blind Box Gacha with zero-frustration no-duplicate draw & 11 exclusive
 *   cosmetics (including 5 Christmas Limited items & 6 SSR/SR cyber cosmetics)
 * - 14 Achievement Badges with equippable titles displayed on Pet Stage, Home Widget & Share Card
 */
public final class GamificationManager {

    private static final String PREFS_NAME = "hyj_gamification_prefs";

    // Cumulative gameplay counters
    private static final String KEY_TOTAL_ANSWERED = "total_quiz_answered";
    private static final String KEY_TOTAL_CORRECT = "total_quiz_correct";
    private static final String KEY_BEST_COMBO = "best_quiz_combo";
    private static final String KEY_SCRATCHPAD_USES = "scratchpad_uses";
    private static final String KEY_MISTAKE_CAPTURES = "mistake_captures";
    private static final String KEY_CHECKLIST_COMPLETED = "checklist_completed_total";
    private static final String KEY_GACHA_OPENS = "gacha_opens_total";

    // Daily quest progress (reset when date changes)
    private static final String KEY_QUEST_DATE = "daily_quest_date";
    private static final String KEY_DAILY_ANSWERS = "daily_quiz_answers";
    private static final String KEY_DAILY_BEST_COMBO = "daily_best_combo";
    private static final String KEY_DAILY_PATS = "daily_pet_pats";
    private static final String KEY_DAILY_CHECKLIST = "daily_checklist_done";
    private static final String KEY_DAILY_NOTES_OR_PHOTOS = "daily_notes_or_photos";
    private static final String KEY_CLAIMED_QUEST_MASK = "daily_claimed_quest_mask"; // bits 0..2 + bit 3 for all-clear bonus

    // Gacha & unlockables
    private static final String KEY_GACHA_TICKETS = "gacha_tickets";
    private static final String KEY_WELCOME_GIFT_V160 = "welcome_gift_xmas_v160";
    private static final String KEY_UNLOCKED_LOOT_JSON = "unlocked_loot_ids_json";

    // Achievements & equipped title
    private static final String KEY_UNLOCKED_BADGES_JSON = "unlocked_badge_ids_json";
    private static final String KEY_EQUIPPED_TITLE_BADGE = "equipped_title_badge_id";

    // Live in-memory session combo (resets on wrong answer or cold app launch)
    private static int sessionQuizCombo = 0;

    // Blind-box item slot types
    public static final int SLOT_HEAD = 1;
    public static final int SLOT_BACK = 2;
    public static final int SLOT_BACKDROP = 3;
    public static final int SLOT_COLOR = 4;

    // Rarity tiers
    public static final int RARITY_SR = 1;
    public static final int RARITY_SSR = 2;
    public static final int RARITY_XMAS = 3;
    public static final int RARITY_NY27 = 4;

    // Limited series identifiers
    public static final String SERIES_XMAS_2026 = "2026_xmas";
    public static final String SERIES_NY_2027 = "2027_ny";

    // Daily quest type identifiers
    public static final String Q_ANSWERS = "q_answers";
    public static final String Q_COMBO = "q_combo";
    public static final String Q_PATS = "q_pats";
    public static final String Q_MINUTES = "q_minutes";
    public static final String Q_CHECKLIST = "q_checklist";
    public static final String Q_NOTES_PHOTO = "q_notes_photo";

    private static final Random RANDOM = new Random();

    public static final class LootItem {
        public final String id;
        public final String icon;
        public final String name;
        public final String desc;
        public final int slotType;            // SLOT_HEAD / SLOT_BACK / SLOT_BACKDROP / SLOT_COLOR
        public final int styleIndex;          // Index inside EEPetManager arrays (1-based for backdrop, exact index for head/back/color)
        public final int rarity;              // RARITY_SR / RARITY_SSR / RARITY_XMAS / RARITY_NY27
        public final boolean inGachaPool;     // true = currently pullable in blind box; false = retired
        public final String seriesTag;        // "" for permanent; SERIES_* for seasonal limited editions
        public final int legacyShopPriceCoins; // > 0 = buyable in Legacy Limited Shop with energy coins

        LootItem(String id, String icon, String name, String desc, int slotType, int styleIndex, int rarity) {
            this(id, icon, name, desc, slotType, styleIndex, rarity, true, "", 0);
        }

        LootItem(String id, String icon, String name, String desc, int slotType, int styleIndex, int rarity,
                 boolean inGachaPool, String seriesTag, int legacyShopPriceCoins) {
            this.id = id;
            this.icon = icon;
            this.name = name;
            this.desc = desc;
            this.slotType = slotType;
            this.styleIndex = styleIndex;
            this.rarity = rarity;
            this.inGachaPool = inGachaPool;
            this.seriesTag = seriesTag != null ? seriesTag : "";
            this.legacyShopPriceCoins = Math.max(0, legacyShopPriceCoins);
        }

        public boolean isLegacyShopItem() {
            return !inGachaPool && legacyShopPriceCoins > 0;
        }

        public String seriesLabel() {
            if ("world_boss".equals(seriesTag)) return "🐉 世界王限定";
            if (SERIES_XMAS_2026.equals(seriesTag)) return "🎄 2026 聖誕限定";
            if (SERIES_NY_2027.equals(seriesTag)) return "🎆 2027 曜黑赤金";
            return "";
        }

        public String rarityLabel() {
            if (rarity == RARITY_NY27) return "🎆 2027 限定";
            if (rarity == RARITY_XMAS) return "🎄 絕版聖誕";
            if (rarity == RARITY_SSR) return "🌟 SSR 傳說";
            return "⚡ SR 史詩";
        }

        public String rarityColorHex() {
            if (rarity == RARITY_NY27) return "#F59E0B";
            if (rarity == RARITY_XMAS) return "#EF4444";
            if (rarity == RARITY_SSR) return "#F59E0B";
            return "#8B5CF6";
        }

        public String slotLabel() {
            switch (slotType) {
                case SLOT_HEAD:
                    return "頭飾配件";
                case SLOT_BACK:
                    return "背飾／光武";
                case SLOT_BACKDROP:
                    return "舞台背景";
                case SLOT_COLOR:
                    return "配色主題";
                default:
                    return "限定造型";
            }
        }
    }

    public static final LootItem[] BLIND_BOX_POOL = {
            new LootItem("back_world_boss_crown", "🐉", "世界王霸主聖輪", "全服段考世界王共鬥限定獎勵！僅限 App 內領取（無法抽取／購買）",
                    SLOT_BACK, 17, RARITY_SSR, false, "world_boss", 0),

            // 3 Active 2027 Obsidian-Gold Limited items (inGachaPool = true)
            new LootItem("head_ny27_visor", "🎆", "2027 星火脈衝冠", "曜黑流金賽博頭冠與頂端躍動金色煙火電弧！",
                    SLOT_HEAD, 16, RARITY_NY27, true, SERIES_NY_2027, 0),
            new LootItem("back_ny27_wheel", "💥", "曜金星火光輪", "雙層黑金機械齒輪與脈衝煙火放射光環",
                    SLOT_BACK, 16, RARITY_NY27, true, SERIES_NY_2027, 0),
            new LootItem("bg_ny27_skyline", "🌃", "跨年極光煙火城", "深黑都市天際線與動態升空金紅電子煙火舞台",
                    SLOT_BACKDROP, 21, RARITY_NY27, true, SERIES_NY_2027, 0),

            // 5 Retired 2026 Christmas Limited items (removed from gacha; preserved for owners; buyable in Legacy Shop 600-1000 coins)
            new LootItem("head_santa", "🎅", "聖誕雷電帽", "絨毛聖誕紅帽搭配發光閃電球，滿滿節日電能！",
                    SLOT_HEAD, 7, RARITY_XMAS, false, SERIES_XMAS_2026, 600),
            new LootItem("head_reindeer", "🦌", "極光馴鹿角", "閃耀極光能量的賽博馴鹿角與星芒飾件",
                    SLOT_HEAD, 8, RARITY_XMAS, false, SERIES_XMAS_2026, 600),
            new LootItem("back_xmas_aura", "🎄", "聖誕星願光環", "環繞飄浮雪花結晶與暖金星辰的節日光輪",
                    SLOT_BACK, 7, RARITY_XMAS, false, SERIES_XMAS_2026, 850),
            new LootItem("bg_xmas_aurora", "❄️", "極光聖誕雪夜", "極光星空下飄著細雪與閃亮聖誕樹的夢幻舞台",
                    SLOT_BACKDROP, 11, RARITY_XMAS, false, SERIES_XMAS_2026, 1000),
            new LootItem("color_xmas_gold", "🎄", "聖誕暖紅金", "節日緋紅絨布搭配雪白光澤與閃耀暖金配色",
                    SLOT_COLOR, 6, RARITY_XMAS, false, SERIES_XMAS_2026, 700),

            // 6 Permanent Cyber SR/SSR Blind-Box Exclusives
            new LootItem("head_holo_visor", "🕶️", "全息電音冠", "懸浮於頭頂的賽博霓虹聲波全息冠冕",
                    SLOT_HEAD, 9, RARITY_SR),
            new LootItem("back_plasma_wings", "🦋", "量子電漿蝶翼", "半透明幻彩能量的雙層量子電漿光翼",
                    SLOT_BACK, 8, RARITY_SSR),
            new LootItem("back_six_swords", "⚔️", "雷神六劍陣", "六柄高壓雷電光劍呈扇形懸浮護體的霸氣陣勢",
                    SLOT_BACK, 9, RARITY_SSR),
            new LootItem("bg_cyber_rain", "🌌", "賽博雨夜霓虹", "霓虹摩天樓與斜降數位光雨的未來雨夜舞台",
                    SLOT_BACKDROP, 12, RARITY_SR),
            new LootItem("bg_magma_core", "🌋", "雷霆熔岩殿堂", "熾熱熔岩核心與赤紅閃電交織的霸主競技場",
                    SLOT_BACKDROP, 13, RARITY_SSR),
            new LootItem("color_holo_prism", "🌈", "幻彩全息霓虹", "賽博電光青、霓虹洋紅與極光金混搭配色",
                    SLOT_COLOR, 7, RARITY_SSR),

            // 9 Permanent Cyber & Mythic Blind-Box Exclusives (Active gacha = 18 items; Total catalog = 23 items)
            new LootItem("head_wizard", "🧙", "星辰法師帽", "深藍星穹尖頂法師帽與閃耀魔力尖端",
                    SLOT_HEAD, 10, RARITY_SR),
            new LootItem("head_fox_ears", "🦊", "賽博九尾耳", "高冷黑金賽博狐耳搭配浮游靈火光球",
                    SLOT_HEAD, 11, RARITY_SSR),
            new LootItem("head_samurai_kasa", "👒", "雷霆武士斗笠", "黑漆金紋浪人竹笠與雙側赤紅流蘇穗飾",
                    SLOT_HEAD, 12, RARITY_SSR),
            new LootItem("back_dragon_tail", "🐉", "蒼藍雷龍尾", "電漿脈絡流轉的蒼藍雷龍長尾與分岔雷炎尾尖",
                    SLOT_BACK, 10, RARITY_SSR),
            new LootItem("back_orbital_ring", "☄️", "軌道行星環", "雙重傾斜宇宙光環與環繞飛馳的彗星行星",
                    SLOT_BACK, 11, RARITY_SR),
            new LootItem("back_seraphim_wings", "🪽", "熾天使六光翼", "六枚聖耀白金能量光羽展開的至高天使之翼",
                    SLOT_BACK, 12, RARITY_SSR),
            new LootItem("bg_abyssal_ruins", "🌊", "深海電磁遺跡", "海下幽藍光柱、發光符文古柱與緩升氣泡舞台",
                    SLOT_BACKDROP, 14, RARITY_SR),
            new LootItem("bg_shrine_torii", "🏯", "雷鳴神社鳥居", "朱紅鳥居拱門、暖金紙燈籠與飄浮靈火的神秘神社",
                    SLOT_BACKDROP, 15, RARITY_SSR),
            new LootItem("color_sakura_blush", "🌸", "櫻吹雪幻粉", "浪漫櫻花粉光澤搭配暖金閃電點綴的柔美配色",
                    SLOT_COLOR, 8, RARITY_SR)
    };

    public static final class BadgeDef {
        public final String id;
        public final String icon;
        public final String name;
        public final String condition;
        public final String titleReward;
        public final String accentHex;

        BadgeDef(String id, String icon, String name, String condition, String titleReward, String accentHex) {
            this.id = id;
            this.icon = icon;
            this.name = name;
            this.condition = condition;
            this.titleReward = titleReward;
            this.accentHex = accentHex;
        }
    }

    public static final BadgeDef[] BADGES = {
            new BadgeDef("first_spark", "⚡", "初次通電", "完成第 1 次刷題作答", "見習電工", "#3B82F6"),
            new BadgeDef("night_owl", "🌙", "深夜電神", "凌晨 00:00～04:59 仍在刷題", "深夜電神", "#6366F1"),
            new BadgeDef("early_bird", "🌅", "晨間特攻", "清晨 05:00～07:30 早起刷題", "晨光先鋒", "#F97316"),
            new BadgeDef("streak_3", "🔥", "三日雷火", "連續刷題打卡達 3 天", "蓄能新星", "#EF4444"),
            new BadgeDef("streak_7", "⚡", "七日不滅", "連續刷題打卡達 7 天", "七日不滅雷火", "#F59E0B"),
            new BadgeDef("combo_5", "🎯", "高壓五連", "寫題達成 5 題連勝 Combo", "高壓連擊手", "#10B981"),
            new BadgeDef("combo_10", "👑", "十連雷神", "寫題達成 10 題連勝 Combo", "十連雷神", "#EAB308"),
            new BadgeDef("scratch_master", "✍️", "草稿殺手", "使用手寫算式板達 5 次", "算式魔人", "#0EA5E9"),
            new BadgeDef("mistake_hunter", "📸", "錯題獵人", "收藏 3 張錯題截圖至圖庫", "錯題終結者", "#EC4899"),
            new BadgeDef("checklist_pro", "✅", "考前戰術家", "勾選完成 5 項複習清單", "考前戰術家", "#22C55E"),
            new BadgeDef("gacha_lucky", "🎁", "盲盒開箱王", "開啟 3 次雷電盲盒", "天選歐皇", "#A855F7"),
            new BadgeDef("xmas_spirit", "🎄", "聖誕刷題人", "解鎖任一件聖誕限定外觀", "聖誕雷電使者", "#DC2626"),
            new BadgeDef("pet_lv5", "🐉", "雷神覺醒", "EE 寵物進化達 Lv.5 以上", "雷神馭者", "#2563EB"),
            new BadgeDef("pet_lv10", "🌌", "至高雷皇", "EE 寵物突破 Lv.10 創世雷皇", "終極創世雷皇", "#D97706"),
            new BadgeDef("pet_lv15", "✨", "創世星神", "EE 寵物突破 Lv.15 永恆滿等", "永恆電機創世神", "#A855F7"),
            new BadgeDef("world_boss_slayer", "🐉", "屠龍先鋒", "參與討伐並領取全服世界王獎勵", "全服屠龍者", "#DC2626")
    };

    public static final class DailyQuest {
        public final int slotIndex; // 0..2
        public final String questType;
        public final String icon;
        public final String title;
        public final int progress;
        public final int target;
        public final int expReward;
        public final boolean claimed;

        DailyQuest(int slotIndex, String questType, String icon, String title,
                   int progress, int target, int expReward, boolean claimed) {
            this.slotIndex = slotIndex;
            this.questType = questType;
            this.icon = icon;
            this.title = title;
            this.progress = Math.min(target, Math.max(0, progress));
            this.target = Math.max(1, target);
            this.expReward = expReward;
            this.claimed = claimed;
        }

        public boolean isCompleted() {
            return progress >= target;
        }

        public boolean isClaimable() {
            return isCompleted() && !claimed;
        }
    }

    public static final class ComboEventResult {
        public final int currentCombo;
        public final int bestCombo;
        public final int comboTier; // 0=normal, 1=3+, 2=5+, 3=10+
        public final int extraComboExp;
        public final String comboHeadline;
        public final List<BadgeDef> newlyUnlockedBadges;

        ComboEventResult(int currentCombo, int bestCombo, int comboTier, int extraComboExp,
                         String comboHeadline, List<BadgeDef> newlyUnlockedBadges) {
            this.currentCombo = currentCombo;
            this.bestCombo = bestCombo;
            this.comboTier = comboTier;
            this.extraComboExp = extraComboExp;
            this.comboHeadline = comboHeadline;
            this.newlyUnlockedBadges = newlyUnlockedBadges;
        }
    }

    public static final int OUTCOME_FAILED = 0;
    public static final int OUTCOME_MISS = 1;       // 💨 沒中獎（銘謝惠顧）
    public static final int OUTCOME_DUPLICATE = 2;  // ♻️ 抽到重複造型（轉化經驗）
    public static final int OUTCOME_NEW_ITEM = 3;   // ✨ 恭喜抽中全新造型！

    public static final int GACHA_MISS_PERCENT = 40; // 40% 沒中獎 / 60% 進入全造型池（含已擁有，可能抽到重複）

    private static final String[] MISS_HEADLINES = {
            "💨 哎呀！電容漏電了（未中獎）",
            "⚡ 差一點點！高壓跳電（銘謝惠顧）",
            "🪫 盲盒裡只有一顆空電池（未中獎）",
            "🔌 接觸不良！下次一定中大獎（銘謝惠顧）"
    };

    public static final class GachaRoll {
        public final int outcome; // OUTCOME_MISS / OUTCOME_DUPLICATE / OUTCOME_NEW_ITEM
        public final LootItem item;
        public final String missHeadline;

        GachaRoll(int outcome, LootItem item, String missHeadline) {
            this.outcome = outcome;
            this.item = item;
            this.missHeadline = missHeadline;
        }
    }

    public static final class GachaDrawResult {
        public final boolean success;
        public final int outcome;
        public final LootItem item;
        public final String missHeadline;
        public final int bonusExp;
        public final int remainingTickets;
        public final List<BadgeDef> newlyUnlockedBadges;

        GachaDrawResult(boolean success, int outcome, LootItem item, String missHeadline,
                        int bonusExp, int remainingTickets, List<BadgeDef> newlyUnlockedBadges) {
            this.success = success;
            this.outcome = outcome;
            this.item = item;
            this.missHeadline = missHeadline != null ? missHeadline : "";
            this.bonusExp = bonusExp;
            this.remainingTickets = remainingTickets;
            this.newlyUnlockedBadges = newlyUnlockedBadges;
        }
    }

    public static final class MultiGachaResult {
        public final boolean success;
        public final int requestedCount;
        public final List<GachaRoll> rolls;
        public final int newCount;
        public final int dupCount;
        public final int missCount;
        public final int totalBonusExp;
        public final LootItem highlightItem;
        public final boolean highlightIsNew;
        public final int remainingTickets;
        public final List<BadgeDef> newlyUnlockedBadges;

        MultiGachaResult(boolean success, int requestedCount, List<GachaRoll> rolls,
                         int newCount, int dupCount, int missCount, int totalBonusExp,
                         LootItem highlightItem, boolean highlightIsNew,
                         int remainingTickets, List<BadgeDef> newlyUnlockedBadges) {
            this.success = success;
            this.requestedCount = requestedCount;
            this.rolls = rolls != null ? rolls : Collections.emptyList();
            this.newCount = newCount;
            this.dupCount = dupCount;
            this.missCount = missCount;
            this.totalBonusExp = totalBonusExp;
            this.highlightItem = highlightItem;
            this.highlightIsNew = highlightIsNew;
            this.remainingTickets = remainingTickets;
            this.newlyUnlockedBadges = newlyUnlockedBadges != null ? newlyUnlockedBadges : Collections.emptyList();
        }
    }

    private GamificationManager() {
    }

    // ==================== Pure-JVM Testable Logic ====================

    static int computeComboTier(int combo) {
        if (combo >= 10) return 3;
        if (combo >= 5) return 2;
        if (combo >= 3) return 1;
        return 0;
    }

    static int computeExtraComboExp(int combo) {
        if (combo >= 10) return 2;
        if (combo >= 5) return 1;
        return 0;
    }

    static String formatComboHeadline(int combo) {
        if (combo >= 15) return "🌌 " + combo + " 連神域暴擊！全場高壓制霸！";
        if (combo >= 10) return "👑 " + combo + " 連雷神暴擊！歐姆定律為你讓路！";
        if (combo >= 5) return "🔥 " + combo + " 連殺超載！手感燙到發電！";
        if (combo >= 3) return "⚡ " + combo + " 連擊 Combo！電壓飆升中！";
        return "";
    }

    /**
     * Returns all blind-box items currently active in the gacha pool (15 permanent + 3 active 2027 limited = 18).
     */
    public static List<LootItem> getActiveGachaPool() {
        List<LootItem> out = new ArrayList<>();
        for (LootItem item : BLIND_BOX_POOL) {
            if (item.inGachaPool) out.add(item);
        }
        return out;
    }

    /**
     * Returns all retired seasonal blind-box items now sold in the Legacy Limited Shop (5 Xmas items, 600-1000 coins).
     */
    public static List<LootItem> getLegacyShopLootItems() {
        List<LootItem> out = new ArrayList<>();
        for (LootItem item : BLIND_BOX_POOL) {
            if (item.isLegacyShopItem()) out.add(item);
        }
        return out;
    }

    public static LootItem findLootById(String lootId) {
        if (lootId == null) return null;
        for (LootItem item : BLIND_BOX_POOL) {
            if (item.id.equals(lootId)) return item;
        }
        return null;
    }

    public static String lockSourceLabelForLoot(int slotType, int styleIndex) {
        LootItem loot = findLootBySlotAndStyle(slotType, styleIndex);
        if (loot != null && "world_boss".equals(loot.seriesTag)) {
            return "🐉 世界王限定";
        }
        if (loot != null && loot.isLegacyShopItem()) {
            return "⏳ 返場商店";
        }
        return "🎁 盲盒";
    }

    /**
     * Pure-JVM testable gacha roll:
     * - 40% chance: Miss / Consolation (OUTCOME_MISS)
     * - 60% chance: Weighted draw strictly from active inGachaPool items (never retired seasonal items!).
     *   If already owned -> OUTCOME_DUPLICATE; otherwise -> OUTCOME_NEW_ITEM.
     */
    static GachaRoll rollGachaOutcome(Set<String> ownedIds, Random rng) {
        if (rng.nextInt(100) < GACHA_MISS_PERCENT) {
            String msg = MISS_HEADLINES[rng.nextInt(MISS_HEADLINES.length)];
            return new GachaRoll(OUTCOME_MISS, null, msg);
        }
        int totalWeight = 0;
        LootItem fallback = null;
        for (LootItem item : BLIND_BOX_POOL) {
            if (!item.inGachaPool) continue;
            totalWeight += weightForLoot(item);
            fallback = item;
        }
        if (fallback == null) {
            return new GachaRoll(OUTCOME_MISS, null, MISS_HEADLINES[0]);
        }
        int roll = rng.nextInt(Math.max(1, totalWeight));
        int acc = 0;
        LootItem picked = fallback;
        for (LootItem item : BLIND_BOX_POOL) {
            if (!item.inGachaPool) continue;
            acc += weightForLoot(item);
            if (roll < acc) {
                picked = item;
                break;
            }
        }
        boolean alreadyOwned = ownedIds != null && ownedIds.contains(picked.id);
        return new GachaRoll(alreadyOwned ? OUTCOME_DUPLICATE : OUTCOME_NEW_ITEM, picked, "");
    }

    /**
     * Pure-JVM testable consecutive multi-pull engine (1..10 rolls).
     * Mutates a working copy of ownedIds immediately after each NEW roll so pulling the same
     * cosmetic twice within one multi-pull batch accurately marks the 1st as NEW and 2nd as DUPLICATE.
     */
    static List<GachaRoll> rollGachaMulti(Set<String> initialOwnedIds, int count, Random rng) {
        int safeCount = Math.max(1, Math.min(10, count));
        Set<String> workingOwned = new HashSet<>();
        if (initialOwnedIds != null) {
            workingOwned.addAll(initialOwnedIds);
        }
        List<GachaRoll> results = new ArrayList<>(safeCount);
        for (int i = 0; i < safeCount; i++) {
            GachaRoll roll = rollGachaOutcome(workingOwned, rng);
            results.add(roll);
            if (roll.outcome == OUTCOME_NEW_ITEM && roll.item != null) {
                workingOwned.add(roll.item.id);
            }
        }
        return results;
    }

    static int rarityRank(LootItem item) {
        if (item == null) return 0;
        if (item.rarity == RARITY_NY27) return 4;
        if (item.rarity == RARITY_SSR) return 3;
        if (item.rarity == RARITY_XMAS) return 2;
        return 1;
    }

    private static int weightForLoot(LootItem item) {
        if (item.rarity == RARITY_SR) return 30;
        if (item.rarity == RARITY_NY27) return 18;
        if (item.rarity == RARITY_XMAS) return 18;
        return 12; // RARITY_SSR (rarest!)
    }

    static boolean isNightOwlHour(int hourOfDay) {
        return hourOfDay >= 0 && hourOfDay <= 4;
    }

    static boolean isEarlyBirdTime(int hourOfDay, int minute) {
        int mins = hourOfDay * 60 + minute;
        return mins >= 5 * 60 && mins <= 7 * 60 + 30;
    }

    // ==================== Initialization & Daily Reset ====================

    public static void ensureInitialized(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            if (!prefs.getBoolean(KEY_WELCOME_GIFT_V160, false)) {
                int curTickets = prefs.getInt(KEY_GACHA_TICKETS, 0);
                prefs.edit()
                        .putBoolean(KEY_WELCOME_GIFT_V160, true)
                        .putInt(KEY_GACHA_TICKETS, curTickets + 1) // 1 starter experience ticket
                        .apply();
            }
            ensureTodayQuests(prefs);
        }
    }

    private static void ensureTodayQuests(SharedPreferences prefs) {
        String today = todayDateKey();
        if (!today.equals(prefs.getString(KEY_QUEST_DATE, ""))) {
            prefs.edit()
                    .putString(KEY_QUEST_DATE, today)
                    .putInt(KEY_DAILY_ANSWERS, 0)
                    .putInt(KEY_DAILY_BEST_COMBO, 0)
                    .putInt(KEY_DAILY_PATS, 0)
                    .putInt(KEY_DAILY_CHECKLIST, 0)
                    .putInt(KEY_DAILY_NOTES_OR_PHOTOS, 0)
                    .putInt(KEY_CLAIMED_QUEST_MASK, 0)
                    .apply();
        }
    }

    // ==================== Gameplay Event Recording ====================

    public static int getCurrentSessionCombo() {
        synchronized (EEPetManager.STATE_LOCK) {
            return sessionQuizCombo;
        }
    }

    static void resetSessionCombo() {
        synchronized (EEPetManager.STATE_LOCK) {
            sessionQuizCombo = 0;
        }
    }

    public static int getBestCombo(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return sessionQuizCombo;
            return Math.max(sessionQuizCombo,
                    ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_BEST_COMBO, 0));
        }
    }

    public static int getTotalQuizAnswered(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return 0;
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_TOTAL_ANSWERED, 0);
        }
    }

    public static int getTotalQuizCorrect(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return 0;
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_TOTAL_CORRECT, 0);
        }
    }

    public static ComboEventResult recordQuizAnswer(Context ctx, boolean correct) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) {
                return new ComboEventResult(0, 0, 0, 0, "", Collections.emptyList());
            }
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

            int totalAns = prefs.getInt(KEY_TOTAL_ANSWERED, 0) + 1;
            int totalCor = prefs.getInt(KEY_TOTAL_CORRECT, 0) + (correct ? 1 : 0);
            int dailyAns = prefs.getInt(KEY_DAILY_ANSWERS, 0) + 1;

            if (correct) {
                sessionQuizCombo++;
            } else {
                sessionQuizCombo = 0;
            }
            int bestCombo = Math.max(sessionQuizCombo, prefs.getInt(KEY_BEST_COMBO, 0));
            int dailyBestCombo = Math.max(sessionQuizCombo, prefs.getInt(KEY_DAILY_BEST_COMBO, 0));

            prefs.edit()
                    .putInt(KEY_TOTAL_ANSWERED, totalAns)
                    .putInt(KEY_TOTAL_CORRECT, totalCor)
                    .putInt(KEY_BEST_COMBO, bestCombo)
                    .putInt(KEY_DAILY_ANSWERS, dailyAns)
                    .putInt(KEY_DAILY_BEST_COMBO, dailyBestCombo)
                    .apply();

            // Check time-of-day achievements on quiz answer
            Calendar now = Calendar.getInstance();
            int h = now.get(Calendar.HOUR_OF_DAY);
            int m = now.get(Calendar.MINUTE);
            List<BadgeDef> newly = new ArrayList<>();
            if (isNightOwlHour(h)) {
                maybeUnlockBadge(prefs, "night_owl", newly);
            }
            if (isEarlyBirdTime(h, m)) {
                maybeUnlockBadge(prefs, "early_bird", newly);
            }
            newly.addAll(evaluateAndUnlockAchievements(ctx));

            int tier = computeComboTier(sessionQuizCombo);
            int extraExp = correct ? computeExtraComboExp(sessionQuizCombo) : 0;
            return new ComboEventResult(
                    sessionQuizCombo,
                    bestCombo,
                    tier,
                    extraExp,
                    correct ? formatComboHeadline(sessionQuizCombo) : "",
                    newly
            );
        }
    }

    public static void recordPetPat(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return;
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().putInt(KEY_DAILY_PATS, prefs.getInt(KEY_DAILY_PATS, 0) + 1).apply();
        }
    }

    public static List<BadgeDef> recordScratchpadUsed(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return Collections.emptyList();
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().putInt(KEY_SCRATCHPAD_USES, prefs.getInt(KEY_SCRATCHPAD_USES, 0) + 1).apply();
            return evaluateAndUnlockAchievements(ctx);
        }
    }

    public static List<BadgeDef> recordMistakeCaptured(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return Collections.emptyList();
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit()
                    .putInt(KEY_MISTAKE_CAPTURES, prefs.getInt(KEY_MISTAKE_CAPTURES, 0) + 1)
                    .putInt(KEY_DAILY_NOTES_OR_PHOTOS, prefs.getInt(KEY_DAILY_NOTES_OR_PHOTOS, 0) + 1)
                    .apply();
            return evaluateAndUnlockAchievements(ctx);
        }
    }

    public static List<BadgeDef> recordNoteCreated(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return Collections.emptyList();
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit()
                    .putInt(KEY_DAILY_NOTES_OR_PHOTOS, prefs.getInt(KEY_DAILY_NOTES_OR_PHOTOS, 0) + 1)
                    .apply();
            return evaluateAndUnlockAchievements(ctx);
        }
    }

    public static List<BadgeDef> recordChecklistCompleted(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return Collections.emptyList();
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit()
                    .putInt(KEY_CHECKLIST_COMPLETED, prefs.getInt(KEY_CHECKLIST_COMPLETED, 0) + 1)
                    .putInt(KEY_DAILY_CHECKLIST, prefs.getInt(KEY_DAILY_CHECKLIST, 0) + 1)
                    .apply();
            return evaluateAndUnlockAchievements(ctx);
        }
    }

    // ==================== Daily Quests ====================

    public static List<DailyQuest> getDailyQuests(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return Collections.emptyList();
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int mask = prefs.getInt(KEY_CLAIMED_QUEST_MASK, 0);
            int dayOfYear = Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
            StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(ctx);

            List<DailyQuest> list = new ArrayList<>(3);

            // Slot 0: Quiz answering
            list.add(new DailyQuest(
                    0, Q_ANSWERS, "✍️", "刷題實戰：今日答題 5 題",
                    prefs.getInt(KEY_DAILY_ANSWERS, 0), 5, 20, (mask & 1) != 0));

            // Slot 1: Alternates between 3-combo and pet pats
            if (dayOfYear % 2 == 0) {
                list.add(new DailyQuest(
                        1, Q_COMBO, "🔥", "手感火熱：達成 3 題連勝 Combo",
                        prefs.getInt(KEY_DAILY_BEST_COMBO, 0), 3, 20, (mask & 2) != 0));
            } else {
                list.add(new DailyQuest(
                        1, Q_PATS, "🐾", "陪伴互動：拍拍 EE 寵物 3 次",
                        prefs.getInt(KEY_DAILY_PATS, 0), 3, 15, (mask & 2) != 0));
            }

            // Slot 2: Rotates across study time / checklist / mistake capture or note
            int mod = dayOfYear % 3;
            if (mod == 0) {
                list.add(new DailyQuest(
                        2, Q_MINUTES, "⏱️", "專注時刻：今日學習滿 3 分鐘",
                        stats.todayMinutes, 3, 20, (mask & 4) != 0));
            } else if (mod == 1) {
                list.add(new DailyQuest(
                        2, Q_CHECKLIST, "✅", "考前進度：勾選完成 1 項複習清單",
                        prefs.getInt(KEY_DAILY_CHECKLIST, 0), 1, 20, (mask & 4) != 0));
            } else {
                list.add(new DailyQuest(
                        2, Q_NOTES_PHOTO, "📸", "整理重點：存 1 張錯題截圖或便利貼",
                        prefs.getInt(KEY_DAILY_NOTES_OR_PHOTOS, 0), 1, 20, (mask & 4) != 0));
            }

            return list;
        }
    }

    public static boolean isAllClearBonusClaimed(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return false;
            ensureInitialized(ctx);
            int mask = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_CLAIMED_QUEST_MASK, 0);
            return (mask & 8) != 0;
        }
    }

    public static boolean isAllClearBonusClaimable(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null || isAllClearBonusClaimed(ctx)) return false;
            List<DailyQuest> quests = getDailyQuests(ctx);
            if (quests.isEmpty()) return false;
            for (DailyQuest q : quests) {
                if (!q.isCompleted()) return false;
            }
            return true;
        }
    }

    public static int countClaimableQuestRewards(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            int count = 0;
            for (DailyQuest q : getDailyQuests(ctx)) {
                if (q.isClaimable()) count++;
            }
            if (isAllClearBonusClaimable(ctx)) count++;
            return count;
        }
    }

    public static boolean claimQuestReward(Context ctx, int slotIndex) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null || slotIndex < 0 || slotIndex > 2) return false;
            ensureInitialized(ctx);
            List<DailyQuest> quests = getDailyQuests(ctx);
            DailyQuest target = quests.get(slotIndex);
            if (!target.isClaimable()) return false;

            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int mask = prefs.getInt(KEY_CLAIMED_QUEST_MASK, 0);
            int bit = 1 << slotIndex;
            prefs.edit()
                    .putInt(KEY_CLAIMED_QUEST_MASK, mask | bit)
                    .apply();

            EEPetManager.rewardStudyMilestone(ctx, target.expReward, 12);
            FunArcadeManager.addCoins(ctx, 15);
            evaluateAndUnlockAchievements(ctx);
            return true;
        }
    }

    public static boolean claimAllClearBonus(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null || !isAllClearBonusClaimable(ctx)) return false;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int mask = prefs.getInt(KEY_CLAIMED_QUEST_MASK, 0);
            int tickets = Math.max(0, prefs.getInt(KEY_GACHA_TICKETS, 0));
            int nextTickets = (int) Math.min(99_999L, (long) tickets + 1L);
            prefs.edit()
                    .putInt(KEY_CLAIMED_QUEST_MASK, mask | 8)
                    .putInt(KEY_GACHA_TICKETS, nextTickets)
                    .apply();
            EEPetManager.rewardStudyMilestone(ctx, 30, 20);
            FunArcadeManager.addCoins(ctx, 40);
            evaluateAndUnlockAchievements(ctx);
            return true;
        }
    }

    // ==================== Lightning Blind Box Gacha ====================

    public static int getGachaTickets(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return 0;
            ensureInitialized(ctx);
            return Math.max(0, ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_GACHA_TICKETS, 0));
        }
    }

    public static void grantGachaTickets(Context ctx, int delta) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null || delta <= 0) return;
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int cur = Math.max(0, prefs.getInt(KEY_GACHA_TICKETS, 0));
            int next = (int) Math.min(99_999L, (long) cur + (long) delta);
            prefs.edit().putInt(KEY_GACHA_TICKETS, next).apply();
        }
    }

    public static Set<String> getUnlockedLootIds(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return Collections.emptySet();
            return loadStringSet(ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE), KEY_UNLOCKED_LOOT_JSON);
        }
    }

    public static int getUnlockedLootCount(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            return getUnlockedLootIds(ctx).size();
        }
    }

    public static boolean canOpenBlindBox(Context ctx) {
        return canOpenBlindBoxCount(ctx, 1);
    }

    public static boolean canOpenBlindBoxCount(Context ctx, int count) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null || count < 1) return false;
            return EEPetManager.isAdminSession(ctx) || getGachaTickets(ctx) >= count;
        }
    }

    public static GachaDrawResult openBlindBox(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            MultiGachaResult multi = openBlindBoxMulti(ctx, 1);
            if (!multi.success || multi.rolls.isEmpty()) {
                return new GachaDrawResult(false, OUTCOME_FAILED, null, "", 0, multi.remainingTickets,
                        Collections.emptyList());
            }
            GachaRoll first = multi.rolls.get(0);
            return new GachaDrawResult(true, first.outcome, first.item, first.missHeadline,
                    multi.totalBonusExp, multi.remainingTickets, multi.newlyUnlockedBadges);
        }
    }

    /**
     * Executes 1 to 10 consecutive blind-box pulls atomically:
     * - Consumes `safeCount` tickets (or 0 for logged-in website administrators in unlimited mode)
     * - Updates owned cosmetics immediately between pulls so duplicate rolls inside one batch
     *   are accurately marked as DUPLICATE (+12 EXP)
     * - Awards combined EXP & pet charge and selects the rarest pulled highlight item for live preview
     */
    public static MultiGachaResult openBlindBoxMulti(Context ctx, int count) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) {
                return new MultiGachaResult(false, 0, Collections.emptyList(),
                        0, 0, 0, 0, null, false, 0, Collections.emptyList());
            }
            ensureInitialized(ctx);
            int safeCount = Math.max(1, Math.min(10, count));
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            boolean adminUnlimited = EEPetManager.isAdminSession(ctx);
            int tickets = prefs.getInt(KEY_GACHA_TICKETS, 0);
            if (!adminUnlimited && tickets < safeCount) {
                return new MultiGachaResult(false, safeCount, Collections.emptyList(),
                        0, 0, 0, 0, null, false, tickets, Collections.emptyList());
            }

            Set<String> owned = loadStringSet(prefs, KEY_UNLOCKED_LOOT_JSON);
            List<GachaRoll> rolls = rollGachaMulti(owned, safeCount, RANDOM);

            int newCount = 0;
            int dupCount = 0;
            int missCount = 0;
            int totalExp = 0;
            int totalCharge = 0;
            LootItem bestNew = null;
            LootItem bestDup = null;

            for (GachaRoll roll : rolls) {
                if (roll.outcome == OUTCOME_NEW_ITEM && roll.item != null) {
                    owned.add(roll.item.id);
                    newCount++;
                    totalExp += 15;
                    totalCharge += 15;
                    if (bestNew == null || rarityRank(roll.item) > rarityRank(bestNew)) {
                        bestNew = roll.item;
                    }
                } else if (roll.outcome == OUTCOME_DUPLICATE && roll.item != null) {
                    dupCount++;
                    totalExp += 12;
                    totalCharge += 10;
                    if (bestDup == null || rarityRank(roll.item) > rarityRank(bestDup)) {
                        bestDup = roll.item;
                    }
                } else {
                    missCount++;
                    totalExp += 5;
                    totalCharge += 6;
                }
            }

            int opens = prefs.getInt(KEY_GACHA_OPENS, 0) + safeCount;
            int nextTickets = adminUnlimited ? tickets : Math.max(0, tickets - safeCount);

            SharedPreferences.Editor ed = prefs.edit()
                    .putInt(KEY_GACHA_TICKETS, nextTickets)
                    .putInt(KEY_GACHA_OPENS, opens);
            if (newCount > 0) {
                ed.putString(KEY_UNLOCKED_LOOT_JSON, toJsonArrayString(owned));
            }
            ed.apply();

            if (dupCount > 0) {
                PetPowerupManager.addQuantumShardsLocked(ctx, dupCount);
            }

            EEPetManager.rewardStudyMilestone(ctx, totalExp, Math.min(EEPetManager.MAX_BONUS_CHARGE, totalCharge));
            List<BadgeDef> newly = evaluateAndUnlockAchievements(ctx);
            CloudSyncManager.scheduleAutoUpload(ctx);

            LootItem highlight = (bestNew != null) ? bestNew : bestDup;
            boolean highlightIsNew = (bestNew != null);

            return new MultiGachaResult(
                    true, safeCount, rolls,
                    newCount, dupCount, missCount, totalExp,
                    highlight, highlightIsNew,
                    nextTickets, newly
            );
        }
    }

    public static LootItem findLootBySlotAndStyle(int slotType, int styleIndex) {
        for (LootItem item : BLIND_BOX_POOL) {
            if (item.slotType == slotType && item.styleIndex == styleIndex) {
                return item;
            }
        }
        return null;
    }

    public static boolean isLootOwned(Context ctx, String lootId) {
        if (ctx == null || lootId == null) return false;
        return getUnlockedLootIds(ctx).contains(lootId);
    }

    public static int getActiveGachaPoolCount() {
        int count = 0;
        for (LootItem item : BLIND_BOX_POOL) {
            if (item.inGachaPool) count++;
        }
        return count;
    }

    public static int getUnlockedActivePoolCount(Context ctx) {
        Set<String> owned = getUnlockedLootIds(ctx);
        int count = 0;
        for (LootItem item : BLIND_BOX_POOL) {
            if (item.inGachaPool && owned.contains(item.id)) count++;
        }
        return count;
    }

    /**
     * Atomically grants a loot item directly (caller must already hold EEPetManager.STATE_LOCK).
     * Returns true if newly added, false if already owned or invalid.
     */
    static boolean unlockLootItemDirectlyLocked(Context ctx, String lootId) {
        if (ctx == null || lootId == null || findLootById(lootId) == null) return false;
        ensureInitialized(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Set<String> owned = loadStringSet(prefs, KEY_UNLOCKED_LOOT_JSON);
        if (owned.contains(lootId)) return false;
        owned.add(lootId);
        prefs.edit().putString(KEY_UNLOCKED_LOOT_JSON, toJsonArrayString(owned)).apply();
        return true;
    }

    public static boolean isBackdropUnlocked(Context ctx, int backdropId, int petLevel) {
        if (backdropId <= 0) return true;
        int reqLevel = EEPetManager.backdropUnlockLevel(backdropId);
        if (reqLevel > 0) {
            return petLevel >= reqLevel;
        }
        LootItem loot = findLootBySlotAndStyle(SLOT_BACKDROP, backdropId);
        return loot != null && isLootOwned(ctx, loot.id);
    }

    public static boolean isHeadUnlocked(Context ctx, int headStyle, int petLevel) {
        if (headStyle <= 1) return true;
        if (headStyle < EEPetManager.HEAD_UNLOCK_LEVELS.length
                && EEPetManager.HEAD_UNLOCK_LEVELS[headStyle] > 0) {
            return petLevel >= EEPetManager.HEAD_UNLOCK_LEVELS[headStyle];
        }
        LootItem loot = findLootBySlotAndStyle(SLOT_HEAD, headStyle);
        return loot != null && isLootOwned(ctx, loot.id);
    }

    public static boolean isBackUnlocked(Context ctx, int backStyle, int petLevel) {
        if (backStyle <= 1) return true;
        if (backStyle < EEPetManager.BACK_UNLOCK_LEVELS.length
                && EEPetManager.BACK_UNLOCK_LEVELS[backStyle] > 0) {
            return petLevel >= EEPetManager.BACK_UNLOCK_LEVELS[backStyle];
        }
        LootItem loot = findLootBySlotAndStyle(SLOT_BACK, backStyle);
        return loot != null && isLootOwned(ctx, loot.id);
    }

    public static boolean isColorThemeUnlocked(Context ctx, int colorTheme) {
        if (colorTheme <= 5) return true;
        LootItem loot = findLootBySlotAndStyle(SLOT_COLOR, colorTheme);
        return loot != null && isLootOwned(ctx, loot.id);
    }

    /**
     * Immediately equips a freshly won blind-box cosmetic on the user's EE Pet.
     */
    public static void equipLootItem(Context ctx, LootItem item) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null || item == null) return;
            EEPetManager.PetState pet = EEPetManager.getState(ctx);
            EEPetManager.PetAppearance ap = pet.appearance;
            int color = ap.colorTheme;
            int bg = ap.backgroundStyle;
            int head = ap.headStyle;
            int back = ap.backStyle;

            switch (item.slotType) {
                case SLOT_HEAD:
                    head = item.styleIndex;
                    break;
                case SLOT_BACK:
                    back = item.styleIndex;
                    break;
                case SLOT_BACKDROP:
                    bg = item.styleIndex;
                    break;
                case SLOT_COLOR:
                    color = item.styleIndex;
                    break;
            }
            EEPetManager.saveAppearance(ctx, color, ap.bodyStyle, ap.eyeStyle, ap.accessoryStyle,
                    ap.equippedFormLv, bg, head, back);
        }
    }

    // ==================== Achievement Badges & Titles ====================

    public static Set<String> getUnlockedBadgeIds(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return Collections.emptySet();
            return loadStringSet(ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE), KEY_UNLOCKED_BADGES_JSON);
        }
    }

    public static List<BadgeDef> evaluateAndUnlockAchievements(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return Collections.emptyList();
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            List<BadgeDef> newly = new ArrayList<>();

            StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(ctx);
            EEPetManager.PetState pet = EEPetManager.getState(ctx);
            int totalAns = prefs.getInt(KEY_TOTAL_ANSWERED, 0);
            int bestCombo = prefs.getInt(KEY_BEST_COMBO, 0);
            int scratchUses = prefs.getInt(KEY_SCRATCHPAD_USES, 0);
            int captures = Math.max(prefs.getInt(KEY_MISTAKE_CAPTURES, 0),
                    StudyHubStore.loadPhotos(ctx).size());
            int checklistDone = prefs.getInt(KEY_CHECKLIST_COMPLETED, 0);
            int actualDoneInList = 0;
            for (StudyHubStore.ChecklistItem c : StudyHubStore.loadChecklist(ctx)) {
                if (c.done) actualDoneInList++;
            }
            checklistDone = Math.max(checklistDone, actualDoneInList);
            int gachaOpens = prefs.getInt(KEY_GACHA_OPENS, 0);

            Set<String> ownedLoot = loadStringSet(prefs, KEY_UNLOCKED_LOOT_JSON);
            boolean hasXmasItem = false;
            for (LootItem item : BLIND_BOX_POOL) {
                if (item.rarity == RARITY_XMAS && ownedLoot.contains(item.id)) {
                    hasXmasItem = true;
                    break;
                }
            }

            if (totalAns >= 1) maybeUnlockBadge(prefs, "first_spark", newly);
            if (stats.bestStreak >= 3) maybeUnlockBadge(prefs, "streak_3", newly);
            if (stats.bestStreak >= 7) maybeUnlockBadge(prefs, "streak_7", newly);
            if (bestCombo >= 5) maybeUnlockBadge(prefs, "combo_5", newly);
            if (bestCombo >= 10) maybeUnlockBadge(prefs, "combo_10", newly);
            if (scratchUses >= 5) maybeUnlockBadge(prefs, "scratch_master", newly);
            if (captures >= 3) maybeUnlockBadge(prefs, "mistake_hunter", newly);
            if (checklistDone >= 5) maybeUnlockBadge(prefs, "checklist_pro", newly);
            if (gachaOpens >= 3) maybeUnlockBadge(prefs, "gacha_lucky", newly);
            if (hasXmasItem) maybeUnlockBadge(prefs, "xmas_spirit", newly);
            if (pet.level >= 5) maybeUnlockBadge(prefs, "pet_lv5", newly);
            if (pet.level >= 10) maybeUnlockBadge(prefs, "pet_lv10", newly);
            if (pet.level >= 15) maybeUnlockBadge(prefs, "pet_lv15", newly);

            // Auto-equip first unlocked title if user has none equipped yet
            String equipped = prefs.getString(KEY_EQUIPPED_TITLE_BADGE, "");
            if ((equipped == null || equipped.isEmpty()) && !newly.isEmpty()) {
                prefs.edit().putString(KEY_EQUIPPED_TITLE_BADGE, newly.get(0).id).apply();
            }
            return newly;
        }
    }

    private static void maybeUnlockBadge(SharedPreferences prefs, String badgeId, List<BadgeDef> newly) {
        Set<String> set = loadStringSet(prefs, KEY_UNLOCKED_BADGES_JSON);
        if (set.contains(badgeId)) return;
        BadgeDef def = findBadgeById(badgeId);
        if (def == null) return;
        set.add(badgeId);
        prefs.edit().putString(KEY_UNLOCKED_BADGES_JSON, toJsonArrayString(set)).apply();
        newly.add(def);
    }

    /** Caller must already hold EEPetManager.STATE_LOCK. Directly unlocks a badge by ID (e.g. World Boss / Redeem Code). */
    static boolean unlockBadgeDirectlyLocked(Context ctx, String badgeId) {
        if (ctx == null || badgeId == null || findBadgeById(badgeId) == null) return false;
        ensureInitialized(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Set<String> set = loadStringSet(prefs, KEY_UNLOCKED_BADGES_JSON);
        if (set.contains(badgeId)) return false;
        set.add(badgeId);
        SharedPreferences.Editor ed = prefs.edit().putString(KEY_UNLOCKED_BADGES_JSON, toJsonArrayString(set));
        String eq = prefs.getString(KEY_EQUIPPED_TITLE_BADGE, "");
        if (eq == null || eq.isEmpty()) {
            ed.putString(KEY_EQUIPPED_TITLE_BADGE, badgeId);
        }
        ed.apply();
        return true;
    }

    public static BadgeDef findBadgeById(String badgeId) {
        if (badgeId == null) return null;
        for (BadgeDef b : BADGES) {
            if (b.id.equals(badgeId)) return b;
        }
        return null;
    }

    public static String getEquippedTitleBadgeId(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return "";
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_EQUIPPED_TITLE_BADGE, "");
        }
    }

    public static BadgeDef getEquippedTitleBadge(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            String id = getEquippedTitleBadgeId(ctx);
            if (id == null || id.isEmpty()) return null;
            if (!getUnlockedBadgeIds(ctx).contains(id)) return null;
            return findBadgeById(id);
        }
    }

    public static String getEquippedTitleLabel(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            BadgeDef b = getEquippedTitleBadge(ctx);
            return b != null ? (b.icon + " " + b.titleReward) : "";
        }
    }

    public static boolean setEquippedTitleBadge(Context ctx, String badgeId) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return false;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            if (badgeId == null || badgeId.isEmpty()) {
                prefs.edit().putString(KEY_EQUIPPED_TITLE_BADGE, "").apply();
                return true;
            }
            if (!getUnlockedBadgeIds(ctx).contains(badgeId)) return false;
            prefs.edit().putString(KEY_EQUIPPED_TITLE_BADGE, badgeId).apply();
            return true;
        }
    }

    static String getUnlockedBadgesSummaryJson(Context ctx) {
        if (ctx == null) return "[]";
        List<String> sorted = new ArrayList<>(getUnlockedBadgeIds(ctx));
        Collections.sort(sorted);
        JSONArray arr = new JSONArray();
        for (String id : sorted) arr.put(id);
        return arr.toString();
    }

    static String getUnlockedLootSummaryJson(Context ctx) {
        if (ctx == null) return "[]";
        List<String> sorted = new ArrayList<>(getUnlockedLootIds(ctx));
        Collections.sort(sorted);
        JSONArray arr = new JSONArray();
        for (String id : sorted) arr.put(id);
        return arr.toString();
    }

    /**
     * Applies achievements, accessories/loot, and gacha ticket overrides edited in Google Sheets AppCloudData.
     * Supports "ALL" to unlock all badges/loot items at once, or a JSON array of valid IDs (e.g. ["first_spark"]).
     */
    static void applySheetOverride(Context ctx, int gachaTickets, String unlockedBadgesJson, String unlockedLootJson) {
        if (ctx == null) return;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor ed = prefs.edit();
            if (gachaTickets >= 0) {
                ed.putInt(KEY_GACHA_TICKETS, Math.max(0, Math.min(9999, gachaTickets)));
            }
            if (unlockedBadgesJson != null && !unlockedBadgesJson.trim().isEmpty()) {
                String trimmed = unlockedBadgesJson.trim();
                Set<String> validBadgeIds = new HashSet<>();
                for (BadgeDef b : BADGES) validBadgeIds.add(b.id);
                if ("ALL".equalsIgnoreCase(trimmed)) {
                    ed.putString(KEY_UNLOCKED_BADGES_JSON, toJsonArrayString(validBadgeIds));
                } else {
                    try {
                        JSONArray arr = new JSONArray(trimmed);
                        Set<String> next = new HashSet<>();
                        for (int i = 0; i < arr.length(); i++) {
                            String id = arr.optString(i, "").trim();
                            if (validBadgeIds.contains(id)) next.add(id);
                        }
                        ed.putString(KEY_UNLOCKED_BADGES_JSON, toJsonArrayString(next));
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (unlockedLootJson != null && !unlockedLootJson.trim().isEmpty()) {
                String trimmed = unlockedLootJson.trim();
                Set<String> validLootIds = new HashSet<>();
                for (LootItem item : BLIND_BOX_POOL) validLootIds.add(item.id);
                if ("ALL".equalsIgnoreCase(trimmed)) {
                    ed.putString(KEY_UNLOCKED_LOOT_JSON, toJsonArrayString(validLootIds));
                } else {
                    try {
                        JSONArray arr = new JSONArray(trimmed);
                        Set<String> next = new HashSet<>();
                        for (int i = 0; i < arr.length(); i++) {
                            String id = arr.optString(i, "").trim();
                            if (validLootIds.contains(id)) next.add(id);
                        }
                        ed.putString(KEY_UNLOCKED_LOOT_JSON, toJsonArrayString(next));
                    } catch (Throwable ignored) {
                    }
                }
            }
            ed.commit();
        }
    }

    // ==================== Internal Helpers ====================

    private static Set<String> loadStringSet(SharedPreferences prefs, String key) {
        Set<String> out = new HashSet<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (!s.isEmpty()) out.add(s);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String toJsonArrayString(Set<String> set) {
        JSONArray arr = new JSONArray();
        for (String s : set) {
            arr.put(s);
        }
        return arr.toString();
    }

    private static String todayDateKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().getTime());
    }
}
