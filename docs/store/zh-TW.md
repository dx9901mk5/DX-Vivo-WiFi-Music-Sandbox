# 商店文案草稿 — 繁體中文（`zh-TW`）

> 僅供草稿審閱，尚未發布。

## 標題（30 字內）
DX Wi-Fi 音樂沙盒

## 簡短說明（80 字內）
免 Root 音樂沙盒，讓各音樂 App 支援 vivo TWS 5 Pro 5GHz Wi-Fi 無損音訊與 SRC 即時監測。

## 完整說明
DX Wi-Fi 音樂沙盒是一款專為陸版 OriginOS vivo／iQOO 手機與 vivo TWS 5 Pro 打造的免 Root 音樂虛擬容器。

主要功能：
- 萬用音樂沙盒：可將手機已安裝的音樂 App（YouTube Music、KKBOX、Spotify、Tidal、Qobuz 等）或本機 APK 匯入沙盒播放，音訊經原生管道直通 vivo 5GHz Wi-Fi 音訊（最高 96kHz / 24-bit），無二次轉檔損耗。
- 即時音訊與 SRC 監測：頂部面板即時顯示 Wi-Fi 音訊狀態、播放來源、來源碼率、輸出碼率及是否繞過 48kHz SRC，並支援選配 Shizuku 進行 HAL 精準檢測。
- 外部播放提醒：自動辨識是否誤從沙盒外直接播放音樂，並提供切換至沙盒版的快捷操作。
- 獨立沙盒 Google 登入（microG）：於沙盒內配置輕量開源 microG，支援需要 Google 帳號的音樂 App 獨立登入，不影響系統外層 Google 服務。
- 桌面捷徑 (V)：為沙盒內音樂 App 建立右下角帶「V」字標記的直達捷徑。
- 同步更新：系統音樂 App 更新後，可一鍵同步升級沙盒內版本並保留登入狀態與資料。

相容性說明：
- 需搭配支援 Wi-Fi 音訊（xPlay）的陸版 OriginOS vivo／iQOO 手機與 vivo TWS 5 Pro。
- 無廣告，底層虛擬化核心基於開源 BlackBox Bcore（Apache-2.0）。
