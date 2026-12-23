# 虚拟屏守护（vs-daemon.dex）

`assets/vsd/vs-daemon.dex` 是壳自带的守护进程，通过 `app_process` 以 shell 身份运行（v0.2.0 起部署在隔离目录 `/data/local/tmp/agzh-vsd`，权限 `0700`，dex 只读 `0400`，token `0600`）：

```sh
app_process /system/bin dsh.VsDaemon 18243 /data/local/tmp/agzh-vsd/token
```

- 包名：`dsh`
- 端口：命令行第 1 个参数，默认 `18243`（仅绑定 `127.0.0.1`）
- token：命令行第 2 个参数指向的文件（一行，由 `Vsd.java` 随机生成 128-bit 十六进制并立即清理外部目录副本）
- 创建两块受信任虚拟屏：636×1400（竖屏，slot 0）和 1400×636（横屏，slot 1）
- HTTP 接口：`/list`、`/launch`、`/res`、`/resize`、`/<i>/info`、`/<i>/frame`、`/<i>/crop`，请求头带 `x-token`

## v0.2.0 二进制审计记录

- 文件大小：`17,704` bytes
- SHA-256：`0c191df594152dfb78aae6645cffeb1ea1c4a0272cc143bf88c672f5f2c8b0e4`
- 静态解析（`androguard`）：共 5 个类、20 个方法，与 `VsDaemon.decompiled.java` 核对一致，未发现外部网络连接或隐藏后门；硬编码字符串仅含 `127.0.0.1`、虚拟屏 HTTP 路由与 `x-token` 校验。
- `VsDaemon.decompiled.java` 是由 jadx 反编译得到的参考版本（其中 `encode` 方法因工具类型推断限制未完整还原，不能直接编译）。当前构建继续使用上述已验证的 dex 文件；后续若重构守护进程，建议补齐 `encode()` 源码实现全量可复现编译。

这不是原版 Antigravity 的代码，是本项目自己的守护程序。
