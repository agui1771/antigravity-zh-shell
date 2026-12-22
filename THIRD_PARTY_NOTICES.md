# 第三方组件与声明

本项目是一个**非官方**的第三方界面壳，和 Google、Antigravity、RikkaApps 均无关联。

## Shizuku API 13.1.5（MIT）

`libs/` 下 4 个 jar 来自 Maven Central 的官方 Shizuku SDK（`dev.rikka.shizuku:api`、`:aidl`、`:shared`、`:provider`，13.1.5），未修改。

- 项目：https://github.com/RikkaApps/Shizuku-API
- 许可：MIT，全文见 `LICENSES/Shizuku-API-MIT.txt`
- Copyright (c) 2021 RikkaW

## Noto Sans SC（SIL Open Font License 1.1）

`assets/fonts/NotoSansSC-Regular.otf` 是从设备系统字体 NotoSansCJK 中抽出的简体中文子集，按 SIL OFL 1.1 分发。许可全文见 `LICENSES/NotoSansSC-OFL.txt`。

## Antigravity 原版资源

`res/drawable/` 中的部分图标、`assets/dict.json` 的翻译词条，以及界面文案/布局参考，来自 Google 的 Antigravity Android App 的解包内容，仅用于本地界面复刻与互操作。

- Antigravity 及其名称、图标、界面、文案的相关权利属于 Google。
- 本项目**不包含** Antigravity 的 APK 或可执行代码；使用时需要用户自行安装正版 App 并登录。
- 如果权利方认为这些资源不适合再分发，请提出，我会删除对应文件。

## 虚拟屏守护

`assets/vsd/vs-daemon.dex` 是本项目自己的虚拟屏守护（Java 包 `dsh`，通过 `app_process` 以 shell 身份运行），不来自上述第三方。
