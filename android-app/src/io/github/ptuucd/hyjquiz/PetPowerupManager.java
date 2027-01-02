package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;

/**
 * Modular local progression & customization store for v2.0.0:
 * - #7 Overclock Lab (3 upgradeable chips: Crit Capacitor, Coin Coil, EXP Superconductor)
 * - #8 Duplicate Shard Forge (1 duplicate pull -> +1 Quantum Shard; 10/12/15 shards -> pick unowned item)
 * - #12 Interactive Pet Skill Moves (tap VFX skills rendered on EEPetView)
 * - #13 Secret Room Drag Offsets, 4 Wall/Floor Themes & 3 Saved Blueprints
 */
public final class PetPowerupManager {

    public static final String PREFS_NAME = "hyj_pet_powerup_prefs";

    // #7 Overclock Lab Chips (Lv.0..5)
    public static final int CHIP_CRIT = 0; // +4% crit chance & +0.08x crit dmg per level
    public static final int CHIP_COIN = 1; // +8% coin gain per level
    public static final int CHIP_EXP = 2;  // +6% EXP gain per level
    public static final int MAX_CHIP_LEVEL = 5;
    public static final int[] CHIP_UPGRADE_COSTS = {80, 160, 280, 450, 700};

    public static final String[] CHIP_EMOJIS = {"⚡", "🪙", "🧬"};
    public static final String[] CHIP_NAMES = {"暴擊電容晶片", "金幣線圈晶片", "經驗超導晶片"};
    public static final String[] CHIP_DESCS = {
            "每級：魔王暴擊率 +4%、暴擊傷害倍率 +8%",
            "每級：刷題／討伐獲得電能幣 +8%（最高 +40%）",
            "每級：刷題／里程碑獲得經驗 +6%（最高 +30%）"
    };

    private static final String[] KEY_CHIPS = {"chip_lv_crit", "chip_lv_coin", "chip_lv_exp"};

    // #8 Quantum Shards (high threshold: strictly >= 10 duplicate pulls!)
    public static final String KEY_QUANTUM_SHARDS = "quantum_shards";
    public static final int SHARD_COST_SR = 10;
    public static final int SHARD_COST_SSR = 12;
    public static final int SHARD_COST_LIMITED = 15;

    // #12 Interactive Tap Skill Moves
    public static final int SKILL_DEFAULT_BOLT = 0;
    public static final int SKILL_EMP_WAVE = 1;
    public static final int SKILL_THUNDER_SLASH = 2;
    public static final int SKILL_OVERCLOCK_NOVA = 3;
    public static final int SKILL_ASTRAL_STORM = 4;

    public static final class SkillDef {
        public final int id;
        public final String emoji;
        public final String name;
        public final String desc;
        public final int coinCost;

        SkillDef(int id, String emoji, String name, String desc, int coinCost) {
            this.id = id;
            this.emoji = emoji;
            this.name = name;
            this.desc = desc;
            this.coinCost = coinCost;
        }
    }

    public static final SkillDef[] SKILLS = {
            new SkillDef(SKILL_DEFAULT_BOLT, "⚡", "基礎閃電", "點擊電寶散發經典電弧火花", 0),
            new SkillDef(SKILL_EMP_WAVE, "🌀", "電磁脈衝 EMP", "雙層擴散青藍衝擊波與高頻干擾環", 180),
            new SkillDef(SKILL_THUNDER_SLASH, "⚔️", "雷霆居合斬", "斜向交叉金白雷光斬痕＋四散電火", 260),
            new SkillDef(SKILL_OVERCLOCK_NOVA, "🔥", "超頻過載爆震", "熾紅金光能量球爆散＋十字高壓芒", 360),
            new SkillDef(SKILL_ASTRAL_STORM, "🌌", "星穹雷暴陣", "黑金八芒陣環旋動＋墜落星辰雷柱", 520)
    };

    private static final String KEY_OWNED_SKILLS_MASK = "owned_skills_mask";
    private static final String KEY_EQUIPPED_SKILL_ID = "equipped_skill_id";

    // #13 Secret Room Drag Offsets, Wall/Floor Themes & 3 Blueprints
    public static final String[] ROOM_THEME_NAMES = {
            "經典電室", "曜石黑金室", "駭客矩陣房", "量子紫晶殿"
    };
    public static final String[] ROOM_THEME_DESCS = {
            "透明融合舞台背景",
            "消光黑金屬格紋＋暖金地坪反射線",
            "深綠電路網格＋動態微光導線地板",
            "深靛紫稜鏡牆＋能量菱形瓷磚地坪"
    };
    public static final int ROOM_THEME_COSTS[] = {0, 120, 150, 200};

    private static final String KEY_OWNED_ROOM_THEMES_MASK = "owned_room_themes_mask";
    private static final String KEY_SELECTED_ROOM_THEME = "selected_room_theme";
    private static final String KEY_DECOR_OFFSETS_JSON = "decor_offsets_json";
    private static final String[] KEY_BLUEPRINTS = {"room_blueprint_0", "room_blueprint_1", "room_blueprint_2"};

    private PetPowerupManager() {
    }

    // ==================== #7 Overclock Lab Chips ====================

    public static int getChipLevel(Context ctx, int chipId) {
        if (ctx == null || chipId < 0 || chipId >= KEY_CHIPS.length) return 0;
        synchronized (EEPetManager.STATE_LOCK) {
            return clamp(ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_CHIPS[chipId], 0), 0, MAX_CHIP_LEVEL);
        }
    }

    public static int getChipUpgradeCost(int currentLevel) {
        if (currentLevel < 0 || currentLevel >= MAX_CHIP_LEVEL) return -1;
        return CHIP_UPGRADE_COSTS[currentLevel];
    }

    public static int getCritChanceBonusPercent(Context ctx) {
        return getChipLevel(ctx, CHIP_CRIT) * 4;
    }

    public static float getCritDamageBonusMultiplier(Context ctx) {
        return getChipLevel(ctx, CHIP_CRIT) * 0.08f;
    }

    public static int applyCoinChipBonus(Context ctx, int baseCoins) {
        if (baseCoins <= 0 || ctx == null) return Math.max(0, baseCoins);
        int lv = getChipLevel(ctx, CHIP_COIN);
        if (lv <= 0) return baseCoins;
        return Math.max(baseCoins, Math.round(baseCoins * (1f + lv * 0.08f)));
    }

    public static int applyExpChipBonus(Context ctx, int baseExp) {
        if (baseExp <= 0 || ctx == null) return Math.max(0, baseExp);
        int lv = getChipLevel(ctx, CHIP_EXP);
        if (lv <= 0) return baseExp;
        return Math.max(baseExp, Math.round(baseExp * (1f + lv * 0.06f)));
    }

    public static boolean upgradeChip(Context ctx, int chipId) {
        if (ctx == null || chipId < 0 || chipId >= KEY_CHIPS.length) return false;
        synchronized (EEPetManager.STATE_LOCK) {
            SharedPreferences pPrefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int curLv = clamp(pPrefs.getInt(KEY_CHIPS[chipId], 0), 0, MAX_CHIP_LEVEL);
            int cost = getChipUpgradeCost(curLv);
            if (cost <= 0) return false;
            if (!FunArcadeManager.spendCoinsInternalLocked(ctx, cost)) return false;
            pPrefs.edit().putInt(KEY_CHIPS[chipId], curLv + 1).apply();
        }
        CloudSyncManager.scheduleAutoUpload(ctx);
        return true;
    }

    // ==================== #8 Duplicate Shard Forge ====================

    public static int getQuantumShards(Context ctx) {
        if (ctx == null) return 0;
        synchronized (EEPetManager.STATE_LOCK) {
            return Math.max(0, ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_QUANTUM_SHARDS, 0));
        }
    }

    public static void addQuantumShardsLocked(Context ctx, int delta) {
        if (ctx == null || delta == 0) return;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int cur = Math.max(0, prefs.getInt(KEY_QUANTUM_SHARDS, 0));
        long next = Math.max(0L, Math.min(9999L, (long) cur + delta));
        prefs.edit().putInt(KEY_QUANTUM_SHARDS, (int) next).apply();
    }

    public static void addQuantumShards(Context ctx, int delta) {
        if (ctx == null || delta == 0) return;
        synchronized (EEPetManager.STATE_LOCK) {
            addQuantumShardsLocked(ctx, delta);
        }
        CloudSyncManager.scheduleAutoUpload(ctx);
    }

    /** High forge threshold: SR = 10, SSR = 12, active limited = 15 (strictly >= 10 duplicates!). */
    public static int shardCostForLoot(GamificationManager.LootItem item) {
        if (item == null || !item.inGachaPool) return -1;
        if (item.rarity == GamificationManager.RARITY_NY27) return SHARD_COST_LIMITED;
        if (item.rarity == GamificationManager.RARITY_SSR) return SHARD_COST_SSR;
        return SHARD_COST_SR;
    }

    /** Pure-JVM testable guard: 0=ok, 1=already owned, 2=not enough shards, -1=not forgeable. */
    static int evaluateShardForge(boolean inPool, boolean alreadyOwned, int currentShards, int cost) {
        if (!inPool || cost < 10) return -1;
        if (alreadyOwned) return 1;
        if (currentShards < cost) return 2;
        return 0;
    }

    public static FunArcadeManager.LegacyPurchaseResult forgeLootWithShards(Context ctx, String lootId) {
        GamificationManager.LootItem item = GamificationManager.findLootById(lootId);
        if (ctx == null || item == null || !item.inGachaPool) {
            return new FunArcadeManager.LegacyPurchaseResult(false, false, 0, "此項目無法使用碎片鍛造");
        }
        int cost = shardCostForLoot(item);
        FunArcadeManager.LegacyPurchaseResult out;
        synchronized (EEPetManager.STATE_LOCK) {
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int cur = Math.max(0, prefs.getInt(KEY_QUANTUM_SHARDS, 0));
            boolean owned = GamificationManager.isLootOwned(ctx, item.id);
            int check = evaluateShardForge(item.inGachaPool, owned, cur, cost);
            if (check == 1) {
                return new FunArcadeManager.LegacyPurchaseResult(false, true, cur, "你已擁有「" + item.name + "」囉！");
            }
            if (check == 2) {
                return new FunArcadeManager.LegacyPurchaseResult(false, false, cur,
                        "量子碎片不足（還差 " + (cost - cur) + " 片）");
            }
            if (check != 0) {
                return new FunArcadeManager.LegacyPurchaseResult(false, false, cur, "此項目不可鍛造");
            }
            int next = cur - cost;
            prefs.edit().putInt(KEY_QUANTUM_SHARDS, next).commit();
            if (!GamificationManager.unlockLootItemDirectlyLocked(ctx, item.id)) {
                prefs.edit().putInt(KEY_QUANTUM_SHARDS, cur).commit();
                return new FunArcadeManager.LegacyPurchaseResult(false, true, cur, "你已擁有「" + item.name + "」囉！");
            }
            GamificationManager.evaluateAndUnlockAchievements(ctx);
            out = new FunArcadeManager.LegacyPurchaseResult(true, false, next,
                    "♻️ 熔爐鍛造成功！獲得「" + item.icon + " " + item.name + "」（剩 " + next + " 碎片）");
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        CloudSyncManager.scheduleAutoUpload(ctx);
        return out;
    }

    // ==================== #12 Interactive Tap Skill Moves ====================

    public static int getOwnedSkillsMask(Context ctx) {
        if (ctx == null) return 1;
        synchronized (EEPetManager.STATE_LOCK) {
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_OWNED_SKILLS_MASK, 1) | 1; // bit 0 always unlocked
        }
    }

    public static boolean isSkillOwned(Context ctx, int skillId) {
        if (skillId == SKILL_DEFAULT_BOLT) return true;
        if (skillId < 0 || skillId >= SKILLS.length) return false;
        return (getOwnedSkillsMask(ctx) & (1 << skillId)) != 0;
    }

    public static int getEquippedSkillId(Context ctx) {
        if (ctx == null) return SKILL_DEFAULT_BOLT;
        synchronized (EEPetManager.STATE_LOCK) {
            int sel = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_EQUIPPED_SKILL_ID, SKILL_DEFAULT_BOLT);
            if (sel < 0 || sel >= SKILLS.length) return SKILL_DEFAULT_BOLT;
            int mask = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_OWNED_SKILLS_MASK, 1) | 1;
            return (mask & (1 << sel)) != 0 ? sel : SKILL_DEFAULT_BOLT;
        }
    }

    public static boolean setEquippedSkillId(Context ctx, int skillId) {
        if (ctx == null || !isSkillOwned(ctx, skillId)) return false;
        synchronized (EEPetManager.STATE_LOCK) {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(KEY_EQUIPPED_SKILL_ID, skillId)
                    .apply();
        }
        CloudSyncManager.scheduleAutoUpload(ctx);
        return true;
    }

    public static boolean buyAndEquipSkill(Context ctx, int skillId) {
        if (ctx == null || skillId <= 0 || skillId >= SKILLS.length) return false;
        SkillDef def = SKILLS[skillId];
        synchronized (EEPetManager.STATE_LOCK) {
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int mask = prefs.getInt(KEY_OWNED_SKILLS_MASK, 1) | 1;
            if ((mask & (1 << skillId)) != 0) {
                prefs.edit().putInt(KEY_EQUIPPED_SKILL_ID, skillId).apply();
                return true;
            }
            if (!FunArcadeManager.spendCoinsInternalLocked(ctx, def.coinCost)) return false;
            prefs.edit()
                    .putInt(KEY_OWNED_SKILLS_MASK, mask | (1 << skillId))
                    .putInt(KEY_EQUIPPED_SKILL_ID, skillId)
                    .apply();
        }
        CloudSyncManager.scheduleAutoUpload(ctx);
        return true;
    }

    // ==================== #13 Secret Room Drag Offsets, Wall/Floor Themes & 3 Blueprints ====================

    public static int getOwnedRoomThemesMask(Context ctx) {
        if (ctx == null) return 1;
        synchronized (EEPetManager.STATE_LOCK) {
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getInt(KEY_OWNED_ROOM_THEMES_MASK, 1) | 1;
        }
    }

    public static boolean isRoomThemeOwned(Context ctx, int themeId) {
        if (themeId == 0) return true;
        if (themeId < 0 || themeId >= ROOM_THEME_NAMES.length) return false;
        return (getOwnedRoomThemesMask(ctx) & (1 << themeId)) != 0;
    }

    public static int getSelectedRoomTheme(Context ctx) {
        if (ctx == null) return 0;
        synchronized (EEPetManager.STATE_LOCK) {
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int sel = clamp(prefs.getInt(KEY_SELECTED_ROOM_THEME, 0), 0, ROOM_THEME_NAMES.length - 1);
            int mask = prefs.getInt(KEY_OWNED_ROOM_THEMES_MASK, 1) | 1;
            return (mask & (1 << sel)) != 0 ? sel : 0;
        }
    }

    public static boolean buyOrSelectRoomTheme(Context ctx, int themeId) {
        if (ctx == null || themeId < 0 || themeId >= ROOM_THEME_NAMES.length) return false;
        synchronized (EEPetManager.STATE_LOCK) {
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            int mask = prefs.getInt(KEY_OWNED_ROOM_THEMES_MASK, 1) | 1;
            if ((mask & (1 << themeId)) == 0) {
                int cost = ROOM_THEME_COSTS[themeId];
                if (!FunArcadeManager.spendCoinsInternalLocked(ctx, cost)) return false;
                mask |= (1 << themeId);
            }
            prefs.edit()
                    .putInt(KEY_OWNED_ROOM_THEMES_MASK, mask)
                    .putInt(KEY_SELECTED_ROOM_THEME, themeId)
                    .apply();
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        CloudSyncManager.scheduleAutoUpload(ctx);
        return true;
    }

    public static float[] getDecorOffset(Context ctx, int bitFlag) {
        if (ctx == null) return new float[]{0f, 0f};
        try {
            String raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_DECOR_OFFSETS_JSON, "{}");
            JSONObject obj = new JSONObject(raw);
            JSONArray arr = obj.optJSONArray(String.valueOf(bitFlag));
            if (arr != null && arr.length() >= 2) {
                return new float[]{
                        clampFloat((float) arr.optDouble(0, 0.0), -0.45f, 0.45f),
                        clampFloat((float) arr.optDouble(1, 0.0), -0.40f, 0.40f)
                };
            }
        } catch (Throwable ignored) {
        }
        return new float[]{0f, 0f};
    }

    public static String getDecorOffsetsJson(Context ctx) {
        if (ctx == null) return "{}";
        try {
            return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_DECOR_OFFSETS_JSON, "{}");
        } catch (Throwable ignored) {
            return "{}";
        }
    }

    public static void setDecorOffset(Context ctx, int bitFlag, float dxFrac, float dyFrac) {
        if (ctx == null) return;
        float cx = clampFloat(dxFrac, -0.45f, 0.45f);
        float cy = clampFloat(dyFrac, -0.40f, 0.40f);
        synchronized (EEPetManager.STATE_LOCK) {
            try {
                SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                JSONObject obj = new JSONObject(prefs.getString(KEY_DECOR_OFFSETS_JSON, "{}"));
                JSONArray arr = new JSONArray();
                arr.put(Math.round(cx * 1000f) / 1000.0);
                arr.put(Math.round(cy * 1000f) / 1000.0);
                obj.put(String.valueOf(bitFlag), arr);
                prefs.edit().putString(KEY_DECOR_OFFSETS_JSON, obj.toString()).apply();
            } catch (Throwable ignored) {
            }
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        CloudSyncManager.scheduleAutoUpload(ctx);
    }

    public static void resetAllDecorOffsets(Context ctx) {
        if (ctx == null) return;
        synchronized (EEPetManager.STATE_LOCK) {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_DECOR_OFFSETS_JSON, "{}")
                    .apply();
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        CloudSyncManager.scheduleAutoUpload(ctx);
    }

    public static boolean hasBlueprint(Context ctx, int slot) {
        if (ctx == null || slot < 0 || slot >= KEY_BLUEPRINTS.length) return false;
        String raw = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_BLUEPRINTS[slot], "");
        return raw != null && !raw.trim().isEmpty();
    }

    public static boolean saveRoomBlueprint(Context ctx, int slot) {
        if (ctx == null || slot < 0 || slot >= KEY_BLUEPRINTS.length) return false;
        synchronized (EEPetManager.STATE_LOCK) {
            try {
                JSONObject bp = new JSONObject();
                bp.put("equippedMask", FunArcadeManager.getEquippedDecorMask(ctx));
                bp.put("themeId", getSelectedRoomTheme(ctx));
                bp.put("offsets", new JSONObject(getDecorOffsetsJson(ctx)));
                ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putString(KEY_BLUEPRINTS[slot], bp.toString())
                        .apply();
                CloudSyncManager.scheduleAutoUpload(ctx);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    public static boolean loadRoomBlueprint(Context ctx, int slot) {
        if (ctx == null || slot < 0 || slot >= KEY_BLUEPRINTS.length) return false;
        synchronized (EEPetManager.STATE_LOCK) {
            try {
                SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                String raw = prefs.getString(KEY_BLUEPRINTS[slot], "");
                if (raw == null || raw.trim().isEmpty()) return false;
                JSONObject bp = new JSONObject(raw);
                int mask = bp.optInt("equippedMask", 0);
                int themeId = clamp(bp.optInt("themeId", 0), 0, ROOM_THEME_NAMES.length - 1);
                if (!isRoomThemeOwned(ctx, themeId)) themeId = 0;
                JSONObject off = bp.optJSONObject("offsets");
                JSONObject cleanOff = new JSONObject();
                if (off != null) {
                    Iterator<String> keys = off.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        JSONArray arr = off.optJSONArray(k);
                        if (arr != null && arr.length() >= 2) {
                            JSONArray c = new JSONArray();
                            c.put(clampFloat((float) arr.optDouble(0, 0.0), -0.45f, 0.45f));
                            c.put(clampFloat((float) arr.optDouble(1, 0.0), -0.40f, 0.40f));
                            cleanOff.put(k, c);
                        }
                    }
                }
                FunArcadeManager.applyEquippedDecorMaskLocked(ctx, mask);
                prefs.edit()
                        .putInt(KEY_SELECTED_ROOM_THEME, themeId)
                        .putString(KEY_DECOR_OFFSETS_JSON, cleanOff.toString())
                        .apply();
            } catch (Throwable ignored) {
                return false;
            }
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        CloudSyncManager.scheduleAutoUpload(ctx);
        return true;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float clampFloat(float v, float lo, float hi) {
        if (Float.isNaN(v) || Float.isInfinite(v)) return 0f;
        return Math.max(lo, Math.min(hi, v));
    }
}
