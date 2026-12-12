# DX Wi-Fi 音樂沙盒 | DX Wi-Fi Music Sandbox

> **免 Root 解鎖 vivo TWS 5 Pro（xPlay 5GHz Wi-Fi 無損音訊）全音樂 App 白名單萬用容器**  
> **No-Root Universal Music Sandbox for vivo TWS 5 Pro 5GHz Wi-Fi Lossless Audio (xPlay)**

[![Release](https://img.shields.io/github/v/release/dx9901mk5/DX-Vivo-WiFi-Music-Sandbox?style=for-the-badge&color=38BDF8)](https://github.com/dx9901mk5/DX-Vivo-WiFi-Music-Sandbox/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Android%208.0--16%20(ARM64)-34D399?style=for-the-badge&logo=android&logoColor=white)](#)
[![License](https://img.shields.io/badge/License-Apache%202.0-FBBF24?style=for-the-badge)](LICENSE)

- **中英雙語介面 / Bilingual UI**：繁體中文 & English（支援跟隨系統或於設定內即時切換）
- **下載最新正式版 APK / Download Latest Release APK**：👉 **[Releases 頁面下載 (`DX-VWSBox-v*.apk`)](https://github.com/dx9901mk5/DX-Vivo-WiFi-Music-Sandbox/releases/latest)**

---

## 🇹🇼 繁體中文說明

### ✨ 功能亮點
1. **免 Root 萬用音樂白名單沙盒**：
   - 宿主採用 vivo 系統內建黃金音訊白名單包名（`com.xs.fm.lite`，具備「忽略 MV 播放狀態、只要播放即走 Wi-Fi 音訊」特性）。
   - 直接從手機已安裝的系統 App 清單一鍵將 **YouTube Music、KKBOX、Spotify、Tidal、Qobuz** 等音樂 App 複製拉入沙盒播放，音訊原汁原味經系統 `AudioTrack / AAudio` 直通 5GHz Wi-Fi Direct（96kHz / 24-bit），無二次錄音重編碼損耗。
2. **頂部即時監測面板（Wi-Fi ‧ 碼率 ‧ SRC）**：
   - 即時檢查 **Wi-Fi 音訊通道是否運行成功**（5GHz Wi-Fi Direct / `wlan_audio_status`）。
   - 底層內建原生 `AudioTrack` 與 `AAudio` 攔截器，即時顯示**來源音樂碼率**（kHz / bit / kbps）、**輸出音樂碼率**與**是否繞過強制 48kHz SRC**（亦支援選配授權 Shizuku 讀取硬體 HAL 層 `AudioFlinger` 精準數據）。
3. **專屬 `(V)` 角標桌面捷徑**：
   - 為沙盒內的音樂 App 建立直達桌面捷徑，**原圖示右下角自動加上精緻 `V` 字標記**，捷徑名稱自動命名為 `App名稱(V)`（例如 `YT Music(V)`、`KKBOX(V)`，建立前可自由修改）。
4. **固定正式簽章 ＋ GitHub 自動更新**：
   - 採用永久固定簽章（SHA-256：`04:04:39:97:34:00:D5:C4:...`），內建啟動自動檢查更新、一鍵下載進度條與無縫覆蓋安裝。

### 📖 簡要用法與注意事項
1. **拉入與播放**：安裝本 App 後，點擊底部 **「＋ 從系統清單拉入音樂 App」**，點選已安裝在手機上的音樂 App 即可複製進沙盒並啟動播放。
2. **沙盒獨立登入（Google / 串流帳號）**：
   - 沙盒擁有獨立隔離的儲存空間，**不會與外層手機共用登入狀態**。
   - 若音樂 App 需要 Google 登入，請先在右上角 **「設定」** 開啟 **「沙盒 Google 基礎服務 (GMS)」**（或搭配 GmsCore），並在沙盒內的音樂 App 另行登入帳號（僅首次需要）。
3. **如何更新沙盒內的音樂 App**：
   - 當手機外層的音樂 App 從 Google Play 或應用商店更新版本後，打開本沙盒會自動提示 **「可同步更新」**（也可點擊該 App 右側 **「更多 ⋮ → 從系統同步更新此音樂 App」**），即可將新版複製覆蓋進沙盒並完整保留原有帳號與離線歌曲資料。
4. **建立 `(V)` 桌面捷徑**：
   - 點擊該 App 卡片上的 **「捷徑 (V)」** 即可釘選至桌面；vivo OriginOS 手機首次建立時，請允許本沙盒的 **「桌面捷徑」** 權限。
5. **vivo Wi-Fi 無損觸發條件提醒**：
   - 僅支援具備 Wi-Fi 音訊（xPlay）驅動之**中國大陸版（OriginOS）vivo / iQOO 機型**搭配 vivo TWS 5 Pro（國際版 ROM 與其他品牌手機受限於系統底層未開放發射端驅動，僅能走藍牙 LDAC/LHDC）。
   - 播放時請雙耳配戴並開啟耳機設定中的 Wi-Fi 音訊；家用 5GHz Wi-Fi 若設於 `149~165` 頻道（或改連 `2.4GHz`）可達最佳同頻無干擾表現。若剛從非白名單藍牙播放切換過來，暫停約 3 秒或切換下一首即會切入 Wi-Fi 通道。

### 👤 關於我（About Developer）
- **開發者**：**DX Ecosystem (`dx9901mk5`)**
- **GitHub 主頁**：https://github.com/dx9901mk5
- **聯絡信箱**：`dx9901mk5@gmail.com`
- **簡介**：專注於打造高實用度、極致流暢且尊重使用者隱私的 Android 進階系統工具與音訊／車載／輸入法生態（代表作品包含 `DxVoice-IME` 離線 AI 語音輸入法、`DX-Car Launcher` 車載啟動器、`DX-Calendar` 智慧日曆、`DX扇形多工資訊頁` 等）。本專案完全無廣告、不收集任何個人隱私資料，虛擬化底層核心基於開源 BlackBox `Bcore`（Apache-2.0）深度調校以相容 Android 14–16。

---

## 🇺🇸 English Documentation

### ✨ Key Features
1. **No-Root Universal Wi-Fi Audio Sandbox**:
   - Built with vivo's golden Wi-Fi Audio whitelist package ID (`com.xs.fm.lite`, which bypasses MV playback-state checks so audio always routes over Wi-Fi).
   - Copy any installed music app (**YouTube Music, KKBOX, Spotify, Tidal, Qobuz**, etc.) directly from your phone's app list into the sandbox. Native PCM streams pass straight through `AudioTrack / AAudio` to vivo 5GHz Wi-Fi Direct (up to 96kHz / 24-bit) with zero re-encoding loss.
2. **Top Live Monitor (Wi-Fi · Bitrate · SRC Bypass)**:
   - Real-time check for **5GHz Wi-Fi Audio active state** (`wlan_audio_status` & P2P link).
   - Built-in native `AudioTrack` & `AAudio` stream hooks display live **Source Bitrate** (kHz / bit / kbps), **Output Bitrate**, and **SRC Bypass status** (with optional Shizuku integration for hardware HAL `AudioFlinger` verification).
3. **Custom `(V)` Badged Home Shortcuts**:
   - Pin direct launcher shortcuts for any sandboxed music app: automatically overlays a crisp **`V`** badge onto the bottom-right corner of the original icon and renames the shortcut to `AppName(V)` (e.g., `YT Music(V)`, `KKBOX(V)`).
4. **Fixed Release Signature & GitHub Auto-Updater**:
   - Signed with a permanent release certificate (`SHA-256: 04:04:39:97:34:00:D5:C4:...`) featuring built-in GitHub Release version checking, in-app progress-bar download, and seamless upgrade installation.

### 📖 Quick Usage & Notes
1. **Import & Play**: Tap **"+ Import Music App from System"** at the bottom to copy any installed music app into the sandbox, then tap **Launch**.
2. **Separate Google / Account Sign-In**:
   - The sandbox uses isolated virtual storage and does **not** share your host phone's login state.
   - For apps requiring Google login, open **Settings** in the top-right corner, enable **"Sandbox Google Services (GMS)"**, and sign into your account separately inside the sandboxed music app.
3. **Updating Sandboxed Music Apps**:
   - Whenever you update a music app on Google Play / system, open the sandbox and tap **"More ⋮ → Sync Update from System App"** (or the highlighted **Update Available** badge) to upgrade the sandboxed copy while keeping all account data and offline cache.
4. **Desktop Shortcuts `(V)`**:
   - Tap **"Shortcut (V)"** on an imported app card to pin `AppName(V)` to your launcher (grant "Desktop Shortcut" permission in vivo Settings on first use).
5. **vivo Wi-Fi Audio Requirements**:
   - Requires a supported **China-ROM (OriginOS) vivo / iQOO phone** paired with vivo TWS 5 Pro (Global ROMs and non-vivo phones lack the system-level xPlay Wi-Fi transmitter stack).
   - Wear both earbuds with Wi-Fi Audio enabled. Home 5GHz Wi-Fi performs best on Channels `149–165` (or `2.4GHz`). If switching from standard Bluetooth playback, pause for ~3 seconds or skip to the next track to complete Wi-Fi handover.

### 👤 About Developer
- **Developer**: **DX Ecosystem (`dx9901mk5`)**
- **GitHub**: https://github.com/dx9901mk5
- **Contact**: `dx9901mk5@gmail.com`
- **About**: Independently building high-craftsmanship, privacy-first Android utilities, audio enhancers, automotive launchers, and offline AI input tools (including `DxVoice-IME`, `DX-Car Launcher`, `DX-Calendar`, and `FanRecentSwitcher`). Ad-free, zero telemetry, powered by an Android 14–16 hardened BlackBox `Bcore` virtualization engine under Apache License 2.0.
