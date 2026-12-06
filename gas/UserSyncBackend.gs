/**
 * HYJ 刷題平台 — 使用者帳號（Google 登入 + Gmail 驗證碼註冊）與跨站刷題進度同步後端
 * 搭配 Google Sheets + Google Apps Script Web App 使用
 *
 * 【首次設定步驟】
 * 1. 新建一份 Google 試算表，點「擴充功能 -> Apps Script」，貼上本程式存檔。
 * 2. 在上方函式下拉選單選擇 `setupDatabase` 按「執行」，完成授權後會自動建立 4 個工作表。
 * 3. 若要啟用「Google 一鍵登入」，請在下方 `setupGoogleClientId` 填入你的 Client ID 並執行一次，
 *    或到「專案設定 -> 指令碼屬性」新增 `GOOGLE_CLIENT_ID`。
 * 4. 點右上角「部署 -> 新增部署作業 -> 網頁應用程式」：
 *    - 執行身分：我（Me）
 *    - 誰可以存取：所有人（Anyone）
 * 5. 複製產出的 `/exec` 網址，貼到 `create-by-hyj/admin.html` 的「會員同步橋接設定」中。
 */

const SHEET_NAMES = {
  USERS: 'Users',
  OTPS: 'OtpCodes',
  PROGRESS: 'QuizProgress',
  LOGS: 'PracticeLogs'
};

const TOKEN_TTL_MS = 30 * 24 * 60 * 60 * 1000; // 30 天
const OTP_TTL_MS = 10 * 60 * 1000;            // 10 分鐘
const OTP_COOLDOWN_MS = 60 * 1000;            // 60 秒冷卻
const OTP_DAILY_MAX_PER_EMAIL = 5;            // 同一信箱每日最多寄 5 封
const OTP_MAX_ATTEMPTS = 5;                   // 單組驗證碼最多試錯 5 次

/**
 * 【首次執行】自動建立 4 個資料表與標題列
 */
function setupDatabase() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const schemas = {
    [SHEET_NAMES.USERS]: [
      'userId', 'email', 'nickname', 'authProvider', 'googleSub',
      'salt', 'passwordHash', 'verified', 'bookmarksJson', 'createdAt', 'lastLoginAt'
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
    ]
  };

  Object.keys(schemas).forEach(name => {
    let sheet = ss.getSheetByName(name);
    if (!sheet) {
      sheet = ss.insertSheet(name);
    }
    if (sheet.getLastRow() === 0) {
      sheet.appendRow(schemas[name]);
      sheet.setFrozenRows(1);
    }
  });

  // 自動初始化伺服器密鑰（存於 PropertiesService）
  getOrCreateSecret_('TOKEN_SECRET');
  getOrCreateSecret_('SERVER_PEPPER');
  Logger.log('資料庫與安全密鑰初始化完成！');
}

/**
 * 【選用輔助函式】把你的 Google OAuth Client ID 存入指令碼屬性
 * 使用前請將下面引號內容換成自己的 Client ID，再執行一次即可
 */
function setupGoogleClientId() {
  const clientId = '請在這裡貼上你的_CLIENT_ID.apps.googleusercontent.com';
  if (!clientId || clientId.includes('請在這裡貼上')) {
    throw new Error('請先填入有效的 Google Client ID');
  }
  PropertiesService.getScriptProperties().setProperty('GOOGLE_CLIENT_ID', clientId.trim());
  Logger.log('GOOGLE_CLIENT_ID 已儲存完成');
}

function doGet(e) {
  const action = (e && e.parameter && e.parameter.action) || 'ping';
  if (action === 'ping') {
    const hasClientId = Boolean(getGoogleClientId_());
    let emailAvailable = false;
    try {
      emailAvailable = MailApp.getRemainingDailyQuota() > 2;
    } catch (err) {}
    return jsonOut_({
      ok: true,
      service: 'hyj-user-sync',
      googleLoginReady: hasClientId,
      emailOtpReady: emailAvailable
    });
  }
  return jsonOut_({ ok: false, error: 'Unsupported GET action' });
}

function doPost(e) {
  try {
    const raw = (e && e.postData && e.postData.contents) || '{}';
    const body = JSON.parse(raw);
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
      case 'logPractice':
        return jsonOut_(handleLogPractice_(body));
      default:
        return jsonOut_({ ok: false, error: '未知的操作類型：' + action });
    }
  } catch (err) {
    return jsonOut_({ ok: false, error: err.message || String(err) });
  }
}

// ================= 1. 帳號認證與 Gmail OTP =================

function handleSendOtp_(body) {
  const email = normalizeEmail_(body.email);
  const purpose = body.purpose === 'reset' ? 'reset' : 'register';
  if (!isValidEmail_(email)) throw new Error('請輸入有效的 Email 格式');

  let remainingQuota = 0;
  try {
    remainingQuota = MailApp.getRemainingDailyQuota();
  } catch (err) {
    remainingQuota = 0;
  }
  if (remainingQuota < 2) {
    throw new Error('今日系統驗證信寄送名額已達上限，請改用「Google 帳號登入」或明天再試');
  }

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userRow = findRowByColumn_(ss.getSheetByName(SHEET_NAMES.USERS), 2, email);

    if (purpose === 'register' && userRow) {
      throw new Error('此 Email 已經註冊過，請直接登入（若忘記密碼可使用重設功能）');
    }
    if (purpose === 'reset' && !userRow) {
      throw new Error('查無此 Email 的註冊紀錄');
    }

    const otpSheet = ss.getSheetByName(SHEET_NAMES.OTPS);
    const now = Date.now();
    const todayStr = Utilities.formatDate(new Date(now), 'Asia/Taipei', 'yyyy-MM-dd');
    const existingOtp = findRowByTwoColumns_(otpSheet, 1, email, 2, purpose);

    let sendCount = 1;
    if (existingOtp) {
      const lastSent = Number(existingOtp.values[7]) || 0;
      const prevDate = String(existingOtp.values[6] || '');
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

    const code = String(Math.floor(100000 + Math.random() * 900000));
    const pepper = getOrCreateSecret_('SERVER_PEPPER');
    const codeHash = sha256Hex_(`${email}:${purpose}:${code}:${pepper}`);
    const expiresAt = now + OTP_TTL_MS;

    const rowData = [
      email, purpose, codeHash, expiresAt, 0, sendCount, todayStr, now, 'FALSE'
    ];
    if (existingOtp) {
      otpSheet.getRange(existingOtp.rowIndex, 1, 1, rowData.length).setValues([rowData]);
    } else {
      otpSheet.appendRow(rowData);
    }

    const purposeLabel = purpose === 'reset' ? '重設密碼' : '帳號註冊';
    const htmlBody = `
      <div style="font-family:system-ui,-apple-system,sans-serif;max-width:480px;margin:0 auto;padding:24px;border:1px solid #e2e8f0;border-radius:12px;">
        <h2 style="margin:0 0 12px;color:#0f172a;">HYJ 刷題平台 — ${purposeLabel}驗證碼</h2>
        <p style="color:#475569;font-size:14px;line-height:1.6;">
          你正在申請「${purposeLabel}」，請在網頁上輸入以下 6 位數驗證碼（10 分鐘內有效）：
        </p>
        <div style="margin:20px 0;padding:16px;background:#f1f5f9;border-radius:10px;text-align:center;font-size:32px;font-weight:700;letter-spacing:8px;color:#2563eb;">
          ${code}
        </div>
        <p style="color:#64748b;font-size:12px;">
          若非本人操作，請忽略這封信件即可。請勿將驗證碼轉交他人。
        </p>
      </div>
    `;

    MailApp.sendEmail({
      to: email,
      subject: `【HYJ 刷題平台】${purposeLabel}驗證碼：${code}`,
      htmlBody: htmlBody,
      name: 'HYJ 刷題平台'
    });

    return { ok: true, cooldownSec: 60 };
  });
}

function handleRegister_(body) {
  const email = normalizeEmail_(body.email);
  const otp = String(body.otp || '').trim();
  const password = String(body.password || '');
  const nickname = String(body.nickname || '').trim() || email.split('@')[0];

  if (!isValidEmail_(email)) throw new Error('請輸入有效的 Email');
  if (!/^\d{6}$/.test(otp)) throw new Error('請輸入 6 位數字驗證碼');
  if (password.length < 6) throw new Error('密碼長度至少需 6 個字元');
  if (nickname.length > 30) throw new Error('暱稱不可超過 30 個字元');

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = ss.getSheetByName(SHEET_NAMES.USERS);
    if (findRowByColumn_(userSheet, 2, email)) {
      throw new Error('此 Email 已註冊，請直接登入');
    }

    verifyAndConsumeOtp_(ss.getSheetByName(SHEET_NAMES.OTPS), email, 'register', otp);

    const now = Date.now();
    const userId = 'u_' + Utilities.getUuid().replace(/-/g, '').slice(0, 16);
    const salt = Utilities.getUuid().replace(/-/g, '').slice(0, 16);
    const pwdHash = hashPassword_(password, salt);

    userSheet.appendRow([
      userId, email, nickname, 'email', '', salt, pwdHash, 'TRUE', '[]', now, now
    ]);

    const userObj = { userId, email, nickname, authProvider: 'email' };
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
    const userSheet = ss.getSheetByName(SHEET_NAMES.USERS);
    const userRow = findRowByColumn_(userSheet, 2, email);
    if (!userRow) throw new Error('查無此信箱帳號');

    verifyAndConsumeOtp_(ss.getSheetByName(SHEET_NAMES.OTPS), email, 'reset', otp);

    const salt = Utilities.getUuid().replace(/-/g, '').slice(0, 16);
    const pwdHash = hashPassword_(newPassword, salt);
    userSheet.getRange(userRow.rowIndex, 6, 1, 2).setValues([[salt, pwdHash]]);
    if (String(userRow.values[3]) === 'google') {
      userSheet.getRange(userRow.rowIndex, 4).setValue('both');
    }

    return { ok: true };
  });
}

function handleLogin_(body) {
  const email = normalizeEmail_(body.email);
  const password = String(body.password || '');
  if (!isValidEmail_(email) || !password) throw new Error('請輸入 Email 與密碼');

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = ss.getSheetByName(SHEET_NAMES.USERS);
    const userRow = findRowByColumn_(userSheet, 2, email);
    if (!userRow) throw new Error('帳號或密碼錯誤');

    const salt = String(userRow.values[5] || '');
    const storedHash = String(userRow.values[6] || '');
    const authProvider = String(userRow.values[3] || 'email');

    if (!storedHash || !salt) {
      throw new Error('此帳號先前使用 Google 登入，請點擊「使用 Google 帳號登入」或先點忘記密碼設定密碼');
    }

    const inputHash = hashPassword_(password, salt);
    if (!safeEqual_(inputHash, storedHash)) {
      throw new Error('帳號或密碼錯誤');
    }

    const now = Date.now();
    userSheet.getRange(userRow.rowIndex, 11).setValue(now);

    const userObj = {
      userId: String(userRow.values[0]),
      email: String(userRow.values[1]),
      nickname: String(userRow.values[2]),
      authProvider
    };
    const bookmarks = safeParseJson_(userRow.values[8], []);
    const progress = loadUserProgressMap_(ss.getSheetByName(SHEET_NAMES.PROGRESS), userObj.userId);
    const token = issueToken_(userObj);

    return { ok: true, token, user: userObj, progress, bookmarks };
  });
}

function handleGoogleLogin_(body) {
  const credential = String(body.credential || '').trim();
  if (!credential) throw new Error('缺少 Google 登入憑證');

  const expectedClientId = getGoogleClientId_();
  if (!expectedClientId) {
    throw new Error('後端尚未設定 GOOGLE_CLIENT_ID，請管理員在 Apps Script 指令碼屬性中完成設定');
  }

  const verifyUrl = 'https://oauth2.googleapis.com/tokeninfo?id_token=' + encodeURIComponent(credential);
  const res = UrlFetchApp.fetch(verifyUrl, { method: 'get', muteHttpExceptions: true });
  if (res.getResponseCode() !== 200) {
    throw new Error('Google 憑證驗證失敗或已過期，請重新登入');
  }
  const info = JSON.parse(res.getContentText());

  if (info.aud !== expectedClientId) {
    throw new Error('Google Client ID 不相符（aud mismatch）');
  }
  const verified = info.email_verified === true || info.email_verified === 'true';
  if (!verified || !info.email || !info.sub) {
    throw new Error('此 Google 帳號信箱未完成驗證');
  }

  const email = normalizeEmail_(info.email);
  const googleSub = String(info.sub);
  const googleName = String(info.name || email.split('@')[0]).slice(0, 30);

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = ss.getSheetByName(SHEET_NAMES.USERS);
    const now = Date.now();

    let userRow = findRowByColumn_(userSheet, 5, googleSub);
    if (!userRow) {
      userRow = findRowByColumn_(userSheet, 2, email);
    }

    let userObj;
    let bookmarks = [];

    if (userRow) {
      const existingProvider = String(userRow.values[3] || 'email');
      const nextProvider = existingProvider === 'email' ? 'both' : existingProvider;
      userSheet.getRange(userRow.rowIndex, 4, 1, 2).setValues([[nextProvider, googleSub]]);
      userSheet.getRange(userRow.rowIndex, 8).setValue('TRUE');
      userSheet.getRange(userRow.rowIndex, 11).setValue(now);

      userObj = {
        userId: String(userRow.values[0]),
        email: String(userRow.values[1]),
        nickname: String(userRow.values[2]) || googleName,
        authProvider: nextProvider
      };
      bookmarks = safeParseJson_(userRow.values[8], []);
    } else {
      const userId = 'g_' + googleSub.slice(0, 20);
      userSheet.appendRow([
        userId, email, googleName, 'google', googleSub, '', '', 'TRUE', '[]', now, now
      ]);
      userObj = {
        userId,
        email,
        nickname: googleName,
        authProvider: 'google'
      };
    }

    const progress = loadUserProgressMap_(ss.getSheetByName(SHEET_NAMES.PROGRESS), userObj.userId);
    const token = issueToken_(userObj);

    return { ok: true, token, user: userObj, progress, bookmarks };
  });
}

// ================= 2. 刷題進度與書籤同步 =================

function handleGetProgress_(body) {
  const session = verifyToken_(body.token);
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const userSheet = ss.getSheetByName(SHEET_NAMES.USERS);
  const userRow = findRowByColumn_(userSheet, 1, session.uid);
  if (!userRow) throw new Error('帳號不存在或已被移除，請重新登入');

  const userObj = {
    userId: String(userRow.values[0]),
    email: String(userRow.values[1]),
    nickname: String(userRow.values[2]),
    authProvider: String(userRow.values[3] || 'email')
  };
  const bookmarks = safeParseJson_(userRow.values[8], []);
  const progress = loadUserProgressMap_(ss.getSheetByName(SHEET_NAMES.PROGRESS), userObj.userId);
  return { ok: true, user: userObj, progress, bookmarks };
}

function handleSyncProgress_(body) {
  const session = verifyToken_(body.token);
  const items = Array.isArray(body.items) ? body.items : (body.quizId ? [body] : []);
  if (items.length === 0) throw new Error('缺少欲同步的科目資料');

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const progSheet = ss.getSheetByName(SHEET_NAMES.PROGRESS);
    const saved = {};
    const now = Date.now();

    items.forEach(item => {
      const quizId = String(item.quizId || '').trim().slice(0, 64);
      if (!quizId) return;

      const rowKey = `${session.uid}__${quizId}`;
      const existing = findRowByColumn_(progSheet, 1, rowKey);

      let wrongIds = normalizeIdArray_(item.wrongIds);
      let doneIds = normalizeIdArray_(item.doneIds);
      let totalQuestions = Math.max(0, Number(item.totalQuestions) || 0);
      let attemptCount = Math.max(0, Number(item.attemptCount) || 0);
      let lastScope = String(item.lastScope || '').slice(0, 64);
      let lastVisitedAt = Math.max(0, Number(item.lastVisitedAt) || 0);
      const clientUpdatedAt = Math.max(0, Number(item.updatedAt) || now);
      const mergeGuest = Boolean(item.mergeGuest);

      if (existing) {
        const prevWrong = safeParseJson_(existing.values[3], []);
        const prevDone = safeParseJson_(existing.values[4], []);
        const prevTotal = Number(existing.values[5]) || 0;
        const prevAttempts = Number(existing.values[6]) || 0;
        const prevScope = String(existing.values[7] || '');
        const prevVisited = Number(existing.values[8]) || 0;
        const prevUpdated = Number(existing.values[9]) || 0;

        if (mergeGuest) {
          wrongIds = unionIds_(prevWrong, wrongIds);
          doneIds = unionIds_(prevDone, doneIds);
          attemptCount = Math.max(prevAttempts, attemptCount);
          totalQuestions = Math.max(prevTotal, totalQuestions);
          lastVisitedAt = Math.max(prevVisited, lastVisitedAt);
          if (!lastScope) lastScope = prevScope;
        } else if (clientUpdatedAt < prevUpdated) {
          // 雲端版本比這台裝置還新，保留雲端資料不倒退覆蓋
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
          if (item.wrongIds === undefined) wrongIds = prevWrong;
          if (item.doneIds === undefined) doneIds = prevDone;
          totalQuestions = totalQuestions || prevTotal;
          attemptCount = Math.max(prevAttempts, attemptCount);
          lastVisitedAt = Math.max(prevVisited, lastVisitedAt);
          if (!lastScope) lastScope = prevScope;
        }

        const nextUpdated = Math.max(now, clientUpdatedAt);
        const rowData = [
          rowKey, session.uid, quizId,
          JSON.stringify(wrongIds), JSON.stringify(doneIds),
          totalQuestions, attemptCount, lastScope, lastVisitedAt, nextUpdated
        ];
        progSheet.getRange(existing.rowIndex, 1, 1, rowData.length).setValues([rowData]);
        saved[quizId] = {
          wrongIds, doneIds, totalQuestions, attemptCount, lastScope, lastVisitedAt, updatedAt: nextUpdated
        };
      } else {
        const nextUpdated = Math.max(now, clientUpdatedAt);
        const rowData = [
          rowKey, session.uid, quizId,
          JSON.stringify(wrongIds), JSON.stringify(doneIds),
          totalQuestions, attemptCount, lastScope, lastVisitedAt, nextUpdated
        ];
        progSheet.appendRow(rowData);
        saved[quizId] = {
          wrongIds, doneIds, totalQuestions, attemptCount, lastScope, lastVisitedAt, updatedAt: nextUpdated
        };
      }
    });

    return { ok: true, saved };
  });
}

function handleSyncBookmarks_(body) {
  const session = verifyToken_(body.token);
  const bookmarks = Array.isArray(body.bookmarks)
    ? body.bookmarks.map(x => String(x)).slice(0, 200)
    : [];

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const userSheet = ss.getSheetByName(SHEET_NAMES.USERS);
    const userRow = findRowByColumn_(userSheet, 1, session.uid);
    if (!userRow) throw new Error('帳號不存在');
    userSheet.getRange(userRow.rowIndex, 9).setValue(JSON.stringify(bookmarks));
    return { ok: true, bookmarks };
  });
}

function handleLogPractice_(body) {
  const session = verifyToken_(body.token);
  const quizId = String(body.quizId || '').trim().slice(0, 64);
  if (!quizId) throw new Error('缺少 quizId');

  return withLock_(() => {
    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const logSheet = ss.getSheetByName(SHEET_NAMES.LOGS);
    logSheet.appendRow([
      Utilities.formatDate(new Date(), 'Asia/Taipei', 'yyyy-MM-dd HH:mm:ss'),
      session.uid,
      quizId,
      String(body.mode || 'practice').slice(0, 24),
      String(body.scope || 'all').slice(0, 48),
      Math.max(0, Number(body.correct) || 0),
      Math.max(0, Number(body.wrong) || 0)
    ]);
    return { ok: true };
  });
}

// ================= 3. 工具與安全驗證函式 =================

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
  const inputHash = sha256Hex_(`${email}:${purpose}:${code}:${pepper}`);

  if (!safeEqual_(inputHash, storedHash)) {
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

function issueToken_(userObj) {
  const payload = {
    uid: userObj.userId,
    email: userObj.email,
    name: userObj.nickname,
    exp: Date.now() + TOKEN_TTL_MS
  };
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
  if (!payload.uid || Date.now() > Number(payload.exp || 0)) {
    throw new Error('登入已過期，請重新登入');
  }
  return payload;
}

function hashPassword_(password, salt) {
  const pepper = getOrCreateSecret_('SERVER_PEPPER');
  let cur = `${salt}:${password}:${pepper}`;
  for (let i = 0; i < 400; i++) {
    cur = sha256Hex_(cur);
  }
  return cur;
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

function getOrCreateSecret_(propKey) {
  const props = PropertiesService.getScriptProperties();
  let val = props.getProperty(propKey);
  if (!val) {
    val = Utilities.getUuid() + '_' + Utilities.getUuid();
    props.setProperty(propKey, val);
  }
  return val;
}

function getGoogleClientId_() {
  return (PropertiesService.getScriptProperties().getProperty('GOOGLE_CLIENT_ID') || '').trim();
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

function normalizeEmail_(email) {
  return String(email || '').trim().toLowerCase();
}

function isValidEmail_(email) {
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email);
}

function normalizeIdArray_(arr) {
  if (!Array.isArray(arr)) return [];
  const set = new Set();
  arr.forEach(v => {
    const n = Number(v);
    if (!Number.isNaN(n) && Number.isFinite(n)) set.add(n);
    else if (typeof v === 'string' && v.trim()) set.add(v.trim());
  });
  return Array.from(set).sort((a, b) => (typeof a === 'number' && typeof b === 'number' ? a - b : String(a).localeCompare(String(b))));
}

function unionIds_(a, b) {
  return normalizeIdArray_([...(a || []), ...(b || [])]);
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
