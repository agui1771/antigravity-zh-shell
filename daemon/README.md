# 虚拟屏守护（vs-daemon.dex）

`assets/vsd/vs-daemon.dex` 是壳自带的守护进程，通过 `app_process` 以 shell 身份运行：

```
app_process /system/bin dsh.VsDaemon 18243 /data/local/tmp/agzh-vsd.token
```

- 包名：`dsh`
- 端口：命令行第 1 个参数，默认 `18243`
- token：命令行第 2 个参数指向的文件（一行）
- 创建两块受信任虚拟屏：636×1400（竖屏，slot 0）和 1400×636（横屏，slot 1）
- HTTP 接口：`/list`、`/launch`、`/shot` 等，请求头带 `x-token`

`VsDaemon.decompiled.java` 是把 dex 反编译出来的参考版本（由 jadx 输出；其中 `encode` 方法因反编译工具的类型推断限制没有完整还原，不能直接编译）。实际构建使用仓库里已实测的 dex 文件。要做源码级修改时，可以以反编译参考为基础补齐，或用任何 dex 工具重新打包。

这不是原版 Antigravity 的代码，是本项目自己的守护程序。
