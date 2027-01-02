/**
 * HYJ 刷題平台 — 跨站帳號、個人主頁、排行榜、彈窗通知、網站計數器、防掛網計時與斷點續刷模組 v5
 * 適用於 https://ptuucd.github.io/* 同網域下所有頁面
 */
(function (global) {
  'use strict';

  const KEYS = {
    SESSION: 'hyj_user_session_v1',
    PROGRESS: 'hyj_cloud_progress_v1',
    LOCAL_DONE: 'hyj_local_done_v1',
    LOCAL_VISITS: 'hyj_local_visits_v1',
    LOCAL_CURSOR: 'hyj_local_cursor_v1',
    BOOKMARKS: 'hyj_bookmarks_v1',
    BOOKMARKS_DIRTY: 'hyj_bookmarks_dirty_v1',
    ENDPOINT: 'hyj_sync_endpoint_v1',
    DISMISSED_NOTICES: 'hyj_dismissed_notices_v1'
  };

  // 已發布題庫的 localStorage 對照表
  const KNOWN_QUIZ_KEYS = {
    'pe2-115up': { wrongKey: 'pe_qu_259_wrong_set_v1', totalQuestions: 259 },
    'ee-ma-125': { wrongKey: 'dl_115_wrong_set_v1', totalQuestions: 180 },
    'na-q': { wrongKey: 'qu_allout_defense_115_wrong_v1', totalQuestions: 268 },
    'qu2-hea-workbook-': { wrongKey: 'qu2_hea_workbook_wrong_v1', totalQuestions: 40 },
    'ee115-2-C-1-2': { wrongKey: 'ind_wiring_c1c2_wrong_v1', totalQuestions: 131 }
  };

  const HUB_DATA_JSON_URL = 'https://ptuucd.github.io/create-by-hyj/data.json';
  const IDLE_CUTOFF_MS = 3 * 60 * 1000; // 超過 3 分鐘未動作即捨棄該時段並暫停計時

  const state = {
    apiUrl: '',
    googleClientId: '',
    session: null,
    progressMap: {},
    attachedQuiz: null,
    hasLocalInteraction: false,
    dirtyQueue: {},
    inFlightProgress: {},
    sessionEpoch: 0,
    bookmarkRev: 0,
    lastVerifyEmailUserId: '',
    verifyReauthGoogleCred: '',
    debounceTimers: {},
    listeners: [],
    modalInjected: false,
    dockEl: null,
    dockCollapsed: false,
    toastEl: null,
    toastTimer: null,
    authCloseTimer: null,
    gisLoaded: false,
    gisInitialized: false,
    gisClientId: '',
    gisLoadingPromise: null,
    otpCooldownTimer: null,
    otpCooldownSec: 0,
    syncState: 'idle',
    totalViews: 0,
    leaderboards: [],
    activeLeaderboardIdx: 0,
    canAccessOwnerSpace: false,
    canManageOwnerSpace: false,
    noticesQueue: [],
    shownNoticeIds: new Set(),
    platformInitDone: false,
    footerEl: null,
    // 防掛網有效時間與防刷分作答批次追蹤
    lastTouchTs: 0,
    confirmedMs: 0,
    pendingEvents: [],
    pendingTimeSlices: [],
    activityTimer: null,
    trackerBound: false
  };

  function safeReadJson(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      if (!raw) return fallback;
      const val = JSON.parse(raw);
      if (val === null || val === undefined) return fallback;
      if (Array.isArray(fallback) && !Array.isArray(val)) return fallback;
      if (fallback && typeof fallback === 'object' && !Array.isArray(fallback) && (typeof val !== 'object' || Array.isArray(val))) return fallback;
      return val;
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
    return String(str === null || str === undefined ? '' : str).replace(/[&<>"']/g, m => ({
      '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
    }[m]));
  }

  // ===== Shared Discord-style Markdown Renderer (XSS-safe; raw text stored unchanged) =====
  // Supported: "# ", "## ", "### " (trailing space REQUIRED), "- " (trailing space REQUIRED),
  //            "-----" (3+ dashes alone on a line), **bold**, *italic*, ***bold italic***,
  //            __underline__, and backslash escapes \* \_ \# \- \\.
  function injectDiscordMdStyles() {
    if (typeof document === 'undefined' || document.getElementById('hyj-md-style')) return;
    const style = document.createElement('style');
    style.id = 'hyj-md-style';
    style.textContent = `
      .hyj-md-h1 { font-size: 1.48em; font-weight: 800; line-height: 1.3; margin: 6px 0 4px; color: inherit; }
      .hyj-md-h2 { font-size: 1.28em; font-weight: 800; line-height: 1.35; margin: 5px 0 3px; color: inherit; }
      .hyj-md-h3 { font-size: 1.13em; font-weight: 700; line-height: 1.4; margin: 4px 0 2px; color: inherit; }
      .hyj-md-hr { border: none; border-top: 1.5px solid rgba(148, 163, 184, 0.55); margin: 8px 0; }
      .hyj-md-ul { margin: 4px 0 6px; padding-left: 20px; list-style: disc; }
      .hyj-md-ul li { margin: 2px 0; }
      .hyj-md-li { position: relative; padding-left: 16px; margin: 2px 0; }
      .hyj-md-li::before { content: "•"; position: absolute; left: 2px; font-weight: 700; opacity: 0.85; }
      .hyj-md-quote { margin: 5px 0; padding: 4px 10px; border-left: 3.5px solid #3b82f6; background: rgba(59, 130, 246, 0.08); border-radius: 0 6px 6px 0; }
      .hyj-md-code { font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace; font-size: 0.9em; background: rgba(100, 116, 139, 0.16); padding: 1px 5px; border-radius: 4px; }
      .hyj-md-hint { font-size: 12px; color: #64748b; margin-top: 5px; line-height: 1.5; }
      .hyj-md-bar { display: flex; flex-wrap: wrap; align-items: center; gap: 4px; margin-bottom: 6px; }
      .hyj-md-btn { border: 1px solid #cbd5e1; background: #f8fafc; color: #334155; font-size: 11.5px; font-weight: 700; padding: 3px 8px; border-radius: 6px; cursor: pointer; line-height: 1.3; font-family: inherit; transition: 0.15s; }
      .hyj-md-btn:hover { background: #e2e8f0; border-color: #94a3b8; }
      .hyj-md-btn-preview { margin-left: auto; background: #dbeafe; border-color: #93c5fd; color: #1d4ed8; }
      .hyj-md-btn-preview:hover { background: #bfdbfe; }
      .hyj-md-preview-box { display: none; min-height: 76px; padding: 10px 12px; border: 1.5px solid #93c5fd; border-radius: 8px; background: #f8fafc; color: #1e293b; font-size: 14px; line-height: 1.65; word-break: break-word; }
    `;
    (document.head || document.documentElement).appendChild(style);
  }
  if (typeof document !== 'undefined') {
    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', injectDiscordMdStyles, { once: true });
    } else {
      injectDiscordMdStyles();
    }
  }

  function mdFindClose(s, d, from) {
    const n = s.length;
    let j = from;
    while (j <= n - d.length) {
      const c = s[j];
      if (c === '\\') { j += 2; continue; }
      if (c === '`') {
        const endTick = s.indexOf('`', j + 1);
        if (endTick > j + 1) { j = endTick + 1; continue; }
      }
      if (s.startsWith(d, j) && j > from && !/\s/.test(s[j - 1])) {
        if (d === '*') {
          let run = 1;
          while (j + run < n && s[j + run] === '*') run++;
          if (run === 1) return j;
          if (run === 3 && mdHasInnerOpener(s, '**', from, j)) return j + 2;
          j += run;
          continue;
        }
        if (d === '**') {
          let run = 2;
          while (j + run < n && s[j + run] === '*') run++;
          if (run === 3 && mdHasInnerOpener(s, '*', from, j)) return j + 1;
        }
        return j;
      }
      if (c === '*' && d === '*') {
        let run = 1;
        while (j + run < n && s[j + run] === '*') run++;
        j += run;
        continue;
      }
      j++;
    }
    return -1;
  }

  function mdHasInnerOpener(s, marker, from, to) {
    for (let k = from; k <= to - marker.length; k++) {
      const c = s[k];
      if (c === '\\') { k++; continue; }
      if (c === '`') {
        const endTick = s.indexOf('`', k + 1);
        if (endTick > k + 1 && endTick < to) { k = endTick; continue; }
      }
      if (c === '*') {
        let run = 1;
        while (k + run < to && s[k + run] === '*') run++;
        if (run === marker.length && k + run < to && !/\s/.test(s[k + run])) return true;
        k += run - 1;
      }
    }
    return false;
  }

  function renderDiscordInlineHtml(s) {
    let out = '';
    const n = s.length;
    let p = 0;
    while (p < n) {
      const c = s[p];
      if (c === '\\' && p + 1 < n && '\\*_#-~`>'.includes(s[p + 1])) {
        out += escapeHtml(s[p + 1]);
        p += 2;
        continue;
      }
      // 保護行內網址，避免網址中的 __ / ~~ / * / ` 被誤轉成排版語法
      if ((c === 'h' || c === 'H') && /^https?:\/\//i.test(s.slice(p, p + 8))) {
        let uEnd = p;
        while (uEnd < n && !/[\s<>"'()\[\]{}\u3000-\u9FFF\uFF00-\uFFEF]/.test(s[uEnd])) uEnd++;
        while (uEnd > p && /[.,;:!?]/.test(s[uEnd - 1])) uEnd--;
        out += escapeHtml(s.slice(p, uEnd));
        p = uEnd;
        continue;
      }
      if (c === '`') {
        const closeTick = s.indexOf('`', p + 1);
        if (closeTick > p + 1) {
          const innerCode = s.slice(p + 1, closeTick);
          if (innerCode.trim()) {
            out += '<code class="hyj-md-code">' + escapeHtml(innerCode) + '</code>';
            p = closeTick + 1;
            continue;
          }
        }
        out += '`';
        p++;
        continue;
      }
      if (c === '*') {
        if (s.startsWith('***', p)) {
          const start3 = p + 3;
          if (start3 < n && !/\s/.test(s[start3])) {
            const close3 = mdFindClose(s, '***', start3);
            if (close3 > start3) {
              out += '<strong><em>' + renderDiscordInlineHtml(s.slice(start3, close3)) + '</em></strong>';
              p = close3 + 3;
              continue;
            }
            const close2 = mdFindClose(s, '**', start3);
            const close1 = mdFindClose(s, '*', start3);
            if (close2 > start3 && close1 > close2) {
              out += '<em>' + renderDiscordInlineHtml(s.slice(p + 1, close1)) + '</em>';
              p = close1 + 1;
              continue;
            }
            if (close1 > start3 && close2 > close1) {
              out += '<strong>' + renderDiscordInlineHtml(s.slice(p + 2, close2)) + '</strong>';
              p = close2 + 2;
              continue;
            }
          }
          out += '*';
          p++;
          continue;
        }
        if (s.startsWith('**', p)) {
          const start2 = p + 2;
          if (start2 < n && !/\s/.test(s[start2])) {
            const close2 = mdFindClose(s, '**', start2);
            if (close2 > start2) {
              out += '<strong>' + renderDiscordInlineHtml(s.slice(start2, close2)) + '</strong>';
              p = close2 + 2;
              continue;
            }
          }
          // 未閉合的 ** 整組輸出原字，避免第二個 * 誤搶後方斜體
          out += '**';
          p += 2;
          continue;
        }
        const start1 = p + 1;
        if (start1 < n && !/\s/.test(s[start1])) {
          const close1 = mdFindClose(s, '*', start1);
          if (close1 > start1) {
            out += '<em>' + renderDiscordInlineHtml(s.slice(start1, close1)) + '</em>';
            p = close1 + 1;
            continue;
          }
        }
        out += '*';
        p++;
        continue;
      }
      if (c === '_' && s.startsWith('__', p)) {
        const startU = p + 2;
        if (startU < n && !/\s/.test(s[startU])) {
          const closeU = mdFindClose(s, '__', startU);
          if (closeU > startU) {
            out += '<u>' + renderDiscordInlineHtml(s.slice(startU, closeU)) + '</u>';
            p = closeU + 2;
            continue;
          }
        }
        out += '_';
        p++;
        continue;
      }
      if (c === '~' && s.startsWith('~~', p)) {
        const startS = p + 2;
        if (startS < n && !/\s/.test(s[startS])) {
          const closeS = mdFindClose(s, '~~', startS);
          if (closeS > startS) {
            out += '<s>' + renderDiscordInlineHtml(s.slice(startS, closeS)) + '</s>';
            p = closeS + 2;
            continue;
          }
        }
        out += '~';
        p++;
        continue;
      }
      out += escapeHtml(c);
      p++;
    }
    return out;
  }

  function renderDiscordMarkdown(raw) {
    const str = String(raw || '');
    if (!str) return '';
    if (!/[*_#\-\\~`>]/.test(str)) {
      return escapeHtml(str).replace(/\r\n|\r|\n/g, '<br>');
    }
    const rows = str.replace(/\r\n/g, '\n').replace(/\r/g, '\n').split('\n');
    const out = [];
    let inList = false;
    let prevWasPlain = false;
    const closeList = () => {
      if (inList) {
        out.push('</ul>');
        inList = false;
      }
    };
    for (let i = 0; i < rows.length; i++) {
      const row = rows[i];
      let ind = 0;
      while (ind < row.length && row[ind] === ' ') ind++;
      const rest = row.slice(ind);
      const trimmed = rest.trim();

      if (/^-{3,}$/.test(trimmed)) {
        closeList();
        out.push('<hr class="hyj-md-hr" />');
        prevWasPlain = false;
        continue;
      }
      if (ind === 0) {
        if (rest.startsWith('### ') && rest.slice(4).trim()) {
          closeList();
          out.push('<h3 class="hyj-md-h3">' + renderDiscordInlineHtml(rest.slice(4).trim()) + '</h3>');
          prevWasPlain = false;
          continue;
        }
        if (rest.startsWith('## ') && rest.slice(3).trim()) {
          closeList();
          out.push('<h2 class="hyj-md-h2">' + renderDiscordInlineHtml(rest.slice(3).trim()) + '</h2>');
          prevWasPlain = false;
          continue;
        }
        if (rest.startsWith('# ') && rest.slice(2).trim()) {
          closeList();
          out.push('<h1 class="hyj-md-h1">' + renderDiscordInlineHtml(rest.slice(2).trim()) + '</h1>');
          prevWasPlain = false;
          continue;
        }
      }
      if (rest.startsWith('> ') && rest.slice(2).trim()) {
        closeList();
        out.push('<blockquote class="hyj-md-quote">' + renderDiscordInlineHtml(rest.slice(2).trim()) + '</blockquote>');
        prevWasPlain = false;
        continue;
      }
      if (rest.startsWith('- ') && rest.slice(2).trim()) {
        if (!inList) {
          out.push('<ul class="hyj-md-ul">');
          inList = true;
        }
        const indentLvl = Math.min(3, Math.floor(ind / 2));
        const st = indentLvl > 0 ? ` style="margin-left:${indentLvl * 16}px;"` : '';
        out.push(`<li${st}>${renderDiscordInlineHtml(rest.slice(2).trim())}</li>`);
        prevWasPlain = false;
        continue;
      }
      closeList();
      if (prevWasPlain) out.push('<br>');
      out.push(renderDiscordInlineHtml(row));
      prevWasPlain = true;
    }
    closeList();
    return out.join('');
  }

  function applyDiscordMarkdownToDoc(doc) {
    if (!doc || !doc.body) return;
    const BLOCK_TAGS = new Set(['DIV', 'P', 'H1', 'H2', 'H3', 'H4', 'H5', 'H6', 'UL', 'OL', 'LI', 'TABLE', 'BLOCKQUOTE', 'HR', 'PRE']);
    const SKIP_INLINE = new Set(['CODE', 'PRE', 'SCRIPT', 'STYLE']);

    function firstTextNodeOf(el) {
      for (const ch of el.childNodes) {
        if (ch.nodeType === 3) {
          if (ch.nodeValue && ch.nodeValue.length > 0) return ch;
        } else if (ch.nodeType === 1) {
          if (ch.tagName === 'BR' || ch.tagName === 'IMG' || ch.tagName === 'CODE'
              || ch.tagName === 'PRE' || ch.tagName === 'A') return null;
          const t = firstTextNodeOf(ch);
          if (t) return t;
        }
      }
      return null;
    }

    function hasBlockChild(el) {
      for (const ch of el.children) {
        if (BLOCK_TAGS.has(ch.tagName) || ch.tagName === 'IMG') return true;
      }
      return false;
    }

    function hasContentAfterBr(el) {
      let seenBr = false;
      for (const ch of el.childNodes) {
        if (ch.nodeType === 1 && ch.tagName === 'BR') { seenBr = true; continue; }
        if (seenBr && ((ch.nodeType === 3 && ch.nodeValue && ch.nodeValue.trim()) || ch.nodeType === 1)) {
          return true;
        }
      }
      return false;
    }

    function hasNestedContentAfterBr(el) {
      const brs = el.querySelectorAll('br');
      for (const br of brs) {
        let cur = br;
        while (cur && cur !== el) {
          let sib = cur.nextSibling;
          while (sib) {
            if ((sib.nodeType === 3 && sib.nodeValue && sib.nodeValue.trim()) || sib.nodeType === 1) {
              return true;
            }
            sib = sib.nextSibling;
          }
          cur = cur.parentNode;
        }
      }
      return false;
    }

    function splitBlockOnBr(el) {
      const parent = el.parentNode;
      if (!parent) return [];
      const origStyle = el.getAttribute('style') || '';
      const pieces = [];
      let cur = [];
      for (const ch of Array.from(el.childNodes)) {
        if (ch.nodeType === 1 && ch.tagName === 'BR') {
          pieces.push(cur);
          cur = [];
        } else {
          cur.push(ch);
        }
      }
      pieces.push(cur);
      const created = [];
      for (const nodes of pieces) {
        const d = doc.createElement('div');
        if (origStyle) d.setAttribute('style', origStyle);
        if (nodes.length === 0) d.appendChild(doc.createElement('br'));
        else nodes.forEach(n => d.appendChild(n));
        parent.insertBefore(d, el);
        created.push(d);
      }
      el.remove();
      return created;
    }

    function transformSimpleBlock(el) {
      if (!el || !el.parentNode) return;
      if (hasBlockChild(el)) return;
      if (hasContentAfterBr(el)) {
        let hasMdLine = false;
        let lineBuf = '';
        const checkLine = (txt) => {
          if (/^(#{1,3} | *> | *- |\s*-{3,}\s*$)/.test(txt)) hasMdLine = true;
        };
        for (const ch of el.childNodes) {
          if (ch.nodeType === 1 && ch.tagName === 'BR') { checkLine(lineBuf); lineBuf = ''; }
          else { lineBuf += (ch.textContent || ''); }
        }
        checkLine(lineBuf);
        if (!hasMdLine) return;
        const segs = splitBlockOnBr(el);
        segs.forEach(segEl => transformSimpleBlock(segEl));
        return;
      }
      if (hasNestedContentAfterBr(el)) return;
      const origStyle = el.getAttribute('style') || '';
      const fullTxt = el.textContent || '';
      if (/^\s*-{3,}\s*$/.test(fullTxt) && !el.querySelector('a, img, code, pre')) {
        const hr = doc.createElement('hr');
        hr.className = 'hyj-md-hr';
        el.parentNode.replaceChild(hr, el);
        return;
      }
      const firstTn = firstTextNodeOf(el);
      if (!firstTn) return;
      const val = firstTn.nodeValue || '';
      let hTag = null, hCls = null, stripLen = 0;
      if (val.startsWith('### ') && fullTxt.slice(4).trim()) { hTag = 'h3'; hCls = 'hyj-md-h3'; stripLen = 4; }
      else if (val.startsWith('## ') && fullTxt.slice(3).trim()) { hTag = 'h2'; hCls = 'hyj-md-h2'; stripLen = 3; }
      else if (val.startsWith('# ') && fullTxt.slice(2).trim()) { hTag = 'h1'; hCls = 'hyj-md-h1'; stripLen = 2; }
      if (hTag) {
        firstTn.nodeValue = val.slice(stripLen);
        const h = doc.createElement(hTag);
        h.className = hCls;
        if (origStyle) h.setAttribute('style', origStyle);
        while (el.firstChild) h.appendChild(el.firstChild);
        el.parentNode.replaceChild(h, el);
        return;
      }
      const quoteMatch = val.match(/^( *)> /);
      if (quoteMatch && fullTxt.slice(quoteMatch[0].length).trim()) {
        firstTn.nodeValue = val.slice(quoteMatch[0].length);
        const bq = doc.createElement('blockquote');
        bq.className = 'hyj-md-quote';
        if (origStyle) bq.setAttribute('style', origStyle);
        while (el.firstChild) bq.appendChild(el.firstChild);
        el.parentNode.replaceChild(bq, el);
        return;
      }
      const bulletMatch = val.match(/^( *)- /);
      if (bulletMatch && fullTxt.slice(bulletMatch[0].length).trim()) {
        const indentLvl = Math.min(3, Math.floor(bulletMatch[1].length / 2));
        firstTn.nodeValue = val.slice(bulletMatch[0].length);
        const liDiv = doc.createElement('div');
        liDiv.className = 'hyj-md-li';
        if (origStyle) liDiv.setAttribute('style', origStyle);
        if (indentLvl > 0) liDiv.style.marginLeft = (indentLvl * 16) + 'px';
        while (el.firstChild) liDiv.appendChild(el.firstChild);
        el.parentNode.replaceChild(liDiv, el);
      }
    }

    // Wrap top-level bare inline runs in doc.body (e.g. Chrome contenteditable first line before <div>)
    const bodyChildren = Array.from(doc.body.childNodes);
    let seg = [];
    const flushSeg = (beforeNode) => {
      if (seg.length === 0) return;
      const hasMeaningful = seg.some(n => (n.nodeType === 3 && n.nodeValue && n.nodeValue.trim()) || (n.nodeType === 1 && n.tagName !== 'BR'));
      if (hasMeaningful) {
        const combined = seg.map(n => n.textContent || '').join('');
        if (/^(#{1,3} | *> | *- |\s*-{3,}\s*$)/.test(combined)) {
          const wrap = doc.createElement('div');
          if (beforeNode) doc.body.insertBefore(wrap, beforeNode);
          else doc.body.appendChild(wrap);
          seg.forEach(n => wrap.appendChild(n));
          transformSimpleBlock(wrap);
          // If the segment ended with a <br> right outside, remove redundant trailing <br>
          if (beforeNode && beforeNode.nodeType === 1 && beforeNode.tagName === 'BR') {
            beforeNode.remove();
          }
        }
      }
      seg = [];
    };
    for (const node of bodyChildren) {
      if (node.nodeType === 1 && (BLOCK_TAGS.has(node.tagName) || node.tagName === 'BR')) {
        flushSeg(node);
      } else {
        seg.push(node);
      }
    }
    flushSeg(null);

    // Transform <p> and <div> blocks (skip inside pre, code, li, blockquote)
    Array.from(doc.body.querySelectorAll('div, p')).forEach(el => {
      if (el.classList.contains('hyj-md-li')) return;
      if (el.closest('pre, code, li, blockquote')) return;
      transformSimpleBlock(el);
    });

    // Pass 2: inline markdown on text nodes (excluding code/pre/script/style & raw URLs)
    const walker = doc.createTreeWalker(doc.body, 4 /* NodeFilter.SHOW_TEXT */);
    const textNodes = [];
    let cur;
    while ((cur = walker.nextNode())) {
      const val = cur.nodeValue || '';
      if (!/[*_\\~`]/.test(val)) continue;
      if (/^\s*https?:\/\//i.test(val)) continue;
      let skip = false;
      let pEl = cur.parentElement;
      while (pEl && pEl !== doc.body) {
        if (SKIP_INLINE.has(pEl.tagName)) { skip = true; break; }
        pEl = pEl.parentElement;
      }
      if (!skip) textNodes.push(cur);
    }
    for (const tn of textNodes) {
      const rawTxt = tn.nodeValue || '';
      const rendered = renderDiscordInlineHtml(rawTxt);
      if (rendered !== escapeHtml(rawTxt)) {
        const span = doc.createElement('span');
        span.innerHTML = rendered;
        const frag = doc.createDocumentFragment();
        while (span.firstChild) frag.appendChild(span.firstChild);
        if (tn.parentNode) tn.parentNode.replaceChild(frag, tn);
      }
    }
  }

  function attachMarkdownToolbar(target) {
    if (typeof document === 'undefined') return;
    const ta = typeof target === 'string' ? document.getElementById(target) : target;
    if (!ta || ta.dataset.hyjMdToolbarAttached === '1') return;
    ta.dataset.hyjMdToolbarAttached = '1';
    injectDiscordMdStyles();

    const bar = document.createElement('div');
    bar.className = 'hyj-md-bar';

    const previewBox = document.createElement('div');
    previewBox.className = 'hyj-md-preview-box';

    const tools = [
      { label: 'H1', mode: 'line', token: '# ' },
      { label: 'H2', mode: 'line', token: '## ' },
      { label: 'H3', mode: 'line', token: '### ' },
      { label: '• 清單', mode: 'line', token: '- ' },
      { label: '❝ 引用', mode: 'line', token: '> ' },
      { label: 'B', mode: 'wrap', token: '**' },
      { label: 'I', mode: 'wrap', token: '*', style: 'font-style:italic;' },
      { label: 'U', mode: 'wrap', token: '__', style: 'text-decoration:underline;' },
      { label: 'S', mode: 'wrap', token: '~~', style: 'text-decoration:line-through;' },
      { label: '<> 公式', mode: 'wrap', token: '`' },
      { label: '— 分隔線', mode: 'hr', token: '-----' }
    ];

    const fmtButtons = [];
    let inPreview = false;

    const toggleLinePrefixStr = (line, prefix) => {
      if (line.startsWith(prefix)) return line.slice(prefix.length);
      if (/^#{1,3} $/.test(prefix)) {
        const stripped = line.replace(/^#{1,3} /, '');
        return prefix + stripped;
      }
      return prefix + line;
    };

    const applyLine = (prefix) => {
      const val = ta.value || '';
      let s = ta.selectionStart || 0;
      let e = ta.selectionEnd || 0;
      if (s > e) [s, e] = [e, s];
      const lineStart = (s === 0) ? 0 : (val.lastIndexOf('\n', s - 1) + 1);
      if (s === e) {
        let lineEnd = val.indexOf('\n', lineStart);
        if (lineEnd < 0) lineEnd = val.length;
        const oldLine = val.slice(lineStart, lineEnd);
        const newLine = toggleLinePrefixStr(oldLine, prefix);
        const delta = newLine.length - oldLine.length;
        ta.value = val.slice(0, lineStart) + newLine + val.slice(lineEnd);
        const pos = Math.max(lineStart, s + delta);
        ta.setSelectionRange(pos, pos);
      } else {
        let effEnd = (e > s && val[e - 1] === '\n') ? (e - 1) : e;
        let lineEnd = val.indexOf('\n', effEnd);
        if (lineEnd < 0) lineEnd = val.length;
        const lines = val.slice(lineStart, lineEnd).split('\n').map(l => toggleLinePrefixStr(l, prefix));
        const rep = lines.join('\n');
        ta.value = val.slice(0, lineStart) + rep + val.slice(lineEnd);
        ta.setSelectionRange(lineStart, lineStart + rep.length);
      }
      ta.focus();
      ta.dispatchEvent(new Event('input', { bubbles: true }));
    };

    const applyWrap = (tok) => {
      const val = ta.value || '';
      let s = ta.selectionStart || 0;
      let e = ta.selectionEnd || 0;
      if (s > e) [s, e] = [e, s];
      const tLen = tok.length;
      if (s === e) {
        ta.value = val.slice(0, s) + tok + tok + val.slice(e);
        ta.setSelectionRange(s + tLen, s + tLen);
      } else {
        const sel = val.slice(s, e);
        // 連點兩次自動取消包覆，避免疊出 ****text****
        if (s >= tLen && val.slice(s - tLen, s) === tok && val.slice(e, e + tLen) === tok) {
          ta.value = val.slice(0, s - tLen) + sel + val.slice(e + tLen);
          ta.setSelectionRange(s - tLen, e - tLen);
        } else if (sel.length >= tLen * 2 && sel.startsWith(tok) && sel.endsWith(tok)) {
          const inner = sel.slice(tLen, sel.length - tLen);
          ta.value = val.slice(0, s) + inner + val.slice(e);
          ta.setSelectionRange(s, s + inner.length);
        } else {
          ta.value = val.slice(0, s) + tok + sel + tok + val.slice(e);
          ta.setSelectionRange(s + tLen, s + tLen + sel.length);
        }
      }
      ta.focus();
      ta.dispatchEvent(new Event('input', { bubbles: true }));
    };

    const applyHr = () => {
      const val = ta.value || '';
      const pos = ta.selectionStart || 0;
      const needNl = pos > 0 && val[pos - 1] !== '\n';
      const ins = (needNl ? '\n' : '') + '-----\n';
      ta.value = val.slice(0, pos) + ins + val.slice(pos);
      ta.setSelectionRange(pos + ins.length, pos + ins.length);
      ta.focus();
      ta.dispatchEvent(new Event('input', { bubbles: true }));
    };

    tools.forEach(t => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'hyj-md-btn';
      btn.textContent = t.label;
      if (t.style) btn.setAttribute('style', t.style);
      btn.addEventListener('click', () => {
        if (inPreview) return;
        if (t.mode === 'line') applyLine(t.token);
        else if (t.mode === 'wrap') applyWrap(t.token);
        else applyHr();
      });
      bar.appendChild(btn);
      fmtButtons.push(btn);
    });

    const pvBtn = document.createElement('button');
    pvBtn.type = 'button';
    pvBtn.className = 'hyj-md-btn hyj-md-btn-preview';
    pvBtn.textContent = '👁️ 預覽';
    const exitPreview = (shouldFocus) => {
      if (!inPreview) return;
      inPreview = false;
      previewBox.style.display = 'none';
      previewBox.innerHTML = '';
      ta.style.display = '';
      pvBtn.textContent = '👁️ 預覽';
      fmtButtons.forEach(b => { b.disabled = false; b.style.opacity = ''; });
      if (shouldFocus) ta.focus();
    };
    ta._hyjResetMdPreview = () => exitPreview(false);

    pvBtn.addEventListener('click', () => {
      if (!inPreview) {
        inPreview = true;
        const raw = (ta.value || '').trim();
        previewBox.innerHTML = raw ? renderDiscordMarkdown(ta.value) : '<span style="color:#94a3b8;">（尚未輸入內容，點「✏️ 編輯」返回輸入）</span>';
        ta.style.display = 'none';
        previewBox.style.display = 'block';
        pvBtn.textContent = '✏️ 編輯';
        fmtButtons.forEach(b => { b.disabled = true; b.style.opacity = '0.45'; });
      } else {
        exitPreview(true);
      }
    });
    bar.appendChild(pvBtn);

    ta.parentNode.insertBefore(bar, ta);
    if (ta.nextSibling) ta.parentNode.insertBefore(previewBox, ta.nextSibling);
    else ta.parentNode.appendChild(previewBox);
  }

  function resetMarkdownPreview(target) {
    if (typeof document === 'undefined') return;
    const ta = typeof target === 'string' ? document.getElementById(target) : target;
    if (ta && typeof ta._hyjResetMdPreview === 'function') {
      ta._hyjResetMdPreview();
    }
  }


  function normalizeIds(arr) {
    if (!Array.isArray(arr)) return [];
    const set = new Set();
    arr.forEach(v => {
      if (v === null || v === undefined || typeof v === 'boolean' || typeof v === 'object') return;
      const raw = typeof v === 'string' ? v.trim() : v;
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

  function encodeCursor(cursor) {
    if (!cursor || typeof cursor !== 'object') return String(cursor || '').slice(0, 64);
    const clean = (v) => String(v === undefined || v === null ? '' : v).replace(/\|/g, '_').trim();
    const sc = clean(cursor.scope || 'all').slice(0, 16);
    const md = clean(cursor.mode || '').slice(0, 12);
    const idx = Math.max(0, Number(cursor.idx) || 0);
    const qid = clean(cursor.qid || '').slice(0, 12);
    const len = Math.max(0, Number(cursor.deckLen) || 0);
    return `@v1|${sc}|${md}|${idx}|${qid}|${len}`.slice(0, 64);
  }

  function decodeCursor(raw) {
    const str = String(raw || '').trim();
    if (!str) return null;
    if (str.startsWith('@v1|')) {
      const parts = str.split('|');
      return {
        scope: parts[1] || 'all',
        mode: parts[2] || '',
        idx: Math.max(0, Number(parts[3]) || 0),
        qid: parts[4] || '',
        deckLen: Math.max(0, Number(parts[5]) || 0)
      };
    }
    return { scope: str, mode: '', idx: 0, qid: '', deckLen: 0 };
  }

  function extractQuizIdFromUrl(url) {
    if (!url || typeof url !== 'string') return '';
    try {
      const parsed = new URL(url, global.location.href);
      const host = String(parsed.hostname || '').toLowerCase();
      if (host !== 'ptuucd.github.io' && host !== String(global.location.hostname || '').toLowerCase()) {
        return '';
      }
      const parts = parsed.pathname.split('/').filter(Boolean);
      if (parts.length === 0) return '';
      if (parts[0] === 'create-by-hyj' || parts[0].endsWith('.html')) return '';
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

  function detectCounterPageId() {
    const qid = detectCurrentQuizId();
    if (qid) return qid;
    return 'create-by-hyj';
  }

  function loadStoredSession() {
    const sess = safeReadJson(KEYS.SESSION, null);
    if (!sess || !sess.token || !sess.user) return null;
    if (sess.expiresAt && Date.now() > Number(sess.expiresAt)) {
      try { localStorage.removeItem(KEYS.SESSION); } catch (e) {}
      return null;
    }
    return sess;
  }

  function saveSession(token, user, silent = false) {
    const prevSess = state.session;
    const preserveExp = Boolean(prevSess && prevSess.token === token && prevSess.expiresAt && Number(prevSess.expiresAt) > Date.now());
    const sess = {
      token,
      user,
      expiresAt: preserveExp ? Number(prevSess.expiresAt) : (Date.now() + 29 * 24 * 60 * 60 * 1000)
    };
    state.session = sess;
    safeWriteJson(KEYS.SESSION, sess);
    syncCredentialsToAndroidApp();
    if (!silent) notifyListeners();
    updateBadgeUI();
  }

  function clearSession(clearLocalUserData = false) {
    if (state.authCloseTimer) {
      clearTimeout(state.authCloseTimer);
      state.authCloseTimer = null;
    }
    Object.keys(state.debounceTimers).forEach(k => {
      clearTimeout(state.debounceTimers[k]);
      delete state.debounceTimers[k];
    });
    if (state.activityTimer) {
      clearTimeout(state.activityTimer);
      state.activityTimer = null;
    }
    state.sessionEpoch++;
    state.dirtyQueue = {};
    state.inFlightProgress = {};
    state.pendingEvents = [];
    state.pendingTimeSlices = [];
    state.lastTouchTs = 0;
    state.confirmedMs = 0;
    state.session = null;
    state.canAccessOwnerSpace = false;
    state.canManageOwnerSpace = false;
    try { localStorage.removeItem(KEYS.SESSION); } catch (e) {}
    syncCredentialsToAndroidApp();

    if (clearLocalUserData) {
      state.progressMap = {};
      state.noticesQueue = [];
      state.shownNoticeIds.clear();
      state.hasLocalInteraction = false;
      state.lastVerifyEmailUserId = '';
      state.verifyReauthGoogleCred = '';
      [
        KEYS.PROGRESS,
        KEYS.LOCAL_DONE,
        KEYS.LOCAL_VISITS,
        KEYS.LOCAL_CURSOR,
        KEYS.BOOKMARKS,
        KEYS.BOOKMARKS_DIRTY
      ].forEach(k => {
        try { localStorage.removeItem(k); } catch (e) {}
      });
      Object.keys(KNOWN_QUIZ_KEYS).forEach(qid => {
        const cfg = KNOWN_QUIZ_KEYS[qid];
        if (cfg && cfg.wrongKey) {
          try { localStorage.removeItem(cfg.wrongKey); } catch (e) {}
        }
      });
      if (state.attachedQuiz && typeof state.attachedQuiz.onCloudUpdate === 'function') {
        try {
          state.attachedQuiz.onCloudUpdate({ wrongIds: [], doneIds: [], lastScope: '' }, {
            cursor: null,
            allowCursorRestore: false
          });
        } catch (e) {}
        const attachedCfg = KNOWN_QUIZ_KEYS[state.attachedQuiz.quizId];
        if (attachedCfg && attachedCfg.wrongKey) {
          try { localStorage.removeItem(attachedCfg.wrongKey); } catch (e) {}
        }
      }
    }

    state.syncState = 'idle';
    notifyListeners();
    updateBadgeUI();
  }

  function logout() {
    if (state.session && state.apiUrl) {
      flushAllKeepalive();
    }
    clearSession(true);
  }

  function notifyListeners() {
    state.listeners.forEach(fn => {
      try {
        fn({
          user: state.session ? state.session.user : null,
          progressMap: state.progressMap,
          syncState: state.syncState,
          totalViews: state.totalViews,
          leaderboards: state.leaderboards
        });
      } catch (e) {}
    });
  }

  function showToast(msg, durationMs = 2800) {
    if (!state.toastEl) return;
    state.toastEl.textContent = msg;
    state.toastEl.style.display = 'block';
    if (state.toastTimer) clearTimeout(state.toastTimer);
    state.toastTimer = setTimeout(() => {
      if (state.toastEl) state.toastEl.style.display = 'none';
    }, durationMs);
  }

  async function callApi(payload, options = {}) {
    if (!state.apiUrl) {
      throw new Error('管理員尚未設定會員同步資料庫網址');
    }
    if (!/^https:\/\//i.test(state.apiUrl) && !/^http:\/\/(localhost|127\.0\.0\.1)(:|\/|$)/i.test(state.apiUrl)) {
      throw new Error('會員同步網址必須使用安全的 HTTPS 協定');
    }
    const fetchOpts = {
      method: 'POST',
      headers: { 'Content-Type': 'text/plain;charset=utf-8' },
      body: JSON.stringify(payload)
    };
    if (options.keepalive) fetchOpts.keepalive = true;

    const res = await fetch(state.apiUrl, fetchOpts);
    let data = null;
    if (typeof res.text === 'function') {
      const rawText = await res.text();
      try {
        data = JSON.parse(rawText);
      } catch (e) {
        throw new Error(res.ok ? '雲端回應格式異常，請稍後再試' : `雲端服務暫時無法連線（HTTP ${res.status}）`);
      }
    } else {
      data = await res.json();
    }
    if (!data || !data.ok) {
      const msg = (data && data.error) || '雲端請求失敗';
      if (/(登入憑證|登入已過期|帳號不存在|請重新登入)/.test(msg) && !/(Google 憑證驗證失敗)/.test(msg)) {
        clearSession(false);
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

    const stale = !cached || (Date.now() - (cached.updatedAt || 0) > 3 * 60 * 1000);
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
    const cursorMap = safeReadJson(KEYS.LOCAL_CURSOR, {});
    const cloud = state.progressMap[quizId] || null;

    let localWrong = null;
    if (cfg && cfg.wrongKey) {
      const rawArr = safeReadJson(cfg.wrongKey, null);
      if (Array.isArray(rawArr)) localWrong = normalizeIds(rawArr);
    }

    const localDone = Array.isArray(doneMap[quizId]) ? normalizeIds(doneMap[quizId]) : null;
    const localVisit = Number(visitMap[quizId]) || 0;
    const localCursor = cursorMap[quizId] || null;
    const cloudCursor = cloud && cloud.lastScope ? decodeCursor(cloud.lastScope) : null;
    const effectiveCursor = (cloudCursor && (!localCursor || (cloud.updatedAt || 0) >= (localCursor.updatedAt || 0)))
      ? cloudCursor
      : localCursor;

    return {
      wrongIds: localWrong !== null ? localWrong : (cloud ? cloud.wrongIds || [] : []),
      doneIds: localDone !== null ? localDone : (cloud ? cloud.doneIds || [] : []),
      totalQuestions: (cfg && cfg.totalQuestions) || (cloud && cloud.totalQuestions) || 0,
      lastVisitedAt: Math.max(localVisit, (cloud && cloud.lastVisitedAt) || 0),
      cursor: effectiveCursor,
      hasLocalData: Boolean((localWrong && localWrong.length > 0) || (localDone && localDone.length > 0) || localVisit > 0)
    };
  }

  function isBookmarksDirty() {
    try { return localStorage.getItem(KEYS.BOOKMARKS_DIRTY) === '1'; } catch (e) { return false; }
  }

  function setBookmarksDirty(dirty) {
    try {
      if (dirty) localStorage.setItem(KEYS.BOOKMARKS_DIRTY, '1');
      else localStorage.removeItem(KEYS.BOOKMARKS_DIRTY);
    } catch (e) {}
  }

  function sameBookmarkList(a, b) {
    const sa = new Set((Array.isArray(a) ? a : []).map(String));
    const sb = new Set((Array.isArray(b) ? b : []).map(String));
    if (sa.size !== sb.size) return false;
    for (const v of sa) {
      if (!sb.has(v)) return false;
    }
    return true;
  }

  function applyBookmarksFromCloud(cloudBookmarks, mergeGuest = false) {
    const remoteArr = Array.isArray(cloudBookmarks) ? cloudBookmarks.map(String) : [];
    const localRaw = safeReadJson(KEYS.BOOKMARKS, []);
    const localArr = Array.isArray(localRaw) ? localRaw.map(String) : [];
    if (mergeGuest) {
      const merged = Array.from(new Set([...remoteArr, ...localArr]));
      safeWriteJson(KEYS.BOOKMARKS, merged);
      return merged;
    }
    if (isBookmarksDirty()) {
      if (state.session && state.apiUrl) {
        const rev = state.bookmarkRev;
        const epoch = state.sessionEpoch;
        callApi({
          action: 'syncBookmarks',
          token: state.session.token,
          bookmarks: localArr
        }).then(() => {
          if (state.sessionEpoch === epoch && state.bookmarkRev === rev) setBookmarksDirty(false);
        }).catch(() => {});
      }
      return localArr;
    }
    safeWriteJson(KEYS.BOOKMARKS, remoteArr);
    return remoteArr;
  }

  function collectLocalMergeItems() {
    const mergeItems = [];
    const checkedIds = new Set(Object.keys(KNOWN_QUIZ_KEYS));
    if (state.attachedQuiz && state.attachedQuiz.quizId) checkedIds.add(state.attachedQuiz.quizId);

    const doneMap = safeReadJson(KEYS.LOCAL_DONE, {});
    const visitMap = safeReadJson(KEYS.LOCAL_VISITS, {});
    const cursorMap = safeReadJson(KEYS.LOCAL_CURSOR, {});

    checkedIds.forEach(qid => {
      if (state.attachedQuiz && state.attachedQuiz.quizId === qid && typeof state.attachedQuiz.getSnapshot === 'function') {
        const liveSnap = state.attachedQuiz.getSnapshot();
        if (!liveSnap || typeof liveSnap !== 'object') return;
        const wrongIds = normalizeIds(liveSnap.wrongIds);
        const doneIds = normalizeIds(liveSnap.doneIds);
        const lastVisitedAt = Math.max(liveSnap.lastVisitedAt || 0, Number(visitMap[qid]) || 0);
        const hasLocal = Boolean(
          wrongIds.length ||
          doneIds.length ||
          (liveSnap.cursor && liveSnap.cursor.idx > 0) ||
          lastVisitedAt > 0
        );
        if (hasLocal) {
          mergeItems.push({
            quizId: qid,
            wrongIds,
            doneIds,
            totalQuestions: liveSnap.totalQuestions || (KNOWN_QUIZ_KEYS[qid] && KNOWN_QUIZ_KEYS[qid].totalQuestions) || 0,
            lastScope: liveSnap.cursor ? encodeCursor(liveSnap.cursor) : (liveSnap.lastScope || ''),
            lastVisitedAt,
            mergeGuest: true,
            updatedAt: Date.now()
          });
        }
        return;
      }

      const cfg = KNOWN_QUIZ_KEYS[qid];
      let localWrong = null;
      if (cfg && cfg.wrongKey) {
        const rawArr = safeReadJson(cfg.wrongKey, null);
        if (Array.isArray(rawArr)) localWrong = normalizeIds(rawArr);
      }
      const localDone = Array.isArray(doneMap[qid]) ? normalizeIds(doneMap[qid]) : null;
      const localVisit = Number(visitMap[qid]) || 0;
      const localCursor = cursorMap[qid] || null;
      const hasLocal = Boolean(
        (localWrong && localWrong.length > 0) ||
        (localDone && localDone.length > 0) ||
        localVisit > 0 ||
        (localCursor && localCursor.idx > 0)
      );
      if (hasLocal) {
        mergeItems.push({
          quizId: qid,
          wrongIds: localWrong || [],
          doneIds: localDone || [],
          totalQuestions: (cfg && cfg.totalQuestions) || 0,
          lastScope: localCursor ? encodeCursor(localCursor) : '',
          lastVisitedAt: localVisit,
          mergeGuest: true,
          updatedAt: (localCursor && localCursor.updatedAt) || localVisit || Date.now()
        });
      }
    });

    return mergeItems;
  }

  function mergeGuestIntoProgressMap(cloudProgress, mergeItems) {
    const out = Object.assign({}, cloudProgress || {});
    (mergeItems || []).forEach(item => {
      const prev = out[item.quizId];
      if (!prev) {
        out[item.quizId] = {
          wrongIds: item.wrongIds || [],
          doneIds: item.doneIds || [],
          totalQuestions: item.totalQuestions || 0,
          attemptCount: (item.doneIds || []).length,
          lastScope: item.lastScope || '',
          lastVisitedAt: item.lastVisitedAt || 0,
          updatedAt: item.updatedAt || Date.now()
        };
      } else {
        out[item.quizId] = {
          wrongIds: normalizeIds([...(prev.wrongIds || []), ...(item.wrongIds || [])]),
          doneIds: normalizeIds([...(prev.doneIds || []), ...(item.doneIds || [])]),
          totalQuestions: Math.max(Number(prev.totalQuestions) || 0, Number(item.totalQuestions) || 0),
          attemptCount: Math.max(Number(prev.attemptCount) || 0, (item.doneIds || []).length),
          lastScope: (!item.lastScope || (prev.lastScope && decodeCursor(item.lastScope).idx === 0 && decodeCursor(prev.lastScope).idx > 0)) ? (prev.lastScope || item.lastScope || '') : item.lastScope,
          lastVisitedAt: Math.max(Number(prev.lastVisitedAt) || 0, Number(item.lastVisitedAt) || 0),
          updatedAt: Math.max(Number(prev.updatedAt) || 0, Number(item.updatedAt) || 0)
        };
      }
    });
    return out;
  }

  function applyCloudToLocalStorage(progressMap, allowCursorRestore = true, forceOverwrite = false) {
    if (!progressMap || typeof progressMap !== 'object') return;
    const prevMap = state.progressMap && Object.keys(state.progressMap).length > 0
      ? state.progressMap
      : safeReadJson(KEYS.PROGRESS, {});
    const mergedMap = forceOverwrite ? {} : Object.assign({}, prevMap);

    const doneMap = safeReadJson(KEYS.LOCAL_DONE, {});
    const visitMap = safeReadJson(KEYS.LOCAL_VISITS, {});
    const cursorMap = safeReadJson(KEYS.LOCAL_CURSOR, {});
    const updatedQids = new Set();

    Object.keys(progressMap).forEach(qid => {
      const entry = progressMap[qid];
      if (!entry) return;
      const localPrev = prevMap[qid];
      const hasPendingLocal = !forceOverwrite && (
        Boolean(state.dirtyQueue[qid]) ||
        Boolean(state.inFlightProgress[qid]) ||
        Boolean(
          state.attachedQuiz &&
          state.attachedQuiz.quizId === qid &&
          state.hasLocalInteraction &&
          localPrev &&
          (Number(localPrev.updatedAt) || 0) > (Number(entry.updatedAt) || 0)
        )
      );
      if (hasPendingLocal) return;

      mergedMap[qid] = entry;
      updatedQids.add(qid);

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
      const decoded = decodeCursor(entry.lastScope);
      if (decoded) {
        cursorMap[qid] = Object.assign({ updatedAt: entry.updatedAt || Date.now() }, decoded);
      }
    });

    state.progressMap = mergedMap;
    safeWriteJson(KEYS.PROGRESS, mergedMap);
    safeWriteJson(KEYS.LOCAL_DONE, doneMap);
    safeWriteJson(KEYS.LOCAL_VISITS, visitMap);
    safeWriteJson(KEYS.LOCAL_CURSOR, cursorMap);

    if (state.attachedQuiz && state.attachedQuiz.quizId) {
      const qid = state.attachedQuiz.quizId;
      const entry = mergedMap[qid];
      if (entry && updatedQids.has(qid) && typeof state.attachedQuiz.onCloudUpdate === 'function') {
        try {
          state.attachedQuiz.onCloudUpdate(entry, {
            cursor: decodeCursor(entry.lastScope),
            allowCursorRestore: Boolean(allowCursorRestore && !state.hasLocalInteraction)
          });
        } catch (e) {}
      }
    }
    notifyListeners();
  }

  async function mergeLocalAfterAuth(cloudProgress, cloudBookmarks, precollectedItems) {
    const mergeItems = Array.isArray(precollectedItems) ? precollectedItems : collectLocalMergeItems();
    const mergedBm = applyBookmarksFromCloud(cloudBookmarks || [], true);

    if (!sameBookmarkList(mergedBm, cloudBookmarks || []) && state.session) {
      syncBookmarks(mergedBm);
    }

    let finalMap = Object.assign({}, cloudProgress || {});
    if (mergeItems.length > 0 && state.session) {
      const epoch = state.sessionEpoch;
      try {
        const res = await callApi({
          action: 'syncProgress',
          token: state.session.token,
          items: mergeItems
        });
        if (state.sessionEpoch !== epoch) return;
        if (res.saved) {
          finalMap = Object.assign(finalMap, res.saved);
          applyCloudToLocalStorage(finalMap, true, false);
        }
      } catch (e) {}
    }
  }

  async function pullAllProgress(forceCursorRestore = false) {
    if (!state.session || !state.apiUrl) return null;
    const epoch = state.sessionEpoch;
    state.syncState = 'syncing';
    updateBadgeUI();
    try {
      const res = await callApi({ action: 'getProgress', token: state.session.token });
      if (state.sessionEpoch !== epoch || !state.session) return null;
      if (res.user) {
        saveSession(state.session.token, res.user);
      }
      if (Array.isArray(res.bookmarks)) {
        applyBookmarksFromCloud(res.bookmarks, false);
      }
      if (forceCursorRestore) state.hasLocalInteraction = false;
      applyCloudToLocalStorage(res.progress || {}, true, forceCursorRestore);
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

    if (payload.userInteracted) {
      state.hasLocalInteraction = true;
      recordActiveInteraction(now);
    }

    if (Object.keys(state.progressMap).length === 0) {
      state.progressMap = safeReadJson(KEYS.PROGRESS, {});
    }

    const doneMap = safeReadJson(KEYS.LOCAL_DONE, {});
    if (doneIds !== undefined) {
      doneMap[quizId] = doneIds;
      safeWriteJson(KEYS.LOCAL_DONE, doneMap);
    }

    const prev = state.progressMap[quizId] || { wrongIds: [], doneIds: [], totalQuestions: 0, attemptCount: 0 };
    const prevCursor = prev.lastScope ? decodeCursor(prev.lastScope) : null;
    const preservePrevCursor = Boolean(
      !payload.userInteracted &&
      prevCursor &&
      (prevCursor.idx > 0 || (prevCursor.scope && prevCursor.scope !== 'all')) &&
      payload.cursor &&
      Number(payload.cursor.idx || 0) === 0
    );

    let encodedScope = '';
    if (payload.cursor && !preservePrevCursor) {
      encodedScope = encodeCursor(payload.cursor);
      const cursorMap = safeReadJson(KEYS.LOCAL_CURSOR, {});
      cursorMap[quizId] = Object.assign({ updatedAt: now }, payload.cursor);
      safeWriteJson(KEYS.LOCAL_CURSOR, cursorMap);
    } else if (!preservePrevCursor && payload.lastScope !== undefined) {
      encodedScope = String(payload.lastScope || '').slice(0, 64);
    }

    const prevUpdated = Number(prev.updatedAt) || 0;
    const monotonicUpdatedAt = Math.max(now, prevUpdated + 1);
    const nextEntry = {
      wrongIds: wrongIds !== undefined ? wrongIds : (prev.wrongIds || []),
      doneIds: doneIds !== undefined ? doneIds : (prev.doneIds || []),
      totalQuestions: payload.totalQuestions || prev.totalQuestions || 0,
      attemptCount: Math.max(Number(payload.attemptCount) || 0, prev.attemptCount || 0),
      lastScope: preservePrevCursor ? (prev.lastScope || '') : (encodedScope || prev.lastScope || ''),
      lastVisitedAt: Math.max(Number(payload.lastVisitedAt) || 0, prev.lastVisitedAt || 0, now),
      updatedAt: monotonicUpdatedAt
    };
    state.progressMap[quizId] = nextEntry;
    safeWriteJson(KEYS.PROGRESS, state.progressMap);
    notifyListeners();

    if (!state.session || !state.apiUrl) return;

    if (payload.visitOnly) {
      const visitPayload = {
        quizId,
        totalQuestions: nextEntry.totalQuestions,
        lastVisitedAt: nextEntry.lastVisitedAt,
        updatedAt: monotonicUpdatedAt
      };
      if (state.dirtyQueue[quizId]) {
        state.dirtyQueue[quizId].lastVisitedAt = Math.max(state.dirtyQueue[quizId].lastVisitedAt || 0, nextEntry.lastVisitedAt);
        state.dirtyQueue[quizId].updatedAt = monotonicUpdatedAt;
      } else {
        state.dirtyQueue[quizId] = visitPayload;
      }
    } else {
      state.dirtyQueue[quizId] = Object.assign({ quizId }, nextEntry);
    }
    if (state.debounceTimers[quizId]) {
      clearTimeout(state.debounceTimers[quizId]);
    }
    if (immediate) {
      delete state.debounceTimers[quizId];
      flushActivity(Boolean(payload.keepalive));
      return flushQuizProgress(quizId, Boolean(payload.keepalive));
    } else {
      state.debounceTimers[quizId] = setTimeout(() => {
        flushQuizProgress(quizId, false);
      }, 1500);
    }
  }

  async function flushQuizProgress(quizId, keepalive = false) {
    const pending = state.dirtyQueue[quizId];
    if (!pending || !state.session || !state.apiUrl) return true;
    const reqToken = state.session.token;
    const epoch = state.sessionEpoch;
    delete state.dirtyQueue[quizId];
    state.inFlightProgress[quizId] = (state.inFlightProgress[quizId] || 0) + 1;
    state.syncState = 'syncing';
    updateBadgeUI();

    try {
      const res = await callApi({
        action: 'syncProgress',
        token: reqToken,
        items: [pending]
      }, { keepalive });

      if (state.sessionEpoch === epoch && state.session && state.session.token === reqToken && res.saved && res.saved[quizId]) {
        const curLocal = state.progressMap[quizId];
        const noNewerLocal = !state.dirtyQueue[quizId] && (
          !curLocal ||
          (Number(pending.updatedAt) || 0) >= (Number(curLocal.updatedAt) || 0)
        );
        if (noNewerLocal) {
          state.progressMap[quizId] = res.saved[quizId];
          safeWriteJson(KEYS.PROGRESS, state.progressMap);
        }
      }
      if (state.sessionEpoch === epoch) {
        state.syncState = Object.keys(state.dirtyQueue).length > 0 ? 'syncing' : 'synced';
        updateBadgeUI();
        notifyListeners();
      }
      return true;
    } catch (e) {
      if (state.sessionEpoch === epoch && state.session && state.session.token === reqToken && !state.dirtyQueue[quizId]) {
        state.dirtyQueue[quizId] = pending;
      }
      if (state.sessionEpoch === epoch) {
        state.syncState = state.session ? 'error' : 'idle';
        updateBadgeUI();
      }
      return false;
    } finally {
      if (state.inFlightProgress[quizId]) {
        state.inFlightProgress[quizId]--;
        if (state.inFlightProgress[quizId] <= 0) delete state.inFlightProgress[quizId];
      }
    }
  }

  // ================= 有效刷題時長（超過 3 分鐘未動不計入並暫停）與防洗分作答追蹤 =================

  function bankTimeSlice(sec, ts) {
    if (sec <= 0) return;
    const quizId = (state.attachedQuiz && state.attachedQuiz.quizId) || detectCounterPageId();
    const bucketTs = Math.floor(ts / 300000) * 300000;
    const last = state.pendingTimeSlices[state.pendingTimeSlices.length - 1];
    if (last && last.ts === bucketTs && last.quizId === quizId) {
      last.sec = Math.min(300, last.sec + sec);
    } else {
      state.pendingTimeSlices.push({ quizId, sec, ts: bucketTs });
      if (state.pendingTimeSlices.length > 60) state.pendingTimeSlices = state.pendingTimeSlices.slice(-60);
    }
  }

  function recordActiveInteraction(customNow) {
    if (!state.attachedQuiz) return; // 僅統計在題庫頁瀏覽與作答的有效時間
    if (document.visibilityState === 'hidden') {
      state.lastTouchTs = 0;
      return;
    }
    const now = customNow || Date.now();
    if (!state.lastTouchTs) {
      state.lastTouchTs = now;
      return;
    }
    const gap = now - state.lastTouchTs;
    state.lastTouchTs = now;

    // 核心規則 6：若超過 3 分鐘未動，連這 3 分鐘內也完全捨棄不計算，暫停後重新起算
    if (gap === 0) return;
    if (gap > IDLE_CUTOFF_MS || gap < 0) {
      state.confirmedMs = 0;
      return;
    }

    state.confirmedMs += gap;
    if (state.confirmedMs >= 1000) {
      const wholeSec = Math.floor(state.confirmedMs / 1000);
      state.confirmedMs = state.confirmedMs % 1000;
      bankTimeSlice(wholeSec, now);
      scheduleActivityFlush();
    }
  }

  function bindActivityTracker() {
    if (state.trackerBound) return;
    state.trackerBound = true;
    let lastMouseScroll = 0;
    const isOwnUi = (e) => e && e.target && typeof e.target.closest === 'function' && Boolean(e.target.closest('.hyj-auth-backdrop, .hyj-sync-dock'));
    const onInteract = (e) => { if (!isOwnUi(e)) recordActiveInteraction(Date.now()); };
    const onThrottled = () => {
      const now = Date.now();
      if (now - lastMouseScroll >= 1000) {
        lastMouseScroll = now;
        recordActiveInteraction(now);
      }
    };
    document.addEventListener('pointerdown', onInteract, true);
    document.addEventListener('keydown', onInteract, true);
    document.addEventListener('scroll', onThrottled, { passive: true, capture: true });
  }

  function scheduleActivityFlush() {
    if (!state.session || !state.apiUrl) return;
    if (state.activityTimer) return;
    state.activityTimer = setTimeout(() => {
      state.activityTimer = null;
      flushActivity(false);
    }, 6000);
  }

  function recordAnswer(payload = {}) {
    const now = Date.now();
    recordActiveInteraction(now);
    const quizId = payload.quizId || (state.attachedQuiz && state.attachedQuiz.quizId) || '';
    if (!quizId) return;
    state.pendingEvents.push({
      quizId,
      qid: String(payload.qid !== undefined && payload.qid !== null ? payload.qid : ''),
      isCorrect: Boolean(payload.isCorrect),
      scope: String(payload.scope || 'all'),
      mode: String(payload.mode || 'quiz'),
      ts: now
    });
    if (state.pendingEvents.length > 120) state.pendingEvents = state.pendingEvents.slice(-120);
    if (state.session && state.apiUrl) {
      if (state.pendingEvents.length >= 8) {
        flushActivity(false);
      } else {
        scheduleActivityFlush();
      }
    }
  }

  async function flushActivity(keepalive = false) {
    if (state.activityTimer) {
      clearTimeout(state.activityTimer);
      state.activityTimer = null;
    }
    if (!state.session || !state.apiUrl) return;
    if (state.pendingEvents.length === 0 && state.pendingTimeSlices.length === 0) return;

    const reqToken = state.session.token;
    const epoch = state.sessionEpoch;
    const events = state.pendingEvents.splice(0, state.pendingEvents.length);
    const timeSlices = state.pendingTimeSlices.splice(0, state.pendingTimeSlices.length);
    try {
      const res = await callApi({
        action: 'syncActivity',
        token: reqToken,
        source: isAndroidAppClient() ? 'app' : 'web',
        events,
        timeSlices
      }, { keepalive });
      if (state.sessionEpoch === epoch && res.stats && state.session && state.session.token === reqToken && state.session.user) {
        state.session.user.stats = res.stats;
        safeWriteJson(KEYS.SESSION, state.session);
      }
      if (res && res.worldBossDelta && typeof global.dispatchEvent === 'function') {
        try {
          global.dispatchEvent(new CustomEvent('hyj:worldboss-delta', { detail: res.worldBossDelta }));
        } catch (_) {}
      }
    } catch (e) {
      if (state.sessionEpoch === epoch && state.session && state.session.token === reqToken) {
        state.pendingEvents = events.concat(state.pendingEvents).slice(-120);
        state.pendingTimeSlices = timeSlices.concat(state.pendingTimeSlices).slice(-60);
      }
    }
  }

  function flushAllKeepalive() {
    // 離開分頁時重設時間起算點，避免把離開期間誤計入有效時間
    state.lastTouchTs = 0;
    state.confirmedMs = 0;
    flushActivity(true);

    const keys = Object.keys(state.dirtyQueue);
    if (keys.length === 0 || !state.session || !state.apiUrl) return;
    const reqToken = state.session.token;
    const epoch = state.sessionEpoch;
    const sentByKey = {};
    keys.forEach(k => { sentByKey[k] = state.dirtyQueue[k]; });
    const items = keys.map(k => sentByKey[k]);
    state.dirtyQueue = {};
    keys.forEach(k => {
      if (state.debounceTimers[k]) {
        clearTimeout(state.debounceTimers[k]);
        delete state.debounceTimers[k];
      }
    });
    callApi({
      action: 'syncProgress',
      token: reqToken,
      items
    }, { keepalive: true }).catch(() => {
      if (state.sessionEpoch === epoch && state.session && state.session.token === reqToken) {
        keys.forEach(k => {
          if (!state.dirtyQueue[k]) state.dirtyQueue[k] = sentByKey[k];
        });
      }
    });
  }

  async function syncNow(preferDirection = 'auto') {
    injectStylesAndModal();
    if (!state.session) {
      if (state.attachedQuiz && typeof state.attachedQuiz.getSnapshot === 'function') {
        const snap = state.attachedQuiz.getSnapshot();
        pushQuizProgress(state.attachedQuiz.quizId, Object.assign({ lastVisitedAt: Date.now() }, snap), false);
      }
      showToast('已先保存於本機，登入 Google 或 Email 帳號即可立即同步上雲！', 3200);
      openAuthModal();
      return false;
    }

    if (!state.apiUrl) {
      showToast('尚未完成雲端網址設定，請稍候再試');
      return false;
    }

    state.syncState = 'syncing';
    updateBadgeUI();

    try {
      await flushActivity(false);
      const hasQuiz = Boolean(state.attachedQuiz && state.attachedQuiz.quizId && typeof state.attachedQuiz.getSnapshot === 'function');
      const shouldPush = preferDirection === 'push' || (preferDirection === 'auto' && hasQuiz && (state.hasLocalInteraction || Object.keys(state.dirtyQueue).length > 0));

      if (shouldPush && hasQuiz) {
        const qid = state.attachedQuiz.quizId;
        const snap = state.attachedQuiz.getSnapshot();
        const ok = await pushQuizProgress(qid, Object.assign({ lastVisitedAt: Date.now() }, snap), true);
        if (!ok) throw new Error('上傳失敗');
        fetchPlatformState(false).catch(() => {});
        const curPos = snap.cursor ? (snap.cursor.idx + 1) : 1;
        const total = snap.cursor && snap.cursor.deckLen ? snap.cursor.deckLen : snap.totalQuestions;
        const clampedPos = total ? Math.min(curPos, total) : curPos;
        showToast(total ? `✅ 已立即同步至雲端（目前第 ${clampedPos} / ${total} 題）` : '✅ 已立即同步至雲端！');
        return true;
      } else {
        // 先沖刷尚未上傳的本地進度，避免「立即同步」拉取覆寫掉未送出的作答紀錄
        const dirtyIds = Object.keys(state.dirtyQueue);
        for (const qid of dirtyIds) {
          await flushQuizProgress(qid, false);
        }
        const map = await pullAllProgress(preferDirection === 'pull');
        if (!map) throw new Error('拉取失敗');
        await fetchPlatformState(false);
        if (hasQuiz && map[state.attachedQuiz.quizId]) {
          const cur = decodeCursor(map[state.attachedQuiz.quizId].lastScope);
          showToast(cur && cur.deckLen ? `✅ 已從雲端同步最新進度（第 ${Math.min(cur.idx + 1, cur.deckLen)} / ${cur.deckLen} 題）` : '✅ 已從雲端拉取最新進度！');
        } else {
          showToast(`✅ 已從雲端同步完成（共 ${Object.keys(map).length} 科紀錄）`);
        }
        return true;
      }
    } catch (err) {
      state.syncState = 'error';
      updateBadgeUI();
      showToast('⚠️ 同步失敗，請確認網路連線後再試');
      return false;
    }
  }

  function recordVisit(quizId) {
    if (!quizId) return;
    const now = Date.now();
    const visitMap = safeReadJson(KEYS.LOCAL_VISITS, {});
    visitMap[quizId] = now;
    safeWriteJson(KEYS.LOCAL_VISITS, visitMap);

    const cfg = KNOWN_QUIZ_KEYS[quizId];
    pushQuizProgress(quizId, {
      totalQuestions: (cfg && cfg.totalQuestions) || 0,
      lastVisitedAt: now,
      visitOnly: true,
      keepalive: true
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
      cursor: snap.cursor,
      isCloudSynced: Boolean(state.session && cloud)
    };
  }

  async function syncBookmarks(bookmarks) {
    const clean = Array.from(new Set((Array.isArray(bookmarks) ? bookmarks : []).map(String)));
    safeWriteJson(KEYS.BOOKMARKS, clean);
    if (!state.session || !state.apiUrl) return;
    const rev = ++state.bookmarkRev;
    const epoch = state.sessionEpoch;
    setBookmarksDirty(true);
    try {
      await callApi({
        action: 'syncBookmarks',
        token: state.session.token,
        bookmarks: clean
      });
      if (state.sessionEpoch === epoch && state.bookmarkRev === rev) setBookmarksDirty(false);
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

  // ================= 平台狀態：全站計數器、排行榜與站內彈窗通知 =================

  async function fetchPlatformState(countHit = false, includeProgress = false) {
    if (!state.apiUrl) return null;
    const reqToken = state.session ? state.session.token : '';
    const epoch = state.sessionEpoch;
    try {
      const res = await callApi({
        action: 'getPlatformState',
        token: reqToken,
        hitPageId: countHit ? detectCounterPageId() : '',
        includeProgress: Boolean(includeProgress && reqToken)
      });

      const curToken = state.session ? state.session.token : '';
      const sameSession = curToken === reqToken && state.sessionEpoch === epoch;

      // Token 已過期時立即清除過期登入態，避免假已登入又一直收到訪客彈窗
      if (res.tokenExpired && reqToken && sameSession) {
        clearSession(false);
        return res;
      }

      const prevFp = JSON.stringify({
        u: state.session ? state.session.user : null,
        lb: state.leaderboards,
        sp: [state.canAccessOwnerSpace, state.canManageOwnerSpace],
        pr: includeProgress ? state.progressMap : null
      });

      if (typeof res.totalViews === 'number') {
        state.totalViews = res.totalViews;
        renderSiteCounterFooter(true);
      }
      if (Array.isArray(res.leaderboards) && (sameSession || !reqToken)) {
        state.leaderboards = res.leaderboards;
        renderLeaderboardModalBody();
      }
      if (sameSession) {
        if (typeof res.canAccessOwnerSpace === 'boolean') {
          state.canAccessOwnerSpace = res.canAccessOwnerSpace;
        }
        if (typeof res.canManageOwnerSpace === 'boolean') {
          state.canManageOwnerSpace = res.canManageOwnerSpace;
        }
        if (res.user && state.session) {
          saveSession(state.session.token, res.user, true);
        }
        if (includeProgress && res.progress && state.session) {
          if (Array.isArray(res.bookmarks)) {
            applyBookmarksFromCloud(res.bookmarks, false);
          }
          applyCloudToLocalStorage(res.progress, true, false);
          state.syncState = 'synced';
          updateBadgeUI();
        }
        if (Array.isArray(res.notices) && res.notices.length > 0) {
          queueAndShowNotices(res.notices);
        }
      }

      const nextFp = JSON.stringify({
        u: state.session ? state.session.user : null,
        lb: state.leaderboards,
        sp: [state.canAccessOwnerSpace, state.canManageOwnerSpace],
        pr: includeProgress ? state.progressMap : null
      });
      if (prevFp !== nextFp) {
        notifyListeners();
      }
      return res;
    } catch (e) {
      return null;
    }
  }

  function isAndroidAppClient() {
    try {
      return Boolean(global.HYJAppBridge && typeof global.HYJAppBridge.showBroadcastNotification === 'function');
    } catch (e) {
      return false;
    }
  }

  function syncCredentialsToAndroidApp() {
    try {
      if (global.HYJAppBridge && typeof global.HYJAppBridge.setSyncCredentials === 'function') {
        const token = (state.session && state.session.token) ? String(state.session.token) : '';
        global.HYJAppBridge.setSyncCredentials(String(state.apiUrl || ''), token);
      }
    } catch (e) {}
  }

  function parseNoticePlatformAndTitle(notice) {
    const rawTitle = String((notice && notice.title) || '系統通知');
    let platform = String((notice && notice.platform) || '').toLowerCase();
    let cleanTitle = rawTitle;
    if (/^\[APP\]\s*/i.test(rawTitle)) {
      if (!platform) platform = 'app';
      cleanTitle = rawTitle.replace(/^\[APP\]\s*/i, '').trim() || '系統通知';
    } else if (/^\[WEB\]\s*/i.test(rawTitle)) {
      if (!platform) platform = 'web';
      cleanTitle = rawTitle.replace(/^\[WEB\]\s*/i, '').trim() || '系統通知';
    }
    if (platform !== 'app' && platform !== 'web') platform = 'both';
    return { platform, cleanTitle };
  }

  function queueAndShowNotices(list) {
    const localDismissed = new Set(safeReadJson(KEYS.DISMISSED_NOTICES, []));
    const curDismissPrefix = (state.session && state.session.user && state.session.user.userId)
      ? (String(state.session.user.userId) + ':')
      : 'guest:';
    const inApp = isAndroidAppClient();

    list.forEach(n => {
      if (!n || !n.noticeId) return;
      const parsed = parseNoticePlatformAndTitle(n);

      // Separate broadcast routing:
      // - Web browser ignores [APP]-only notices (without dismissing them)
      // - Android App ignores [WEB]-only notices (without dismissing them)
      if (!inApp && parsed.platform === 'app') return;
      if (inApp && parsed.platform === 'web') return;

      if (state.shownNoticeIds.has(n.noticeId)) return;
      if (localDismissed.has(curDismissPrefix + n.noticeId)
          || (curDismissPrefix === 'guest:' && localDismissed.has(n.noticeId))) return;
      if (inApp && global.HYJAppBridge && typeof global.HYJAppBridge.isBroadcastConfirmed === 'function') {
        try {
          if (global.HYJAppBridge.isBroadcastConfirmed(String(n.noticeId))) {
            state.shownNoticeIds.add(n.noticeId);
            return;
          }
        } catch (e) {}
      }
      state.shownNoticeIds.add(n.noticeId);

      if (inApp) {
        // Inside Android App: ALSO send a phone status-bar notification (deduped natively if already pushed),
        // AND STILL push into noticesQueue so the user ALWAYS sees the "我收到了 / 我了解了" confirmation modal!
        try {
          global.HYJAppBridge.showBroadcastNotification(
            String(n.noticeId),
            parsed.cleanTitle,
            String(n.message || ''),
            String(n.targetType || 'all'),
            Number(n.createdAt) || Date.now()
          );
        } catch (e) {}
      }

      state.noticesQueue.push(Object.assign({}, n, { title: parsed.cleanTitle, platform: parsed.platform }));
    });
    showNextNoticeIfAny();
  }

  function markNoticeConfirmedFromApp(noticeId) {
    if (!noticeId) return;
    const idStr = String(noticeId);
    state.shownNoticeIds.add(idStr);
    const arr = safeReadJson(KEYS.DISMISSED_NOTICES, []);
    if (!arr.includes(idStr)) {
      arr.push(idStr);
      safeWriteJson(KEYS.DISMISSED_NOTICES, arr.slice(-100));
    }
    const wasCurrent = state.noticesQueue.length > 0 && String(state.noticesQueue[0].noticeId) === idStr;
    state.noticesQueue = state.noticesQueue.filter(it => !it || String(it.noticeId) !== idStr);
    if (wasCurrent) {
      const modal = document.getElementById('hyj-notice-modal');
      if (modal) modal.style.display = 'none';
      if (state.noticesQueue.length > 0) {
        setTimeout(showNextNoticeIfAny, 180);
      }
    }
  }

  function showNextNoticeIfAny() {
    if (state.noticesQueue.length === 0) return;
    injectStylesAndModal();
    const modal = document.getElementById('hyj-notice-modal');
    if (!modal || modal.style.display === 'flex') return;
    const item = state.noticesQueue[0];
    const parsed = parseNoticePlatformAndTitle(item);
    const typeLabel = item.targetType === 'specific' ? '📩 專屬通知'
      : (item.targetType === 'guest' ? '👋 訪客通知'
        : (item.targetType === 'registered' ? '🎓 會員通知' : '📢 全站公告'));
    const platTag = parsed.platform === 'app' ? ' · 📱 App 通知'
      : (parsed.platform === 'web' ? ' · 🌐 網頁版' : '');
    document.getElementById('hyj-notice-badge').textContent = typeLabel + platTag;
    document.getElementById('hyj-notice-title').innerHTML = renderDiscordInlineHtml(parsed.cleanTitle || '系統通知');
    document.getElementById('hyj-notice-body').innerHTML = renderDiscordMarkdown(item.message || '');
    modal.style.display = 'flex';
  }

  async function dismissCurrentNotice() {
    const item = state.noticesQueue.shift();
    const modal = document.getElementById('hyj-notice-modal');
    if (modal) modal.style.display = 'none';

    if (item && item.noticeId) {
      const saveLocalDismiss = () => {
        const prefix = (state.session && state.session.user && state.session.user.userId)
          ? (String(state.session.user.userId) + ':')
          : 'guest:';
        const scopedKey = prefix + item.noticeId;
        const arr = safeReadJson(KEYS.DISMISSED_NOTICES, []);
        if (!arr.includes(scopedKey)) {
          arr.push(scopedKey);
          safeWriteJson(KEYS.DISMISSED_NOTICES, arr.slice(-150));
        }
      };
      try {
        if (global.HYJAppBridge && typeof global.HYJAppBridge.onBroadcastConfirmed === 'function') {
          global.HYJAppBridge.onBroadcastConfirmed(String(item.noticeId));
        }
      } catch (e) {}
      saveLocalDismiss();
      if (state.session && state.apiUrl) {
        callApi({
          action: 'dismissNotice',
          token: state.session.token,
          noticeId: item.noticeId
        }, { keepalive: true }).catch(() => {});
      }
    }
    if (state.noticesQueue.length > 0) {
      setTimeout(showNextNoticeIfAny, 180);
    }
  }

  // ================= 認證動作（加速登入 + 轉圈 Loading 彈窗） =================

  async function sendOtp(email, purpose) {
    return callApi({
      action: 'sendOtp',
      email,
      purpose,
      token: state.session ? state.session.token : ''
    });
  }

  function completeAuthLoginFlow(res) {
    const guestItems = collectLocalMergeItems();
    const cloudProgress = res.progress || {};
    const cloudBookmarks = Array.isArray(res.bookmarks) ? res.bookmarks : [];
    applyBookmarksFromCloud(cloudBookmarks, true);
    saveSession(res.token, res.user);
    const optimisticMap = mergeGuestIntoProgressMap(cloudProgress, guestItems);
    applyCloudToLocalStorage(optimisticMap, true, true);
    mergeLocalAfterAuth(cloudProgress, cloudBookmarks, guestItems)
      .then(() => fetchPlatformState(false))
      .catch(() => {});
  }

  async function registerWithOtp({ email, otp, nickname, password }) {
    const res = await callApi({ action: 'register', email, otp, nickname, password });
    completeAuthLoginFlow(res);
    return res;
  }

  async function loginWithEmail(email, password) {
    const res = await callApi({ action: 'login', email, password });
    completeAuthLoginFlow(res);
    return res;
  }

  async function resetPasswordWithOtp({ email, otp, newPassword }) {
    return callApi({ action: 'resetPassword', email, otp, newPassword });
  }

  async function loginWithGoogleCredential(credential) {
    const res = await callApi({ action: 'googleLogin', credential });
    completeAuthLoginFlow(res);
    return res;
  }

  async function updateProfileNickname(nickname) {
    if (!state.session) throw new Error('請先登入');
    const res = await callApi({ action: 'updateProfile', token: state.session.token, nickname });
    saveSession(res.token, res.user);
    fetchPlatformState(false).catch(() => {});
    return res.user;
  }

  async function verifyProfileEmailOtp(email, otp, currentPassword, googleCredential) {
    if (!state.session) throw new Error('請先登入');
    const payload = { action: 'verifyProfileEmail', token: state.session.token, email, otp };
    if (currentPassword) payload.currentPassword = currentPassword;
    if (googleCredential) payload.googleCredential = googleCredential;
    const res = await callApi(payload);
    saveSession(res.token, res.user);
    return res.user;
  }

  // ================= Auth Modal、個人主頁、排行榜、頁尾計數器 UI =================

  function injectStylesAndModal() {
    if (state.modalInjected) return;
    state.modalInjected = true;

    const style = document.createElement('style');
    style.textContent = `
      .hyj-sync-dock {
        position: fixed; right: max(14px, env(safe-area-inset-right)); bottom: max(14px, env(safe-area-inset-bottom)); z-index: 9990;
        display: inline-flex; align-items: center; gap: 5px;
        background: rgba(15, 23, 42, 0.94); backdrop-filter: blur(8px);
        padding: 5px; border-radius: 999px; border: 1px solid #334155;
        box-shadow: 0 8px 22px rgba(15,23,42,0.28);
        font-family: system-ui, -apple-system, sans-serif;
      }
      .hyj-sync-pill, .hyj-sync-now-btn, .hyj-sync-lb-btn, .hyj-dock-toggle {
        border: none; border-radius: 999px; padding: 7px 11px; font-size: 12.5px; font-weight: 600;
        display: inline-flex; align-items: center; gap: 5px; cursor: pointer;
        font-family: inherit; transition: background 0.15s, transform 0.12s; white-space: nowrap;
      }
      .hyj-dock-toggle { background: rgba(255,255,255,0.1); color: #cbd5e1; padding: 7px 8px; }
      .hyj-dock-toggle:hover { background: rgba(255,255,255,0.2); color: #fff; }
      .hyj-sync-dock.collapsed .hyj-sync-now-btn,
      .hyj-sync-dock.collapsed .hyj-sync-lb-btn,
      .hyj-sync-dock.collapsed .hyj-sync-pill { display: none; }
      .hyj-sync-dock.collapsed .hyj-dock-toggle { padding: 6px 10px; color: #f8fafc; }
      body.hyj-has-dock { padding-bottom: 68px; }
      .hyj-sync-now-btn { background: #2563eb; color: #fff; }
      .hyj-sync-now-btn:hover { background: #1d4ed8; }
      .hyj-sync-now-btn:disabled { opacity: 0.7; cursor: wait; }
      .hyj-sync-lb-btn { background: rgba(245,158,11,0.18); color: #fcd34d; }
      .hyj-sync-lb-btn:hover { background: rgba(245,158,11,0.3); }
      .hyj-sync-pill { background: transparent; color: #f8fafc; }
      .hyj-sync-pill:hover { background: rgba(255,255,255,0.12); }
      .hyj-sync-dot { width: 8px; height: 8px; border-radius: 50%; background: #94a3b8; display: inline-block; }
      .hyj-sync-dot.ok { background: #22c55e; }
      .hyj-sync-dot.busy { background: #f59e0b; }
      .hyj-sync-dot.err { background: #ef4444; }
      .hyj-sync-toast {
        position: fixed; right: max(16px, env(safe-area-inset-right)); bottom: calc(68px + env(safe-area-inset-bottom)); z-index: 10010;
        background: #0f172a; color: #f8fafc; padding: 9px 14px; border-radius: 10px;
        font-size: 13px; font-weight: 500; box-shadow: 0 10px 24px rgba(0,0,0,0.25);
        border: 1px solid #334155; max-width: calc(100vw - 32px); display: none;
        font-family: system-ui, -apple-system, sans-serif;
      }
      .hyj-auth-backdrop {
        position: fixed; inset: 0; background: rgba(15,23,42,0.65); z-index: 10000;
        display: none; align-items: center; justify-content: center; padding: 16px;
        font-family: system-ui, -apple-system, sans-serif;
      }
      .hyj-auth-card {
        background: #fff; color: #1e293b; width: 100%; max-width: 450px; max-height: 92dvh;
        overflow-y: auto; overflow-x: hidden; border-radius: 16px; padding: 24px; position: relative;
        box-shadow: 0 24px 48px rgba(0,0,0,0.25); box-sizing: border-box;
      }
      .hyj-auth-loading {
        position: absolute; inset: 0; background: rgba(255,255,255,0.92); backdrop-filter: blur(2px);
        z-index: 20; display: none; flex-direction: column; align-items: center; justify-content: center;
        border-radius: 16px; gap: 14px; padding: 24px; text-align: center;
      }
      .hyj-spinner {
        width: 42px; height: 42px; border: 4px solid #e2e8f0; border-top-color: #2563eb;
        border-radius: 50%; animation: hyjSpin 0.75s linear infinite;
      }
      @keyframes hyjSpin { to { transform: rotate(360deg); } }
      .hyj-loading-text { font-size: 14px; font-weight: 700; color: #1e293b; line-height: 1.5; }
      .hyj-auth-close {
        position: absolute; top: 14px; right: 14px; width: 32px; height: 32px; border-radius: 50%;
        border: none; background: #f1f5f9; color: #334155; cursor: pointer; font-size: 16px; z-index: 5;
      }
      .hyj-auth-close:hover { background: #e2e8f0; }
      .hyj-auth-tabs { display: flex; gap: 6px; margin: 12px 0 16px; background: #f1f5f9; padding: 4px; border-radius: 10px; }
      .hyj-auth-tab {
        flex: 1; border: none; background: transparent; padding: 8px 6px; border-radius: 7px;
        cursor: pointer; font-size: 13px; font-weight: 600; color: #475569; font-family: inherit; white-space: nowrap;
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
      .hyj-row input { min-width: 0; flex: 1; }
      .hyj-btn {
        background: #2563eb; color: #fff; border: none; border-radius: 8px; padding: 9px 14px;
        font-size: 13.5px; font-weight: 600; cursor: pointer; font-family: inherit; transition: 0.15s;
        text-decoration: none; display: inline-flex; align-items: center; justify-content: center; gap: 5px;
      }
      .hyj-btn:hover { background: #1d4ed8; }
      .hyj-btn:disabled { background: #94a3b8; cursor: not-allowed; }
      .hyj-btn-outline { background: #fff; color: #334155; border: 1px solid #cbd5e1; }
      .hyj-btn-outline:hover { background: #f8fafc; }
      .hyj-btn-danger { background: #dc2626; }
      .hyj-btn-danger:hover { background: #b91c1c; }
      .hyj-btn-admin { background: #0f766e; }
      .hyj-btn-admin:hover { background: #115e59; }
      .hyj-divider { display: flex; align-items: center; gap: 10px; margin: 14px 0; font-size: 12px; color: #94a3b8; }
      .hyj-divider::before, .hyj-divider::after { content: ''; flex: 1; height: 1px; background: #e2e8f0; }
      .hyj-status { font-size: 13px; margin-top: 10px; font-weight: 500; min-height: 18px; }
      .hyj-google-slot { display: flex; justify-content: center; width: 100%; min-height: 44px; align-items: center; overflow: hidden; }
      .hyj-prof-head { display: flex; align-items: center; gap: 12px; margin-bottom: 12px; }
      .hyj-avatar { width: 46px; height: 46px; border-radius: 50%; background: #2563eb; color: #fff; font-size: 20px; font-weight: 800; display: flex; align-items: center; justify-content: center; flex-shrink: 0; }
      .hyj-badge-pill { display: inline-flex; align-items: center; gap: 4px; font-size: 11px; font-weight: 700; padding: 2px 8px; border-radius: 999px; }
      .hyj-badge-ok { background: #dcfce7; color: #166534; }
      .hyj-badge-warn { background: #fef3c7; color: #92400e; }
      .hyj-badge-admin { background: #ccfbf1; color: #0f766e; }
      .hyj-stats-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; margin: 10px 0 12px; }
      .hyj-stat-cell { background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 10px; padding: 8px; text-align: center; }
      .hyj-stat-val { font-size: 15px; font-weight: 800; color: #0f172a; }
      .hyj-stat-lbl { font-size: 11px; color: #64748b; }
      .hyj-verify-card { background: #fffbeb; border: 1px solid #fde68a; border-radius: 10px; padding: 12px; margin: 12px 0; }
      .hyj-lb-tabs { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 12px; }
      .hyj-lb-tab { border: 1px solid #cbd5e1; background: #fff; color: #475569; padding: 5px 12px; border-radius: 999px; font-size: 12.5px; font-weight: 600; cursor: pointer; font-family: inherit; }
      .hyj-lb-tab.active { background: #2563eb; color: #fff; border-color: #2563eb; }
      .hyj-lb-top3 { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; margin: 10px 0; }
      .hyj-lb-podium { border: 1px solid #e2e8f0; border-radius: 12px; padding: 10px 8px; text-align: center; background: #f8fafc; }
      .hyj-lb-podium.r1 { background: #fefce8; border-color: #fde047; }
      .hyj-lb-podium.r2 { background: #f8fafc; border-color: #cbd5e1; }
      .hyj-lb-podium.r3 { background: #fff7ed; border-color: #fdba74; }
      .hyj-lb-myrank { background: #eff6ff; border: 1px solid #bfdbfe; color: #1e40af; border-radius: 10px; padding: 10px 12px; font-size: 13px; margin-top: 8px; line-height: 1.5; }
      .hyj-site-footer {
        max-width: 980px; margin: 28px auto 72px; padding: 14px 16px; text-align: center;
        font-size: 13px; color: #64748b; border-top: 1px dashed #cbd5e1;
        font-family: system-ui, -apple-system, sans-serif;
      }
      @media (max-width: 560px) {
        .hyj-lb-top3 { grid-template-columns: 1fr; }
        .hyj-auth-card { padding: 18px 16px; }
        .hyj-auth-tab { font-size: 12px; padding: 7px 4px; }
        .hyj-sync-dock { right: max(8px, env(safe-area-inset-right)); bottom: max(8px, env(safe-area-inset-bottom)); padding: 4px; gap: 3px; max-width: calc(100vw - 16px); overflow-x: auto; }
        .hyj-sync-pill, .hyj-sync-now-btn, .hyj-sync-lb-btn { padding: 6px 8px; font-size: 11.5px; gap: 4px; }
        .hyj-dock-toggle { padding: 6px 7px; font-size: 11.5px; }
      }
    `;
    document.head.appendChild(style);

    const toastEl = document.createElement('div');
    toastEl.className = 'hyj-sync-toast';
    document.body.appendChild(toastEl);
    state.toastEl = toastEl;

    // 1. 帳號登入與個人主頁 Modal
    const modal = document.createElement('div');
    modal.id = 'hyj-auth-modal';
    modal.className = 'hyj-auth-backdrop';
    modal.setAttribute('role', 'dialog');
    modal.setAttribute('aria-modal', 'true');
    modal.innerHTML = `
      <div class="hyj-auth-card">
        <div id="hyj-auth-loading" class="hyj-auth-loading">
          <div class="hyj-spinner"></div>
          <div id="hyj-auth-loading-text" class="hyj-loading-text">正在處理，請稍候...</div>
        </div>
        <button type="button" class="hyj-auth-close" id="hyj-auth-close-btn" title="關閉">✕</button>

        <div id="hyj-auth-logged-in" style="display:none;">
          <div class="hyj-prof-head">
            <div class="hyj-avatar" id="hyj-prof-avatar">U</div>
            <div style="min-width:0;flex:1;">
              <div style="font-weight:800;font-size:17px;word-break:break-word;" id="hyj-user-name-display"></div>
              <div style="font-size:12.5px;color:#64748b;word-break:break-all;" id="hyj-user-email-display"></div>
              <div style="display:flex;gap:5px;flex-wrap:wrap;margin-top:5px;" id="hyj-prof-badges"></div>
            </div>
          </div>

          <div class="hyj-stats-grid">
            <div class="hyj-stat-cell">
              <div class="hyj-stat-val" id="hyj-stat-time">0m</div>
              <div class="hyj-stat-lbl">有效刷題時間</div>
            </div>
            <div class="hyj-stat-cell">
              <div class="hyj-stat-val" id="hyj-stat-ans">0</div>
              <div class="hyj-stat-lbl">累計作答題數</div>
            </div>
            <div class="hyj-stat-cell">
              <div class="hyj-stat-val" id="hyj-stat-subj">0</div>
              <div class="hyj-stat-lbl">已同步科目</div>
            </div>
          </div>

          <div class="hyj-fg">
            <label>修改個人顯示暱稱（排行榜將只顯示此暱稱）</label>
            <div class="hyj-row">
              <input type="text" id="hyj-prof-nick-input" maxlength="30" placeholder="輸入新暱稱..." style="flex:1;" />
              <button type="button" class="hyj-btn" id="hyj-prof-nick-save">儲存暱稱</button>
            </div>
          </div>

          <div id="hyj-prof-verify-box" class="hyj-verify-card" style="display:none;">
            <div style="font-weight:700;font-size:13px;color:#92400e;margin-bottom:6px;">📧 站內信箱驗證（驗證後將標記為已認證信箱）</div>
            <div class="hyj-fg" style="margin-bottom:8px;">
              <div class="hyj-row">
                <input type="email" id="hyj-prof-verify-email" placeholder="your@gmail.com" style="flex:1;background:#fff;" />
                <button type="button" class="hyj-btn hyj-btn-outline" id="hyj-prof-send-otp" style="font-size:12px;">寄送驗證碼</button>
              </div>
            </div>
            <div id="hyj-prof-verify-pwd-wrap" class="hyj-fg" style="margin-bottom:8px;">
              <input type="password" id="hyj-prof-verify-pwd" placeholder="請輸入目前密碼以確認本人身分" style="width:100%;padding:8px 10px;border:1px solid #cbd5e1;border-radius:8px;font-size:13.5px;background:#fff;box-sizing:border-box;" />
            </div>
            <div id="hyj-prof-verify-reauth-wrap" style="display:none;margin-bottom:8px;">
              <div style="font-size:12px;color:#92400e;margin-bottom:4px;">純 Google 帳號需重新驗證 Google 身分（5 分鐘內有效）：</div>
              <div id="hyj-prof-reauth-google-slot" class="hyj-google-slot" style="min-height:40px;"></div>
              <div id="hyj-prof-reauth-status" style="font-size:12px;color:#475569;margin-top:3px;"></div>
            </div>
            <div class="hyj-row">
              <input type="text" id="hyj-prof-verify-otp" maxlength="6" placeholder="輸入 6 位數驗證碼" style="flex:1;padding:8px 10px;border:1px solid #cbd5e1;border-radius:8px;font-size:13.5px;" />
              <button type="button" class="hyj-btn" id="hyj-prof-verify-submit">驗證信箱</button>
            </div>
          </div>

          <div id="hyj-prof-admin-wrap" style="display:none;margin-bottom:10px;">
            <a href="/create-by-hyj/admin.html" class="hyj-btn hyj-btn-admin" style="width:100%;">🛠️ 進入管理員介面</a>
          </div>

          <div style="font-size:12px;color:#16a34a;margin-bottom:8px;" id="hyj-user-sync-summary"></div>
          <div style="display:flex;gap:8px;flex-wrap:wrap;">
            <button type="button" class="hyj-btn" style="flex:1;" id="hyj-manual-push-btn">⬆️ 上傳目前進度</button>
            <button type="button" class="hyj-btn hyj-btn-outline" style="flex:1;" id="hyj-manual-pull-btn">⬇️ 從雲端拉取</button>
          </div>
          <div style="margin-top:8px;">
            <button type="button" class="hyj-btn hyj-btn-danger" style="width:100%;" id="hyj-logout-btn">登出帳號</button>
          </div>
          <div class="hyj-status" id="hyj-account-status"></div>
        </div>

        <div id="hyj-auth-guest">
          <h3 style="margin:0 0 4px;font-size:19px;">👤 學生帳號登入 / 註冊</h3>
          <p style="margin:0 0 12px;font-size:13px;color:#64748b;">登入後跨站自動儲存錯題本、刷題第幾題與參與排行榜競爭。</p>

          <div id="hyj-google-wrap">
            <div id="hyj-google-btn-slot" class="hyj-google-slot"></div>
            <p id="hyj-google-hint" style="margin:4px 0 0;font-size:11px;color:#94a3b8;text-align:center;"></p>
            <div class="hyj-divider">或使用 Email 帳號</div>
          </div>

          <div class="hyj-auth-tabs">
            <button type="button" class="hyj-auth-tab active" data-tab="login">密碼登入</button>
            <button type="button" class="hyj-auth-tab" data-tab="register">Email 註冊</button>
            <button type="button" class="hyj-auth-tab" data-tab="reset">忘記密碼</button>
          </div>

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

          <div id="hyj-panel-register" style="display:none;">
            <div class="hyj-fg">
              <label>Email 信箱（將寄送 6 位數驗證碼）</label>
              <div class="hyj-row">
                <input type="email" id="hyj-reg-email" placeholder="name@gmail.com" style="flex:1;" />
                <button type="button" class="hyj-btn hyj-btn-outline" style="flex-shrink:0;font-size:12px;" id="hyj-reg-send-otp">寄送驗證碼</button>
              </div>
            </div>
            <div class="hyj-fg">
              <label>6 位數驗證碼（10 分鐘內有效）</label>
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
            隱私說明：僅讀取 Email 與顯示暱稱用於跨裝置識別與排行榜匿名顯示。
          </p>
        </div>
      </div>
    `;
    document.body.appendChild(modal);

    // 2. 管理員彈窗通知 Modal
    const noticeModal = document.createElement('div');
    noticeModal.id = 'hyj-notice-modal';
    noticeModal.className = 'hyj-auth-backdrop';
    noticeModal.setAttribute('role', 'dialog');
    noticeModal.innerHTML = `
      <div class="hyj-auth-card" style="max-width:420px;">
        <div style="margin-bottom:8px;">
          <span id="hyj-notice-badge" class="hyj-badge-pill hyj-badge-ok">📢 系統通知</span>
        </div>
        <h3 id="hyj-notice-title" style="margin:0 0 10px;font-size:18px;color:#0f172a;">通知標題</h3>
        <div id="hyj-notice-body" style="font-size:14px;color:#334155;line-height:1.7;white-space:normal;word-break:break-word;background:#f8fafc;padding:12px 14px;border-radius:10px;border:1px solid #e2e8f0;margin-bottom:16px;"></div>
        <button type="button" id="hyj-notice-confirm-btn" class="hyj-btn" style="width:100%;">✓ 我收到了 / 我了解了</button>
      </div>
    `;
    document.body.appendChild(noticeModal);
    document.getElementById('hyj-notice-confirm-btn').onclick = dismissCurrentNotice;

    // 3. 排行榜彈窗 Modal（供各題庫頁隨時查看）
    const lbModal = document.createElement('div');
    lbModal.id = 'hyj-lb-modal';
    lbModal.className = 'hyj-auth-backdrop';
    lbModal.setAttribute('role', 'dialog');
    lbModal.innerHTML = `
      <div class="hyj-auth-card" style="max-width:540px;">
        <button type="button" class="hyj-auth-close" id="hyj-lb-close-btn" title="關閉">✕</button>
        <h3 style="margin:0 0 10px;font-size:19px;display:flex;align-items:center;gap:6px;">🏆 學習排行榜</h3>
        <div id="hyj-lb-modal-body"></div>
      </div>
    `;
    document.body.appendChild(lbModal);
    lbModal.addEventListener('click', e => { if (e.target === lbModal) lbModal.style.display = 'none'; });
    document.getElementById('hyj-lb-close-btn').onclick = () => { lbModal.style.display = 'none'; };

    // 綁定認證與個人主頁事件
    modal.addEventListener('click', e => {
      if (e.target === modal) closeAuthModal();
    });
    document.addEventListener('keydown', e => {
      if (e.key === 'Escape') {
        if (modal.style.display === 'flex') closeAuthModal();
        if (lbModal.style.display === 'flex') lbModal.style.display = 'none';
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
      setAuthLoading(true, '正在驗證帳號與密碼，請稍候...');
      try {
        await loginWithEmail(email, pwd);
        document.getElementById('hyj-login-pwd').value = '';
        renderAuthModalState();
        setProfileStatus('登入成功！', '#16a34a');
        if (state.authCloseTimer) clearTimeout(state.authCloseTimer);
        state.authCloseTimer = setTimeout(() => { state.authCloseTimer = null; closeAuthModal(); }, 500);
      } catch (err) {
        setAuthStatus(err.message, '#dc2626');
      } finally {
        btn.disabled = false;
        setAuthLoading(false);
      }
    };

    const handleSendOtpClick = async (emailInputId, purpose, btnEl, statusTargetId) => {
      if (state.otpCooldownSec > 0) return;
      const email = document.getElementById(emailInputId).value.trim();
      if (!email) {
        if (statusTargetId) setProfileStatus('請先輸入 Email 信箱', '#dc2626');
        else setAuthStatus('請先輸入 Email 信箱', '#dc2626');
        return;
      }
      btnEl.disabled = true;
      setAuthLoading(true, '正在透過 Gmail 寄送驗證碼，請稍候...');
      try {
        const res = await sendOtp(email, purpose);
        const msg = '驗證碼已寄出，請至信箱收信（若沒看到請檢查垃圾信）！';
        if (statusTargetId) setProfileStatus(msg, '#16a34a');
        else setAuthStatus(msg, '#16a34a');
        startOtpCooldown(res.cooldownSec || 60);
      } catch (err) {
        btnEl.disabled = false;
        if (statusTargetId) setProfileStatus(err.message, '#dc2626');
        else setAuthStatus(err.message, '#dc2626');
      } finally {
        setAuthLoading(false);
      }
    };

    document.getElementById('hyj-reg-send-otp').onclick = function () {
      handleSendOtpClick('hyj-reg-email', 'register', this);
    };
    document.getElementById('hyj-rst-send-otp').onclick = function () {
      handleSendOtpClick('hyj-rst-email', 'reset', this);
    };
    document.getElementById('hyj-prof-send-otp').onclick = function () {
      handleSendOtpClick('hyj-prof-verify-email', 'verifyEmail', this, 'hyj-account-status');
    };

    document.getElementById('hyj-reg-submit').onclick = async () => {
      const btn = document.getElementById('hyj-reg-submit');
      const email = document.getElementById('hyj-reg-email').value.trim();
      const otp = document.getElementById('hyj-reg-otp').value.trim();
      const nickname = document.getElementById('hyj-reg-nick').value.trim();
      const password = document.getElementById('hyj-reg-pwd').value;
      if (!email || !/^\d{6}$/.test(otp) || password.length < 6) {
        return setAuthStatus('請輸入有效 Email、6 位數驗證碼與至少 6 碼密碼', '#dc2626');
      }
      btn.disabled = true;
      setAuthLoading(true, '正在驗證註冊資料與建立帳號，請稍候...');
      try {
        await registerWithOtp({ email, otp, nickname, password });
        document.getElementById('hyj-reg-otp').value = '';
        document.getElementById('hyj-reg-pwd').value = '';
        renderAuthModalState();
        setProfileStatus('註冊成功！已自動登入。', '#16a34a');
        if (state.authCloseTimer) clearTimeout(state.authCloseTimer);
        state.authCloseTimer = setTimeout(() => { state.authCloseTimer = null; closeAuthModal(); }, 500);
      } catch (err) {
        setAuthStatus(err.message, '#dc2626');
      } finally {
        btn.disabled = false;
        setAuthLoading(false);
      }
    };

    document.getElementById('hyj-rst-submit').onclick = async () => {
      const btn = document.getElementById('hyj-rst-submit');
      const email = document.getElementById('hyj-rst-email').value.trim();
      const otp = document.getElementById('hyj-rst-otp').value.trim();
      const newPassword = document.getElementById('hyj-rst-pwd').value;
      if (!email || !/^\d{6}$/.test(otp) || newPassword.length < 6) {
        return setAuthStatus('請輸入有效 Email、6 位數驗證碼與至少 6 碼新密碼', '#dc2626');
      }
      btn.disabled = true;
      setAuthLoading(true, '正在驗證並重設密碼，請稍候...');
      try {
        await resetPasswordWithOtp({ email, otp, newPassword });
        document.getElementById('hyj-rst-otp').value = '';
        document.getElementById('hyj-rst-pwd').value = '';
        modal.querySelector('.hyj-auth-tab[data-tab="login"]').click();
        document.getElementById('hyj-login-email').value = email;
        setAuthStatus('密碼已重設成功！請使用新密碼登入。', '#16a34a');
      } catch (err) {
        setAuthStatus(err.message, '#dc2626');
      } finally {
        btn.disabled = false;
        setAuthLoading(false);
      }
    };

    document.getElementById('hyj-prof-nick-save').onclick = async () => {
      const nick = document.getElementById('hyj-prof-nick-input').value.trim();
      if (!nick) return setProfileStatus('請輸入新暱稱', '#dc2626');
      setAuthLoading(true, '正在儲存新暱稱，請稍候...');
      try {
        await updateProfileNickname(nick);
        setProfileStatus('暱稱已更新完成！', '#16a34a');
        renderAuthModalState();
      } catch (err) {
        setProfileStatus(err.message, '#dc2626');
      } finally {
        setAuthLoading(false);
      }
    };

    document.getElementById('hyj-prof-verify-submit').onclick = async () => {
      const email = document.getElementById('hyj-prof-verify-email').value.trim();
      const otp = document.getElementById('hyj-prof-verify-otp').value.trim();
      const u = state.session && state.session.user;
      const isGoogleOnly = Boolean(u && u.authProvider === 'google');
      const pwdEl = document.getElementById('hyj-prof-verify-pwd');
      const currentPassword = pwdEl ? pwdEl.value : '';
      const googleCredential = state.verifyReauthGoogleCred || '';
      if (!email || !otp) return setProfileStatus('請輸入信箱與 6 位數驗證碼', '#dc2626');
      if (isGoogleOnly && !googleCredential) {
        return setProfileStatus('純 Google 帳號請先點上方按鈕重新驗證 Google 身分', '#dc2626');
      }
      if (!isGoogleOnly && !currentPassword) {
        return setProfileStatus('請輸入目前密碼以確認本人身分', '#dc2626');
      }
      setAuthLoading(true, '正在驗證信箱，請稍候...');
      try {
        await verifyProfileEmailOtp(email, otp, isGoogleOnly ? '' : currentPassword, isGoogleOnly ? googleCredential : '');
        document.getElementById('hyj-prof-verify-otp').value = '';
        if (pwdEl) pwdEl.value = '';
        state.verifyReauthGoogleCred = '';
        const rs = document.getElementById('hyj-prof-reauth-status');
        if (rs) rs.textContent = '';
        setProfileStatus('信箱已成功驗證！', '#16a34a');
        renderAuthModalState();
      } catch (err) {
        setProfileStatus(err.message, '#dc2626');
      } finally {
        setAuthLoading(false);
      }
    };

    document.getElementById('hyj-manual-push-btn').onclick = async () => {
      setProfileStatus('正在上傳至雲端...', '#2563eb');
      const ok = await syncNow('push');
      setProfileStatus(ok ? '已立即上傳目前題庫進度到 Google 雲端！' : '上傳失敗', ok ? '#16a34a' : '#dc2626');
      renderAuthModalState();
    };

    document.getElementById('hyj-manual-pull-btn').onclick = async () => {
      setProfileStatus('正在從雲端拉取...', '#2563eb');
      const map = await pullAllProgress(true);
      await fetchPlatformState(false);
      if (map) {
        setProfileStatus(`已完成雲端拉取同步（共 ${Object.keys(map).length} 科紀錄）`, '#16a34a');
        renderAuthModalState();
      } else {
        setProfileStatus('同步失敗，請檢查網路後再試', '#dc2626');
      }
    };

    document.getElementById('hyj-logout-btn').onclick = () => {
      state.verifyReauthGoogleCred = '';
      const rsEl = document.getElementById('hyj-prof-reauth-status');
      if (rsEl) rsEl.textContent = '';
      ['hyj-login-pwd', 'hyj-reg-otp', 'hyj-reg-pwd', 'hyj-rst-otp', 'hyj-rst-pwd', 'hyj-prof-verify-otp', 'hyj-prof-verify-pwd'].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.value = '';
      });
      logout();
      renderAuthModalState();
    };

    [
      ['hyj-login-email', 'hyj-login-submit'],
      ['hyj-login-pwd', 'hyj-login-submit'],
      ['hyj-reg-email', 'hyj-reg-submit'],
      ['hyj-reg-otp', 'hyj-reg-submit'],
      ['hyj-reg-nick', 'hyj-reg-submit'],
      ['hyj-reg-pwd', 'hyj-reg-submit'],
      ['hyj-rst-email', 'hyj-rst-submit'],
      ['hyj-rst-otp', 'hyj-rst-submit'],
      ['hyj-rst-pwd', 'hyj-rst-submit'],
      ['hyj-prof-nick-input', 'hyj-prof-nick-save'],
      ['hyj-prof-verify-pwd', 'hyj-prof-verify-submit'],
      ['hyj-prof-verify-otp', 'hyj-prof-verify-submit']
    ].forEach(([inputId, btnId]) => {
      const inp = document.getElementById(inputId);
      if (inp) {
        inp.addEventListener('keydown', e => {
          if (e.key === 'Enter' && !e.isComposing && e.keyCode !== 229) {
            e.preventDefault();
            const targetBtn = document.getElementById(btnId);
            if (targetBtn && !targetBtn.disabled) targetBtn.click();
          }
        });
      }
    });
  }

  function setAuthLoading(active, msg) {
    const el = document.getElementById('hyj-auth-loading');
    const txt = document.getElementById('hyj-auth-loading-text');
    if (el) el.style.display = active ? 'flex' : 'none';
    if (txt && msg) txt.textContent = msg;
  }

  function setAuthStatus(msg, color) {
    const el = document.getElementById('hyj-auth-status');
    if (el) {
      el.style.color = color || '#475569';
      el.textContent = msg || '';
    }
  }

  function setProfileStatus(msg, color) {
    const el = document.getElementById('hyj-account-status');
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
      document.getElementById('hyj-rst-send-otp'),
      document.getElementById('hyj-prof-send-otp')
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
      let settled = false;
      const timer = setTimeout(() => {
        if (settled) return;
        settled = true;
        state.gisLoadingPromise = null;
        try { s.remove(); } catch (e) {}
        reject(new Error('載入 Google 登入元件逾時'));
      }, 12000);
      s.src = 'https://accounts.google.com/gsi/client';
      s.async = true;
      s.defer = true;
      s.onload = () => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        state.gisLoaded = true;
        resolve();
      };
      s.onerror = () => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        state.gisLoadingPromise = null;
        try { s.remove(); } catch (e) {}
        reject(new Error('無法載入 Google 登入元件'));
      };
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
      if (!state.gisInitialized || state.gisClientId !== state.googleClientId) {
        global.google.accounts.id.initialize({
          client_id: state.googleClientId,
          callback: async (resp) => {
            if (!resp || !resp.credential) return;
            if (state.session && state.session.user) {
              state.verifyReauthGoogleCred = resp.credential;
              const rs = document.getElementById('hyj-prof-reauth-status');
              if (rs) {
                rs.style.color = '#16a34a';
                rs.textContent = '✅ 已完成 Google 身分重新驗證（5 分鐘內有效），請輸入驗證碼並送出';
              }
              setProfileStatus('已完成 Google 重新驗證，請按「驗證信箱」完成綁定', '#16a34a');
              return;
            }
            setAuthLoading(true, '正在驗證 Google 帳號與載入進度，請稍候...');
            try {
              await loginWithGoogleCredential(resp.credential);
              renderAuthModalState();
              setProfileStatus('Google 登入成功！', '#16a34a');
              if (state.authCloseTimer) clearTimeout(state.authCloseTimer);
              state.authCloseTimer = setTimeout(() => { state.authCloseTimer = null; closeAuthModal(); }, 500);
            } catch (err) {
              setAuthStatus(err.message, '#dc2626');
            } finally {
              setAuthLoading(false);
            }
          }
        });
        state.gisInitialized = true;
        state.gisClientId = state.googleClientId;
      }
      slot.innerHTML = '';
      const cardEl = slot.closest('.hyj-auth-card');
      const availWidth = slot.clientWidth || (cardEl ? cardEl.clientWidth - 36 : 0) || Math.max(200, (global.innerWidth || 360) - 68);
      const btnWidth = Math.max(200, Math.min(340, Math.floor(availWidth)));
      global.google.accounts.id.renderButton(slot, {
        theme: 'outline',
        size: 'large',
        width: btnWidth,
        text: 'continue_with',
        locale: 'zh_TW'
      });
    } catch (e) {
      slot.innerHTML = '';
      hint.textContent = 'Google 按鈕載入失敗（若處於離線狀態請改用本機紀錄）';
    }
  }

  async function renderReauthGoogleButton() {
    const slot = document.getElementById('hyj-prof-reauth-google-slot');
    const rs = document.getElementById('hyj-prof-reauth-status');
    if (!slot) return;
    if (!state.googleClientId || !state.apiUrl) {
      slot.innerHTML = '';
      if (rs) rs.textContent = '（Google 驗證元件尚未啟用）';
      return;
    }
    try {
      await ensureGisLoaded();
      if (!state.gisInitialized || state.gisClientId !== state.googleClientId) {
        await renderGoogleButton();
      }
      slot.innerHTML = '';
      const cardEl = slot.closest('.hyj-auth-card');
      const availWidth = slot.clientWidth || (cardEl ? cardEl.clientWidth - 60 : 0) || 240;
      const btnWidth = Math.max(190, Math.min(320, Math.floor(availWidth)));
      global.google.accounts.id.renderButton(slot, {
        theme: 'outline',
        size: 'medium',
        width: btnWidth,
        text: 'continue_with',
        locale: 'zh_TW'
      });
    } catch (e) {
      slot.innerHTML = '';
      if (rs) rs.textContent = 'Google 按鈕載入失敗，請確認網路後重試';
    }
  }

  function formatDuration(totalSec) {
    const sec = Math.max(0, Number(totalSec) || 0);
    if (sec < 60) return `${sec}秒`;
    const mins = Math.floor(sec / 60);
    const hrs = Math.floor(mins / 60);
    if (hrs > 0) return `${hrs}小時${mins % 60}分`;
    return `${mins}分`;
  }

  function renderAuthModalState() {
    const loggedInEl = document.getElementById('hyj-auth-logged-in');
    const guestEl = document.getElementById('hyj-auth-guest');
    if (!loggedInEl || !guestEl) return;

    if (state.session && state.session.user) {
      const u = state.session.user;
      loggedInEl.style.display = 'block';
      guestEl.style.display = 'none';
      const nick = u.nickname || '使用者';
      document.getElementById('hyj-prof-avatar').textContent = (Array.from(nick)[0] || 'U').toUpperCase();
      document.getElementById('hyj-user-name-display').textContent = nick;
      document.getElementById('hyj-user-email-display').textContent = u.email || '';
      document.getElementById('hyj-prof-nick-input').value = nick;

      const badges = [];
      badges.push(u.authProvider === 'google'
        ? '<span class="hyj-badge-pill" style="background:#e0e7ff;color:#1e40af;">Google 帳號</span>'
        : (u.authProvider === 'both'
          ? '<span class="hyj-badge-pill" style="background:#e0e7ff;color:#1e40af;">Google + 密碼</span>'
          : '<span class="hyj-badge-pill" style="background:#f1f5f9;color:#334155;">Email 帳號</span>'));
      if (u.siteEmailVerified) {
        badges.push('<span class="hyj-badge-pill hyj-badge-ok">✅ 站內信箱已驗證</span>');
      } else {
        badges.push('<span class="hyj-badge-pill hyj-badge-warn">⚠️ 尚未站內驗證信箱</span>');
      }
      const isPrimaryOwner = Boolean(u.isPrimaryOwner || u.role === 'owner');
      if (isPrimaryOwner) {
        badges.push('<span class="hyj-badge-pill hyj-badge-admin" style="background:#fef3c7;color:#92400e;">👑 主總管</span>');
      } else if (u.role === 'admin') {
        badges.push('<span class="hyj-badge-pill hyj-badge-admin">🛡️ 管理員權限</span>');
      }
      document.getElementById('hyj-prof-badges').innerHTML = badges.join('');

      const verifyBox = document.getElementById('hyj-prof-verify-box');
      if (verifyBox) {
        verifyBox.style.display = u.siteEmailVerified ? 'none' : 'block';
        const emailField = document.getElementById('hyj-prof-verify-email');
        const curUid = String(u.userId || u.email || '');
        if (emailField && (emailField.dataset.uid !== curUid || !emailField.value)) {
          emailField.value = u.email || '';
          emailField.dataset.uid = curUid;
        }
        if (!u.siteEmailVerified) {
          const isGoogleOnly = u.authProvider === 'google';
          const pwdWrap = document.getElementById('hyj-prof-verify-pwd-wrap');
          const reauthWrap = document.getElementById('hyj-prof-verify-reauth-wrap');
          if (pwdWrap) pwdWrap.style.display = isGoogleOnly ? 'none' : 'block';
          if (reauthWrap) reauthWrap.style.display = isGoogleOnly ? 'block' : 'none';
          if (isGoogleOnly) renderReauthGoogleButton();
        }
      }

      const adminWrap = document.getElementById('hyj-prof-admin-wrap');
      if (adminWrap) {
        adminWrap.style.display = (isPrimaryOwner || u.role === 'admin') ? 'block' : 'none';
      }

      const st = u.stats || {};
      const count = Object.keys(state.progressMap || {}).length;
      document.getElementById('hyj-stat-time').textContent = formatDuration(st.activeSeconds || 0);
      document.getElementById('hyj-stat-ans').textContent = String(st.totalAnswered || 0);
      document.getElementById('hyj-stat-subj').textContent = String(count);

      document.getElementById('hyj-user-sync-summary').textContent = `目前已同步 ${count} 個科目的錯題與斷點進度`;
      const pushBtn = document.getElementById('hyj-manual-push-btn');
      if (pushBtn) {
        pushBtn.style.display = state.attachedQuiz ? 'inline-flex' : 'none';
      }
    } else {
      loggedInEl.style.display = 'none';
      guestEl.style.display = 'block';
      setAuthStatus('', '#475569');
      renderGoogleButton();
    }
  }

  function openAuthModal() {
    injectStylesAndModal();
    if (state.authCloseTimer) {
      clearTimeout(state.authCloseTimer);
      state.authCloseTimer = null;
    }
    setProfileStatus('', '#475569');
    const modal = document.getElementById('hyj-auth-modal');
    if (modal) modal.style.display = 'flex';
    renderAuthModalState();
  }

  function closeAuthModal() {
    const modal = document.getElementById('hyj-auth-modal');
    if (modal) modal.style.display = 'none';
  }

  // ================= 排行榜渲染（僅前三名 + 第 4 名起顯示距離前一名差幾分） =================

  function buildLeaderboardInnerHtml(list) {
    if (!Array.isArray(list) || list.length === 0) {
      return '<div style="font-size:13px;color:#64748b;padding:8px 0;">目前尚無開放中的排行榜活動。</div>';
    }
    if (state.activeLeaderboardIdx >= list.length) state.activeLeaderboardIdx = 0;
    const lb = list[state.activeLeaderboardIdx];

    const tabsHtml = list.length > 1
      ? `<div class="hyj-lb-tabs">${list.map((item, idx) =>
        `<button type="button" class="hyj-lb-tab ${idx === state.activeLeaderboardIdx ? 'active' : ''}" data-hyj-lb-idx="${idx}">${escapeHtml(item.name)}</button>`
      ).join('')}</div>`
      : `<div style="font-weight:700;font-size:15px;color:#0f172a;margin-bottom:6px;">${escapeHtml(lb.name)}</div>`;

    const periodText = lb.startAt || lb.endAt
      ? `${lb.startAt ? new Date(lb.startAt).toLocaleString('zh-TW', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' }) : '不限起日'} ~ ${lb.endAt ? new Date(lb.endAt).toLocaleString('zh-TW', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' }) : '不限止日'}`
      : '常態開放';

    const medals = ['🥇 第 1 名', '🥈 第 2 名', '🥉 第 3 名'];
    let top3Html = '';
    if (!lb.top3 || lb.top3.length === 0) {
      top3Html = '<div style="font-size:13px;color:#64748b;padding:12px;background:#f8fafc;border-radius:10px;text-align:center;">目前尚無符合條件的排名紀錄，快去刷題衝上榜首！</div>';
    } else {
      top3Html = `<div class="hyj-lb-top3">${[0, 1, 2].map(i => {
        const row = lb.top3[i];
        if (!row) {
          return `<div class="hyj-lb-podium r${i + 1}"><div style="font-size:12px;font-weight:700;color:#94a3b8;">${medals[i]}</div><div style="font-size:13px;color:#94a3b8;margin-top:6px;">從缺</div></div>`;
        }
        return `
          <div class="hyj-lb-podium r${i + 1}">
            <div style="font-size:12px;font-weight:800;color:#475569;">${medals[i]}</div>
            <div style="font-size:15px;font-weight:800;color:#0f172a;margin:4px 0 2px;word-break:break-word;">${escapeHtml(row.nickname)}</div>
            <div style="font-size:14px;font-weight:700;color:#2563eb;">${escapeHtml(row.score)} ${escapeHtml(lb.unitLabel)}</div>
          </div>
        `;
      }).join('')}</div>`;
    }

    let myRankHtml = '';
    if (state.session && state.session.user) {
      if (lb.myRank) {
        if (lb.myRank.rank <= 3) {
          myRankHtml = `<div class="hyj-lb-myrank">🎉 你目前排名 <strong>第 ${escapeHtml(lb.myRank.rank)} 名</strong>（共 ${escapeHtml(lb.myRank.totalParticipants)} 人參與），目前成績 <strong>${escapeHtml(lb.myRank.score)} ${escapeHtml(lb.unitLabel)}</strong>！</div>`;
        } else {
          myRankHtml = `<div class="hyj-lb-myrank">📍 你目前排名 <strong>第 ${escapeHtml(lb.myRank.rank)} 名</strong>（共 ${escapeHtml(lb.myRank.totalParticipants)} 人參與，目前 <strong>${escapeHtml(lb.myRank.score)} ${escapeHtml(lb.unitLabel)}</strong>），距離前一名（第 ${escapeHtml((Number(lb.myRank.rank) || 1) - 1)} 名）還差 <strong>${escapeHtml(lb.myRank.diffToPrev)} ${escapeHtml(lb.unitLabel)}</strong>！</div>`;
        }
      } else {
        myRankHtml = `<div class="hyj-lb-myrank" style="background:#f8fafc;border-color:#e2e8f0;color:#475569;">💡 你在此榜單尚無有效計分紀錄（共 ${lb.totalParticipants} 人在榜；錯題重作與重複刷同一題不會重複加分）。</div>`;
      }
    } else {
      myRankHtml = `<div class="hyj-lb-myrank" style="background:#f8fafc;border-color:#e2e8f0;color:#475569;">👤 登入帳號後可查看你的即時名次與距離前一名差距（目前僅顯示前三名暱稱）。</div>`;
    }

    return `
      ${tabsHtml}
      <div style="font-size:12px;color:#64748b;display:flex;justify-content:space-between;flex-wrap:wrap;gap:6px;margin-bottom:6px;">
        <span>📌 狀態：<strong>${escapeHtml(lb.statusText || '進行中')}</strong>｜期間：${escapeHtml(periodText)}</span>
        <span>參與人數：${escapeHtml(lb.totalParticipants)} 人</span>
      </div>
      ${top3Html}
      ${myRankHtml}
    `;
  }

  function wireLeaderboardTabEvents(containerEl, rerenderFn) {
    if (!containerEl) return;
    containerEl.querySelectorAll('[data-hyj-lb-idx]').forEach(btn => {
      btn.onclick = () => {
        state.activeLeaderboardIdx = Number(btn.dataset.hyjLbIdx) || 0;
        rerenderFn();
      };
    });
  }

  function renderLeaderboardSection(containerEl) {
    if (!containerEl) return;
    containerEl.innerHTML = buildLeaderboardInnerHtml(state.leaderboards);
    wireLeaderboardTabEvents(containerEl, () => renderLeaderboardSection(containerEl));
  }

  function renderLeaderboardModalBody() {
    const el = document.getElementById('hyj-lb-modal-body');
    if (!el) return;
    el.innerHTML = buildLeaderboardInnerHtml(state.leaderboards);
    wireLeaderboardTabEvents(el, renderLeaderboardModalBody);
  }

  function openLeaderboardModal() {
    injectStylesAndModal();
    renderLeaderboardModalBody();
    const m = document.getElementById('hyj-lb-modal');
    if (m) m.style.display = 'flex';
    fetchPlatformState(false).catch(() => {});
  }

  function renderSiteCounterFooter(loaded = false) {
    const text = state.totalViews > 0 || loaded
      ? `👀 網站總累積點閱次數：${Number(state.totalViews || 0).toLocaleString()} 次`
      : '👀 網站總累積點閱次數：計算中...';
    if (state.footerEl && document.body.contains(state.footerEl)) {
      state.footerEl.textContent = text;
      return;
    }
    let existing = document.getElementById('hyj-site-counter-footer');
    if (!existing) {
      existing = document.createElement('footer');
      existing.id = 'hyj-site-counter-footer';
      existing.className = 'hyj-site-footer';
      document.body.appendChild(existing);
    }
    existing.textContent = text;
    state.footerEl = existing;
  }

  function updateBadgeUI() {
    if (!state.dockEl) return;
    const pillBtn = state.dockEl.querySelector('.hyj-sync-pill');
    const syncBtn = state.dockEl.querySelector('.hyj-sync-now-btn');

    if (pillBtn) {
      const dotCls = state.syncState === 'syncing'
        ? 'busy'
        : (state.syncState === 'error' ? 'err' : (state.session ? 'ok' : ''));
      if (state.session && state.session.user) {
        const name = escapeHtml(state.session.user.nickname || '已登入');
        pillBtn.innerHTML = `<span class="hyj-sync-dot ${dotCls}"></span><span>👤 ${name}</span>`;
        pillBtn.title = '開啟個人主頁與雲端帳號設定';
      } else {
        pillBtn.innerHTML = `<span class="hyj-sync-dot"></span><span>登入帳號</span>`;
        pillBtn.title = '登入 Google 或 Email 帳號跨站同步';
      }
    }

    if (syncBtn) {
      syncBtn.disabled = state.syncState === 'syncing';
      syncBtn.textContent = state.syncState === 'syncing' ? '⏳ 同步中...' : '🔄 立即同步';
    }
  }

  function injectFloatingDock() {
    if (state.dockEl) return;
    injectStylesAndModal();
    const dock = document.createElement('div');
    dock.className = 'hyj-sync-dock';

    const syncBtn = document.createElement('button');
    syncBtn.type = 'button';
    syncBtn.className = 'hyj-sync-now-btn';
    syncBtn.textContent = '🔄 立即同步';
    syncBtn.onclick = () => syncNow('auto');

    const lbBtn = document.createElement('button');
    lbBtn.type = 'button';
    lbBtn.className = 'hyj-sync-lb-btn';
    lbBtn.textContent = '🏆 排行';
    lbBtn.title = '查看網站學習排行榜';
    lbBtn.onclick = openLeaderboardModal;

    const pillBtn = document.createElement('button');
    pillBtn.type = 'button';
    pillBtn.className = 'hyj-sync-pill';
    pillBtn.onclick = openAuthModal;

    const toggleBtn = document.createElement('button');
    toggleBtn.type = 'button';
    toggleBtn.className = 'hyj-dock-toggle';
    const applyDockCollapsed = () => {
      dock.classList.toggle('collapsed', state.dockCollapsed);
      toggleBtn.textContent = state.dockCollapsed ? '☁️ 同步列' : '»';
      toggleBtn.title = state.dockCollapsed ? '展開同步功能列' : '收合同步列（避免遮住下方按鈕）';
    };
    toggleBtn.onclick = () => {
      state.dockCollapsed = !state.dockCollapsed;
      applyDockCollapsed();
    };
    applyDockCollapsed();

    dock.appendChild(syncBtn);
    dock.appendChild(lbBtn);
    dock.appendChild(pillBtn);
    dock.appendChild(toggleBtn);
    document.body.appendChild(dock);
    document.body.classList.add('hyj-has-dock');
    state.dockEl = dock;
    updateBadgeUI();
  }

  // ================= Public Lifecycle =================

  async function init(opts = {}) {
    state.session = loadStoredSession();
    state.progressMap = safeReadJson(KEYS.PROGRESS, {});
    await resolveEndpoints(opts);
    syncCredentialsToAndroidApp();

    if (opts.showFloatingBadge) {
      injectFloatingDock();
    } else {
      injectStylesAndModal();
    }
    renderSiteCounterFooter();
    notifyListeners();

    if (state.apiUrl && !opts.skipPlatformFetch) {
      const shouldHit = opts.countHit !== false && !state.platformInitDone;
      state.platformInitDone = true;
      const pfPromise = fetchPlatformState(shouldHit, Boolean(state.session));
      if (opts.waitForPlatform) {
        await pfPromise;
      }
    }
  }

  async function attachQuiz(opts = {}) {
    const quizId = opts.quizId || detectCurrentQuizId();
    state.attachedQuiz = Object.assign({}, opts, { quizId });
    bindActivityTracker();
    recordActiveInteraction(Date.now());

    await init(Object.assign({ showFloatingBadge: true, countHit: true }, opts));

    if (quizId) {
      const visitMap = safeReadJson(KEYS.LOCAL_VISITS, {});
      visitMap[quizId] = Date.now();
      safeWriteJson(KEYS.LOCAL_VISITS, visitMap);

      const entry = state.progressMap[quizId];
      if (entry && typeof opts.onCloudUpdate === 'function') {
        try {
          opts.onCloudUpdate(entry, {
            cursor: decodeCursor(entry.lastScope),
            allowCursorRestore: !state.hasLocalInteraction
          });
        } catch (e) {}
      } else if (!state.session && typeof opts.onCloudUpdate === 'function') {
        const localSnap = readLocalKnownSnapshot(quizId);
        if (localSnap && (localSnap.wrongIds.length > 0 || localSnap.doneIds.length > 0 || (localSnap.cursor && localSnap.cursor.idx > 0))) {
          try {
            opts.onCloudUpdate({
              wrongIds: localSnap.wrongIds,
              doneIds: localSnap.doneIds,
              totalQuestions: localSnap.totalQuestions,
              lastScope: localSnap.cursor ? encodeCursor(localSnap.cursor) : '',
              lastVisitedAt: localSnap.lastVisitedAt
            }, {
              cursor: localSnap.cursor,
              allowCursorRestore: !state.hasLocalInteraction
            });
          } catch (e) {}
        }
      }
    }
  }

  let lastNoticeRefreshAt = 0;
  function refreshNotices(force = false) {
    if (!state.apiUrl) return Promise.resolve(null);
    const now = Date.now();
    if (!force && now - lastNoticeRefreshAt < 12000) return Promise.resolve(null);
    lastNoticeRefreshAt = now;
    return fetchPlatformState(false, false);
  }

  global.__hyjMarkNoticeConfirmed = markNoticeConfirmedFromApp;

  setInterval(() => {
    try {
      if (document.visibilityState === 'visible' && state.apiUrl && state.platformInitDone) {
        refreshNotices(false);
      }
    } catch (e) {}
  }, 60000);

  global.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') {
      flushAllKeepalive();
    } else if (document.visibilityState === 'visible' && state.apiUrl && state.platformInitDone) {
      refreshNotices(false);
    }
  });
  global.addEventListener('pagehide', flushAllKeepalive);

  global.HYJ_SYNC = {
    KEYS,
    KNOWN_QUIZ_KEYS,
    init,
    attachQuiz,
    syncNow,
    showToast,
    renderDiscordMarkdown,
    renderDiscordInlineHtml,
    applyDiscordMarkdownToDoc,
    attachMarkdownToolbar,
    resetMarkdownPreview,
    encodeCursor,
    decodeCursor,
    extractQuizIdFromUrl,
    getUser: () => (state.session ? state.session.user : null),
    getToken: () => (state.session ? state.session.token : ''),
    isLoggedIn: () => Boolean(state.session && state.session.token),
    logout,
    openAuthModal,
    closeAuthModal,
    openLeaderboardModal,
    renderLeaderboardSection,
    getLeaderboards: () => state.leaderboards,
    getTotalViews: () => state.totalViews,
    canAccessOwnerSpace: () => Boolean(state.canAccessOwnerSpace),
    canManageOwnerSpace: () => Boolean(state.canManageOwnerSpace),
    fetchPlatformState,
    refreshNotices,
    markNoticeConfirmedFromApp,
    pullAllProgress,
    pushQuizProgress,
    recordAnswer,
    recordActiveInteraction,
    recordVisit,
    getQuizStats,
    syncBookmarks,
    logPractice,
    updateProfileNickname,
    getLocalBookmarks: () => safeReadJson(KEYS.BOOKMARKS, []),
    onChange: (fn) => {
      if (typeof fn === 'function') state.listeners.push(fn);
    }
  };
})(window);
