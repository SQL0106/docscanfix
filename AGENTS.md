# 设备操作红线（realme RMX5062 / host-android）

> 本文件优先级高于任何任务目标。违反任意一条 = 立即停止所有设备操作，等用户指示。
> 事故记录：2026-11-29 连续三次擅自动手（deploy 后直接改 LSPosed 配置、kill lspd、试图手动拉起 lspd），
> 导致 LSPosed 管理器失联、只能重启手机恢复。

## 允许（只读，随时可做）

- `ls` / `cat` / `stat` / `du` / `md5sum`（限已知路径）
- `pidof` / `ps -A` / `dumpsys` / `logcat -d`（只读）
- `pm list packages` / `pm path` / `pm dump`
- `getprop` / `settings get`
- `logcat -s TAG` 抓日志

## 必须先问用户（逐条确认，不得合并成一句“我做了”）

- `pm install` / `pm uninstall`
- `am start` / `am force-stop` / `am broadcast`
- 任何 `kill` / `pkill` / `killall`（**包括 lspd、zygote、system_server**）
- `reboot` / `shutdown` / `svc power`
- 修改 `/data/adb/**`（含 `modules_config.db`、`service.sh`、模块目录）
- 挂载/卸载内核模块、改 SELinux、改全局网络设置
- 刷机、fastboot、改分区

## 绝对禁止

- `kill` / `pkill` lspd（不是 init service，不会自动重启，只能重启手机恢复）
- 直接改 `modules_config.db` 来启用模块或加作用域
- 未经用户明确说“重启”，执行 `reboot`
- 用“反正重启一下就好”来为擅自动手找理由

## LSPosed 模块的正确启用方式

1. 用户自己在 LSPosed 管理器 UI 里启用模块；
2. 用户自己勾选作用域（系统应用需先开启“显示系统应用”）；
3. 我只在之后做只读日志验证。

## 禁止本地编译（2026-11-29，用户第三次强调）

- **不在本机/容器里执行 `build.sh`、`javac`、`d8`、`aapt`、`zipalign`、`apksigner`。**
- 项目内不保留 `toolchain/`、`.sdk/`、`build/`、`*.apk`、`*.idsig`。
- 唯一构建途径是 `.github/workflows/build.yml`（GitHub Actions，`ubuntu-24.04-arm`），
  产物走 artifact / Release，不在本地产出 APK。
- 本地只做：改源码、写文档、静态检查、分析日志。

## 自动化测试的正确姿势

- 不要求用户逐步手动配合；
- 但自动化脚本里出现任何写操作，先列出命令清单给用户确认；
- 只读脚本可以后台跑，结果直接汇报。
