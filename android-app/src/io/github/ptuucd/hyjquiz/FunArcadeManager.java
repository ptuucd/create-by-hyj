package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.GregorianCalendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.TimeZone;

/**
 * Unified v1.7.1 Fun Arcade & Progression Engine (synchronized on EEPetManager.STATE_LOCK):
 * 1. ⚡ Energy Coins economy (earned via quizzes, quests, boss kills, wheel, daily fortune)
 * 2. 🏮 Daily EE Exam Fortune Slip (16 fortunes across 4 tiers + short widget motto)
 * 3. 🎡 Daily Lucky Spin Wheel (8 slices, unlocks 4 rare Home Screen Widget skins!)
 * 4. 🍬 Pet Snack Shop & Feeding (5 virtual treats with anti-spam daily EXP cap & boss crit buff)
 * 5. ⚔️ Weekly EE Boss Raid (6 rotating bosses, anti-spam cooldown/cap, crit buff, tier scaling)
 * 6. 🏠 EE Pet Secret Room Decor (6 toggleable interactive Canvas furniture pieces)
 * 7. 🎨 Home Screen Widget 5 Skins + Live Animated Pet toggle + Fortune ticker toggle
 *
 * Locking invariant: HYJHomeWidgetProvider.requestUpdate(ctx) is NEVER invoked while holding
 * EEPetManager.STATE_LOCK, preventing lock contention across Binder IPC.
 */
public final class FunArcadeManager {

    static final String PREFS_NAME = "hyj_fun_arcade_prefs";

    private static final String KEY_WELCOME_COINS_V170 = "welcome_coins_v170";
    private static final String KEY_COINS = "energy_coins";
    private static final String KEY_QUIZ_COIN_DATE = "quiz_coin_date";
    private static final String KEY_QUIZ_COIN_EARNED = "quiz_coin_earned";
    private static final String KEY_QUIZ_ARCADE_LAST_MS = "quiz_arcade_last_ms";
    private static final String KEY_QUIZ_BOSS_DMG_DATE = "quiz_boss_dmg_date";
    private static final String KEY_QUIZ_BOSS_DMG_DEALT = "quiz_boss_dmg_dealt";

    private static final String KEY_FORTUNE_DATE = "fortune_date";
    private static final String KEY_FORTUNE_INDEX = "fortune_index";
    private static final String KEY_FORTUNE_TOTAL_DRAWS = "fortune_total_draws";

    private static final String KEY_WHEEL_DATE = "wheel_spin_date";
    private static final String KEY_WHEEL_TOTAL_SPINS = "wheel_total_spins";

    private static final String KEY_SNACK_EXP_DATE = "snack_exp_date";
    private static final String KEY_SNACK_EXP_USED = "snack_exp_used";
    private static final String KEY_FREE_CANDY_COUNT = "free_candy_count";
    private static final String KEY_BOSS_CRIT_BUFF = "boss_crit_buff_ready";

    private static final String KEY_BOSS_WEEK = "boss_week_key";
    private static final String KEY_BOSS_TIER = "boss_tier";
    private static final String KEY_BOSS_HP = "boss_hp";
    private static final String KEY_BOSS_TOTAL_KILLS = "boss_total_kills";
    private static final String KEY_BOSS_ULT_DATE = "boss_ult_date";
    private static final String KEY_BOSS_ULT_USED = "boss_ult_used";
    private static final String KEY_BOSS_PAID_STRIKE_DATE = "boss_paid_strike_date";
    private static final String KEY_BOSS_PAID_STRIKE_COUNT = "boss_paid_strike_count";

    private static final String KEY_OWNED_DECOR_MASK = "owned_decor_mask";
    private static final String KEY_EQUIPPED_DECOR_MASK = "equipped_decor_mask";

    private static final String KEY_UNLOCKED_WIDGET_SKINS = "unlocked_widget_skins_json";
    private static final String KEY_SELECTED_WIDGET_SKIN = "selected_widget_skin";
    private static final String KEY_WIDGET_ANIM_ENABLED = "widget_anim_enabled";
    private static final String KEY_WIDGET_COMPAT_BITMAP = "widget_compat_bitmap_mode";
    private static final String KEY_WIDGET_SHOW_FORTUNE = "widget_show_fortune";

    public static final int MAX_COINS = 999_999;
    public static final int MAX_DAILY_QUIZ_COINS = 120;
    public static final int MAX_DAILY_QUIZ_BOSS_DMG = 600;
    public static final long QUIZ_ARCADE_COOLDOWN_MS = 4_000L;
    public static final int MAX_DAILY_SNACK_EXP = 150;
    public static final int MAX_DAILY_PAID_BOSS_STRIKES = 3;
    public static final int PAID_BOSS_STRIKE_COST = 20;

    // 6 Room Decor bit flags (can all be equipped together cleanly in non-overlapping stage zones!)
    public static final int DECOR_OSCILLOSCOPE = 1;       // bit 0: Left lab oscilloscope bench
    public static final int DECOR_NEON_SIGN = 1 << 1;     // bit 1: Upper-right glowing EE neon sign
    public static final int DECOR_TROPHY_SHELF = 1 << 2;  // bit 2: Upper-left golden trophy shelf
    public static final int DECOR_XMAS_TREE = 1 << 3;     // bit 3: Right glowing cyber Christmas tree
    public static final int DECOR_ENERGY_CRYSTAL = 1 << 4;// bit 4: Left-back floating plasma crystal
    public static final int DECOR_GAMING_CHAIR = 1 << 5;  // bit 5: Center-back RGB cyber throne chair
    private static final int VALID_DECOR_MASK = 0x3F;

    // 7 Home Screen Widget Skins (0 = default free; 1,3,4,5,6 = active Daily Lucky Spin Wheel; 2 = retired Xmas Legacy Shop)
    public static final int WIDGET_SKIN_CYBER = 0;
    public static final int WIDGET_SKIN_DAYLIGHT = 1;
    public static final int WIDGET_SKIN_XMAS = 2;
    public static final int WIDGET_SKIN_SAKURA = 3;
    public static final int WIDGET_SKIN_GOLD = 4;
    public static final int WIDGET_SKIN_NY27_OBSIDIAN = 5;
    public static final int WIDGET_SKIN_NY27_LANTERN = 6;

    private static final Random RANDOM = new Random();

    // ==================== Data Models ====================

    public static final class FortuneDef {
        public final int id;
        public final String tierBadge;
        public final String accentHex;
        public final String headline;
        public final String poem;
        public final String luckyAdvice;
        public final String widgetQuote;

        FortuneDef(int id, String tierBadge, String accentHex, String headline,
                   String poem, String luckyAdvice, String widgetQuote) {
            this.id = id;
            this.tierBadge = tierBadge;
            this.accentHex = accentHex;
            this.headline = headline;
            this.poem = poem;
            this.luckyAdvice = luckyAdvice;
            this.widgetQuote = widgetQuote;
        }
    }

    public static final class FortuneDrawResult {
        public final FortuneDef fortune;
        public final boolean newlyDrawnToday;
        public final int bonusCoins;
        public final int bonusExp;

        FortuneDrawResult(FortuneDef fortune, boolean newlyDrawnToday, int bonusCoins, int bonusExp) {
            this.fortune = fortune;
            this.newlyDrawnToday = newlyDrawnToday;
            this.bonusCoins = bonusCoins;
            this.bonusExp = bonusExp;
        }
    }

    public static final class WheelSlice {
        public final int index;
        public final String shortLabel;
        public final String fullTitle;
        public final String colorHex;
        public final int weight;

        WheelSlice(int index, String shortLabel, String fullTitle, String colorHex, int weight) {
            this.index = index;
            this.shortLabel = shortLabel;
            this.fullTitle = fullTitle;
            this.colorHex = colorHex;
            this.weight = weight;
        }
    }

    public static final class WheelSpinResult {
        public final boolean success;
        public final int sliceIndex;
        public final WheelSlice slice;
        public final String headline;
        public final String detail;
        public final int unlockedWidgetSkinId; // -1 if none
        public final int coinsDelta;
        public final int expDelta;
        public final int ticketsDelta;

        WheelSpinResult(boolean success, int sliceIndex, WheelSlice slice,
                        String headline, String detail, int unlockedWidgetSkinId,
                        int coinsDelta, int expDelta, int ticketsDelta) {
            this.success = success;
            this.sliceIndex = sliceIndex;
            this.slice = slice;
            this.headline = headline;
            this.detail = detail;
            this.unlockedWidgetSkinId = unlockedWidgetSkinId;
            this.coinsDelta = coinsDelta;
            this.expDelta = expDelta;
            this.ticketsDelta = ticketsDelta;
        }
    }

    public static final class SnackDef {
        public final int id;
        public final String emoji;
        public final String name;
        public final String desc;
        public final int coinCost;
        public final int expGain;
        public final int chargeGain;
        public final boolean grantsBossCrit;
        public final String petQuote;

        SnackDef(int id, String emoji, String name, String desc, int coinCost,
                 int expGain, int chargeGain, boolean grantsBossCrit, String petQuote) {
            this.id = id;
            this.emoji = emoji;
            this.name = name;
            this.desc = desc;
            this.coinCost = coinCost;
            this.expGain = expGain;
            this.chargeGain = chargeGain;
            this.grantsBossCrit = grantsBossCrit;
            this.petQuote = petQuote;
        }
    }

    public static final class FeedResult {
        public final boolean success;
        public final String message;
        public final int expAwarded;
        public final boolean leveledUp;
        public final boolean usedFreeItem;
        public final int remainingCoins;

        FeedResult(boolean success, String message, int expAwarded, boolean leveledUp,
                   boolean usedFreeItem, int remainingCoins) {
            this.success = success;
            this.message = message;
            this.expAwarded = expAwarded;
            this.leveledUp = leveledUp;
            this.usedFreeItem = usedFreeItem;
            this.remainingCoins = remainingCoins;
        }
    }

    public static final class BossDef {
        public final int id;
        public final String emoji;
        public final String name;
        public final String subtitle;
        public final String accentHex;
        public final int baseHp;

        BossDef(int id, String emoji, String name, String subtitle, String accentHex, int baseHp) {
            this.id = id;
            this.emoji = emoji;
            this.name = name;
            this.subtitle = subtitle;
            this.accentHex = accentHex;
            this.baseHp = baseHp;
        }
    }

    public static final class BossState {
        public final BossDef boss;
        public final int tier;
        public final int currentHp;
        public final int maxHp;
        public final int totalKills;
        public final boolean dailyUltAvailable;
        public final int remainingPaidStrikes;
        public final boolean critBuffReady;

        BossState(BossDef boss, int tier, int currentHp, int maxHp, int totalKills,
                  boolean dailyUltAvailable, int remainingPaidStrikes, boolean critBuffReady) {
            this.boss = boss;
            this.tier = tier;
            this.currentHp = currentHp;
            this.maxHp = maxHp;
            this.totalKills = totalKills;
            this.dailyUltAvailable = dailyUltAvailable;
            this.remainingPaidStrikes = remainingPaidStrikes;
            this.critBuffReady = critBuffReady;
        }
    }

    public static final class BossAttackResult {
        public final int damage;
        public final boolean critical;
        public final boolean defeated;
        public final int rewardCoins;
        public final int rewardExp;
        public final int rewardTickets;
        public final BossState afterState;
        public final String summaryText;

        BossAttackResult(int damage, boolean critical, boolean defeated,
                         int rewardCoins, int rewardExp, int rewardTickets,
                         BossState afterState, String summaryText) {
            this.damage = damage;
            this.critical = critical;
            this.defeated = defeated;
            this.rewardCoins = rewardCoins;
            this.rewardExp = rewardExp;
            this.rewardTickets = rewardTickets;
            this.afterState = afterState;
            this.summaryText = summaryText;
        }
    }

    public static final class RoomDecorDef {
        public final int bitFlag;
        public final String emoji;
        public final String name;
        public final String zoneLabel;
        public final String desc;
        public final int coinCost;
        public final boolean inPermanentShop;
        public final String seriesTag;
        public final int legacyShopPriceCoins;

        RoomDecorDef(int bitFlag, String emoji, String name, String zoneLabel, String desc, int coinCost) {
            this(bitFlag, emoji, name, zoneLabel, desc, coinCost, true, "", 0);
        }

        RoomDecorDef(int bitFlag, String emoji, String name, String zoneLabel, String desc, int coinCost,
                     boolean inPermanentShop, String seriesTag, int legacyShopPriceCoins) {
            this.bitFlag = bitFlag;
            this.emoji = emoji;
            this.name = name;
            this.zoneLabel = zoneLabel;
            this.desc = desc;
            this.coinCost = coinCost;
            this.inPermanentShop = inPermanentShop;
            this.seriesTag = seriesTag != null ? seriesTag : "";
            this.legacyShopPriceCoins = Math.max(0, legacyShopPriceCoins);
        }

        public boolean isLegacyShopItem() {
            return !inPermanentShop && legacyShopPriceCoins > 0;
        }

        public String seriesLabel() {
            if (GamificationManager.SERIES_XMAS_2026.equals(seriesTag)) return "🎄 2026 聖誕限定";
            if (GamificationManager.SERIES_NY_2027.equals(seriesTag)) return "🎆 2027 曜黑赤金";
            return "";
        }
    }

    public static final class WidgetSkinDef {
        public final int id;
        public final String emoji;
        public final String name;
        public final String rarityLabel;
        public final String previewHex;
        public final String desc;
        public final boolean wheelExclusive;
        public final boolean inWheelPool;
        public final String seriesTag;
        public final int legacyShopPriceCoins;

        WidgetSkinDef(int id, String emoji, String name, String rarityLabel,
                      String previewHex, String desc, boolean wheelExclusive) {
            this(id, emoji, name, rarityLabel, previewHex, desc, wheelExclusive, wheelExclusive, "", 0);
        }

        WidgetSkinDef(int id, String emoji, String name, String rarityLabel,
                      String previewHex, String desc, boolean wheelExclusive,
                      boolean inWheelPool, String seriesTag, int legacyShopPriceCoins) {
            this.id = id;
            this.emoji = emoji;
            this.name = name;
            this.rarityLabel = rarityLabel;
            this.previewHex = previewHex;
            this.desc = desc;
            this.wheelExclusive = wheelExclusive;
            this.inWheelPool = inWheelPool;
            this.seriesTag = seriesTag != null ? seriesTag : "";
            this.legacyShopPriceCoins = Math.max(0, legacyShopPriceCoins);
        }

        public boolean isLegacyShopItem() {
            return !inWheelPool && legacyShopPriceCoins > 0;
        }

        public String seriesLabel() {
            if (GamificationManager.SERIES_XMAS_2026.equals(seriesTag)) return "🎄 2026 聖誕限定";
            if (GamificationManager.SERIES_NY_2027.equals(seriesTag)) return "🎆 2027 曜黑赤金";
            return "";
        }
    }

    public static final class LegacyPurchaseResult {
        public final boolean success;
        public final boolean alreadyOwned;
        public final int remainingCoins;
        public final String message;

        LegacyPurchaseResult(boolean success, boolean alreadyOwned, int remainingCoins, String message) {
            this.success = success;
            this.alreadyOwned = alreadyOwned;
            this.remainingCoins = remainingCoins;
            this.message = message != null ? message : "";
        }
    }

    // ==================== Static Catalogs ====================

    public static final FortuneDef[] FORTUNES = {
            new FortuneDef(0, "⚡ 上上大吉", "#F59E0B", "電路全通・手寫全對",
                    "高壓靈感直流腦海，計算題行雲流水零粗心，考卷寫完還有餘裕檢查兩遍！",
                    "宜：直接挑戰一回合刷題衝連勝", "上上大吉・電路全通零粗心"),
            new FortuneDef(1, "⚡ 上上大吉", "#F59E0B", "卡諾圖一眼秒化簡",
                    "所有相鄰項自動在你眼前發光，化簡一步到位，連陷阱選項都被你輕鬆看穿。",
                    "宜：把易錯觀念收進錯題圖庫", "上上大吉・卡諾圖一眼秒解"),
            new FortuneDef(2, "⚡ 上上大吉", "#F59E0B", "考神附體・猜題全中",
                    "昨晚瞄過一眼的冷門重點居然堂堂正正出現在考卷上，嘴角忍不住微微上揚。",
                    "宜：多翻 3 則考前便利貼", "上上大吉・複習重點精準命中"),
            new FortuneDef(3, "⚡ 上上大吉", "#F59E0B", "滿格電能・學霸降臨",
                    "今日專注力拉滿 100%，效率直接翻倍，別人算十分鐘的題目你三分鐘收工。",
                    "宜：一口氣清空今日複習清單", "上上大吉・今日專注力 100%"),
            new FortuneDef(4, "✨ 大吉", "#10B981", "戴維寧等效一擊即中",
                    "複雜電路在你手裡瞬間簡化，拆題思路清晰無比，今天刷題手感特別順！",
                    "宜：拉出草稿板畫個完整算式", "大吉・複雜難題一擊即破"),
            new FortuneDef(5, "✨ 大吉", "#10B981", "正負號守護神保佑",
                    "平常最容易漏掉的負號與單位換算，今天通通逃不過你的火眼金睛！",
                    "宜：穩紮穩打完成 5 題連勝", "大吉・單位正負號零失誤"),
            new FortuneDef(6, "✨ 大吉", "#10B981", "神隊友筆記助攻",
                    "考前跟同學互相切磋一題，意外補齊自己漏掉的關鍵盲點，雙雙拿高分！",
                    "宜：分享一張手寫算式跟同學討論", "大吉・切磋討論補齊盲點"),
            new FortuneDef(7, "✨ 大吉", "#10B981", "歐姆定律閃電速通",
                    "公式記憶超牢固，看到題目關鍵字就能反射性聯想到正確解法。",
                    "宜：趁手感正好去討伐每週魔王", "大吉・手感火熱速通魔王"),
            new FortuneDef(8, "🍀 中吉", "#38BDF8", "出門前想起帶計算機",
                    "差一點就要忘記的重要物品會在關鍵時刻被你想起來，化險為夷穩拿分數。",
                    "宜：檢查段考倒數與考程表", "中吉・細心檢查穩拿高分"),
            new FortuneDef(9, "🍀 中吉", "#38BDF8", "錯題本救你一命",
                    "之前收進圖庫的那幾題魔王題，今天再看一遍竟然豁然開朗，實力默默升級！",
                    "宜：打開圖庫複習 2 張舊錯題", "中吉・複習錯題實力暴增"),
            new FortuneDef(10, "🍀 中吉", "#38BDF8", "穩紮穩打・超常發揮",
                    "不必追求花俏捷徑，照著自己的節奏把基本題全吃下來就贏過一大半人。",
                    "宜：完成 3 項每日任務領抽獎券", "中吉・穩紮穩打超常發揮"),
            new FortuneDef(11, "🍀 中吉", "#38BDF8", "臨陣磨槍・又亮又光",
                    "就算時間緊迫也別慌張，現在開始刷 10 題就是給明天考場上的自己送大禮！",
                    "宜：設定一個晚間自訂刷題提醒", "中吉・現在刷 10 題明天感謝自己"),
            new FortuneDef(12, "🔥 衝刺吉", "#A855F7", "多刷 10 題少錯 3 題",
                    "電寶感應到考卷暗藏陷阱，今天多刷幾題熟悉題型就能完美閃避雷區！",
                    "宜：用螢光筆標出題幹關鍵條件", "衝刺吉・多刷 10 題避開陷阱"),
            new FortuneDef(13, "🔥 衝刺吉", "#A855F7", "放下分心・歐趴 +80%",
                    "專心刷完一輪再滑手機，會發現其實沒想像中難，進度條飛快往前衝！",
                    "宜：餵電寶一顆歐趴糖一起拚", "衝刺吉・專心衝刺歐趴 +80%"),
            new FortuneDef(14, "🔥 衝刺吉", "#A855F7", "小心陷阱・驗算滿分",
                    "看似送分題裡藏著小機關，多花 5 秒驗算一次就能把滿分穩穩鎖進口袋。",
                    "宜：每做完一題先確認題目問的是什麼", "衝刺吉・多驗算 5 秒穩拿滿分"),
            new FortuneDef(15, "🔥 衝刺吉", "#A855F7", "電寶提醒：睡飽更快",
                    "腦袋過熱容易算錯數字！今天提早完成今日目標，充飽睡眠電力明天狀態爆棚。",
                    "宜：完成今日打卡就安心休息", "衝刺吉・充飽電力效率加倍")
    };

    public static final WheelSlice[] WHEEL_SLICES = {
            new WheelSlice(0, "🎨 桌面皮膚", "限定桌面小工具皮膚（轉盤專屬）", "#F59E0B", 15),
            new WheelSlice(1, "⚡ 25 幣", "電能幣 +25", "#2563EB", 20),
            new WheelSlice(2, "🔥 +25 EXP", "EE 寵物經驗 +25", "#EA580C", 16),
            new WheelSlice(3, "🎁 盲盒券", "閃電盲盒抽獎券 ×1", "#7C3AED", 10),
            new WheelSlice(4, "🍬 歐趴糖", "免費考前歐趴糖 ×1", "#EC4899", 13),
            new WheelSlice(5, "⚡ 50 幣", "電能幣 +50", "#0284C7", 10),
            new WheelSlice(6, "🔋 滿電衝刺", "寵物電量 100% 滿載＋15 EXP", "#059669", 10),
            new WheelSlice(7, "👑 超級大獎", "盲盒券 ×1 ＋ 電能幣 +60", "#DC2626", 6)
    };

    public static final SnackDef[] SNACKS = {
            new SnackDef(0, "🍬", "考前歐趴糖", "+15 EXP・電量 +15%", 15, 15, 15, false,
                    "嚼嚼嚼…歐趴之力充滿全身！🍬⚡"),
            new SnackDef(1, "☕", "深夜冰美式", "+22 EXP・電量 +25%", 25, 22, 25, false,
                    "苦中帶電！大腦瞬間超頻 200% ☕⚡"),
            new SnackDef(2, "🧋", "刷題珍奶半糖", "+32 EXP・電量 +30%", 35, 32, 30, false,
                    "珍珠好 Q！再陪你刷 20 題完全沒問題 🧋✨"),
            new SnackDef(3, "🔋", "超導高壓電池", "+48 EXP・電量 +62% 滿載", 50, 48, 62, false,
                    "高壓超導注入！全身電弧全開⚡🔋"),
            new SnackDef(4, "🎂", "滿分慶功蛋糕", "+75 EXP・滿電＋魔王必暴擊 Buff", 80, 75, 62, true,
                    "太豪華了！下次強攻魔王保證觸發超級暴擊！🎂💥")
    };

    public static final BossDef[] WEEKLY_BOSSES = {
            new BossDef(0, "👾", "卡諾圖迷宮巨像", "擅長隱藏相鄰項的邏輯魔像", "#38BDF8", 200),
            new BossDef(1, "🐉", "交流暫態雷龍", "掌控相位角與共振頻率的電龍", "#A855F7", 240),
            new BossDef(2, "🐍", "克希荷夫九頭蛇", "每條迴路都藏著正負號陷阱", "#10B981", 220),
            new BossDef(3, "🤖", "戴維寧黑盒機甲", "唯有算出等效電阻才能擊穿裝甲", "#F43F5E", 260),
            new BossDef(4, "👁️", "運算放大虛短路之眼", "以高增益凝視著每一張考卷", "#F59E0B", 250),
            new BossDef(5, "💀", "段考終極大魔王", "集結全科難題的考前最終試煉", "#EC4899", 280)
    };

    public static final RoomDecorDef[] ROOM_DECORS = {
            new RoomDecorDef(DECOR_OSCILLOSCOPE, "📟", "數位示波器工作台", "左側實驗桌",
                    "在寵物舞台左側擺放發光示波器，即時跳動綠色正弦波！", 40),
            new RoomDecorDef(DECOR_NEON_SIGN, "💡", "EE 霓虹閃電招牌", "右上舞台牆",
                    "掛上專屬賽博霓虹「EE」發光招牌，會跟著節奏閃爍呼吸。", 55),
            new RoomDecorDef(DECOR_XMAS_TREE, "🎄", "霓虹聖誕小樹", "右側前景",
                    "擺上閃爍彩燈與頂部金星的聖誕小樹，陪你溫馨刷題。", 700,
                    false, GamificationManager.SERIES_XMAS_2026, 700),
            new RoomDecorDef(DECOR_TROPHY_SHELF, "🏆", "學霸金盃展示架", "左上榮譽架",
                    "掛上閃亮金盃與星芒獎牌架，展示你的學霸戰績！", 70),
            new RoomDecorDef(DECOR_ENERGY_CRYSTAL, "💎", "超導能量水晶柱", "左側能量塔",
                    "懸浮發光的藍紫超導水晶柱，持續散發星塵電弧。", 90),
            new RoomDecorDef(DECOR_GAMING_CHAIR, "🪑", "賽博 RGB 電競椅", "寵物後方王座",
                    "在電寶身後放上 RGB 流光電競椅，整個實驗室氣場全開！", 110)
    };

    public static final WidgetSkinDef[] WIDGET_SKINS = {
            new WidgetSkinDef(WIDGET_SKIN_CYBER, "🌌", "深空賽博", "預設", "#1E293B",
                    "經典深空靛藍毛玻璃風格，耐看百搭。", false),
            new WidgetSkinDef(WIDGET_SKIN_DAYLIGHT, "☀️", "晨曦純白", "R 轉盤限定", "#F8FAFC",
                    "清爽霜白玻璃質感搭配高對比電藍字色。", true),
            new WidgetSkinDef(WIDGET_SKIN_XMAS, "❄️", "聖誕極地", "🎄 絕版聖誕", "#064E3B",
                    "松林極地翡翠綠＋冰晶雪夜微光邊框。", true,
                    false, GamificationManager.SERIES_XMAS_2026, 900),
            new WidgetSkinDef(WIDGET_SKIN_SAKURA, "🌸", "櫻花極光", "SR 轉盤限定", "#4C1D95",
                    "夢幻紫粉極光漸層玻璃，溫柔又吸睛。", true),
            new WidgetSkinDef(WIDGET_SKIN_GOLD, "👑", "黑金電競", "SSR 轉盤限定", "#18181B",
                    "曜石黑底＋流金尊爵光框，學霸專屬霸氣配色！", true),
            new WidgetSkinDef(WIDGET_SKIN_NY27_OBSIDIAN, "🎆", "曜黑赤金跨年", "🎆 SR 2027 限定", "#121218",
                    "深曜黑玻璃底＋細金邊框與微弱跨年煙火光暈！", true,
                    true, GamificationManager.SERIES_NY_2027, 0),
            new WidgetSkinDef(WIDGET_SKIN_NY27_LANTERN, "🏮", "赤金流光殿", "🎆 SSR 2027 限定", "#2B0C14",
                    "緋紅曜黑漸層＋暖金星芒流光邊框，2027 跨年霸主限定！", true,
                    true, GamificationManager.SERIES_NY_2027, 0)
    };

    private FunArcadeManager() {
    }

    private static int clampAdd(int base, int delta, int maxVal) {
        long sum = (long) Math.max(0, base) + (long) delta;
        if (sum < 0L) return 0;
        if (sum > maxVal) return maxVal;
        return (int) sum;
    }

    // ==================== Initialization & Energy Coins ====================

    public static void ensureInitialized(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            if (!prefs.getBoolean(KEY_WELCOME_COINS_V170, false)) {
                int next = clampAdd(prefs.getInt(KEY_COINS, 0), 40, MAX_COINS);
                prefs.edit()
                        .putBoolean(KEY_WELCOME_COINS_V170, true)
                        .putInt(KEY_COINS, next)
                        .apply();
            }
        }
    }

    public static int getCoins(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return 0;
            ensureInitialized(ctx);
            return Math.max(0, ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_COINS, 0));
        }
    }

    public static int addCoins(Context ctx, int delta) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null || delta <= 0) return getCoins(ctx);
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int next = clampAdd(prefs.getInt(KEY_COINS, 0), delta, MAX_COINS);
            prefs.edit().putInt(KEY_COINS, next).apply();
            return next;
        }
    }

    public static boolean spendCoins(Context ctx, int cost) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null || cost < 0) return false;
            ensureInitialized(ctx);
            return spendCoinsInternalLocked(ctx, cost);
        }
    }

    /** Caller must already hold EEPetManager.STATE_LOCK. */
    static boolean spendCoinsInternalLocked(Context ctx, int cost) {
        if (ctx == null || cost < 0) return false;
        ensureInitialized(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int cur = Math.max(0, prefs.getInt(KEY_COINS, 0));
        if (cur < cost) return false;
        prefs.edit().putInt(KEY_COINS, cur - cost).apply();
        return true;
    }

    /** Caller must already hold EEPetManager.STATE_LOCK. Grants coins without chip multiplier (for exact API rewards). */
    static int grantCoinsInternalLocked(Context ctx, int delta) {
        if (ctx == null || delta <= 0) return getCoins(ctx);
        ensureInitialized(ctx);
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int next = clampAdd(prefs.getInt(KEY_COINS, 0), delta, MAX_COINS);
        prefs.edit().putInt(KEY_COINS, next).apply();
        return next;
    }

    /**
     * Verified website admin self-service coin adjustment (positive or negative delta).
     * Strictly rejected when not logged into a verified website admin session.
     */
    public static int adminAdjustCoins(Context ctx, int delta) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null || !EEPetManager.isAdminSession(ctx)) return -1;
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int next = clampAdd(prefs.getInt(KEY_COINS, 0), delta, MAX_COINS);
            prefs.edit().putInt(KEY_COINS, next).apply();
            return next;
        }
    }

    public static int getFreeCandyCount(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return 0;
            return Math.max(0, ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_FREE_CANDY_COUNT, 0));
        }
    }

    public static int getBossTotalKills(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return 0;
            return Math.max(0, ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_BOSS_TOTAL_KILLS, 0));
        }
    }

    static String getUnlockedWidgetSkinsSummaryJson(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return "[0]";
            Set<Integer> ids = getUnlockedWidgetSkinIdsInternal(
                    ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
            List<Integer> sorted = new ArrayList<>(ids);
            Collections.sort(sorted);
            JSONArray arr = new JSONArray();
            for (Integer id : sorted) arr.put(id);
            return arr.toString();
        }
    }

    /**
     * Applies values edited by the owner in the Google Sheets AppCloudData worksheet.
     * Supports unlockedWidgetSkinsJson = "ALL" to unlock all widget skins, and ownedDecorMask = 63 for all decor.
     */
    static void applySheetOverride(Context ctx, int coins, int freeCandyCount, int bossTotalKills,
                                   String unlockedWidgetSkinsJson, int ownedDecorMask) {
        if (ctx == null) return;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int safeCoins = Math.max(0, Math.min(MAX_COINS, coins));
            int safeCandy = Math.max(0, Math.min(9999, freeCandyCount));
            int safeKills = Math.max(0, Math.min(99999, bossTotalKills));
            SharedPreferences.Editor ed = prefs.edit()
                    .putInt(KEY_COINS, safeCoins)
                    .putInt(KEY_FREE_CANDY_COUNT, safeCandy)
                    .putInt(KEY_BOSS_TOTAL_KILLS, safeKills);

            if (ownedDecorMask >= 0) {
                int cleanMask = ownedDecorMask & 63;
                int curEq = prefs.getInt(KEY_EQUIPPED_DECOR_MASK, 0) & cleanMask;
                ed.putInt(KEY_OWNED_DECOR_MASK, cleanMask)
                  .putInt(KEY_EQUIPPED_DECOR_MASK, curEq);
            }
            if (unlockedWidgetSkinsJson != null && !unlockedWidgetSkinsJson.trim().isEmpty()) {
                String trimmed = unlockedWidgetSkinsJson.trim();
                Set<Integer> nextSkins = new HashSet<>();
                nextSkins.add(WIDGET_SKIN_CYBER);
                if ("ALL".equalsIgnoreCase(trimmed)) {
                    for (int i = 0; i < WIDGET_SKINS.length; i++) nextSkins.add(i);
                    ed.putString(KEY_UNLOCKED_WIDGET_SKINS, serializeSkinIds(nextSkins));
                } else {
                    try {
                        JSONArray arr = new JSONArray(trimmed);
                        for (int i = 0; i < arr.length(); i++) {
                            int id = arr.optInt(i, -1);
                            if (id >= 0 && id < WIDGET_SKINS.length) nextSkins.add(id);
                        }
                        ed.putString(KEY_UNLOCKED_WIDGET_SKINS, serializeSkinIds(nextSkins));
                    } catch (Throwable ignored) {
                    }
                }
            }
            ed.commit();
        }
    }

    /**
     * Called on every quiz answer: awards capped daily Energy Coins & deals anti-spam-gated
     * damage to the Weekly Boss. Wrong answers never kill the Boss or consume the Cake crit buff.
     */
    public static BossAttackResult onQuizAnswerForArcade(Context ctx, boolean correct, int comboCount) {
        if (ctx == null) return null;
        BossAttackResult result;
        boolean shouldRefreshWidget = false;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            long now = System.currentTimeMillis();
            long lastMs = prefs.getLong(KEY_QUIZ_ARCADE_LAST_MS, 0L);
            boolean withinCooldown = (now >= lastMs && (now - lastMs) < QUIZ_ARCADE_COOLDOWN_MS);

            String today = todayDateKey();
            int earnedToday = today.equals(prefs.getString(KEY_QUIZ_COIN_DATE, ""))
                    ? prefs.getInt(KEY_QUIZ_COIN_EARNED, 0) : 0;
            int dmgDealtToday = today.equals(prefs.getString(KEY_QUIZ_BOSS_DMG_DATE, ""))
                    ? prefs.getInt(KEY_QUIZ_BOSS_DMG_DEALT, 0) : 0;

            if (withinCooldown) {
                return null;
            }

            SharedPreferences.Editor ed = prefs.edit().putLong(KEY_QUIZ_ARCADE_LAST_MS, now);
            int baseCoins = correct ? (comboCount >= 5 ? 7 : (comboCount >= 3 ? 5 : 3)) : 1;
            int desiredCoins = PetPowerupManager.applyCoinChipBonus(ctx, baseCoins);
            if (earnedToday < MAX_DAILY_QUIZ_COINS) {
                int granted = Math.min(desiredCoins, MAX_DAILY_QUIZ_COINS - earnedToday);
                int nextCoins = clampAdd(prefs.getInt(KEY_COINS, 0), granted, MAX_COINS);
                ed.putInt(KEY_COINS, nextCoins)
                  .putString(KEY_QUIZ_COIN_DATE, today)
                  .putInt(KEY_QUIZ_COIN_EARNED, earnedToday + granted);
            }
            ed.apply();

            if (dmgDealtToday >= MAX_DAILY_QUIZ_BOSS_DMG) {
                return null;
            }

            int baseDmg = Math.min(computeQuizBossDamage(correct, comboCount),
                    MAX_DAILY_QUIZ_BOSS_DMG - dmgDealtToday);
            boolean allowCrit = correct && comboCount >= 3;
            boolean canKill = correct;
            result = dealBossDamageInternal(ctx, prefs, baseDmg, allowCrit, false, canKill);
            if (result != null) {
                prefs.edit()
                        .putString(KEY_QUIZ_BOSS_DMG_DATE, today)
                        .putInt(KEY_QUIZ_BOSS_DMG_DEALT, dmgDealtToday + result.damage)
                        .apply();
                shouldRefreshWidget = result.defeated;
            }
        }
        if (shouldRefreshWidget) {
            HYJHomeWidgetProvider.requestUpdate(ctx);
        }
        return result;
    }

    static int computeQuizBossDamage(boolean correct, int comboCount) {
        if (!correct) return 4;
        return 12 + Math.min(6, Math.max(0, comboCount - 1)) * 3;
    }

    // ==================== 1. Daily EE Exam Fortune Slip ====================

    public static FortuneDef getTodayFortuneOrNull(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return null;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            if (!todayDateKey().equals(prefs.getString(KEY_FORTUNE_DATE, ""))) return null;
            int idx = prefs.getInt(KEY_FORTUNE_INDEX, -1);
            if (idx < 0 || idx >= FORTUNES.length) return null;
            return FORTUNES[idx];
        }
    }

    public static String getTodayFortuneWidgetQuote(Context ctx) {
        FortuneDef f = getTodayFortuneOrNull(ctx);
        return f != null ? f.widgetQuote : "";
    }

    public static FortuneDrawResult drawOrGetTodayFortune(Context ctx) {
        if (ctx == null) return null;
        FortuneDrawResult result;
        boolean shouldRefreshWidget = false;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String today = todayDateKey();
            if (today.equals(prefs.getString(KEY_FORTUNE_DATE, ""))) {
                int idx = prefs.getInt(KEY_FORTUNE_INDEX, -1);
                if (idx < 0 || idx >= FORTUNES.length) {
                    idx = 0;
                    prefs.edit().putInt(KEY_FORTUNE_INDEX, 0).apply();
                    shouldRefreshWidget = true;
                }
                result = new FortuneDrawResult(FORTUNES[idx], false, 0, 0);
            } else {
                int idx = RANDOM.nextInt(FORTUNES.length);
                int total = prefs.getInt(KEY_FORTUNE_TOTAL_DRAWS, 0) + 1;
                int bonusCoins = 10;
                int bonusExp = 8;
                int nextCoins = clampAdd(prefs.getInt(KEY_COINS, 0), bonusCoins, MAX_COINS);
                prefs.edit()
                        .putString(KEY_FORTUNE_DATE, today)
                        .putInt(KEY_FORTUNE_INDEX, idx)
                        .putInt(KEY_FORTUNE_TOTAL_DRAWS, total)
                        .putInt(KEY_COINS, nextCoins)
                        .apply();
                EEPetManager.rewardStudyMilestone(ctx, bonusExp, 8);
                GamificationManager.evaluateAndUnlockAchievements(ctx);
                shouldRefreshWidget = true;
                result = new FortuneDrawResult(FORTUNES[idx], true, bonusCoins, bonusExp);
            }
        }
        if (shouldRefreshWidget) {
            HYJHomeWidgetProvider.requestUpdate(ctx);
        }
        return result;
    }

    // ==================== 2. Daily Lucky Spin Wheel ====================

    public static boolean canSpinWheelToday(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return false;
            if (EEPetManager.isAdminSession(ctx)) return true;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            return !todayDateKey().equals(prefs.getString(KEY_WHEEL_DATE, ""));
        }
    }

    static int pickWeightedSliceIndex(Random rng) {
        int totalWeight = 0;
        for (WheelSlice s : WHEEL_SLICES) totalWeight += s.weight;
        int roll = rng.nextInt(Math.max(1, totalWeight));
        int acc = 0;
        for (int i = 0; i < WHEEL_SLICES.length; i++) {
            acc += WHEEL_SLICES[i].weight;
            if (roll < acc) return i;
        }
        return 0;
    }

    /**
     * Pure-JVM testable Lucky Wheel skin picker: strictly draws from active inWheelPool skins only
     * (never returns retired seasonal skins such as WIDGET_SKIN_XMAS).
     */
    static WidgetSkinDef pickLockedWheelSkin(Set<Integer> ownedSkins, Random rng) {
        List<WidgetSkinDef> locked = new ArrayList<>();
        for (WidgetSkinDef sk : WIDGET_SKINS) {
            if (sk.wheelExclusive && sk.inWheelPool && (ownedSkins == null || !ownedSkins.contains(sk.id))) {
                locked.add(sk);
            }
        }
        if (locked.isEmpty()) return null;
        return locked.get(rng.nextInt(locked.size()));
    }

    /**
     * Atomically rolls & grants today's Lucky Spin Wheel prize (1 free spin/day; unlimited for verified admin).
     */
    public static WheelSpinResult spinLuckyWheel(Context ctx) {
        if (ctx == null) {
            return new WheelSpinResult(false, 0, WHEEL_SLICES[0],
                    "無法啟動轉盤", "請稍後再試", -1, 0, 0, 0);
        }
        WheelSpinResult result;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            boolean adminUnlimited = EEPetManager.isAdminSession(ctx);
            String today = todayDateKey();
            if (!adminUnlimited && today.equals(prefs.getString(KEY_WHEEL_DATE, ""))) {
                return new WheelSpinResult(false, 0, WHEEL_SLICES[0],
                        "今日免費轉盤已抽過囉！", "明天 00:00 重置，記得再來轉限定桌面皮膚 ⚡",
                        -1, 0, 0, 0);
            }

            int sliceIdx = pickWeightedSliceIndex(RANDOM);
            WheelSlice slice = WHEEL_SLICES[sliceIdx];

            int unlockedSkin = -1;
            int coinsDelta = 0;
            int expDelta = 0;
            int ticketsDelta = 0;
            int freeCandyDelta = 0;
            int chargeGain = 0;
            String headline;
            String detail;
            String updatedSkinsJson = null;

            switch (sliceIdx) {
                case 0: {
                    Set<Integer> ownedSkins = getUnlockedWidgetSkinIdsInternal(prefs);
                    WidgetSkinDef won = pickLockedWheelSkin(ownedSkins, RANDOM);
                    if (won != null) {
                        ownedSkins.add(won.id);
                        updatedSkinsJson = serializeSkinIds(ownedSkins);
                        unlockedSkin = won.id;
                        expDelta = 20;
                        headline = "🎉 抽中限定桌面皮膚：" + won.emoji + " " + won.name + "！";
                        detail = "【" + won.rarityLabel + "】" + won.desc + "（額外贈送 +20 EXP）";
                    } else {
                        coinsDelta = 80;
                        expDelta = 35;
                        headline = "🌟 當期轉盤皮膚已集滿！自動轉換豪華回饋";
                        detail = "獲得 +80 ⚡ 電能幣 ＋ 35 EXP！";
                    }
                    break;
                }
                case 1:
                    coinsDelta = 25;
                    headline = "⚡ 獲得 +25 電能幣！";
                    detail = "可到寵物補給小舖買點心或到絕版返場商店兌換限定道具！";
                    break;
                case 2:
                    expDelta = 25;
                    chargeGain = 15;
                    headline = "🔥 電寶經驗暴衝 +25 EXP！";
                    detail = "同時幫電寶補充 +15% 電力，離下次進化更近一步！";
                    break;
                case 3:
                    ticketsDelta = 1;
                    headline = "🎁 恭喜獲得閃電盲盒抽獎券 ×1！";
                    detail = "立刻去閃電盲盒抽 18 款當期限定與常駐配件背景吧！";
                    break;
                case 4:
                    freeCandyDelta = 1;
                    headline = "🍬 獲得免費「考前歐趴糖」×1！";
                    detail = "已存入寵物補給小舖，可以免費餵給電寶吃喔！";
                    break;
                case 5:
                    coinsDelta = 50;
                    headline = "⚡ 幸運大發財！+50 電能幣！";
                    detail = "電能幣荷包大進帳，快幫電寶挑一件新家具吧！";
                    break;
                case 6:
                    expDelta = 15;
                    chargeGain = 62;
                    headline = "🔋 電力 100% 滿載超充！";
                    detail = "電寶瞬間滿電活蹦亂跳，額外獲得 +15 EXP！";
                    break;
                default:
                    ticketsDelta = 1;
                    coinsDelta = 60;
                    expDelta = 20;
                    headline = "👑 超級大獎！盲盒券 ×1 ＋ 60 電能幣！";
                    detail = "歐皇降臨！再加碼 +20 EXP，今天考試運勢擋不住！";
                    break;
            }

            SharedPreferences.Editor ed = prefs.edit()
                    .putInt(KEY_WHEEL_TOTAL_SPINS, prefs.getInt(KEY_WHEEL_TOTAL_SPINS, 0) + 1);
            if (!adminUnlimited) {
                ed.putString(KEY_WHEEL_DATE, today);
            }
            if (updatedSkinsJson != null) {
                ed.putString(KEY_UNLOCKED_WIDGET_SKINS, updatedSkinsJson);
            }
            if (coinsDelta > 0) {
                ed.putInt(KEY_COINS, clampAdd(prefs.getInt(KEY_COINS, 0), coinsDelta, MAX_COINS));
            }
            if (freeCandyDelta > 0) {
                ed.putInt(KEY_FREE_CANDY_COUNT, clampAdd(prefs.getInt(KEY_FREE_CANDY_COUNT, 0), freeCandyDelta, 9999));
            }
            ed.apply();

            if (expDelta > 0 || chargeGain > 0) {
                EEPetManager.rewardStudyMilestone(ctx, expDelta, chargeGain);
            }
            if (ticketsDelta > 0) {
                GamificationManager.grantGachaTickets(ctx, ticketsDelta);
            }
            GamificationManager.evaluateAndUnlockAchievements(ctx);

            result = new WheelSpinResult(true, sliceIdx, slice, headline, detail,
                    unlockedSkin, coinsDelta, expDelta, ticketsDelta);
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        return result;
    }

    // ==================== 3. Pet Snack Shop & Feeding ====================

    public static int getRemainingDailySnackExp(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return MAX_DAILY_SNACK_EXP;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int used = todayDateKey().equals(prefs.getString(KEY_SNACK_EXP_DATE, ""))
                    ? prefs.getInt(KEY_SNACK_EXP_USED, 0) : 0;
            return Math.max(0, MAX_DAILY_SNACK_EXP - used);
        }
    }

    public static FeedResult buyAndFeedSnack(Context ctx, int snackId) {
        if (ctx == null || snackId < 0 || snackId >= SNACKS.length) {
            return new FeedResult(false, "找不到這項點心", 0, false, false, getCoins(ctx));
        }
        FeedResult result;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SnackDef snack = SNACKS[snackId];
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int freeCandies = prefs.getInt(KEY_FREE_CANDY_COUNT, 0);
            boolean useFree = (snackId == 0 && freeCandies > 0);
            int coins = Math.max(0, prefs.getInt(KEY_COINS, 0));

            if (!useFree && coins < snack.coinCost) {
                return new FeedResult(false,
                        "電能幣不足（還差 " + (snack.coinCost - coins) + " 幣），刷題、轉盤或打魔王都能賺幣喔！",
                        0, false, false, coins);
            }

            EEPetManager.PetState beforeState = EEPetManager.getState(ctx);
            int prevLevel = beforeState.level;
            int beforeBattery = beforeState.batteryPercent;
            boolean alreadyHasCritBuff = prefs.getBoolean(KEY_BOSS_CRIT_BUFF, false);

            String today = todayDateKey();
            int usedSnackExp = today.equals(prefs.getString(KEY_SNACK_EXP_DATE, ""))
                    ? prefs.getInt(KEY_SNACK_EXP_USED, 0) : 0;
            int boostedSnackExp = snack.expGain > 0
                    ? PetPowerupManager.applyExpChipBonus(ctx, snack.expGain) : 0;
            int expAward = Math.min(boostedSnackExp, Math.max(0, MAX_DAILY_SNACK_EXP - usedSnackExp));

            // Guard against burning coins/free candy for zero benefit
            if (snack.grantsBossCrit && alreadyHasCritBuff && expAward == 0 && beforeBattery >= 100) {
                return new FeedResult(false,
                        "魔王必暴擊 Buff 已就緒且今日餵食經驗與電量皆已滿，先去轟魔王再買蛋糕吧！",
                        0, false, false, coins);
            }
            if (!snack.grantsBossCrit && expAward == 0 && beforeBattery >= 100) {
                return new FeedResult(false,
                        "電寶今天餵食經驗已滿且電量 100%，明天再請牠吃點心吧！",
                        0, false, false, coins);
            }

            SharedPreferences.Editor ed = prefs.edit();
            if (useFree) {
                ed.putInt(KEY_FREE_CANDY_COUNT, Math.max(0, freeCandies - 1));
            } else {
                coins -= snack.coinCost;
                ed.putInt(KEY_COINS, coins);
            }
            ed.putString(KEY_SNACK_EXP_DATE, today)
              .putInt(KEY_SNACK_EXP_USED, usedSnackExp + expAward);
            boolean grantedNewCritBuff = false;
            if (snack.grantsBossCrit && !alreadyHasCritBuff) {
                ed.putBoolean(KEY_BOSS_CRIT_BUFF, true);
                grantedNewCritBuff = true;
            }
            ed.apply();

            int grantedExp = EEPetManager.grantBonusExpExactLocked(ctx, expAward, snack.chargeGain);
            EEPetManager.PetState afterState = EEPetManager.getState(ctx);
            int afterLevel = afterState.level;
            int batteryGain = Math.max(0, afterState.batteryPercent - beforeBattery);
            boolean leveledUp = afterLevel > prevLevel;
            if (leveledUp) {
                GamificationManager.evaluateAndUnlockAchievements(ctx);
            }

            String buffTag = grantedNewCritBuff ? "・魔王必暴擊 Buff!" : "";
            String msg;
            if (leveledUp) {
                msg = "🎉 吃下" + snack.name + "進化到 Lv." + afterLevel + "！" + snack.petQuote;
            } else if (grantedExp > 0) {
                msg = snack.petQuote + " (+" + grantedExp + " EXP" + buffTag + ")";
            } else if (grantedNewCritBuff) {
                msg = snack.petQuote + "（今日餵食經驗已滿，已啟動魔王必暴擊 Buff"
                        + (batteryGain > 0 ? ("・電量 +" + batteryGain + "%") : "") + "）";
            } else {
                msg = snack.petQuote + "（今日餵食經驗已滿，電量補充 +" + batteryGain + "% ⚡）";
            }
            result = new FeedResult(true, msg, grantedExp, leveledUp, useFree, coins);
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        CloudSyncManager.scheduleAutoUpload(ctx);
        return result;
    }

    // ==================== 4. Weekly EE Boss Raid ====================

    static int computeBossMaxHp(BossDef boss, int tier) {
        int safeTier = Math.max(1, tier);
        return boss.baseHp + (safeTier - 1) * 90;
    }

    private static BossDef resolveWeeklyBoss(String weekKey) {
        // Parse deterministic ISO week key "YYYY-Www" so all 6 bosses rotate sequentially without collisions
        try {
            if (weekKey != null && weekKey.length() >= 8 && weekKey.charAt(4) == '-' && weekKey.charAt(5) == 'W') {
                int y = Integer.parseInt(weekKey.substring(0, 4));
                int w = Integer.parseInt(weekKey.substring(6));
                int seq = Math.max(0, y * 53 + w);
                return WEEKLY_BOSSES[seq % WEEKLY_BOSSES.length];
            }
        } catch (Throwable ignored) {
        }
        int hash = (weekKey != null ? weekKey.hashCode() : 0) & 0x7fffffff;
        return WEEKLY_BOSSES[hash % WEEKLY_BOSSES.length];
    }

    private static String ensureCurrentWeekBoss(SharedPreferences prefs) {
        String weekKey = currentWeekKey();
        if (!weekKey.equals(prefs.getString(KEY_BOSS_WEEK, ""))) {
            BossDef boss = resolveWeeklyBoss(weekKey);
            int maxHp = computeBossMaxHp(boss, 1);
            prefs.edit()
                    .putString(KEY_BOSS_WEEK, weekKey)
                    .putInt(KEY_BOSS_TIER, 1)
                    .putInt(KEY_BOSS_HP, maxHp)
                    .apply();
        }
        return weekKey;
    }

    public static BossState getBossState(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) {
                BossDef fallback = WEEKLY_BOSSES[0];
                return new BossState(fallback, 1, fallback.baseHp, fallback.baseHp, 0, false, 0, false);
            }
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String weekKey = ensureCurrentWeekBoss(prefs);
            BossDef boss = resolveWeeklyBoss(weekKey);
            int tier = Math.max(1, prefs.getInt(KEY_BOSS_TIER, 1));
            int maxHp = computeBossMaxHp(boss, tier);
            int hp = Math.max(1, Math.min(maxHp, prefs.getInt(KEY_BOSS_HP, maxHp)));
            String today = todayDateKey();
            boolean ultAvail = !today.equals(prefs.getString(KEY_BOSS_ULT_DATE, ""))
                    || !prefs.getBoolean(KEY_BOSS_ULT_USED, false);
            int paidUsed = today.equals(prefs.getString(KEY_BOSS_PAID_STRIKE_DATE, ""))
                    ? prefs.getInt(KEY_BOSS_PAID_STRIKE_COUNT, 0) : 0;
            int remPaid = Math.max(0, MAX_DAILY_PAID_BOSS_STRIKES - paidUsed);
            boolean critBuff = prefs.getBoolean(KEY_BOSS_CRIT_BUFF, false);
            return new BossState(boss, tier, hp, maxHp, prefs.getInt(KEY_BOSS_TOTAL_KILLS, 0),
                    ultAvail, remPaid, critBuff);
        }
    }

    public static BossAttackResult dealMilestoneBossDamage(Context ctx, int baseDamage) {
        if (ctx == null || baseDamage <= 0) return null;
        BossAttackResult result;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            result = dealBossDamageInternal(ctx, prefs, baseDamage, false, false, true);
        }
        if (result != null && result.defeated) {
            HYJHomeWidgetProvider.requestUpdate(ctx);
        }
        return result;
    }

    public static BossAttackResult triggerDailyBossUltimate(Context ctx) {
        if (ctx == null) return null;
        BossAttackResult result;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String today = todayDateKey();
            boolean used = today.equals(prefs.getString(KEY_BOSS_ULT_DATE, ""))
                    && prefs.getBoolean(KEY_BOSS_ULT_USED, false);
            if (used) return null;
            prefs.edit()
                    .putString(KEY_BOSS_ULT_DATE, today)
                    .putBoolean(KEY_BOSS_ULT_USED, true)
                    .apply();
            result = dealBossDamageInternal(ctx, prefs, 32, true, false, true);
        }
        if (result != null && result.defeated) {
            HYJHomeWidgetProvider.requestUpdate(ctx);
        }
        return result;
    }

    public static BossAttackResult triggerPaidBossOverdrive(Context ctx) {
        if (ctx == null) return null;
        BossAttackResult result;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String today = todayDateKey();
            int paidUsed = today.equals(prefs.getString(KEY_BOSS_PAID_STRIKE_DATE, ""))
                    ? prefs.getInt(KEY_BOSS_PAID_STRIKE_COUNT, 0) : 0;
            if (paidUsed >= MAX_DAILY_PAID_BOSS_STRIKES) return null;
            int coins = Math.max(0, prefs.getInt(KEY_COINS, 0));
            if (coins < PAID_BOSS_STRIKE_COST) return null;
            prefs.edit()
                    .putInt(KEY_COINS, coins - PAID_BOSS_STRIKE_COST)
                    .putString(KEY_BOSS_PAID_STRIKE_DATE, today)
                    .putInt(KEY_BOSS_PAID_STRIKE_COUNT, paidUsed + 1)
                    .apply();
            result = dealBossDamageInternal(ctx, prefs, 42, true, true, true);
        }
        if (result != null && result.defeated) {
            HYJHomeWidgetProvider.requestUpdate(ctx);
        }
        return result;
    }

    /**
     * Verified website admin direct boss strike (arbitrary damage or 1-tap instant kill, zero daily limit).
     * Strictly rejected when not logged into a verified website admin session.
     */
    public static BossAttackResult adminStrikeBoss(Context ctx, int damage, boolean instantKill) {
        if (ctx == null || !EEPetManager.isAdminSession(ctx)) return null;
        BossAttackResult result;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String weekKey = ensureCurrentWeekBoss(prefs);
            BossDef boss = resolveWeeklyBoss(weekKey);
            int tier = Math.max(1, prefs.getInt(KEY_BOSS_TIER, 1));
            int maxHp = computeBossMaxHp(boss, tier);
            int curHp = Math.max(1, Math.min(maxHp, prefs.getInt(KEY_BOSS_HP, maxHp)));
            int strikeDmg = instantKill ? curHp : Math.max(1, Math.min(999_999, damage));
            result = dealBossDamageInternal(ctx, prefs, strikeDmg, !instantKill, !instantKill, true);
        }
        if (result != null && result.defeated) {
            HYJHomeWidgetProvider.requestUpdate(ctx);
        }
        return result;
    }

    private static BossAttackResult dealBossDamageInternal(Context ctx, SharedPreferences prefs,
                                                           int baseDamage, boolean allowCrit,
                                                           boolean forceHighCritChance, boolean canKill) {
        String weekKey = ensureCurrentWeekBoss(prefs);
        BossDef boss = resolveWeeklyBoss(weekKey);
        int tier = Math.max(1, prefs.getInt(KEY_BOSS_TIER, 1));
        int maxHp = computeBossMaxHp(boss, tier);
        int hp = Math.max(1, Math.min(maxHp, prefs.getInt(KEY_BOSS_HP, maxHp)));

        // Only consume Cake guaranteed crit buff on allowCrit strikes (never wasted on wrong quiz answers!)
        boolean critBuff = allowCrit && prefs.getBoolean(KEY_BOSS_CRIT_BUFF, false);
        int baseCritChance = forceHighCritChance ? 55 : 35;
        int totalCritChance = Math.min(95, baseCritChance + PetPowerupManager.getCritChanceBonusPercent(ctx));
        boolean isCrit = critBuff || (allowCrit && RANDOM.nextInt(100) < totalCritChance);
        float critMult = 1.85f + PetPowerupManager.getCritDamageBonusMultiplier(ctx);
        int finalDmg = Math.max(1, isCrit ? Math.round(baseDamage * critMult) : baseDamage);

        int rawNextHp = hp - finalDmg;
        boolean defeated = canKill && rawNextHp <= 0;
        int actualNextHp = defeated ? 0 : Math.max(1, rawNextHp);
        int rewardCoins = 0;
        int rewardExp = 0;
        int rewardTickets = 0;

        SharedPreferences.Editor ed = prefs.edit();
        if (critBuff) {
            ed.putBoolean(KEY_BOSS_CRIT_BUFF, false);
        }

        int afterTier = tier;
        int afterMaxHp = maxHp;
        int afterHp = actualNextHp;
        int afterKills = prefs.getInt(KEY_BOSS_TOTAL_KILLS, 0);

        if (defeated) {
            afterTier = tier + 1;
            afterMaxHp = computeBossMaxHp(boss, afterTier);
            afterHp = afterMaxHp;
            afterKills = afterKills + 1;
            rewardCoins = PetPowerupManager.applyCoinChipBonus(ctx, 100 + RANDOM.nextInt(81)); // 隨機 100~180 電能幣 + 晶片加成
            rewardExp = 55 + RANDOM.nextInt(46);    // 隨機 55~100 EXP
            rewardTickets = 1;
            int nextCoins = clampAdd(prefs.getInt(KEY_COINS, 0), rewardCoins, MAX_COINS);

            ed.putInt(KEY_BOSS_TIER, afterTier)
              .putInt(KEY_BOSS_HP, afterMaxHp)
              .putInt(KEY_BOSS_TOTAL_KILLS, afterKills)
              .putInt(KEY_COINS, nextCoins)
              .apply();

            EEPetManager.rewardStudyMilestone(ctx, rewardExp, 35);
            GamificationManager.grantGachaTickets(ctx, rewardTickets);
            GamificationManager.evaluateAndUnlockAchievements(ctx);
        } else {
            ed.putInt(KEY_BOSS_HP, afterHp).apply();
        }

        // Build post-attack snapshot directly from the same weekKey to prevent mid-call rollover race
        String today = todayDateKey();
        boolean ultAvail = !today.equals(prefs.getString(KEY_BOSS_ULT_DATE, ""))
                || !prefs.getBoolean(KEY_BOSS_ULT_USED, false);
        int paidUsed = today.equals(prefs.getString(KEY_BOSS_PAID_STRIKE_DATE, ""))
                ? prefs.getInt(KEY_BOSS_PAID_STRIKE_COUNT, 0) : 0;
        int remPaid = Math.max(0, MAX_DAILY_PAID_BOSS_STRIKES - paidUsed);
        boolean afterCritBuff = prefs.getBoolean(KEY_BOSS_CRIT_BUFF, false);

        BossState after = new BossState(boss, afterTier, afterHp, afterMaxHp, afterKills,
                ultAvail, remPaid, afterCritBuff);
        String summary;
        if (defeated) {
            summary = "💥 討伐成功！擊倒 Lv." + tier + "「" + boss.name + "」！獲得 +"
                    + rewardCoins + " 幣・+1 盲盒券・+" + rewardExp + " EXP！";
        } else if (isCrit) {
            summary = "💥 超級暴擊！對「" + boss.name + "」造成 -" + finalDmg + " HP！";
        } else {
            summary = "⚡ 雷擊命中「" + boss.name + "」-" + finalDmg + " HP（剩 " + after.currentHp + "/" + after.maxHp + "）";
        }
        return new BossAttackResult(finalDmg, isCrit, defeated,
                rewardCoins, rewardExp, rewardTickets, after, summary);
    }

    // ==================== 5. Secret Room Decor ====================

    public static int getOwnedDecorMask(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return 0;
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_OWNED_DECOR_MASK, 0) & VALID_DECOR_MASK;
        }
    }

    public static int getEquippedDecorMask(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return 0;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int owned = prefs.getInt(KEY_OWNED_DECOR_MASK, 0) & VALID_DECOR_MASK;
            int equipped = prefs.getInt(KEY_EQUIPPED_DECOR_MASK, 0) & VALID_DECOR_MASK;
            return equipped & owned;
        }
    }

    public static boolean isDecorOwned(Context ctx, int bitFlag) {
        return findDecorByBit(bitFlag) != null && (getOwnedDecorMask(ctx) & bitFlag) != 0;
    }

    public static boolean isDecorEquipped(Context ctx, int bitFlag) {
        return findDecorByBit(bitFlag) != null && (getEquippedDecorMask(ctx) & bitFlag) != 0;
    }

    public static int getOwnedDecorCount(Context ctx) {
        return Integer.bitCount(getOwnedDecorMask(ctx));
    }

    public static boolean buyRoomDecor(Context ctx, int bitFlag) {
        RoomDecorDef target = findDecorByBit(bitFlag);
        if (ctx == null || target == null || !target.inPermanentShop) return false;
        boolean boughtNew = false;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int owned = prefs.getInt(KEY_OWNED_DECOR_MASK, 0) & VALID_DECOR_MASK;
            if ((owned & bitFlag) != 0) return true;
            int coins = Math.max(0, prefs.getInt(KEY_COINS, 0));
            if (coins < target.coinCost) return false;

            int nextOwned = (owned | bitFlag) & VALID_DECOR_MASK;
            int nextEquipped = ((prefs.getInt(KEY_EQUIPPED_DECOR_MASK, 0) & owned) | bitFlag) & VALID_DECOR_MASK;
            prefs.edit()
                    .putInt(KEY_COINS, coins - target.coinCost)
                    .putInt(KEY_OWNED_DECOR_MASK, nextOwned)
                    .putInt(KEY_EQUIPPED_DECOR_MASK, nextEquipped)
                    .apply();
            EEPetManager.rewardStudyMilestone(ctx, 12, 10);
            GamificationManager.evaluateAndUnlockAchievements(ctx);
            boughtNew = true;
        }
        if (boughtNew) {
            HYJHomeWidgetProvider.requestUpdate(ctx);
        }
        return boughtNew;
    }

    public static boolean toggleRoomDecor(Context ctx, int bitFlag) {
        if (ctx == null || findDecorByBit(bitFlag) == null) return false;
        boolean nowEquipped;
        boolean changed = false;
        synchronized (EEPetManager.STATE_LOCK) {
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int owned = prefs.getInt(KEY_OWNED_DECOR_MASK, 0) & VALID_DECOR_MASK;
            if ((owned & bitFlag) == 0) return false;
            int cur = prefs.getInt(KEY_EQUIPPED_DECOR_MASK, 0) & owned;
            int next = (cur & bitFlag) != 0 ? (cur & ~bitFlag) : (cur | bitFlag);
            prefs.edit().putInt(KEY_EQUIPPED_DECOR_MASK, next).apply();
            nowEquipped = (next & bitFlag) != 0;
            changed = true;
        }
        if (changed) {
            HYJHomeWidgetProvider.requestUpdate(ctx);
        }
        return nowEquipped;
    }

    /** Caller must already hold EEPetManager.STATE_LOCK. Applies equipped mask intersected with owned items. */
    static void applyEquippedDecorMaskLocked(Context ctx, int mask) {
        if (ctx == null) return;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int owned = prefs.getInt(KEY_OWNED_DECOR_MASK, 0) & VALID_DECOR_MASK;
        int next = (mask & VALID_DECOR_MASK) & owned;
        prefs.edit().putInt(KEY_EQUIPPED_DECOR_MASK, next).apply();
    }

    public static RoomDecorDef findDecorByBit(int bitFlag) {
        for (RoomDecorDef d : ROOM_DECORS) {
            if (d.bitFlag == bitFlag) return d;
        }
        return null;
    }

    // ==================== 6. Widget Skins & Live Pet Preferences ====================

    public static Set<Integer> getUnlockedWidgetSkinIds(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return Collections.singleton(WIDGET_SKIN_CYBER);
            return getUnlockedWidgetSkinIdsInternal(ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
        }
    }

    private static Set<Integer> getUnlockedWidgetSkinIdsInternal(SharedPreferences prefs) {
        Set<Integer> out = new HashSet<>();
        out.add(WIDGET_SKIN_CYBER); // default always unlocked
        try {
            JSONArray arr = new JSONArray(prefs.getString(KEY_UNLOCKED_WIDGET_SKINS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                int id = arr.optInt(i, -1);
                if (id >= 0 && id < WIDGET_SKINS.length) out.add(id);
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String serializeSkinIds(Set<Integer> ids) {
        JSONArray arr = new JSONArray();
        for (Integer id : ids) {
            if (id != null && id >= 0 && id < WIDGET_SKINS.length) arr.put(id);
        }
        return arr.toString();
    }

    public static boolean isWidgetSkinUnlocked(Context ctx, int skinId) {
        if (skinId == WIDGET_SKIN_CYBER) return true;
        return getUnlockedWidgetSkinIds(ctx).contains(skinId);
    }

    public static int getSelectedWidgetSkin(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return WIDGET_SKIN_CYBER;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int sel = prefs.getInt(KEY_SELECTED_WIDGET_SKIN, WIDGET_SKIN_CYBER);
            if (!getUnlockedWidgetSkinIdsInternal(prefs).contains(sel)) {
                return WIDGET_SKIN_CYBER;
            }
            return sel;
        }
    }

    public static boolean setSelectedWidgetSkin(Context ctx, int skinId) {
        if (ctx == null || skinId < 0 || skinId >= WIDGET_SKINS.length) return false;
        synchronized (EEPetManager.STATE_LOCK) {
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            if (!getUnlockedWidgetSkinIdsInternal(prefs).contains(skinId)) return false;
            prefs.edit().putInt(KEY_SELECTED_WIDGET_SKIN, skinId).apply();
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        return true;
    }

    public static boolean isWidgetAnimEnabled(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return true;
            try {
                return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getBoolean(KEY_WIDGET_ANIM_ENABLED, true);
            } catch (Throwable ignored) {
                return true;
            }
        }
    }

    public static void setWidgetAnimEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return;
        synchronized (EEPetManager.STATE_LOCK) {
            try {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean(KEY_WIDGET_ANIM_ENABLED, enabled)
                        .apply();
            } catch (Throwable ignored) {
            }
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
    }

    public static boolean isWidgetCompatBitmapMode(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return false;
            try {
                return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getBoolean(KEY_WIDGET_COMPAT_BITMAP, false);
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    public static void setWidgetCompatBitmapMode(Context ctx, boolean enabled) {
        if (ctx == null) return;
        synchronized (EEPetManager.STATE_LOCK) {
            try {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean(KEY_WIDGET_COMPAT_BITMAP, enabled)
                        .apply();
            } catch (Throwable ignored) {
            }
        }
        HYJHomeWidgetProvider.requestForceUpdate(ctx);
    }

    public static boolean isWidgetFortuneEnabled(Context ctx) {
        synchronized (EEPetManager.STATE_LOCK) {
            if (ctx == null) return true;
            try {
                return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getBoolean(KEY_WIDGET_SHOW_FORTUNE, true);
            } catch (Throwable ignored) {
                return true;
            }
        }
    }

    public static void setWidgetFortuneEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return;
        synchronized (EEPetManager.STATE_LOCK) {
            try {
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean(KEY_WIDGET_SHOW_FORTUNE, enabled)
                        .apply();
            } catch (Throwable ignored) {
            }
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
    }

    public static WidgetSkinDef findWidgetSkin(int skinId) {
        if (skinId < 0 || skinId >= WIDGET_SKINS.length) return WIDGET_SKINS[0];
        return WIDGET_SKINS[skinId];
    }

    // ==================== 7. Legacy Limited Shop (Retired Seasonal Items) ====================

    public static List<RoomDecorDef> getLegacyShopDecors() {
        List<RoomDecorDef> out = new ArrayList<>();
        for (RoomDecorDef d : ROOM_DECORS) {
            if (d.isLegacyShopItem()) out.add(d);
        }
        return out;
    }

    public static List<WidgetSkinDef> getLegacyShopWidgetSkins() {
        List<WidgetSkinDef> out = new ArrayList<>();
        for (WidgetSkinDef sk : WIDGET_SKINS) {
            if (sk.isLegacyShopItem()) out.add(sk);
        }
        return out;
    }

    /**
     * Pure-JVM testable balance & ownership guard for Legacy Limited Shop purchases.
     * Returns: 0 = ok to deduct, 1 = already owned, 2 = insufficient coins, -1 = invalid price.
     */
    static int evaluateLegacyPurchase(boolean alreadyOwned, int currentCoins, int priceCoins) {
        if (priceCoins <= 0) return -1;
        if (alreadyOwned) return 1;
        if (currentCoins < priceCoins) return 2;
        return 0;
    }

    public static LegacyPurchaseResult purchaseLegacyLimitedLoot(Context ctx, String lootId) {
        GamificationManager.LootItem target = GamificationManager.findLootById(lootId);
        if (ctx == null || target == null || !target.isLegacyShopItem()) {
            return new LegacyPurchaseResult(false, false, getCoins(ctx), "此項目目前無法透過返場商店購買");
        }
        LegacyPurchaseResult res;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int coins = Math.max(0, prefs.getInt(KEY_COINS, 0));
            boolean alreadyOwned = GamificationManager.isLootOwned(ctx, target.id);
            int check = evaluateLegacyPurchase(alreadyOwned, coins, target.legacyShopPriceCoins);
            if (check == 1) {
                return new LegacyPurchaseResult(false, true, coins, "你已擁有「" + target.name + "」，可直接裝備！");
            }
            if (check == 2) {
                return new LegacyPurchaseResult(false, false, coins,
                        "電能幣不足（還差 " + (target.legacyShopPriceCoins - coins) + " 幣）");
            }
            if (check != 0) {
                return new LegacyPurchaseResult(false, false, coins, "商品價格設定異常");
            }
            int nextCoins = coins - target.legacyShopPriceCoins;
            if (!GamificationManager.unlockLootItemDirectlyLocked(ctx, target.id)) {
                return new LegacyPurchaseResult(false, true, coins, "你已擁有「" + target.name + "」，可直接裝備！");
            }
            prefs.edit().putInt(KEY_COINS, nextCoins).apply();
            GamificationManager.evaluateAndUnlockAchievements(ctx);
            res = new LegacyPurchaseResult(true, false, nextCoins,
                    "🎉 已收藏絕版限定「" + target.icon + " " + target.name + "」！");
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        CloudSyncManager.scheduleAutoUpload(ctx);
        return res;
    }

    public static LegacyPurchaseResult purchaseLegacyRoomDecor(Context ctx, int bitFlag) {
        RoomDecorDef target = findDecorByBit(bitFlag);
        if (ctx == null || target == null || !target.isLegacyShopItem()) {
            return new LegacyPurchaseResult(false, false, getCoins(ctx), "此家具目前無法透過返場商店購買");
        }
        LegacyPurchaseResult res;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int coins = Math.max(0, prefs.getInt(KEY_COINS, 0));
            int owned = prefs.getInt(KEY_OWNED_DECOR_MASK, 0) & VALID_DECOR_MASK;
            boolean alreadyOwned = (owned & bitFlag) != 0;
            int check = evaluateLegacyPurchase(alreadyOwned, coins, target.legacyShopPriceCoins);
            if (check == 1) {
                return new LegacyPurchaseResult(false, true, coins, "你已擁有「" + target.name + "」，可直接擺設！");
            }
            if (check == 2) {
                return new LegacyPurchaseResult(false, false, coins,
                        "電能幣不足（還差 " + (target.legacyShopPriceCoins - coins) + " 幣）");
            }
            if (check != 0) {
                return new LegacyPurchaseResult(false, false, coins, "商品價格設定異常");
            }
            int nextCoins = coins - target.legacyShopPriceCoins;
            int nextOwned = (owned | bitFlag) & VALID_DECOR_MASK;
            int nextEquipped = ((prefs.getInt(KEY_EQUIPPED_DECOR_MASK, 0) & owned) | bitFlag) & VALID_DECOR_MASK;
            prefs.edit()
                    .putInt(KEY_COINS, nextCoins)
                    .putInt(KEY_OWNED_DECOR_MASK, nextOwned)
                    .putInt(KEY_EQUIPPED_DECOR_MASK, nextEquipped)
                    .apply();
            GamificationManager.evaluateAndUnlockAchievements(ctx);
            res = new LegacyPurchaseResult(true, false, nextCoins,
                    "🎉 已收藏並擺設絕版家具「" + target.emoji + " " + target.name + "」！");
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        CloudSyncManager.scheduleAutoUpload(ctx);
        return res;
    }

    public static LegacyPurchaseResult purchaseLegacyWidgetSkin(Context ctx, int skinId) {
        if (ctx == null || skinId < 0 || skinId >= WIDGET_SKINS.length) {
            return new LegacyPurchaseResult(false, false, getCoins(ctx), "找不到指定桌面皮膚");
        }
        WidgetSkinDef target = WIDGET_SKINS[skinId];
        if (!target.isLegacyShopItem()) {
            return new LegacyPurchaseResult(false, false, getCoins(ctx), "此皮膚目前無法透過返場商店購買");
        }
        LegacyPurchaseResult res;
        synchronized (EEPetManager.STATE_LOCK) {
            ensureInitialized(ctx);
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int coins = Math.max(0, prefs.getInt(KEY_COINS, 0));
            Set<Integer> ownedSkins = getUnlockedWidgetSkinIdsInternal(prefs);
            boolean alreadyOwned = ownedSkins.contains(skinId);
            int check = evaluateLegacyPurchase(alreadyOwned, coins, target.legacyShopPriceCoins);
            if (check == 1) {
                return new LegacyPurchaseResult(false, true, coins, "你已擁有「" + target.name + "」，可直接套用！");
            }
            if (check == 2) {
                return new LegacyPurchaseResult(false, false, coins,
                        "電能幣不足（還差 " + (target.legacyShopPriceCoins - coins) + " 幣）");
            }
            if (check != 0) {
                return new LegacyPurchaseResult(false, false, coins, "商品價格設定異常");
            }
            int nextCoins = coins - target.legacyShopPriceCoins;
            ownedSkins.add(skinId);
            prefs.edit()
                    .putInt(KEY_COINS, nextCoins)
                    .putString(KEY_UNLOCKED_WIDGET_SKINS, serializeSkinIds(ownedSkins))
                    .apply();
            GamificationManager.evaluateAndUnlockAchievements(ctx);
            res = new LegacyPurchaseResult(true, false, nextCoins,
                    "🎉 已收藏絕版桌面皮膚「" + target.emoji + " " + target.name + "」！");
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        CloudSyncManager.scheduleAutoUpload(ctx);
        return res;
    }

    /** Caller must already hold EEPetManager.STATE_LOCK. Unlocks a widget/wheel skin granted by redeem code. */
    static boolean unlockWidgetSkinDirectlyLocked(Context ctx, int skinId) {
        if (ctx == null || skinId <= 0 || skinId >= WIDGET_SKINS.length) return false;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Set<Integer> ownedSkins = getUnlockedWidgetSkinIdsInternal(prefs);
        if (ownedSkins.contains(skinId)) return false;
        ownedSkins.add(skinId);
        prefs.edit()
                .putString(KEY_UNLOCKED_WIDGET_SKINS, serializeSkinIds(ownedSkins))
                .commit();
        return true;
    }

    // ==================== Date Helpers ====================

    private static String todayDateKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().getTime());
    }

    static String currentWeekKey() {
        // Strict ISO-8601 Gregorian week independent of device locale/calendar system
        GregorianCalendar cal = new GregorianCalendar(TimeZone.getDefault(), Locale.US);
        cal.setFirstDayOfWeek(Calendar.MONDAY);
        cal.setMinimalDaysInFirstWeek(4);
        int year = cal.get(Calendar.YEAR);
        int week = cal.get(Calendar.WEEK_OF_YEAR);
        if (cal.get(Calendar.MONTH) == Calendar.DECEMBER && week == 1) {
            year++;
        } else if (cal.get(Calendar.MONTH) == Calendar.JANUARY && week >= 52) {
            year--;
        }
        return String.format(Locale.US, "%04d-W%02d", year, week);
    }
}
