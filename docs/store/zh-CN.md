# 商店文案草稿 — 简体中文（`zh-CN`）

> 仅作草稿审阅，尚未发布。

## 标题（30 字内）
DX Wi-Fi 音乐沙盒

## 简短说明（80 字内）
免 Root 音乐沙盒，让各类音乐 App 支持 vivo TWS 5 Pro 5GHz Wi-Fi 无损音频与 SRC 实时监测。

## 完整说明
DX Wi-Fi 音乐沙盒是一款专为国行 OriginOS vivo／iQOO 手机与 vivo TWS 5 Pro 打造的免 Root 音乐虚拟容器。

主要功能：
- 通用音乐沙盒：可将手机已安装的音乐 App（YouTube Music、KKBOX、Spotify、Tidal、Qobuz 等）或本地 APK 导入沙盒播放，音频经原生通道直通 vivo 5GHz Wi-Fi 音频（最高 96kHz / 24-bit），无二次重编码损耗。
- 实时音频与 SRC 监测：顶部面板实时显示 Wi-Fi 音频状态、播放来源、来源码率、输出码率及是否绕过 48kHz SRC，支持可选 Shizuku 进行 HAL 精准检测。
- 外部播放提醒：自动识别是否误从沙盒外直接播放音乐，并提供切换至沙盒版的快捷入口。
- 独立沙盒 Google 登录（microG）：在沙盒内配置轻量开源 microG，支持需要 Google 账号的音乐 App 独立登录，不影响系统外层服务。
- 桌面快捷方式 (V)：为沙盒内音乐 App 创建右下角带“V”字标记的直达快捷方式。
- 同步更新：系统音乐 App 更新后，可一键同步升级沙盒内版本并保留登录状态与数据。

兼容性说明：
- 需搭配支持 Wi-Fi 音频（xPlay）的国行 OriginOS vivo／iQOO 手机与 vivo TWS 5 Pro。
- 无广告，底层虚拟化核心基于开源 BlackBox Bcore（Apache-2.0）。
