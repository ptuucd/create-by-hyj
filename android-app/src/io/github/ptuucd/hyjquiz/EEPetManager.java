package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.Random;

/**
 * Virtual "EE 閃電電子寵物" companion engine (v2.0):
 * - 10 progressive evolution forms from Lv.1 微電火花 up to Lv.10 終極創世雷皇
 * - Full appearance customization (6 color themes, 4 body silhouettes, 4 eye visors, 5 aura/gear modes,
 *   plus persistent unlocked form selection)
 * - Anti-spam tap XP protection: 30s reward cooldown + 5 rewarded pats/day cap + rapid-tap detector
 * - Live Quiz Companion rewards (+2 EXP correct / +1 EXP wrong, 4s cooldown & 120 EXP/day cap)
 */
public final class EEPetManager {

    private static final String PREFS_NAME = "hyj_ee_pet_prefs";
    private static final String KEY_NAME = "pet_name";
    private static final String KEY_BONUS_EXP = "pet_bonus_exp";
    private static final String KEY_BONUS_CHARGE = "pet_bonus_charge";
    private static final String KEY_PATS = "pet_total_pats";
    private static final String KEY_LAST_INTERACT_MS = "pet_last_interact_ms";

    // Anti-spam tap reward tracking
    private static final String KEY_PAT_REWARD_DATE = "pet_pat_reward_date";
    private static final String KEY_PAT_REWARD_COUNT = "pet_pat_reward_count";
    private static final String KEY_LAST_PAT_REWARD_MS = "pet_last_pat_reward_ms";
    private static final String KEY_RECENT_TAP_WINDOW_MS = "pet_recent_tap_window_ms";
    private static final String KEY_RECENT_TAP_BURST = "pet_recent_tap_burst";

    // Quiz answer reward anti-spam tracking
    private static final String KEY_QUIZ_REWARD_DATE = "pet_quiz_reward_date";
    private static final String KEY_QUIZ_REWARD_EXP = "pet_quiz_reward_exp";
    private static final String KEY_LAST_QUIZ_REWARD_MS = "pet_last_quiz_reward_ms";

    // Appearance customization & floating quiz companion preferences
    private static final String KEY_COLOR_THEME = "pet_color_theme";
    private static final String KEY_BODY_STYLE = "pet_body_style";
    private static final String KEY_EYE_STYLE = "pet_eye_style";
    private static final String KEY_ACCESSORY_STYLE = "pet_accessory_style"; // legacy fallback
    private static final String KEY_EQUIPPED_FORM_LV = "pet_equipped_form_lv"; // 0 = auto highest
    private static final String KEY_BACKGROUND_STYLE = "pet_background_style"; // 0 = auto match level, 1..10 = unlocked backdrop
    private static final String KEY_HEAD_STYLE = "pet_head_style";             // 0 = auto, 1 = none, 2..6 = specific headpiece
    private static final String KEY_BACK_STYLE = "pet_back_style";             // 0 = auto, 1 = none, 2..6 = specific back gear
    private static final String KEY_COMPANION_ENABLED = "pet_quiz_companion_enabled";
    private static final String KEY_COMPANION_SNAP_RIGHT = "pet_companion_snap_right";
    private static final String KEY_COMPANION_Y_RATIO = "pet_companion_y_ratio";

    // Verified website head-admin (owner) session state (synced live from ptuucd.github.io WebView)
    private static final String KEY_ADMIN_ACTIVE = "pet_owner_session_active";
    private static final String KEY_ADMIN_LABEL = "pet_owner_session_label";
    private static final String LEGACY_KEY_ADMIN_ACTIVE = "pet_admin_session_active";
    private static final String LEGACY_KEY_ADMIN_LABEL = "pet_admin_session_label";

    public static final int MAX_LEVEL = 15;
    public static final int MAX_BACKDROP_ID = 21; // 1..10 Lv.1-10, 11..15 blind-box/legacy, 16..20 Lv.11-15, 21 2027 limited
    public static final int MAX_BONUS_CHARGE = 62;
    public static final long PAT_REWARD_COOLDOWN_MS = 30_000L;
    public static final int MAX_DAILY_PAT_REWARDS = 5;
    public static final int PAT_EXP_REWARD = 2;
    public static final int PAT_CHARGE_REWARD = 4;

    public static final long QUIZ_ANSWER_COOLDOWN_MS = 4_000L;
    public static final int MAX_DAILY_QUIZ_EXP = 500;

    public static final int[] LEVEL_EXP_THRESHOLDS = {
            0,      // Lv.1
            60,     // Lv.2
            160,    // Lv.3
            320,    // Lv.4
            560,    // Lv.5
            900,    // Lv.6
            1350,   // Lv.7
            1950,   // Lv.8
            2700,   // Lv.9
            3600,   // Lv.10
            4700,   // Lv.11
            6000,   // Lv.12
            7600,   // Lv.13
            9500,   // Lv.14
            12000   // Lv.15
    };

    public static final String[] STAGE_TITLES = {
            "微電火花",
            "閃電學徒",
            "高壓工程師",
            "超載電能體",
            "電機雷神",
            "磁暴機甲",
            "等離子蒼龍",
            "量子超導霸主",
            "天穹電磁帝尊",
            "終極創世雷皇",
            "恆星核能導師",
            "時空超頻行者",
            "銀翼雷霆聖王",
            "宇宙奇點主宰",
            "永恆電機創世神"
    };

    public static final String[] STAGE_ICONS = {
            "⚡", "🌅", "🌃", "🌙", "🏔️",
            "⛈️", "🌸", "💠", "🪐", "👑",
            "🌟", "🌀", "⚔️", "🌌", "✨"
    };

    public static final String[] STAGE_BACKDROP_NAMES = {
            "⚡ 靜謐電室",
            "🌅 晨曦微光",
            "🌃 霓虹夜景",
            "🌙 靜謐星空",
            "🏔️ 極光雪峰",
            "⛈️ 雷霆雲海",
            "🌸 月下櫻庭",
            "💠 量子視界",
            "🪐 深空星雲",
            "👑 創世極光殿",
            "❄️ 極光聖誕雪夜",
            "🌌 賽博雨夜霓虹",
            "🌋 雷霆熔岩殿堂",
            "🌊 深海電磁遺跡",
            "🏯 雷鳴神社鳥居",
            "🌟 超新星耀殿",
            "🌀 時空裂隙門",
            "⚡ 蒼穹雷霆塔",
            "🌌 黑洞奇點海",
            "👑 永恆神域天穹",
            "🌃 跨年極光煙火城"
    };

    public static final String[] STAGE_TRAITS = {
            "解鎖背景：⚡ 靜謐電室・基礎機體與配色",
            "解鎖背景：🌅 晨曦微光 ＋ 頭飾 🎧 電競耳機",
            "解鎖背景：🌃 霓虹夜景 ＋ 頭飾 👑 雷皇王冠",
            "解鎖背景：🌙 靜謐星空 ＋ 背飾 🧣 幻能披風",
            "解鎖背景：🏔️ 極光雪峰 ＋ 背飾 🪽 機械光翼",
            "解鎖背景：⛈️ 雷霆雲海 ＋ 頭飾 ⚡ 雷神額飾 ＋ 背飾 ⚔️ 雙雷光刃",
            "解鎖背景：🌸 月下櫻庭 ＋ 頭飾 😈 賽博電角",
            "解鎖背景：💠 量子視界 ＋ 背飾 💠 浮游光翼砲",
            "解鎖背景：🪐 深空星雲 ＋ 頭飾 💫 量子光環",
            "解鎖背景：👑 創世極光殿 ＋ 背飾 ⭕ 雷紋神輪",
            "解鎖背景：🌟 超新星耀殿 ＋ 頭飾 🌟 星耀冠冕",
            "解鎖背景：🌀 時空裂隙門 ＋ 背飾 🌀 時空光環陣",
            "解鎖背景：⚡ 蒼穹雷霆塔 ＋ 頭飾 ⚡ 聖王雙雷角",
            "解鎖背景：🌌 黑洞奇點海 ＋ 背飾 🌌 星環神翼矩陣",
            "解鎖背景：👑 永恆神域天穹 ＋ 頭飾 👑 創世星神冠 ＋ 背飾 ✨ 創世十二光輪"
    };

    public static final String[] STAGE_LORE = {
            "誕生於實習室麵包板上的第一道微弱電弧，只要你答對一題，它就會開心地劈啪發光。",
            "戴上耳機在晨光中開始背歐姆定律與邏輯閘，已經能穩定輸出 5V 數位準位！",
            "穿梭於霓虹城市電網的見習高壓工程師，隨手就能化簡四變數卡諾圖。",
            "體內電容突破臨界值，進入高頻超載狀態，考前衝刺時散發耀眼電弧。",
            "展開機械光翼俯瞰極光雪峰，所有串並聯與戴維寧等效電路一眼看穿。",
            "駕馭磁暴雲海的重裝機甲形態，雙雷光刃出鞘，錯題本瞬間清空一半！",
            "於月下櫻庭領悟等離子共振之術，動靜之間如雷龍騰空，連勝氣勢無可阻擋。",
            "進入零電阻超導領域，四枚浮游光翼砲同步運算，每個選項都能精準命中。",
            "頭頂量子光環遨遊深空星雲，已掌握電磁學與數位系統的終極真理。",
            "立於創世極光殿之巔，雷紋神輪轉動之際，萬道考題盡歸掌中。",
            "吸收超新星核心能量的星界導師，能把千題精華凝縮成一道金色核能閃光。",
            "突破考場時間限制的時空超頻者，背後時空光環一轉，總能從容寫完壓軸題。",
            "登上蒼穹雷霆塔頂端的銀翼聖王，雙雷角引動九天閃電，百題連勝如履平地。",
            "凝視黑洞奇點海的宇宙主宰，星環神翼矩陣張開，將一切難題吸入並轉化為滿分。",
            "登頂永恆神域天穹的傳說終點——十二道創世光輪齊鳴，見證你一路刷題的傳奇里程碑！"
    };

    public static final String[] COLOR_THEME_NAMES = {
            "⚡ 雷霆電藍",
            "🔥 緋紅超載",
            "🌌 量子幻紫",
            "💚 駭客翡翠",
            "👑 聖耀黑金",
            "❄️ 冰霜極光",
            "🎄 聖誕暖紅金",
            "🌈 幻彩全息霓虹",
            "🌸 櫻吹雪幻粉"
    };

    public static final String[] BODY_STYLE_NAMES = {
            "🔋 經典電寶",
            "🛡️ 機甲戰核",
            "💎 量子晶體",
            "🐱 電能萌貓"
    };

    public static final String[] EYE_STYLE_NAMES = {
            "✨ 經典大眼",
            "🕶️ 戰術護目鏡",
            "⚡ 雷神銳眼",
            "😎 酷炫墨鏡"
    };

    // Headpieces: 0=Auto, 1=None, 2..6=Lv.2-9, 7..12=Blind-Box/Legacy (-1), 13..15=Lv.11/13/15, 16=2027 Limited (-1)
    public static final String[] HEAD_STYLE_NAMES = {
            "⚡ 依等級自動",
            "🚫 無頭飾",
            "🎧 電競耳機",
            "👑 雷皇王冠",
            "⚡ 雷神額飾",
            "😈 賽博電角",
            "💫 量子光環",
            "🎅 聖誕雷電帽",
            "🦌 極光馴鹿角",
            "🕶️ 全息電音冠",
            "🧙 星辰法師帽",
            "🦊 賽博九尾耳",
            "👒 雷霆武士斗笠",
            "🌟 星耀冠冕",
            "⚡ 聖王雙雷角",
            "👑 創世星神冠",
            "🎆 2027 星火脈衝冠"
    };
    public static final int[] HEAD_UNLOCK_LEVELS = {1, 1, 2, 3, 6, 7, 9, -1, -1, -1, -1, -1, -1, 11, 13, 15, -1};

    // Back Gear / Weapons: 0=Auto, 1=None, 2..6=Lv.4-10, 7..12=Blind-Box/Legacy (-1), 13..15=Lv.12/14/15, 16=2027 Limited (-1)
    public static final String[] BACK_STYLE_NAMES = {
            "⚡ 依等級自動",
            "🚫 無背飾",
            "🧣 幻能披風",
            "🪽 機械光翼",
            "⚔️ 雙雷光刃",
            "💠 浮游光翼砲",
            "⭕ 雷紋神輪",
            "🎄 聖誕星願光環",
            "🦋 量子電漿蝶翼",
            "⚔️ 雷神六劍陣",
            "🐉 蒼藍雷龍尾",
            "☄️ 軌道行星環",
            "🪽 熾天使六光翼",
            "🌀 時空光環陣",
            "🌌 星環神翼矩陣",
            "✨ 創世十二光輪",
            "💥 曜金星火光輪",
            "🐉 世界王霸主聖輪"
    };
    public static final int[] BACK_UNLOCK_LEVELS = {1, 1, 4, 5, 6, 8, 10, -1, -1, -1, -1, -1, -1, 12, 14, 15, -1, -1};

    public static final String[] ACCESSORY_STYLE_NAMES = {
            "⚡ 依等級自動",
            "🪽 機械光翼",
            "👑 雷皇王冠",
            "💫 量子光環",
            "✨ 純淨極簡"
    };

    private static final String[] QUOTES_HIGH = {
            "⚡ 電力爆棚！趁手感火熱再多刷幾題！",
            "🔋 滿電狀態超載中～這次段考穩拿高分！",
            "✨ 嘿嘿充能完成！一起把錯題清光吧！",
            "⚡ 第摩根定理記得嗎？(A+B)' = A'·B' 喔！",
            "💪 你的專注力直接幫我升壓到 220V 啦！"
    };

    private static final String[] QUOTES_MID = {
            "⚡ 穩定供電中～再刷個 10 分鐘就能充飽電！",
            "📝 畫卡諾圖時別忘記 2 的次方相鄰化簡喔～",
            "🔋 電力還不錯！寫題目或勾選複習清單能加速升級！",
            "💡 刷累了記得喝口水、眨眨眼睛休息一下～",
            "✨ 每寫一題都在幫我累積進化能量喔！"
    };

    private static final String[] QUOTES_LOW = {
            "🪫 好睏喔…電力偏低，快寫幾題幫我充個電嘛…",
            "💤 電池剩一點點了…點題庫刷幾題我就醒過來！",
            "🔋 只要打卡、刷題或完成複習清單，我馬上滿血復活⚡"
    };

    private static final String[] QUOTES_SPAM_BLOCKED = {
            "🛑 欸別狂戳啦！連點不會給經驗喔～去寫題目升超快 ⚡",
            "😵 頭暈了啦！別想刷點數，寫題庫才給大量經驗值喔！",
            "🙅 系統防刷機制啟動！想進化就去多刷幾題吧～"
    };

    private static final String[] QUOTES_QUIZ_CORRECT = {
            "⚡ 太強了！這題秒殺！",
            "🔥 漂亮！手感火熱繼續衝！",
            "✨ 穩穩拿下！離進化又更近一步！",
            "💪 正確率 UP！我感覺電力在飆升！",
            "🎯 完美命中！段考穩了！"
    };

    private static final String[] QUOTES_QUIZ_WRONG = {
            "💪 沒關係！現在錯比段考錯更賺！",
            "📝 快看詳解記起來，下次一定秒殺！",
            "⚡ 別氣餒！收進錯題本等等復仇！",
            "🔋 吸取教訓也是升級能量，繼續加油！"
    };

    private static final Random RANDOM = new Random();

    private EEPetManager() {
    }

    /** Maps evolution level (1..15) to its scenic backdrop ID (1..10, 16..20; keeping 11..15 & 21 blind-box/limited). */
    public static int defaultBackdropForLevel(int lv) {
        int c = clamp(lv, 1, MAX_LEVEL);
        return c <= 10 ? c : (c + 5);
    }

    /** Returns required pet level for a backdrop ID (1..10 -> 1..10, 16..20 -> 11..15), or -1 for blind-box/limited (11..15, 21). */
    public static int backdropUnlockLevel(int backdropId) {
        if (backdropId >= 1 && backdropId <= 10) return backdropId;
        if (backdropId >= 16 && backdropId <= 20) return backdropId - 5;
        return -1;
    }

    public static int defaultHeadForLevel(int lv) {
        if (lv <= 1) return 1; // None
        if (lv == 2) return 2; // Gaming Headphones
        if (lv <= 5) return 3; // Thunder Crown
        if (lv == 6 || lv == 8) return 4; // V-Fin Mecha Crest
        if (lv == 7) return 5; // Cyber Horns
        if (lv == 9) return 6; // Quantum Halo
        if (lv == 10) return 3; // Lv.10 Imperial Crown
        if (lv == 11 || lv == 12) return 13; // 🌟 星耀冠冕
        if (lv == 13 || lv == 14) return 14; // ⚡ 聖王雙雷角
        return 15;             // Lv.15 👑 創世星神冠
    }

    public static int defaultBackForLevel(int lv) {
        if (lv <= 3) return 1; // None
        if (lv == 4) return 2; // Energy Cape
        if (lv == 5 || lv == 7 || lv == 9) return 3; // Mecha Energy Wings
        if (lv == 6) return 4; // Twin Plasma Katanas
        if (lv == 8) return 5; // Floating Fin Funnels
        if (lv == 10 || lv == 11) return 6; // Raijin Thunder Ring
        if (lv == 12 || lv == 13) return 13; // 🌀 時空光環陣
        if (lv == 14) return 14; // 🌌 星環神翼矩陣
        return 15;             // Lv.15 ✨ 創世十二光輪
    }

    public static final class PetAppearance {
        public final int colorTheme;      // 0..5 default, 6..7 blind-box
        public final int bodyStyle;       // 0..3
        public final int eyeStyle;        // 0..3
        public final int accessoryStyle;  // legacy 0..4
        public final int equippedFormLv;  // 0 = auto highest, 1..10 = locked unlocked form
        public final int backgroundStyle; // 0 = follow level, 1..10 = level backdrop, 11..13 = blind-box backdrop
        public final int headStyle;       // 0 = auto, 1 = none, 2..6 = level headpiece, 7..9 = blind-box headpiece
        public final int backStyle;       // 0 = auto, 1 = none, 2..6 = level back gear, 7..9 = blind-box back gear

        public PetAppearance(int colorTheme, int bodyStyle, int eyeStyle,
                             int accessoryStyle, int equippedFormLv) {
            this(colorTheme, bodyStyle, eyeStyle, accessoryStyle, equippedFormLv, 0, 0, 0);
        }

        public PetAppearance(int colorTheme, int bodyStyle, int eyeStyle,
                             int accessoryStyle, int equippedFormLv, int backgroundStyle) {
            this(colorTheme, bodyStyle, eyeStyle, accessoryStyle, equippedFormLv, backgroundStyle, 0, 0);
        }

        public PetAppearance(int colorTheme, int bodyStyle, int eyeStyle,
                             int accessoryStyle, int equippedFormLv, int backgroundStyle,
                             int headStyle, int backStyle) {
            this.colorTheme = clamp(colorTheme, 0, COLOR_THEME_NAMES.length - 1);
            this.bodyStyle = clamp(bodyStyle, 0, BODY_STYLE_NAMES.length - 1);
            this.eyeStyle = clamp(eyeStyle, 0, EYE_STYLE_NAMES.length - 1);
            this.accessoryStyle = clamp(accessoryStyle, 0, ACCESSORY_STYLE_NAMES.length - 1);
            this.equippedFormLv = clamp(equippedFormLv, 0, MAX_LEVEL);
            this.backgroundStyle = clamp(backgroundStyle, 0, MAX_BACKDROP_ID);
            this.headStyle = clamp(headStyle, 0, HEAD_STYLE_NAMES.length - 1);
            this.backStyle = clamp(backStyle, 0, BACK_STYLE_NAMES.length - 1);
        }

        public int resolveDisplayLevel(int actualLevel) {
            if (equippedFormLv >= 1 && equippedFormLv <= actualLevel) {
                return equippedFormLv;
            }
            return clamp(actualLevel, 1, MAX_LEVEL);
        }

        public int resolveBackdropLevel(int actualLevel) {
            if (backgroundStyle >= 1 && backgroundStyle <= MAX_BACKDROP_ID) {
                int req = backdropUnlockLevel(backgroundStyle);
                if (req < 0 || actualLevel >= req) {
                    return backgroundStyle;
                }
            }
            return defaultBackdropForLevel(resolveDisplayLevel(actualLevel));
        }

        public int resolveEffectiveHead(int actualLevel, int displayLevel) {
            if (headStyle == 1) return 1;
            if (headStyle >= 2 && headStyle < HEAD_UNLOCK_LEVELS.length) {
                int req = HEAD_UNLOCK_LEVELS[headStyle];
                if (req < 0 || actualLevel >= req) {
                    return headStyle;
                }
            }
            return defaultHeadForLevel(displayLevel);
        }

        public int resolveEffectiveBack(int actualLevel, int displayLevel) {
            if (backStyle == 1) return 1;
            if (backStyle >= 2 && backStyle < BACK_UNLOCK_LEVELS.length) {
                int req = BACK_UNLOCK_LEVELS[backStyle];
                if (req < 0 || actualLevel >= req) {
                    return backStyle;
                }
            }
            return defaultBackForLevel(displayLevel);
        }
    }

    public static final class PetState {
        public final String name;
        public final int level; // 1..10
        public final String stageTitle;
        public final int totalExp;
        public final int currentLevelExp;
        public final int nextLevelExp;
        public final int batteryPercent; // 15..100
        public final int totalPats;
        public final int dailyPatRewardsUsed;
        public final int dailyPatRewardsMax;
        public final int dailyQuizExpEarned;
        public final int dailyQuizExpMax;
        public final boolean sleepy;
        public final boolean supercharged;
        public final PetAppearance appearance;

        PetState(String name, int level, String stageTitle, int totalExp,
                 int currentLevelExp, int nextLevelExp, int batteryPercent, int totalPats,
                 int dailyPatRewardsUsed, int dailyQuizExpEarned, PetAppearance appearance) {
            this.name = name;
            this.level = level;
            this.stageTitle = stageTitle;
            this.totalExp = totalExp;
            this.currentLevelExp = currentLevelExp;
            this.nextLevelExp = nextLevelExp;
            this.batteryPercent = batteryPercent;
            this.totalPats = totalPats;
            this.dailyPatRewardsUsed = dailyPatRewardsUsed;
            this.dailyPatRewardsMax = MAX_DAILY_PAT_REWARDS;
            this.dailyQuizExpEarned = dailyQuizExpEarned;
            this.dailyQuizExpMax = MAX_DAILY_QUIZ_EXP;
            this.sleepy = batteryPercent < 30;
            this.supercharged = batteryPercent >= 85;
            this.appearance = appearance;
        }

        public int effectiveDisplayLevel() {
            return appearance.resolveDisplayLevel(level);
        }

        public int effectiveBackdropLevel() {
            return appearance.resolveBackdropLevel(level);
        }

        public int effectiveHeadStyle() {
            return appearance.resolveEffectiveHead(level, effectiveDisplayLevel());
        }

        public int effectiveBackStyle() {
            return appearance.resolveEffectiveBack(level, effectiveDisplayLevel());
        }
    }

    public static final class TapResult {
        public final String quote;
        public final int expGained;
        public final int chargeGained;
        public final int cooldownRemainingSec;
        public final int dailyRemaining;
        public final boolean spamBlocked;
        public final boolean dailyCapReached;
        public final boolean leveledUp;
        public final int newLevel;

        TapResult(String quote, int expGained, int chargeGained, int cooldownRemainingSec,
                  int dailyRemaining, boolean spamBlocked, boolean dailyCapReached,
                  boolean leveledUp, int newLevel) {
            this.quote = quote;
            this.expGained = expGained;
            this.chargeGained = chargeGained;
            this.cooldownRemainingSec = cooldownRemainingSec;
            this.dailyRemaining = dailyRemaining;
            this.spamBlocked = spamBlocked;
            this.dailyCapReached = dailyCapReached;
            this.leveledUp = leveledUp;
            this.newLevel = newLevel;
        }
    }

    public static final class QuizRewardResult {
        public final String message;
        public final int expGained;
        public final boolean leveledUp;
        public final int newLevel;
        public final String newStageTitle;
        public final int comboCount;
        public final int comboTier;
        public final String newlyUnlockedBadgeLabel;

        QuizRewardResult(String message, int expGained, boolean leveledUp, int newLevel,
                         String newStageTitle, int comboCount, int comboTier,
                         String newlyUnlockedBadgeLabel) {
            this.message = message;
            this.expGained = expGained;
            this.leveledUp = leveledUp;
            this.newLevel = newLevel;
            this.newStageTitle = newStageTitle;
            this.comboCount = comboCount;
            this.comboTier = comboTier;
            this.newlyUnlockedBadgeLabel = newlyUnlockedBadgeLabel;
        }
    }

    /**
     * Pure-JVM testable evaluation of whether a tap earns XP/charge or is blocked by anti-spam rules.
     */
    static final class TapRewardDecision {
        final boolean granted;
        final int expGain;
        final int chargeGain;
        final int cooldownRemainingSec;
        final boolean dailyCapReached;
        final boolean rapidSpam;

        TapRewardDecision(boolean granted, int expGain, int chargeGain,
                          int cooldownRemainingSec, boolean dailyCapReached, boolean rapidSpam) {
            this.granted = granted;
            this.expGain = expGain;
            this.chargeGain = chargeGain;
            this.cooldownRemainingSec = cooldownRemainingSec;
            this.dailyCapReached = dailyCapReached;
            this.rapidSpam = rapidSpam;
        }
    }

    static TapRewardDecision evaluateTapReward(long nowMs, long lastRewardMs,
                                               int dailyUsedCount, int burstTapsInWindow) {
        if (dailyUsedCount >= MAX_DAILY_PAT_REWARDS) {
            return new TapRewardDecision(false, 0, 0, 0, true, burstTapsInWindow >= 4);
        }
        boolean clockRolledBack = lastRewardMs > 0L && nowMs < lastRewardMs;
        long elapsed = (lastRewardMs > 0L && !clockRolledBack) ? (nowMs - lastRewardMs) : PAT_REWARD_COOLDOWN_MS;
        if (lastRewardMs > 0L && !clockRolledBack && elapsed < PAT_REWARD_COOLDOWN_MS) {
            int remSec = (int) Math.ceil((PAT_REWARD_COOLDOWN_MS - elapsed) / 1000.0);
            return new TapRewardDecision(false, 0, 0, Math.max(1, remSec), false, burstTapsInWindow >= 4);
        }
        return new TapRewardDecision(true, PAT_EXP_REWARD, PAT_CHARGE_REWARD, 0, false, false);
    }

    /** Shared reentrant monitor for EEPetManager & GamificationManager to prevent AB-BA lock inversion deadlocks. */
    static final Object STATE_LOCK = new Object();

    public static PetState getState(Context ctx) {
        synchronized (STATE_LOCK) {
            if (ctx == null) {
                return new PetState("EE 電寶", 1, STAGE_TITLES[0], 0, 0, LEVEL_EXP_THRESHOLDS[1],
                        50, 0, 0, 0, new PetAppearance(0, 0, 0, 0, 0));
            }
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String name = prefs.getString(KEY_NAME, "EE 電寶");
            int bonusExp = prefs.getInt(KEY_BONUS_EXP, 0);
            int bonusCharge = prefs.getInt(KEY_BONUS_CHARGE, 0);
            int pats = prefs.getInt(KEY_PATS, 0);

            String today = todayDateKey();
            int dailyPatUsed = today.equals(prefs.getString(KEY_PAT_REWARD_DATE, ""))
                    ? prefs.getInt(KEY_PAT_REWARD_COUNT, 0) : 0;
            int dailyQuizExp = today.equals(prefs.getString(KEY_QUIZ_REWARD_DATE, ""))
                    ? prefs.getInt(KEY_QUIZ_REWARD_EXP, 0) : 0;

            StudyStatsManager.StatsSnapshot study = StudyStatsManager.getSnapshot(ctx);
            int totalExp = Math.max(0, study.totalMinutes * 3 + study.totalCheckInDays * 15 + bonusExp);

            int level = computeLevel(totalExp);
            int curBase = LEVEL_EXP_THRESHOLDS[level - 1];
            int nextTarget = level < LEVEL_EXP_THRESHOLDS.length
                    ? LEVEL_EXP_THRESHOLDS[level]
                    : (curBase + 1000);

            long lastInteract = prefs.getLong(KEY_LAST_INTERACT_MS, System.currentTimeMillis());
            long idleHours = Math.max(0L, (System.currentTimeMillis() - lastInteract) / 3_600_000L);
            int decay = (int) Math.min(35L, idleHours / 4L);
            int rawBattery = 38 + Math.min(45, study.todayMinutes * 3) + Math.min(25, study.currentStreak * 5)
                    + Math.min(MAX_BONUS_CHARGE, bonusCharge) - decay;
            int battery = Math.max(15, Math.min(100, rawBattery));

            PetAppearance appearance = loadAppearance(ctx, prefs, level);

            return new PetState(
                    name,
                    level,
                    STAGE_TITLES[level - 1],
                    totalExp,
                    Math.max(0, totalExp - curBase),
                    Math.max(1, nextTarget - curBase),
                    battery,
                    pats,
                    Math.min(MAX_DAILY_PAT_REWARDS, Math.max(0, dailyPatUsed)),
                    Math.min(MAX_DAILY_QUIZ_EXP, Math.max(0, dailyQuizExp)),
                    appearance
            );
        }
    }

    private static PetAppearance loadAppearance(Context ctx, SharedPreferences prefs, int level) {
        int legacyAcc = prefs.getInt(KEY_ACCESSORY_STYLE, 0);
        int defaultHead = (legacyAcc == 4) ? 1 : 0;
        int defaultBack = (legacyAcc == 4) ? 1 : 0;

        int colorTheme = prefs.getInt(KEY_COLOR_THEME, 0);
        int bgStyle = prefs.getInt(KEY_BACKGROUND_STYLE, 0);
        int headStyle = prefs.getInt(KEY_HEAD_STYLE, defaultHead);
        int backStyle = prefs.getInt(KEY_BACK_STYLE, defaultBack);

        if (colorTheme > 5 && !GamificationManager.isColorThemeUnlocked(ctx, colorTheme)) {
            colorTheme = 0;
        }
        if (bgStyle > 0 && !GamificationManager.isBackdropUnlocked(ctx, bgStyle, level)) {
            bgStyle = 0;
        }
        if (headStyle >= 2 && headStyle < HEAD_UNLOCK_LEVELS.length && HEAD_UNLOCK_LEVELS[headStyle] < 0
                && !GamificationManager.isHeadUnlocked(ctx, headStyle, level)) {
            headStyle = 0;
        }
        if (backStyle >= 2 && backStyle < BACK_UNLOCK_LEVELS.length && BACK_UNLOCK_LEVELS[backStyle] < 0
                && !GamificationManager.isBackUnlocked(ctx, backStyle, level)) {
            backStyle = 0;
        }

        return new PetAppearance(
                colorTheme,
                prefs.getInt(KEY_BODY_STYLE, 0),
                prefs.getInt(KEY_EYE_STYLE, 0),
                legacyAcc,
                prefs.getInt(KEY_EQUIPPED_FORM_LV, 0),
                bgStyle,
                headStyle,
                backStyle
        );
    }

    /**
     * Generates a lively contextual greeting reacting to time of day, upcoming exam countdown,
     * study streak, and Lv.11-15 legendary evolution milestones.
     */
    public static String getContextualQuote(Context ctx, PetState pet) {
        if (ctx == null || pet == null) return "⚡ 準備好一起刷題了嗎？";
        java.util.List<String> pool = new java.util.ArrayList<>();

        // 1. Time-of-day reactions
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour >= 5 && hour < 10) {
            pool.add("🌅 早安！趁早上頭腦最清醒，先刷 5 題暖機開電吧 ⚡");
            pool.add("☀️ 早起的電寶有電吃～今天也要穩穩拿下滿分手感！");
        } else if (hour >= 11 && hour < 14) {
            pool.add("🍱 午安～吃飽別急著打瞌睡，看兩張便利貼再午休剛剛好！");
        } else if (hour >= 17 && hour < 20) {
            pool.add("🌇 放學後黃金複習時間！把今天教的新公式馬上刷進腦袋裡 ✨");
        } else if (hour >= 22 || hour < 5) {
            pool.add("🌙 深夜還在努力呀！記得開護眼深色模式，刷完這回就早點睡喔 💤");
            pool.add("🌌 夜深人靜電阻最低、專注力最高～但別熬太晚，我會擔心你的電量！");
        }

        // 2. Upcoming exam countdown reactions
        try {
            java.util.List<StudyHubStore.CountdownItem> upcoming = StudyHubStore.getUpcomingCountdowns(ctx);
            if (!upcoming.isEmpty()) {
                StudyHubStore.CountdownItem first = upcoming.get(0);
                int days = first.daysRemainingFrom(Calendar.getInstance());
                String title = DiscordMarkdown.strip(first.title != null ? first.title : "段考");
                if (days == 0) {
                    pool.add("🔥 今天就是「" + title + "」！別緊張，你的實力早就滿格，放心衝吧 ⚡");
                } else if (days <= 3) {
                    pool.add("⏳ 距離「" + title + "」只剩 " + days + " 天！最後衝刺，把錯題圖庫全掃過一遍！");
                } else if (days <= 7) {
                    pool.add("📅 離「" + title + "」還有 " + days + " 天，每天穩穩刷個 15 題就超穩！");
                }
            }
        } catch (Throwable ignored) {
        }

        // 3. Streak & Lv.11-15 special reactions
        try {
            StudyStatsManager.StatsSnapshot stats = StudyStatsManager.getSnapshot(ctx);
            if (stats.currentStreak >= 7) {
                pool.add("🔥 連續打卡 " + stats.currentStreak + " 天！這股恆心連高壓變電所都甘拜下風！");
            } else if (stats.currentStreak >= 3) {
                pool.add("⚡ 已經連刷 " + stats.currentStreak + " 天啦！手感正燙，繼續保持！");
            }
        } catch (Throwable ignored) {
        }

        if (pet.level >= 15) {
            pool.add("✨ 十二道創世光輪為你綻放！Lv.15 永恆電機創世神隨時待命 👑");
        } else if (pet.level >= 11) {
            pool.add(STAGE_ICONS[pet.level - 1] + " 已踏入超凡星域 Lv." + pet.level + "「" + pet.stageTitle + "」！目標直指 Lv.15！");
        }

        // Mix with mood quote so repeated taps stay fresh
        pool.add(getAmbientGreeting(pet));
        return pool.get(RANDOM.nextInt(pool.size()));
    }

    public static void saveAppearance(Context ctx, int colorTheme, int bodyStyle,
                                      int eyeStyle, int accessoryStyle, int equippedFormLv) {
        synchronized (STATE_LOCK) {
            SharedPreferences p = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            saveAppearance(ctx, colorTheme, bodyStyle, eyeStyle, accessoryStyle, equippedFormLv,
                    p.getInt(KEY_BACKGROUND_STYLE, 0),
                    p.getInt(KEY_HEAD_STYLE, 0),
                    p.getInt(KEY_BACK_STYLE, 0));
        }
    }

    public static void saveAppearance(Context ctx, int colorTheme, int bodyStyle,
                                      int eyeStyle, int accessoryStyle,
                                      int equippedFormLv, int backgroundStyle,
                                      int headStyle, int backStyle) {
        synchronized (STATE_LOCK) {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(KEY_COLOR_THEME, clamp(colorTheme, 0, COLOR_THEME_NAMES.length - 1))
                    .putInt(KEY_BODY_STYLE, clamp(bodyStyle, 0, BODY_STYLE_NAMES.length - 1))
                    .putInt(KEY_EYE_STYLE, clamp(eyeStyle, 0, EYE_STYLE_NAMES.length - 1))
                    .putInt(KEY_ACCESSORY_STYLE, clamp(accessoryStyle, 0, ACCESSORY_STYLE_NAMES.length - 1))
                    .putInt(KEY_EQUIPPED_FORM_LV, clamp(equippedFormLv, 0, MAX_LEVEL))
                    .putInt(KEY_BACKGROUND_STYLE, clamp(backgroundStyle, 0, MAX_BACKDROP_ID))
                    .putInt(KEY_HEAD_STYLE, clamp(headStyle, 0, HEAD_STYLE_NAMES.length - 1))
                    .putInt(KEY_BACK_STYLE, clamp(backStyle, 0, BACK_STYLE_NAMES.length - 1))
                    .apply();
        }
    }

    public static void setEquippedFormLevel(Context ctx, int formLv) {
        synchronized (STATE_LOCK) {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(KEY_EQUIPPED_FORM_LV, clamp(formLv, 0, MAX_LEVEL))
                    .apply();
        }
    }

    public static void setBackgroundStyle(Context ctx, int backgroundStyle) {
        synchronized (STATE_LOCK) {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(KEY_BACKGROUND_STYLE, clamp(backgroundStyle, 0, MAX_BACKDROP_ID))
                    .apply();
        }
    }

    public static boolean isCompanionEnabled(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY_COMPANION_ENABLED, true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static void setCompanionEnabled(Context ctx, boolean enabled) {
        try {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_COMPANION_ENABLED, enabled)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    public static boolean isCompanionSnappedRight(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getBoolean(KEY_COMPANION_SNAP_RIGHT, true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static float getCompanionYRatio(Context ctx) {
        try {
            float v = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getFloat(KEY_COMPANION_Y_RATIO, 0.62f);
            return Math.max(0.14f, Math.min(0.76f, v));
        } catch (Throwable ignored) {
            return 0.62f;
        }
    }

    public static void saveCompanionPosition(Context ctx, boolean snapRight, float yRatio) {
        try {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_COMPANION_SNAP_RIGHT, snapRight)
                    .putFloat(KEY_COMPANION_Y_RATIO, Math.max(0.14f, Math.min(0.76f, yRatio)))
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    public static int computeLevel(int totalExp) {
        int lv = 1;
        for (int i = LEVEL_EXP_THRESHOLDS.length - 1; i >= 0; i--) {
            if (totalExp >= LEVEL_EXP_THRESHOLDS[i]) {
                lv = i + 1;
                break;
            }
        }
        return lv;
    }

    public static void renamePet(Context ctx, String newName) {
        synchronized (STATE_LOCK) {
            if (newName == null || newName.trim().isEmpty()) return;
            String clean = newName.trim();
            if (clean.length() > 14) clean = clean.substring(0, 14);
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_NAME, clean)
                    .apply();
        }
    }

    /**
     * Awards bonus EXP & battery when user completes a checklist task or study milestone.
     * Returns the actual boosted EXP granted so callers can enforce caps and display exact numbers.
     */
    public static int rewardStudyMilestone(Context ctx, int expGain, int chargeGain) {
        synchronized (STATE_LOCK) {
            int boostedExp = expGain > 0 ? PetPowerupManager.applyExpChipBonus(ctx, expGain) : 0;
            return grantBonusExpExactLocked(ctx, boostedExp, chargeGain);
        }
    }

    /**
     * Grants an exact EXP amount without applying chip multipliers (for server rewards or pre-clamped totals).
     * Must be called with STATE_LOCK held.
     */
    public static int grantBonusExpExactLocked(Context ctx, int exactExp, int chargeGain) {
        if (ctx == null) return 0;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int curExp = Math.max(0, prefs.getInt(KEY_BONUS_EXP, 0));
        int curCharge = Math.max(0, prefs.getInt(KEY_BONUS_CHARGE, 0));
        int safeAdd = Math.max(0, exactExp);
        long nextExp = Math.min(9_999_999L, (long) curExp + safeAdd);
        int actualAdded = (int) Math.max(0L, nextExp - curExp);
        prefs.edit()
                .putInt(KEY_BONUS_EXP, (int) nextExp)
                .putInt(KEY_BONUS_CHARGE, Math.min(MAX_BONUS_CHARGE, curCharge + Math.max(0, chargeGain)))
                .putLong(KEY_LAST_INTERACT_MS, System.currentTimeMillis())
                .commit();
        return actualAdded;
    }

    /**
     * Syncs verified website head-admin (owner) login status from https://ptuucd.github.io/* WebView.
     */
    public static void setAdminSession(Context ctx, boolean active, String label) {
        synchronized (STATE_LOCK) {
            if (ctx == null) return;
            String cleanLabel = (active && label != null) ? label.trim() : "";
            if (cleanLabel.length() > 24) cleanLabel = cleanLabel.substring(0, 24);
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(LEGACY_KEY_ADMIN_ACTIVE)
                    .remove(LEGACY_KEY_ADMIN_LABEL)
                    .putBoolean(KEY_ADMIN_ACTIVE, active)
                    .putString(KEY_ADMIN_LABEL, cleanLabel)
                    .apply();
        }
    }

    public static boolean isAdminSession(Context ctx) {
        synchronized (STATE_LOCK) {
            if (ctx == null) return false;
            try {
                return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getBoolean(KEY_ADMIN_ACTIVE, false);
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    public static String getAdminLabel(Context ctx) {
        synchronized (STATE_LOCK) {
            if (ctx == null) return "";
            try {
                String lbl = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getString(KEY_ADMIN_LABEL, "");
                return (lbl == null || lbl.trim().isEmpty()) ? "總管理員" : lbl.trim();
            } catch (Throwable ignored) {
                return "總管理員";
            }
        }
    }

    /**
     * Pure-JVM testable bonus EXP clamping for admin self-service EXP adjustment.
     * Guarantees total EXP always stays within [0, 999999].
     */
    static int clampAdminBonusExp(int currentBonus, int studyBaseExp, int deltaExp) {
        int clampedDelta = clamp(deltaExp, -100_000, 100_000);
        long candidateTotal = (long) Math.max(0, studyBaseExp) + (long) currentBonus + (long) clampedDelta;
        long clampedTotal = Math.max(0L, Math.min(999_999L, candidateTotal));
        return (int) (clampedTotal - Math.max(0, studyBaseExp));
    }

    /**
     * Allows a logged-in website administrator to add or deduct pet EXP directly.
     * Returns new total EXP, or -1 if the current session is not an admin.
     */
    public static int adminAdjustExp(Context ctx, int deltaExp) {
        synchronized (STATE_LOCK) {
            if (ctx == null || !isAdminSession(ctx)) return -1;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            StudyStatsManager.StatsSnapshot study = StudyStatsManager.getSnapshot(ctx);
            int studyBaseExp = Math.max(0, study.totalMinutes * 3 + study.totalCheckInDays * 15);
            int curBonus = prefs.getInt(KEY_BONUS_EXP, 0);
            int nextBonus = clampAdminBonusExp(curBonus, studyBaseExp, deltaExp);

            SharedPreferences.Editor ed = prefs.edit()
                    .putInt(KEY_BONUS_EXP, nextBonus)
                    .putLong(KEY_LAST_INTERACT_MS, System.currentTimeMillis());
            if (deltaExp > 0) {
                ed.putInt(KEY_BONUS_CHARGE, MAX_BONUS_CHARGE);
            }
            ed.apply();
            return Math.max(0, studyBaseExp + nextBonus);
        }
    }

    /**
     * Awards real quiz-answering EXP when the user answers a question on a quiz page
     * (4-second anti-spam cooldown + 500 EXP/day cap).
     */
    public static QuizRewardResult rewardQuizAnswer(Context ctx, boolean correct) {
        synchronized (STATE_LOCK) {
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            long now = System.currentTimeMillis();
            String today = todayDateKey();

            int prevLevel = getState(ctx).level;
            GamificationManager.ComboEventResult combo = GamificationManager.recordQuizAnswer(ctx, correct);

            String savedDate = prefs.getString(KEY_QUIZ_REWARD_DATE, "");
            int todayEarned = today.equals(savedDate) ? prefs.getInt(KEY_QUIZ_REWARD_EXP, 0) : 0;
            long lastQuizMs = prefs.getLong(KEY_LAST_QUIZ_REWARD_MS, 0L);

            int baseDesiredExp = correct ? (2 + combo.extraComboExp) : 1;
            int desiredExp = PetPowerupManager.applyExpChipBonus(ctx, baseDesiredExp);
            int chargeGain = correct ? (combo.comboTier >= 2 ? 4 : 2) : 1;
            int awarded = 0;

            boolean cooldownOk = (lastQuizMs == 0L) || (now < lastQuizMs) || (now - lastQuizMs >= QUIZ_ANSWER_COOLDOWN_MS);
            if (cooldownOk && todayEarned < MAX_DAILY_QUIZ_EXP) {
                awarded = Math.min(desiredExp, MAX_DAILY_QUIZ_EXP - todayEarned);
                int curExp = prefs.getInt(KEY_BONUS_EXP, 0);
                int curCharge = prefs.getInt(KEY_BONUS_CHARGE, 0);
                prefs.edit()
                        .putInt(KEY_BONUS_EXP, curExp + awarded)
                        .putInt(KEY_BONUS_CHARGE, Math.min(MAX_BONUS_CHARGE, curCharge + chargeGain))
                        .putString(KEY_QUIZ_REWARD_DATE, today)
                        .putInt(KEY_QUIZ_REWARD_EXP, todayEarned + awarded)
                        .putLong(KEY_LAST_QUIZ_REWARD_MS, now)
                        .putLong(KEY_LAST_INTERACT_MS, now)
                        .apply();
            }

            PetState after = getState(ctx);
            boolean leveledUp = after.level > prevLevel;
            if (leveledUp) {
                GamificationManager.evaluateAndUnlockAchievements(ctx);
            }

            String badgeLabel = "";
            if (combo.newlyUnlockedBadges != null && !combo.newlyUnlockedBadges.isEmpty()) {
                GamificationManager.BadgeDef b = combo.newlyUnlockedBadges.get(0);
                badgeLabel = b.icon + " 解鎖成就「" + b.name + "」";
            }

            String baseQuote;
            if (correct && combo.comboTier >= 1 && combo.comboHeadline != null && !combo.comboHeadline.isEmpty()) {
                baseQuote = combo.comboHeadline;
            } else {
                baseQuote = correct
                        ? QUOTES_QUIZ_CORRECT[RANDOM.nextInt(QUOTES_QUIZ_CORRECT.length)]
                        : QUOTES_QUIZ_WRONG[RANDOM.nextInt(QUOTES_QUIZ_WRONG.length)];
            }

            String msg;
            if (leveledUp) {
                msg = "🎉 進化解鎖！Lv." + after.level + " " + after.stageTitle + " ⚡";
            } else if (!badgeLabel.isEmpty()) {
                msg = "🏆 " + badgeLabel + (awarded > 0 ? " (+" + awarded + " EXP)" : "");
            } else if (awarded > 0) {
                msg = baseQuote + " (+" + awarded + " EXP)";
            } else {
                msg = baseQuote;
            }
            return new QuizRewardResult(msg, awarded, leveledUp, after.level, after.stageTitle,
                    combo.currentCombo, combo.comboTier, badgeLabel);
        }
    }

    /**
     * Records a playful pat/tap with strict anti-spam XP protection:
     * - 30s cooldown between rewarded taps
     * - Max 5 rewarded taps per day (+2 EXP & +4% charge each = max +10 EXP/day)
     * - Rapid tapping still animates & responds playfully, but awards ZERO EXP/charge.
     */
    public static TapResult onPetTappedDetailed(Context ctx) {
        synchronized (STATE_LOCK) {
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            long now = System.currentTimeMillis();
            String today = todayDateKey();

            int prevLevel = getState(ctx).level;
            int pats = prefs.getInt(KEY_PATS, 0) + 1;
            GamificationManager.recordPetPat(ctx);

            long winStart = prefs.getLong(KEY_RECENT_TAP_WINDOW_MS, 0L);
            int burst = prefs.getInt(KEY_RECENT_TAP_BURST, 0);
            if (now < winStart || now - winStart > 6_000L) {
                winStart = now;
                burst = 1;
            } else {
                burst++;
            }

            String savedDate = prefs.getString(KEY_PAT_REWARD_DATE, "");
            boolean isNewDay = !today.equals(savedDate);
            int dailyUsed = isNewDay ? 0 : prefs.getInt(KEY_PAT_REWARD_COUNT, 0);
            long lastRewardMs = prefs.getLong(KEY_LAST_PAT_REWARD_MS, 0L);

            TapRewardDecision decision = evaluateTapReward(now, lastRewardMs, dailyUsed, burst);

            SharedPreferences.Editor ed = prefs.edit()
                    .putInt(KEY_PATS, pats)
                    .putLong(KEY_RECENT_TAP_WINDOW_MS, winStart)
                    .putInt(KEY_RECENT_TAP_BURST, burst)
                    .putString(KEY_PAT_REWARD_DATE, today);
            if (isNewDay) {
                ed.putInt(KEY_PAT_REWARD_COUNT, 0);
            }

            if (decision.granted) {
                int curExp = prefs.getInt(KEY_BONUS_EXP, 0);
                int curCharge = prefs.getInt(KEY_BONUS_CHARGE, 0);
                int nextCharge = Math.max(curCharge, Math.min(MAX_BONUS_CHARGE, curCharge + decision.chargeGain));
                dailyUsed++;
                ed.putInt(KEY_BONUS_EXP, curExp + decision.expGain)
                  .putInt(KEY_BONUS_CHARGE, nextCharge)
                  .putInt(KEY_PAT_REWARD_COUNT, dailyUsed)
                  .putLong(KEY_LAST_PAT_REWARD_MS, now)
                  .putLong(KEY_LAST_INTERACT_MS, now);
            }
            ed.apply();

            PetState after = getState(ctx);
            boolean leveledUp = after.level > prevLevel;
            if (leveledUp) {
                GamificationManager.evaluateAndUnlockAchievements(ctx);
            }
            int remainingToday = Math.max(0, MAX_DAILY_PAT_REWARDS - dailyUsed);

            String quote;
            if (leveledUp) {
                quote = "🎉 進化解鎖！Lv." + after.level + " " + after.stageTitle + " ⚡";
            } else if (decision.granted) {
                String[] pool = after.sleepy ? QUOTES_LOW : (after.supercharged ? QUOTES_HIGH : QUOTES_MID);
                quote = pool[RANDOM.nextInt(pool.length)]
                        + " (+" + decision.expGain + " EXP・今日剩 " + remainingToday + " 次)";
            } else if (decision.rapidSpam) {
                quote = QUOTES_SPAM_BLOCKED[RANDOM.nextInt(QUOTES_SPAM_BLOCKED.length)];
            } else if (decision.dailyCapReached) {
                quote = "✨ 今日摸摸獎勵已領滿 (5/5)！寫題目或完成複習清單可拿大量經驗喔 ⚡";
            } else {
                quote = "⏳ 摸摸充能冷卻中（剩 " + decision.cooldownRemainingSec + " 秒），去寫題目升級更快喔！";
            }

            return new TapResult(
                    quote,
                    decision.expGain,
                    decision.chargeGain,
                    decision.cooldownRemainingSec,
                    remainingToday,
                    decision.rapidSpam,
                    decision.dailyCapReached,
                    leveledUp,
                    after.level
            );
        }
    }

    public static String onPetTapped(Context ctx) {
        return onPetTappedDetailed(ctx).quote;
    }

    public static String getAmbientGreeting(PetState s) {
        if (s.sleepy) return "🪫 電量不足想睡覺…快去刷題幫我充電吧！";
        if (s.supercharged) return "⚡ 電力滿載超載中！寫題目時我也會在旁邊幫你加油！";
        return "⚡ 狀態穩定！寫題目、打卡或完成複習清單都能快速幫我升級喔～";
    }

    static int resolveTargetExpForOverride(int curExp, int curLevel, int ovExp, int ovLevel) {
        return resolveTargetExpForOverride(curExp, curLevel, ovExp, ovLevel,
                clamp(ovLevel, 1, MAX_LEVEL) != curLevel, Math.max(0, ovExp) != curExp);
    }

    static int resolveTargetExpForOverride(int curExp, int curLevel, int ovExp, int ovLevel,
                                           boolean levelChanged, boolean expChanged) {
        int safeLevel = clamp(ovLevel, 1, MAX_LEVEL);
        int safeExp = Math.max(0, ovExp);
        if (expChanged && !levelChanged) {
            // Admin edited petExp directly without changing petLevel -> honor exact petExp
            return safeExp;
        }
        if (levelChanged && !expChanged) {
            // Admin edited petLevel only -> snap to that level's threshold if EXP doesn't match
            if (computeLevel(safeExp) != safeLevel) {
                return LEVEL_EXP_THRESHOLDS[safeLevel - 1];
            }
            return safeExp;
        }
        // Both changed or explicit flag without diff -> keep exact EXP if it already matches level, else snap
        if (computeLevel(safeExp) != safeLevel) {
            return LEVEL_EXP_THRESHOLDS[safeLevel - 1];
        }
        return safeExp;
    }

    static String getAppearanceSummaryJson(Context ctx) {
        if (ctx == null) return "{}";
        synchronized (STATE_LOCK) {
            SharedPreferences p = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            return "{\"color\":" + p.getInt(KEY_COLOR_THEME, 0)
                    + ",\"bg\":" + p.getInt(KEY_BACKGROUND_STYLE, 0)
                    + ",\"head\":" + p.getInt(KEY_HEAD_STYLE, 0)
                    + ",\"back\":" + p.getInt(KEY_BACK_STYLE, 0)
                    + ",\"form\":" + p.getInt(KEY_EQUIPPED_FORM_LV, 0) + "}";
        }
    }

    /**
     * Applies values edited by the owner in the Google Sheets AppCloudData worksheet.
     * Flushes any active foreground study session first so StudyStatsManager does not add
     * +3 EXP right after applying the exact target EXP.
     */
    static void applySheetOverride(Context ctx, String petName, int targetLevel, int targetExp,
                                   boolean hasDiffFlags, boolean levelChanged, boolean expChanged,
                                   String petAppearanceJson) {
        if (ctx == null) return;
        StudyStatsManager.flushActiveSession(ctx);
        synchronized (STATE_LOCK) {
            PetState cur = getState(ctx);
            StudyStatsManager.StatsSnapshot study = StudyStatsManager.getSnapshot(ctx);
            int baseStudyExp = study.totalMinutes * 3 + study.totalCheckInDays * 15;
            int resolvedTotalExp = hasDiffFlags
                    ? resolveTargetExpForOverride(cur.totalExp, cur.level, targetExp, targetLevel, levelChanged, expChanged)
                    : resolveTargetExpForOverride(cur.totalExp, cur.level, targetExp, targetLevel);
            int nextBonusExp = resolvedTotalExp - baseStudyExp;

            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor ed = prefs.edit().putInt(KEY_BONUS_EXP, nextBonusExp);
            if (petName != null && !petName.trim().isEmpty()) {
                String cleanName = petName.trim();
                if (cleanName.length() > 24) cleanName = cleanName.substring(0, 24);
                ed.putString(KEY_NAME, cleanName);
            }
            if (petAppearanceJson != null && !petAppearanceJson.trim().isEmpty()) {
                try {
                    org.json.JSONObject app = new org.json.JSONObject(petAppearanceJson.trim());
                    if (app.has("color")) ed.putInt(KEY_COLOR_THEME, clamp(app.optInt("color", 0), 0, COLOR_THEME_NAMES.length - 1));
                    if (app.has("bg")) ed.putInt(KEY_BACKGROUND_STYLE, clamp(app.optInt("bg", 0), 0, MAX_BACKDROP_ID));
                    if (app.has("head")) ed.putInt(KEY_HEAD_STYLE, clamp(app.optInt("head", 0), 0, HEAD_STYLE_NAMES.length - 1));
                    if (app.has("back")) ed.putInt(KEY_BACK_STYLE, clamp(app.optInt("back", 0), 0, BACK_STYLE_NAMES.length - 1));
                    if (app.has("form")) ed.putInt(KEY_EQUIPPED_FORM_LV, clamp(app.optInt("form", 0), 0, MAX_LEVEL));
                } catch (Throwable ignored) {
                }
            }
            ed.commit();
        }
    }

    private static String todayDateKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().getTime());
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
