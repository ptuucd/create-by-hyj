/**
 * HYJ 刷題平台 — 全站會員系統、管理員權限、排行榜、彈窗通知、網站計數器與跨站同步後端 v2
 * 搭配 Google Sheets + Google Apps Script Web App 使用
 */

const SHEET_NAMES = {
  USERS: 'Users',
  OTPS: 'OtpCodes',
  PROGRESS: 'QuizProgress',
  LOGS: 'PracticeLogs',
  STATS: 'UserStats',
  LEADERBOARDS: 'Leaderboards',
  NOTICES: 'Notices',
  COUNTERS: 'SiteCounters',
  OWNER_SPACE_POSTS: 'OwnerSpacePosts',
  OWNER_SPACE_CONFIG: 'OwnerSpaceConfig',
  APP_CLOUD_DATA: 'AppCloudData',
  WORLD_BOSS: 'WorldBoss',
  WORLD_BOSS_CONTRIB: 'WorldBossContrib',
  REDEEM_CODES: 'RedeemCodes',
  REDEEM_CLAIMS: 'RedeemClaims'
};

const GITHUB_OWNER_REPO = 'ptuucd/create-by-hyj';
const TOKEN_TTL_MS = 30 * 24 * 60 * 60 * 1000; // 30 天
const OTP_TTL_MS = 10 * 60 * 1000;            // 10 分鐘
const OTP_COOLDOWN_MS = 60 * 1000;            // 60 秒冷卻
const OTP_DAILY_MAX_PER_EMAIL = 5;            // 同一信箱每日最多寄 5 封
const OTP_MAX_ATTEMPTS = 5;                   // 單組驗證碼最多試錯 5 次

const LOGIN_MAX_FAILS = 5;
const LOGIN_LOCKOUT_MS = 15 * 60 * 1000;
const LOGIN_LOCKOUT_TTL_SEC = 15 * 60;
const DEFAULT_PRIMARY_OWNER_EMAIL = '666danny888@gmail.com';
const GOOGLE_REAUTH_MAX_AGE_SEC = 5 * 60;

const DEFAULT_PERMISSIONS = {
  viewUsers: false,
  editUsers: false,
  manageNotices: false,
  manageLeaderboards: false,
  viewCounter: false,
  managePosts: false,
  manageSite: false
};

const MEMO_PROPS_ = {};

function getSchemaMap_() {
  return {
    [SHEET_NAMES.USERS]: [
      'userId', 'email', 'nickname', 'authProvider', 'googleSub',
      'salt', 'passwordHash', 'verified', 'bookmarksJson', 'createdAt', 'lastLoginAt',
      'siteEmailVerified', 'role', 'permissionsJson', 'tokenVersion'
    ],
    [SHEET_NAMES.OTPS]: [
      'email', 'purpose', 'codeHash', 'expiresAt', 'attempts',
      'sendCount', 'sendDate', 'lastSentAt', 'used'
    ],
    [SHEET_NAMES.PROGRESS]: [
      'rowKey', 'userId', 'quizId', 'wrongIdsJson', 'doneIdsJson',
      'totalQuestions', 'attemptCount', 'lastScope', 'lastVisitedAt', 'updatedAt'
    ],
    [SHEET_NAMES.LOGS]: [
      'timestamp', 'userId', 'quizId', 'mode', 'scope', 'correct', 'wrong'
    ],
    [SHEET_NAMES.STATS]: [
      'userId', 'scoredMapJson', 'timeBucketsJson', 'dismissedNoticesJson',
      'activeSeconds', 'totalAnswered', 'totalCorrect', 'totalWrong', 'updatedAt'
    ],
    [SHEET_NAMES.LEADERBOARDS]: [
      'id', 'name', 'enabled', 'startAt', 'endAt', 'scopesJson',
      'metricMode', 'formulaJson', 'minAnswered', 'includeAdmins', 'createdAt', 'updatedAt'
    ],
    [SHEET_NAMES.NOTICES]: [
      'noticeId', 'targetType', 'targetUserIdsJson', 'title', 'message',
      'active', 'createdAt', 'createdBy', 'readUserIdsJson'
    ],
    [SHEET_NAMES.COUNTERS]: [
      'pageId', 'count', 'updatedAt'
    ],
    [SHEET_NAMES.OWNER_SPACE_POSTS]: [
      'itemId', 'title', 'content', 'category', 'pinned',
      'visibility', 'allowedUserIdsJson', 'attachmentsJson',
      'createdAt', 'updatedAt', 'createdBy'
    ],
    [SHEET_NAMES.OWNER_SPACE_CONFIG]: [
      'configKey', 'valueJson', 'updatedAt'
    ],
    [SHEET_NAMES.APP_CLOUD_DATA]: [
      'userId', 'accountLabel', 'revision', 'petName', 'petLevel', 'petExp',
      'coins', 'freeCandyCount', 'bossTotalKills', 'unlockedLootCount',
      'unlockedBadgeCount', 'noteCount', 'noteUsedMB', 'updatedAt', 'applyOverride',
      'gachaTickets', 'unlockedBadgesJson', 'unlockedLootJson', 'unlockedWidgetSkinsJson',
      'ownedDecorMask', 'petAppearanceJson',
      'countdownsJson', 'checklistJson', 'examScheduleJson',
      'weeklyTimetableJson', 'stickyNotesJson', 'remindersJson'
    ],
    [SHEET_NAMES.WORLD_BOSS]: [
      'bossId', 'tier', 'name', 'maxHp', 'currentHp', 'totalHits', 'defeatedCount', 'updatedAt'
    ],
    [SHEET_NAMES.WORLD_BOSS_CONTRIB]: [
      'userId', 'nickname', 'totalDamage', 'dailyDate', 'webHitsToday', 'appHitsToday',
      'lastHitAt', 'pendingRewardJson', 'claimedCount', 'updatedAt', 'totalHitsUsed', 'lastContribTier',
      'webDamageTotal', 'appDamageTotal', 'webHitsTotal', 'appHitsTotal'
    ],
    [SHEET_NAMES.REDEEM_CODES]: [
      'code', 'label', 'active', 'expiresAt', 'maxUses', 'usedCount', 'rewardJson', 'createdAt'
    ],
    [SHEET_NAMES.REDEEM_CLAIMS]: [
      'claimKey', 'code', 'userId', 'nickname', 'rewardJson', 'claimedAt'
    ]
  };
}

/**
 * 【首次或升級執行】自動建立或補齊所有工作表與欄位標題
 */
function setupDatabase() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const schemas = getSchemaMap_();

  Object.keys(schemas).forEach(name => {
    ensureSheetSchema_(ss, name, schemas[name]);
  });

  getOrCreateSecret_('TOKEN_SECRET');
  getOrCreateSecret_('SERVER_PEPPER');
  try {
    getOrCreateOwnerSpaceFolder_(ss, loadOwnerSpaceConfig_(ss));
  } catch (e) {
    Logger.log('版主小空間資料夾初始化略過（如需上傳檔案請執行 setupOwnerSpace 授權雲端硬碟）：' + (e.message || e));
  }
  Logger.log('資料庫與安全密鑰初始化/升級完成！');
}

function ensureSheetSchema_(ss, name, cols) {
  let sheet = ss.getSheetByName(name);
  if (!sheet) {
    sheet = ss.insertSheet(name);
    sheet.appendRow(cols);
    sheet.setFrozenRows(1);
    return sheet;
  }
  const lastCol = Math.max(sheet.getLastColumn(), 1);
  if (sheet.getLastRow() === 0) {
    sheet.appendRow(cols);
    sheet.setFrozenRows(1);
    return sheet;
  }
  const header = sheet.getRange(1, 1, 1, lastCol).getValues()[0];
  for (let i = 0; i < cols.length; i++) {
    if (i >= header.length || !String(header[i] || '').trim()) {
      sheet.getRange(1, i + 1).setValue(cols[i]);
    }
  }
  return sheet;
}

function getSheetSafe_(ss, name) {
  const existing = ss.getSheetByName(name);
  if (existing) {
    if (name === SHEET_NAMES.USERS && existing.getLastColumn() < 15) {
      return ensureSheetSchema_(ss, name, getSchemaMap_()[name]);
    }
    if (name === SHEET_NAMES.WORLD_BOSS_CONTRIB && existing.getLastColumn() < 16) {
      return ensureSheetSchema_(ss, name, getSchemaMap_()[name]);
    }
    return existing;
  }
  return ensureSheetSchema_(ss, name, getSchemaMap_()[name]);
}

function setupGoogleClientId() {
  const clientId = '請在這裡貼上你的_CLIENT_ID.apps.googleusercontent.com';
  if (!clientId || clientId.includes('請在這裡貼上')) {
    throw new Error('請先填入有效的 Google Client ID');
  }
  PropertiesService.getScriptProperties().setProperty('GOOGLE_CLIENT_ID', clientId.trim());
  MEMO_PROPS_.GOOGLE_CLIENT_ID = clientId.trim();
  Logger.log('GOOGLE_CLIENT_ID 已儲存完成');
}

function doGet(e) {
  const action = (e && e.parameter && e.parameter.action) || 'ping';
  if (action === 'ping') {
    const hasClientId = Boolean(getGoogleClientId_());
    let emailOtpReady = false;
    try {
      emailOtpReady = MailApp.getRemainingDailyQuota() > 0;
    } catch (e) {}
    return jsonOut_({
      ok: true,
      service: 'hyj-user-sync-v2',
      googleLoginReady: hasClientId,
      emailOtpReady,
      ownerGithubBound: Boolean(getPropCached_('COADMIN_GITHUB_TOKEN')),
      ownerSpaceSupported: true,
      appCloudSyncSupported: true,
      appCloudSheetEnabled: true,
      appCloudNoteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES,
      arcadeOnlineSupported: true,
      rankingsSupported: true,
      worldBossSupported: true,
      worldBossQuizChargeSupported: true,
      worldBossAutoDeductSupported: true,
      worldBossSourceSplitSupported: true,
      worldBossTop5OnlySupported: true,
      worldBossOwnerAdminSupported: true,
      redeemCodesSupported: true,
      ownerRedeemAdminSupported: true,
      redeemWidgetSkinsSupported: true
    });
  }
  return jsonOut_({ ok: false, error: 'Unsupported GET action' });
}

function doPost(e) {
  try {
    const raw = (e && e.postData && e.postData.contents) || '{}';
    const parsed = JSON.parse(raw);
    const body = (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) ? parsed : {};
    const action = String(body.action || '').trim();

    switch (action) {
      case 'sendOtp':
        return jsonOut_(handleSendOtp_(body));
      case 'register':
        return jsonOut_(handleRegister_(body));
      case 'login':
        return jsonOut_(handleLogin_(body));
      case 'resetPassword':
        return jsonOut_(handleResetPassword_(body));
      case 'googleLogin':
        return jsonOut_(handleGoogleLogin_(body));
      case 'getProgress':
        return jsonOut_(handleGetProgress_(body));
      case 'syncProgress':
        return jsonOut_(handleSyncProgress_(body));
      case 'syncBookmarks':
        return jsonOut_(handleSyncBookmarks_(body));
      case 'syncActivity':
        return jsonOut_(handleSyncActivity_(body));
      case 'logPractice':
        return jsonOut_(handleLogPractice_(body));
      case 'updateProfile':
        return jsonOut_(handleUpdateProfile_(body));
      case 'verifyProfileEmail':
        return jsonOut_(handleVerifyProfileEmail_(body));
      case 'hitCounter':
        return jsonOut_(handleHitCounter_(body));
      case 'getPlatformState':
        return jsonOut_(handleGetPlatformState_(body));
      case 'dismissNotice':
        return jsonOut_(handleDismissNotice_(body));
      case 'ownerExchangeToken':
        return jsonOut_(handleOwnerExchangeToken_(body));
      case 'adminSetGithubBridge':
        return jsonOut_(handleAdminSetGithubBridge_(body));
      case 'adminListUsers':
        return jsonOut_(handleAdminListUsers_(body));
      case 'adminUpdateUser':
        return jsonOut_(handleAdminUpdateUser_(body));
      case 'adminCreateNotice':
        return jsonOut_(handleAdminCreateNotice_(body));
      case 'adminListNotices':
        return jsonOut_(handleAdminListNotices_(body));
      case 'adminDeleteNotice':
        return jsonOut_(handleAdminDeleteNotice_(body));
      case 'adminListLeaderboards':
        return jsonOut_(handleAdminListLeaderboards_(body));
      case 'adminSaveLeaderboard':
        return jsonOut_(handleAdminSaveLeaderboard_(body));
      case 'adminDeleteLeaderboard':
        return jsonOut_(handleAdminDeleteLeaderboard_(body));
      case 'adminGetCounterStats':
        return jsonOut_(handleAdminGetCounterStats_(body));
      case 'adminLoadDataJson':
        return jsonOut_(handleAdminLoadDataJson_(body));
      case 'adminCommitDataJson':
        return jsonOut_(handleAdminCommitDataJson_(body));
      case 'adminUploadImage':
        return jsonOut_(handleAdminUploadImage_(body));
      case 'ownerSpaceGetState':
        return jsonOut_(handleOwnerSpaceGetState_(body));
      case 'ownerSpaceSavePost':
        return jsonOut_(handleOwnerSpaceSavePost_(body));
      case 'ownerSpaceDeletePost':
        return jsonOut_(handleOwnerSpaceDeletePost_(body));
      case 'ownerSpaceSaveConfig':
        return jsonOut_(handleOwnerSpaceSaveConfig_(body));
      case 'ownerSpaceUploadSmallFile':
        return jsonOut_(handleOwnerSpaceUploadSmallFile_(body));
      case 'ownerSpaceInitUpload':
        return jsonOut_(handleOwnerSpaceInitUpload_(body));
      case 'ownerSpaceUploadChunk':
        return jsonOut_(handleOwnerSpaceUploadChunk_(body));
      case 'ownerSpaceFinalizeUpload':
        return jsonOut_(handleOwnerSpaceFinalizeUpload_(body));
      case 'ownerSpaceTrashFiles':
        return jsonOut_(handleOwnerSpaceTrashFiles_(body));
      case 'appCloudLoad':
        return jsonOut_(handleAppCloudLoad_(body));
      case 'appCloudSave':
        return jsonOut_(handleAppCloudSave_(body));
      case 'appCloudUploadNoteImage':
        return jsonOut_(handleAppCloudUploadNoteImage_(body));
      case 'appCloudDownloadNoteImage':
        return jsonOut_(handleAppCloudDownloadNoteImage_(body));
      case 'appCloudDeleteNoteImages':
        return jsonOut_(handleAppCloudDeleteNoteImages_(body));
      case 'appGetRankings':
        return jsonOut_(handleAppGetRankings_(body));
      case 'worldBossGetState':
        return jsonOut_(handleWorldBossGetState_(body));
      case 'worldBossAttack':
        return jsonOut_(handleWorldBossAttack_(body));
      case 'worldBossClaimReward':
        return jsonOut_(handleWorldBossClaimReward_(body));
      case 'ownerWorldBossAction':
        return jsonOut_(handleOwnerWorldBossAction_(body));
      case 'redeemCode':
        return jsonOut_(handleRedeemCode_(body));
      case 'ownerListRedeemCodes':
        return jsonOut_(handleOwnerListRedeemCodes_(body));
      case 'ownerSaveRedeemCode':
        return jsonOut_(handleOwnerSaveRedeemCode_(body));
      case 'ownerToggleRedeemCode':
        return jsonOut_(handleOwnerToggleRedeemCode_(body));
      default:
        return jsonOut_({ ok: false, error: '未知的操作類型：' + action });
    }
  } catch (err) {
    return jsonOut_({ ok: false, error: err.message || String(err) });
  }
}

// ================= 1. 帳號認證、高速驗證與 Gmail OTP =================

function handleSendOtp_(body) {
  const email = normalizeEmail_(body.email);
  const purposeRaw = String(body.purpose || 'register');
  if (!['register', 'reset', 'verifyEmail'].includes(purposeRaw)) {
    throw new Error('無效的驗證碼用途');
  }
  const purpose = purposeRaw;
  if (!isValidEmail_(email)) throw new Error('請輸入有效的 Email 格式');

  let authUserId = '';
  if (purpose === 'verifyEmail') {
    const sess = verifyToken_(body.token);
    if (isSyntheticOwnerSession_(sess)) {
      throw new Error('系統總管理員虛擬帳號不支援站內信箱綁定驗證');
    }
    authUserId = sess.uid;
  }

  try {
    if (MailApp.getRemainingDailyQuota() <= 0) {
      throw new Error('今日系統驗證信寄送配額已用完，請明天再試或改用 Google 一鍵登入');
    }
  } catch (qErr) {
    if (String(qErr && qErr.message || '').includes('配額')) throw qErr;
  }

  let emailPayload = null;

  withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const userRow = findRowByColumn_(userSheet, 2, email);

    if (purpose === 'register' && userRow) {
      throw new Error('此 Email 已經註冊過，請直接登入（若忘記密碼可使用重設功能）');
    }
    if (purpose === 'reset' && !userRow) {
      throw new Error('查無此 Email 的註冊紀錄');
    }
    if (purpose === 'verifyEmail') {
      if (userRow && String(userRow.values[0]) !== authUserId) {
        throw new Error('此 Email 已被其他帳號使用');
      }
    }

    const otpSheet = getSheetSafe_(ss, SHEET_NAMES.OTPS);
    const now = Date.now();
    const todayStr = Utilities.formatDate(new Date(now), 'Asia/Taipei', 'yyyy-MM-dd');
    const existingOtp = findRowByTwoColumns_(otpSheet, 1, email, 2, purpose);

    let sendCount = 1;
    if (existingOtp) {
      const lastSent = Number(existingOtp.values[7]) || 0;
      const rawPrevDate = existingOtp.values[6];
      const prevDate = rawPrevDate instanceof Date
        ? Utilities.formatDate(rawPrevDate, 'Asia/Taipei', 'yyyy-MM-dd')
        : String(rawPrevDate || '').replace(/^'/, '');
      const prevCount = Number(existingOtp.values[5]) || 0;

      if (now - lastSent < OTP_COOLDOWN_MS) {
        const waitSec = Math.ceil((OTP_COOLDOWN_MS - (now - lastSent)) / 1000);
        throw new Error(`請於 ${waitSec} 秒後再重新發送驗證碼`);
      }
      if (prevDate === todayStr) {
        if (prevCount >= OTP_DAILY_MAX_PER_EMAIL) {
          throw new Error('此信箱今日發送驗證碼次數已達上限，請明天再試或改用 Google 登入');
        }
        sendCount = prevCount + 1;
      }
    }

    const pepper = getOrCreateSecret_('SERVER_PEPPER');
    const randHex = hmacHex_(Utilities.getUuid() + ':' + now + ':' + email + ':' + purpose, pepper).slice(0, 8);
    const code = String(100000 + (parseInt(randHex, 16) % 900000));
    const codeHash = hmacHex_(`${email}:${purpose}:${code}`, pepper);
    const expiresAt = now + OTP_TTL_MS;

    const rowData = [
      safeCellStr_(email), purpose, codeHash, expiresAt, 0, sendCount, "'" + todayStr, now, 'FALSE'
    ];
    if (existingOtp) {
      otpSheet.getRange(existingOtp.rowIndex, 1, 1, rowData.length).setValues([rowData]);
    } else {
      otpSheet.appendRow(rowData);
    }

    const purposeLabel = purpose === 'reset' ? '重設密碼' : (purpose === 'verifyEmail' ? '信箱驗證' : '帳號註冊');
    emailPayload = {
      to: email,
      subject: `【HYJ 刷題平台】${purposeLabel}驗證碼：${code}`,
      htmlBody: buildOtpEmailHtml_(purposeLabel, code),
      name: 'HYJ 刷題平台'
    };
  });

  // 鎖釋放後再寄信，不阻塞其他同時操作者
  try {
    MailApp.sendEmail(emailPayload);
  } catch (mailErr) {
    throw new Error('驗證信寄送失敗（可能已達今日配額），請改用 Google 登入或稍後再試：' + mailErr.message);
  }

  return { ok: true, cooldownSec: 60 };
}

function buildOtpEmailHtml_(purposeLabel, code) {
  return `
    <div style="font-family:system-ui,-apple-system,sans-serif;max-width:480px;margin:0 auto;padding:24px;border:1px solid #e2e8f0;border-radius:12px;">
      <h2 style="margin:0 0 12px;color:#0f172a;">HYJ 刷題平台 — ${purposeLabel}驗證碼</h2>
      <p style="color:#475569;font-size:14px;line-height:1.6;">
        你正在進行「${purposeLabel}」，請輸入以下 6 位數驗證碼（10 分鐘內有效）：
      </p>
      <div style="margin:20px 0;padding:16px;background:#f1f5f9;border-radius:10px;text-align:center;font-size:32px;font-weight:700;letter-spacing:8px;color:#2563eb;">
        ${code}
      </div>
      <p style="color:#64748b;font-size:12px;">若非本人操作，請忽略這封信件即可。</p>
    </div>
  `;
}

function handleRegister_(body) {
  const email = normalizeEmail_(body.email);
  const otp = String(body.otp || '').trim();
  const password = String(body.password || '');
  const nickname = sanitizeNickname_(body.nickname, email);

  if (!isValidEmail_(email)) throw new Error('請輸入有效的 Email');
  if (!/^\d{6}$/.test(otp)) throw new Error('請輸入 6 位數字驗證碼');
  if (password.length < 6) throw new Error('密碼長度至少需 6 個字元');

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
    if (findRowByColumn_(userSheet, 2, email)) {
      throw new Error('此 Email 已註冊，請直接登入');
    }

    verifyAndConsumeOtp_(getSheetSafe_(ss, SHEET_NAMES.OTPS), email, 'register', otp);

    const now = Date.now();
    const userId = 'u_' + Utilities.getUuid().replace(/-/g, '').slice(0, 16);
    const salt = Utilities.getUuid().replace(/-/g, '').slice(0, 16);
    const pwdHash = hashPasswordFast_(password, salt);

    const initRow = [
      userId, safeCellStr_(email), safeCellStr_(nickname), 'email', '', salt, pwdHash, 'TRUE', '[]', now, now,
      'TRUE', 'user', JSON.stringify(DEFAULT_PERMISSIONS), 0
    ];
    userSheet.appendRow(initRow);
    const createdRow = findRowByColumn_(userSheet, 1, userId);
    let finalVals = createdRow ? createdRow.values : initRow;
    if (createdRow && isPrimaryOwnerUserRow_(createdRow.values)) {
      finalVals = syncPrimaryOwnerBindingRow_(ss, userSheet, createdRow);
    }

    const userObj = rowToUserObj_(finalVals);
    const token = issueToken_(userObj);
    return { ok: true, token, user: userObj, progress: {}, bookmarks: [] };
  });
}

function handleResetPassword_(body) {
  const email = normalizeEmail_(body.email);
  const otp = String(body.otp || '').trim();
  const newPassword = String(body.newPassword || '');

  if (!isValidEmail_(email)) throw new Error('請輸入有效的 Email');
  if (!/^\d{6}$/.test(otp)) throw new Error('請輸入 6 位數字驗證碼');
  if (newPassword.length < 6) throw new Error('新密碼長度至少需 6 個字元');

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const userRow = findRowByColumn_(userSheet, 2, email);
    if (!userRow) throw new Error('查無此信箱帳號');

    verifyAndConsumeOtp_(getSheetSafe_(ss, SHEET_NAMES.OTPS), email, 'reset', otp);

    const salt = Utilities.getUuid().replace(/-/g, '').slice(0, 16);
    const pwdHash = hashPasswordFast_(newPassword, salt);
    userSheet.getRange(userRow.rowIndex, 6, 1, 2).setValues([[salt, pwdHash]]);
    userSheet.getRange(userRow.rowIndex, 12).setValue('TRUE');
    if (String(userRow.values[3]) === 'google') {
      userSheet.getRange(userRow.rowIndex, 4).setValue('both');
    }
    bumpUserTokenVersion_(userSheet, userRow);
    clearLoginFailures_(email);

    return { ok: true };
  });
}

function handleLogin_(body) {
  const email = normalizeEmail_(body.email);
  const password = String(body.password || '');
  if (!isValidEmail_(email) || !password) throw new Error('請輸入 Email 與密碼');

  assertLoginNotLocked_(email);

  return withLock_(() => {
    assertLoginNotLocked_(email);
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const userRow = findRowByColumn_(userSheet, 2, email);
    if (!userRow) {
      const failState = recordLoginFailure_(email);
      if (failState.lockedUntil > Date.now()) {
        const waitMin = Math.max(1, Math.ceil((failState.lockedUntil - Date.now()) / 60000));
        throw new Error(`密碼連續錯誤已達 ${LOGIN_MAX_FAILS} 次，帳號已暫時鎖定 ${waitMin} 分鐘`);
      }
      throw new Error('帳號或密碼錯誤');
    }

    const salt = String(userRow.values[5] || '');
    const storedHash = String(userRow.values[6] || '');

    if (!storedHash || !salt) {
      recordLoginFailure_(email);
      throw new Error('此帳號先前使用 Google 登入，請點擊「使用 Google 帳號登入」或先點忘記密碼設定密碼');
    }

    if (!verifyPasswordSmart_(password, salt, storedHash)) {
      const failState = recordLoginFailure_(email);
      if (failState.lockedUntil > Date.now()) {
        const waitMin = Math.max(1, Math.ceil((failState.lockedUntil - Date.now()) / 60000));
        throw new Error(`密碼連續錯誤已達 ${LOGIN_MAX_FAILS} 次，帳號已暫時鎖定 ${waitMin} 分鐘`);
      }
      throw new Error('帳號或密碼錯誤');
    }

    clearLoginFailures_(email);
    const now = Date.now();
    // 若為舊版 400 次雜湊，登入成功後無感升級成高速 v2 雜湊
    if (!storedHash.startsWith('v2$')) {
      const fastHash = hashPasswordFast_(password, salt);
      userSheet.getRange(userRow.rowIndex, 7).setValue(fastHash);
    }
    userSheet.getRange(userRow.rowIndex, 11).setValue(now);

    let vals = userRow.values.slice();
    if (isPrimaryOwnerUserRow_(vals)) {
      vals = syncPrimaryOwnerBindingRow_(ss, userSheet, { rowIndex: userRow.rowIndex, values: vals });
    }
    const userObj = rowToUserObj_(vals);
    const bookmarks = safeParseJson_(userRow.values[8], []);
    const progress = loadUserProgressMap_(getSheetSafe_(ss, SHEET_NAMES.PROGRESS), userObj.userId);
    const statsRow = getUserStatsEntry_(ss, userObj.userId);
    userObj.stats = summarizeUserStats_(statsRow);
    const token = issueToken_(userObj);

    return { ok: true, token, user: userObj, progress, bookmarks };
  });
}

function verifyGoogleIdToken_(credential) {
  const tok = String(credential || '').trim();
  if (!tok) throw new Error('缺少 Google 登入憑證');

  const expectedClientId = getGoogleClientId_();
  if (!expectedClientId) {
    throw new Error('後端尚未設定 GOOGLE_CLIENT_ID，請管理員在 Apps Script 指令碼屬性中完成設定');
  }

  const verifyUrl = 'https://oauth2.googleapis.com/tokeninfo?id_token=' + encodeURIComponent(tok);
  const res = UrlFetchApp.fetch(verifyUrl, { method: 'get', muteHttpExceptions: true });
  if (res.getResponseCode() !== 200) {
    throw new Error('Google 憑證驗證失敗或已過期，請重新登入');
  }
  const info = JSON.parse(res.getContentText());

  if (info.aud !== expectedClientId) {
    throw new Error('Google Client ID 不相符（aud mismatch）');
  }
  if (info.iss && info.iss !== 'accounts.google.com' && info.iss !== 'https://accounts.google.com') {
    throw new Error('Google 憑證發行者驗證失敗（iss mismatch）');
  }
  const verified = info.email_verified === true || info.email_verified === 'true';
  if (!verified || !info.email || !info.sub) {
    throw new Error('此 Google 帳號信箱未完成驗證');
  }
  return info;
}

function handleGoogleLogin_(body) {
  const info = verifyGoogleIdToken_(body.credential);
  const email = normalizeEmail_(info.email);
  const googleSub = String(info.sub);
  const googleName = String(info.name || email.split('@')[0]).slice(0, 30);

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const now = Date.now();

    let userRow = findRowByColumn_(userSheet, 5, googleSub);
    if (!userRow) {
      userRow = findRowByColumn_(userSheet, 2, email);
    }

    let userObj;
    let bookmarks = [];

    if (userRow) {
      const existingSub = String(userRow.values[4] || '').trim();
      if (existingSub && existingSub !== googleSub) {
        throw new Error('此 Email 已綁定另一個 Google 帳號，請使用原本的登入方式');
      }
      const wasUnverified = !isRowEmailVerified_(userRow.values);
      const isOwnerEmail = email === getPrimaryOwnerEmail_();
      const existingProvider = String(userRow.values[3] || 'email');
      const updatedVals = userRow.values.slice();
      let nextProvider = existingProvider === 'email' ? 'both' : existingProvider;
      // 若曾有未驗證的冒充同名紀錄，以 Google 真實身分接管並清除未信任密碼，防止冒充帳號登入
      if (wasUnverified && isOwnerEmail && !existingSub) {
        nextProvider = 'google';
        updatedVals[5] = '';
        updatedVals[6] = '';
        userSheet.getRange(userRow.rowIndex, 6, 1, 2).setValues([['', '']]);
        bumpUserTokenVersion_(userSheet, { rowIndex: userRow.rowIndex, values: updatedVals });
        updatedVals[14] = parseTokenVersion_(updatedVals[14]) + 1;
      }
      userSheet.getRange(userRow.rowIndex, 4, 1, 2).setValues([[nextProvider, googleSub]]);
      userSheet.getRange(userRow.rowIndex, 8).setValue('TRUE');
      userSheet.getRange(userRow.rowIndex, 11).setValue(now);

      updatedVals[3] = nextProvider;
      updatedVals[4] = googleSub;
      updatedVals[7] = 'TRUE';
      if (!String(updatedVals[2] || '').trim()) {
        updatedVals[2] = googleName;
        userSheet.getRange(userRow.rowIndex, 3).setValue(safeCellStr_(googleName));
      }
      // 依規則 4.1=B：若舊紀錄尚未設 siteEmailVerified，Google-only 為 FALSE，曾透過 Email OTP 註冊的維持 TRUE
      if (updatedVals[11] === '' || updatedVals[11] === null || updatedVals[11] === undefined) {
        const initSiteVer = existingProvider === 'email' || existingProvider === 'both' ? 'TRUE' : 'FALSE';
        updatedVals[11] = initSiteVer;
        userSheet.getRange(userRow.rowIndex, 12).setValue(initSiteVer);
      }

      if (isPrimaryOwnerUserRow_(updatedVals)) {
        const synced = syncPrimaryOwnerBindingRow_(ss, userSheet, { rowIndex: userRow.rowIndex, values: updatedVals });
        userObj = rowToUserObj_(synced);
      } else {
        userObj = rowToUserObj_(updatedVals);
      }
      bookmarks = safeParseJson_(updatedVals[8], []);
    } else {
      const userId = 'g_' + googleSub.slice(0, 20);
      // 依規則 4.1=B：Google 帳號初次登入，站內驗證狀態預設 FALSE，可到個人主頁驗證信箱
      const initRow = [
        userId, safeCellStr_(email), safeCellStr_(googleName), 'google', googleSub, '', '', 'TRUE', '[]', now, now,
        'FALSE', 'user', JSON.stringify(DEFAULT_PERMISSIONS), 0
      ];
      userSheet.appendRow(initRow);
      const createdRow = findRowByColumn_(userSheet, 1, userId);
      let finalVals = createdRow ? createdRow.values : initRow;
      if (createdRow && isPrimaryOwnerUserRow_(createdRow.values)) {
        finalVals = syncPrimaryOwnerBindingRow_(ss, userSheet, createdRow);
      }
      userObj = rowToUserObj_(finalVals);
    }

    const progress = loadUserProgressMap_(getSheetSafe_(ss, SHEET_NAMES.PROGRESS), userObj.userId);
    const statsRow = getUserStatsEntry_(ss, userObj.userId);
    userObj.stats = summarizeUserStats_(statsRow);
    const token = issueToken_(userObj);

    return { ok: true, token, user: userObj, progress, bookmarks };
  });
}

// ================= 2. 個人主頁：修改暱稱 ＆ 站內驗證信箱 =================

function handleUpdateProfile_(body) {
  const session = verifyToken_(body.token);
  if (isSyntheticOwnerSession_(session)) throw new Error('請使用會員帳號修改個人暱稱');
  const nickname = sanitizeNickname_(body.nickname, session.email);

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const userRow = findRowByColumn_(userSheet, 1, session.uid);
    if (!userRow) throw new Error('帳號不存在');
    userSheet.getRange(userRow.rowIndex, 3).setValue(safeCellStr_(nickname));

    const updated = userRow.values.slice();
    updated[2] = nickname;
    const userObj = rowToUserObj_(updated);
    const statsRow = getUserStatsEntry_(ss, userObj.userId);
    userObj.stats = summarizeUserStats_(statsRow);
    const nextToken = issueToken_(userObj);
    return { ok: true, token: nextToken, user: userObj };
  });
}

function handleVerifyProfileEmail_(body) {
  const session = verifyToken_(body.token);
  if (isSyntheticOwnerSession_(session)) throw new Error('請先登入會員帳號');
  const email = normalizeEmail_(body.email || session.email);
  const otp = String(body.otp || '').trim();
  if (!isValidEmail_(email)) throw new Error('請輸入有效的 Email');
  if (!/^\d{6}$/.test(otp)) throw new Error('請輸入 6 位數字驗證碼');

  // 若為純 Google 帳號，先在 Lock 外驗證 Google ID Token（同 sub 且 auth_time／iat 於 5 分鐘內）
  let verifiedGoogleReauth = null;
  if (body.googleCredential) {
    verifiedGoogleReauth = verifyGoogleIdToken_(body.googleCredential);
  }

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const userRow = findRowByColumn_(userSheet, 1, session.uid);
    if (!userRow) throw new Error('帳號不存在');

    const salt = String(userRow.values[5] || '');
    const storedHash = String(userRow.values[6] || '');
    const hasLocalPassword = Boolean(salt && storedHash);

    if (hasLocalPassword) {
      const currentPassword = String(body.currentPassword || '');
      if (!currentPassword) {
        throw new Error('變更或驗證信箱請先輸入目前密碼');
      }
      if (!verifyPasswordSmart_(currentPassword, salt, storedHash)) {
        throw new Error('目前密碼錯誤，無法變更或驗證信箱');
      }
    } else {
      if (!verifiedGoogleReauth) {
        throw new Error('純 Google 帳號變更或驗證信箱前，請先重新進行 Google 身分驗證');
      }
      const existingSub = String(userRow.values[4] || '').trim();
      if (!existingSub || String(verifiedGoogleReauth.sub) !== existingSub) {
        throw new Error('重新驗證的 Google 帳號與目前登入帳號不符');
      }
      const nowSec = Math.floor(Date.now() / 1000);
      const hasAuthTime = verifiedGoogleReauth.auth_time !== undefined && verifiedGoogleReauth.auth_time !== null && verifiedGoogleReauth.auth_time !== '';
      const hasIat = verifiedGoogleReauth.iat !== undefined && verifiedGoogleReauth.iat !== null && verifiedGoogleReauth.iat !== '';
      if (!hasAuthTime && !hasIat) {
        throw new Error('Google 憑證缺少時間驗證欄位，請重新驗證後再試');
      }
      const refSec = Number(hasAuthTime ? verifiedGoogleReauth.auth_time : verifiedGoogleReauth.iat);
      if (!Number.isFinite(refSec) || (nowSec - refSec) > GOOGLE_REAUTH_MAX_AGE_SEC || (refSec - nowSec) > 60) {
        throw new Error('Google 重新驗證已超過 5 分鐘，請重新點選驗證後再送出');
      }
    }

    const conflict = findRowByColumn_(userSheet, 2, email);
    if (conflict && String(conflict.values[0]) !== session.uid) {
      throw new Error('此信箱已被其他帳號綁定');
    }

    verifyAndConsumeOtp_(getSheetSafe_(ss, SHEET_NAMES.OTPS), email, 'verifyEmail', otp);

    userSheet.getRange(userRow.rowIndex, 2).setValue(safeCellStr_(email));
    userSheet.getRange(userRow.rowIndex, 12).setValue('TRUE');
    const nextTv = bumpUserTokenVersion_(userSheet, userRow);

    let updated = userRow.values.slice();
    updated[1] = email;
    updated[11] = 'TRUE';
    updated[14] = nextTv;
    if (isPrimaryOwnerUserRow_(updated)) {
      updated = syncPrimaryOwnerBindingRow_(ss, userSheet, { rowIndex: userRow.rowIndex, values: updated });
    }
    const userObj = rowToUserObj_(updated);
    const statsRow = getUserStatsEntry_(ss, userObj.userId);
    userObj.stats = summarizeUserStats_(statsRow);
    const nextToken = issueToken_(userObj);
    return { ok: true, token: nextToken, user: userObj };
  });
}

// ================= 3. 刷題進度、防刷分作答事件、時數與書籤同步 =================

function handleGetProgress_(body) {
  const session = verifyToken_(body.token);
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
  const userRow = findRowByColumn_(userSheet, 1, session.uid);
  if (!userRow) throw new Error('帳號不存在或已被移除，請重新登入');

  const userObj = rowToUserObj_(userRow.values);
  const statsRow = getUserStatsEntry_(ss, userObj.userId);
  userObj.stats = summarizeUserStats_(statsRow);
  const bookmarks = safeParseJson_(userRow.values[8], []);
  const progress = loadUserProgressMap_(getSheetSafe_(ss, SHEET_NAMES.PROGRESS), userObj.userId);
  return { ok: true, user: userObj, progress, bookmarks };
}

function handleSyncProgress_(body) {
  const session = verifyToken_(body.token);
  const rawItems = Array.isArray(body.items) ? body.items : (body.quizId ? [body] : []);
  const items = rawItems.slice(0, 50);
  if (items.length === 0) throw new Error('缺少欲同步的科目資料');

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const progSheet = getSheetSafe_(ss, SHEET_NAMES.PROGRESS);
    const allRows = progSheet.getDataRange().getValues();
    const rowByKey = Object.create(null);
    for (let i = 1; i < allRows.length; i++) {
      const k = String(allRows[i][0] || '');
      if (k) rowByKey[k] = { rowIndex: i + 1, values: allRows[i] };
    }
    const saved = {};
    const now = Date.now();
    const safeNum = (v) => {
      const n = Number(v);
      return Number.isFinite(n) && n > 0 ? n : 0;
    };

    items.forEach(item => {
      if (!item || typeof item !== 'object') return;
      const quizId = String(item.quizId || '').trim().slice(0, 64);
      if (!quizId || isReservedKey_(quizId)) return;

      const rowKey = `${session.uid}__${quizId}`;
      const existing = Object.prototype.hasOwnProperty.call(rowByKey, rowKey) ? rowByKey[rowKey] : null;

      let wrongIds = normalizeIdArray_(item.wrongIds);
      let doneIds = normalizeIdArray_(item.doneIds);
      let totalQuestions = safeNum(item.totalQuestions);
      let attemptCount = safeNum(item.attemptCount);
      let lastScope = String(item.lastScope || '').slice(0, 64);
      let lastVisitedAt = safeNum(item.lastVisitedAt);
      const hasExplicitUpdatedAt = item.updatedAt !== undefined && item.updatedAt !== null && item.updatedAt !== '';
      const rawUpdatedAt = hasExplicitUpdatedAt ? Number(item.updatedAt) : now;
      const clientUpdatedAt = Number.isFinite(rawUpdatedAt) && rawUpdatedAt >= 0 ? rawUpdatedAt : now;
      const mergeGuest = Boolean(item.mergeGuest);
      const visitOnly = Boolean(item.visitOnly);

      if (existing) {
        const rawPrevWrong = safeParseJson_(existing.values[3], []);
        const rawPrevDone = safeParseJson_(existing.values[4], []);
        const prevWrong = Array.isArray(rawPrevWrong) ? rawPrevWrong : [];
        const prevDone = Array.isArray(rawPrevDone) ? rawPrevDone : [];
        const prevTotal = Number(existing.values[5]) || 0;
        const prevAttempts = Number(existing.values[6]) || 0;
        const prevScope = String(existing.values[7] || '');
        const prevVisited = Number(existing.values[8]) || 0;
        const prevUpdated = Number(existing.values[9]) || 0;

        if (visitOnly) {
          wrongIds = prevWrong;
          doneIds = prevDone;
          totalQuestions = Math.max(prevTotal, totalQuestions);
          attemptCount = prevAttempts;
          lastVisitedAt = Math.max(prevVisited, lastVisitedAt || now);
          if (!lastScope || (prevScope && extractCursorIdx_(lastScope) === 0 && extractCursorIdx_(prevScope) > 0)) {
            lastScope = prevScope;
          }
        } else if (mergeGuest) {
          wrongIds = unionIds_(prevWrong, wrongIds);
          doneIds = unionIds_(prevDone, doneIds);
          attemptCount = Math.max(prevAttempts, attemptCount);
          totalQuestions = Math.max(prevTotal, totalQuestions);
          lastVisitedAt = Math.max(prevVisited, lastVisitedAt);
          if (!lastScope || (prevScope && extractCursorIdx_(lastScope) === 0 && extractCursorIdx_(prevScope) > 0)) {
            lastScope = prevScope;
          }
        } else if (clientUpdatedAt < prevUpdated) {
          saved[quizId] = {
            wrongIds: prevWrong,
            doneIds: prevDone,
            totalQuestions: prevTotal,
            attemptCount: prevAttempts,
            lastScope: prevScope,
            lastVisitedAt: prevVisited,
            updatedAt: prevUpdated
          };
          return;
        } else {
          if (item.wrongIds === undefined || item.wrongIds === null) wrongIds = prevWrong;
          if (item.doneIds === undefined || item.doneIds === null) doneIds = prevDone;
          totalQuestions = totalQuestions || prevTotal;
          attemptCount = Math.max(prevAttempts, attemptCount);
          lastVisitedAt = Math.max(prevVisited, lastVisitedAt);
          if (!lastScope) lastScope = prevScope;
        }

        const wrongJson = JSON.stringify(wrongIds);
        const doneJson = JSON.stringify(doneIds);
        if (wrongJson.length > 45000 || doneJson.length > 45000) {
          throw new Error('單科作答紀錄超過試算表儲存上限');
        }
        const nextUpdated = Math.max(now, prevUpdated + 1);
        const rowData = [
          rowKey, session.uid, safeCellStr_(quizId),
          wrongJson, doneJson,
          totalQuestions, attemptCount, safeCellStr_(lastScope), lastVisitedAt, nextUpdated
        ];
        progSheet.getRange(existing.rowIndex, 1, 1, rowData.length).setValues([rowData]);
        rowByKey[rowKey] = { rowIndex: existing.rowIndex, values: rowData };
        saved[quizId] = {
          wrongIds, doneIds, totalQuestions, attemptCount, lastScope, lastVisitedAt, updatedAt: nextUpdated
        };
      } else {
        const wrongJson = JSON.stringify(wrongIds);
        const doneJson = JSON.stringify(doneIds);
        if (wrongJson.length > 45000 || doneJson.length > 45000) {
          throw new Error('單科作答紀錄超過試算表儲存上限');
        }
        const nextUpdated = now;
        const rowData = [
          rowKey, session.uid, safeCellStr_(quizId),
          wrongJson, doneJson,
          totalQuestions, attemptCount, safeCellStr_(lastScope), lastVisitedAt || (visitOnly ? now : 0), nextUpdated
        ];
        progSheet.appendRow(rowData);
        rowByKey[rowKey] = { rowIndex: allRows.length + 1, values: rowData };
        allRows.push(rowData);
        saved[quizId] = {
          wrongIds, doneIds, totalQuestions, attemptCount, lastScope, lastVisitedAt: lastVisitedAt || (visitOnly ? now : 0), updatedAt: nextUpdated
        };
      }
    });

    return { ok: true, saved };
  });
}

/**
 * 記錄有效作答事件（防重複刷同題/錯題本重作洗分）與有效停留時間（已過濾 >3 分鐘閒置）
 */
function handleSyncActivity_(body) {
  const session = verifyToken_(body.token);
  const events = Array.isArray(body.events) ? body.events.slice(0, 120) : [];
  const timeSlices = Array.isArray(body.timeSlices) ? body.timeSlices.slice(0, 60) : [];
  if (events.length === 0 && timeSlices.length === 0) return { ok: true };

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const statsSheet = getSheetSafe_(ss, SHEET_NAMES.STATS);
    const existing = findRowByColumn_(statsSheet, 1, session.uid);

    const scoredMap = existing ? safeParseJson_(existing.values[1], {}) : {};
    const timeBuckets = existing ? safeParseJson_(existing.values[2], []) : [];
    const dismissedNotices = existing ? safeParseJson_(existing.values[3], []) : [];
    let activeSeconds = existing ? (Number(existing.values[4]) || 0) : 0;
    let totalAnswered = existing ? (Number(existing.values[5]) || 0) : 0;
    let totalCorrect = existing ? (Number(existing.values[6]) || 0) : 0;
    let totalWrong = existing ? (Number(existing.values[7]) || 0) : 0;
    const now = Date.now();
    const minAllowedTs = now - 15 * 60 * 1000;
    const maxAllowedTs = now + 2 * 60 * 1000;
    const clampTs = (raw) => {
      const n = Number(raw);
      if (!Number.isFinite(n) || n <= 0) return now;
      return Math.max(minAllowedTs, Math.min(maxAllowedTs, n));
    };

    // 查詢進行中排行榜最新的 startAt，讓考前先練過的題目在新榜開跑後可重算一次（同榜仍防洗分）
    let latestActiveBoardStart = 0;
    try {
      const lbRows = getSheetSafe_(ss, SHEET_NAMES.LEADERBOARDS).getDataRange().getValues();
      for (let i = 1; i < lbRows.length; i++) {
        const active = String(lbRows[i][2]).toUpperCase() === 'TRUE';
        if (!active) continue;
        const st = Number(lbRows[i][3]) || 0;
        const en = Number(lbRows[i][4]) || 0;
        if (st <= now && (en <= 0 || now <= en) && st > latestActiveBoardStart) {
          latestActiveBoardStart = st;
        }
      }
    } catch (_) {}

    let validAnswerEvents = 0;
    events.forEach(ev => {
      if (!ev || !ev.quizId) return;
      const quizId = String(ev.quizId).trim().slice(0, 48);
      const qid = String(ev.qid || '').trim().slice(0, 32);
      const isOk = ev.isCorrect ? 1 : 0;
      const ts = clampTs(ev.ts);
      const scope = String(ev.scope || 'all').trim().toLowerCase();
      const mode = String(ev.mode || 'quiz').trim().toLowerCase();

      totalAnswered++;
      validAnswerEvents++;
      if (isOk) totalCorrect++;
      else totalWrong++;

      // 規則 3.1：錯題本重作再寫、同榜內重複刷同一題不予加分；若上次作答早於新榜開賽日則允許更新一次
      if (!qid || scope === 'wrong' || mode === 'wrong') return;
      if (quizId === '__proto__' || quizId === 'constructor' || quizId === 'prototype') return;
      if (qid === '__proto__' || qid === 'constructor' || qid === 'prototype') return;
      if (!Object.prototype.hasOwnProperty.call(scoredMap, quizId) || !scoredMap[quizId] || typeof scoredMap[quizId] !== 'object') {
        scoredMap[quizId] = {};
      }
      if (!Object.prototype.hasOwnProperty.call(scoredMap[quizId], qid)) {
        scoredMap[quizId][qid] = [ts, isOk];
      } else if (latestActiveBoardStart > 0) {
        const prevEntry = scoredMap[quizId][qid];
        const prevTs = Array.isArray(prevEntry) ? (Number(prevEntry[0]) || 0) : 0;
        if (prevTs < latestActiveBoardStart && ts >= latestActiveBoardStart) {
          scoredMap[quizId][qid] = [ts, isOk];
        }
      }
    });

    let addedSecThisReq = 0;
    const MAX_SEC_PER_REQ = 600;
    timeSlices.forEach(sl => {
      if (!sl || addedSecThisReq >= MAX_SEC_PER_REQ) return;
      const secNum = Number(sl.sec);
      if (!Number.isFinite(secNum)) return;
      const rawSec = Math.max(0, Math.min(300, Math.round(secNum)));
      const sec = Math.min(rawSec, MAX_SEC_PER_REQ - addedSecThisReq);
      if (sec <= 0) return;
      const quizId = String(sl.quizId || 'portal').trim().slice(0, 48);
      if (!quizId || isReservedKey_(quizId)) return;
      const ts = clampTs(sl.ts);
      // 5 分鐘為一桶，兼具精準時段切分與控制試算表儲存長度
      const bucketTs = Math.floor(ts / 300000) * 300000;

      let hit = null;
      let bucketSum = 0;
      for (let i = timeBuckets.length - 1; i >= 0; i--) {
        if (timeBuckets[i].t === bucketTs) {
          bucketSum += Math.max(0, Number(timeBuckets[i].s) || 0);
          if (!hit && timeBuckets[i].q === quizId) hit = timeBuckets[i];
        }
      }
      const allow = Math.min(sec, Math.max(0, 300 - bucketSum));
      if (allow <= 0) return;
      if (hit) {
        const prevS = Number(hit.s) || 0;
        const nextS = Math.min(300, prevS + allow);
        const delta = Math.max(0, nextS - prevS);
        hit.s = nextS;
        activeSeconds += delta;
        addedSecThisReq += delta;
      } else {
        timeBuckets.push({ t: bucketTs, q: quizId, s: allow });
        activeSeconds += allow;
        addedSecThisReq += allow;
      }
    });

    // 控制單格在 Google Sheets 50,000 字元上限內（總 activeSeconds 永遠保留）
    timeBuckets.sort((a, b) => (Number(a.t) || 0) - (Number(b.t) || 0));
    if (timeBuckets.length > 800) {
      timeBuckets.splice(0, timeBuckets.length - 800);
    }
    let timeBucketsJson = JSON.stringify(timeBuckets);
    while (timeBucketsJson.length > 45000 && timeBuckets.length > 10) {
      timeBuckets.splice(0, Math.max(10, Math.floor(timeBuckets.length * 0.15)));
      timeBucketsJson = JSON.stringify(timeBuckets);
    }
    if (Array.isArray(dismissedNotices) && dismissedNotices.length > 150) {
      dismissedNotices = dismissedNotices.slice(-150);
    }
    let scoredMapJson = JSON.stringify(scoredMap);
    if (scoredMapJson.length > 45000) {
      // 優先淘汰最舊的答題時間紀錄，避免超限導致整筆寫入失敗
      const flat = [];
      Object.keys(scoredMap).forEach(qz => {
        const m = scoredMap[qz];
        if (!m || typeof m !== 'object') return;
        Object.keys(m).forEach(q => {
          const t = Array.isArray(m[q]) ? (Number(m[q][0]) || 0) : 0;
          flat.push([t, qz, q]);
        });
      });
      flat.sort((a, b) => a[0] - b[0]);
      let idx = 0;
      while (scoredMapJson.length > 44000 && idx < flat.length) {
        const batch = Math.min(40, flat.length - idx);
        for (let b = 0; b < batch; b++) {
          const item = flat[idx++];
          if (scoredMap[item[1]]) delete scoredMap[item[1]][item[2]];
        }
        scoredMapJson = JSON.stringify(scoredMap);
      }
    }

    const rowData = [
      session.uid,
      scoredMapJson,
      timeBucketsJson,
      JSON.stringify(dismissedNotices),
      activeSeconds,
      totalAnswered,
      totalCorrect,
      totalWrong,
      now
    ];
    if (existing) {
      statsSheet.getRange(existing.rowIndex, 1, 1, rowData.length).setValues([rowData]);
    } else {
      statsSheet.appendRow(rowData);
    }

    let worldBossDelta = null;
    if (validAnswerEvents > 0 && !isSyntheticOwnerSession_(session)) {
      const hitSource = String(body.source || '').trim().toLowerCase() === 'app' ? 'app' : 'web';
      try {
        worldBossDelta = applyWorldBossAutoHitsLocked_(ss, session.uid, hitSource, validAnswerEvents, now);
      } catch (_) {}
    }

    return {
      ok: true,
      stats: summarizeUserStats_(rowData),
      worldBossDelta
    };
  });
}

function handleSyncBookmarks_(body) {
  const session = verifyToken_(body.token);
  if (!Array.isArray(body.bookmarks)) {
    throw new Error('書籤資料格式錯誤');
  }
  const bookmarks = Array.from(new Set(
    body.bookmarks.map(x => String(x === null || x === undefined ? '' : x).trim().slice(0, 64)).filter(Boolean)
  )).slice(0, 200);
  const bmJson = JSON.stringify(bookmarks);
  if (bmJson.length > 45000) {
    throw new Error('書籤資料過長，請精簡後再試');
  }

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const userRow = findRowByColumn_(userSheet, 1, session.uid);
    if (!userRow) throw new Error('帳號不存在');
    userSheet.getRange(userRow.rowIndex, 9).setValue(bmJson);
    return { ok: true, bookmarks };
  });
}

function handleLogPractice_(body) {
  const session = verifyToken_(body.token);
  const quizId = String(body.quizId || '').trim().slice(0, 64);
  if (!quizId) throw new Error('缺少 quizId');

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const logSheet = getSheetSafe_(ss, SHEET_NAMES.LOGS);
    const correctNum = Number(body.correct);
    const wrongNum = Number(body.wrong);
    logSheet.appendRow([
      "'" + Utilities.formatDate(new Date(), 'Asia/Taipei', 'yyyy-MM-dd HH:mm:ss'),
      session.uid,
      safeCellStr_(quizId),
      safeCellStr_(String(body.mode || 'practice').slice(0, 24)),
      safeCellStr_(String(body.scope || 'all').slice(0, 48)),
      Number.isFinite(correctNum) && correctNum > 0 ? Math.floor(correctNum) : 0,
      Number.isFinite(wrongNum) && wrongNum > 0 ? Math.floor(wrongNum) : 0
    ]);
    return { ok: true };
  });
}

// ================= 4. 網站計數器、公開排行榜與站內彈窗 =================

function incrementPageCounter_(ss, rawPageId) {
  const candidate = String(rawPageId || 'create-by-hyj').trim().slice(0, 48) || 'create-by-hyj';
  const pageId = (candidate === '_total' || !/^[a-zA-Z0-9._-]{1,48}$/.test(candidate)) ? 'create-by-hyj' : candidate;
  return withLock_(() => {
    const sheet = getSheetSafe_(ss, SHEET_NAMES.COUNTERS);
    const now = Date.now();
    const data = sheet.getDataRange().getValues();
    let totalRowIdx = -1;
    let totalCount = 0;
    let pageRowIdx = -1;
    let pageCount = 0;

    for (let i = 1; i < data.length; i++) {
      const pid = String(data[i][0] || '');
      if (pid === '_total') {
        if (totalRowIdx === -1) {
          totalRowIdx = i + 1;
          totalCount = Number(data[i][1]) || 0;
        }
      } else if (pid === pageId) {
        pageRowIdx = i + 1;
        pageCount = Number(data[i][1]) || 0;
      }
    }

    totalCount++;
    pageCount++;
    if (totalRowIdx > 0) sheet.getRange(totalRowIdx, 2, 1, 2).setValues([[totalCount, now]]);
    else sheet.appendRow(['_total', totalCount, now]);

    if (pageRowIdx > 0) {
      sheet.getRange(pageRowIdx, 2, 1, 2).setValues([[pageCount, now]]);
    } else if (data.length < 201) {
      sheet.appendRow([safeCellStr_(pageId), pageCount, now]);
    }

    return { totalViews: totalCount, pageViews: pageCount };
  });
}

function handleHitCounter_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const res = incrementPageCounter_(ss, body.pageId);
  return { ok: true, totalViews: res.totalViews, pageViews: res.pageViews };
}

function handleGetPlatformState_(body) {
  let session = null;
  let tokenExpired = false;
  if (body.token) {
    try {
      session = verifyToken_(body.token);
    } catch (e) {
      tokenExpired = true;
    }
  }

  const ss = SpreadsheetApp.getActiveSpreadsheet();
  let totalViews = 0;
  let pageViews = 0;
  if (body.hitPageId) {
    const cRes = incrementPageCounter_(ss, body.hitPageId);
    totalViews = cRes.totalViews;
    pageViews = cRes.pageViews;
  } else {
    const counterSheet = getSheetSafe_(ss, SHEET_NAMES.COUNTERS);
    const totalRow = findRowByColumn_(counterSheet, 1, '_total');
    totalViews = totalRow ? (Number(totalRow.values[1]) || 0) : 0;
  }

  let currentUserObj = null;
  let progress = null;
  let bookmarks = null;
  let dismissedSet = new Set();
  let canAccessOwnerSpace = false;
  let canManageOwnerSpace = false;
  const isSynOwner = isSyntheticOwnerSession_(session);
  if (session && session.uid && !isSynOwner) {
    const userRow = findRowByColumn_(getSheetSafe_(ss, SHEET_NAMES.USERS), 1, session.uid);
    if (userRow) {
      currentUserObj = rowToUserObj_(userRow.values);
      const statsRow = getUserStatsEntry_(ss, session.uid);
      currentUserObj.stats = summarizeUserStats_(statsRow);
      const disArr = safeParseJson_(statsRow[3], []);
      disArr.forEach(id => dismissedSet.add(String(id)));
      if (body.includeProgress) {
        bookmarks = safeParseJson_(userRow.values[8], []);
        progress = loadUserProgressMap_(getSheetSafe_(ss, SHEET_NAMES.PROGRESS), session.uid);
      }
      if (currentUserObj.isPrimaryOwner) {
        canManageOwnerSpace = true;
        canAccessOwnerSpace = true;
      } else {
        try {
          const spCfg = readOwnerSpaceConfigLight_(ss);
          canManageOwnerSpace = spCfg.spaceOwnerUserIds.indexOf(currentUserObj.userId) !== -1;
          canAccessOwnerSpace = canManageOwnerSpace || spCfg.allowedUserIds.indexOf(currentUserObj.userId) !== -1;
        } catch (e) {}
      }
    }
  } else if (isSynOwner) {
    canAccessOwnerSpace = true;
    canManageOwnerSpace = true;
  }

  const notices = tokenExpired
    ? []
    : computePendingNotices_(ss, session && !isSynOwner ? session.uid : '', dismissedSet);
  const leaderboards = computePublicLeaderboards_(ss, session && !isSynOwner ? session.uid : '');

  const out = {
    ok: true,
    tokenExpired,
    totalViews,
    pageViews,
    user: currentUserObj,
    notices,
    leaderboards,
    canAccessOwnerSpace,
    canManageOwnerSpace
  };
  if (progress !== null) out.progress = progress;
  if (bookmarks !== null) out.bookmarks = bookmarks;
  return out;
}

function computePendingNotices_(ss, uid, dismissedSet) {
  const sheet = getSheetSafe_(ss, SHEET_NAMES.NOTICES);
  const rows = sheet.getDataRange().getValues();
  const out = [];
  for (let i = 1; i < rows.length; i++) {
    const r = rows[i];
    const active = String(r[5]).toUpperCase() === 'TRUE';
    if (!active) continue;
    const noticeId = String(r[0]);
    if (uid && dismissedSet.has(noticeId)) continue;

    const targetType = String(r[1] || 'all');
    const targetIds = safeParseJson_(r[2], []);
    let matched = false;
    if (targetType === 'all') matched = true;
    else if (targetType === 'guest' && !uid) matched = true;
    else if (targetType === 'registered' && Boolean(uid)) matched = true;
    else if (targetType === 'specific' && uid && targetIds.indexOf(uid) !== -1) matched = true;

    if (matched) {
      out.push({
        noticeId,
        targetType,
        title: String(r[3] || '系統通知'),
        message: String(r[4] || ''),
        createdAt: Number(r[6]) || 0
      });
    }
  }
  return out;
}

function handleDismissNotice_(body) {
  const noticeId = String(body.noticeId || '').trim();
  if (!noticeId) throw new Error('缺少 noticeId');
  const session = verifyToken_(body.token);

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const noticeSheet = getSheetSafe_(ss, SHEET_NAMES.NOTICES);
    const nRow = findRowByColumn_(noticeSheet, 1, noticeId);
    if (!nRow) return { ok: true };

    const statsSheet = getSheetSafe_(ss, SHEET_NAMES.STATS);
    const existing = findRowByColumn_(statsSheet, 1, session.uid);
    const rawDismissed = existing ? safeParseJson_(existing.values[3], []) : [];
    let dismissed = Array.isArray(rawDismissed) ? rawDismissed : [];
    if (dismissed.indexOf(noticeId) === -1) dismissed.push(noticeId);
    if (dismissed.length > 150) dismissed = dismissed.slice(-150);
    const dismissedJson = JSON.stringify(dismissed);
    const now = Date.now();
    if (existing) {
      statsSheet.getRange(existing.rowIndex, 4).setValue(dismissedJson);
    } else {
      statsSheet.appendRow([session.uid, '{}', '[]', dismissedJson, 0, 0, 0, 0, now]);
    }

    if (nRow) {
      const rawReaders = safeParseJson_(nRow.values[8], []);
      let readers = Array.isArray(rawReaders) ? rawReaders : [];
      if (readers.indexOf(session.uid) === -1) {
        readers.push(session.uid);
        let readersJson = JSON.stringify(readers);
        while (readersJson.length > 45000 && readers.length > 10) {
          readers = readers.slice(Math.max(10, Math.floor(readers.length * 0.15)));
          readersJson = JSON.stringify(readers);
        }
        noticeSheet.getRange(nRow.rowIndex, 9).setValue(readersJson);
      }
    }
    return { ok: true };
  });
}

// ================= 5. 排行榜計算引擎（Top 3 + 距離前一名差幾分 + 支援 +, × 與防洗分） =================

function computePublicLeaderboards_(ss, currentUid, includeAllRowsForAdmin) {
  const lbSheet = getSheetSafe_(ss, SHEET_NAMES.LEADERBOARDS);
  const lbRows = lbSheet.getDataRange().getValues();
  if (lbRows.length <= 1) return [];

  const usersData = getSheetSafe_(ss, SHEET_NAMES.USERS).getDataRange().getValues();
  const statsData = getSheetSafe_(ss, SHEET_NAMES.STATS).getDataRange().getValues();
  const statsByUid = {};
  for (let i = 1; i < statsData.length; i++) {
    statsByUid[String(statsData[i][0])] = statsData[i];
  }

  const userProfiles = [];
  for (let i = 1; i < usersData.length; i++) {
    const u = rowToUserObj_(usersData[i]);
    if (!u.userId) continue;
    const st = statsByUid[u.userId];
    userProfiles.push({
      userId: u.userId,
      nickname: u.nickname || '同學',
      role: u.role,
      scoredMap: st ? safeParseJson_(st[1], {}) : {},
      timeBuckets: st ? safeParseJson_(st[2], []) : []
    });
  }

  const now = Date.now();
  const results = [];

  for (let i = 1; i < lbRows.length; i++) {
    const row = lbRows[i];
    const cfg = rowToLeaderboardObj_(row);
    if (!cfg.id) continue;
    if (!includeAllRowsForAdmin && !cfg.enabled) continue;

    // 開始前暫不開放或標記狀態；已結束仍可查看最終名次
    const statusText = cfg.startAt && now < cfg.startAt
      ? '尚未開始'
      : (cfg.endAt && now > cfg.endAt ? '已結算' : '進行中');

    const ranked = scoreLeaderboardEntries_(cfg, userProfiles);
    const top3 = ranked.slice(0, 3).map((item, idx) => ({
      rank: idx + 1,
      nickname: item.nickname,
      score: item.score,
      right: item.right,
      wrong: item.wrong,
      answered: item.answered,
      accuracy: item.accuracy,
      minutes: item.minutes
    }));

    let myRank = null;
    if (currentUid) {
      const idx = ranked.findIndex(x => x.userId === currentUid);
      if (idx !== -1) {
        const me = ranked[idx];
        const prev = idx > 0 ? ranked[idx - 1] : null;
        myRank = {
          rank: idx + 1,
          totalParticipants: ranked.length,
          score: me.score,
          prevScore: prev ? prev.score : me.score,
          diffToPrev: prev ? Math.max(0, round2_(prev.score - me.score)) : 0,
          right: me.right,
          wrong: me.wrong,
          answered: me.answered,
          accuracy: me.accuracy,
          minutes: me.minutes
        };
      }
    }

    const entryOut = {
      id: cfg.id,
      name: cfg.name,
      enabled: cfg.enabled,
      statusText,
      startAt: cfg.startAt,
      endAt: cfg.endAt,
      scopes: cfg.scopes,
      metricMode: cfg.metricMode,
      formula: cfg.formula,
      minAnswered: cfg.minAnswered,
      includeAdmins: cfg.includeAdmins,
      unitLabel: getMetricUnitLabel_(cfg),
      totalParticipants: ranked.length,
      top3,
      myRank
    };
    if (includeAllRowsForAdmin) {
      entryOut.fullRanking = ranked.map((x, idx) => Object.assign({ rank: idx + 1 }, x));
    }
    results.push(entryOut);
  }
  return results;
}

function scoreLeaderboardEntries_(cfg, userProfiles) {
  const startAt = Number(cfg.startAt) || 0;
  const endAt = Number(cfg.endAt) || 0;
  const scopeSet = cfg.scopes && cfg.scopes.length > 0 && cfg.scopes.indexOf('all') === -1
    ? new Set(cfg.scopes)
    : null;
  const minAnswered = Math.max(0, Number(cfg.minAnswered) || 0);
  const entries = [];

  userProfiles.forEach(u => {
    if (!cfg.includeAdmins && (u.role === 'admin' || u.role === 'owner')) return;

    let right = 0;
    let wrong = 0;
    let lastTs = 0;

    Object.keys(u.scoredMap || {}).forEach(quizId => {
      if (scopeSet && !scopeSet.has(quizId)) return;
      const qMap = u.scoredMap[quizId] || {};
      Object.keys(qMap).forEach(qid => {
        const pair = qMap[qid];
        const ts = Number(pair[0]) || 0;
        const ok = Number(pair[1]) ? 1 : 0;
        if (startAt && ts < startAt) return;
        if (endAt && ts > endAt) return;
        if (ok) right++;
        else wrong++;
        if (ts > lastTs) lastTs = ts;
      });
    });

    let activeSec = 0;
    (u.timeBuckets || []).forEach(b => {
      if (scopeSet && !scopeSet.has(b.q)) return;
      const t = Number(b.t) || 0;
      if (startAt && t + 300000 < startAt) return;
      if (endAt && t > endAt) return;
      activeSec += Number(b.s) || 0;
      if (t > lastTs) lastTs = t;
    });

    const answered = right + wrong;
    const minutes = round2_(activeSec / 60);
    const accuracy = answered > 0 ? round2_((right / answered) * 100) : 0;

    if (answered === 0 && minutes === 0) return;
    if ((cfg.metricMode === 'right' || cfg.metricMode === 'answered' || cfg.metricMode === 'accuracy' || cfg.metricMode === 'weighted') && answered === 0) return;
    if (minAnswered > 0 && answered < minAnswered) return;

    let score = 0;
    if (cfg.metricMode === 'time') score = minutes;
    else if (cfg.metricMode === 'answered') score = answered;
    else if (cfg.metricMode === 'accuracy') score = accuracy;
    else if (cfg.metricMode === 'right') score = right;
    else {
      score = evalLeaderboardFormula_(cfg.formula, { right, wrong, answered, accuracy, minutes });
    }
    score = round2_(score);

    entries.push({
      userId: u.userId,
      nickname: u.nickname,
      score,
      right,
      wrong,
      answered,
      accuracy,
      minutes,
      lastTs
    });
  });

  entries.sort((a, b) => {
    if (b.score !== a.score) return b.score - a.score;
    if (b.answered !== a.answered) return b.answered - a.answered;
    return a.lastTs - b.lastTs;
  });
  return entries;
}

function getMetricUnitLabel_(cfg) {
  if (cfg.metricMode === 'time') return '分鐘';
  if (cfg.metricMode === 'answered') return '題';
  if (cfg.metricMode === 'accuracy') return '%';
  if (cfg.metricMode === 'right') return '題';
  return '分';
}

/**
 * 安全加權運算式解析器（支援 +, -, *, ×, /, (), 變數 right, wrong, answered, accuracy, minutes）
 * 嚴格不使用 eval()
 */
function evalLeaderboardFormula_(formulaCfg, vars) {
  const f = formulaCfg || {};
  const exprStr = typeof f === 'object' && f.expression ? String(f.expression).trim() : '';
  if (exprStr) {
    return parseAndEvalExpr_(exprStr, vars);
  }
  const rw = Number(f.rightWeight !== undefined ? f.rightWeight : 1) || 0;
  const ww = Number(f.wrongWeight !== undefined ? f.wrongWeight : 0) || 0;
  const mw = Number(f.minuteWeight !== undefined ? f.minuteWeight : 0) || 0;
  const aw = Number(f.accuracyMult !== undefined ? f.accuracyMult : 0) || 0;
  let base = vars.right * rw + vars.wrong * ww + vars.minutes * mw;
  if (aw > 0) base = base * ((vars.accuracy / 100) * aw);
  return Number.isFinite(base) ? base : 0;
}

function parseAndEvalExpr_(raw, vars) {
  const cleaned = String(raw || '').replace(/×/g, '*').replace(/÷/g, '/').trim();
  if (!cleaned || cleaned.length > 160) return 0;
  if (/[^a-zA-Z0-9_.\s()+\-*/]/.test(cleaned)) return 0;
  const tokens = cleaned.match(/[a-zA-Z_]+|(?:\d+(?:\.\d*)?|\.\d+)|[()+\-*/]/g);
  if (!tokens || tokens.join('') !== cleaned.replace(/\s+/g, '')) return 0;
  let pos = 0;

  function peek() { return tokens[pos]; }
  function consume() { return tokens[pos++]; }

  function parsePrimary() {
    const tk = peek();
    if (tk === '(') {
      consume();
      const v = parseAddSub();
      if (peek() !== ')') return NaN;
      consume();
      return v;
    }
    if (tk === '-') {
      consume();
      return -parsePrimary();
    }
    if (tk === '+') {
      consume();
      return parsePrimary();
    }
    if (!tk) return NaN;
    if (/^(?:\d+(?:\.\d*)?|\.\d+)$/.test(tk)) {
      consume();
      return Number(tk) || 0;
    }
    if (/^[a-zA-Z_]+$/.test(tk)) {
      consume();
      const key = String(tk).toLowerCase();
      if (Object.prototype.hasOwnProperty.call(vars, key)) return Number(vars[key]) || 0;
      return NaN;
    }
    return NaN;
  }

  function parseMulDiv() {
    let val = parsePrimary();
    while (peek() === '*' || peek() === '/') {
      const op = consume();
      const rhs = parsePrimary();
      if (op === '*') val = val * rhs;
      else val = rhs === 0 ? 0 : val / rhs;
    }
    return val;
  }

  function parseAddSub() {
    let val = parseMulDiv();
    while (peek() === '+' || peek() === '-') {
      const op = consume();
      const rhs = parseMulDiv();
      val = op === '+' ? val + rhs : val - rhs;
    }
    return val;
  }

  const res = parseAddSub();
  return pos === tokens.length && Number.isFinite(res) ? res : 0;
}

// ================= 6. 管理員認證（老闆 Token 驗證 & 協管員分權） =================

function handleOwnerExchangeToken_(body) {
  const ghToken = String(body.githubToken || '').trim();
  if (!ghToken) throw new Error('缺少 GitHub Token');

  const verifyRes = UrlFetchApp.fetch(`https://api.github.com/repos/${GITHUB_OWNER_REPO}`, {
    method: 'get',
    headers: { 'Authorization': `Bearer ${ghToken}`, 'User-Agent': 'HYJ-Admin-Sync' },
    muteHttpExceptions: true
  });
  if (verifyRes.getResponseCode() !== 200) {
    throw new Error('GitHub Token 驗證失敗');
  }
  const repoInfo = JSON.parse(verifyRes.getContentText());
  if (!repoInfo || !repoInfo.permissions || !repoInfo.permissions.admin) {
    throw new Error('此 Token 不具備倉庫管理員（admin）權限');
  }

  const pepper = getOrCreateSecret_('SERVER_PEPPER');
  const tokenHash = hmacHex_(ghToken, pepper);
  PropertiesService.getScriptProperties().setProperty('OWNER_TOKEN_HASH', tokenHash);
  MEMO_PROPS_.OWNER_TOKEN_HASH = tokenHash;

  const ownerPayload = {
    userId: '_owner_',
    email: 'owner@hyj-admin',
    nickname: '總管理員',
    role: 'owner',
    oth: tokenHash.slice(0, 16)
  };
  const ownerJwt = issueToken_(ownerPayload);
  return {
    ok: true,
    ownerJwt,
    githubBridgeEnabled: Boolean(getPropCached_('COADMIN_GITHUB_TOKEN'))
  };
}

function handleAdminSetGithubBridge_(body) {
  verifyAdminPermission_(body.token, null, true); // strictly owner
  const enable = Boolean(body.enable);
  const props = PropertiesService.getScriptProperties();
  if (enable) {
    const ghToken = String(body.githubToken || '').trim();
    if (!ghToken) throw new Error('請提供有效 Token');
    props.setProperty('COADMIN_GITHUB_TOKEN', ghToken);
    MEMO_PROPS_.COADMIN_GITHUB_TOKEN = ghToken;
  } else {
    props.deleteProperty('COADMIN_GITHUB_TOKEN');
    MEMO_PROPS_.COADMIN_GITHUB_TOKEN = '';
  }
  return { ok: true, githubBridgeEnabled: enable };
}

function verifyAdminPermission_(token, requiredPerm, requireOwnerOnly) {
  const sess = verifyToken_(token);
  if (isSyntheticOwnerSession_(sess)) {
    return { isOwner: true, uid: '_owner_', nickname: '總管理員', permissions: allPermissionsObj_() };
  }
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const userRow = findRowByColumn_(getSheetSafe_(ss, SHEET_NAMES.USERS), 1, sess.uid);
  if (!userRow) throw new Error('帳號不存在');
  const u = rowToUserObj_(userRow.values);
  if (u.isPrimaryOwner) {
    return { isOwner: true, uid: u.userId, nickname: u.nickname, email: u.email, permissions: allPermissionsObj_() };
  }
  if (requireOwnerOnly) {
    throw new Error('此操作僅限總管理員執行');
  }
  if (u.role !== 'admin') throw new Error('目前帳號未具備管理員權限');
  if (requiredPerm && !u.permissions[requiredPerm]) {
    throw new Error('你的管理員權限未包含「' + requiredPerm + '」');
  }
  return { isOwner: false, uid: u.userId, nickname: u.nickname, permissions: u.permissions };
}

function verifyStrictPrimaryOwnerEmailBound_(token) {
  const sess = verifyToken_(token);
  if (isSyntheticOwnerSession_(sess)) {
    throw new Error('此操作僅限已驗證 Email 綁定的主總管帳號登入執行');
  }
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const userRow = findRowByColumn_(getSheetSafe_(ss, SHEET_NAMES.USERS), 1, sess.uid);
  if (!userRow) throw new Error('帳號不存在');
  if (!isPrimaryOwnerUserRow_(userRow.values)) {
    throw new Error('此操作僅限主總管（已驗證 Email 綁定）執行');
  }
  const u = rowToUserObj_(userRow.values);
  if (!u.isPrimaryOwner || !isRowEmailVerified_(userRow.values)) {
    throw new Error('此操作僅限主總管（已驗證 Email 綁定）執行');
  }
  return { isOwner: true, uid: u.userId, nickname: u.nickname, email: u.email };
}

// ================= 7. 管理員 API：用戶調閱 / 權限升級 / 暱稱重製 / 彈窗 / 排行榜 / 公告代理 =================

function handleAdminListUsers_(body) {
  verifyAdminPermission_(body.token, 'viewUsers', false);
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const usersData = getSheetSafe_(ss, SHEET_NAMES.USERS).getDataRange().getValues();
  const progData = getSheetSafe_(ss, SHEET_NAMES.PROGRESS).getDataRange().getValues();
  const statsData = getSheetSafe_(ss, SHEET_NAMES.STATS).getDataRange().getValues();
  const logsData = getSheetSafe_(ss, SHEET_NAMES.LOGS).getDataRange().getValues();

  const progByUid = {};
  for (let i = 1; i < progData.length; i++) {
    const r = progData[i];
    const uid = String(r[1] || '');
    if (!uid) continue;
    if (!progByUid[uid]) progByUid[uid] = {};
    progByUid[uid][String(r[2])] = {
      wrongCount: safeParseJson_(r[3], []).length,
      doneCount: safeParseJson_(r[4], []).length,
      totalQuestions: Number(r[5]) || 0,
      lastScope: String(r[7] || ''),
      lastVisitedAt: Number(r[8]) || 0
    };
  }

  const statsByUid = {};
  for (let i = 1; i < statsData.length; i++) {
    statsByUid[String(statsData[i][0])] = summarizeUserStats_(statsData[i]);
  }

  const logsByUid = {};
  for (let i = logsData.length - 1; i >= 1; i--) {
    const r = logsData[i];
    const uid = String(r[1] || '');
    if (!uid) continue;
    if (!logsByUid[uid]) logsByUid[uid] = [];
    if (logsByUid[uid].length < 15) {
      logsByUid[uid].push({
        time: String(r[0] || ''),
        quizId: String(r[2] || ''),
        mode: String(r[3] || ''),
        scope: String(r[4] || ''),
        correct: Number(r[5]) || 0,
        wrong: Number(r[6]) || 0
      });
    }
  }

  const users = [];
  for (let i = 1; i < usersData.length; i++) {
    const u = rowToUserObj_(usersData[i]);
    users.push({
      userId: u.userId,
      email: u.email,
      nickname: u.nickname,
      authProvider: u.authProvider,
      verified: String(usersData[i][7]).toUpperCase() === 'TRUE',
      siteEmailVerified: u.siteEmailVerified,
      role: u.role,
      isPrimaryOwner: Boolean(u.isPrimaryOwner),
      permissions: u.permissions,
      createdAt: Number(usersData[i][9]) || 0,
      lastLoginAt: Number(usersData[i][10]) || 0,
      stats: statsByUid[u.userId] || { activeSeconds: 0, totalAnswered: 0, totalCorrect: 0, totalWrong: 0, uniqueSolved: 0 },
      quizzes: progByUid[u.userId] || {},
      recentLogs: logsByUid[u.userId] || []
    });
  }
  return { ok: true, users };
}

function handleAdminUpdateUser_(body) {
  const actor = verifyAdminPermission_(body.token, null, false);
  const targetUid = String(body.targetUserId || '').trim();
  if (!targetUid) throw new Error('缺少 targetUserId');

  const wantsRoleOrPerms = body.role !== undefined || body.permissions !== undefined;
  const wantsNickname = body.nickname !== undefined || Boolean(body.resetNickname);
  const wantsSendNotice = Boolean(body.sendNotice);
  if (wantsRoleOrPerms && !actor.isOwner) {
    throw new Error('只有總管理員可以升級帳號或修改管理權限');
  }
  if (wantsNickname && !actor.isOwner && !actor.permissions.editUsers) {
    throw new Error('未具備編輯與重製用戶暱稱的權限');
  }
  if (wantsSendNotice && !actor.isOwner && !actor.permissions.manageNotices && !actor.permissions.editUsers) {
    throw new Error('未具備發送通知或編輯用戶的權限');
  }
  if (!wantsRoleOrPerms && !wantsNickname && !wantsSendNotice
      && !actor.isOwner && !actor.permissions.viewUsers && !actor.permissions.editUsers) {
    throw new Error('未具備檢視或管理用戶資料的權限');
  }

  let pushMeta = null;
  const res = withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const userRow = findRowByColumn_(userSheet, 1, targetUid);
    if (!userRow) throw new Error('找不到該使用者帳號');

    let finalNickname = String(userRow.values[2] || '');
    if (body.resetNickname) {
      finalNickname = '暱稱已重製';
      userSheet.getRange(userRow.rowIndex, 3).setValue(finalNickname);
    } else if (body.nickname !== undefined) {
      finalNickname = sanitizeNickname_(body.nickname, userRow.values[1]);
      userSheet.getRange(userRow.rowIndex, 3).setValue(safeCellStr_(finalNickname));
    }

    const targetIsPrimary = isPrimaryOwnerUserRow_(userRow.values);
    if (targetIsPrimary && (body.role !== undefined || body.permissions !== undefined)) {
      throw new Error('無法變更或降權主總管帳號的角色與權限');
    }
    const prevRole = String(userRow.values[12] || 'user');
    const prevPermsJson = String(userRow.values[13] || '');
    let shouldRevoke = false;
    let nextRoleVal = null;
    if (body.role !== undefined) {
      nextRoleVal = body.role === 'admin' ? 'admin' : 'user';
      userSheet.getRange(userRow.rowIndex, 13).setValue(nextRoleVal);
      if (nextRoleVal === 'user') {
        userSheet.getRange(userRow.rowIndex, 14).setValue(JSON.stringify(DEFAULT_PERMISSIONS));
      }
      if (nextRoleVal === 'user' && prevRole !== 'user') shouldRevoke = true;
      else if (nextRoleVal !== prevRole) shouldRevoke = true;
    }
    if (body.permissions !== undefined && body.permissions !== null && typeof body.permissions === 'object' && !Array.isArray(body.permissions)) {
      const cleanPerms = nextRoleVal === 'user' ? Object.assign({}, DEFAULT_PERMISSIONS) : normalizePermissions_(body.permissions);
      const nextPermsJson = JSON.stringify(cleanPerms);
      userSheet.getRange(userRow.rowIndex, 14).setValue(nextPermsJson);
      if (nextPermsJson !== prevPermsJson) shouldRevoke = true;
    }
    if (shouldRevoke) {
      bumpUserTokenVersion_(userSheet, userRow);
    }

    if (wantsSendNotice) {
      const noticeTitle = String(body.noticeTitle || '帳號異動通知').trim().slice(0, 80);
      const defaultMsg = body.resetNickname
        ? '你的帳號暱稱已被管理員重設為「暱稱已重製」，可前往個人主頁重新設定合適暱稱。'
        : `管理員已更新你的帳號資訊（目前暱稱：${finalNickname}）。`;
      const noticeMsg = String(body.noticeMessage || defaultMsg).trim().slice(0, 600);
      const row = insertNoticeRow_(ss, 'specific', [targetUid], noticeTitle, noticeMsg, actor.nickname);
      if (!/^\[WEB\]\s*/i.test(noticeTitle)) {
        pushMeta = { targetType: 'specific', noticeId: String(row[0]), ts: Number(row[6]) || Date.now() };
      }
    }

    const refreshed = findRowByColumn_(userSheet, 1, targetUid);
    return { ok: true, user: rowToUserObj_(refreshed.values) };
  });

  // 釋放 ScriptLock 後再呼叫外部推播，避免慢回應拖垮全站併發
  if (pushMeta) fireAppPushWakeup_(pushMeta.targetType, pushMeta.noticeId, pushMeta.ts);
  return res;
}

function handleAdminCreateNotice_(body) {
  const actor = verifyAdminPermission_(body.token, 'manageNotices', false);
  if (!['specific', 'guest', 'registered', 'all'].includes(body.targetType)) {
    throw new Error('無效的通知對象類型');
  }
  const targetType = body.targetType;
  const targetUserIds = Array.isArray(body.targetUserIds) ? Array.from(new Set(body.targetUserIds.map(String).filter(Boolean))).slice(0, 500) : [];
  if (JSON.stringify(targetUserIds).length > 45000) throw new Error('指定名單過長');
  if (targetType === 'specific' && targetUserIds.length === 0) {
    throw new Error('選擇「指定用戶」時至少須勾選一位使用者');
  }
  const platform = ['app', 'web', 'both'].includes(String(body.platform || '').toLowerCase())
    ? String(body.platform).toLowerCase()
    : 'both';
  let rawTitle = String(body.title || '系統公告通知').trim();
  if (platform === 'app' && !/^\[APP\]\s*/i.test(rawTitle)) {
    rawTitle = '[APP] ' + rawTitle.replace(/^\[WEB\]\s*/i, '').trim();
  } else if (platform === 'web' && !/^\[WEB\]\s*/i.test(rawTitle)) {
    rawTitle = '[WEB] ' + rawTitle.replace(/^\[APP\]\s*/i, '').trim();
  }
  const title = rawTitle.slice(0, 80);
  const message = String(body.message || '').trim().slice(0, 1000);
  if (!message) throw new Error('通知內容不得為空');

  let pushMeta = null;
  const res = withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const row = insertNoticeRow_(ss, targetType, targetUserIds, title, message, actor.nickname);
    if (!/^\[WEB\]\s*/i.test(title)) {
      pushMeta = { targetType, noticeId: String(row[0]), ts: Number(row[6]) || Date.now() };
    }
    return { ok: true, notice: rowToNoticeObj_(row), pushTriggered: Boolean(pushMeta) };
  });
  if (pushMeta) fireAppPushWakeup_(pushMeta.targetType, pushMeta.noticeId, pushMeta.ts);
  return res;
}

function fireAppPushWakeup_(targetType, noticeId, ts) {
  try {
    const props = PropertiesService.getScriptProperties();
    const topic = String(props.getProperty('NTFY_PUSH_TOPIC') || 'hyj_quiz_push_7f3a9d2e5c1b84e6').trim();
    if (!topic) return;
    UrlFetchApp.fetch('https://ntfy.sh/' + encodeURIComponent(topic), {
      method: 'post',
      contentType: 'text/plain;charset=utf-8',
      payload: JSON.stringify({ event: 'broadcast', targetType, noticeId, ts }),
      muteHttpExceptions: true
    });
  } catch (_) {}
}

function insertNoticeRow_(ss, targetType, targetUserIds, title, message, createdBy) {
  const sheet = getSheetSafe_(ss, SHEET_NAMES.NOTICES);
  const now = Date.now();
  const nid = 'n_' + now + '_' + Math.floor(Math.random() * 1000);
  const safeBy = createdBy || '管理員';
  sheet.appendRow([
    nid,
    targetType,
    JSON.stringify(targetUserIds || []),
    safeCellStr_(title),
    safeCellStr_(message),
    'TRUE',
    now,
    safeCellStr_(safeBy),
    '[]'
  ]);
  try {
    SpreadsheetApp.flush();
  } catch (_) {}
  return [
    nid,
    targetType,
    JSON.stringify(targetUserIds || []),
    title,
    message,
    'TRUE',
    now,
    safeBy,
    '[]'
  ];
}

function handleAdminListNotices_(body) {
  verifyAdminPermission_(body.token, 'manageNotices', false);
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const rows = getSheetSafe_(ss, SHEET_NAMES.NOTICES).getDataRange().getValues();
  const notices = [];
  for (let i = rows.length - 1; i >= 1; i--) {
    if (!String(rows[i][0] || '').trim()) continue;
    notices.push(rowToNoticeObj_(rows[i]));
  }
  return { ok: true, notices };
}

function handleAdminDeleteNotice_(body) {
  verifyAdminPermission_(body.token, 'manageNotices', false);
  const noticeId = String(body.noticeId || '').trim();
  if (!noticeId) throw new Error('缺少 noticeId');
  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const sheet = getSheetSafe_(ss, SHEET_NAMES.NOTICES);
    const row = findRowByColumn_(sheet, 1, noticeId);
    if (row) {
      if (body.hardDelete) sheet.deleteRow(row.rowIndex);
      else sheet.getRange(row.rowIndex, 6).setValue('FALSE');
    }
    return { ok: true };
  });
}

function handleAdminListLeaderboards_(body) {
  verifyAdminPermission_(body.token, 'manageLeaderboards', false);
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const leaderboards = computePublicLeaderboards_(ss, '', true);
  return { ok: true, leaderboards };
}

function handleAdminSaveLeaderboard_(body) {
  verifyAdminPermission_(body.token, 'manageLeaderboards', false);
  const cfg = body.leaderboard || {};
  const id = String(cfg.id || '').trim() || ('lb_' + Date.now());
  const name = String(cfg.name || '未命名排行榜').trim().slice(0, 60);
  const enabled = cfg.enabled !== false ? 'TRUE' : 'FALSE';
  const startAt = Math.max(0, Number(cfg.startAt) || 0);
  const endAt = Math.max(0, Number(cfg.endAt) || 0);
  if (startAt && endAt && endAt <= startAt) {
    throw new Error('結束結算時間必須晚於開始統計時間');
  }
  const scopes = Array.isArray(cfg.scopes) && cfg.scopes.length > 0 ? Array.from(new Set(cfg.scopes.map(s => String(s || '').trim().slice(0, 48)).filter(Boolean))).slice(0, 100) : ['all'];
  if (!['time', 'answered', 'accuracy', 'right', 'weighted'].includes(cfg.metricMode)) {
    throw new Error('無效的排行榜計分模式');
  }
  const metricMode = cfg.metricMode;
  const formula = cfg.formula && typeof cfg.formula === 'object' && !Array.isArray(cfg.formula)
    ? cfg.formula
    : { rightWeight: 2, wrongWeight: 0, minuteWeight: 0 };
  if (JSON.stringify(scopes).length > 45000 || JSON.stringify(formula).length > 45000) {
    throw new Error('排行榜設定資料過長');
  }
  const minAnsweredRaw = Number(cfg.minAnswered);
  const minAnswered = Number.isFinite(minAnsweredRaw) && minAnsweredRaw > 0 ? Math.floor(minAnsweredRaw) : 0;
  const includeAdmins = cfg.includeAdmins ? 'TRUE' : 'FALSE';
  const now = Date.now();

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const sheet = getSheetSafe_(ss, SHEET_NAMES.LEADERBOARDS);
    const existing = findRowByColumn_(sheet, 1, id);
    const createdAt = existing ? (Number(existing.values[10]) || now) : now;
    const sheetRowData = [
      safeCellStr_(id), safeCellStr_(name), enabled, startAt, endAt, JSON.stringify(scopes),
      metricMode, JSON.stringify(formula), minAnswered, includeAdmins, createdAt, now
    ];
    const outRowData = [
      id, name, enabled, startAt, endAt, JSON.stringify(scopes),
      metricMode, JSON.stringify(formula), minAnswered, includeAdmins, createdAt, now
    ];
    if (existing) {
      sheet.getRange(existing.rowIndex, 1, 1, sheetRowData.length).setValues([sheetRowData]);
    } else {
      sheet.appendRow(sheetRowData);
    }
    return { ok: true, leaderboard: rowToLeaderboardObj_(outRowData) };
  });
}

function handleAdminDeleteLeaderboard_(body) {
  verifyAdminPermission_(body.token, 'manageLeaderboards', false);
  const id = String(body.id || '').trim();
  if (!id) throw new Error('缺少 leaderboard id');
  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const sheet = getSheetSafe_(ss, SHEET_NAMES.LEADERBOARDS);
    const existing = findRowByColumn_(sheet, 1, id);
    if (existing) sheet.deleteRow(existing.rowIndex);
    return { ok: true };
  });
}

function handleAdminGetCounterStats_(body) {
  verifyAdminPermission_(body.token, 'viewCounter', false);
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const data = getSheetSafe_(ss, SHEET_NAMES.COUNTERS).getDataRange().getValues();
  let totalViews = 0;
  const pages = [];
  for (let i = 1; i < data.length; i++) {
    const pageId = String(data[i][0] || '');
    const count = Number(data[i][1]) || 0;
    const updatedAt = Number(data[i][2]) || 0;
    if (pageId === '_total') {
      if (totalViews === 0) totalViews = count;
    } else if (pageId) pages.push({ pageId, count, updatedAt });
  }
  pages.sort((a, b) => b.count - a.count);
  return { ok: true, totalViews, pages };
}

function handleAdminLoadDataJson_(body) {
  const actor = verifyAdminPermission_(body.token, null, false);
  if (!actor.isOwner && !actor.permissions.managePosts && !actor.permissions.manageSite) {
    throw new Error('未具備公告或網站管理權限');
  }
  const ghToken = getPropCached_('COADMIN_GITHUB_TOKEN');
  if (!ghToken) throw new Error('總管理員尚未開啟「協管員代發公告」橋接授權');

  const res = UrlFetchApp.fetch(`https://api.github.com/repos/${GITHUB_OWNER_REPO}/contents/data.json?ref=main&t=${Date.now()}`, {
    method: 'get',
    headers: { 'Authorization': `Bearer ${ghToken}`, 'User-Agent': 'HYJ-Admin-Sync' },
    muteHttpExceptions: true
  });
  if (res.getResponseCode() !== 200) throw new Error('無法讀取遠端 data.json');
  const meta = JSON.parse(res.getContentText());
  const cleanB64 = String(meta.content || '').replace(/\s+/g, '');
  const data = JSON.parse(Utilities.newBlob(Utilities.base64Decode(cleanB64)).getDataAsString('UTF-8'));
  // 絕不外洩總管理員的加密 Token 與金鑰
  delete data.encryptedToken;
  delete data.encryptedUpdatedAt;
  return { ok: true, siteData: data };
}

function handleAdminCommitDataJson_(body) {
  const actor = verifyAdminPermission_(body.token, null, false);
  const mode = String(body.scope || 'posts');
  if (mode !== 'posts' && mode !== 'site') {
    throw new Error('無效的更新範圍：' + mode);
  }
  if (!actor.isOwner) {
    if (mode === 'posts' && !actor.permissions.managePosts) throw new Error('未具備發布/編輯公告權限');
    if (mode === 'site' && !actor.permissions.manageSite) throw new Error('未具備修改網站設定與分類權限');
  }
  const ghToken = getPropCached_('COADMIN_GITHUB_TOKEN');
  if (!ghToken) throw new Error('總管理員尚未啟用協管員代發權限');
  const commitMsg = String(body.commitMessage || `Co-admin (${actor.nickname}) update ${mode}`).replace(/[\r\n]+/g, ' ').trim().slice(0, 140) || `Co-admin update ${mode}`;

  return withLock_(() => {
    const getRes = UrlFetchApp.fetch(`https://api.github.com/repos/${GITHUB_OWNER_REPO}/contents/data.json?ref=main&t=${Date.now()}`, {
      method: 'get',
      headers: { 'Authorization': `Bearer ${ghToken}`, 'User-Agent': 'HYJ-Admin-Sync' },
      muteHttpExceptions: true
    });
    if (getRes.getResponseCode() !== 200) throw new Error('讀取遠端 data.json 失敗');
    const meta = JSON.parse(getRes.getContentText());
    const cleanB64 = String(meta.content || '').replace(/\s+/g, '');
    const latest = JSON.parse(Utilities.newBlob(Utilities.base64Decode(cleanB64)).getDataAsString('UTF-8'));

    const patch = body.patch || {};
    if (mode === 'posts') {
      if (!Array.isArray(patch.posts)) throw new Error('無效的文章資料');
      latest.posts = patch.posts;
    } else if (mode === 'site') {
      if (patch.siteTitle !== undefined) latest.siteTitle = String(patch.siteTitle);
      if (patch.siteSubtitle !== undefined) latest.siteSubtitle = String(patch.siteSubtitle);
      if (patch.siteTheme !== undefined) latest.siteTheme = String(patch.siteTheme);
      if (Array.isArray(patch.categories)) latest.categories = patch.categories;
    }

    const contentB64 = Utilities.base64Encode(Utilities.newBlob(JSON.stringify(latest, null, 2), 'application/json', 'data.json').getBytes());
    const putRes = UrlFetchApp.fetch(`https://api.github.com/repos/${GITHUB_OWNER_REPO}/contents/data.json`, {
      method: 'put',
      headers: {
        'Authorization': `Bearer ${ghToken}`,
        'Content-Type': 'application/json',
        'User-Agent': 'HYJ-Admin-Sync'
      },
      payload: JSON.stringify({
        message: commitMsg,
        content: contentB64,
        sha: meta.sha,
        branch: 'main'
      }),
      muteHttpExceptions: true
    });
    if (putRes.getResponseCode() >= 300) throw new Error('寫入 GitHub 失敗：' + putRes.getContentText());
    return { ok: true };
  });
}

function handleAdminUploadImage_(body) {
  const actor = verifyAdminPermission_(body.token, 'managePosts', false);
  const ghToken = getPropCached_('COADMIN_GITHUB_TOKEN');
  if (!ghToken) throw new Error('總管理員尚未啟用協管員雲端橋接權限');

  const base64 = String(body.base64 || '').replace(/^data:image\/[a-zA-Z0-9.+-]+;base64,/i, '').replace(/\s+/g, '');
  if (!base64 || base64.length > 4 * 1024 * 1024 || !/^[A-Za-z0-9+/]+={0,2}$/.test(base64)) {
    throw new Error('圖片資料無效或超過大小限制');
  }
  const rawName = String(body.fileName || '').replace(/[^a-zA-Z0-9._-]/g, '');
  const extMatch = rawName.match(/\.(png|jpe?g|webp|gif)$/i);
  const ext = extMatch ? extMatch[1].toLowerCase() : 'jpg';
  const ym = Utilities.formatDate(new Date(), 'Asia/Taipei', 'yyyy-MM');
  const uniqueId = Date.now() + '_' + Math.floor(Math.random() * 10000);
  const imgPath = `images/${ym}/img_${uniqueId}.${ext}`;

  return withLock_(() => {
    const putRes = UrlFetchApp.fetch(`https://api.github.com/repos/${GITHUB_OWNER_REPO}/contents/${imgPath}`, {
      method: 'put',
      headers: {
        'Authorization': `Bearer ${ghToken}`,
        'Content-Type': 'application/json',
        'User-Agent': 'HYJ-Admin-Sync'
      },
      payload: JSON.stringify({
        message: `Co-admin (${actor.nickname}) upload ${imgPath}`,
        content: base64,
        branch: 'main'
      }),
      muteHttpExceptions: true
    });
    if (putRes.getResponseCode() >= 300) {
      throw new Error('上傳圖片至 GitHub 失敗：' + putRes.getContentText());
    }
    return { ok: true, url: imgPath };
  });
}

// ================= 8. 安全驗證、資料轉換與工具函式 =================

function allPermissionsObj_() {
  const out = {};
  Object.keys(DEFAULT_PERMISSIONS).forEach(k => { out[k] = true; });
  return out;
}

function normalizePermissions_(raw) {
  const out = Object.assign({}, DEFAULT_PERMISSIONS);
  if (!raw || typeof raw !== 'object') return out;
  Object.keys(out).forEach(k => {
    out[k] = Boolean(raw[k]);
  });
  return out;
}

function getPrimaryOwnerEmail_() {
  return normalizeEmail_(getPropCached_('PRIMARY_OWNER_EMAIL') || DEFAULT_PRIMARY_OWNER_EMAIL);
}

function isSyntheticOwnerSession_(sess) {
  return Boolean(sess && sess.role === 'owner' && sess.uid === '_owner_');
}

function isRowEmailVerified_(row) {
  const provider = String(row[3] || 'email');
  const googleSub = String(row[4] || '').trim();
  const verifiedFlag = String(row[7] || '').toUpperCase() === 'TRUE';
  const siteVerifiedRaw = (row[11] === '' || row[11] === null || row[11] === undefined)
    ? ''
    : String(row[11]).toUpperCase();
  const hasGoogleVerified = Boolean((provider === 'google' || provider === 'both') && googleSub);
  const hasOtpVerified = (siteVerifiedRaw === 'TRUE') || (siteVerifiedRaw === '' && (provider === 'email' || provider === 'both') && verifiedFlag);
  return hasGoogleVerified || hasOtpVerified;
}

function isPrimaryOwnerUserRow_(row) {
  if (!row || !row[0]) return false;
  if (normalizeEmail_(row[1]) !== getPrimaryOwnerEmail_()) return false;
  return isRowEmailVerified_(row);
}

function syncPrimaryOwnerBindingRow_(ss, userSheet, targetRow) {
  if (!targetRow || !isPrimaryOwnerUserRow_(targetRow.values)) {
    return targetRow ? targetRow.values : [];
  }
  const targetUid = String(targetRow.values[0] || '');
  const targetEmail = normalizeEmail_(targetRow.values[1]);
  const allRows = userSheet.getDataRange().getValues();
  for (let i = 1; i < allRows.length; i++) {
    const rUid = String(allRows[i][0] || '');
    if (!rUid || rUid === targetUid) continue;
    const rRole = String(allRows[i][12] || '');
    const rEmail = normalizeEmail_(allRows[i][1]);
    if (rRole === 'owner') {
      // 防止出現兩個主總管：若舊列並非主總管信箱，降級為一般會員並撤銷舊 Token
      userSheet.getRange(i + 1, 13, 1, 2).setValues([['user', JSON.stringify(DEFAULT_PERMISSIONS)]]);
      bumpUserTokenVersion_(userSheet, { rowIndex: i + 1, values: allRows[i] });
    } else if (rEmail === targetEmail && isRowEmailVerified_(allRows[i])) {
      throw new Error('偵測到重複的已驗證主總管信箱紀錄，請人工檢查 Users 工作表');
    }
  }
  const fullPermsJson = JSON.stringify(allPermissionsObj_());
  const updated = targetRow.values.slice();
  if (String(updated[12] || '') !== 'owner' || String(updated[13] || '') !== fullPermsJson) {
    userSheet.getRange(targetRow.rowIndex, 13, 1, 2).setValues([['owner', fullPermsJson]]);
    updated[12] = 'owner';
    updated[13] = fullPermsJson;
  }
  return updated;
}

/**
 * 【選用初始化】立即檢查並綁定主總管帳號（若 Users 工作表已存在且已完成驗證則直接升級，避免重複主總管）
 */
function bindPrimaryOwnerAccount() {
  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const ownerEmail = getPrimaryOwnerEmail_();
    const rows = userSheet.getDataRange().getValues();
    let matched = null;
    for (let i = 1; i < rows.length; i++) {
      if (normalizeEmail_(rows[i][1]) === ownerEmail && isRowEmailVerified_(rows[i])) {
        matched = { rowIndex: i + 1, values: rows[i] };
        break;
      }
    }
    if (!matched) {
      return { ok: true, bound: false, message: 'Users 工作表尚無已驗證的 ' + ownerEmail + ' 紀錄，將於首次驗證登入時自動綁定' };
    }
    const vals = syncPrimaryOwnerBindingRow_(ss, userSheet, matched);
    return { ok: true, bound: true, user: rowToUserObj_(vals) };
  });
}

function rowToUserObj_(row) {
  const isPrimaryOwner = isPrimaryOwnerUserRow_(row);
  const rawRole = String(row[12] || 'user');
  // 安全 Fail-Closed：未通過驗證檢查的列即使欄位誤寫為 owner 也退回 user
  const role = isPrimaryOwner ? 'owner' : (rawRole === 'admin' ? 'admin' : 'user');
  const perms = isPrimaryOwner
    ? allPermissionsObj_()
    : (role === 'admin'
      ? normalizePermissions_(safeParseJson_(row[13], DEFAULT_PERMISSIONS))
      : Object.assign({}, DEFAULT_PERMISSIONS));
  const provider = String(row[3] || 'email');
  const siteVerifiedRaw = (row[11] === '' || row[11] === null || row[11] === undefined)
    ? ''
    : String(row[11]).toUpperCase();
  const siteEmailVerified = siteVerifiedRaw
    ? siteVerifiedRaw === 'TRUE'
    : (provider === 'email' || provider === 'both');

  return {
    userId: String(row[0] || ''),
    email: String(row[1] || ''),
    nickname: String(row[2] || '') || String(row[1] || '').split('@')[0],
    authProvider: provider,
    siteEmailVerified,
    role,
    isPrimaryOwner,
    tokenVersion: parseTokenVersion_(row[14]),
    permissions: perms
  };
}

function rowToLeaderboardObj_(row) {
  return {
    id: String(row[0] || ''),
    name: String(row[1] || ''),
    enabled: String(row[2]).toUpperCase() === 'TRUE',
    startAt: Number(row[3]) || 0,
    endAt: Number(row[4]) || 0,
    scopes: safeParseJson_(row[5], ['all']),
    metricMode: String(row[6] || 'weighted'),
    formula: safeParseJson_(row[7], {}),
    minAnswered: Number(row[8]) || 0,
    includeAdmins: String(row[9]).toUpperCase() === 'TRUE',
    createdAt: Number(row[10]) || 0,
    updatedAt: Number(row[11]) || 0
  };
}

function rowToNoticeObj_(row) {
  return {
    noticeId: String(row[0] || ''),
    targetType: String(row[1] || 'all'),
    targetUserIds: safeParseJson_(row[2], []),
    title: String(row[3] || ''),
    message: String(row[4] || ''),
    active: String(row[5]).toUpperCase() === 'TRUE',
    createdAt: Number(row[6]) || 0,
    createdBy: String(row[7] || ''),
    readUserIds: safeParseJson_(row[8], [])
  };
}

function getUserStatsEntry_(ss, userId) {
  const sheet = getSheetSafe_(ss, SHEET_NAMES.STATS);
  const existing = findRowByColumn_(sheet, 1, userId);
  return existing ? existing.values : [userId, '{}', '[]', '[]', 0, 0, 0, 0, 0];
}

function summarizeUserStats_(row) {
  const scoredMap = safeParseJson_(row[1], {});
  let uniqueSolved = 0;
  Object.keys(scoredMap).forEach(qid => {
    uniqueSolved += Object.keys(scoredMap[qid] || {}).length;
  });
  return {
    activeSeconds: Number(row[4]) || 0,
    totalAnswered: Number(row[5]) || 0,
    totalCorrect: Number(row[6]) || 0,
    totalWrong: Number(row[7]) || 0,
    uniqueSolved
  };
}

function verifyAndConsumeOtp_(otpSheet, email, purpose, code) {
  const row = findRowByTwoColumns_(otpSheet, 1, email, 2, purpose);
  if (!row) throw new Error('尚未申請驗證碼或驗證碼已失效，請重新發送');

  const used = String(row.values[8]).toUpperCase() === 'TRUE';
  const expiresAt = Number(row.values[3]) || 0;
  const attempts = Number(row.values[4]) || 0;
  const storedHash = String(row.values[2] || '');

  if (used) throw new Error('此驗證碼已使用，請重新發送');
  if (Date.now() > expiresAt) throw new Error('驗證碼已過期，請重新發送');
  if (attempts >= OTP_MAX_ATTEMPTS) throw new Error('驗證碼錯誤次數過多已失效，請重新發送');

  const pepper = getOrCreateSecret_('SERVER_PEPPER');
  const fastInputHash = hmacHex_(`${email}:${purpose}:${code}`, pepper);
  const legacyInputHash = sha256Hex_(`${email}:${purpose}:${code}:${pepper}`);

  if (!safeEqual_(fastInputHash, storedHash) && !safeEqual_(legacyInputHash, storedHash)) {
    const nextAttempts = attempts + 1;
    otpSheet.getRange(row.rowIndex, 5).setValue(nextAttempts);
    const remain = Math.max(0, OTP_MAX_ATTEMPTS - nextAttempts);
    throw new Error(remain > 0 ? `驗證碼錯誤（還可嘗試 ${remain} 次）` : '驗證碼錯誤次數過多，請重新發送');
  }

  otpSheet.getRange(row.rowIndex, 9).setValue('TRUE');
}

function loadUserProgressMap_(progSheet, userId) {
  const data = progSheet.getDataRange().getValues();
  const map = {};
  for (let i = 1; i < data.length; i++) {
    const row = data[i];
    if (String(row[1]) !== userId) continue;
    const quizId = String(row[2]);
    if (!quizId) continue;
    map[quizId] = {
      wrongIds: safeParseJson_(row[3], []),
      doneIds: safeParseJson_(row[4], []),
      totalQuestions: Number(row[5]) || 0,
      attemptCount: Number(row[6]) || 0,
      lastScope: String(row[7] || ''),
      lastVisitedAt: Number(row[8]) || 0,
      updatedAt: Number(row[9]) || 0
    };
  }
  return map;
}

function parseTokenVersion_(val) {
  if (val === '' || val === null || val === undefined) return 0;
  const n = Number(val);
  return Number.isFinite(n) && n >= 0 ? Math.floor(n) : 0;
}

function getUserTokenVersionCached_(uid) {
  const key = 'tv_' + String(uid || '');
  try {
    const cache = CacheService.getScriptCache();
    const cached = cache.get(key);
    if (cached !== null && cached !== undefined && cached !== '') {
      return parseTokenVersion_(cached);
    }
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const row = findRowByColumn_(getSheetSafe_(ss, SHEET_NAMES.USERS), 1, String(uid || ''));
    const tv = row ? parseTokenVersion_(row.values[14]) : 0;
    cache.put(key, String(tv), 60);
    return tv;
  } catch (e) {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const row = findRowByColumn_(getSheetSafe_(ss, SHEET_NAMES.USERS), 1, String(uid || ''));
    return row ? parseTokenVersion_(row.values[14]) : 0;
  }
}

function bumpUserTokenVersion_(userSheet, userRow) {
  const nextTv = parseTokenVersion_(userRow.values[14]) + 1;
  userSheet.getRange(userRow.rowIndex, 15).setValue(nextTv);
  try {
    CacheService.getScriptCache().put('tv_' + String(userRow.values[0] || ''), String(nextTv), 60);
  } catch (e) {}
  return nextTv;
}

function loginFailCacheKey_(email) {
  return 'lf_' + sha256Hex_(normalizeEmail_(email)).slice(0, 32);
}

function getLoginFailState_(email) {
  try {
    const raw = CacheService.getScriptCache().get(loginFailCacheKey_(email));
    if (!raw) return { count: 0, lockedUntil: 0 };
    const parsed = JSON.parse(raw);
    return {
      count: Math.max(0, Number(parsed && parsed.count) || 0),
      lockedUntil: Math.max(0, Number(parsed && parsed.lockedUntil) || 0)
    };
  } catch (e) {
    return { count: 0, lockedUntil: 0 };
  }
}

function assertLoginNotLocked_(email) {
  const st = getLoginFailState_(email);
  const now = Date.now();
  if (st.lockedUntil > now) {
    const waitMin = Math.max(1, Math.ceil((st.lockedUntil - now) / 60000));
    throw new Error(`密碼連續錯誤已達 ${LOGIN_MAX_FAILS} 次，帳號已暫時鎖定 ${waitMin} 分鐘`);
  }
}

function recordLoginFailure_(email) {
  const prev = getLoginFailState_(email);
  const now = Date.now();
  const baseCount = prev.lockedUntil && prev.lockedUntil <= now ? 0 : prev.count;
  const count = baseCount + 1;
  const lockedUntil = count >= LOGIN_MAX_FAILS ? (now + LOGIN_LOCKOUT_MS) : 0;
  const next = { count, lockedUntil };
  try {
    CacheService.getScriptCache().put(loginFailCacheKey_(email), JSON.stringify(next), LOGIN_LOCKOUT_TTL_SEC);
  } catch (e) {}
  return next;
}

function clearLoginFailures_(email) {
  try {
    CacheService.getScriptCache().remove(loginFailCacheKey_(email));
  } catch (e) {}
}

function maskEmail_(email) {
  const s = String(email || '').trim();
  const at = s.indexOf('@');
  if (at <= 0) return '';
  const local = s.slice(0, at);
  const domain = s.slice(at + 1);
  const shown = local.length >= 2 ? local.slice(0, 2) : local.slice(0, 1);
  return `${shown}***@${domain}`;
}

function issueToken_(userObj) {
  const isPrimary = Boolean(userObj.isPrimaryOwner || userObj.role === 'owner');
  const perms = isPrimary
    ? allPermissionsObj_()
    : (userObj.role === 'admin' ? normalizePermissions_(userObj.permissions) : Object.assign({}, DEFAULT_PERMISSIONS));
  const payload = {
    uid: userObj.userId || userObj.uid,
    email: userObj.email,
    name: userObj.nickname,
    role: isPrimary ? 'owner' : (userObj.role || 'user'),
    isPrimaryOwner: isPrimary,
    permissions: perms,
    tv: parseTokenVersion_(userObj.tokenVersion),
    exp: Date.now() + TOKEN_TTL_MS
  };
  if (userObj.oth) {
    payload.oth = String(userObj.oth);
  }
  const payloadB64 = b64UrlEncode_(JSON.stringify(payload));
  const secret = getOrCreateSecret_('TOKEN_SECRET');
  const sigBytes = Utilities.computeHmacSha256Signature(payloadB64, secret);
  const sigB64 = Utilities.base64EncodeWebSafe(sigBytes).replace(/=+$/, '');
  return `${payloadB64}.${sigB64}`;
}

function verifyToken_(token) {
  const str = String(token || '').trim();
  const parts = str.split('.');
  if (parts.length !== 2) throw new Error('登入憑證無效，請重新登入');

  const payloadB64 = parts[0];
  const sigB64 = parts[1];
  const secret = getOrCreateSecret_('TOKEN_SECRET');
  const expectedSigBytes = Utilities.computeHmacSha256Signature(payloadB64, secret);
  const expectedSigB64 = Utilities.base64EncodeWebSafe(expectedSigBytes).replace(/=+$/, '');

  if (!safeEqual_(sigB64, expectedSigB64)) {
    throw new Error('登入憑證驗證失敗，請重新登入');
  }

  const payloadBytes = Utilities.base64DecodeWebSafe(payloadB64);
  const payload = JSON.parse(Utilities.newBlob(payloadBytes).getDataAsString('UTF-8'));
  const expMs = Number(payload.exp);
  if (!payload.uid || !Number.isFinite(expMs) || Date.now() > expMs) {
    throw new Error('登入已過期，請重新登入');
  }
  if (isSyntheticOwnerSession_(payload)) {
    const activeHash = String(getPropCached_('OWNER_TOKEN_HASH') || '').trim();
    if (activeHash && payload.oth && !safeEqual_(String(payload.oth), activeHash.slice(0, 16))) {
      throw new Error('總管理員憑證已撤銷，請重新解鎖');
    }
    if (activeHash && !payload.oth) {
      throw new Error('總管理員憑證已升級，請重新解鎖');
    }
  } else {
    const tokenTv = parseTokenVersion_(payload.tv);
    const sheetTv = getUserTokenVersionCached_(payload.uid);
    if (tokenTv < sheetTv) {
      throw new Error('登入憑證已撤銷，請重新登入');
    }
    if (payload.role === 'owner' || payload.isPrimaryOwner) {
      const ss = SpreadsheetApp.getActiveSpreadsheet();
      const userRow = findRowByColumn_(getSheetSafe_(ss, SHEET_NAMES.USERS), 1, String(payload.uid));
      if (!userRow || !isPrimaryOwnerUserRow_(userRow.values)) {
        throw new Error('登入憑證已撤銷，請重新登入');
      }
    }
  }
  return payload;
}

// 高速密碼雜湊（單次伺服器 HMAC-SHA256，比舊版 400 次迴圈快數百倍）
function hashPasswordFast_(password, salt) {
  const pepper = getOrCreateSecret_('SERVER_PEPPER');
  return 'v2$' + hmacHex_(`${salt}:${password}`, pepper);
}

function verifyPasswordSmart_(password, salt, storedHash) {
  const pepper = getOrCreateSecret_('SERVER_PEPPER');
  if (String(storedHash).startsWith('v2$')) {
    return safeEqual_(hashPasswordFast_(password, salt), storedHash);
  }
  // 向下相容舊版 400 次 SHA-256 帳號
  let cur = `${salt}:${password}:${pepper}`;
  for (let i = 0; i < 400; i++) {
    cur = sha256Hex_(cur);
  }
  return safeEqual_(cur, storedHash);
}

function hmacHex_(input, secret) {
  const raw = Utilities.computeHmacSha256Signature(input, secret);
  return raw.map(b => ('0' + ((b + 256) % 256).toString(16)).slice(-2)).join('');
}

function sha256Hex_(input) {
  const raw = Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, input, Utilities.Charset.UTF_8);
  return raw.map(b => ('0' + ((b + 256) % 256).toString(16)).slice(-2)).join('');
}

function b64UrlEncode_(str) {
  return Utilities.base64EncodeWebSafe(Utilities.newBlob(str).getBytes()).replace(/=+$/, '');
}

function safeEqual_(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function getPropCached_(propKey) {
  if (MEMO_PROPS_[propKey] !== undefined) return MEMO_PROPS_[propKey];
  const val = (PropertiesService.getScriptProperties().getProperty(propKey) || '').trim();
  MEMO_PROPS_[propKey] = val;
  return val;
}

function getOrCreateSecret_(propKey) {
  let val = getPropCached_(propKey);
  if (!val) {
    val = Utilities.getUuid() + '_' + Utilities.getUuid();
    PropertiesService.getScriptProperties().setProperty(propKey, val);
    MEMO_PROPS_[propKey] = val;
  }
  return val;
}

function getGoogleClientId_() {
  return getPropCached_('GOOGLE_CLIENT_ID');
}

function withLock_(fn) {
  const lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    return fn();
  } finally {
    lock.releaseLock();
  }
}

function findRowByColumn_(sheet, col1Based, targetVal) {
  const data = sheet.getDataRange().getValues();
  for (let i = 1; i < data.length; i++) {
    if (String(data[i][col1Based - 1]) === String(targetVal)) {
      return { rowIndex: i + 1, values: data[i] };
    }
  }
  return null;
}

function findRowByTwoColumns_(sheet, col1, val1, col2, val2) {
  const data = sheet.getDataRange().getValues();
  for (let i = 1; i < data.length; i++) {
    if (String(data[i][col1 - 1]) === String(val1) && String(data[i][col2 - 1]) === String(val2)) {
      return { rowIndex: i + 1, values: data[i] };
    }
  }
  return null;
}

function sanitizeNickname_(nick, fallbackEmail) {
  const clean = String(nick || '').trim().slice(0, 30);
  if (clean) return clean;
  return String(fallbackEmail || 'student').split('@')[0].slice(0, 30) || '同學';
}

function normalizeEmail_(email) {
  return String(email || '').trim().toLowerCase();
}

function isValidEmail_(email) {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email);
}

function round2_(n) {
  return Math.round((Number(n) || 0) * 100) / 100;
}

function isReservedKey_(key) {
  return key === '__proto__' || key === 'constructor' || key === 'prototype';
}

function safeCellStr_(str) {
  const s = String(str === undefined || str === null ? '' : str);
  return /^[=+\-@\t\r\n']/.test(s) ? ("'" + s) : s;
}

function extractCursorIdx_(rawScope) {
  const str = String(rawScope || '').trim();
  if (!str.startsWith('@v1|')) return 0;
  const parts = str.split('|');
  return Math.max(0, Number(parts[3]) || 0);
}

function normalizeIdArray_(arr) {
  if (!Array.isArray(arr)) return [];
  const set = new Set();
  arr.forEach(v => {
    if (v === null || v === undefined || typeof v === 'boolean' || typeof v === 'object') return;
    const raw = typeof v === 'string' ? v.trim().slice(0, 48) : v;
    if (raw === '') return;
    const n = Number(raw);
    if (Number.isFinite(n)) set.add(n);
    else if (typeof raw === 'string') set.add(raw);
  });
  return Array.from(set).sort((a, b) => {
    const an = typeof a === 'number';
    const bn = typeof b === 'number';
    if (an && bn) return a - b;
    if (an !== bn) return an ? -1 : 1;
    return String(a).localeCompare(String(b));
  });
}

function unionIds_(a, b) {
  return normalizeIdArray_([...(Array.isArray(a) ? a : []), ...(Array.isArray(b) ? b : [])]);
}

function safeParseJson_(raw, fallback) {
  try {
    const parsed = JSON.parse(String(raw || ''));
    return parsed !== null && parsed !== undefined ? parsed : fallback;
  } catch (e) {
    return fallback;
  }
}

function jsonOut_(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

// ================= 9. 版主的小空間（私人貼文、白名單控管、Google 雲端硬碟影音與檔案上傳） =================

const OWNER_SPACE_DEFAULT_FOLDER_NAME = 'HYJ_版主小空間';
const OWNER_SPACE_ALLOWED_ORIGINS = ['https://ptuucd.github.io'];
const OWNER_SPACE_MAX_SMALL_FILE_B64 = 6 * 1024 * 1024; // 約 4.5 MB 原檔
const OWNER_SPACE_MAX_CHUNK_B64 = 4 * 1024 * 1024;      // 約 3 MB 單片
const OWNER_SPACE_MAX_FILE_BYTES = 2 * 1024 * 1024 * 1024; // 2 GB 安全上限

/**
 * 【版主首次啟用執行】自動建立工作表並觸發 Google 雲端硬碟授權與建立專屬資料夾
 */
function setupOwnerSpace() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const schemas = getSchemaMap_();
  ensureSheetSchema_(ss, SHEET_NAMES.OWNER_SPACE_POSTS, schemas[SHEET_NAMES.OWNER_SPACE_POSTS]);
  ensureSheetSchema_(ss, SHEET_NAMES.OWNER_SPACE_CONFIG, schemas[SHEET_NAMES.OWNER_SPACE_CONFIG]);
  const cfg = loadOwnerSpaceConfig_(ss);
  const folder = getOrCreateOwnerSpaceFolder_(ss, cfg);
  Logger.log('版主的小空間已就緒！Google 雲端硬碟資料夾：' + folder.getName() + ' (ID: ' + folder.getId() + ')');
  return { folderId: folder.getId(), folderUrl: folder.getUrl() };
}

function getDefaultOwnerSpaceConfig_() {
  return {
    spaceTitle: '版主的小空間',
    spaceSubtitle: '僅限版主與授權成員檢視的私密空間（檔案全數存於 Google 雲端硬碟，不存於 GitHub）',
    spaceOwnerUserIds: [],
    allowedUserIds: [],
    categories: ['日常隨筆', '影音收藏', '檔案資料', '私密筆記'],
    folderId: ''
  };
}

function normalizeOwnerSpaceConfig_(raw) {
  const def = getDefaultOwnerSpaceConfig_();
  if (!raw || typeof raw !== 'object') return def;
  const uniqStrs = (arr, max) => {
    if (!Array.isArray(arr)) return [];
    const seen = new Set();
    const out = [];
    arr.forEach(v => {
      const s = String(v || '').trim().slice(0, 64);
      if (s && !seen.has(s) && out.length < (max || 500)) {
        seen.add(s);
        out.push(s);
      }
    });
    return out;
  };
  const cats = uniqStrs(raw.categories, 30).map(c => c.slice(0, 24)).filter(Boolean);
  return {
    spaceTitle: String(raw.spaceTitle || def.spaceTitle).trim().slice(0, 40) || def.spaceTitle,
    spaceSubtitle: String(raw.spaceSubtitle !== undefined ? raw.spaceSubtitle : def.spaceSubtitle).trim().slice(0, 200),
    spaceOwnerUserIds: uniqStrs(raw.spaceOwnerUserIds, 20),
    allowedUserIds: uniqStrs(raw.allowedUserIds, 500),
    categories: cats.length > 0 ? cats : def.categories.slice(),
    folderId: isValidDriveFileId_(raw.folderId) ? String(raw.folderId).trim() : ''
  };
}

function readOwnerSpaceConfigLight_(ss) {
  const sheet = ss.getSheetByName(SHEET_NAMES.OWNER_SPACE_CONFIG);
  if (!sheet) return getDefaultOwnerSpaceConfig_();
  const row = findRowByColumn_(sheet, 1, 'main');
  if (!row) return getDefaultOwnerSpaceConfig_();
  return normalizeOwnerSpaceConfig_(safeParseJson_(row.values[1], {}));
}

function loadOwnerSpaceConfig_(ss) {
  const sheet = getSheetSafe_(ss, SHEET_NAMES.OWNER_SPACE_CONFIG);
  const row = findRowByColumn_(sheet, 1, 'main');
  if (!row) return getDefaultOwnerSpaceConfig_();
  return normalizeOwnerSpaceConfig_(safeParseJson_(row.values[1], {}));
}

function saveOwnerSpaceConfigObj_(ss, cfgObj) {
  const clean = normalizeOwnerSpaceConfig_(cfgObj);
  const sheet = getSheetSafe_(ss, SHEET_NAMES.OWNER_SPACE_CONFIG);
  const existing = findRowByColumn_(sheet, 1, 'main');
  const now = Date.now();
  const jsonStr = JSON.stringify(clean);
  if (jsonStr.length > 48000) {
    throw new Error('設定資料過長，請精簡授權名單或分類數量');
  }
  if (existing) {
    sheet.getRange(existing.rowIndex, 1, 1, 3).setValues([['main', jsonStr, now]]);
  } else {
    sheet.appendRow(['main', jsonStr, now]);
  }
  if (clean.folderId) {
    PropertiesService.getScriptProperties().setProperty('OWNER_SPACE_FOLDER_ID', clean.folderId);
    MEMO_PROPS_.OWNER_SPACE_FOLDER_ID = clean.folderId;
  } else {
    PropertiesService.getScriptProperties().deleteProperty('OWNER_SPACE_FOLDER_ID');
    delete MEMO_PROPS_.OWNER_SPACE_FOLDER_ID;
  }
  return clean;
}

function resolveOwnerSpaceAccess_(token, ss) {
  const sess = verifyToken_(token);
  const cfg = readOwnerSpaceConfigLight_(ss);
  if (isSyntheticOwnerSession_(sess)) {
    return {
      isPrimaryOwner: true,
      isSpaceOwner: true,
      isAllowed: true,
      uid: '_owner_',
      nickname: '總管理員',
      email: 'owner@hyj-admin',
      config: cfg
    };
  }
  const userRow = findRowByColumn_(getSheetSafe_(ss, SHEET_NAMES.USERS), 1, sess.uid);
  if (!userRow) throw new Error('帳號不存在或已被移除，請重新登入');
  const u = rowToUserObj_(userRow.values);
  const isPrimaryOwner = Boolean(u.isPrimaryOwner);
  const isSpaceOwner = isPrimaryOwner || cfg.spaceOwnerUserIds.indexOf(u.userId) !== -1;
  const isAllowed = isSpaceOwner || cfg.allowedUserIds.indexOf(u.userId) !== -1;
  return {
    isPrimaryOwner,
    isSpaceOwner,
    isAllowed,
    uid: u.userId,
    nickname: u.nickname,
    email: u.email,
    config: cfg
  };
}

function wrapDriveError_(err) {
  const msg = String((err && err.message) || err || '');
  if (/permission|unauthorized|unauthenticated|insufficient.*scope|oauth|DriveApp\.get|status\s*40[13]|HTTP\s*40[13]/i.test(msg)) {
    return new Error('尚未完成 Google 雲端硬碟授權：請至 Apps Script 貼上最新版 UserSyncBackend.gs，先執行一次「setupOwnerSpace」並同意授權，再「部署 → 管理部署作業 → 建立新版本」重新部署。（原始訊息：' + msg + '）');
  }
  return err instanceof Error ? err : new Error(msg);
}

function getOrCreateOwnerSpaceFolder_(ss, cfg) {
  const tryExistingFolder = (fid) => {
    if (!fid || !isValidDriveFileId_(fid)) return null;
    try {
      const f = DriveApp.getFolderById(fid);
      if (f && !f.isTrashed()) return f;
    } catch (e) {
      if (/permission|auth|scope/i.test(String(e && e.message || e))) {
        throw wrapDriveError_(e);
      }
    }
    return null;
  };

  const candidateId = (cfg && cfg.folderId) || getPropCached_('OWNER_SPACE_FOLDER_ID') || '';
  const found = tryExistingFolder(candidateId);
  if (found) {
    if (cfg && cfg.folderId !== candidateId) {
      cfg.folderId = candidateId;
      saveOwnerSpaceConfigObj_(ss, cfg);
    }
    return found;
  }

  return withLock_(() => {
    const latestCfg = loadOwnerSpaceConfig_(ss);
    const lockedId = latestCfg.folderId || getPropCached_('OWNER_SPACE_FOLDER_ID') || '';
    const lockedFound = tryExistingFolder(lockedId);
    if (lockedFound) {
      if (latestCfg.folderId !== lockedId) {
        latestCfg.folderId = lockedId;
        saveOwnerSpaceConfigObj_(ss, latestCfg);
      }
      return lockedFound;
    }
    try {
      const folder = DriveApp.createFolder(OWNER_SPACE_DEFAULT_FOLDER_NAME);
      const fid = folder.getId();
      PropertiesService.getScriptProperties().setProperty('OWNER_SPACE_FOLDER_ID', fid);
      MEMO_PROPS_.OWNER_SPACE_FOLDER_ID = fid;
      latestCfg.folderId = fid;
      saveOwnerSpaceConfigObj_(ss, latestCfg);
      return folder;
    } catch (e) {
      throw wrapDriveError_(e);
    }
  });
}

function isValidDriveFileId_(id) {
  return /^[a-zA-Z0-9_-]{10,120}$/.test(String(id || '').trim());
}

function isFileInFolder_(file, folderId) {
  if (!file || !folderId) return false;
  const parents = file.getParents();
  while (parents.hasNext()) {
    const p = parents.next();
    if (String(p.getId()) === String(folderId)) return true;
  }
  return false;
}

function sanitizeDriveFileName_(raw) {
  const cleaned = String(raw || 'file')
    .replace(/[\x00-\x1f\x7f]/g, '')
    .replace(/[\\/:*?"<>|]/g, '_')
    .trim();
  return (cleaned || 'file').slice(0, 140);
}

function detectAttachmentKind_(mimeType, name) {
  const m = String(mimeType || '').toLowerCase();
  const n = String(name || '').toLowerCase();
  if (m.startsWith('image/') || /\.(png|jpe?g|webp|gif|bmp|avif|heic)$/.test(n)) return 'image';
  if (m.startsWith('video/') || /\.(mp4|mov|webm|mkv|avi|m4v|3gp|ogv)$/.test(n)) return 'video';
  if (m.startsWith('audio/') || /\.(mp3|m4a|wav|ogg|flac|aac)$/.test(n)) return 'audio';
  if (m === 'application/pdf' || /\.pdf$/.test(n)) return 'pdf';
  if (/\.(zip|rar|7z|tar|gz)$/.test(n)) return 'archive';
  if (/\.(docx?|pptx?|xlsx?|csv|txt|md)$/.test(n) || m.includes('document') || m.includes('presentation') || m.includes('spreadsheet') || m.startsWith('text/')) return 'doc';
  return 'file';
}

function buildDriveAttachmentObj_(file, metaOverride) {
  const fid = String(file.getId());
  const name = sanitizeDriveFileName_((metaOverride && metaOverride.name) || file.getName() || 'file');
  const mimeType = String((metaOverride && metaOverride.mimeType) || file.getMimeType() || 'application/octet-stream').slice(0, 120);
  let size = 0;
  try { size = Number(file.getSize()) || 0; } catch (e) {}
  if (!size && metaOverride && Number(metaOverride.size) > 0) size = Number(metaOverride.size);
  const kind = detectAttachmentKind_(mimeType, name);
  return {
    fileId: fid,
    name,
    mimeType,
    size,
    kind,
    viewUrl: 'https://drive.google.com/file/d/' + fid + '/view',
    previewUrl: 'https://drive.google.com/file/d/' + fid + '/preview',
    downloadUrl: 'https://drive.google.com/uc?export=download&id=' + fid,
    thumbUrl: kind === 'image' ? ('https://drive.google.com/thumbnail?id=' + fid + '&sz=w1600') : '',
    uploadedAt: Date.now()
  };
}

function normalizeOwnerSpaceAttachments_(rawArr) {
  if (!Array.isArray(rawArr)) return [];
  const out = [];
  const seen = new Set();
  for (let i = 0; i < rawArr.length && out.length < 50; i++) {
    const a = rawArr[i];
    if (!a || typeof a !== 'object') continue;
    const fid = String(a.fileId || '').trim();
    if (!isValidDriveFileId_(fid) || seen.has(fid)) continue;
    seen.add(fid);
    const name = sanitizeDriveFileName_(a.name || 'file');
    const mimeType = String(a.mimeType || 'application/octet-stream').slice(0, 120);
    const kind = detectAttachmentKind_(mimeType, name);
    out.push({
      fileId: fid,
      name,
      mimeType,
      size: Math.max(0, Number(a.size) || 0),
      kind,
      viewUrl: 'https://drive.google.com/file/d/' + fid + '/view',
      previewUrl: 'https://drive.google.com/file/d/' + fid + '/preview',
      downloadUrl: 'https://drive.google.com/uc?export=download&id=' + fid,
      thumbUrl: kind === 'image' ? ('https://drive.google.com/thumbnail?id=' + fid + '&sz=w1600') : '',
      uploadedAt: Math.max(0, Number(a.uploadedAt) || Date.now())
    });
  }
  return out;
}

function sanitizeOwnerSpaceHtml_(raw) {
  let str = String(raw || '');
  let prev = '';
  while (str !== prev) {
    prev = str;
    str = str.replace(/<!--[\s\S]*?-->/g, '');
    str = str.replace(/<(script|style|noscript|noembed|xmp|iframe|object|embed|applet|form|base|meta|link|template|svg|math|video|audio)\b[^>]*>[\s\S]*?<\/\1\s*>/gi, '');
  }
  const ALLOWED_TAGS = new Set([
    'p', 'br', 'div', 'span', 'b', 'strong', 'i', 'em', 'u', 's', 'strike',
    'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'ul', 'ol', 'li', 'blockquote',
    'a', 'img', 'table', 'thead', 'tbody', 'tr', 'th', 'td', 'hr', 'code', 'pre', 'mark', 'sup', 'sub', 'font'
  ]);
  const ALLOWED_ATTRS = new Set(['href', 'src', 'alt', 'title', 'class', 'data-drive-id', 'colspan', 'rowspan', 'target', 'rel', 'loading', 'color', 'size', 'style']);
  const isSafeUrl = (u, allowDataImg) => {
    const clean = String(u || '')
      .replace(/&#x([0-9a-f]+);?/gi, (_, h) => String.fromCharCode(parseInt(h, 16) || 32))
      .replace(/&#([0-9]+);?/g, (_, d) => String.fromCharCode(parseInt(d, 10) || 32))
      .replace(/[\u0000-\u0020]+/g, '');
    if (!clean) return false;
    if (/^(javascript|vbscript):/i.test(clean)) return false;
    if (/^data:/i.test(clean)) return Boolean(allowDataImg && /^data:image\/(png|jpe?g|gif|webp);base64,/i.test(clean));
    if (/^(https?:\/\/|\.{0,2}\/|#)/i.test(clean)) return true;
    return !/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(clean);
  };
  return str.replace(/<\s*(\/?)\s*([a-zA-Z][a-zA-Z0-9-]*)\b([^>]*)>/g, (_, slash, rawTag, rawAttrs) => {
    const tag = rawTag.toLowerCase();
    if (!ALLOWED_TAGS.has(tag)) return '';
    if (slash) return (tag === 'br' || tag === 'hr' || tag === 'img') ? '' : `</${tag}>`;
    const keptAttrs = [];
    const attrRe = /([a-zA-Z_:][a-zA-Z0-9_.:-]*)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+)))?/g;
    let m;
    while ((m = attrRe.exec(rawAttrs || '')) !== null) {
      const aname = m[1].toLowerCase();
      if (!ALLOWED_ATTRS.has(aname) || aname.startsWith('on')) continue;
      const aval = m[2] !== undefined ? m[2] : (m[3] !== undefined ? m[3] : (m[4] !== undefined ? m[4] : ''));
      if (aname === 'href') {
        if (!isSafeUrl(aval, false)) continue;
      } else if (aname === 'src') {
        if (!isSafeUrl(aval, true)) continue;
      } else if (aname === 'data-drive-id') {
        if (!isValidDriveFileId_(aval)) continue;
      } else if (aname === 'size') {
        if (tag !== 'font' || !/^[1-7]$/.test(aval)) continue;
      } else if (aname === 'style') {
        const safeProps = [];
        aval.split(';').forEach(decl => {
          const idx = decl.indexOf(':');
          if (idx <= 0) return;
          const k = decl.slice(0, idx).trim().toLowerCase();
          const v = decl.slice(idx + 1).trim();
          if (['color', 'background-color', 'font-weight', 'font-style', 'font-size', 'text-align', 'text-decoration', 'text-decoration-line'].includes(k)
              && !/url\s*\(|expression\s*\(|@import|[<>]/i.test(v)) {
            safeProps.push(`${k}:${v}`);
          }
        });
        if (!safeProps.length) continue;
        keptAttrs.push(`style="${safeProps.join(';').replace(/"/g, '&quot;')}"`);
        continue;
      } else if (aname === 'colspan' || aname === 'rowspan') {
        if (!/^\d{1,2}$/.test(aval)) continue;
      } else if (aname === 'target') {
        keptAttrs.push('target="_blank"');
        continue;
      } else if (aname === 'rel') {
        keptAttrs.push('rel="noopener noreferrer"');
        continue;
      }
      keptAttrs.push(`${aname}="${String(aval).replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;').replace(/>/g, '&gt;')}"`);
    }
    if (tag === 'a') {
      if (!keptAttrs.some(x => x.startsWith('target='))) keptAttrs.push('target="_blank"');
      if (!keptAttrs.some(x => x.startsWith('rel='))) keptAttrs.push('rel="noopener noreferrer"');
    }
    return `<${tag}${keptAttrs.length ? ' ' + keptAttrs.join(' ') : ''}${(tag === 'br' || tag === 'hr' || tag === 'img') ? ' /' : ''}>`;
  });
}

function extractDriveFileIdsFromPost_(post) {
  const ids = new Set();
  const addId = (id) => {
    const clean = String(id || '').trim();
    if (isValidDriveFileId_(clean)) ids.add(clean);
  };
  const scanUrl = (url) => {
    const s = String(url || '').replace(/&amp;/gi, '&');
    if (!/drive\.google\.com|drive\.usercontent\.google\.com|docs\.google\.com|lh3\.googleusercontent\.com/i.test(s)) return;
    let m = s.match(/[?&]id=([a-zA-Z0-9_-]{10,120})/);
    if (m && m[1]) addId(m[1]);
    m = s.match(/\/d\/([a-zA-Z0-9_-]{10,120})/);
    if (m && m[1]) addId(m[1]);
  };
  if (post && Array.isArray(post.attachments)) {
    post.attachments.forEach(a => {
      if (a && a.fileId) addId(a.fileId);
    });
  }
  const content = String((post && post.content) || '').replace(/&amp;/gi, '&');
  const matches = content.match(/(?:https?:)?\/\/(?:drive\.google\.com|drive\.usercontent\.google\.com|docs\.google\.com|lh3\.googleusercontent\.com)\/[^\s"'<>)]+/gi) || [];
  matches.forEach(scanUrl);
  const attrMatches = content.match(/data-drive-id\s*=\s*["']([a-zA-Z0-9_-]{10,120})["']/gi) || [];
  attrMatches.forEach(am => {
    const m = am.match(/["']([a-zA-Z0-9_-]{10,120})["']/);
    if (m && m[1]) addId(m[1]);
  });
  return Array.from(ids);
}

function rowToOwnerSpacePostObj_(row, includeAudience) {
  const visibilityRaw = String(row[5] || 'owner_only');
  const visibility = ['owner_only', 'all_allowed', 'selected'].includes(visibilityRaw) ? visibilityRaw : 'owner_only';
  const obj = {
    itemId: String(row[0] || ''),
    title: String(row[1] || ''),
    content: String(row[2] || ''),
    category: String(row[3] || ''),
    pinned: String(row[4]).toUpperCase() === 'TRUE',
    visibility,
    attachments: normalizeOwnerSpaceAttachments_(safeParseJson_(row[7], [])),
    createdAt: Number(row[8]) || 0,
    updatedAt: Number(row[9]) || 0,
    createdBy: String(row[10] || '')
  };
  if (includeAudience) {
    obj.allowedUserIds = safeParseJson_(row[6], []).map(String);
  }
  return obj;
}

function listOwnerSpaceUserDirectory_(ss, includeFullEmail) {
  const rows = getSheetSafe_(ss, SHEET_NAMES.USERS).getDataRange().getValues();
  const users = [];
  for (let i = 1; i < rows.length; i++) {
    const u = rowToUserObj_(rows[i]);
    if (!u.userId) continue;
    const item = {
      userId: u.userId,
      emailMasked: maskEmail_(u.email),
      nickname: u.nickname,
      authProvider: u.authProvider,
      role: u.role,
      isPrimaryOwner: Boolean(u.isPrimaryOwner),
      lastLoginAt: Number(rows[i][10]) || 0
    };
    if (includeFullEmail) {
      item.email = u.email;
    }
    users.push(item);
  }
  users.sort((a, b) => (b.lastLoginAt || 0) - (a.lastLoginAt || 0));
  return users;
}

function trashOwnerSpaceFileIds_(ss, candidateIds) {
  const uniq = [];
  const seen = new Set();
  (candidateIds || []).forEach(id => {
    const clean = String(id || '').trim();
    if (isValidDriveFileId_(clean) && !seen.has(clean)) {
      seen.add(clean);
      uniq.push(clean);
    }
  });
  if (uniq.length === 0) return { trashedCount: 0, skippedCount: 0 };

  const cfg = loadOwnerSpaceConfig_(ss);
  const folderId = cfg.folderId || getPropCached_('OWNER_SPACE_FOLDER_ID') || '';
  if (!folderId) return { trashedCount: 0, skippedCount: uniq.length };

  const postRows = getSheetSafe_(ss, SHEET_NAMES.OWNER_SPACE_POSTS).getDataRange().getValues();
  const stillUsed = new Set();
  for (let i = 1; i < postRows.length; i++) {
    const p = rowToOwnerSpacePostObj_(postRows[i], false);
    extractDriveFileIdsFromPost_(p).forEach(fid => stillUsed.add(fid));
  }

  let trashedCount = 0;
  let skippedCount = 0;
  uniq.forEach(fid => {
    if (stillUsed.has(fid)) {
      skippedCount++;
      return;
    }
    try {
      const f = DriveApp.getFileById(fid);
      if (!isFileInFolder_(f, folderId)) {
        skippedCount++;
        return;
      }
      f.setTrashed(true);
      trashedCount++;
    } catch (e) {
      skippedCount++;
    }
  });
  return { trashedCount, skippedCount };
}

function handleOwnerSpaceGetState_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const access = resolveOwnerSpaceAccess_(body.token, ss);
  if (!access.isAllowed) {
    return {
      ok: false,
      code: 'FORBIDDEN',
      error: '此空間僅限版主與授權成員檢視'
    };
  }

  const postsSheet = getSheetSafe_(ss, SHEET_NAMES.OWNER_SPACE_POSTS);
  const rows = postsSheet.getDataRange().getValues();
  const posts = [];
  for (let i = 1; i < rows.length; i++) {
    const r = rows[i];
    if (!r[0]) continue;
    const item = rowToOwnerSpacePostObj_(r, access.isSpaceOwner);
    if (!access.isSpaceOwner) {
      if (item.visibility === 'owner_only') continue;
      if (item.visibility === 'selected') {
        const allowList = safeParseJson_(r[6], []).map(String);
        if (allowList.indexOf(access.uid) === -1) continue;
      }
    }
    posts.push(item);
  }
  posts.sort((a, b) => {
    const pinDiff = (b.pinned ? 1 : 0) - (a.pinned ? 1 : 0);
    if (pinDiff !== 0) return pinDiff;
    return (b.updatedAt || b.createdAt || 0) - (a.updatedAt || a.createdAt || 0);
  });

  const cfgOut = {
    spaceTitle: access.config.spaceTitle,
    spaceSubtitle: access.config.spaceSubtitle,
    categories: access.config.categories
  };
  const out = {
    ok: true,
    role: access.isPrimaryOwner ? 'primary_owner' : (access.isSpaceOwner ? 'space_owner' : 'viewer'),
    isPrimaryOwner: access.isPrimaryOwner,
    isSpaceOwner: access.isSpaceOwner,
    me: {
      userId: access.uid,
      nickname: access.nickname,
      email: access.email
    },
    config: cfgOut,
    posts
  };

  if (access.isSpaceOwner) {
    cfgOut.allowedUserIds = access.config.allowedUserIds;
    if (access.isPrimaryOwner) {
      cfgOut.spaceOwnerUserIds = access.config.spaceOwnerUserIds;
      cfgOut.folderId = access.config.folderId || '';
    }
    out.folderUrl = access.config.folderId
      ? ('https://drive.google.com/drive/folders/' + access.config.folderId)
      : '';
    out.totalPostCount = posts.length;
    out.users = listOwnerSpaceUserDirectory_(ss, access.isPrimaryOwner);
  }

  return out;
}

function handleOwnerSpaceSavePost_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const access = resolveOwnerSpaceAccess_(body.token, ss);
  if (!access.isSpaceOwner) {
    throw new Error('僅限版主可新增或編輯小空間內容');
  }
  const raw = body.post || {};
  const title = String(raw.title || '').trim().slice(0, 120);
  const content = sanitizeOwnerSpaceHtml_(raw.content || '');
  const category = String(raw.category || '').trim().slice(0, 24);
  const pinned = raw.pinned ? 'TRUE' : 'FALSE';
  const visInput = raw.visibility !== undefined ? String(raw.visibility) : 'all_allowed';
  if (!['owner_only', 'all_allowed', 'selected'].includes(visInput)) {
    throw new Error('無效的可見權限設定');
  }
  const visibility = visInput;
  const allowedUserIds = Array.isArray(raw.allowedUserIds)
    ? Array.from(new Set(raw.allowedUserIds.map(x => String(x || '').trim()).filter(Boolean))).slice(0, 500)
    : [];
  const attachments = normalizeOwnerSpaceAttachments_(raw.attachments);

  if (!title) throw new Error('請填寫標題');
  const plainCheck = content.replace(/<[^>]*>/g, '').replace(/&nbsp;/gi, ' ').trim();
  const hasInlineImg = /<img\b/i.test(content);
  if (!plainCheck && !hasInlineImg && attachments.length === 0) {
    throw new Error('請輸入內容文字，或至少上傳一張圖片／影片／檔案');
  }
  if (content.length > 45000) {
    throw new Error('內文長度超過試算表單格上限（45,000 字元），請精簡文字或改用附件上傳');
  }
  const attachmentsJson = JSON.stringify(attachments);
  if (attachmentsJson.length > 45000) {
    throw new Error('附件資料過長，請減少單篇附件數量');
  }

  return withLock_(() => {
    const sheet = getSheetSafe_(ss, SHEET_NAMES.OWNER_SPACE_POSTS);
    const now = Date.now();
    const editId = String(raw.itemId || '').trim();
    const existing = editId ? findRowByColumn_(sheet, 1, editId) : null;
    let removedFileIds = [];
    let itemId = '';
    let createdAt = now;
    let updatedAt = now;
    let createdBy = access.nickname || '版主';

    if (existing) {
      const prevPost = rowToOwnerSpacePostObj_(existing.values, true);
      const prevIds = extractDriveFileIdsFromPost_(prevPost);
      const nextIds = new Set(extractDriveFileIdsFromPost_({ content, attachments }));
      removedFileIds = prevIds.filter(fid => !nextIds.has(fid));

      itemId = prevPost.itemId;
      createdAt = prevPost.createdAt || now;
      updatedAt = now;
      createdBy = prevPost.createdBy || createdBy;
      const rowData = [
        itemId,
        safeCellStr_(title),
        safeCellStr_(content),
        safeCellStr_(category),
        pinned,
        visibility,
        JSON.stringify(allowedUserIds),
        attachmentsJson,
        createdAt,
        updatedAt,
        safeCellStr_(createdBy)
      ];
      sheet.getRange(existing.rowIndex, 1, 1, rowData.length).setValues([rowData]);
    } else {
      itemId = 'sp_' + now + '_' + Math.floor(Math.random() * 10000);
      const rowData = [
        itemId,
        safeCellStr_(title),
        safeCellStr_(content),
        safeCellStr_(category),
        pinned,
        visibility,
        JSON.stringify(allowedUserIds),
        attachmentsJson,
        createdAt,
        updatedAt,
        safeCellStr_(createdBy)
      ];
      sheet.appendRow(rowData);
    }

    if (removedFileIds.length > 0) {
      trashOwnerSpaceFileIds_(ss, removedFileIds);
    }

    return {
      ok: true,
      post: {
        itemId,
        title,
        content,
        category,
        pinned: pinned === 'TRUE',
        visibility,
        allowedUserIds,
        attachments,
        createdAt,
        updatedAt,
        createdBy
      }
    };
  });
}

function handleOwnerSpaceDeletePost_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const access = resolveOwnerSpaceAccess_(body.token, ss);
  if (!access.isSpaceOwner) {
    throw new Error('僅限版主可刪除小空間內容');
  }
  const itemId = String(body.itemId || '').trim();
  if (!itemId) throw new Error('缺少 itemId');

  return withLock_(() => {
    const sheet = getSheetSafe_(ss, SHEET_NAMES.OWNER_SPACE_POSTS);
    const existing = findRowByColumn_(sheet, 1, itemId);
    if (!existing) return { ok: true, trashedCount: 0 };
    const prevPost = rowToOwnerSpacePostObj_(existing.values, false);
    const candidateIds = extractDriveFileIdsFromPost_(prevPost);
    sheet.deleteRow(existing.rowIndex);
    const trashRes = trashOwnerSpaceFileIds_(ss, candidateIds);
    return { ok: true, trashedCount: trashRes.trashedCount };
  });
}

function handleOwnerSpaceSaveConfig_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const access = resolveOwnerSpaceAccess_(body.token, ss);
  if (!access.isSpaceOwner) {
    throw new Error('僅限版主可修改小空間權限與設定');
  }
  const patch = body.config || {};

  return withLock_(() => {
    const cur = loadOwnerSpaceConfig_(ss);
    const next = Object.assign({}, cur);
    if (patch.spaceTitle !== undefined) next.spaceTitle = patch.spaceTitle;
    if (patch.spaceSubtitle !== undefined) next.spaceSubtitle = patch.spaceSubtitle;
    if (Array.isArray(patch.categories)) next.categories = patch.categories;
    if (Array.isArray(patch.allowedUserIds)) next.allowedUserIds = patch.allowedUserIds;

    // 只有透過 admin.html 總管密碼驗證的 primary owner 可以增減版主綁定帳號與資料夾 ID
    if (patch.spaceOwnerUserIds !== undefined) {
      if (!access.isPrimaryOwner) {
        throw new Error('僅總管理員（admin.html 主密碼登入）可修改「版主綁定帳號」');
      }
      next.spaceOwnerUserIds = Array.isArray(patch.spaceOwnerUserIds) ? patch.spaceOwnerUserIds : [];
    }
    if (patch.folderId !== undefined) {
      if (!access.isPrimaryOwner) {
        throw new Error('僅總管理員（admin.html 主密碼登入）可變更雲端硬碟資料夾 ID');
      }
      const fid = String(patch.folderId || '').trim();
      if (fid) {
        if (!isValidDriveFileId_(fid)) throw new Error('Google 雲端硬碟資料夾 ID 格式不正確');
        try {
          const f = DriveApp.getFolderById(fid);
          if (!f || f.isTrashed()) throw new Error('找不到該資料夾或已在垃圾桶');
        } catch (e) {
          throw wrapDriveError_(e);
        }
      }
      next.folderId = fid;
    }

    const saved = saveOwnerSpaceConfigObj_(ss, next);
    const outCfg = {
      spaceTitle: saved.spaceTitle,
      spaceSubtitle: saved.spaceSubtitle,
      categories: saved.categories,
      allowedUserIds: saved.allowedUserIds
    };
    if (access.isPrimaryOwner) {
      outCfg.spaceOwnerUserIds = saved.spaceOwnerUserIds;
      outCfg.folderId = saved.folderId;
    }
    return {
      ok: true,
      config: outCfg,
      folderUrl: saved.folderId ? ('https://drive.google.com/drive/folders/' + saved.folderId) : ''
    };
  });
}

function handleOwnerSpaceUploadSmallFile_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const access = resolveOwnerSpaceAccess_(body.token, ss);
  if (!access.isSpaceOwner) {
    throw new Error('僅限版主可上傳檔案');
  }
  const base64 = String(body.base64 || '').replace(/\s+/g, '');
  if (!base64 || base64.length > OWNER_SPACE_MAX_SMALL_FILE_B64) {
    throw new Error('檔案資料無效或超過小檔直傳上限（約 4.5 MB），大檔案與影片請使用斷點續傳模式');
  }
  const safeName = sanitizeDriveFileName_(body.fileName || 'upload');
  const mimeType = String(body.mimeType || 'application/octet-stream').trim().slice(0, 120) || 'application/octet-stream';

  try {
    const cfg = loadOwnerSpaceConfig_(ss);
    const folder = getOrCreateOwnerSpaceFolder_(ss, cfg);
    const bytes = Utilities.base64Decode(base64);
    const blob = Utilities.newBlob(bytes, mimeType, safeName);
    const file = folder.createFile(blob);
    file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.VIEW);
    return {
      ok: true,
      file: buildDriveAttachmentObj_(file, { name: safeName, mimeType, size: bytes.length })
    };
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

function handleOwnerSpaceInitUpload_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const access = resolveOwnerSpaceAccess_(body.token, ss);
  if (!access.isSpaceOwner) {
    throw new Error('僅限版主可上傳檔案');
  }
  const safeName = sanitizeDriveFileName_(body.fileName || 'upload');
  const mimeType = String(body.mimeType || 'application/octet-stream').trim().slice(0, 120) || 'application/octet-stream';
  const fileSize = Math.floor(Number(body.fileSize) || 0);
  if (fileSize <= 0) throw new Error('無法上傳空檔案（0 位元組）');
  if (fileSize > OWNER_SPACE_MAX_FILE_BYTES) {
    throw new Error('單檔大小超過 2 GB 安全上限');
  }

  const reqMode = String(body.mode || 'direct');
  const reqOrigin = String(body.origin || '').trim();
  const safeOrigin = (reqMode !== 'proxy' && OWNER_SPACE_ALLOWED_ORIGINS.indexOf(reqOrigin) !== -1) ? reqOrigin : '';

  try {
    const cfg = loadOwnerSpaceConfig_(ss);
    const folder = getOrCreateOwnerSpaceFolder_(ss, cfg);
    const folderId = folder.getId();

    const initHeaders = {
      'Authorization': 'Bearer ' + ScriptApp.getOAuthToken(),
      'Content-Type': 'application/json; charset=UTF-8',
      'X-Upload-Content-Type': mimeType,
      'X-Upload-Content-Length': String(fileSize)
    };
    if (safeOrigin) initHeaders['Origin'] = safeOrigin;

    const initRes = UrlFetchApp.fetch(
      'https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id,name,mimeType,size',
      {
        method: 'post',
        headers: initHeaders,
        payload: JSON.stringify({
          name: safeName,
          parents: [folderId]
        }),
        muteHttpExceptions: true
      }
    );

    const code = initRes.getResponseCode();
    if (code < 200 || code >= 300) {
      throw new Error('無法建立 Google 雲端硬碟上傳通道（HTTP ' + code + '）：' + initRes.getContentText().slice(0, 300));
    }
    const headers = initRes.getHeaders();
    const uploadUrl = String(headers['Location'] || headers['location'] || '').trim();
    if (!uploadUrl || !/^https:\/\/www\.googleapis\.com\/upload\/drive\/v3\/files\?uploadType=resumable(&|$)/.test(uploadUrl)) {
      throw new Error('Google 雲端硬碟未回傳有效上傳網址');
    }

    return {
      ok: true,
      uploadUrl,
      folderId,
      originBound: Boolean(safeOrigin)
    };
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

function handleOwnerSpaceUploadChunk_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const access = resolveOwnerSpaceAccess_(body.token, ss);
  if (!access.isSpaceOwner) {
    throw new Error('僅限版主可上傳檔案');
  }
  const uploadUrl = String(body.uploadUrl || '').trim();
  if (!/^https:\/\/www\.googleapis\.com\/upload\/drive\/v3\/files\?uploadType=resumable(&|$)/.test(uploadUrl)) {
    throw new Error('無效的上傳通道網址');
  }
  const chunkBase64 = String(body.chunkBase64 || '').replace(/\s+/g, '');
  if (!chunkBase64 || chunkBase64.length > OWNER_SPACE_MAX_CHUNK_B64) {
    throw new Error('分片資料無效或超過單片大小上限');
  }
  const contentRange = String(body.contentRange || '').trim();
  const crMatch = contentRange.match(/^bytes (\d+)-(\d+)\/(\d+)$/);
  if (!crMatch) {
    throw new Error('分片範圍標頭格式錯誤');
  }
  const crStart = Number(crMatch[1]);
  const crEnd = Number(crMatch[2]);
  const crTotal = Number(crMatch[3]);
  if (!Number.isSafeInteger(crStart) || !Number.isSafeInteger(crEnd) || !Number.isSafeInteger(crTotal)
      || crStart < 0 || crEnd < crStart || crEnd >= crTotal || crTotal > OWNER_SPACE_MAX_FILE_BYTES) {
    throw new Error('分片範圍數值無效或超過檔案大小上限');
  }
  const contentType = String(body.contentType || 'application/octet-stream').replace(/[\r\n]/g, '').trim().slice(0, 120) || 'application/octet-stream';

  try {
    const bytes = Utilities.base64Decode(chunkBase64);
    if (bytes.length !== (crEnd - crStart + 1)) {
      throw new Error('分片資料長度與 Content-Range 不符');
    }
    const putRes = UrlFetchApp.fetch(uploadUrl, {
      method: 'put',
      contentType,
      headers: { 'Content-Range': contentRange },
      payload: bytes,
      followRedirects: false,
      muteHttpExceptions: true
    });
    const code = putRes.getResponseCode();
    if (code === 308) {
      const hdrs = putRes.getHeaders();
      return {
        ok: true,
        status: 308,
        range: String(hdrs['Range'] || hdrs['range'] || '')
      };
    }
    if (code === 200 || code === 201) {
      const meta = safeParseJson_(putRes.getContentText(), {});
      if (!meta || !isValidDriveFileId_(meta.id)) {
        throw new Error('上傳完成但未取得檔案 ID');
      }
      const cfg = loadOwnerSpaceConfig_(ss);
      const folder = getOrCreateOwnerSpaceFolder_(ss, cfg);
      const file = DriveApp.getFileById(String(meta.id));
      if (!isFileInFolder_(file, folder.getId())) {
        throw new Error('安全驗證失敗：檔案不在版主小空間資料夾內');
      }
      file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.VIEW);
      return {
        ok: true,
        status: code,
        file: buildDriveAttachmentObj_(file, {
          name: body.fileName || meta.name,
          mimeType: body.contentType ? contentType : (meta.mimeType || contentType),
          size: Number(meta.size) || Number(body.fileSize) || 0
        })
      };
    }
    throw new Error('雲端硬碟分片上傳失敗（HTTP ' + code + '）：' + putRes.getContentText().slice(0, 300));
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

function handleOwnerSpaceFinalizeUpload_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const access = resolveOwnerSpaceAccess_(body.token, ss);
  if (!access.isSpaceOwner) {
    throw new Error('僅限版主可完成檔案上傳');
  }
  const fileId = String(body.fileId || '').trim();
  if (!isValidDriveFileId_(fileId)) {
    throw new Error('無效的雲端硬碟檔案 ID');
  }
  try {
    const cfg = loadOwnerSpaceConfig_(ss);
    const folder = getOrCreateOwnerSpaceFolder_(ss, cfg);
    const file = DriveApp.getFileById(fileId);
    if (file.isTrashed()) {
      throw new Error('檔案已被移至垃圾桶');
    }
    if (!isFileInFolder_(file, folder.getId())) {
      throw new Error('安全驗證失敗：此檔案不屬於版主小空間資料夾');
    }
    file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.VIEW);
    return {
      ok: true,
      file: buildDriveAttachmentObj_(file, {
        name: body.fileName,
        mimeType: body.mimeType,
        size: body.fileSize
      })
    };
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

function handleOwnerSpaceTrashFiles_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const access = resolveOwnerSpaceAccess_(body.token, ss);
  if (!access.isSpaceOwner) {
    throw new Error('僅限版主可刪除檔案');
  }
  const fileIds = Array.isArray(body.fileIds) ? body.fileIds.slice(0, 50) : [];
  try {
    const res = withLock_(() => trashOwnerSpaceFileIds_(ss, fileIds));
    return { ok: true, trashedCount: res.trashedCount, skippedCount: res.skippedCount };
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

// ================= 9. Android App 雲端自動存檔（Google Drive）＋便利貼每人 1 GB 上限 =================

const APP_CLOUD_ROOT_FOLDER_NAME = 'HYJ_App_雲端存檔';
const APP_CLOUD_STATE_FILENAME = 'state.json';
const APP_CLOUD_PREV_FILENAME = 'state.prev.json';
const APP_CLOUD_NOTES_DIRNAME = 'notes';
const APP_CLOUD_MAX_STATE_CHARS = 3 * 1024 * 1024;          // 3 MB 加密狀態上限（純文字與設定）
const APP_CLOUD_MAX_IMAGE_BYTES = 8 * 1024 * 1024;          // 單張便利貼附圖上限 8 MB
const APP_CLOUD_NOTE_QUOTA_BYTES = 1024 * 1024 * 1024;      // 便利貼雲端空間每人上限 1 GB
const APP_CLOUD_NOTE_IMG_RE = /^note_[0-9_]{1,55}\.jpg$/;

/**
 * 【選用初始化】預先在 Google 雲端硬碟建立「HYJ_App_雲端存檔」資料夾並驗證 Drive 權限
 */
function setupAppCloudStorage() {
  const folder = withLock_(() => getOrCreateAppCloudRootFolderLocked_(true));
  return {
    ok: true,
    folderId: folder.getId(),
    folderName: folder.getName(),
    noteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES
  };
}

function sanitizeAppCloudUid_(uid) {
  const clean = String(uid || '').trim().replace(/[^A-Za-z0-9_-]/g, '_').slice(0, 64);
  if (!clean) throw new Error('無效的使用者識別碼');
  return 'user_' + clean;
}

function findExistingAppCloudRootFolder_() {
  const cachedId = getPropCached_('APP_CLOUD_FOLDER_ID') || '';
  if (cachedId && isValidDriveFileId_(cachedId)) {
    try {
      const f = DriveApp.getFolderById(cachedId);
      if (f && !f.isTrashed()) return f;
    } catch (e) {
      if (/permission|auth|scope/i.test(String((e && e.message) || e))) {
        throw wrapDriveError_(e);
      }
    }
  }
  try {
    const iter = DriveApp.getFoldersByName(APP_CLOUD_ROOT_FOLDER_NAME);
    while (iter.hasNext()) {
      const candidate = iter.next();
      if (candidate && !candidate.isTrashed()) {
        const cid = candidate.getId();
        PropertiesService.getScriptProperties().setProperty('APP_CLOUD_FOLDER_ID', cid);
        MEMO_PROPS_.APP_CLOUD_FOLDER_ID = cid;
        return candidate;
      }
    }
  } catch (e) {
    throw wrapDriveError_(e);
  }
  return null;
}

/** 必須在呼叫端已持有 withLock_() 時呼叫（createIfMissing=true） */
function getOrCreateAppCloudRootFolderLocked_(createIfMissing) {
  const existing = findExistingAppCloudRootFolder_();
  if (existing || !createIfMissing) return existing;
  try {
    const created = DriveApp.createFolder(APP_CLOUD_ROOT_FOLDER_NAME);
    const fid = created.getId();
    PropertiesService.getScriptProperties().setProperty('APP_CLOUD_FOLDER_ID', fid);
    MEMO_PROPS_.APP_CLOUD_FOLDER_ID = fid;
    return created;
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

function findChildFolderByName_(parentFolder, name) {
  if (!parentFolder) return null;
  const iter = parentFolder.getFoldersByName(name);
  while (iter.hasNext()) {
    const f = iter.next();
    if (f && !f.isTrashed()) return f;
  }
  return null;
}

/** createIfMissing=true 時必須由呼叫端持有 withLock_() */
function getOrCreateAppCloudUserFolder_(uid, createIfMissing) {
  const root = createIfMissing
    ? getOrCreateAppCloudRootFolderLocked_(true)
    : findExistingAppCloudRootFolder_();
  if (!root) return null;
  const folderName = sanitizeAppCloudUid_(uid);
  const existing = findChildFolderByName_(root, folderName);
  if (existing || !createIfMissing) return existing;
  return root.createFolder(folderName);
}

/** createIfMissing=true 時必須由呼叫端持有 withLock_() */
function getOrCreateAppCloudNotesFolder_(userFolder, createIfMissing) {
  if (!userFolder) return null;
  const existing = findChildFolderByName_(userFolder, APP_CLOUD_NOTES_DIRNAME);
  if (existing || !createIfMissing) return existing;
  return userFolder.createFolder(APP_CLOUD_NOTES_DIRNAME);
}

function findNewestFileByName_(folder, fileName) {
  if (!folder) return null;
  const iter = folder.getFilesByName(fileName);
  let best = null;
  let bestTime = -1;
  while (iter.hasNext()) {
    const f = iter.next();
    if (!f || f.isTrashed()) continue;
    const t = f.getLastUpdated() ? f.getLastUpdated().getTime() : 0;
    if (!best || t >= bestTime) {
      best = f;
      bestTime = t;
    }
  }
  return best;
}

function writeTextFileInFolder_(folder, fileName, text) {
  const existing = findNewestFileByName_(folder, fileName);
  if (existing) {
    existing.setContent(text);
    return existing;
  }
  return folder.createFile(fileName, text, MimeType.PLAIN_TEXT);
}

function listUserNoteImagesStats_(notesFolder) {
  const items = [];
  let totalBytes = 0;
  if (!notesFolder) {
    return { items, totalBytes: 0 };
  }
  const seen = {};
  const iter = notesFolder.getFiles();
  while (iter.hasNext()) {
    const f = iter.next();
    if (!f || f.isTrashed()) continue;
    const name = String(f.getName() || '').trim();
    if (!APP_CLOUD_NOTE_IMG_RE.test(name)) continue;
    const size = Math.max(0, Number(f.getSize()) || 0);
    const updatedAt = f.getLastUpdated() ? f.getLastUpdated().getTime() : 0;
    if (seen[name]) {
      if (updatedAt > seen[name].updatedAt) {
        totalBytes -= seen[name].size;
        seen[name] = { name, size, updatedAt };
        totalBytes += size;
      }
      continue;
    }
    seen[name] = { name, size, updatedAt };
    totalBytes += size;
  }
  Object.keys(seen).sort().forEach(k => items.push(seen[k]));
  return { items, totalBytes };
}

function readAppCloudStateObj_(userFolder) {
  const file = findNewestFileByName_(userFolder, APP_CLOUD_STATE_FILENAME);
  if (!file) return null;
  try {
    const raw = file.getBlob().getDataAsString('UTF-8');
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === 'object' ? parsed : null;
  } catch (e) {
    return null;
  }
}

function parseSheetBool_(val) {
  if (val === true) return true;
  if (val === false || val === null || val === undefined) return false;
  const s = String(val).trim().toLowerCase();
  return s === 'true' || s === '1' || s === 'yes' || s === 'y' || s === '是' || s === '套用';
}

function getAppCloudSheet_(ss, createIfMissing) {
  if (!ss) return null;
  const schemas = getSchemaMap_();
  const cols = schemas[SHEET_NAMES.APP_CLOUD_DATA];
  const existing = ss.getSheetByName(SHEET_NAMES.APP_CLOUD_DATA);
  if (existing) {
    if (createIfMissing && existing.getLastColumn() < cols.length) {
      return ensureSheetSchema_(ss, SHEET_NAMES.APP_CLOUD_DATA, cols);
    }
    return existing;
  }
  if (!createIfMissing) return null;
  return ensureSheetSchema_(ss, SHEET_NAMES.APP_CLOUD_DATA, cols);
}

function safeSheetJsonCell_(raw) {
  const s = String(raw === undefined || raw === null ? '' : raw);
  if (s.length <= 48000) return s;
  return s.slice(0, 47960) + '...[超出試算表單格上限，完整內容存於 Drive state.json]';
}

function normalizeSheetFieldStr_(raw) {
  const s = String(raw === undefined || raw === null ? '' : raw).trim();
  if (!s) return '';
  if (s.toUpperCase() === 'ALL') return 'ALL';
  try {
    const parsed = JSON.parse(s);
    if (Array.isArray(parsed)) {
      const sorted = parsed.map(x => String(x)).sort();
      return JSON.stringify(sorted);
    }
    if (parsed && typeof parsed === 'object') {
      const out = {};
      Object.keys(parsed).sort().forEach(k => { out[k] = parsed[k]; });
      return JSON.stringify(out);
    }
  } catch (ignored) {}
  return s;
}

function formatTaiwanTime_(ms) {
  const t = Number(ms) || Date.now();
  try {
    return Utilities.formatDate(new Date(t), 'Asia/Taipei', 'yyyy-MM-dd HH:mm:ss');
  } catch (e) {
    return new Date(t).toISOString();
  }
}

function readAppCloudSheetOverride_(ss, uid, lastSyncedSummary) {
  try {
    const sheet = getAppCloudSheet_(ss, false);
    if (!sheet) return null;
    const row = findRowByColumn_(sheet, 1, uid);
    if (!row || !row.values) return null;
    const v = row.values;

    const parseStrictInt = (raw, fallback, minVal, maxVal) => {
      if (raw === '' || raw === null || raw === undefined) return { valid: false, value: fallback };
      const s = String(raw).trim();
      if (!s || !/^-?\d+(?:\.\d+)?$/.test(s)) return { valid: false, value: fallback };
      const n = Number(s);
      if (!Number.isFinite(n)) return { valid: false, value: fallback };
      return { valid: true, value: Math.max(minVal, Math.min(maxVal, Math.round(n))) };
    };
    const isTruncatedMarker = (s) => s.indexOf('超出試算表單格上限') !== -1;

    const base = lastSyncedSummary && typeof lastSyncedSummary === 'object' ? lastSyncedSummary : null;
    const baseName = base ? String(base.petName || 'EE 電寶').trim() : 'EE 電寶';
    const baseLevel = base ? Math.max(1, Math.min(15, Math.round(Number(base.petLevel) || 1))) : 1;
    const baseExp = base ? Math.max(0, Math.round(Number(base.petExp) || 0)) : 0;
    const baseCoins = base ? Math.max(0, Math.round(Number(base.coins) || 0)) : 0;
    const baseCandy = base ? Math.max(0, Math.round(Number(base.freeCandyCount) || 0)) : 0;
    const baseKills = base ? Math.max(0, Math.round(Number(base.bossTotalKills) || 0)) : 0;

    const explicitFlag = parseSheetBool_(v[14]);
    const petName = String(v[3] || '').trim().slice(0, 24);
    const pLv = parseStrictInt(v[4], baseLevel, 1, 15);
    const pExp = parseStrictInt(v[5], baseExp, 0, 99999999);
    const pCoins = parseStrictInt(v[6], baseCoins, 0, 999999);
    const pCandy = parseStrictInt(v[7], baseCandy, 0, 9999);
    const pKills = parseStrictInt(v[8], baseKills, 0, 99999);
    const petLevel = pLv.value;
    const petExp = pExp.value;
    const coins = pCoins.value;
    const freeCandyCount = pCandy.value;
    const bossTotalKills = pKills.value;

    // Extended editable columns (cols 16..21 -> indices 15..20)
    const hasExtendedCols = v.length >= 21;
    const pTickets = hasExtendedCols ? parseStrictInt(v[15], -1, 0, 9999) : { valid: false, value: -1 };
    const hasTicketsCell = pTickets.valid;
    const gachaTickets = pTickets.value;
    const unlockedBadgesRaw = hasExtendedCols ? String(v[16] || '').trim() : '';
    const unlockedLootRaw = hasExtendedCols ? String(v[17] || '').trim() : '';
    const unlockedSkinsRaw = hasExtendedCols ? String(v[18] || '').trim() : '';
    const pDecor = hasExtendedCols ? parseStrictInt(v[19], -1, 0, 63) : { valid: false, value: -1 };
    const hasDecorCell = pDecor.valid;
    const ownedDecorMask = pDecor.value;
    const petAppearanceRaw = hasExtendedCols ? String(v[20] || '').trim() : '';

    let diffDetected = false;
    let petLevelChanged = false;
    let petExpChanged = false;
    if (base && base.petExp !== undefined && base.coins !== undefined) {
      petLevelChanged = pLv.valid && (petLevel !== baseLevel);
      petExpChanged = pExp.valid && (petExp !== baseExp);
      diffDetected = (petName !== baseName)
        || petLevelChanged
        || petExpChanged
        || (pCoins.valid && coins !== baseCoins)
        || (pCandy.valid && freeCandyCount !== baseCandy)
        || (pKills.valid && bossTotalKills !== baseKills);

      // Only diff extended cols when the row was previously written with v2 schema (prevents blank/truncated cells from wiping)
      if (base.sheetSchemaV2 && hasExtendedCols) {
        if (hasTicketsCell && gachaTickets !== Math.max(0, Math.round(Number(base.gachaTickets) || 0))) {
          diffDetected = true;
        }
        if (unlockedBadgesRaw && !isTruncatedMarker(unlockedBadgesRaw)
            && normalizeSheetFieldStr_(unlockedBadgesRaw) !== normalizeSheetFieldStr_(base.unlockedBadgesJson || '[]')) {
          diffDetected = true;
        }
        if (unlockedLootRaw && !isTruncatedMarker(unlockedLootRaw)
            && normalizeSheetFieldStr_(unlockedLootRaw) !== normalizeSheetFieldStr_(base.unlockedLootJson || '[]')) {
          diffDetected = true;
        }
        if (unlockedSkinsRaw && !isTruncatedMarker(unlockedSkinsRaw)
            && normalizeSheetFieldStr_(unlockedSkinsRaw) !== normalizeSheetFieldStr_(base.unlockedWidgetSkinsJson || '[0]')) {
          diffDetected = true;
        }
        if (hasDecorCell && ownedDecorMask !== Math.max(0, Math.round(Number(base.ownedDecorMask) || 0))) {
          diffDetected = true;
        }
        if (petAppearanceRaw && !isTruncatedMarker(petAppearanceRaw)
            && normalizeSheetFieldStr_(petAppearanceRaw) !== normalizeSheetFieldStr_(base.petAppearanceJson || '{}')) {
          diffDetected = true;
        }
      }
    }

    if (!explicitFlag && !diffDetected) return null;

    const overrideId = [
      uid, petName, petLevel, petExp, coins, freeCandyCount, bossTotalKills,
      gachaTickets, unlockedBadgesRaw, unlockedLootRaw, unlockedSkinsRaw, ownedDecorMask, petAppearanceRaw
    ].join('|');

    return {
      rowIndex: row.rowIndex,
      overrideId,
      petName,
      petLevel,
      petExp,
      coins,
      freeCandyCount,
      bossTotalKills,
      petLevelChanged,
      petExpChanged,
      gachaTickets,
      unlockedBadgesJson: unlockedBadgesRaw,
      unlockedLootJson: unlockedLootRaw,
      unlockedWidgetSkinsJson: unlockedSkinsRaw,
      ownedDecorMask,
      petAppearanceJson: petAppearanceRaw
    };
  } catch (e) {
    return null;
  }
}

function upsertAppCloudSheetRow_(ss, uid, accountLabel, revision, summary, noteUsedBytes, updatedAtMs) {
  try {
    const sheet = getAppCloudSheet_(ss, true);
    if (!sheet) return;
    const s = summary && typeof summary === 'object' ? summary : {};
    const usedMb = Math.round(((Math.max(0, Number(noteUsedBytes) || 0)) / (1024 * 1024)) * 100) / 100;
    const rowData = [
      String(uid || ''),
      safeCellStr_(String(accountLabel || '')),
      Math.max(0, Number(revision) || 0),
      safeCellStr_(String(s.petName || 'EE 電寶')),
      Math.max(1, Number(s.petLevel) || 1),
      Math.max(0, Number(s.petExp) || 0),
      Math.max(0, Number(s.coins) || 0),
      Math.max(0, Number(s.freeCandyCount) || 0),
      Math.max(0, Number(s.bossTotalKills) || 0),
      Math.max(0, Number(s.unlockedLootCount) || 0),
      Math.max(0, Number(s.unlockedBadgeCount) || 0),
      Math.max(0, Number(s.noteCount) || 0),
      usedMb,
      formatTaiwanTime_(updatedAtMs),
      false,
      Math.max(0, Number(s.gachaTickets) || 0),
      safeSheetJsonCell_(s.unlockedBadgesJson || '[]'),
      safeSheetJsonCell_(s.unlockedLootJson || '[]'),
      safeSheetJsonCell_(s.unlockedWidgetSkinsJson || '[0]'),
      Math.max(0, Number(s.ownedDecorMask) || 0),
      safeSheetJsonCell_(s.petAppearanceJson || '{}'),
      safeSheetJsonCell_(s.countdownsJson || '[]'),
      safeSheetJsonCell_(s.checklistJson || '[]'),
      safeSheetJsonCell_(s.examScheduleJson || '[]'),
      safeSheetJsonCell_(s.weeklyTimetableJson || '[]'),
      safeSheetJsonCell_(s.stickyNotesJson || '[]'),
      safeSheetJsonCell_(s.remindersJson || '[]')
    ];
    const existing = findRowByColumn_(sheet, 1, uid);
    if (existing) {
      sheet.getRange(existing.rowIndex, 1, 1, rowData.length).setValues([rowData]);
    } else {
      sheet.appendRow(rowData);
    }
  } catch (ignoredSheetErr) {}
}

function handleAppCloudLoad_(body) {
  const session = verifyToken_(body.token);
  const lightweight = Boolean(body.lightweight);
  const knownRevision = Number(body.knownRevision);
  try {
    let ss = null;
    try {
      ss = SpreadsheetApp.getActiveSpreadsheet();
    } catch (ignoredSs) {}

    const userFolder = getOrCreateAppCloudUserFolder_(session.uid, false);
    if (!userFolder) {
      const pendingOverride = readAppCloudSheetOverride_(ss, session.uid, null);
      return {
        ok: true,
        accountId: session.uid,
        exists: false,
        unchanged: false,
        revision: 0,
        updatedAt: 0,
        appVersion: '',
        summary: {},
        encryptedState: '',
        stateHash: '',
        noteImages: [],
        noteUsedBytes: 0,
        noteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES,
        serverOverrides: pendingOverride,
        needsSheetSchemaUpgrade: false
      };
    }

    const stateObj = readAppCloudStateObj_(userFolder);
    const serverRev = stateObj && stateObj.encryptedState ? Math.max(1, Number(stateObj.revision) || 1) : 0;
    const pendingOverride = readAppCloudSheetOverride_(ss, session.uid, stateObj ? stateObj.summary : null);
    const needsSheetSchemaUpgrade = Boolean(stateObj && stateObj.encryptedState && (!stateObj.summary || !stateObj.summary.sheetSchemaV2));

    // 若使用者先前版本已上傳過 state.json 但 AppCloudData 尚未有該列，自動補齊顯示於試算表
    if (stateObj && stateObj.encryptedState && ss) {
      try {
        const sheet = getAppCloudSheet_(ss, false);
        const hasRow = sheet ? Boolean(findRowByColumn_(sheet, 1, session.uid)) : false;
        if (!hasRow) {
          const notesFolderForBackfill = getOrCreateAppCloudNotesFolder_(userFolder, false);
          const statsForBackfill = listUserNoteImagesStats_(notesFolderForBackfill);
          const noteTextBytesForBackfill = Math.max(0, Number(stateObj.noteTextBytes) || 0);
          withLock_(() => {
            const latestSheet = getAppCloudSheet_(ss, true);
            if (latestSheet && !findRowByColumn_(latestSheet, 1, session.uid)) {
              upsertAppCloudSheetRow_(
                ss,
                session.uid,
                stateObj.accountLabel || '',
                serverRev,
                stateObj.summary || {},
                statsForBackfill.totalBytes + noteTextBytesForBackfill,
                stateObj.updatedAt || Date.now()
              );
            }
          });
        }
      } catch (ignoredBackfillErr) {}
    }

    // 輕量前景輪詢：若版本未變、試算表沒有任何修改、且已升級至完整 27 欄，直接回傳精簡回應
    if (lightweight && !pendingOverride && !needsSheetSchemaUpgrade && serverRev > 0 && isFinite(knownRevision) && knownRevision >= serverRev) {
      return {
        ok: true,
        accountId: session.uid,
        exists: true,
        unchanged: true,
        revision: serverRev,
        updatedAt: Math.max(0, Number(stateObj.updatedAt) || 0),
        serverOverrides: null,
        needsSheetSchemaUpgrade: false
      };
    }

    const notesFolder = getOrCreateAppCloudNotesFolder_(userFolder, false);
    const noteStats = listUserNoteImagesStats_(notesFolder);
    const noteTextBytes = stateObj ? Math.max(0, Number(stateObj.noteTextBytes) || 0) : 0;

    if (!stateObj || !stateObj.encryptedState) {
      return {
        ok: true,
        accountId: session.uid,
        exists: false,
        unchanged: false,
        revision: 0,
        updatedAt: 0,
        appVersion: '',
        summary: {},
        encryptedState: '',
        stateHash: '',
        noteImages: noteStats.items,
        noteUsedBytes: noteStats.totalBytes + noteTextBytes,
        noteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES,
        serverOverrides: pendingOverride,
        needsSheetSchemaUpgrade: false
      };
    }

    return {
      ok: true,
      accountId: session.uid,
      exists: true,
      unchanged: false,
      revision: serverRev,
      updatedAt: Math.max(0, Number(stateObj.updatedAt) || 0),
      appVersion: String(stateObj.appVersion || ''),
      summary: stateObj.summary && typeof stateObj.summary === 'object' ? stateObj.summary : {},
      encryptedState: String(stateObj.encryptedState || ''),
      stateHash: String(stateObj.stateHash || ''),
      noteImages: noteStats.items,
      noteUsedBytes: noteStats.totalBytes + noteTextBytes,
      noteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES,
      serverOverrides: pendingOverride,
      needsSheetSchemaUpgrade
    };
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

function handleAppCloudSave_(body) {
  const session = verifyToken_(body.token);
  const encryptedState = String(body.encryptedState || '').trim();
  if (!encryptedState) {
    throw new Error('缺少欲上傳的雲端存檔資料');
  }
  if (encryptedState.length > APP_CLOUD_MAX_STATE_CHARS) {
    throw new Error('雲端存檔內容超出安全大小上限');
  }

  const baseRevision = Number(body.baseRevision);
  const forceOverwrite = Boolean(body.forceOverwrite);
  const appliedOverrideId = String(body.appliedOverrideId || '').trim();
  const stateHash = String(body.stateHash || '').trim().slice(0, 128);
  const appVersion = String(body.appVersion || '').trim().slice(0, 32);
  const accountLabel = String(body.accountLabel || '').trim().slice(0, 100);
  const noteTextBytes = Math.max(0, Math.min(APP_CLOUD_MAX_STATE_CHARS, Number(body.noteTextBytes) || 0));
  const summary = body.summary && typeof body.summary === 'object' ? body.summary : {};

  try {
    return withLock_(() => {
      let ss = null;
      try {
        ss = SpreadsheetApp.getActiveSpreadsheet();
      } catch (ignoredSs) {}

      const userFolder = getOrCreateAppCloudUserFolder_(session.uid, true);
      const notesFolder = getOrCreateAppCloudNotesFolder_(userFolder, false);
      const noteStats = listUserNoteImagesStats_(notesFolder);
      const existingObj = readAppCloudStateObj_(userFolder);
      const currentRevision = existingObj ? Math.max(0, Number(existingObj.revision) || 0) : 0;

      // 若管理員剛在試算表改動任何數值（或勾選 applyOverride=TRUE），拒絕手機端舊資料覆蓋，改回傳 serverOverrides！
      const pendingOverride = readAppCloudSheetOverride_(ss, session.uid, existingObj ? existingObj.summary : null);
      if (pendingOverride && appliedOverrideId !== pendingOverride.overrideId) {
        return {
          ok: false,
          overridePending: true,
          accountId: session.uid,
          serverOverrides: pendingOverride,
          error: '後台試算表已有待套用的修改數據，請先同步套用'
        };
      }

      if (!forceOverwrite && isFinite(baseRevision) && baseRevision >= 0 && currentRevision > baseRevision) {
        return {
          ok: false,
          conflict: true,
          accountId: session.uid,
          revision: currentRevision,
          updatedAt: Math.max(0, Number(existingObj.updatedAt) || 0),
          appVersion: String(existingObj.appVersion || ''),
          summary: existingObj.summary && typeof existingObj.summary === 'object' ? existingObj.summary : {},
          encryptedState: String(existingObj.encryptedState || ''),
          stateHash: String(existingObj.stateHash || ''),
          noteUsedBytes: noteStats.totalBytes + Math.max(0, Number(existingObj.noteTextBytes) || 0),
          noteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES,
          error: '雲端已有較新的存檔版本'
        };
      }

      // 覆蓋前先保留一份 rolling previous snapshot，避免意外資料損毀
      if (existingObj && existingObj.encryptedState) {
        try {
          writeTextFileInFolder_(userFolder, APP_CLOUD_PREV_FILENAME, JSON.stringify(existingObj));
        } catch (ignoredPrevErr) {}
      }

      const now = Date.now();
      const nextRevision = currentRevision + 1;
      const totalUsedBytes = noteStats.totalBytes + noteTextBytes;
      const nextObj = {
        format: 'hyj_app_cloud_state_v1',
        accountId: session.uid,
        accountLabel,
        revision: nextRevision,
        updatedAt: now,
        appVersion,
        stateHash,
        noteTextBytes,
        summary,
        encryptedState
      };

      writeTextFileInFolder_(userFolder, APP_CLOUD_STATE_FILENAME, JSON.stringify(nextObj));
      // 同步寫入 Google 試算表「AppCloudData」工作表，並將 applyOverride 自動重設為 FALSE
      upsertAppCloudSheetRow_(ss, session.uid, accountLabel, nextRevision, summary, totalUsedBytes, now);

      return {
        ok: true,
        accountId: session.uid,
        revision: nextRevision,
        updatedAt: now,
        noteUsedBytes: totalUsedBytes,
        noteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES
      };
    });
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

function handleAppCloudUploadNoteImage_(body) {
  const session = verifyToken_(body.token);
  const fileName = String(body.fileName || '').trim();
  if (!APP_CLOUD_NOTE_IMG_RE.test(fileName)) {
    throw new Error('無效的便利貼附圖檔名');
  }
  const cleanB64 = String(body.base64Data || '').replace(/\s+/g, '');
  if (!cleanB64) {
    throw new Error('缺少圖片資料');
  }
  let bytes;
  try {
    bytes = Utilities.base64Decode(cleanB64);
  } catch (e) {
    throw new Error('圖片 Base64 格式錯誤');
  }
  if (!bytes || bytes.length === 0) {
    throw new Error('圖片資料是空的');
  }
  if (bytes.length > APP_CLOUD_MAX_IMAGE_BYTES) {
    throw new Error('單張便利貼附圖超過 8 MB 安全上限');
  }
  const noteTextBytes = Math.max(0, Math.min(APP_CLOUD_MAX_STATE_CHARS, Number(body.noteTextBytes) || 0));

  try {
    return withLock_(() => {
      const userFolder = getOrCreateAppCloudUserFolder_(session.uid, true);
      const notesFolder = getOrCreateAppCloudNotesFolder_(userFolder, true);
      const stats = listUserNoteImagesStats_(notesFolder);

      let existingSameSize = 0;
      for (let i = 0; i < stats.items.length; i++) {
        if (stats.items[i].name === fileName) {
          existingSameSize = stats.items[i].size;
          break;
        }
      }
      const usedWithoutSelf = Math.max(0, stats.totalBytes - existingSameSize) + noteTextBytes;

      if (usedWithoutSelf + bytes.length > APP_CLOUD_NOTE_QUOTA_BYTES) {
        return {
          ok: false,
          code: 'NOTE_QUOTA_EXCEEDED',
          accountId: session.uid,
          usedBytes: usedWithoutSelf,
          quotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES,
          error: '便利貼雲端空間已達每人 1 GB 上限，超出的圖片將僅儲存在本機'
        };
      }

      // 若同名檔案已存在且大小一致則直接沿用（避免重複寫入）
      const existingFile = findNewestFileByName_(notesFolder, fileName);
      if (existingFile && Number(existingFile.getSize()) === bytes.length) {
        return {
          ok: true,
          accountId: session.uid,
          fileName,
          size: bytes.length,
          deduped: true,
          noteUsedBytes: usedWithoutSelf + bytes.length,
          noteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES
        };
      }

      // DriveApp 沒有二進位覆寫 API：移除舊同名檔後建立新檔
      const oldIter = notesFolder.getFilesByName(fileName);
      while (oldIter.hasNext()) {
        const oldF = oldIter.next();
        if (oldF && !oldF.isTrashed()) {
          oldF.setTrashed(true);
        }
      }

      const blob = Utilities.newBlob(bytes, 'image/jpeg', fileName);
      notesFolder.createFile(blob);

      return {
        ok: true,
        accountId: session.uid,
        fileName,
        size: bytes.length,
        deduped: false,
        noteUsedBytes: usedWithoutSelf + bytes.length,
        noteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES
      };
    });
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

function handleAppCloudDownloadNoteImage_(body) {
  const session = verifyToken_(body.token);
  const fileName = String(body.fileName || '').trim();
  if (!APP_CLOUD_NOTE_IMG_RE.test(fileName)) {
    throw new Error('無效的便利貼附圖檔名');
  }
  try {
    const userFolder = getOrCreateAppCloudUserFolder_(session.uid, false);
    const notesFolder = getOrCreateAppCloudNotesFolder_(userFolder, false);
    const file = findNewestFileByName_(notesFolder, fileName);
    if (!file) {
      return { ok: false, code: 'NOT_FOUND', error: '雲端找不到此便利貼附圖' };
    }
    const bytes = file.getBlob().getBytes();
    return {
      ok: true,
      accountId: session.uid,
      fileName,
      size: bytes.length,
      base64Data: Utilities.base64Encode(bytes)
    };
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

function handleAppCloudDeleteNoteImages_(body) {
  const session = verifyToken_(body.token);
  const rawNames = Array.isArray(body.fileNames) ? body.fileNames.slice(0, 60) : [];
  const validNames = [];
  rawNames.forEach(n => {
    const clean = String(n || '').trim();
    if (APP_CLOUD_NOTE_IMG_RE.test(clean) && validNames.indexOf(clean) === -1) {
      validNames.push(clean);
    }
  });
  if (validNames.length === 0) {
    return { ok: true, deletedCount: 0, noteUsedBytes: 0, noteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES };
  }

  try {
    return withLock_(() => {
      const userFolder = getOrCreateAppCloudUserFolder_(session.uid, false);
      const notesFolder = getOrCreateAppCloudNotesFolder_(userFolder, false);
      let deletedCount = 0;
      if (notesFolder) {
        validNames.forEach(fn => {
          const iter = notesFolder.getFilesByName(fn);
          while (iter.hasNext()) {
            const f = iter.next();
            if (f && !f.isTrashed()) {
              f.setTrashed(true);
              deletedCount++;
            }
          }
        });
      }
      const stats = listUserNoteImagesStats_(notesFolder);
      const stateObj = readAppCloudStateObj_(userFolder);
      const noteTextBytes = stateObj ? Math.max(0, Number(stateObj.noteTextBytes) || 0) : 0;
      return {
        ok: true,
        accountId: session.uid,
        deletedCount,
        noteUsedBytes: stats.totalBytes + noteTextBytes,
        noteQuotaBytes: APP_CLOUD_NOTE_QUOTA_BYTES
      };
    });
  } catch (e) {
    throw wrapDriveError_(e);
  }
}

// ================= 12. 全站戰力榜、全服段考世界王共鬥、限時禮包序號 (v13) =================

const WORLD_BOSS_BASE_HP = 100000;
const WORLD_BOSS_STEP_HP = 20000;
const WORLD_BOSS_MIN_HP_CONFIG = 1000;
const WORLD_BOSS_MAX_HP_CONFIG = 10000000;
const WORLD_BOSS_WEB_DAMAGE = 50;
const WORLD_BOSS_APP_BASE_DAMAGE = 50;
const WORLD_BOSS_APP_LEVEL_STEP = 10;
const WORLD_BOSS_MAX_BURST_HITS = 100;
const WORLD_BOSS_REWARD_TOP_N = 5;
const WORLD_BOSS_CONTRIB_COLS = 16;
const WORLD_BOSS_EXCLUSIVE_LOOT = 'back_world_boss_crown';
const WORLD_BOSS_EXCLUSIVE_BADGE = 'world_boss_slayer';
const REDEEM_WIDGET_SKIN_MIN = 1;
const REDEEM_WIDGET_SKIN_MAX = 6;

function todayTaipeiDateKey_() {
  return Utilities.formatDate(new Date(), 'Asia/Taipei', 'yyyy-MM-dd');
}

function normalizeDateKey_(raw) {
  if (raw instanceof Date) {
    return Utilities.formatDate(raw, 'Asia/Taipei', 'yyyy-MM-dd');
  }
  return String(raw || '').replace(/^'/, '').trim();
}

function parseTaipeiExpiryMs_(rawExp) {
  if (rawExp === '' || rawExp === null || rawExp === undefined) return NaN;
  const dateStr = (rawExp instanceof Date)
    ? Utilities.formatDate(rawExp, 'Asia/Taipei', 'yyyy-MM-dd')
    : String(rawExp).replace(/^'/, '').trim();
  if (!dateStr) return NaN;
  if (/^\d{4}-\d{2}-\d{2}$/.test(dateStr)) {
    const parts = dateStr.split('-').map(Number);
    const dtCheck = new Date(Date.UTC(parts[0], parts[1] - 1, parts[2]));
    if (dtCheck.getUTCFullYear() !== parts[0]
        || (dtCheck.getUTCMonth() + 1) !== parts[1]
        || dtCheck.getUTCDate() !== parts[2]) {
      return NaN;
    }
    return Date.parse(dateStr + 'T23:59:59.999+08:00');
  }
  return Date.parse(dateStr);
}

function calcAppWorldBossDamage_(petLevel) {
  const lv = Math.max(1, Math.min(15, Math.floor(Number(petLevel) || 1)));
  return WORLD_BOSS_APP_BASE_DAMAGE + (lv - 1) * WORLD_BOSS_APP_LEVEL_STEP;
}

function getUserQuizAnsweredCount_(ss, uid) {
  try {
    if (!uid) return 0;
    const statsSh = getSheetSafe_(ss, SHEET_NAMES.STATS);
    const row = findRowByColumn_(statsSh, 1, String(uid).trim());
    if (row && row.values) {
      return Math.max(0, Math.floor(Number(row.values[5]) || 0));
    }
  } catch (e) {}
  return 0;
}

function getUserPetLevel_(ss, uid) {
  try {
    if (!uid) return 1;
    const sh = getSheetSafe_(ss, SHEET_NAMES.APP_CLOUD_DATA);
    const row = findRowByColumn_(sh, 1, String(uid).trim());
    if (row && row.values) {
      return Math.max(1, Math.min(15, Math.floor(Number(row.values[4]) || 1)));
    }
  } catch (e) {}
  return 1;
}

function safePublicNickname_(raw, fallback) {
  const s = String(raw || '').replace(/^'/, '').replace(/[\r\n\t]+/g, ' ').trim();
  if (!s || s.indexOf('@') !== -1) return fallback || '電機刷題玩家';
  return s.slice(0, 20);
}

function buildPublicNicknameMap_(ss) {
  const map = {};
  try {
    const sh = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const lastRow = sh.getLastRow();
    if (lastRow < 2) return map;
    const rows = sh.getRange(2, 1, lastRow - 1, 3).getValues();
    for (let i = 0; i < rows.length; i++) {
      const uid = String(rows[i][0] || '').trim();
      if (!uid) continue;
      const nick = safePublicNickname_(rows[i][2], '電機刷題玩家');
      map[uid] = nick;
    }
  } catch (e) {}
  return map;
}

function resolveUserNickname_(ss, uid) {
  try {
    const sh = getSheetSafe_(ss, SHEET_NAMES.USERS);
    const found = findRowByColumn_(sh, 1, String(uid || '').trim());
    if (found && found.values && found.values[2]) {
      return safePublicNickname_(found.values[2], '電機刷題勇者');
    }
  } catch (e) {}
  return '電機刷題勇者';
}

/** #28 全站 EE 電寶戰力榜＆討伐榜（僅公開暱稱、電寶名稱、等級、經驗、擊殺數；絕不洩漏信箱／Token／隱私資料） */
function handleAppGetRankings_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const nickMap = buildPublicNicknameMap_(ss);
  const sh = getSheetSafe_(ss, SHEET_NAMES.APP_CLOUD_DATA);
  const lastRow = sh.getLastRow();
  const entries = [];
  if (lastRow >= 2) {
    const rows = sh.getRange(2, 1, lastRow - 1, 9).getValues();
    for (let i = 0; i < rows.length; i++) {
      const uid = String(rows[i][0] || '').trim();
      if (!uid) continue;
      const nickname = nickMap[uid] || '電機刷題玩家';
      const petName = safePublicNickname_(rows[i][3], 'EE 電寶').slice(0, 18) || 'EE 電寶';
      const petLevel = Math.max(1, Math.min(15, Number(rows[i][4]) || 1));
      const petExp = Math.max(0, Math.min(9999999, Math.floor(Number(rows[i][5]) || 0)));
      const bossTotalKills = Math.max(0, Math.min(999999, Math.floor(Number(rows[i][8]) || 0)));
      entries.push({ nickname, petName, petLevel, petExp, bossTotalKills });
    }
  }

  const powerTop = entries.slice()
    .sort((a, b) => (b.petLevel - a.petLevel) || (b.petExp - a.petExp) || (b.bossTotalKills - a.bossTotalKills))
    .slice(0, 30)
    .map((e, idx) => Object.assign({ rank: idx + 1 }, e));

  const bossKillTop = entries.slice()
    .sort((a, b) => (b.bossTotalKills - a.bossTotalKills) || (b.petLevel - a.petLevel) || (b.petExp - a.petExp))
    .slice(0, 30)
    .map((e, idx) => Object.assign({ rank: idx + 1 }, e));

  return {
    ok: true,
    updatedAt: Date.now(),
    totalPlayers: entries.length,
    powerTop,
    bossKillTop
  };
}

function getOrSeedWorldBossRow_(ss, allowWrite) {
  const sh = getSheetSafe_(ss, SHEET_NAMES.WORLD_BOSS);
  if (sh.getLastRow() >= 2) {
    const row = sh.getRange(2, 1, 1, 8).getValues()[0];
    const tier = Math.max(1, Math.floor(Number(row[1]) || 1));
    const expectedMaxHp = WORLD_BOSS_BASE_HP + (tier - 1) * WORLD_BOSS_STEP_HP;
    const rawMaxHp = Number(row[3]);
    let maxHp = (Number.isFinite(rawMaxHp) && rawMaxHp >= WORLD_BOSS_MIN_HP_CONFIG) ? Math.floor(rawMaxHp) : expectedMaxHp;
    const hasCurHp = row[4] !== '' && row[4] !== null && row[4] !== undefined && Number.isFinite(Number(row[4]));
    let curHp = hasCurHp ? Math.max(0, Math.min(maxHp, Math.floor(Number(row[4])))) : maxHp;
    let migrated = false;
    // Auto-migrate v11 1,000,000+ HP boss down to ÷10 scale (100,000 base + 20,000/tier) preserving dealt damage
    if (maxHp >= expectedMaxHp * 5 && maxHp >= 1000000) {
      const dealt = Math.max(0, maxHp - curHp);
      maxHp = expectedMaxHp;
      curHp = dealt >= expectedMaxHp ? 1 : Math.max(0, expectedMaxHp - dealt);
      migrated = true;
    }
    const bossObj = {
      sheet: sh,
      bossId: String(row[0] || ('wb_2027_' + tier)),
      tier,
      name: String(row[2] || '2027 段考超巨型世界王'),
      maxHp,
      currentHp: curHp,
      totalHits: Math.max(0, Math.floor(Number(row[5]) || 0)),
      defeatedCount: Math.max(0, Math.floor(Number(row[6]) || 0)),
      updatedAt: Number(row[7]) || Date.now()
    };
    if (migrated && allowWrite) {
      sh.getRange(2, 1, 1, 8).setValues([[
        bossObj.bossId, bossObj.tier, bossObj.name, bossObj.maxHp, bossObj.currentHp,
        bossObj.totalHits, bossObj.defeatedCount, bossObj.updatedAt
      ]]);
    }
    return bossObj;
  }
  const now = Date.now();
  const seed = {
    bossId: 'wb_2027_1',
    tier: 1,
    name: '2027 段考超巨型世界王',
    maxHp: WORLD_BOSS_BASE_HP,
    currentHp: WORLD_BOSS_BASE_HP,
    totalHits: 0,
    defeatedCount: 0,
    updatedAt: now
  };
  if (allowWrite) {
    sh.getRange(2, 1, 1, 8).setValues([[
      seed.bossId, seed.tier, seed.name, seed.maxHp, seed.currentHp,
      seed.totalHits, seed.defeatedCount, seed.updatedAt
    ]]);
  }
  seed.sheet = sh;
  return seed;
}

function emptyPendingReward_() {
  return {
    coins: 0,
    tickets: 0,
    exp: 0,
    shards: 0,
    lootIds: [],
    badgeIds: [],
    queuedParticipationTier: 0,
    defeatBonusCount: 0
  };
}

function parsePendingReward_(raw) {
  const base = emptyPendingReward_();
  try {
    const obj = JSON.parse(String(raw || '{}'));
    if (obj && typeof obj === 'object') {
      base.coins = Math.max(0, Math.min(999999, Math.floor(Number(obj.coins) || 0)));
      base.tickets = Math.max(0, Math.min(999, Math.floor(Number(obj.tickets) || 0)));
      base.exp = Math.max(0, Math.min(99999, Math.floor(Number(obj.exp) || 0)));
      base.shards = Math.max(0, Math.min(999, Math.floor(Number(obj.shards) || 0)));
      base.lootIds = Array.isArray(obj.lootIds) ? obj.lootIds.map(String).filter(Boolean).slice(0, 32) : [];
      base.badgeIds = Array.isArray(obj.badgeIds) ? obj.badgeIds.map(String).filter(Boolean).slice(0, 32) : [];
      base.queuedParticipationTier = Math.max(0, Math.floor(Number(obj.queuedParticipationTier) || 0));
      base.defeatBonusCount = Math.max(0, Math.floor(Number(obj.defeatBonusCount) || 0));
    }
  } catch (e) {}
  return base;
}

function hasClaimableReward_(pending) {
  if (!pending) return false;
  return pending.coins > 0 || pending.tickets > 0 || pending.exp > 0 || pending.shards > 0
    || (pending.lootIds && pending.lootIds.length > 0)
    || (pending.badgeIds && pending.badgeIds.length > 0);
}

function pushUnique_(arr, val) {
  if (!val) return;
  if (arr.indexOf(val) === -1) arr.push(val);
}

function computeWorldBossRankings_(rows) {
  const entries = [];
  let totalWebDamage = 0;
  let totalAppDamage = 0;
  if (Array.isArray(rows)) {
    for (let i = 0; i < rows.length; i++) {
      const r = rows[i];
      if (!r) continue;
      const uid = String(r[0] || '').trim();
      if (!uid) continue;
      const nick = safePublicNickname_(r[1], '電機刷題勇者');
      const dmg = Math.max(0, Math.floor(Number(r[2]) || 0));
      const webDmg = Math.max(0, Math.floor(Number(r[12]) || 0));
      const appDmg = Math.max(0, Math.floor(Number(r[13]) || 0));
      const lastHitAt = Number(r[6]) || 0;
      totalWebDamage += webDmg;
      totalAppDamage += appDmg;
      if (dmg > 0) {
        entries.push({
          uid,
          nickname: nick,
          totalDamage: dmg,
          webDamage: webDmg,
          appDamage: appDmg,
          lastHitAt: lastHitAt > 0 ? lastHitAt : Number.MAX_SAFE_INTEGER
        });
      }
    }
  }
  entries.sort((a, b) => (b.totalDamage - a.totalDamage)
    || (a.lastHitAt - b.lastHitAt)
    || a.uid.localeCompare(b.uid));
  const rankByUid = {};
  const top5Set = {};
  for (let i = 0; i < entries.length; i++) {
    const rank = i + 1;
    rankByUid[entries[i].uid] = rank;
    if (rank <= WORLD_BOSS_REWARD_TOP_N) {
      top5Set[entries[i].uid] = true;
    }
  }
  const top5CutoffDamage = entries.length >= WORLD_BOSS_REWARD_TOP_N
    ? entries[WORLD_BOSS_REWARD_TOP_N - 1].totalDamage
    : 0;
  return { sorted: entries, rankByUid, top5Set, top5CutoffDamage, totalWebDamage, totalAppDamage };
}

function computeGapToTop5_(sortedLen, myRank, myDamage, top5CutoffDamage) {
  if (myRank >= 1 && myRank <= WORLD_BOSS_REWARD_TOP_N) return 0;
  if (sortedLen < WORLD_BOSS_REWARD_TOP_N) return 1;
  return Math.max(1, top5CutoffDamage - Math.max(0, Math.floor(Number(myDamage) || 0)) + 1);
}

function buildWorldBossSnapshot_(ss, boss, viewerUid, tokenExpired) {
  const contribSh = getSheetSafe_(ss, SHEET_NAMES.WORLD_BOSS_CONTRIB);
  const lastRow = contribSh.getLastRow();
  const today = todayTaipeiDateKey_();
  let rows = [];
  let myState = {
    myDamage: 0,
    myWebHitsToday: 0,
    myAppHitsToday: 0,
    myWebDamage: 0,
    myAppDamage: 0,
    myWebHitsTotal: 0,
    myAppHitsTotal: 0,
    totalHitsUsed: 0,
    pendingReward: null,
    hasPendingReward: false,
    claimedCount: 0
  };
  if (lastRow >= 2) {
    rows = contribSh.getRange(2, 1, lastRow - 1, WORLD_BOSS_CONTRIB_COLS).getValues();
    for (let i = 0; i < rows.length; i++) {
      const uid = String(rows[i][0] || '').trim();
      if (!uid || !viewerUid || uid !== viewerUid) continue;
      const sameDay = normalizeDateKey_(rows[i][3]) === today;
      const pending = parsePendingReward_(rows[i][7]);
      const claimable = hasClaimableReward_(pending);
      myState = {
        myDamage: Math.max(0, Math.floor(Number(rows[i][2]) || 0)),
        myWebHitsToday: sameDay ? Math.max(0, Math.floor(Number(rows[i][4]) || 0)) : 0,
        myAppHitsToday: sameDay ? Math.max(0, Math.floor(Number(rows[i][5]) || 0)) : 0,
        myWebDamage: Math.max(0, Math.floor(Number(rows[i][12]) || 0)),
        myAppDamage: Math.max(0, Math.floor(Number(rows[i][13]) || 0)),
        myWebHitsTotal: Math.max(0, Math.floor(Number(rows[i][14]) || 0)),
        myAppHitsTotal: Math.max(0, Math.floor(Number(rows[i][15]) || 0)),
        totalHitsUsed: Math.max(0, Math.floor(Number(rows[i][10]) || 0)),
        pendingReward: claimable ? {
          coins: pending.coins,
          tickets: pending.tickets,
          exp: pending.exp,
          shards: pending.shards,
          lootIds: pending.lootIds,
          badgeIds: pending.badgeIds,
          defeatBonusCount: pending.defeatBonusCount
        } : null,
        hasPendingReward: claimable,
        claimedCount: Math.max(0, Math.floor(Number(rows[i][8]) || 0))
      };
      break;
    }
  }
  const rankings = computeWorldBossRankings_(rows);
  const topContributors = rankings.sorted
    .slice(0, 10)
    .map((c, idx) => ({
      rank: idx + 1,
      nickname: c.nickname,
      totalDamage: c.totalDamage,
      webDamage: c.webDamage,
      appDamage: c.appDamage,
      inTop5: idx < WORLD_BOSS_REWARD_TOP_N
    }));
  const myRank = viewerUid ? (rankings.rankByUid[viewerUid] || 0) : 0;
  const inTop5 = myRank >= 1 && myRank <= WORLD_BOSS_REWARD_TOP_N;
  const gapToTop5 = computeGapToTop5_(rankings.sorted.length, myRank, myState.myDamage, rankings.top5CutoffDamage);

  const viewerPetLevel = viewerUid ? getUserPetLevel_(ss, viewerUid) : 1;
  const totalAnswered = viewerUid ? getUserQuizAnsweredCount_(ss, viewerUid) : 0;

  return {
    boss: {
      bossId: boss.bossId,
      tier: boss.tier,
      name: boss.name,
      maxHp: boss.maxHp,
      currentHp: boss.currentHp,
      totalHits: boss.totalHits,
      defeatedCount: boss.defeatedCount,
      updatedAt: boss.updatedAt
    },
    mode: 'auto_quiz',
    tokenExpired: Boolean(tokenExpired),
    topRewardRankLimit: WORLD_BOSS_REWARD_TOP_N,
    webDailyLimit: 0,
    appDailyLimit: 0,
    webDamagePerHit: WORLD_BOSS_WEB_DAMAGE,
    appDamagePerHit: calcAppWorldBossDamage_(viewerPetLevel),
    viewerPetLevel,
    totalAnswered,
    totalHitsUsed: myState.totalHitsUsed,
    availableHits: 0,
    maxBurstHits: WORLD_BOSS_MAX_BURST_HITS,
    exclusiveLootId: WORLD_BOSS_EXCLUSIVE_LOOT,
    exclusiveBadgeId: WORLD_BOSS_EXCLUSIVE_BADGE,
    totalWebDamage: rankings.totalWebDamage,
    totalAppDamage: rankings.totalAppDamage,
    topContributors,
    myRank,
    inTop5,
    top5RewardEligible: inTop5,
    top5CutoffDamage: rankings.top5CutoffDamage,
    gapToTop5,
    myDamage: myState.myDamage,
    myWebDamage: myState.myWebDamage,
    myAppDamage: myState.myAppDamage,
    myWebHitsToday: myState.myWebHitsToday,
    myAppHitsToday: myState.myAppHitsToday,
    myWebHitsTotal: myState.myWebHitsTotal,
    myAppHitsTotal: myState.myAppHitsTotal,
    pendingReward: myState.pendingReward,
    hasPendingReward: myState.hasPendingReward,
    claimedCount: myState.claimedCount
  };
}

/** #29 推進世界王階數並僅發放討伐獎勵給「傷害貢獻榜前 5 名且參與該階」的玩家（呼叫端需已持有 Lock） */
function triggerWorldBossDefeatLocked_(contribSh, boss, now) {
  const defeatedTier = boss.tier;
  boss.defeatedCount += 1;
  boss.tier += 1;
  boss.bossId = 'wb_2027_' + boss.tier;
  boss.maxHp = WORLD_BOSS_BASE_HP + (boss.tier - 1) * WORLD_BOSS_STEP_HP;
  boss.currentHp = boss.maxHp;

  let rewardedTop5Count = 0;
  const updatedLast = contribSh.getLastRow();
  if (updatedLast >= 2) {
    const range = contribSh.getRange(2, 1, updatedLast - 1, WORLD_BOSS_CONTRIB_COLS);
    const rows = range.getValues();
    const rankings = computeWorldBossRankings_(rows);
    for (let i = 0; i < rows.length; i++) {
      const uid = String(rows[i][0] || '').trim();
      const cTier = Math.max(0, Math.floor(Number(rows[i][11]) || 0));
      const cDmg = Math.max(0, Math.floor(Number(rows[i][2]) || 0));
      if (!uid || cDmg <= 0 || cTier !== defeatedTier || !rankings.top5Set[uid]) continue;
      const p = parsePendingReward_(rows[i][7]);
      p.coins += 300;
      p.tickets += 2;
      p.exp += 120;
      p.shards += 4;
      p.defeatBonusCount += 1;
      pushUnique_(p.lootIds, WORLD_BOSS_EXCLUSIVE_LOOT);
      pushUnique_(p.badgeIds, WORLD_BOSS_EXCLUSIVE_BADGE);
      rows[i][7] = JSON.stringify(p);
      rows[i][9] = now;
      rewardedTop5Count++;
    }
    range.setValues(rows);
  }
  return rewardedTop5Count;
}

/** #29 作答自動扣血（無鎖版本，僅供 handleSyncActivity_ 在既有 withLock_ 內呼叫） */
function applyWorldBossAutoHitsLocked_(ss, uid, source, hitCount, now) {
  const safeUid = String(uid || '').trim();
  const safeHits = Math.max(0, Math.min(120, Math.floor(Number(hitCount) || 0)));
  if (!safeUid || safeHits <= 0) return null;

  const hitSource = String(source || '').trim().toLowerCase() === 'app' ? 'app' : 'web';
  const boss = getOrSeedWorldBossRow_(ss, true);
  const contribSh = getSheetSafe_(ss, SHEET_NAMES.WORLD_BOSS_CONTRIB);
  const today = todayTaipeiDateKey_();
  const nickname = resolveUserNickname_(ss, safeUid);

  const lastRow = contribSh.getLastRow();
  let rowIdx = -1;
  let existing = null;
  if (lastRow >= 2) {
    const all = contribSh.getRange(2, 1, lastRow - 1, WORLD_BOSS_CONTRIB_COLS).getValues();
    for (let i = 0; i < all.length; i++) {
      if (String(all[i][0] || '').trim() === safeUid) {
        rowIdx = i + 2;
        existing = all[i];
        break;
      }
    }
  }

  const petLevel = getUserPetLevel_(ss, safeUid);
  const dmgPerHit = (hitSource === 'app')
    ? calcAppWorldBossDamage_(petLevel)
    : WORLD_BOSS_WEB_DAMAGE;
  const dmg = dmgPerHit * safeHits;

  const prevDate = existing ? normalizeDateKey_(existing[3]) : '';
  const sameDay = prevDate === today;
  let webHitsToday = (existing && sameDay) ? Math.max(0, Math.floor(Number(existing[4]) || 0)) : 0;
  let appHitsToday = (existing && sameDay) ? Math.max(0, Math.floor(Number(existing[5]) || 0)) : 0;
  let webDamageTotal = existing ? Math.max(0, Math.floor(Number(existing[12]) || 0)) : 0;
  let appDamageTotal = existing ? Math.max(0, Math.floor(Number(existing[13]) || 0)) : 0;
  let webHitsTotal = existing ? Math.max(0, Math.floor(Number(existing[14]) || 0)) : 0;
  let appHitsTotal = existing ? Math.max(0, Math.floor(Number(existing[15]) || 0)) : 0;

  if (hitSource === 'web') {
    webHitsToday += safeHits;
    webDamageTotal += dmg;
    webHitsTotal += safeHits;
  } else {
    appHitsToday += safeHits;
    appDamageTotal += dmg;
    appHitsTotal += safeHits;
  }

  const nextTotalHitsUsed = (existing ? Math.max(0, Math.floor(Number(existing[10]) || 0)) : 0) + safeHits;
  const totalDmg = (existing ? Math.max(0, Math.floor(Number(existing[2]) || 0)) : 0) + dmg;
  const claimedCount = existing ? Math.max(0, Math.floor(Number(existing[8]) || 0)) : 0;
  const pending = parsePendingReward_(existing ? existing[7] : '');

  // v13: Rewards are strictly restricted to Top 5 on defeat (no unconditional per-hit participation reward).
  const rowValues = [
    safeUid, safeCellStr_(nickname), totalDmg, "'" + today, webHitsToday, appHitsToday, now,
    JSON.stringify(pending), claimedCount, now, nextTotalHitsUsed, boss.tier,
    webDamageTotal, appDamageTotal, webHitsTotal, appHitsTotal
  ];
  if (rowIdx > 0) {
    contribSh.getRange(rowIdx, 1, 1, WORLD_BOSS_CONTRIB_COLS).setValues([rowValues]);
  } else {
    contribSh.appendRow(rowValues);
  }

  boss.currentHp = Math.max(0, boss.currentHp - dmg);
  boss.totalHits += safeHits;
  let defeated = false;
  if (boss.currentHp <= 0) {
    defeated = true;
    triggerWorldBossDefeatLocked_(contribSh, boss, now);
  }
  boss.updatedAt = now;
  boss.sheet.getRange(2, 1, 1, 8).setValues([[
    boss.bossId, boss.tier, boss.name, boss.maxHp, boss.currentHp,
    boss.totalHits, boss.defeatedCount, boss.updatedAt
  ]]);

  return {
    source: hitSource,
    hitsApplied: safeHits,
    damagePerHit: dmgPerHit,
    damageApplied: dmg,
    petLevel,
    defeated,
    bossTier: boss.tier,
    bossCurrentHp: boss.currentHp,
    bossMaxHp: boss.maxHp
  };
}

/** #29 取得全服世界王狀態（公開可讀；帶 token 可查詢個人名次、來源分項傷害與待領取獎勵） */
function handleWorldBossGetState_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  let viewerUid = '';
  let tokenExpired = false;
  if (body && body.token) {
    try {
      const s = verifyToken_(body.token);
      viewerUid = String(s.uid || '');
    } catch (e) {
      tokenExpired = true;
    }
  }
  const sh = getSheetSafe_(ss, SHEET_NAMES.WORLD_BOSS);
  const boss = (sh.getLastRow() >= 2)
    ? getOrSeedWorldBossRow_(ss, false)
    : withLock_(() => getOrSeedWorldBossRow_(ss, true));
  return Object.assign({ ok: true }, buildWorldBossSnapshot_(ss, boss, viewerUid, tokenExpired));
}

/**
 * #29 舊版手動攻擊端點：v13 已全面改為「作答自動扣血」，保留安全回傳避免舊版客戶端出現未知操作錯誤
 */
function handleWorldBossAttack_(body) {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  let viewerUid = '';
  let tokenExpired = false;
  if (body && body.token) {
    try {
      const s = verifyToken_(body.token);
      viewerUid = String(s.uid || '');
    } catch (e) {
      tokenExpired = true;
    }
  }
  const boss = getOrSeedWorldBossRow_(ss, false);
  return Object.assign({
    ok: false,
    code: 'AUTO_DEDUCT_ONLY',
    error: '世界王已改為「答題自動扣血」，無需手動點擊！前往刷題答題即可自動造成傷害。'
  }, buildWorldBossSnapshot_(ss, boss, viewerUid, tokenExpired));
}

/** #29 領取帳號綁定世界王獎勵（嚴格限制：source === 'app' 且排名進入傷害貢獻榜前 5 名） */
function handleWorldBossClaimReward_(body) {
  const session = verifyToken_(body.token);
  const source = String(body.source || '').trim().toLowerCase();
  if (source !== 'app') {
    throw new Error('世界王獎勵僅限下載 HYJ 刷題 Android App 後於 App 內領取（網頁版不發放獎勵）！');
  }

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const contribSh = getSheetSafe_(ss, SHEET_NAMES.WORLD_BOSS_CONTRIB);
    const lastRow = contribSh.getLastRow();
    const rows = (lastRow >= 2)
      ? contribSh.getRange(2, 1, lastRow - 1, WORLD_BOSS_CONTRIB_COLS).getValues()
      : [];
    const rankings = computeWorldBossRankings_(rows);
    let myRowIdx = -1;
    let myRow = null;
    for (let i = 0; i < rows.length; i++) {
      if (String(rows[i][0] || '').trim() === session.uid) {
        myRowIdx = i + 2;
        myRow = rows[i];
        break;
      }
    }
    const myRank = rankings.rankByUid[session.uid] || 0;
    const myDamage = myRow ? Math.max(0, Math.floor(Number(myRow[2]) || 0)) : 0;
    const gapToTop5 = computeGapToTop5_(rankings.sorted.length, myRank, myDamage, rankings.top5CutoffDamage);

    if (myRank === 0 || !myRow) {
      return {
        ok: false,
        code: 'NO_DAMAGE',
        myRank: 0,
        inTop5: false,
        top5CutoffDamage: rankings.top5CutoffDamage,
        gapToTop5,
        error: '目前尚無世界王傷害紀錄，快去答題自動轟擊世界王，擠進前 5 名才能領獎！'
      };
    }
    if (myRank > WORLD_BOSS_REWARD_TOP_N) {
      return {
        ok: false,
        code: 'NOT_IN_TOP_5',
        myRank,
        inTop5: false,
        top5CutoffDamage: rankings.top5CutoffDamage,
        gapToTop5,
        error: '目前排名第 ' + myRank + ' 名，世界王討伐獎勵僅限傷害貢獻榜前 5 名領取（距離第 5 名還差 ' + gapToTop5 + ' 傷害）！'
      };
    }

    const pending = parsePendingReward_(myRow[7]);
    if (!hasClaimableReward_(pending)) {
      return {
        ok: false,
        code: 'NO_PENDING_REWARD',
        myRank,
        inTop5: true,
        top5CutoffDamage: rankings.top5CutoffDamage,
        gapToTop5: 0,
        error: '目前排名第 ' + myRank + ' 名（已在領獎範圍），但暫無待領取獎勵！全服討伐擊倒世界王後即可領取。'
      };
    }

    const rewardPayload = {
      coins: pending.coins,
      tickets: pending.tickets,
      exp: pending.exp,
      shards: pending.shards,
      lootIds: pending.lootIds.slice(),
      badgeIds: pending.badgeIds.slice()
    };

    const nextPending = emptyPendingReward_();
    nextPending.queuedParticipationTier = pending.queuedParticipationTier;
    const nextClaimed = Math.max(0, Math.floor(Number(myRow[8]) || 0)) + 1;
    const now = Date.now();
    contribSh.getRange(myRowIdx, 8, 1, 3).setValues([[
      JSON.stringify(nextPending), nextClaimed, now
    ]]);

    return {
      ok: true,
      myRank,
      inTop5: true,
      claimedCount: nextClaimed,
      reward: rewardPayload,
      message: '🎉 恭喜第 ' + myRank + ' 名！成功領取世界王前 5 名專屬獎勵！'
    };
  });
}

/** #29 主總管專用（嚴格驗證已綁定 Email）：重置世界王、設定目前／最大血量、直接擊殺 */
function handleOwnerWorldBossAction_(body) {
  const actor = verifyStrictPrimaryOwnerEmailBound_(body.token);
  const op = String(body.op || '').trim();
  if (op !== 'reset' && op !== 'setHp' && op !== 'kill') {
    throw new Error('無效的世界王管理操作：' + op);
  }

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const boss = getOrSeedWorldBossRow_(ss, true);
    const contribSh = getSheetSafe_(ss, SHEET_NAMES.WORLD_BOSS_CONTRIB);
    const now = Date.now();
    let defeated = false;
    let message = '';

    if (op === 'reset') {
      boss.tier = 1;
      boss.bossId = 'wb_2027_1';
      boss.name = '2027 段考超巨型世界王';
      boss.maxHp = WORLD_BOSS_BASE_HP;
      boss.currentHp = WORLD_BOSS_BASE_HP;
      boss.totalHits = 0;
      boss.defeatedCount = 0;
      const lastRow = contribSh.getLastRow();
      if (lastRow >= 2) {
        if (typeof contribSh.deleteRows === 'function') {
          try {
            contribSh.deleteRows(2, lastRow - 1);
          } catch (_) {
            contribSh.getRange(2, 1, lastRow - 1, WORLD_BOSS_CONTRIB_COLS).clearContent();
          }
        } else {
          contribSh.getRange(2, 1, lastRow - 1, WORLD_BOSS_CONTRIB_COLS).clearContent();
        }
      }
      message = '🔄 已重置世界王為 Lv.1（100,000 / 100,000 HP）並清空本期傷害榜！';
    } else if (op === 'setHp') {
      const hasMax = body.maxHp !== '' && body.maxHp !== null && body.maxHp !== undefined;
      const rawMax = hasMax ? Number(body.maxHp) : boss.maxHp;
      if (!Number.isFinite(rawMax) || Math.floor(rawMax) < WORLD_BOSS_MIN_HP_CONFIG || Math.floor(rawMax) > WORLD_BOSS_MAX_HP_CONFIG) {
        throw new Error('最大血量需介於 ' + WORLD_BOSS_MIN_HP_CONFIG + ' ～ ' + WORLD_BOSS_MAX_HP_CONFIG + ' 之間');
      }
      const nextMax = Math.floor(rawMax);
      const rawCur = Number(body.currentHp);
      if (!Number.isFinite(rawCur) || Math.floor(rawCur) < 0 || Math.floor(rawCur) > nextMax) {
        throw new Error('目前血量需介於 0 ～ ' + nextMax + ' 之間');
      }
      const nextCur = Math.floor(rawCur);
      boss.maxHp = nextMax;
      boss.currentHp = nextCur;
      if (nextCur === 0) {
        defeated = true;
        const rewarded = triggerWorldBossDefeatLocked_(contribSh, boss, now);
        message = '💀 血量設為 0，已觸發擊殺並進入 Lv.' + boss.tier + '（已發放討伐獎勵給前 ' + rewarded + ' 名）！';
      } else {
        message = '✅ 已更新世界王血量為 ' + nextCur + ' / ' + nextMax + ' HP！';
      }
    } else if (op === 'kill') {
      const prevTier = boss.tier;
      boss.currentHp = 0;
      defeated = true;
      const rewarded = triggerWorldBossDefeatLocked_(contribSh, boss, now);
      message = '💀 已直接擊殺 Lv.' + prevTier + ' 世界王並進入 Lv.' + boss.tier + '（已發放討伐獎勵給前 ' + rewarded + ' 名）！';
    }

    boss.updatedAt = now;
    boss.sheet.getRange(2, 1, 1, 8).setValues([[
      boss.bossId, boss.tier, boss.name, boss.maxHp, boss.currentHp,
      boss.totalHits, boss.defeatedCount, boss.updatedAt
    ]]);

    return Object.assign({
      ok: true,
      op,
      defeated,
      message
    }, buildWorldBossSnapshot_(ss, boss, actor.uid, false));
  });
}

/** #30 限時序號／禮包碼兌換（總管理員於 RedeemCodes 工作表或 App 端新增即可立即生效） */
function handleRedeemCode_(body) {
  const session = verifyToken_(body.token);
  const rawCode = String(body.code || '').replace(/^'/, '').trim().toUpperCase();
  if (!/^[A-Z0-9][A-Z0-9_-]{2,39}$/.test(rawCode)) {
    throw new Error('請輸入有效的禮包序號（3～40 碼英數／底線／連字號，需以英數開頭）');
  }
  const code = rawCode;

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const codesSh = getSheetSafe_(ss, SHEET_NAMES.REDEEM_CODES);
    const claimsSh = getSheetSafe_(ss, SHEET_NAMES.REDEEM_CLAIMS);

    let codeRowIdx = -1;
    let codeRow = null;
    const lastCodeRow = codesSh.getLastRow();
    if (lastCodeRow >= 2) {
      const rows = codesSh.getRange(2, 1, lastCodeRow - 1, 8).getValues();
      for (let i = 0; i < rows.length; i++) {
        if (String(rows[i][0] || '').replace(/^'/, '').trim().toUpperCase() === code) {
          codeRowIdx = i + 2;
          codeRow = rows[i];
          break;
        }
      }
    }
    if (!codeRow) {
      return { ok: false, error: '找不到這個禮包序號，請確認是否輸入錯誤！' };
    }

    const label = String(codeRow[1] || code).replace(/^'/, '').trim().slice(0, 60);
    const activeVal = codeRow[2];
    const isActive = activeVal === true || String(activeVal).trim().toUpperCase() === 'TRUE' || String(activeVal).trim() === '1';
    if (!isActive) {
      return { ok: false, error: '此禮包序號目前已停用或結束活動！' };
    }

    const rawExp = codeRow[3];
    if (rawExp !== '' && rawExp !== null && rawExp !== undefined) {
      const expMs = parseTaipeiExpiryMs_(rawExp);
      if (Number.isFinite(expMs) && Date.now() > expMs) {
        return { ok: false, error: '此禮包序號已過期囉！' };
      }
    }

    const maxUses = Math.max(0, Math.floor(Number(codeRow[4]) || 0));
    const usedCount = Math.max(0, Math.floor(Number(codeRow[5]) || 0));
    if (maxUses > 0 && usedCount >= maxUses) {
      return { ok: false, error: '此禮包序號已被兌換額滿囉！' };
    }

    const claimKey = code + '::' + session.uid;
    if (findRowByColumn_(claimsSh, 1, claimKey)) {
      return { ok: false, error: '你的帳號已經兌換過「' + code + '」囉！' };
    }

    let rawReward = {};
    try {
      const parsed = JSON.parse(String(codeRow[6] || '{}'));
      if (parsed && typeof parsed === 'object') rawReward = parsed;
    } catch (e) {
      return { ok: false, error: '序號獎勵格式異常，請通知總管理員檢查！' };
    }

    const reward = sanitizeRedeemReward_(rawReward);

    const now = Date.now();
    const nickname = resolveUserNickname_(ss, session.uid);
    codesSh.getRange(codeRowIdx, 6).setValue(usedCount + 1);
    claimsSh.appendRow([safeCellStr_(claimKey), safeCellStr_(code), session.uid, safeCellStr_(nickname), JSON.stringify(reward), now]);

    return {
      ok: true,
      code,
      label,
      reward,
      message: '🎁 序號「' + label + '」兌換成功！'
    };
  });
}

function sanitizeRedeemReward_(rawReward) {
  const src = (rawReward && typeof rawReward === 'object') ? rawReward : {};
  const lootIds = Array.isArray(src.lootIds)
    ? Array.from(new Set(src.lootIds.map(x => String(x || '').trim()).filter(Boolean))).slice(0, 32)
    : [];
  const badgeIds = Array.isArray(src.badgeIds)
    ? Array.from(new Set(src.badgeIds.map(x => String(x || '').trim()).filter(Boolean))).slice(0, 32)
    : [];
  const skinIds = Array.isArray(src.skinIds)
    ? Array.from(new Set(
        src.skinIds
          .map(x => Math.floor(Number(x)))
          .filter(n => Number.isFinite(n) && n >= REDEEM_WIDGET_SKIN_MIN && n <= REDEEM_WIDGET_SKIN_MAX)
      )).sort((a, b) => a - b).slice(0, 16)
    : [];
  return {
    coins: Math.max(0, Math.min(50000, Math.floor(Number(src.coins) || 0))),
    tickets: Math.max(0, Math.min(100, Math.floor(Number(src.tickets) || 0))),
    exp: Math.max(0, Math.min(50000, Math.floor(Number(src.exp) || 0))),
    shards: Math.max(0, Math.min(200, Math.floor(Number(src.shards) || 0))),
    lootIds,
    badgeIds,
    skinIds
  };
}

function hasAnyRewardContent_(reward) {
  if (!reward) return false;
  return reward.coins > 0 || reward.tickets > 0 || reward.exp > 0 || reward.shards > 0
    || (reward.lootIds && reward.lootIds.length > 0)
    || (reward.badgeIds && reward.badgeIds.length > 0)
    || (reward.skinIds && reward.skinIds.length > 0);
}

/** #30 總管理員專用：列出所有已建立禮包序號 */
function handleOwnerListRedeemCodes_(body) {
  verifyAdminPermission_(body.token, '', true);
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const codesSh = getSheetSafe_(ss, SHEET_NAMES.REDEEM_CODES);
  const lastRow = codesSh.getLastRow();
  const codes = [];
  if (lastRow >= 2) {
    const rows = codesSh.getRange(2, 1, lastRow - 1, 8).getValues();
    for (let i = 0; i < rows.length; i++) {
      const code = String(rows[i][0] || '').replace(/^'/, '').trim().toUpperCase();
      if (!code) continue;
      let reward = { coins: 0, tickets: 0, exp: 0, shards: 0, lootIds: [], badgeIds: [], skinIds: [] };
      try { reward = sanitizeRedeemReward_(JSON.parse(String(rows[i][6] || '{}'))); } catch (e) {}
      const activeVal = rows[i][2];
      const active = activeVal === true || String(activeVal).trim().toUpperCase() === 'TRUE' || String(activeVal).trim() === '1';
      let expStr = '';
      if (rows[i][3] instanceof Date) {
        expStr = Utilities.formatDate(rows[i][3], 'Asia/Taipei', 'yyyy-MM-dd');
      } else if (rows[i][3] !== '' && rows[i][3] !== null && rows[i][3] !== undefined) {
        expStr = String(rows[i][3]).replace(/^'/, '').trim().slice(0, 32);
      }
      codes.push({
        code,
        label: String(rows[i][1] || code).replace(/^'/, '').trim().slice(0, 60),
        active,
        expiresAt: expStr,
        maxUses: Math.max(0, Math.floor(Number(rows[i][4]) || 0)),
        usedCount: Math.max(0, Math.floor(Number(rows[i][5]) || 0)),
        reward,
        createdAt: Number(rows[i][7]) || 0
      });
    }
  }
  codes.sort((a, b) => b.createdAt - a.createdAt);
  return { ok: true, codes };
}

/** #30 總管理員專用：建立或更新禮包序號並指定要發放的道具／貨幣／外觀／稱號 */
function handleOwnerSaveRedeemCode_(body) {
  verifyAdminPermission_(body.token, '', true);
  const rawInputCode = String(body.code || '').replace(/^'/, '').trim().toUpperCase();
  let code = rawInputCode;
  if (!code && body.autoGenerate) {
    const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
    const pepper = getOrCreateSecret_('SERVER_PEPPER');
    const seedHex = hmacHex_(
      (Utilities.getUuid ? Utilities.getUuid() : String(Math.random())) + ':' + Date.now() + ':' + Math.random(),
      pepper
    );
    const pick = (offset, n) => {
      let out = '';
      for (let i = 0; i < n; i++) {
        const idx = parseInt(seedHex.slice((offset + i) * 2, (offset + i) * 2 + 2), 16) % chars.length;
        out += chars[Number.isFinite(idx) ? idx : 0];
      }
      return out;
    };
    code = 'HYJ-' + pick(0, 4) + '-' + pick(4, 4);
  }
  if (!/^[A-Z0-9][A-Z0-9_-]{2,39}$/.test(code)) {
    throw new Error('序號需為 3～40 碼英數／底線／連字號（且必須以英數開頭）');
  }
  const label = String(body.label || code).replace(/^'/, '').trim().slice(0, 60) || code;
  const hasExplicitActive = typeof body.active === 'boolean';
  const expiresAt = String(body.expiresAt || '').replace(/^'/, '').trim().slice(0, 32);
  if (expiresAt) {
    const parsedExp = parseTaipeiExpiryMs_(expiresAt);
    if (!Number.isFinite(parsedExp)) {
      throw new Error('到期日格式無效，請使用有效日期 YYYY-MM-DD（或留白代表永久有效）');
    }
  }
  const maxUses = Math.max(0, Math.min(100000, Math.floor(Number(body.maxUses) || 0)));
  const reward = sanitizeRedeemReward_(body.reward);
  if (!hasAnyRewardContent_(reward)) {
    throw new Error('請至少選擇一項要發放的獎勵（電能幣／盲盒券／碎片／經驗／外觀／轉盤外觀／稱號）');
  }

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const codesSh = getSheetSafe_(ss, SHEET_NAMES.REDEEM_CODES);
    const lastRow = codesSh.getLastRow();
    let existingIdx = -1;
    let prevUsed = 0;
    let prevCreatedAt = Date.now();
    let prevActive = true;
    if (lastRow >= 2) {
      const rows = codesSh.getRange(2, 1, lastRow - 1, 8).getValues();
      for (let i = 0; i < rows.length; i++) {
        if (String(rows[i][0] || '').replace(/^'/, '').trim().toUpperCase() === code) {
          existingIdx = i + 2;
          prevActive = rows[i][2] === true || String(rows[i][2]).trim().toUpperCase() === 'TRUE' || String(rows[i][2]).trim() === '1';
          prevUsed = Math.max(0, Math.floor(Number(rows[i][5]) || 0));
          prevCreatedAt = Number(rows[i][7]) || Date.now();
          break;
        }
      }
    }
    const active = hasExplicitActive ? body.active : (existingIdx > 0 ? prevActive : true);
    const expCell = expiresAt ? ("'" + expiresAt) : '';
    const rowValues = [safeCellStr_(code), safeCellStr_(label), active, expCell, maxUses, prevUsed, JSON.stringify(reward), prevCreatedAt];
    if (existingIdx > 0) {
      codesSh.getRange(existingIdx, 1, 1, 8).setValues([rowValues]);
    } else {
      codesSh.appendRow(rowValues);
    }
    return {
      ok: true,
      updated: existingIdx > 0,
      entry: { code, label, active, expiresAt, maxUses, usedCount: prevUsed, reward, createdAt: prevCreatedAt },
      message: (existingIdx > 0 ? '✅ 已更新禮包序號「' : '🎉 已建立並發布禮包序號「') + code + '」！'
    };
  });
}

/** #30 總管理員專用：停用或重新啟用禮包序號 */
function handleOwnerToggleRedeemCode_(body) {
  verifyAdminPermission_(body.token, '', true);
  const code = String(body.code || '').replace(/^'/, '').trim().toUpperCase();
  if (!/^[A-Z0-9][A-Z0-9_-]{2,39}$/.test(code)) throw new Error('序號代碼格式無效');
  const nextActive = Boolean(body.active);

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const codesSh = getSheetSafe_(ss, SHEET_NAMES.REDEEM_CODES);
    const lastRow = codesSh.getLastRow();
    if (lastRow >= 2) {
      const rows = codesSh.getRange(2, 1, lastRow - 1, 3).getValues();
      for (let i = 0; i < rows.length; i++) {
        if (String(rows[i][0] || '').replace(/^'/, '').trim().toUpperCase() === code) {
          codesSh.getRange(i + 2, 3).setValue(nextActive);
          return {
            ok: true,
            code,
            active: nextActive,
            message: nextActive ? ('▶️ 已重新啟用「' + code + '」') : ('⏸ 已停用「' + code + '」')
          };
        }
      }
    }
    return { ok: false, error: '找不到這個禮包序號' };
  });
}



