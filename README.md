# Lunath Box Android

<p align="center">
  <a href="https://github.com/Lunath-lnt/Lunath_Box_Android"><img src="https://github.com/Lunath-lnt/Lunath_Box_Android/star/badge.svg" alt="GitCode Stars"></a>
  <img src="https://img.shields.io/badge/version-1.0.0-2dd4bf?style=flat-square" alt="Version">
  <img src="https://img.shields.io/badge/platform-Android%207.0%2B-3ddc84?style=flat-square&logo=android" alt="Platform">
  <img src="https://img.shields.io/badge/minSdk-24-3ddc84?style=flat-square" alt="minSdk">
  <img src="https://img.shields.io/badge/license-GPL--3.0-green?style=flat-square" alt="License">
</p>

Lunath Box 官方 Android 客户端（应用包名 `com.lunath.mobile`），是一款集实时硬件监测、悬浮帧率胶囊、安全存储清理、局域网高速互传与 Shizuku 高级系统优化于一体的原生 Android 应用，界面采用液态玻璃视觉与五栏底部导航。

- 当前版本：**v1.0.0**（`versionCode 1`，2026-12-25）
- 支持系统：**Android 7.0（API 24）及以上**
- 开源协议：**GPL-3.0**

## 下载与相关链接

- GitCode 发行版下载：https://github.com/Lunath-lnt/Lunath_Box_Android/releases/tag/v1.0.0
- 官方网站：https://box.lunath.cn/
- 官网更新日志（可切换 Windows 端 / 安卓端视图）：https://box.lunath.cn/changelog.html
- 手机版在线交互演示（无需安装即可体验界面）：https://box.lunath.cn/demo/mobile.html
- Windows 桌面端仓库：https://github.com/Lunath-lnt/Lunath_Box

## 安装包校验

安装包文件名：`Lunath_Box_Android_1.0.0.apk`

- 文件大小：`2,484,694` 字节（约 `2.37` MB）
- SHA-256：`454df2ed98e00e74ee77491aa98e8eed46309ea25c672a8169778d777d2fbf48`

PowerShell 校验命令：

```powershell
Get-FileHash .\Lunath_Box_Android_1.0.0.apk -Algorithm SHA256
```

### 签名说明（重要）

- 当前 `v1.0.0` 发行包按工程默认配置使用 **Android 调试证书（Android Debug）** 进行 **v2 方案签名**，可正常安装到 Android 设备。
- 若后续发布改用其他正式签名证书签名的版本，Android 会因签名证书不一致拒绝直接覆盖安装，需先卸载旧版本后再安装新版（卸载会清除应用本地设置与未导出的数据，请提前备份）。
- 希望自行使用正式证书长期签名发布的用户，可在本地配置自己的 keystore 后重新构建（见下文）。

## 功能概览

| 模块 | 说明 |
| --- | --- |
| 首页与硬件监测 | CPU / 内存 / 存储 / 电池电量与温度实时监测，游戏模式与后台刷新开关，CPU 各核心占用、电池电压与健康度、设备详细规格、公告中心 |
| 悬浮帧率胶囊 | 前台服务悬浮窗实时帧率，支持珊瑚轻透 / 深色磨砂 / 极简数字三种样式、不透明度与尺寸调节；应用内帧率曲线与帧耗时统计（全局帧率需 Shizuku） |
| 安全存储清理 | 缓存、过期临时文件、安装包残留、SAF 目录与 MediaStore 候选扫描；多重路径保护，删除先进入应用隔离回收站，支持撤销还原与释放对账 |
| 局域网高速传输 | 与 Windows 端互传文件，支持配对码 / 二维码配对、广播搜索设备、分块加密传输、断点续传、同名冲突处理、完整性校验、RTT 与测速诊断、传输历史 |
| 高级系统优化 | Shizuku 授权管理、待机桶限制、电池白名单策略、后台进程限制策略、系统电池优化设置（标注风险等级，支持一键恢复） |
| 设置与云更新 | 深色模式与强调色、性能自适应档位、横竖屏专属布局、语言与地区设置；云更新支持检查更新、下载进度、SHA-256 校验与权限引导 |

完整版本记录请查看 [CHANGELOG.md](./CHANGELOG.md)。

## 源码构建

### 构建环境

- **JDK 17**（设置环境变量 `JAVA_HOME` 指向 JDK 17 根目录）
- **Android SDK**：Platform `android-34`、Build-Tools `34.0.0`（设置环境变量 `ANDROID_HOME` 指向 SDK 根目录，或在项目根目录新建 `local.properties` 并写入 `sdk.dir=<你的SDK路径>`，该文件已被 `.gitignore` 忽略）
- **Gradle 8.9**：仓库已包含官方 Gradle Wrapper（`gradlew`、`gradlew.bat`、`gradle/wrapper/`），首次执行会自动通过腾讯云镜像下载 Gradle 8.9

### 构建命令

在项目根目录执行（建议限制并发 worker 数以降低内存占用）：

Windows：

```powershell
.\gradlew.bat --max-workers=2 assembleRelease
```

Linux / macOS：

```bash
chmod +x gradlew
./gradlew --max-workers=2 assembleRelease
```

构建产物路径：`app/build/outputs/apk/release/app-release.apk`

> 默认 `app/build.gradle` 的 release 构建使用 `signingConfigs.debug`。如需使用自己的正式证书签名，请在本地 `app/build.gradle` 中配置 `signingConfigs` 或改用命令行环境变量注入签名信息；请勿将 keystore 文件、`local.properties` 或密码提交到仓库。

## Shizuku 与权限说明

- **无需 Root 或 Shizuku 的基础功能**：硬件参数与占用查看、电池状态、应用内帧率查看、存储清理扫描与隔离回收站、局域网互传等均可直接运行。
- **需要 Shizuku 授权的功能**：待机桶限制、后台进程限制策略等系统级修改项，以及全局 / 其他应用的帧率读取。未连接或未授权 Shizuku 时，相关功能会提示授权，应用不会显示估算的假数据，其余基础功能照常可用。Shizuku 官方网站：https://shizuku.rikka.app/
- 主要权限用途：悬浮窗权限用于帧率胶囊显示；前台服务与通知权限用于保持帧率监测和传输服务运行；媒体 / 存储访问（含 SAF 目录授权）用于安全扫描和接收文件保存；`REQUEST_INSTALL_PACKAGES` 仅用于云更新下载并校验完成后引导系统安装器安装。

## 开源协议与第三方组件

本项目主体遵循 **GPL-3.0** 开源协议，完整协议文本见根目录 [LICENSE](./LICENSE)。

第三方开源组件与许可：

- `liquid_glass_widgets`（MIT License，液态玻璃底栏质感灵感）
- `Lucide Icons`（ISC License）
- `ZXing Core`（Apache License 2.0，二维码相关能力）
- `Shizuku API`（Apache License 2.0）
- `AndroidX` 组件与 `Gson`（Apache License 2.0）

上述第三方组件的著作权与各协议权利归其各自原作者所有。
