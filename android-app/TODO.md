# HYJ 刷題 開發紀錄

目前最新版本：v1.7.4 (versionCode 32)

## 已完成（v1.7.4）
- [x] **Discord 語法擴充（App ＋ 網站）**：新增 `` `行內公式／程式碼` ``、`> 引用`、`~~刪除線~~`（保護單 `_` 與單 `~`），補齊對稱巢狀結尾 `***`（`**bold *italic***`、`*italic **bold***`）。
- [x] **Discord 語法一鍵快捷工具列＋即時預覽**：App 新增 `DiscordMarkdownToolbar` 套用於便利貼、提醒、圖庫與錯題截圖備註；網站 `hyj-sync.js` 新增 `attachMarkdownToolbar`＋`resetMarkdownPreview` 套用於建議箱、廣播、副標、會員通知。
- [x] **便利貼多圖附件（最多 4 張）＋直接拍照＋從錯題圖庫挑**：`StickyNoteItem` 升級 `imageFiles`（自動相容舊版 `imageFile`）、支援相簿多選、免權限直接拍照（`ApkFileProvider` 暫存）、從圖庫獨立複製、多圖全螢幕上下張切換縮放。
- [x] **便利貼一鍵分享重點圖卡**：新增 `StickyNoteCardExporter` 產出高解析 PNG（含 Discord 排版＋多圖排版）並透過 `ApkFileProvider` 分享。
- [x] **桌面電寶相容模式開關**：`FunArcadeManager`／`FunArcadeSheets`／`HYJHomeWidgetProvider` 新增手動保底相容模式，解決特定廠牌桌面阻擋跨程序 URI 導致空白。
- [x] **加密備份可選封裝便利貼附圖＋孤兒圖檔清理**：`BackupRestoreManager` 支援可選壓縮打包便利貼附圖（3 MB 原圖上限、API 24 安全 Base64），還原後與開啟學習中心時自動清理未引用 `note_*.jpg`。
- [x] **模組化重構**：從 `StudyHubActivity` 抽出 `StickyNotesController`、`PhotoVaultController`、`DiscordMarkdownToolbar`、`StickyNoteCardExporter`（`StudyHubActivity` 減少 1,250+ 行）。
- [x] **全 App 與網站深度邏輯／安全檢修**：修正 `STATE_LOCK`↔`ReminderManager.class` 死鎖、分享圖卡 `ClipData`/URI 權限、相機暫存清理與執行緒快照、`ApkFileProvider.query` 預寫相機 URI、部分備份殘留鬧鐘、`applyLinePrefix` 首行偏移、深色模式預覽與 `#site-subtitle` CSS、錯題截圖彈窗捲動、提醒即時預覽與首頁倒數殘留符號，以及網站 `<noscript>` mXSS、`javascript:` 控制字元繞過、單行 HTML 實體雙重轉義與 DOM 樣式保留。
