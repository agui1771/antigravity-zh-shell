# Antigravity 中文壳（非官方）

给 Google 的 **Antigravity** Android App 套一层独立的中文界面。

- 正版 App 负责登录、数据、模型调用，跑在后台虚拟屏上，不占主屏；
- 壳只负责读正版界面（无障碍控件树）→ 用中文重画 → 把点击/输入映射回正版；
- 支持首页、新对话、对话、模型选择、思考强度、设置、弹出菜单等主要页面。

> **非官方项目，与 Google 无关联。** 需要自备正版 Antigravity App 并登录。详见 [免责声明](#免责声明)。
>
> APK 在 [Releases](https://github.com/agui1771/antigravity-zh-shell/releases) 里；也可以自己从源码构建。

![对话页](docs/screenshots/conversation.png)

| 新对话 | 右上角菜单 |
| --- | --- |
| ![新对话](docs/screenshots/new-run.png) | ![菜单](docs/screenshots/menu.png) |

（截图来自开发中的版本，界面还在持续对齐原版。）

## 工作原理

1. 壳用 **Shizuku**（uid 2000，不是 root）以 shell 身份启动一个虚拟屏守护进程 `dsh.VsDaemon`（`assets/vsd/vs-daemon.dex`，端口 `127.0.0.1:18243`）。
2. 守护创建两块受信任虚拟屏（竖屏 636×1400），壳通过本地 HTTP 读取画面、启动正版 App。
3. 正版被 `ActivityOptions.setLaunchDisplayId` 放到虚拟屏上，于是它可以一直在后台活着。
4. 壳的 `ZhService`（无障碍服务）读取正版窗口的节点树，`MainActivity` 按节点重画中文界面；按钮的点击又通过 `ZhService` 点回正版对应节点。

```
┌──────────── 壳（前台）────────────┐      ┌──── 正版（虚拟屏）────┐
│ MainActivity  ← 读节点 / 重画中文 │◄────►│ Antigravity            │
│ ZhService（无障碍）               │ 点击  │ 登录 / 会话 / 模型     │
└───────────────┬───────────────────┘      └───────────▲───────────┘
                │ HTTP 127.0.0.1:18243                │ 启动
        ┌───────▼──────────┐                          │
        │ Shizuku → shell  │──── 虚拟屏守护 vsd ──────┘
        └──────────────────┘
```

## 需要什么

- Android 手机（`minSdk 26`；**只在 OnePlus PLF110 / Android 16 上实测过**，其他机型未验证）
- 已安装并登录的正版 **Antigravity** App（`com.google.android.apps.antigravity`）
- 已安装并激活的 **Shizuku**（https://shizuku.rikka.app/）
  - 没有 root 时，每次手机重启后都要在 Shizuku App 里用「无线调试」或电脑 ADB 重新激活一次。
  - 壳本身不要求 root。
- 壳 APK（自己构建，或下载 Releases 里的包；签名不同不能覆盖安装）

## 安装与启动

1. 安装 Shizuku 并激活它。
2. 安装壳（包名 `com.dsh.agzh`）。
3. 打开壳，点 **「一键启动」**，在 Shizuku 的授权弹窗里点允许。
4. 壳会自动完成：申请授权 → 起虚拟屏守护 → 打开自己的无障碍服务 → 把正版拉到后台虚拟屏。
5. 手机重启后：先打开 Shizuku 激活，再打开壳点「一键启动」。
6. 如果 Shizuku 里还没有装/没激活，壳的启动页会提示；页面上的「打开 Shizuku」可以直接跳到 Shizuku App。

## 权限与隐私

- **无障碍（ZhService）**：无障碍事件只订阅正版包名（`com.google.android.apps.antigravity`）；读取控件树的文本/位置并代点、代输入、滚动。为了找正版窗口，也会经过系统窗口列表（只读、本地处理）。
- **Shizuku**：启动虚拟屏守护、把壳自己的无障碍服务写入系统设置。没有 root 时身份是 shell（uid 2000）。
- **INTERNET**：仅用于访问本机 `127.0.0.1:18243` 的虚拟屏守护；**没有任何外部网络请求**。
- 没有账号、没有遥测、没有上传。本地预存缓存只写在 App 私有目录。
- 壳每天首次启动的流程需要人工点一次授权，这是 Shizuku 的设计，不是壳绕不过去。

## 已知问题与 v0.2.0 修复进展

- **已修复（v0.2.0，待真机复验）**：定位并修复「右上角「…」菜单点选或关闭时壳退出」的根因（物理主屏误触发 `GLOBAL_ACTION_BACK`、未按聚焦/层级选顶层窗口、弹出菜单空格拼串导致点击失配）。
- **已修复（v0.2.0）**：移除公开调试广播后门与自动全屏截图落盘；隔离 `/data/local/tmp/agzh-vsd` 权限并改用仅放行 `127.0.0.1` 的 `network_security_config.xml`；修复节点 Use-After-Recycle、多行缓存丢失、重复消息吞没、模板规则劫持与用户消息/代码误译。
- 模型思考强度子菜单、部分设置页/空状态页只做了基础对齐，样式仍在调整。
- 原版更新后，控件树或文案可能变化，个别页面会暂时失效。
- 除 OnePlus Android 16 外的机型及 Android 17 实机行为尚待验证。

## 从源码构建与测试

不需要 Gradle，支持 Windows / Linux / macOS：

```bash
# 1. 校验词库并运行纯 JVM 单元测试
python3 tools/run_tests.py

# 2. 跨平台构建与签名验证（Windows 用 python）
python3 tools/build.py --auto-debug-keystore
# 产物：build/antigravity-zh.apk
```

Linux/macOS 也仍可继续使用 `tools/build.sh`：

```bash
export ANDROID_SDK_ROOT=/path/to/android-sdk
# 可选：export BUILD_TOOLS_VERSION=34.0.0
bash tools/build.sh
```

签名：
- 默认用 `~/.android/debug.keystore`（`androiddebugkey`，密码 `android`；`build.py --auto-debug-keystore` 可在缺失时自动生成）。
- 也可以给 `SIGN_KEY` / `SIGN_CERT`（PEM 文件）让脚本用 `apksigner` 签：

```bash
SIGN_KEY=/path/to/key.pk8 SIGN_CERT=/path/to/cert.pem bash tools/build.sh
```

## 仓库结构

```
AndroidManifest.xml
src/com/dsh/agzh/       壳代码（MainActivity、ZhService、Vsd、Snap、Dict、SparkView、
                        PageAnalyzer、PrefetchCache、A11ySettingsHelper）
res/                    界面资源与网络安全配置（network_security_config.xml）
assets/
  dict.json             英文→中文词条（1,645 条，含 printf 模板与 ICU 复数）
  fonts/                Noto Sans SC（OFL）
  vsd/vs-daemon.dex     虚拟屏守护（app_process 运行）
libs/                   Shizuku API 13.1.5（MIT，官方 jar，已核验 SHA-256）
tests/                  纯 JVM 单元测试与最小 Android stub
tools/                  build.py / build.sh / validate_dict.py / run_tests.py
docs/                   截图与审计升级说明（AUDIT_AND_UPGRADE_v0.2.0.md）
CHANGELOG.md            版本变更记录
```

## 免责声明

- 本项目是第三方非官方项目，**与 Google、Antigravity 或 RikkaApps 没有任何关联或授权关系**。
- Antigravity 的名称、图标、界面、文案等权利属于 Google。壳中少量图标和词条来自原版 App 的解包内容，仅用于本机界面复刻和互操作；**不包含**正版的 APK 或可执行代码。使用需要自备正版并登录。如权利方认为不合适，会按要求删除相应内容。
- 项目按 MIT 许可提供（见 `LICENSE`），不提供任何担保。Shizuku 和字体分别遵循各自许可，见 `THIRD_PARTY_NOTICES.md`。

## 致谢

- [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API)
- [Shizuku](https://shizuku.rikka.app/)
- Noto Sans SC（SIL OFL 1.1）
