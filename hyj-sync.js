/**
 * HYJ 刷題平台 — 跨站共用帳號登入與錯題/進度雲端同步模組
 * 適用於 https://ptuucd.github.io/* 同網域下所有頁面
 */
(function (global) {
  'use strict';

  const KEYS = {
    SESSION: 'hyj_user_session_v1',
    PROGRESS: 'hyj_cloud_progress_v1',
    LOCAL_DONE: 'hyj_local_done_v1',
    LOCAL_VISITS: 'hyj_local_visits_v1',
    BOOKMARKS: 'hyj_bookmarks_v1',
    ENDPOINT: 'hyj_sync_endpoint_v1'
  };

  // 已發布題庫的 localStorage 對照表（讓入口頁可直接讀取舊網站進度並協助上雲）
  const KNOWN_QUIZ_KEYS = {
    'pe2-115up': { wrongKey: 'pe_qu_259_wrong_set_v1', totalQuestions: 259 },
    'ee-ma-125': { wrongKey: 'dl_115_wrong_set_v1', totalQuestions: 180 },
    'na-q': { wrongKey: 'qu_allout_defense_115_wrong_v1', totalQuestions: 268 },
    'qu2-hea-workbook-': { wrongKey: 'qu2_hea_workbook_wrong_v1', totalQuestions: 40 },
    'ee115-2-C-1-2': { wrongKey: 'ind_wiring_c1c2_wrong_v1', totalQuestions: 131 }
  };

  const HUB_DATA_JSON_URL = 'https://ptuucd.github.io/create-by-hyj/data.json';

  const state = {
    apiUrl: '',
    googleClientId: '',
    session: null,
    progressMap: {},
    attachedQuiz: null,
    dirtyQueue: {},
    debounceTimers: {},
    listeners: [],
    modalInjected: false,
    badgeEl: null,
    gisLoaded: false,
    gisLoadingPromise: null,
    otpCooldownTimer: null,
    otpCooldownSec: 0,
    syncState: 'idle' // idle | syncing | synced | error
  };

  function safeReadJson(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      if (!raw) return fallback;
      const val = JSON.parse(raw);
      return val !== null && val !== undefined ? val : fallback;
    } catch (e) {
      return fallback;
    }
  }

  function safeWriteJson(key, val) {
    try {
      localStorage.setItem(key, JSON.stringify(val));
    } catch (e) {}
  }

  function escapeHtml(str) {
    return String(str || '').replace(/[&<>"']/g, m => ({
      '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
    }[m]));
  }

  function normalizeIds(arr) {
    if (!Array.isArray(arr)) return [];
    const set = new Set();
    arr.forEach(v => {
      const n = Number(v);
      if (!Number.isNaN(n) && Number.isFinite(n)) set.add(n);
      else if (typeof v === 'string' && v.trim()) set.add(v.trim());
    });
    return Array.from(set).sort((a, b) =>
      typeof a === 'number' && typeof b === 'number' ? a - b : String(a).localeCompare(String(b))
    );
  }

  function unionIds(a, b) {
    return normalizeIds([...(a || []), ...(b || [])]);
  }

  function extractQuizIdFromUrl(url) {
    if (!url || typeof url !== 'string') return '';
    try {
      const parsed = new URL(url, global.location.href);
      if (!/ptuucd\.github\.io$/i.test(parsed.hostname) && parsed.hostname !== global.location.hostname) {
        return '';
      }
      const parts = parsed.pathname.split('/').filter(Boolean);
      if (parts.length === 0) return '';
      if (parts[0] === 'create-by-hyj') return '';
      return parts[0];
    } catch (e) {
      return '';
    }
  }

  function detectCurrentQuizId() {
    const segs = global.location.pathname.split('/').filter(Boolean);
    if (segs.length > 0 && segs[0] !== 'create-by-hyj' && !segs[0].endsWith('.html')) {
      return segs[0];
    }
    return '';
  }

  function loadStoredSession() {
    const sess = safeReadJson(KEYS.SESSION, null);
    if (!sess || !sess.token || !sess.user) return null;
    if (sess.expiresAt && Date.now() > Number(sess.expiresAt)) {
      localStorage.removeItem(KEYS.SESSION);
      return null;
    }
    return sess;
  }

  function saveSession(token, user) {
    const sess = {
      token,
      user,
      expiresAt: Date.now() + 29 * 24 * 60 * 60 * 1000
    };
    state.session = sess;
    safeWriteJson(KEYS.SESSION, sess);
    notifyListeners();
    updateBadgeUI();
  }

  function clearSession() {
    state.session = null;
    try {
      localStorage.removeItem(KEYS.SESSION);
    } catch (e) {}
    state.syncState = 'idle';
    notifyListeners();
    updateBadgeUI();
  }

  function notifyListeners() {
    state.listeners.forEach(fn => {
      try {
        fn({
          user: state.session ? state.session.user : null,
          progressMap: state.progressMap,
          syncState: state.syncState
        });
      } catch (e) {}
    });
  }

  async function callApi(payload, options = {}) {
    if (!state.apiUrl) {
      throw new Error('管理員尚未設定會員同步資料庫網址');
    }
    const fetchOpts = {
      method: 'POST',
      headers: { 'Content-Type': 'text/plain;charset=utf-8' },
      body: JSON.stringify(payload)
    };
    if (options.keepalive) fetchOpts.keepalive = true;

    const res = await fetch(state.apiUrl, fetchOpts);
    const data = await res.json();
    if (!data || !data.ok) {
      const msg = (data && data.error) || '雲端請求失敗';
      if (/憑證|過期|不存在/.test(msg)) {
        clearSession();
      }
      throw new Error(msg);
    }
    return data;
  }

  async function resolveEndpoints(opts = {}) {
    if (opts.userSyncApiUrl !== undefined) state.apiUrl = String(opts.userSyncApiUrl || '').trim();
    if (opts.googleClientId !== undefined) state.googleClientId = String(opts.googleClientId || '').trim();

    if (state.apiUrl || state.googleClientId) {
      safeWriteJson(KEYS.ENDPOINT, {
        userSyncApiUrl: state.apiUrl,
        googleClientId: state.googleClientId,
        updatedAt: Date.now()
      });
      return;
    }

    const cached = safeReadJson(KEYS.ENDPOINT, null);
    if (cached) {
      state.apiUrl = String(cached.userSyncApiUrl || '').trim();
      state.googleClientId = String(cached.googleClientId || '').trim();
    }

    if (opts.skipRemoteConfig) return;

    // 若是在獨立題庫站（或緩存超過 5 分鐘），向入口站 data.json 讀取最新後端設定
    const stale = !cached || (Date.now() - (cached.updatedAt || 0) > 5 * 60 * 1000);
    if (stale && /^https?:/i.test(global.location.protocol)) {
      const dataUrl = global.location.pathname.includes('/create-by-hyj/')
        ? `./data.json?t=${Date.now()}`
        : `${HUB_DATA_JSON_URL}?t=${Date.now()}`;
      try {
        const res = await fetch(dataUrl, { cache: 'no-store' });
        if (res.ok) {
          const json = await res.json();
          if (json && typeof json === 'object') {
            if (json.userSyncApiUrl) state.apiUrl = String(json.userSyncApiUrl).trim();
            if (json.googleClientId) state.googleClientId = String(json.googleClientId).trim();
            safeWriteJson(KEYS.ENDPOINT, {
              userSyncApiUrl: state.apiUrl,
              googleClientId: state.googleClientId,
              updatedAt: Date.now()
            });
          }
        }
      } catch (e) {}
    }
  }

  function readLocalKnownSnapshot(quizId) {
    const cfg = KNOWN_QUIZ_KEYS[quizId];
    const doneMap = safeReadJson(KEYS.LOCAL_DONE, {});
    const visitMap = safeReadJson(KEYS.LOCAL_VISITS, {});
    const cloud = state.progressMap[quizId] || null;

    let localWrong = null;
    if (cfg && cfg.wrongKey) {
      const rawArr = safeReadJson(cfg.wrongKey, null);
      if (Array.isArray(rawArr)) localWrong = normalizeIds(rawArr);
    }

    const localDone = Array.isArray(doneMap[quizId]) ? normalizeIds(doneMap[quizId]) : null;
    const localVisit = Number(visitMap[quizId]) || 0;

    return {
      wrongIds: localWrong !== null ? localWrong : (cloud ? cloud.wrongIds || [] : []),
      doneIds: localDone !== null ? localDone : (cloud ? cloud.doneIds || [] : []),
      totalQuestions: (cfg && cfg.totalQuestions) || (cloud && cloud.totalQuestions) || 0,
      lastVisitedAt: Math.max(localVisit, (cloud && cloud.lastVisitedAt) || 0),
      hasLocalData: Boolean((localWrong && localWrong.length > 0) || (localDone && localDone.length > 0) || localVisit > 0)
    };
  }

  function applyCloudToLocalStorage(progressMap) {
    if (!progressMap || typeof progressMap !== 'object') return;
    state.progressMap = progressMap;
    safeWriteJson(KEYS.PROGRESS, progressMap);

    const doneMap = safeReadJson(KEYS.LOCAL_DONE, {});
    const visitMap = safeReadJson(KEYS.LOCAL_VISITS, {});

    Object.keys(progressMap).forEach(qid => {
      const entry = progressMap[qid];
      if (!entry) return;
      const cfg = KNOWN_QUIZ_KEYS[qid];
      if (cfg && cfg.wrongKey && Array.isArray(entry.wrongIds)) {
        safeWriteJson(cfg.wrongKey, normalizeIds(entry.wrongIds));
      }
      if (Array.isArray(entry.doneIds)) {
        doneMap[qid] = normalizeIds(entry.doneIds);
      }
      if (entry.lastVisitedAt) {
        visitMap[qid] = Math.max(Number(visitMap[qid]) || 0, Number(entry.lastVisitedAt) || 0);
      }
    });

    safeWriteJson(KEYS.LOCAL_DONE, doneMap);
    safeWriteJson(KEYS.LOCAL_VISITS, visitMap);

    if (state.attachedQuiz && progressMap[state.attachedQuiz.quizId]) {
      const mine = progressMap[state.attachedQuiz.quizId];
      if (typeof state.attachedQuiz.onCloudUpdate === 'function') {
        state.attachedQuiz.onCloudUpdate(mine);
      }
    }
    notifyListeners();
  }

  async function mergeLocalAfterAuth(cloudProgress, cloudBookmarks) {
    const mergeItems = [];
    const checkedIds = new Set(Object.keys(KNOWN_QUIZ_KEYS));
    if (state.attachedQuiz) checkedIds.add(state.attachedQuiz.quizId);

    checkedIds.forEach(qid => {
      let snap = readLocalKnownSnapshot(qid);
      if (state.attachedQuiz && state.attachedQuiz.quizId === qid && typeof state.attachedQuiz.getSnapshot === 'function') {
        const liveSnap = state.attachedQuiz.getSnapshot();
        snap = {
          wrongIds: normalizeIds(liveSnap.wrongIds),
          doneIds: normalizeIds(liveSnap.doneIds),
          totalQuestions: liveSnap.totalQuestions || snap.totalQuestions,
          lastVisitedAt: Math.max(liveSnap.lastVisitedAt || 0, snap.lastVisitedAt),
          hasLocalData: Boolean(
            (liveSnap.wrongIds && liveSnap.wrongIds.length) ||
            (liveSnap.doneIds && liveSnap.doneIds.length)
          )
        };
      }
      if (snap.hasLocalData) {
        mergeItems.push({
          quizId: qid,
          wrongIds: snap.wrongIds,
          doneIds: snap.doneIds,
          totalQuestions: snap.totalQuestions,
          lastVisitedAt: snap.lastVisitedAt,
          mergeGuest: true,
          updatedAt: Date.now()
        });
      }
    });

    // 合併個人常用書籤
    const localBm = safeReadJson(KEYS.BOOKMARKS, []);
    const mergedBm = Array.from(new Set([...(cloudBookmarks || []), ...(Array.isArray(localBm) ? localBm : [])]));
    safeWriteJson(KEYS.BOOKMARKS, mergedBm);
    if (mergedBm.length > (cloudBookmarks || []).length && state.session) {
      callApi({ action: 'syncBookmarks', token: state.session.token, bookmarks: mergedBm }).catch(() => {});
    }

    let finalMap = Object.assign({}, cloudProgress || {});
    if (mergeItems.length > 0 && state.session) {
      try {
        const res = await callApi({
          action: 'syncProgress',
          token: state.session.token,
          items: mergeItems
        });
        if (res.saved) {
          finalMap = Object.assign(finalMap, res.saved);
        }
      } catch (e) {}
    }

    applyCloudToLocalStorage(finalMap);
  }

  async function pullAllProgress() {
    if (!state.session || !state.apiUrl) return null;
    state.syncState = 'syncing';
    updateBadgeUI();
    try {
      const res = await callApi({ action: 'getProgress', token: state.session.token });
      if (res.user) {
        saveSession(state.session.token, res.user);
      }
      if (Array.isArray(res.bookmarks)) {
        const localBm = safeReadJson(KEYS.BOOKMARKS, []);
        const mergedBm = Array.from(new Set([...res.bookmarks, ...(Array.isArray(localBm) ? localBm : [])]));
        safeWriteJson(KEYS.BOOKMARKS, mergedBm);
      }
      applyCloudToLocalStorage(res.progress || {});
      state.syncState = 'synced';
      updateBadgeUI();
      return res.progress || {};
    } catch (e) {
      state.syncState = 'error';
      updateBadgeUI();
      return null;
    }
  }

  function pushQuizProgress(quizId, payload = {}, immediate = false) {
    if (!quizId) return;
    const now = Date.now();
    const wrongIds = payload.wrongIds !== undefined ? normalizeIds(payload.wrongIds) : undefined;
    const doneIds = payload.doneIds !== undefined ? normalizeIds(payload.doneIds) : undefined;

    // 永遠先更新本地快取
    const doneMap = safeReadJson(KEYS.LOCAL_DONE, {});
    if (doneIds !== undefined) {
      doneMap[quizId] = doneIds;
      safeWriteJson(KEYS.LOCAL_DONE, doneMap);
    }

    const prev = state.progressMap[quizId] || { wrongIds: [], doneIds: [], totalQuestions: 0, attemptCount: 0 };
    const nextEntry = {
      wrongIds: wrongIds !== undefined ? wrongIds : (prev.wrongIds || []),
      doneIds: doneIds !== undefined ? doneIds : (prev.doneIds || []),
      totalQuestions: payload.totalQuestions || prev.totalQuestions || 0,
      attemptCount: Math.max(Number(payload.attemptCount) || 0, prev.attemptCount || 0),
      lastScope: payload.lastScope !== undefined ? payload.lastScope : (prev.lastScope || ''),
      lastVisitedAt: Math.max(Number(payload.lastVisitedAt) || 0, prev.lastVisitedAt || 0, now),
      updatedAt: now
    };
    state.progressMap[quizId] = nextEntry;
    safeWriteJson(KEYS.PROGRESS, state.progressMap);
    notifyListeners();

    if (!state.session || !state.apiUrl) return;

    state.dirtyQueue[quizId] = Object.assign({ quizId }, nextEntry);
    if (state.debounceTimers[quizId]) {
      clearTimeout(state.debounceTimers[quizId]);
    }
    if (immediate) {
      flushQuizProgress(quizId, false);
    } else {
      state.debounceTimers[quizId] = setTimeout(() => {
        flushQuizProgress(quizId, false);
      }, 4500);
    }
  }

  async function flushQuizProgress(quizId, keepalive = false) {
    const pending = state.dirtyQueue[quizId];
    if (!pending || !state.session || !state.apiUrl) return;
    delete state.dirtyQueue[quizId];
    if (state.debounceTimers[quizId]) {
      clearTimeout(state.debounceTimers[quizId]);
      delete state.debounceTimers[quizId];
    }

    state.syncState = 'syncing';
    updateBadgeUI();
    try {
      const res = await callApi({
        action: 'syncProgress',
        token: state.session.token,
        items: [pending]
      }, { keepalive });
      if (res.saved) {
        state.progressMap = Object.assign({}, state.progressMap, res.saved);
        safeWriteJson(KEYS.PROGRESS, state.progressMap);
      }
      state.syncState = 'synced';
      updateBadgeUI();
      notifyListeners();
    } catch (e) {
      // 失敗則放回 dirtyQueue 下次再補送
      state.dirtyQueue[quizId] = pending;
      state.syncState = 'error';
      updateBadgeUI();
    }
  }

  function flushAllKeepalive() {
    const keys = Object.keys(state.dirtyQueue);
    if (keys.length === 0 || !state.session || !state.apiUrl) return;
    const items = keys.map(k => state.dirtyQueue[k]);
    state.dirtyQueue = {};
    keys.forEach(k => {
      if (state.debounceTimers[k]) {
        clearTimeout(state.debounceTimers[k]);
        delete state.debounceTimers[k];
      }
    });
    callApi({
      action: 'syncProgress',
      token: state.session.token,
      items
    }, { keepalive: true }).catch(() => {});
  }

  function recordVisit(quizId) {
    if (!quizId) return;
    const now = Date.now();
    const visitMap = safeReadJson(KEYS.LOCAL_VISITS, {});
    visitMap[quizId] = now;
    safeWriteJson(KEYS.LOCAL_VISITS, visitMap);

    const snap = readLocalKnownSnapshot(quizId);
    pushQuizProgress(quizId, {
      wrongIds: snap.wrongIds,
      doneIds: snap.doneIds,
      totalQuestions: snap.totalQuestions,
      lastVisitedAt: now
    }, true);
  }

  function getQuizStats(quizId) {
    if (!quizId) return null;
    const snap = readLocalKnownSnapshot(quizId);
    const cloud = state.progressMap[quizId] || null;
    return {
      quizId,
      wrongCount: snap.wrongIds.length,
      doneCount: snap.doneIds.length,
      totalQuestions: snap.totalQuestions || (cloud && cloud.totalQuestions) || 0,
      lastVisitedAt: snap.lastVisitedAt,
      isCloudSynced: Boolean(state.session && cloud)
    };
  }

  async function syncBookmarks(bookmarks) {
    safeWriteJson(KEYS.BOOKMARKS, bookmarks);
    if (!state.session || !state.apiUrl) return;
    try {
      await callApi({
        action: 'syncBookmarks',
        token: state.session.token,
        bookmarks
      });
    } catch (e) {}
  }

  async function logPractice(payload) {
    if (!state.session || !state.apiUrl) return;
    try {
      await callApi(Object.assign({
        action: 'logPractice',
        token: state.session.token
      }, payload));
    } catch (e) {}
  }

  // ================= Auth Actions =================

  async function sendOtp(email, purpose) {
    return callApi({ action: 'sendOtp', email, purpose });
  }

  async function registerWithOtp({ email, otp, nickname, password }) {
    const res = await callApi({ action: 'register', email, otp, nickname, password });
    saveSession(res.token, res.user);
    await mergeLocalAfterAuth(res.progress || {}, res.bookmarks || []);
    return res;
  }

  async function loginWithEmail(email, password) {
    const res = await callApi({ action: 'login', email, password });
    saveSession(res.token, res.user);
    await mergeLocalAfterAuth(res.progress || {}, res.bookmarks || []);
    return res;
  }

  async function resetPasswordWithOtp({ email, otp, newPassword }) {
    return callApi({ action: 'resetPassword', email, otp, newPassword });
  }

  async function loginWithGoogleCredential(credential) {
    const res = await callApi({ action: 'googleLogin', credential });
    saveSession(res.token, res.user);
    await mergeLocalAfterAuth(res.progress || {}, res.bookmarks || []);
    return res;
  }

  // ================= Auth Modal & Floating Badge UI =================

  function injectStylesAndModal() {
    if (state.modalInjected) return;
    state.modalInjected = true;

    const style = document.createElement('style');
    style.textContent = `
      .hyj-sync-pill {
        position: fixed; right: 16px; bottom: 16px; z-index: 9990;
        background: #0f172a; color: #f8fafc; border: 1px solid #334155;
        border-radius: 999px; padding: 8px 14px; font-size: 13px; font-weight: 600;
        display: inline-flex; align-items: center; gap: 8px; cursor: pointer;
        box-shadow: 0 8px 20px rgba(15,23,42,0.22); font-family: system-ui, -apple-system, sans-serif;
        transition: transform 0.15s, background 0.15s;
      }
      .hyj-sync-pill:hover { transform: translateY(-2px); background: #1e293b; }
      .hyj-sync-dot { width: 8px; height: 8px; border-radius: 50%; background: #94a3b8; display: inline-block; }
      .hyj-sync-dot.ok { background: #22c55e; }
      .hyj-sync-dot.busy { background: #f59e0b; }
      .hyj-sync-dot.err { background: #ef4444; }
      .hyj-auth-backdrop {
        position: fixed; inset: 0; background: rgba(15,23,42,0.65); z-index: 10000;
        display: none; align-items: center; justify-content: center; padding: 16px;
        font-family: system-ui, -apple-system, sans-serif;
      }
      .hyj-auth-card {
        background: #fff; color: #1e293b; width: 100%; max-width: 430px; max-height: 92vh;
        overflow-y: auto; border-radius: 16px; padding: 24px; position: relative;
        box-shadow: 0 24px 48px rgba(0,0,0,0.25); box-sizing: border-box;
      }
      .hyj-auth-close {
        position: absolute; top: 14px; right: 14px; width: 32px; height: 32px; border-radius: 50%;
        border: none; background: #f1f5f9; color: #334155; cursor: pointer; font-size: 16px;
      }
      .hyj-auth-close:hover { background: #e2e8f0; }
      .hyj-auth-tabs { display: flex; gap: 6px; margin: 12px 0 16px; background: #f1f5f9; padding: 4px; border-radius: 10px; }
      .hyj-auth-tab {
        flex: 1; border: none; background: transparent; padding: 8px 6px; border-radius: 7px;
        cursor: pointer; font-size: 13px; font-weight: 600; color: #475569; font-family: inherit;
      }
      .hyj-auth-tab.active { background: #fff; color: #0f172a; box-shadow: 0 1px 4px rgba(0,0,0,0.08); }
      .hyj-fg { margin-bottom: 12px; }
      .hyj-fg label { display: block; font-size: 12px; font-weight: 600; color: #475569; margin-bottom: 4px; }
      .hyj-fg input {
        width: 100%; padding: 9px 11px; border: 1px solid #cbd5e1; border-radius: 8px;
        font-size: 14px; box-sizing: border-box; font-family: inherit;
      }
      .hyj-fg input:focus { outline: none; border-color: #2563eb; }
      .hyj-row { display: flex; gap: 8px; align-items: stretch; }
      .hyj-btn {
        background: #2563eb; color: #fff; border: none; border-radius: 8px; padding: 10px 14px;
        font-size: 14px; font-weight: 600; cursor: pointer; font-family: inherit;
      }
      .hyj-btn:hover { background: #1d4ed8; }
      .hyj-btn:disabled { background: #94a3b8; cursor: not-allowed; }
      .hyj-btn-outline { background: #fff; color: #334155; border: 1px solid #cbd5e1; }
      .hyj-btn-outline:hover { background: #f8fafc; }
      .hyj-btn-danger { background: #dc2626; }
      .hyj-btn-danger:hover { background: #b91c1c; }
      .hyj-divider { display: flex; align-items: center; gap: 10px; margin: 14px 0; font-size: 12px; color: #94a3b8; }
      .hyj-divider::before, .hyj-divider::after { content: ''; flex: 1; height: 1px; background: #e2e8f0; }
      .hyj-status { font-size: 13px; margin-top: 10px; font-weight: 500; min-height: 18px; }
      .hyj-google-slot { display: flex; justify-content: center; min-height: 44px; align-items: center; }
    `;
    document.head.appendChild(style);

    const modal = document.createElement('div');
    modal.id = 'hyj-auth-modal';
    modal.className = 'hyj-auth-backdrop';
    modal.setAttribute('role', 'dialog');
    modal.setAttribute('aria-modal', 'true');
    modal.innerHTML = `
      <div class="hyj-auth-card">
        <button type="button" class="hyj-auth-close" id="hyj-auth-close-btn" title="關閉">✕</button>
        <div id="hyj-auth-logged-in" style="display:none;">
          <h3 style="margin:0 0 6px;font-size:19px;">☁️ 跨站同步帳號</h3>
          <p style="margin:0 0 14px;font-size:13px;color:#64748b;">你在所有 <code>ptuucd.github.io</code> 刷題網站的錯題本與進度都會自動備份到雲端。</p>
          <div style="background:#f8fafc;border:1px solid #e2e8f0;border-radius:10px;padding:12px 14px;margin-bottom:14px;">
            <div style="font-weight:700;font-size:15px;" id="hyj-user-name-display"></div>
            <div style="font-size:13px;color:#64748b;margin-top:2px;" id="hyj-user-email-display"></div>
            <div style="font-size:12px;color:#16a34a;margin-top:6px;" id="hyj-user-sync-summary"></div>
          </div>
          <div style="display:flex;gap:8px;flex-wrap:wrap;">
            <button type="button" class="hyj-btn" style="flex:1;" id="hyj-manual-pull-btn">🔄 立即從雲端拉取同步</button>
            <button type="button" class="hyj-btn hyj-btn-danger" id="hyj-logout-btn">登出</button>
          </div>
          <div class="hyj-status" id="hyj-account-status"></div>
        </div>

        <div id="hyj-auth-guest">
          <h3 style="margin:0 0 4px;font-size:19px;">👤 學生帳號登入 / 註冊</h3>
          <p style="margin:0 0 12px;font-size:13px;color:#64748b;">登入後在所有刷題網站都能自動儲存錯題本與進度，換手機、電腦都不遺失。</p>

          <div id="hyj-google-wrap">
            <div id="hyj-google-btn-slot" class="hyj-google-slot"></div>
            <p id="hyj-google-hint" style="margin:4px 0 0;font-size:11px;color:#94a3b8;text-align:center;"></p>
            <div class="hyj-divider">或使用 Email 帳號</div>
          </div>

          <div class="hyj-auth-tabs">
            <button type="button" class="hyj-auth-tab active" data-tab="login">密碼登入</button>
            <button type="button" class="hyj-auth-tab" data-tab="register">Email 驗證註冊</button>
            <button type="button" class="hyj-auth-tab" data-tab="reset">忘記密碼</button>
          </div>

          <!-- Login Form -->
          <div id="hyj-panel-login">
            <div class="hyj-fg">
              <label>Email 信箱</label>
              <input type="email" id="hyj-login-email" placeholder="name@gmail.com" />
            </div>
            <div class="hyj-fg">
              <label>密碼</label>
              <input type="password" id="hyj-login-pwd" placeholder="輸入密碼" />
            </div>
            <button type="button" class="hyj-btn" style="width:100%;" id="hyj-login-submit">登入並同步</button>
          </div>

          <!-- Register Form -->
          <div id="hyj-panel-register" style="display:none;">
            <div class="hyj-fg">
              <label>Email 信箱（將透過 Gmail 寄送 6 位數驗證碼）</label>
              <div class="hyj-row">
                <input type="email" id="hyj-reg-email" placeholder="name@gmail.com" style="flex:1;" />
                <button type="button" class="hyj-btn hyj-btn-outline" style="flex-shrink:0;font-size:12px;" id="hyj-reg-send-otp">寄送驗證碼</button>
              </div>
            </div>
            <div class="hyj-fg">
              <label>6 位數驗證碼（請於 10 分鐘內輸入，沒收到請查垃圾信）</label>
              <input type="text" id="hyj-reg-otp" maxlength="6" placeholder="例如：123456" />
            </div>
            <div class="hyj-fg">
              <label>顯示暱稱</label>
              <input type="text" id="hyj-reg-nick" maxlength="30" placeholder="例如：小華" />
            </div>
            <div class="hyj-fg">
              <label>設定密碼（至少 6 碼）</label>
              <input type="password" id="hyj-reg-pwd" placeholder="請設定密碼" />
            </div>
            <button type="button" class="hyj-btn" style="width:100%;" id="hyj-reg-submit">驗證並完成註冊</button>
          </div>

          <!-- Reset Password Form -->
          <div id="hyj-panel-reset" style="display:none;">
            <div class="hyj-fg">
              <label>已註冊的 Email 信箱</label>
              <div class="hyj-row">
                <input type="email" id="hyj-rst-email" placeholder="name@gmail.com" style="flex:1;" />
                <button type="button" class="hyj-btn hyj-btn-outline" style="flex-shrink:0;font-size:12px;" id="hyj-rst-send-otp">寄送驗證碼</button>
              </div>
            </div>
            <div class="hyj-fg">
              <label>6 位數驗證碼</label>
              <input type="text" id="hyj-rst-otp" maxlength="6" placeholder="123456" />
            </div>
            <div class="hyj-fg">
              <label>設定新密碼（至少 6 碼）</label>
              <input type="password" id="hyj-rst-pwd" placeholder="請輸入新密碼" />
            </div>
            <button type="button" class="hyj-btn" style="width:100%;" id="hyj-rst-submit">確認重設密碼</button>
          </div>

          <div class="hyj-status" id="hyj-auth-status"></div>
          <p style="margin:12px 0 0;font-size:11px;color:#94a3b8;line-height:1.5;">
            隱私說明：僅會讀取你的 Email 與顯示暱稱用於跨裝置識別與儲存錯題本，不會存取其他 Google 資料。
          </p>
        </div>
      </div>
    `;
    document.body.appendChild(modal);

    modal.addEventListener('click', e => {
      if (e.target === modal) closeAuthModal();
    });
    document.addEventListener('keydown', e => {
      if (e.key === 'Escape' && modal.style.display === 'flex') {
        closeAuthModal();
      }
    });
    document.getElementById('hyj-auth-close-btn').onclick = closeAuthModal;

    modal.querySelectorAll('.hyj-auth-tab').forEach(btn => {
      btn.onclick = () => {
        const tab = btn.dataset.tab;
        modal.querySelectorAll('.hyj-auth-tab').forEach(t => t.classList.toggle('active', t === btn));
        ['login', 'register', 'reset'].forEach(p => {
          document.getElementById(`hyj-panel-${p}`).style.display = p === tab ? 'block' : 'none';
        });
        setAuthStatus('', '#475569');
      };
    });

    document.getElementById('hyj-login-submit').onclick = async () => {
      const btn = document.getElementById('hyj-login-submit');
      const email = document.getElementById('hyj-login-email').value.trim();
      const pwd = document.getElementById('hyj-login-pwd').value;
      if (!email || !pwd) return setAuthStatus('請輸入 Email 與密碼', '#dc2626');
      btn.disabled = true;
      setAuthStatus('正在登入並同步資料...', '#2563eb');
      try {
        await loginWithEmail(email, pwd);
        setAuthStatus('登入成功！已同步你的刷題紀錄。', '#16a34a');
        setTimeout(() => closeAuthModal(), 800);
      } catch (err) {
        setAuthStatus(err.message, '#dc2626');
      } finally {
        btn.disabled = false;
      }
    };

    const handleSendOtpClick = async (emailInputId, purpose, btnEl) => {
      if (state.otpCooldownSec > 0) return;
      const email = document.getElementById(emailInputId).value.trim();
      if (!email) return setAuthStatus('請先輸入 Email 信箱', '#dc2626');
      btnEl.disabled = true;
      setAuthStatus('正在透過 Gmail 寄送驗證碼...', '#2563eb');
      try {
        const res = await sendOtp(email, purpose);
        setAuthStatus('驗證碼已寄出，請至信箱收信（若沒看到請檢查垃圾信件匣）！', '#16a34a');
        startOtpCooldown(res.cooldownSec || 60);
      } catch (err) {
        btnEl.disabled = false;
        setAuthStatus(err.message, '#dc2626');
      }
    };

    document.getElementById('hyj-reg-send-otp').onclick = function () {
      handleSendOtpClick('hyj-reg-email', 'register', this);
    };
    document.getElementById('hyj-rst-send-otp').onclick = function () {
      handleSendOtpClick('hyj-rst-email', 'reset', this);
    };

    document.getElementById('hyj-reg-submit').onclick = async () => {
      const btn = document.getElementById('hyj-reg-submit');
      const email = document.getElementById('hyj-reg-email').value.trim();
      const otp = document.getElementById('hyj-reg-otp').value.trim();
      const nickname = document.getElementById('hyj-reg-nick').value.trim();
      const password = document.getElementById('hyj-reg-pwd').value;
      btn.disabled = true;
      setAuthStatus('正在驗證並建立帳號...', '#2563eb');
      try {
        await registerWithOtp({ email, otp, nickname, password });
        setAuthStatus('註冊成功！已自動登入並同步進度。', '#16a34a');
        setTimeout(() => closeAuthModal(), 800);
      } catch (err) {
        setAuthStatus(err.message, '#dc2626');
      } finally {
        btn.disabled = false;
      }
    };

    document.getElementById('hyj-rst-submit').onclick = async () => {
      const btn = document.getElementById('hyj-rst-submit');
      const email = document.getElementById('hyj-rst-email').value.trim();
      const otp = document.getElementById('hyj-rst-otp').value.trim();
      const newPassword = document.getElementById('hyj-rst-pwd').value;
      btn.disabled = true;
      setAuthStatus('正在重設密碼...', '#2563eb');
      try {
        await resetPasswordWithOtp({ email, otp, newPassword });
        setAuthStatus('密碼已重設成功！請使用新密碼登入。', '#16a34a');
        modal.querySelector('.hyj-auth-tab[data-tab="login"]').click();
        document.getElementById('hyj-login-email').value = email;
      } catch (err) {
        setAuthStatus(err.message, '#dc2626');
      } finally {
        btn.disabled = false;
      }
    };

    document.getElementById('hyj-manual-pull-btn').onclick = async () => {
      const accStatus = document.getElementById('hyj-account-status');
      accStatus.style.color = '#2563eb';
      accStatus.textContent = '同步中...';
      const map = await pullAllProgress();
      if (map) {
        accStatus.style.color = '#16a34a';
        accStatus.textContent = `已完成雲端同步（共 ${Object.keys(map).length} 科紀錄）`;
      } else {
        accStatus.style.color = '#dc2626';
        accStatus.textContent = '同步失敗，請檢查網路後再試';
      }
    };

    document.getElementById('hyj-logout-btn').onclick = () => {
      clearSession();
      renderAuthModalState();
    };
  }

  function setAuthStatus(msg, color) {
    const el = document.getElementById('hyj-auth-status');
    if (el) {
      el.style.color = color || '#475569';
      el.textContent = msg || '';
    }
  }

  function startOtpCooldown(sec) {
    if (state.otpCooldownTimer) clearInterval(state.otpCooldownTimer);
    state.otpCooldownSec = sec;
    const btns = [
      document.getElementById('hyj-reg-send-otp'),
      document.getElementById('hyj-rst-send-otp')
    ];
    const render = () => {
      btns.forEach(b => {
        if (!b) return;
        if (state.otpCooldownSec > 0) {
          b.disabled = true;
          b.textContent = `${state.otpCooldownSec}s 後重寄`;
        } else {
          b.disabled = false;
          b.textContent = '寄送驗證碼';
        }
      });
    };
    render();
    state.otpCooldownTimer = setInterval(() => {
      state.otpCooldownSec--;
      if (state.otpCooldownSec <= 0) {
        clearInterval(state.otpCooldownTimer);
        state.otpCooldownTimer = null;
      }
      render();
    }, 1000);
  }

  function ensureGisLoaded() {
    if (state.gisLoaded && global.google && global.google.accounts) {
      return Promise.resolve();
    }
    if (state.gisLoadingPromise) return state.gisLoadingPromise;
    state.gisLoadingPromise = new Promise((resolve, reject) => {
      const s = document.createElement('script');
      s.src = 'https://accounts.google.com/gsi/client';
      s.async = true;
      s.defer = true;
      s.onload = () => {
        state.gisLoaded = true;
        resolve();
      };
      s.onerror = () => reject(new Error('無法載入 Google 登入元件'));
      document.head.appendChild(s);
    });
    return state.gisLoadingPromise;
  }

  async function renderGoogleButton() {
    const wrap = document.getElementById('hyj-google-wrap');
    const slot = document.getElementById('hyj-google-btn-slot');
    const hint = document.getElementById('hyj-google-hint');
    if (!wrap || !slot) return;

    if (!state.googleClientId) {
      slot.innerHTML = '';
      hint.textContent = '（Google 一鍵登入尚未由管理員啟用，目前請使用下方 Email 驗證註冊與登入）';
      return;
    }

    if (!state.apiUrl) {
      slot.innerHTML = '';
      hint.textContent = '（管理員尚未設定雲端資料庫網址，暫時無法登入）';
      return;
    }

    hint.textContent = '若學校教育版信箱無法登入，請改用個人 @gmail.com 帳號';
    slot.innerHTML = '<span style="font-size:12px;color:#64748b;">載入 Google 登入按鈕中...</span>';

    try {
      await ensureGisLoaded();
      global.google.accounts.id.initialize({
        client_id: state.googleClientId,
        callback: async (resp) => {
          if (!resp || !resp.credential) return;
          setAuthStatus('正在驗證 Google 帳號並同步紀錄...', '#2563eb');
          try {
            await loginWithGoogleCredential(resp.credential);
            setAuthStatus('Google 登入成功！已同步刷題紀錄。', '#16a34a');
            setTimeout(() => closeAuthModal(), 800);
          } catch (err) {
            setAuthStatus(err.message, '#dc2626');
          }
        }
      });
      slot.innerHTML = '';
      global.google.accounts.id.renderButton(slot, {
        theme: 'outline',
        size: 'large',
        width: 340,
        text: 'continue_with',
        locale: 'zh_TW'
      });
    } catch (e) {
      slot.innerHTML = '';
      hint.textContent = 'Google 按鈕載入失敗（若處於離線狀態請改用本機紀錄）';
    }
  }

  function renderAuthModalState() {
    const loggedInEl = document.getElementById('hyj-auth-logged-in');
    const guestEl = document.getElementById('hyj-auth-guest');
    if (!loggedInEl || !guestEl) return;

    if (state.session && state.session.user) {
      loggedInEl.style.display = 'block';
      guestEl.style.display = 'none';
      document.getElementById('hyj-user-name-display').textContent = state.session.user.nickname || '使用者';
      document.getElementById('hyj-user-email-display').textContent = state.session.user.email || '';
      const count = Object.keys(state.progressMap || {}).length;
      document.getElementById('hyj-user-sync-summary').textContent = `目前已儲存 ${count} 個科目的錯題與作答紀錄`;
      document.getElementById('hyj-account-status').textContent = '';
    } else {
      loggedInEl.style.display = 'none';
      guestEl.style.display = 'block';
      setAuthStatus('', '#475569');
      renderGoogleButton();
    }
  }

  function openAuthModal() {
    injectStylesAndModal();
    renderAuthModalState();
    const modal = document.getElementById('hyj-auth-modal');
    if (modal) modal.style.display = 'flex';
  }

  function closeAuthModal() {
    const modal = document.getElementById('hyj-auth-modal');
    if (modal) modal.style.display = 'none';
  }

  function updateBadgeUI() {
    if (!state.badgeEl) return;
    const dotClass = !state.session
      ? 'hyj-sync-dot'
      : state.syncState === 'syncing'
        ? 'hyj-sync-dot busy'
        : state.syncState === 'error'
          ? 'hyj-sync-dot err'
          : 'hyj-sync-dot ok';

    const label = state.session && state.session.user
      ? `${escapeHtml(state.session.user.nickname)}・${state.syncState === 'syncing' ? '同步中' : state.syncState === 'error' ? '重試同步' : '已同步'}`
      : '登入同步錯題';

    state.badgeEl.innerHTML = `<span class="${dotClass}"></span><span>${label}</span>`;
  }

  function injectFloatingBadge() {
    if (state.badgeEl) return;
    injectStylesAndModal();
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'hyj-sync-pill';
    btn.onclick = openAuthModal;
    document.body.appendChild(btn);
    state.badgeEl = btn;
    updateBadgeUI();
  }

  // ================= Public Lifecycle =================

  async function init(opts = {}) {
    state.session = loadStoredSession();
    state.progressMap = safeReadJson(KEYS.PROGRESS, {});
    await resolveEndpoints(opts);

    if (opts.showFloatingBadge) {
      injectFloatingBadge();
    }

    if (state.session && state.apiUrl) {
      await pullAllProgress();
    }
    notifyListeners();
  }

  async function attachQuiz(opts = {}) {
    const quizId = opts.quizId || detectCurrentQuizId();
    state.attachedQuiz = Object.assign({}, opts, { quizId });

    await init(Object.assign({ showFloatingBadge: true }, opts));

    if (quizId) {
      const visitMap = safeReadJson(KEYS.LOCAL_VISITS, {});
      visitMap[quizId] = Date.now();
      safeWriteJson(KEYS.LOCAL_VISITS, visitMap);

      if (state.session && state.progressMap[quizId] && typeof opts.onCloudUpdate === 'function') {
        opts.onCloudUpdate(state.progressMap[quizId]);
      } else if (state.session && state.apiUrl && typeof opts.getSnapshot === 'function') {
        // 如果雲端還沒紀錄這科，順便把目前本地狀態建檔上去
        const snap = opts.getSnapshot();
        pushQuizProgress(quizId, Object.assign({ lastVisitedAt: Date.now() }, snap), false);
      }
    }
  }

  global.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') {
      flushAllKeepalive();
    }
  });
  global.addEventListener('pagehide', flushAllKeepalive);

  global.HYJ_SYNC = {
    KEYS,
    KNOWN_QUIZ_KEYS,
    init,
    attachQuiz,
    extractQuizIdFromUrl,
    getUser: () => (state.session ? state.session.user : null),
    isLoggedIn: () => Boolean(state.session && state.session.token),
    logout: clearSession,
    openAuthModal,
    closeAuthModal,
    pullAllProgress,
    pushQuizProgress,
    recordVisit,
    getQuizStats,
    syncBookmarks,
    logPractice,
    getLocalBookmarks: () => safeReadJson(KEYS.BOOKMARKS, []),
    onChange: (fn) => {
      if (typeof fn === 'function') state.listeners.push(fn);
    }
  };
})(window);
