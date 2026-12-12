# FTP Server for Android

把手机变成一台局域网 FTP 服务器。点一下开关就能启动，电脑资源管理器、FileZilla、手机上的文件管理器都能直接连上来传文件。

不需要 root，不需要服务器，不依赖任何第三方 FTP 库。整套协议引擎是纯 JVM 的 Kotlin 实现，APK 约 10 MB。

<p>
  <img src="docs/screenshots/main.png" width="270" alt="主界面">
  <img src="docs/screenshots/settings.png" width="270" alt="设置页">
  <img src="docs/screenshots/keepawake.png" width="270" alt="熄屏保活模式">
</p>

## 功能

- **一键启停**：主界面一个大按钮，通知栏和下拉快捷设置磁贴也能直接开关
- **熄屏保活**：屏幕变黑但不锁屏，Wi-Fi 不断、服务照常跑，投屏看片时不卡顿（见下方「已知限制」）
- **账号认证**：默认用户名 `ftp`，首次启动自动生成 6 位随机密码，可在界面里改；也支持匿名登录
- **只读模式**：打开后所有写操作（上传、删除、改名、建目录）一律拒绝，适合只往外拷文件的场景
- **自定义根目录**：默认整个 `/sdcard`，也可以限定到某个子目录
- **自定义端口**：默认 `2121`，可改成 1024–65535 内任意值
- **实时状态**：显示所有网卡 IP、端口、当前连接数、传输速率
- **实时日志**：每条命令和连接事件都能在界面上看到，排查连不上的问题很方便
- **中文文件名**：全链路 UTF-8，`LIST` 输出带 UTF-8 提示，同时兼容 GBK 编码的旧客户端
- **断点续传**：`REST` 支持，大文件传输中断后可以接着传
- **开机自启**：可选，开机后自动拉起服务
- **深色模式**：跟随系统

## 快速使用

1. 安装 APK，打开应用
2. 首次会提示授予「所有文件访问」权限，点进去手动打开（Android 11+ 必须，无法用弹窗授权）
3. 点「启动服务」
4. 界面上会显示形如 `192.168.1.100:2121` 的地址
5. 电脑资源管理器地址栏输入 `ftp://192.168.1.100:2121`，或用 FileZilla 填地址、端口、用户名、密码
6. 密码在「连接信息」卡片里，点眼睛图标显示、点复制图标直接复制

> 手机和电脑必须连同一个 Wi-Fi / 热点。

## 技术架构

```
core/                          纯 JVM 模块，零运行时依赖，可脱离 Android 单测
  FtpServer.kt                 监听、连接配额、统计
  FtpSession.kt                命令状态机、数据通道、上下行
  Vfs.kt                       虚拟路径沙箱（clamp + canonicalPath 防逃逸）
  ListFormatter.kt             LIST(Unix) / MLSD 两种列表格式
  FtpLineReader.kt              命令读取，UTF-8 / GBK 自适应
  FtpConfig.kt                  配置
  DevServer.kt                  在电脑上单独跑起服务，用于协议联调

app/                           Android 层
  service/FtpService.kt         前台服务（dataSync）、通知、WiFi/WakeLock
  service/FtpTileService.kt     下拉快捷设置磁贴
  service/BootReceiver.kt       开机自启
  data/AppPrefs.kt              SharedPreferences + StateFlow
  data/ServerStatus.kt          运行状态与日志
  ui/MainScreen.kt              Compose 单页界面
```

依赖注入、路由、数据库都没有——这个应用只有一屏状态，引入框架反而绕远路。

## 协议支持

| 分类 | 命令 |
|---|---|
| 会话 | `USER` `PASS` `SYST` `FEAT` `OPTS UTF8` `NOOP` `QUIT` |
| 目录 | `PWD` `CWD` `CDUP` `LIST` `NLST` `MLSD` `MLST` `MKD` `RMD` |
| 文件 | `RETR` `STOR` `APPE` `DELE` `RNFR` `RNTO` `SIZE` `MDTM` `REST` |
| 传输参数 | `TYPE I` `TYPE A` `MODE S` `STRU F` |
| 数据通道 | `PASV` `EPSV` `PORT` `EPRT`（主动/被动双模式） |

不支持 FTPS（TLS）。局域网内明文传输，不要用来在公网上暴露文件。

限制：最多 16 个并发连接，空闲 5 分钟自动断开。

## 构建

环境要求：JDK 17、Android SDK（platform 35）。

```bash
./gradlew :app:assembleDebug     # 调试包，包名带 .debug 后缀，可与正式包共存
./gradlew :app:assembleRelease   # 正式包，需自备签名密钥
```

版本：AGP 8.8.0 / Gradle 8.10.2 / Kotlin 2.1.0 / compileSdk 35 / targetSdk 34 / minSdk 26。

**关于签名**：`keystore/` 目录没有纳入版本控制。如果你想构建 release 包，需要自己生成一个密钥放到 `keystore/ftpserver.jks`：

```bash
keytool -genkeypair -keystore keystore/ftpserver.jks -storetype JKS \
  -alias ftpserver -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=FTP Server, O=Local, C=CN"
```

命令会提示输入密钥库口令和密钥口令。随后在 `keystore/keystore.properties` 中填写 `storeFile`、`storePassword`、`keyAlias`、`keyPassword` 四个字段；该目录已被忽略，不会进入版本控制。

密钥或配置文件不存在时，`assembleRelease` 会产出一个未签名的包，debug 构建不受影响。

### 单独调试协议引擎

`core` 模块可以脱离 Android 直接运行，用来自动化测试协议行为：

```bash
./gradlew :core:devServer -PdevRoot=/path/to/testdir -PdevPort=2121
```

然后任意 FTP 客户端连 `127.0.0.1:2121`，用户名 `ftp` / 密码 `ftp`。

## 权限说明

| 权限 | 用途 |
|---|---|
| `MANAGE_EXTERNAL_STORAGE` | 访问 `/sdcard` 全盘，实现「根目录任选」。需要用户在系统设置里手动开启 |
| `POST_NOTIFICATIONS` | Android 13+ 显示常驻通知（前台服务必需） |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | 后台长期持有 socket，避免被系统回收 |
| `WAKE_LOCK` | 传输期间保持 CPU 唤醒 |
| `ACCESS_WIFI_STATE` / `CHANGE_WIFI_STATE` | 持有 WiFi 锁 |
| `RECEIVE_BOOT_COMPLETED` | 开机自启（可选功能） |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 引导用户关闭电池限制 |

因为用了 `MANAGE_EXTERNAL_STORAGE`，这个应用**不适合上架 Google Play**（需要额外的审核说明）。自用侧载没有限制。

## 已知限制：熄屏后会断连

这是实测踩到的坑，值得单独说。

在部分国产 ROM（实测华为 Mate 40 Pro / EMUI，Android 12）上，**熄屏后 Wi-Fi 射频会进入深度休眠**：熄屏 10 秒后，不仅外部设备连不上手机，连手机自己 `ping` 出去都 100% 丢包。

已确认这跟应用无关：

- `WIFI_MODE_FULL_HIGH_PERF` 和 `WIFI_MODE_FULL_LOW_LATENCY` 两种 WiFi 锁都持有了（`dumpsys wifi` 里能看到 `WifiLock{ftpserver:wifi type=3}`），系统统计里 `high_perf_active_time_ms` 始终是 0，说明固件不认这个锁
- 前台服务正常运行，进程没有被杀
- MulticastLock 也试过，同样无效
- 这是射频层的省电策略，应用层无法绕过

再补充一组实测结论，这组结论决定了怎么用：

| 场景 | 结果 |
|---|---|
| 熄屏后再发起**新连接** | 失败（SYN 被丢弃），客户端表现为一直转圈 |
| 熄屏时已有传输在**持续跑** | 不中断，实测 2 MB/s 连续传输 70 秒正常 |
| 熄屏时传输**暂停 60 秒**再继续 | 能恢复，但期间外部 ping 不到手机 |
| 熄屏且**完全空闲** 10 秒以上 | 手机对外彻底失联，直到屏幕被点亮 |

所以对「投屏看片」这种长时间、不断有数据的场景，只要手机一进入真正的锁屏，播放器一旦缓冲停顿就再也拿不到数据，画面也就卡死了。

**解决办法：设置 →「熄屏保活」**。进入后屏幕变成全黑（OLED 上黑色像素不发光，耗电接近熄屏，肉眼看起来就是关了屏），但屏幕状态保持点亮，Wi-Fi 不会休眠，服务照常跑。实测在该模式下空闲 75 秒，外部 `ping` 0 丢包、新建 FTP 连接 0.12 秒完成、读取影片数据正常。双击屏幕退出。

备用方案是打开「保持屏幕常亮」，效果类似，但屏幕是变暗而不是全黑。

如果你希望**按住电源键真正锁屏**也能用，需要去系统设置里放开该应用的电池限制（能不能成功取决于具体固件，部分机型如本文实测的 EMUI 仍然会休眠）：

- 华为/荣耀：应用启动管理 → 改为「手动管理」，三项全开；电池 → 更多电池设置 → 打开「始终保持网络连接」
- 小米：省电策略 → 无限制；允许后台活动
- 其他品牌类似，核心是把应用加进电池优化白名单

应用内「电池优化」一行可以直接跳转到系统设置。

## 安全提示

- 服务只在局域网可用，没有做 TLS，密码和文件内容都是明文传输
- 默认监听所有网卡（`0.0.0.0`），在公共 Wi-Fi 下请务必改一个强密码，或改用只读模式
- 路径做了越界防护：所有请求都被 clamp 到根目录内，`../` 逃逸会被拒绝
- 主动模式（`PORT`/`EPRT`）只允许回连控制连接同一个 IP，防止 FTP bounce 攻击

## License

MIT
