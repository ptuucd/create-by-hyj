# HYJ 刷題平台 — Google 雲端帳號與進度同步設定指南

本指南說明如何啟用 **「Email 驗證碼註冊 + Google 一鍵登入 + Google Sheets 跨站錯題/進度同步」**，並將改版後的檔案同步回 GitHub (`ptuucd/create-by-hyj`)。

---

## 第一步：建立 Google 試算表與 Apps Script 後端

1. 登入你的 Google 帳號，到 [Google Sheets](https://sheets.google.com) 建立一份新的空白試算表（例如命名為 `HYJ_刷題平台資料庫`）。
2. 點選上方選單 **擴充功能 → Apps Script**。
3. 將預設的 `Code.gs` 內容清空，完整貼上 [`gas/UserSyncBackend.gs`](./gas/UserSyncBackend.gs) 的程式碼並按 `Ctrl+S` 存檔。
4. 在上方函式下拉選單選擇 **`setupDatabase`**，按「**執行**」：
   - 第一次執行會要求授權（點「進階 → 前往 ...（不安全）→ 允許」）。
   - 執行完成後，試算表會自動建立 `Users`、`OtpCodes`、`QuizProgress`、`PracticeLogs` 四個工作表，並自動在伺服器端產生加密密鑰（`TOKEN_SECRET`、`SERVER_PEPPER`）。

---

## 第二步：設定「Google 一鍵登入」（選配但強烈建議）

1. 前往 [Google Cloud Console](https://console.cloud.google.com/)，點左上角建立新專案（完全免費、不需綁信用卡）。
2. 左側選單進入 **API 和服務 → OAuth 同意畫面**：
   - 使用者類型選 **「外部（External）」** → 建立。
   - 填寫應用程式名稱（例如 `HYJ 刷題平台`）、使用者支援電子郵件、開發人員聯絡信箱 → 儲存並繼續。
   - 權限範圍維持預設（僅基本 `email`、`profile`、`openid`，不需要加入敏感權限，**不用提交人工審查**）。
   - 完成後回到 OAuth 同意畫面，將發布狀態點擊 **「發布應用程式 → 正式環境（In Production）」**（避免 100 位測試用戶限制）。
3. 左側選單進入 **憑證 → + 建立憑證 → OAuth 用戶端 ID**：
   - 應用程式類型選擇 **「網頁應用程式」**。
   - **已授權的 JavaScript 來源** 新增一筆：`https://ptuucd.github.io`（**不要**加後面子路徑）。
   - 點擊建立後，複製產出的 **用戶端 ID**（格式如 `1234567890-xxxx.apps.googleusercontent.com`）。
4. 回到剛才的 Apps Script 專案：
   - 到左側 **「專案設定 ⚙ → 指令碼屬性 → 新增指令碼屬性」**：
     - 屬性名稱：`GOOGLE_CLIENT_ID`
     - 值：貼上剛才複製的用戶端 ID → 儲存。
   - （也可以直接改 `setupGoogleClientId()` 裡的文字後執行一次）。

---

## 第三步：部署 Apps Script Web App

1. 回到 Apps Script 編輯器右上角，點 **「部署 → 新增部署作業」**。
2. 類型選擇 **「網頁應用程式」**：
   - **執行身分**：`我`（你的 Google 帳號，才能用你的 Gmail 寄驗證碼並寫入試算表）
   - **誰可以存取**：`所有人`（讓同學瀏覽器可以呼叫 API）
3. 點「部署」並複製產出的 **`https://script.google.com/macros/s/.../exec`** 網址。

> **小提醒**：以後如果有修改 `UserSyncBackend.gs`，記得點 **「部署 → 管理部署作業 → 編輯（鉛筆）→ 版本選『建立新版本』→ 部署」**，新版才會生效！

---

## 第四步：將檔案上傳至 GitHub 並完成後台綁定

1. 把 `create-by-hyj/` 資料夾內更新後的檔案上傳覆蓋到你的 GitHub 儲存庫 `ptuucd/create-by-hyj`（`main` 分支）：
   - `index.html`
   - `admin.html`
   - `hyj-sync.js`
   - `data.json`（保留了你原本的所有文章、加密 Token 與匿名建議設定，並新增預設主題欄位）
2. 同時把以下題庫網頁也上傳更新到各自對應的 GitHub 儲存庫，就會開始自動同步錯題與作答進度：
   - 體育題庫（`pe2-115up`）：`c:\Users\User\qu\index.html`
   - 數位邏輯（`ee-ma-125`）：`c:\Users\User\qu\ee-ma-125\index.html`
3. 打開 `https://ptuucd.github.io/create-by-hyj/admin.html` 登入管理員：
   - 展開 **「⚙️ Google 雲端橋接與會員同步設定」**，填入：
     - **會員登入與進度同步 Apps Script 網址**：貼上第三步的 `/exec` 網址
     - **Google 登入 Client ID**：貼上第二步的用戶端 ID
   - 點擊 **「儲存會員同步設定」**。
4. 等待約 30 秒～1 分鐘讓 GitHub Pages 更新後，回到首頁即可測試「Email 驗證碼註冊」與「Google 一鍵登入」！
