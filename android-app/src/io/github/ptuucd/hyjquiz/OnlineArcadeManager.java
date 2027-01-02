package io.github.ptuucd.hyjquiz;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Online GAS v9 client for:
 * - #28 Global EE Pet Power & Boss Kill Rankings (sanitized public fields only)
 * - #29 Shared Global World Boss Co-op (App attacks + strictly App-only account-bound reward claiming)
 * - #30 Time-Limited Gift / Redeem Codes
 */
public final class OnlineArcadeManager {

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "hyj-online-arcade");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static final class RankingEntry {
        public final int rank;
        public final String nickname;
        public final String petName;
        public final int petLevel;
        public final int petExp;
        public final int bossTotalKills;

        RankingEntry(int rank, String nickname, String petName, int petLevel, int petExp, int bossTotalKills) {
            this.rank = rank;
            this.nickname = nickname;
            this.petName = petName;
            this.petLevel = petLevel;
            this.petExp = petExp;
            this.bossTotalKills = bossTotalKills;
        }
    }

    public static final class RankingsResult {
        public final boolean ok;
        public final String message;
        public final int totalPlayers;
        public final List<RankingEntry> powerTop;
        public final List<RankingEntry> bossKillTop;

        RankingsResult(boolean ok, String message, int totalPlayers,
                       List<RankingEntry> powerTop, List<RankingEntry> bossKillTop) {
            this.ok = ok;
            this.message = message;
            this.totalPlayers = totalPlayers;
            this.powerTop = powerTop;
            this.bossKillTop = bossKillTop;
        }
    }

    public static final class RewardBundle {
        public final int coins;
        public final int tickets;
        public final int exp;
        public final int shards;
        public final List<String> lootIds;
        public final List<String> badgeIds;
        public final List<Integer> skinIds;

        RewardBundle(int coins, int tickets, int exp, int shards,
                     List<String> lootIds, List<String> badgeIds, List<Integer> skinIds) {
            this.coins = coins;
            this.tickets = tickets;
            this.exp = exp;
            this.shards = shards;
            this.lootIds = lootIds;
            this.badgeIds = badgeIds;
            this.skinIds = skinIds != null ? skinIds : new ArrayList<>();
        }

        public String describeShort() {
            List<String> parts = new ArrayList<>();
            if (coins > 0) parts.add("⚡ +" + coins + " 電能幣");
            if (tickets > 0) parts.add("🎟️ +" + tickets + " 盲盒券");
            if (shards > 0) parts.add("♻️ +" + shards + " 量子碎片");
            if (exp > 0) parts.add("🧬 +" + exp + " EXP");
            for (String lid : lootIds) {
                GamificationManager.LootItem item = GamificationManager.findLootById(lid);
                parts.add(item != null ? (item.icon + " " + item.name) : lid);
            }
            for (Integer sid : skinIds) {
                if (sid != null && sid > 0 && sid < FunArcadeManager.WIDGET_SKINS.length) {
                    FunArcadeManager.WidgetSkinDef skin = FunArcadeManager.WIDGET_SKINS[sid];
                    parts.add(skin.emoji + " 轉盤皮膚「" + skin.name + "」");
                }
            }
            for (String bid : badgeIds) {
                GamificationManager.BadgeDef b = GamificationManager.findBadgeById(bid);
                parts.add(b != null ? (b.icon + " 稱號「" + b.titleReward + "」") : bid);
            }
            return parts.isEmpty() ? "無額外獎勵" : android.text.TextUtils.join(" · ", parts);
        }
    }

    public static final class WorldBossContrib {
        public final int rank;
        public final String nickname;
        public final int totalDamage;
        public final int webDamage;
        public final int appDamage;
        public final boolean inTop5;

        WorldBossContrib(int rank, String nickname, int totalDamage,
                         int webDamage, int appDamage, boolean inTop5) {
            this.rank = rank;
            this.nickname = nickname;
            this.totalDamage = totalDamage;
            this.webDamage = webDamage;
            this.appDamage = appDamage;
            this.inTop5 = inTop5;
        }
    }

    public static final class WorldBossResult {
        public final boolean ok;
        public final String message;
        public final boolean hasBossData;
        public final String mode;
        public final boolean tokenExpired;
        public final int tier;
        public final String name;
        public final int maxHp;
        public final int currentHp;
        public final int totalHits;
        public final int defeatedCount;
        public final int topRewardRankLimit;
        public final int totalWebDamage;
        public final int totalAppDamage;
        public final int myRank;
        public final boolean inTop5;
        public final int top5CutoffDamage;
        public final int gapToTop5;
        public final int myDamage;
        public final int myWebDamage;
        public final int myAppDamage;
        public final int myWebHitsTotal;
        public final int myAppHitsTotal;
        public final int myAppHitsToday;
        public final int appDailyLimit;
        public final int webDamagePerHit;
        public final int appDamagePerHit;
        public final int viewerPetLevel;
        public final int totalAnswered;
        public final int totalHitsUsed;
        public final int availableHits;
        public final int maxBurstHits;
        public final boolean hasPendingReward;
        public final RewardBundle pendingReward;
        public final List<WorldBossContrib> topContributors;

        WorldBossResult(boolean ok, String message, boolean hasBossData, String mode, boolean tokenExpired,
                        int tier, String name, int maxHp, int currentHp,
                        int totalHits, int defeatedCount,
                        int topRewardRankLimit, int totalWebDamage, int totalAppDamage,
                        int myRank, boolean inTop5, int top5CutoffDamage, int gapToTop5,
                        int myDamage, int myWebDamage, int myAppDamage,
                        int myWebHitsTotal, int myAppHitsTotal,
                        int myAppHitsToday, int appDailyLimit,
                        int webDamagePerHit, int appDamagePerHit, int viewerPetLevel,
                        int totalAnswered, int totalHitsUsed, int availableHits, int maxBurstHits,
                        boolean hasPendingReward, RewardBundle pendingReward,
                        List<WorldBossContrib> topContributors) {
            this.ok = ok;
            this.message = message;
            this.hasBossData = hasBossData;
            this.mode = mode;
            this.tokenExpired = tokenExpired;
            this.tier = tier;
            this.name = name;
            this.maxHp = maxHp;
            this.currentHp = currentHp;
            this.totalHits = totalHits;
            this.defeatedCount = defeatedCount;
            this.topRewardRankLimit = topRewardRankLimit;
            this.totalWebDamage = totalWebDamage;
            this.totalAppDamage = totalAppDamage;
            this.myRank = myRank;
            this.inTop5 = inTop5;
            this.top5CutoffDamage = top5CutoffDamage;
            this.gapToTop5 = gapToTop5;
            this.myDamage = myDamage;
            this.myWebDamage = myWebDamage;
            this.myAppDamage = myAppDamage;
            this.myWebHitsTotal = myWebHitsTotal;
            this.myAppHitsTotal = myAppHitsTotal;
            this.myAppHitsToday = myAppHitsToday;
            this.appDailyLimit = appDailyLimit;
            this.webDamagePerHit = webDamagePerHit;
            this.appDamagePerHit = appDamagePerHit;
            this.viewerPetLevel = viewerPetLevel;
            this.totalAnswered = totalAnswered;
            this.totalHitsUsed = totalHitsUsed;
            this.availableHits = availableHits;
            this.maxBurstHits = maxBurstHits;
            this.hasPendingReward = hasPendingReward;
            this.pendingReward = pendingReward;
            this.topContributors = topContributors;
        }
    }

    public static final class ClaimResult {
        public final boolean ok;
        public final String message;
        public final RewardBundle reward;

        ClaimResult(boolean ok, String message, RewardBundle reward) {
            this.ok = ok;
            this.message = message;
            this.reward = reward;
        }
    }

    public interface Callback<T> {
        void onResult(T result);
    }

    private OnlineArcadeManager() {
    }

    public static boolean isLoggedIn(Context ctx) {
        String token = BroadcastNoticeManager.getUserToken(ctx);
        return token != null && !token.trim().isEmpty();
    }

    private static String friendlyGasError(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "連線失敗，請稍後再試";
        if (raw.contains("未知的操作類型")) {
            return "此功能需等待總管理員更新後端至 v13 後啟用";
        }
        return raw;
    }

    public static void fetchRankingsAsync(Context ctx, final Callback<RankingsResult> cb) {
        final Context appCtx = ctx.getApplicationContext();
        IO.execute(() -> {
            RankingsResult out;
            try {
                String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
                JSONObject req = new JSONObject();
                req.put("action", "appGetRankings");
                String resp = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 20000);
                JSONObject obj = new JSONObject(resp != null ? resp : "{}");
                if (!obj.optBoolean("ok", false)) {
                    out = new RankingsResult(false, friendlyGasError(obj.optString("error")),
                            0, new ArrayList<>(), new ArrayList<>());
                } else {
                    out = new RankingsResult(true, "", obj.optInt("totalPlayers", 0),
                            parseRankList(obj.optJSONArray("powerTop")),
                            parseRankList(obj.optJSONArray("bossKillTop")));
                }
            } catch (Throwable t) {
                out = new RankingsResult(false, "讀取排行榜失敗，請確認網路連線",
                        0, new ArrayList<>(), new ArrayList<>());
            }
            final RankingsResult fin = out;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    public static void fetchWorldBossStateAsync(Context ctx, final Callback<WorldBossResult> cb) {
        final Context appCtx = ctx.getApplicationContext();
        IO.execute(() -> {
            WorldBossResult out;
            try {
                String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
                String token = BroadcastNoticeManager.getUserToken(appCtx);
                JSONObject req = new JSONObject();
                req.put("action", "worldBossGetState");
                if (token != null && !token.trim().isEmpty()) req.put("token", token);
                String resp = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 20000);
                JSONObject obj = new JSONObject(resp != null ? resp : "{}");
                out = parseWorldBossResult(obj, obj.optBoolean("ok", false),
                        friendlyGasError(obj.optString("error")));
            } catch (Throwable t) {
                out = parseWorldBossResult(new JSONObject(), false, "連線世界王失敗，請稍後再試");
            }
            final WorldBossResult fin = out;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    public static void attackWorldBossAsync(Context ctx, int hitCount, final Callback<WorldBossResult> cb) {
        final Context appCtx = ctx.getApplicationContext();
        final int safeCount = Math.max(1, Math.min(100, hitCount));
        IO.execute(() -> {
            WorldBossResult out;
            try {
                String token = BroadcastNoticeManager.getUserToken(appCtx);
                if (token == null || token.trim().isEmpty()) {
                    out = parseWorldBossResult(new JSONObject(), false, "請先回首頁登入帳號再挑戰世界王！");
                } else {
                    String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
                    JSONObject req = new JSONObject();
                    req.put("action", "worldBossAttack");
                    req.put("token", token);
                    req.put("source", "app");
                    req.put("count", safeCount);
                    String resp = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 25000);
                    JSONObject obj = new JSONObject(resp != null ? resp : "{}");
                    boolean ok = obj.optBoolean("ok", false);
                    String msg = ok ? obj.optString("message", "攻擊成功！")
                            : friendlyGasError(obj.optString("error"));
                    out = parseWorldBossResult(obj, ok, msg);
                }
            } catch (Throwable t) {
                out = parseWorldBossResult(new JSONObject(), false, "攻擊請求失敗，請稍後再試");
            }
            final WorldBossResult fin = out;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    public static void claimWorldBossRewardAsync(Context ctx, final Callback<ClaimResult> cb) {
        final Context appCtx = ctx.getApplicationContext();
        IO.execute(() -> {
            ClaimResult out;
            try {
                String token = BroadcastNoticeManager.getUserToken(appCtx);
                if (token == null || token.trim().isEmpty()) {
                    out = new ClaimResult(false, "請先登入帳號後再領取獎勵！", null);
                } else {
                    String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
                    JSONObject req = new JSONObject();
                    req.put("action", "worldBossClaimReward");
                    req.put("token", token);
                    req.put("source", "app");
                    String resp = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 25000);
                    JSONObject obj = new JSONObject(resp != null ? resp : "{}");
                    if (!obj.optBoolean("ok", false)) {
                        out = new ClaimResult(false, friendlyGasError(obj.optString("error")), null);
                    } else {
                        RewardBundle bundle = parseRewardBundle(obj.optJSONObject("reward"));
                        applyRewardBundle(appCtx, bundle);
                        out = new ClaimResult(true,
                                "🎉 已領取世界王獎勵！\n" + bundle.describeShort(), bundle);
                    }
                }
            } catch (Throwable t) {
                out = new ClaimResult(false, "領獎失敗，請稍後重試", null);
            }
            final ClaimResult fin = out;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    public static void ownerWorldBossActionAsync(Context ctx, final String op,
                                                 final Integer currentHp, final Integer maxHp,
                                                 final Callback<WorldBossResult> cb) {
        final Context appCtx = ctx.getApplicationContext();
        IO.execute(() -> {
            WorldBossResult out;
            try {
                if (!EEPetManager.isAdminSession(appCtx)) {
                    out = parseWorldBossResult(new JSONObject(), false, "此功能僅限總管理員操作");
                } else {
                    // Strictly use email-bound user token (NOT synthetic ownerJwt) per backend policy
                    String token = BroadcastNoticeManager.getUserToken(appCtx);
                    if (token == null || token.trim().isEmpty()) {
                        out = parseWorldBossResult(new JSONObject(), false,
                                "請先登入已驗證 Email 綁定的主總管帳號再執行世界王操作！");
                    } else {
                        String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
                        JSONObject req = new JSONObject();
                        req.put("action", "ownerWorldBossAction");
                        req.put("token", token.trim());
                        req.put("op", op != null ? op.trim() : "");
                        if (currentHp != null) req.put("currentHp", currentHp.intValue());
                        if (maxHp != null) req.put("maxHp", maxHp.intValue());
                        String resp = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 25000);
                        JSONObject obj = new JSONObject(resp != null ? resp : "{}");
                        boolean ok = obj.optBoolean("ok", false);
                        String msg = ok ? obj.optString("message", "已更新世界王狀態")
                                : friendlyGasError(obj.optString("error"));
                        out = parseWorldBossResult(obj, ok, msg);
                    }
                }
            } catch (Throwable t) {
                out = parseWorldBossResult(new JSONObject(), false, "管理操作失敗，請確認網路連線");
            }
            final WorldBossResult fin = out;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    public static void redeemCodeAsync(Context ctx, final String rawCode, final Callback<ClaimResult> cb) {
        final Context appCtx = ctx.getApplicationContext();
        final String code = rawCode == null ? "" : rawCode.trim().toUpperCase(java.util.Locale.ROOT);
        IO.execute(() -> {
            ClaimResult out;
            try {
                String token = BroadcastNoticeManager.getUserToken(appCtx);
                if (token == null || token.trim().isEmpty()) {
                    out = new ClaimResult(false, "請先登入帳號後再兌換禮包序號！", null);
                } else if (code.isEmpty()) {
                    out = new ClaimResult(false, "請輸入禮包序號！", null);
                } else {
                    String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
                    JSONObject req = new JSONObject();
                    req.put("action", "redeemCode");
                    req.put("token", token);
                    req.put("code", code);
                    String resp = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 25000);
                    JSONObject obj = new JSONObject(resp != null ? resp : "{}");
                    if (!obj.optBoolean("ok", false)) {
                        out = new ClaimResult(false, friendlyGasError(obj.optString("error")), null);
                    } else {
                        RewardBundle bundle = parseRewardBundle(obj.optJSONObject("reward"));
                        applyRewardBundle(appCtx, bundle);
                        String label = obj.optString("label", code);
                        out = new ClaimResult(true,
                                "🎁 序號「" + label + "」兌換成功！\n" + bundle.describeShort(), bundle);
                    }
                }
            } catch (Throwable t) {
                out = new ClaimResult(false, "兌換失敗，請確認網路連線", null);
            }
            final ClaimResult fin = out;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    /** Atomically applies an authenticated server-granted reward payload inside STATE_LOCK. */
    private static void applyRewardBundle(Context ctx, RewardBundle b) {
        if (ctx == null || b == null) return;
        synchronized (EEPetManager.STATE_LOCK) {
            if (b.coins > 0) FunArcadeManager.grantCoinsInternalLocked(ctx, b.coins);
            if (b.tickets > 0) GamificationManager.grantGachaTickets(ctx, b.tickets);
            if (b.shards > 0) PetPowerupManager.addQuantumShardsLocked(ctx, b.shards);
            if (b.exp > 0) EEPetManager.grantBonusExpExactLocked(ctx, b.exp, 25);
            for (String lid : b.lootIds) {
                GamificationManager.unlockLootItemDirectlyLocked(ctx, lid);
            }
            for (Integer sid : b.skinIds) {
                if (sid != null && sid > 0) {
                    FunArcadeManager.unlockWidgetSkinDirectlyLocked(ctx, sid);
                }
            }
            for (String bid : b.badgeIds) {
                GamificationManager.unlockBadgeDirectlyLocked(ctx, bid);
            }
            GamificationManager.evaluateAndUnlockAchievements(ctx);
        }
        HYJHomeWidgetProvider.requestUpdate(ctx);
        CloudSyncManager.scheduleAutoUpload(ctx);
    }

    // ==================== #30 Owner-Only Redeem Code Management ====================

    public static final class OwnerRedeemCodeEntry {
        public final String code;
        public final String label;
        public final boolean active;
        public final String expiresAt;
        public final int maxUses;
        public final int usedCount;
        public final RewardBundle reward;
        public final long createdAt;

        OwnerRedeemCodeEntry(String code, String label, boolean active, String expiresAt,
                             int maxUses, int usedCount, RewardBundle reward, long createdAt) {
            this.code = code;
            this.label = label;
            this.active = active;
            this.expiresAt = expiresAt;
            this.maxUses = maxUses;
            this.usedCount = usedCount;
            this.reward = reward;
            this.createdAt = createdAt;
        }
    }

    public static final class OwnerCodesListResult {
        public final boolean ok;
        public final String message;
        public final List<OwnerRedeemCodeEntry> codes;

        OwnerCodesListResult(boolean ok, String message, List<OwnerRedeemCodeEntry> codes) {
            this.ok = ok;
            this.message = message;
            this.codes = codes;
        }
    }

    public static final class OwnerSaveResult {
        public final boolean ok;
        public final String message;
        public final OwnerRedeemCodeEntry entry;

        OwnerSaveResult(boolean ok, String message, OwnerRedeemCodeEntry entry) {
            this.ok = ok;
            this.message = message;
            this.entry = entry;
        }
    }

    private static String resolveOwnerToken(Context ctx) {
        String ownerJwt = BroadcastNoticeManager.getOwnerJwt(ctx);
        if (ownerJwt != null && !ownerJwt.trim().isEmpty()) {
            return ownerJwt.trim();
        }
        String userTok = BroadcastNoticeManager.getUserToken(ctx);
        return userTok != null ? userTok.trim() : "";
    }

    public static void ownerListRedeemCodesAsync(Context ctx, final Callback<OwnerCodesListResult> cb) {
        final Context appCtx = ctx.getApplicationContext();
        IO.execute(() -> {
            OwnerCodesListResult out;
            try {
                if (!EEPetManager.isAdminSession(appCtx)) {
                    out = new OwnerCodesListResult(false, "僅限總管理員使用此功能", new ArrayList<>());
                } else {
                    String token = resolveOwnerToken(appCtx);
                    if (token.isEmpty()) {
                        out = new OwnerCodesListResult(false, "請先登入總管理員帳號（或於 admin.html 解鎖主密碼）", new ArrayList<>());
                    } else {
                        String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
                        JSONObject req = new JSONObject();
                        req.put("action", "ownerListRedeemCodes");
                        req.put("token", token);
                        String resp = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 20000);
                        JSONObject obj = new JSONObject(resp != null ? resp : "{}");
                        if (!obj.optBoolean("ok", false)) {
                            out = new OwnerCodesListResult(false, friendlyGasError(obj.optString("error")), new ArrayList<>());
                        } else {
                            List<OwnerRedeemCodeEntry> list = new ArrayList<>();
                            JSONArray arr = obj.optJSONArray("codes");
                            if (arr != null) {
                                for (int i = 0; i < arr.length(); i++) {
                                    OwnerRedeemCodeEntry e = parseOwnerEntry(arr.optJSONObject(i));
                                    if (e != null) list.add(e);
                                }
                            }
                            out = new OwnerCodesListResult(true, "", list);
                        }
                    }
                }
            } catch (Throwable t) {
                out = new OwnerCodesListResult(false, "讀取序號清單失敗，請確認網路連線", new ArrayList<>());
            }
            final OwnerCodesListResult fin = out;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    public static void ownerSaveRedeemCodeAsync(Context ctx, final String rawCode, final boolean autoGenerate,
                                                final String label, final String expiresAt, final int maxUses,
                                                final int coins, final int tickets, final int exp, final int shards,
                                                final List<String> lootIds, final List<String> badgeIds,
                                                final List<Integer> skinIds,
                                                final Callback<OwnerSaveResult> cb) {
        final Context appCtx = ctx.getApplicationContext();
        IO.execute(() -> {
            OwnerSaveResult out;
            try {
                if (!EEPetManager.isAdminSession(appCtx)) {
                    out = new OwnerSaveResult(false, "僅限總管理員製作序號", null);
                } else {
                    String token = resolveOwnerToken(appCtx);
                    if (token.isEmpty()) {
                        out = new OwnerSaveResult(false, "缺少總管理員憑證，請先登入總管理員帳號", null);
                    } else {
                        String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
                        JSONObject reward = new JSONObject();
                        reward.put("coins", Math.max(0, coins));
                        reward.put("tickets", Math.max(0, tickets));
                        reward.put("exp", Math.max(0, exp));
                        reward.put("shards", Math.max(0, shards));
                        JSONArray la = new JSONArray();
                        if (lootIds != null) for (String id : lootIds) la.put(id);
                        JSONArray ba = new JSONArray();
                        if (badgeIds != null) for (String id : badgeIds) ba.put(id);
                        JSONArray sa = new JSONArray();
                        if (skinIds != null) for (Integer id : skinIds) {
                            if (id != null && id > 0) sa.put(id.intValue());
                        }
                        reward.put("lootIds", la);
                        reward.put("badgeIds", ba);
                        reward.put("skinIds", sa);

                        JSONObject req = new JSONObject();
                        req.put("action", "ownerSaveRedeemCode");
                        req.put("token", token);
                        req.put("code", rawCode != null ? rawCode.trim().toUpperCase(java.util.Locale.ROOT) : "");
                        req.put("autoGenerate", autoGenerate);
                        req.put("label", label != null ? label.trim() : "");
                        req.put("active", true);
                        req.put("expiresAt", expiresAt != null ? expiresAt.trim() : "");
                        req.put("maxUses", Math.max(0, maxUses));
                        req.put("reward", reward);

                        String resp = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 25000);
                        JSONObject obj = new JSONObject(resp != null ? resp : "{}");
                        if (!obj.optBoolean("ok", false)) {
                            out = new OwnerSaveResult(false, friendlyGasError(obj.optString("error")), null);
                        } else {
                            out = new OwnerSaveResult(true, obj.optString("message", "已建立序號！"),
                                    parseOwnerEntry(obj.optJSONObject("entry")));
                        }
                    }
                }
            } catch (Throwable t) {
                out = new OwnerSaveResult(false, "建立序號失敗，請確認網路連線", null);
            }
            final OwnerSaveResult fin = out;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    public static void ownerToggleRedeemCodeAsync(Context ctx, final String code, final boolean nextActive,
                                                  final Callback<ClaimResult> cb) {
        final Context appCtx = ctx.getApplicationContext();
        IO.execute(() -> {
            ClaimResult out;
            try {
                if (!EEPetManager.isAdminSession(appCtx)) {
                    out = new ClaimResult(false, "僅限總管理員操作", null);
                } else {
                    String token = resolveOwnerToken(appCtx);
                    if (token.isEmpty()) {
                        out = new ClaimResult(false, "缺少總管理員憑證", null);
                    } else {
                        String apiUrl = BroadcastNoticeManager.getSyncApiUrl(appCtx);
                        JSONObject req = new JSONObject();
                        req.put("action", "ownerToggleRedeemCode");
                        req.put("token", token);
                        req.put("code", code != null ? code.trim().toUpperCase(java.util.Locale.ROOT) : "");
                        req.put("active", nextActive);
                        String resp = BroadcastNoticeManager.postJsonToGas(apiUrl, req.toString(), 12000, 20000);
                        JSONObject obj = new JSONObject(resp != null ? resp : "{}");
                        out = new ClaimResult(obj.optBoolean("ok", false),
                                obj.optBoolean("ok", false) ? obj.optString("message", "已更新狀態")
                                        : friendlyGasError(obj.optString("error")),
                                null);
                    }
                }
            } catch (Throwable t) {
                out = new ClaimResult(false, "更新序號狀態失敗", null);
            }
            final ClaimResult fin = out;
            MAIN.post(() -> cb.onResult(fin));
        });
    }

    private static OwnerRedeemCodeEntry parseOwnerEntry(JSONObject o) {
        if (o == null) return null;
        return new OwnerRedeemCodeEntry(
                o.optString("code", ""),
                o.optString("label", ""),
                o.optBoolean("active", true),
                o.optString("expiresAt", ""),
                o.optInt("maxUses", 0),
                o.optInt("usedCount", 0),
                parseRewardBundle(o.optJSONObject("reward")),
                o.optLong("createdAt", 0L)
        );
    }

    private static List<RankingEntry> parseRankList(JSONArray arr) {
        List<RankingEntry> list = new ArrayList<>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            list.add(new RankingEntry(
                    o.optInt("rank", i + 1),
                    o.optString("nickname", "電機刷題玩家"),
                    o.optString("petName", "EE 電寶"),
                    o.optInt("petLevel", 1),
                    o.optInt("petExp", 0),
                    o.optInt("bossTotalKills", 0)
            ));
        }
        return list;
    }

    private static RewardBundle parseRewardBundle(JSONObject o) {
        if (o == null) return new RewardBundle(0, 0, 0, 0, new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        List<String> loots = new ArrayList<>();
        JSONArray la = o.optJSONArray("lootIds");
        if (la != null) {
            for (int i = 0; i < la.length(); i++) {
                String id = la.optString(i, "").trim();
                if (!id.isEmpty()) loots.add(id);
            }
        }
        List<String> badges = new ArrayList<>();
        JSONArray ba = o.optJSONArray("badgeIds");
        if (ba != null) {
            for (int i = 0; i < ba.length(); i++) {
                String id = ba.optString(i, "").trim();
                if (!id.isEmpty()) badges.add(id);
            }
        }
        List<Integer> skins = new ArrayList<>();
        JSONArray sa = o.optJSONArray("skinIds");
        if (sa != null) {
            for (int i = 0; i < sa.length(); i++) {
                int sid = sa.optInt(i, -1);
                if (sid > 0 && sid < FunArcadeManager.WIDGET_SKINS.length && !skins.contains(sid)) {
                    skins.add(sid);
                }
            }
        }
        return new RewardBundle(
                Math.max(0, o.optInt("coins", 0)),
                Math.max(0, o.optInt("tickets", 0)),
                Math.max(0, o.optInt("exp", 0)),
                Math.max(0, o.optInt("shards", 0)),
                loots,
                badges,
                skins
        );
    }

    private static WorldBossResult parseWorldBossResult(JSONObject obj, boolean ok, String msg) {
        JSONObject boss = obj != null ? obj.optJSONObject("boss") : null;
        boolean hasBossData = boss != null;
        String mode = obj != null ? obj.optString("mode", "") : "";
        boolean tokenExpired = obj != null && obj.optBoolean("tokenExpired", false);
        int tier = boss != null ? boss.optInt("tier", 1) : 1;
        String name = boss != null ? boss.optString("name", "2027 段考超巨型世界王") : "2027 段考超巨型世界王";
        int maxHp = boss != null ? boss.optInt("maxHp", 100_000) : 100_000;
        int curHp = boss != null ? boss.optInt("currentHp", maxHp) : maxHp;
        int totalHits = boss != null ? boss.optInt("totalHits", 0) : 0;
        int defeated = boss != null ? boss.optInt("defeatedCount", 0) : 0;

        int topLimit = obj != null ? obj.optInt("topRewardRankLimit", 5) : 5;
        int totalWebDmg = obj != null ? obj.optInt("totalWebDamage", 0) : 0;
        int totalAppDmg = obj != null ? obj.optInt("totalAppDamage", 0) : 0;
        int myRank = obj != null ? obj.optInt("myRank", 0) : 0;
        boolean inTop5 = obj != null && (obj.optBoolean("inTop5", false) || (myRank >= 1 && myRank <= Math.max(1, topLimit)));
        int cutoffDmg = obj != null ? obj.optInt("top5CutoffDamage", 0) : 0;
        int gapToTop5 = obj != null ? obj.optInt("gapToTop5", 0) : 0;

        int myDmg = obj != null ? obj.optInt("myDamage", 0) : 0;
        int myWebDmg = obj != null ? obj.optInt("myWebDamage", 0) : 0;
        int myAppDmg = obj != null ? obj.optInt("myAppDamage", 0) : 0;
        int myWebHitsTotal = obj != null ? obj.optInt("myWebHitsTotal", 0) : 0;
        int myAppHitsTotal = obj != null ? obj.optInt("myAppHitsTotal", 0) : 0;
        int appHits = obj != null ? obj.optInt("myAppHitsToday", 0) : 0;
        int appLimit = obj != null ? obj.optInt("appDailyLimit", 0) : 0;
        int webDmg = obj != null ? obj.optInt("webDamagePerHit", 50) : 50;
        int appDmg = obj != null ? obj.optInt("appDamagePerHit", 50) : 50;
        int petLv = obj != null ? obj.optInt("viewerPetLevel", 1) : 1;
        int totalAnswered = obj != null ? obj.optInt("totalAnswered", 0) : 0;
        int totalHitsUsed = obj != null ? obj.optInt("totalHitsUsed", 0) : 0;
        int availableHits = obj != null ? obj.optInt("availableHits", 0) : 0;
        int maxBurstHits = obj != null ? obj.optInt("maxBurstHits", 100) : 100;
        boolean hasPend = obj != null && obj.optBoolean("hasPendingReward", false);
        RewardBundle pend = (obj != null && obj.optJSONObject("pendingReward") != null)
                ? parseRewardBundle(obj.optJSONObject("pendingReward")) : null;

        List<WorldBossContrib> tops = new ArrayList<>();
        JSONArray ta = obj != null ? obj.optJSONArray("topContributors") : null;
        if (ta != null) {
            for (int i = 0; i < ta.length(); i++) {
                JSONObject c = ta.optJSONObject(i);
                if (c == null) continue;
                int rank = c.optInt("rank", i + 1);
                tops.add(new WorldBossContrib(
                        rank,
                        c.optString("nickname", "勇者"),
                        c.optInt("totalDamage", 0),
                        c.optInt("webDamage", 0),
                        c.optInt("appDamage", 0),
                        c.optBoolean("inTop5", rank <= Math.max(1, topLimit))
                ));
            }
        }
        return new WorldBossResult(ok, msg, hasBossData, mode, tokenExpired,
                tier, name, maxHp, curHp, totalHits, defeated,
                topLimit, totalWebDmg, totalAppDmg, myRank, inTop5, cutoffDmg, gapToTop5,
                myDmg, myWebDmg, myAppDmg, myWebHitsTotal, myAppHitsTotal,
                appHits, appLimit, webDmg, appDmg, petLv,
                totalAnswered, totalHitsUsed, availableHits, maxBurstHits,
                hasPend, pend, tops);
    }
}
