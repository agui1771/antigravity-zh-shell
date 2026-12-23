# antigravity-zh-shell 全面技术审计与 v0.2.0 升级说明

> **审计基线**：`main` 分支 `v0.1.1`（`980489794cea9ac50ed62e39832978f17487c8f6`）  
> **升级分支**：`upgrade/v0.2.0`（`0.2.0` / `versionCode = 3`）  
> **对照官方客户端**：`com.google.android.apps.antigravity` `2026.12.18.1048586977`（`1,560` 项自有资源 + `142` 条 QuickJS `.qbc` 交互文案）

## 1. 多智能体审计分工

1. **架构审计**：梳理 `MainActivity`、`ZhService`、`Vsd`、`VsDaemon`、`Snap`、`SparkView`、`Dict` 依赖链路、并发安全与生命周期泄漏。
2. **Android 兼容性专家**：检查 `AndroidManifest.xml`、无障碍配置、Shizuku 13.1.5、Android 14–17（Edge-to-Edge、只读 DEX、多窗口/弹出层、虚拟屏坐标与返回键）。
3. **汉化机制专家**：逐行审计 `Dict.java` 与 `assets/dict.json`，并与官方 `1,560` 条自有资源 + `142` 条 `.qbc` 文案做量化覆盖与误译排查。
4. **安全审计专家**：核验 `assets/vsd/vs-daemon.dex` 二进制字节码与 `daemon/VsDaemon.decompiled.java` 一致性，校验 `libs/shizuku-*-13.1.5.jar` 官方哈希，审计权限边界、广播暴露与临时文件安全。
5. **测试与构建 QA 专家**：梳理无 Gradle 构建链路、探测跨平台工具链并设计纯 JVM 自动化回归测试套件。

## 2. 问题清单与 v0.2.0 修复状态

### P0（严重 — 5 项，全部修复）

| 编号 | 位置 | 缺陷 | v0.2.0 处理 |
| --- | --- | --- | --- |
| P0-1 | `ZhService.java:52-91` | 无权限全局导出调试广播 `com.dsh.agzh.DEBUG`（可注入 Prompt、模拟点击、转储控件树 `snapdump.txt`），未反注册 | **已修复**：移除公开调试广播与外部转储逻辑 |
| P0-2 | `MainActivity.java:92-146,438,505` | 无权限导出 `com.dsh.agzh.CAPTURE`；每次 `render()`/`showSetup()` 主线程全屏截屏写 `shellview.png` | **已修复**：移除 `capReceiver` 与自动 `captureTask` |
| P0-3 | `Vsd.java:71-98,276-284`; `AndroidManifest.xml:14` | 明文 token 与 dex 落外部目录（`0644`）并拷贝至全局可写 `/data/local/tmp/` 未隔离权限；全局 `usesCleartextTraffic="true"` | **已修复**：隔离目录 `0700`、dex `0400`、token `0600`、用后删除外部 staging；`network_security_config.xml` 仅放行 `127.0.0.1` |
| P0-4 | `ZhService.java:379-482` | `findLabel`/`findEditable`/`findScrollable` 在子节点命中返回时仍 `recycle()`（Use-After-Recycle） | **已修复**：仅 `c != r` 时回收子节点，调用方按所有权完整回收节点与中间父节点 |
| P0-5 | `ZhService.java:235-249,484-486`; `MainActivity.java:184-198,1253-1282` | 「右上角 … 菜单点选/关闭退出壳」根因：`GLOBAL_ACTION_BACK` 打到物理主屏、`findTargetRoot()` 未选顶层聚焦窗口、`buildPopup` 空格拼串导致点击失配 | **已修复**：`backOnVirtualDisplay()` + `input -d <displayId> keyevent 4`；`findTargetWindow()` 优先虚拟屏/聚焦/最高层窗口；`clickAnchor` 使用首个真实子节点文本 |

### P1（重要 — 5 项，全部修复）

| 编号 | 位置 | 缺陷 | v0.2.0 处理 |
| --- | --- | --- | --- |
| P1-1 | `MainActivity.java:296-336,648-673` | 全会话 `Set<String>` 吞重复消息、`saveCache` 丢弃所有多行/代码块、对话页预取完强行滚回顶部 | **已修复**：抽离 `PrefetchCache.java`（转义保留多行 + 尾首重叠合并），对话页预取保留在底部 |
| P1-2 | `Dict.java:69-168`; `assets/dict.json` | 模板规则无序劫持、ICU 嵌套占位符 `{shown}` 被丢弃、缺 16 项 `<plurals>` 与高频 `.qbc` 审批文案、部分误译与尾空格键 | **已修复**：`Dict.java` 特异性排序 + ICU 嵌套变量支持 + `trim()`；`dict.json` 增至 `1,645` 条并通过自动化质检 |
| P1-3 | `MainActivity.java:936-1052,1182-1208` | `composerText` 未同步丢草稿；新对话项目胶囊硬编码 `"No project"`；`+`/盾牌/麦克风无监听 | **已修复**：实时 `TextWatcher` 同步草稿；`PageAnalyzer.findCurrentProjectLabel()` 动态识别；补全底部栏点击映射 |
| P1-4 | `MainActivity.java:1128` | 对话页无差别调用 `zh(raw)`，误译用户消息、代码与英文回复 | **已修复**：`kind == 2` 用户气泡永不翻译，`kind == 0` 经 `shouldTranslateConversationText()` 过滤 |
| P1-5 | `Vsd.java:211-259`; `AndroidManifest.xml`; `MainActivity.java` | `kickAccessibility` 字符串 `replace()` 风险与异步竞态；未适配 Edge-to-Edge / `adjustResize`；`underBitmap` 未回收 | **已修复**：`A11ySettingsHelper.java` + `shellWait()`；动态 `WindowInsets`；`replaceUnderBitmap()` |

### P2 / P3（架构、性能、构建、验证 — 6 项）

- **架构解耦（已实施）**：拆出 `A11ySettingsHelper.java`、`PrefetchCache.java`、`PageAnalyzer.java`。
- **性能优化（已实施）**：快照采集移至后台单线程 `snapExec`；`SparkView` 缓存 `Path` / `SweepGradient`；`Vsd.launchTarget()` 正确关闭连接。
- **动态缩放（已实施）**：`buildPopup()` / `buildSheet()` 使用 `Vsd.displayWidth()` / `Vsd.displayHeight()` 动态计算尺寸。
- **跨平台构建与测试（已实施）**：新增 `tools/build.py`、`tools/validate_dict.py`、`tools/run_tests.py`、`tests/AgZhUnitTests.java`（63/63 PASS）。
- **二进制与依赖完整性核验（已确认）**：
  - `assets/vsd/vs-daemon.dex`：`17,704` B，SHA-256 `0c191df594152dfb78aae6645cffeb1ea1c4a0272cc143bf88c672f5f2c8b0e4`，含 `5` 类 `20` 方法，与 `daemon/VsDaemon.decompiled.java` 核对一致，未发现隐藏网络请求或后门。
  - `libs/shizuku-*-13.1.5.jar`：4 个 jar 的 SHA-1/SHA-256 与 Maven Central 官方 `dev.rikka.shizuku:*-13.1.5` AAR 内 `classes.jar` **100% 字节级一致**。
  - **注**：`assets/vsd/vs-daemon.dex` 的 `encode()` 仍为预编译黑盒方法且 HTTP 端口无额外 UID 校验（依赖随机 token + 本次新增 `0700`/`0600` 隔离），后续建议补齐 `VsDaemon.java` 源码实现以实现全量源码构建（列为 P3 后续演进项）。

## 3. 验证范围与「待真机验证」声明

- **已在本机实测通过**：
  - `python tools/validate_dict.py`（`1,645` 条，0 错误）
  - `python tools/run_tests.py`（JVM 单元测试 `passed=63 failed=0`）
  - `python tools/build.py --auto-debug-keystore`（APK 编译、对齐、v2/v3 签名及 `apksigner verify`）
  - `androguard` 对产出 APK 的静态检查（包名、版本号、网络安全配置、资产完整性）
- **待真机验证（当前开发机未连接 Android 设备）**：
  - Android 16 / Android 17 实机上 Shizuku `input -d <displayId> keyevent 4` 权限与关闭弹出菜单效果；
  - `chmod 400 /data/local/tmp/agzh-vsd/vs-daemon.dex` 在各厂商 ROM 上的 SELinux / `app_process` 兼容性；
  - Edge-to-Edge 与软键盘 `adjustResize` 实际排版；
  - 真实 Antigravity 会话流式预取、审批卡片渲染与点击映射；
  - 新对话页动态项目胶囊与附件/权限/语音图标的实际 `contentDescription` 匹配效果。
