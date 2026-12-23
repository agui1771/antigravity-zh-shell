# Changelog

All notable changes to `antigravity-zh-shell` will be documented in this file.

## [0.2.0] - 2026-12-23

### Security
- **移除无保护调试广播与外部截屏/树转储后门**：删除全局导出（`RECEIVER_EXPORTED`）且无权限校验的 `com.dsh.agzh.DEBUG`（`ZhService`）与 `com.dsh.agzh.CAPTURE`（`MainActivity`）广播，移除 `snapdump.txt` 与自动 `shellview.png` 落盘，消除同机任意零权限应用注入 Prompt、静默点击高危审批按钮和窃取敏感界面的风险。
- **守护进程隔离目录与权限收紧（`Vsd.java`）**：将运行目录迁移至 `/data/local/tmp/agzh-vsd`（`0700`），部署时 `chmod 400 vs-daemon.dex`（只读，兼容 Android 14+ 只读 DEX 加载）与 `chmod 600 token`，拷贝完成后立即删除 App 外部目录中的临时 staging 文件。
- **收紧明文流量策略**：新增 `res/xml/network_security_config.xml`，将全局 `usesCleartextTraffic="true"` 替换为仅允许 `127.0.0.1` 使用明文 HTTP。
- **对话防误译隔离（`PageAnalyzer.java`）**：用户消息气泡永不翻译，Agent 正文仅翻译明确的 UI 状态/时间/审批模板，避免误译代码、路径与自由文本。

### Fixed
- **修复「右上角 … 菜单点选或关闭时壳直接退出」**：
  - `ZhService.backOnVirtualDisplay()` 改为优先点击虚拟屏内导航按钮，兜底经 Shizuku `input -d <displayId> keyevent 4` 精确发往虚拟屏，不再对物理主屏调用 `GLOBAL_ACTION_BACK`。
  - `ZhService.findTargetWindow()` 优先选择目标包在虚拟屏上的聚焦/最高层窗口（弹出菜单打开时不再错抓底层主窗口）。
  - `PageAnalyzer.extractPopupRows()` 为弹出项保留首个真实子节点文本作为点击锚点 `clickAnchor`，解决多子节点空格拼接后点击失配的问题。
- **修复 `ZhService` 节点 Use-After-Recycle 致命缺陷**：`findLabel`、`findEditable`、`findScrollable` 仅在子节点非返回目标时回收，调用方按所有权完整回收节点与沿途父节点。
- **修复多行消息丢失、重复消息吞没与预取滚动位置问题**：新增 `PrefetchCache.java`，对 `\n`/`\r`/`\t`/`\` 做安全转义（兼容旧格式 v1 缓存），使用尾首重叠子序列对齐合并取代全会话 `Set<String>` 去重；对话页预取完成后停留在底部以维持流式回复和审批卡片可见。
- **修复新对话页草稿丢失与控件失效**：实时同步 `composerText`；通过 `PageAnalyzer.findCurrentProjectLabel()` 动态识别当前项目胶囊；补全 `+` / 权限 / 语音按钮点击映射。
- **修复 `enabled_accessibility_services` 拼接损坏风险**：新增 `A11ySettingsHelper.java` 按 `:` 精确增删组件并改用 `shellWait()` 串行写入。
- **修复 `Dict.java` 模板规则劫持与 ICU 嵌套复数丢弃**：按静态字面量长度 → 占位符数 → 数字占位符数排序规则；键自动 `trim()`；支持含命名变量（如 `{shown}`）的 ICU 复数规则；增加超长文本正则保护。
- **修复 `underBitmap` 内存泄漏与 `HttpURLConnection` 资源泄漏**；适配 Android 15–17 强制 Edge-to-Edge（`WindowInsets` 避让状态栏/导航栏/输入法）与 `adjustResize`。

### Added
- 新增解耦纯 Java 核心模块：`A11ySettingsHelper.java`、`PrefetchCache.java`、`PageAnalyzer.java`。
- 升级 `assets/dict.json`（`1,507` → `1,645` 条，+138 条）：修正误译（`Turn activity`、`Checked`、`Not checked`、`Unpin`、`e.g. Api-Token`），补齐全部 16 项官方 Android `<plurals>` 与高频 QuickJS `.qbc` 权限审批/终端/Remote Control/Plugin/Voice 文案。
- 新增 `tools/validate_dict.py`（词库语法、重复键、占位符、HTML 标签与误译回归校验）。
- 新增跨平台构建脚本 `tools/build.py`（Windows/Linux/macOS 通用，含 `apksigner verify`），并同步强化 `tools/build.sh`。
- 新增零依赖 JVM 单元测试套件 `tests/` 与运行器 `tools/run_tests.py`（63 项断言全部通过）。
- 新增全面审计与升级文档 `docs/AUDIT_AND_UPGRADE_v0.2.0.md`。

### Changed
- 将跨进程无障碍快照采集与发送操作移至后台单线程 `snapExec`，消除 450ms 主线程 IPC 卡顿。
- `SparkView` 缓存 `Path` 与 `SweepGradient`，消除每帧对象分配。
- `buildPopup()` 与 `buildSheet()` 按实际虚拟屏尺寸动态缩放，移除 `636f/1400f` 与 `dp(800)` 硬编码。
- 版本号升级至 `0.2.0`（`versionCode = 3`）。

## [0.1.1] - 2026-12-22
- 修复守护进程已在运行时未重新开启无障碍服务的问题。
- README 补充 Releases 链接。

## [0.1.0] - 2026-12-22
- 初始版本：基于 Shizuku + `vs-daemon.dex` 虚拟屏与无障碍桥接的独立中文壳。
