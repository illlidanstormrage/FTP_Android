# 多端口多共享规划

目标：一个进程内同时开 N 个监听端口，每个端口独立配置根目录、账号密码、权限和并发上限，互不影响；主界面聚合展示。

## 0. 已确认决策

| 议题 | 结论 |
|---|---|
| 权限粒度 | **细分到单命令**：9 个独立开关，UI 上再给「只读 / 投递区 / 完全控制」三个预设一键套用 |
| 界面形态 | **主界面端口列表 + 独立全屏编辑页**，用状态切屏，不引入 Navigation 依赖 |
| 密码存储 | **保持明文 SharedPreferences**，不加 `security-crypto` 依赖，作为已知风险记录在 README |
| 端口数量上限 | 建议 8 个（常量集中在 `ShareStore`，可随时改），够用且防止误配几十个 |

## 1. 现状盘点

当前是严格的单实例模型，三处硬编码了「只有一个」这个前提：

| 位置 | 现状 | 阻塞点 |
|---|---|---|
| `core/FtpConfig.kt` | 单个 `rootDir` / `port` / `username` / `password` / `readOnly` | 配置粒度是「一份」 |
| `app/data/AppPrefs.kt` | `ServerSettings` 全局唯一，直接映射 8 个 SharedPreferences key | 存不下多份配置 |
| `service/FtpService.kt` | `private var server: FtpServer?` + `startServer()` 里 `new` 一个 | 只能跑一个实例 |
| `app/data/ServerStatus.kt` | `port` / `rootPath` / `sessions` 均为单值 | 无法表达多个运行体 |
| `ui/MainScreen.kt` | 设置区就地编辑全局 settings | 没有「选择哪个端口」的概念 |
| `FtpSession` | 权限只有 `readOnly` 一档 | 写操作要么全允许要么全禁止 |
| `ListFormatter` | `writable: Boolean` 一个参数 | 没法把真实权限回给客户端 |
| `ServerLog` | 日志行没有归属标识 | 多端口后日志混在一起没法排查 |

好消息：`FtpServer` 本身已经只依赖 `config`，不和全局状态耦合，直接多开几个实例就能跑。所以改动集中在数据模型、管理层和 UI，协议状态机基本不动。

## 2. 数据模型

### 2.1 ShareProfile（app 层持久化实体）

```kotlin
data class ShareProfile(
    val id: String,              // UUID，创建后不变，作为运行时索引和日志前缀
    val name: String,            // "照片备份"，用户可改，仅用于展示
    val enabled: Boolean,        // 是否随服务一起启动
    val port: Int,               // 1024-65535
    val rootPath: String,
    val username: String,
    val password: String,
    val anonymous: Boolean,
    val permissions: FtpPermissions,
    val maxConnections: Int,     // 单实例上限，默认 8
)
```

`id` 必须独立于端口：用户改端口时，正在跑的会话、日志归属、UI 选中项都不能错乱。**不要用端口当主键。**

### 2.2 FtpPermissions（core 层，9 个单命令开关）

```kotlin
data class FtpPermissions(
    val list: Boolean = true,        // LIST / NLST / MLSD / MLST / STAT
    val download: Boolean = true,    // RETR / SIZE
    val upload: Boolean = true,      // STOR / APPE（新建与续传）
    val overwrite: Boolean = true,   // STOR 覆盖已存在文件
    val deleteFile: Boolean = true,  // DELE
    val createDir: Boolean = true,   // MKD
    val deleteDir: Boolean = true,   // RMD
    val rename: Boolean = true,      // RNFR / RNTO
    val setTime: Boolean = true,     // MDTM <timestamp>
) {
    val readOnly: Boolean get() =
        !upload && !overwrite && !deleteFile && !createDir && !deleteDir && !rename && !setTime
}
```

`readOnly` 只作为派生属性保留（给 UI 打标签、给 `FtpSession` 的兜底判断用），不再作为输入。

**依赖规则**（UI 上联动置灰，保存时也校验）：

- `overwrite` 依赖 `upload`，`upload` 关闭时 `overwrite` 自动置 false
- `list` 关闭不影响 `CWD`/`PWD`，只拒绝目录内容输出——这条配置很少用，主要给「只想让对方按已知路径取文件、不想暴露目录结构」的场景
- `rename` **独立开关，且隐含移动语义**：允许改名就等于允许把文件挪到其他子目录（含挪出当前目录）。编辑页要写明这一条，否则「关了删除却还能把文件移走」很反直觉

命令映射表（`FtpSession` 里逐条替换 `config.readOnly`，共 7 处）：

| 命令 | 判定 | 拒绝码 |
|---|---|---|
| `PWD` `CWD` `CDUP` `TYPE` `PASV` `EPSV` `PORT` `EPRT` `FEAT` `OPTS` | 登录即可 | — |
| `LIST` `NLST` `MLSD` `MLST` `STAT <path>` | `list` | 550 Permission denied |
| `RETR` `SIZE` | `download` | 550 Permission denied |
| `STOR` `APPE`（目标不存在） | `upload` | 550 Permission denied |
| `STOR`（目标已存在且非续传） | `upload && overwrite` | 553 File exists; overwrite not permitted |
| `DELE` | `deleteFile` | 550 Permission denied |
| `MKD` | `createDir` | 550 Permission denied |
| `RMD` | `deleteDir` | 550 Permission denied |
| `RNFR` / `RNTO` | `rename` | 550 Permission denied |
| `MDTM <ts>` | `setTime` | 550 Permission denied |

### 2.3 列表权限回写（`ListFormatter` 改造）

现在 `unixLine(file, name, writable)` 和 `mlsdLine(file, name, type, writable)` 都只有一个布尔，客户端因此无法把按钮置灰。改成传 `FtpPermissions`，按 RFC 3659 拼 `perm`：

| 类型 | 文件名 | perm 组成 |
|---|---|---|
| 文件 | `r` | `download` |
| 文件 | `w` `a` | `upload` |
| 文件 | `d` | `deleteFile` |
| 文件 | `f` | `rename` |
| 目录 | `e` | 恒 true（能 `CWD` 进来） |
| 目录 | `l` | `list` |
| 目录 | `c` `w` | `upload` |
| 目录 | `m` | `createDir` |
| 目录 | `p` | `deleteFile` |
| 目录 | `d` | `deleteDir` |
| 目录 | `f` | `rename` |

`unixLine` 的 rwx 位同理：`r` = 文件看 `download` / 目录看 `list`，`w` = 文件看 `upload` / 目录看 `upload || createDir || deleteDir`，`x` = 目录恒 true。两个方法的签名从 `writable: Boolean` 换成 `permissions: FtpPermissions`，`FtpSession` 里 4 个调用点跟着改。

### 2.4 设置拆成两层

现在的 `ServerSettings` 混了「端口/目录/账密」和「自启/常亮」两类东西，必须拆开：

```kotlin
data class AppSettings(          // 全局，唯一
    val autoStart: Boolean,
    val keepScreenOn: Boolean,
    val globalMaxConnections: Int = 32,   // 所有端口连接数总和上限，防 fd 耗尽
)

object ShareStore {              // 端口列表
    val profiles: StateFlow<List<ShareProfile>>
}
```

## 3. core 层改造

新增 `FtpServerManager`（放 core，保持纯 JVM 可单测）：

```kotlin
class FtpServerManager(private val listener: ManagerListener) {
    private val running = LinkedHashMap<String, FtpServer>()   // id -> server

    fun start(id: String, config: FtpConfig): StartResult       // 单个启动
    fun startAll(configs: List<Pair<String, FtpConfig>>): List<StartResult>
    fun stop(id: String)
    fun stopAll()
    fun restart(id: String, config: FtpConfig)                  // 改配置后只重启该实例
    fun snapshot(): List<ProfileStats>
    fun aggregate(): FtpStats                                   // 总连接、总流量
}
```

关键设计：**不改 `FtpServer` 的监听接口**，用适配器把 id 附上去。

```kotlin
private fun listenerFor(id: String) = object : FtpServerListener {
    override fun onLog(level: FtpLogLevel, message: String) =
        listener.onLog(id, level, message)
    override fun onSessionCountChanged(count: Int) =
        listener.onSessions(id, count)
}
```

这样 `FtpServer` / `FtpSession` 的骨架保持零改动（除权限判断）。日后再加实例也不用碰协议层。

启动策略：**部分成功**。某个端口 bind 失败（被占用 / 无权限）时，只标记该实例失败，其余照常启动，把错误带回 UI。整体 start 不应该因为一个坏配置全盘失败——这是当前 `fail()` 逻辑必须改掉的地方。

## 4. 存储与迁移

- 格式：SharedPreferences 里存一个 JSON 字符串（key `profiles_v2`）+ `schema_version`。Android 自带 `org.json`，不引新依赖。core 模块不碰存储。
- 迁移：首次读到 `schema_version` 缺失时，用旧的 `port` / `username` / `password` / `root_path` / `read_only` / `anonymous` 拼出第一个 profile：`read_only = true` 映射成「全是只读权限」，`false` 映射成全部放开；`id` 生成 UUID、`name` 用目录名或「默认」，写回 v2，然后打上 `schema_version = 2`。
- 旧 key **不删**，保留一次可降级空间，两个版本后再清理。
- 空列表 = 没有任何端口，启动按钮置灰并引导「添加端口」。
- 首次安装（无旧配置）：创建一个默认 profile（2121 / 根目录 / 随机密码 / 完全控制），保持现在的开箱体验。
- 密码明文落盘，与现状一致；README 的安全提示里加一条「多端口共用一套明文存储，改密码后旧连接不会自动断开」。

## 5. 服务层

`FtpService` 从「一个实例」变成「管一个 manager」：

- `startServer()`：读 `ShareStore.profiles.filter { enabled }`，逐个校验目录权限后 `manager.startAll(...)`，收集失败项。
- 单个端口的启停：`ACTION_START_PROFILE` / `ACTION_STOP_PROFILE` 带 id extra，走 `manager.start/stop`，不重启整个服务。
- 改配置：`ACTION_RELOAD_PROFILE` 带 id → `manager.restart(id, newConfig)`，只动这一个，其他端口的活跃连接不受影响。
- 目录权限校验按 profile 逐个做（现有 `checkStorageAccess` 逻辑复用）。
- `ServerStatus` 结构改为列表式：

```kotlin
data class ServerState(
    val starting: Boolean,
    val profiles: List<ProfileState>,   // id, port, name, running, sessions, uploaded, downloaded, error
    val addresses: List<NetworkAddress>,
) {
    val running: Boolean get() = profiles.any { it.running }
    val totalSessions: Int get() = profiles.sumOf { it.sessions }
}
```

- 通知：收起态 `3 个端口 · 5 连接`；展开态每个端口一行 `2121 照片备份 · 2 连接`，失败项标红。仍复用单一 `NOTIFICATION_ID`。
- 日志：`ServerLog.add` 增加可选 `tag`，渲染成 `[2121] peer > LIST`。`FtpServerManager` 转发时把端口塞进 tag。

## 6. UI

保持「零依赖、无路由库」的项目风格，用状态切屏：

```kotlin
sealed interface Screen {
    data object Home : Screen
    data class Edit(val profileId: String?) : Screen   // null = 新建
}
```

- **主界面**：顶部总开关 + 状态胶囊；下面纵向排列端口卡片；底部「添加端口」。
- **端口卡片**：`2121 · 照片备份`、目录路径、权限标签（完全控制 / 只读 / 自定义，取 `permissions` 推导）、`2/8 连接`、右侧单独启停开关、点击进详情。运行中用 primaryContainer 底色，失败用 errorContainer。
- **编辑页**（全屏，可滚动）：
  - 基本：名称、端口（复用 `PortField`）、根目录（复用 `DirectoryPickerDialog`）
  - 账号：用户名、密码 + 随机 + 显隐、匿名
  - 权限：顶部三个预设 chip（只读 / 投递区 / 完全控制）一键套用，下面 9 个开关按组排列
    - 读取：浏览目录、下载文件
    - 上传：允许上传、允许覆盖同名文件
    - 删除与结构：删除文件、新建目录、删除目录、改名或移动、修改时间
  - 其他：最大连接数、删除按钮（二次确认）
- **连接信息**：从原来的一张全局卡片，下沉到每个端口卡片内（地址 `ftp://ip:port`、账号、密码、复制）。多端口时一张卡片列不完。
- 编辑页改动不立即生效，运行中的端口在页脚提示「保存后该端口会自动重启」。避免用户改一半就把线上连接踢掉。

## 7. 校验与边界

| 场景 | 处理 |
|---|---|
| 端口重复（列表内） | 保存时拦截，红字提示，不允许保存 |
| 端口被系统占用 | 启动时 bind 失败，该实例标红，其余继续 |
| 端口越界 | 复用现有 1024–65535 校验 |
| 用户名/密码为空 | 保存时拦截；匿名关闭时密码不允许为空 |
| 根目录不存在 | 尝试 `mkdirs()`，失败则实例级报错 |
| 根目录嵌套（`/sdcard` 与 `/sdcard/DCIM` 同时共享） | 允许，但编辑页给一条提示：两个端口可写同一批文件 |
| `overwrite` 开而 `upload` 关 | 保存时自动纠正为 `overwrite=false`，或直接拦截 |
| 全局连接数超限 | 超出 `globalMaxConnections` 的新连接直接 421，先于实例上限判断 |
| 用户删掉正在运行的端口 | 先 `stop(id)` 再删，不重启其他实例 |
| 所有端口都停用 | 服务仍在前台（可继续加端口），一键启动按钮走「全部启用」 |
| 端口数超过 8 | 「添加端口」置灰并提示上限 |

## 8. 影响面清单

| 文件 | 改动 |
|---|---|
| `core/FtpConfig.kt` | 加 `FtpPermissions`，`readOnly` 改派生 |
| `core/FtpSession.kt` | 7 处 `config.readOnly` 换成分命令判断；`STOR` 加 553 分支；`ListFormatter` 4 个调用点换参数 |
| `core/ListFormatter.kt` | `writable: Boolean` → `permissions: FtpPermissions`，按命令拼 `perm` 与 rwx |
| `core/FtpServerManager.kt` | 新增 |
| `core/DevServer.kt` | 适配新 config（`readOnly` 参数映射成预设） |
| `app/data/ShareStore.kt` | 新增，JSON 持久化 + 迁移 + 上限校验 |
| `app/data/AppPrefs.kt` | 瘦身为 `AppSettings` 读写 |
| `app/data/ServerStatus.kt` | 状态结构改为列表式 |
| `app/service/FtpService.kt` | 接 manager，多 action，部分失败上报 |
| `app/service/BootReceiver.kt` | `autoStart` 时启动所有 enabled |
| `app/service/FtpTileService.kt` | 磁贴控制「全部」启停，语义不变 |
| `app/ui/MainScreen.kt` | 拆成 Home + ProfileEdit 两个页面文件 |
| `app/ui/Components.kt` | 加 `PermissionChips`、`ProfileCard` |
| `app/MainActivity.kt` | 加 `Screen` 状态与返回处理 |
| `res/values/strings.xml` | 新增文案 |
| `README.md` | 功能列表、架构图、权限说明、多端口用法 |

## 9. 分阶段实施

| 阶段 | 内容 | 可独立验证 | 状态 |
|---|---|---|---|
| P0 | core：`FtpPermissions` + `FtpSession` 分命令判断 + `ListFormatter` 权限回写 + `FtpServerManager` | `:core:devServer` 起两个实例，一个只读一个读写，FileZilla 看按钮置灰是否正确 | 已完成 |
| P1 | 存储：`ShareProfile` + JSON + 迁移 + `ShareStore` | 老数据升级后端口/账密/目录/只读状态不变 | 已完成 |
| P2 | 服务：多实例启停、单端口重启、状态聚合、通知、日志 tag | 双端口同时在线，停一个不影响另一个 | 已完成 |
| P3 | UI：端口列表 + 编辑页（含 9 个权限开关） + 删除确认 + 切屏 | 增删改查全流程 | 已完成 |
| P4 | 外围：磁贴、开机自启、README、截图 | 全量回归 | 已完成 |

每阶段结束跑一次 `./gradlew :app:assembleDebug`。P0 建议补 core 单测（权限矩阵 9×命令、manager 部分失败），core 现在是纯 JVM 模块，加 `testImplementation junit` 就能跑。

### P0 落地记录

已完成，`./gradlew :core:test` 25 项通过、`:app:assembleDebug` 通过。

| 文件 | 变更 |
|---|---|
| `core/FtpPermissions.kt` | 新增，9 个单命令开关 + `readOnly` / `canOverwrite` / `canWriteDirectory` 派生属性 + 三个预设 |
| `core/FtpConfig.kt` | 主构造改为 `permissions`，保留 `readOnly: Boolean` 次构造做平滑过渡 |
| `core/FtpSession.kt` | 11 处调用点改为分命令判断；`STOR` 新增 553 覆盖拒绝分支；统一 `550 Permission denied` |
| `core/ListFormatter.kt` | 两个方法入参从 `writable: Boolean` 换成 `FtpPermissions`，按命令拼 `perm` 与 rwx |
| `core/FtpServerManager.kt` | 新增，多实例启停、单实例重启、重复端口前置拦截、聚合统计、id 化回调 |
| `core/FtpServer.kt` | `Vfs` 构造改用 `config.permissions.readOnly` |
| `core/DevServer.kt` | 改用 manager，支持附加实例规格 `路径:端口:只读` |
| `core/build.gradle` | `devServer` 任务支持 `devReadOnly` / `devExtra` 参数 |
| `core/src/test/**` | 新增 4 个测试类共 25 项：权限模型、列表权限回写、管理器并发与部分失败、真实 socket 下的命令门禁 |

实测：两个实例分别监听 2121（可写）与 2122（只读），原始 socket 发 `STOR` 分别得到 `425` 与 `550 Permission denied`；2121 被占用时 2122 正常启动。

一处与规划的偏差：端口冲突改为在 `FtpServerManager` 里前置拦截（比较已运行实例的 `config.port`），而不是只依赖 bind 抛异常。原因是 Android 侧 `reuseAddress = true` 在部分平台上对已监听端口的行为不确定，前置拦截不依赖平台差异。系统被其他进程占用的端口仍由 bind 抛 `BindException` 兜底。

### P1 落地记录

已完成，`./gradlew :app:testDebugUnitTest` 25 项通过。

| 文件 | 变更 |
|---|---|
| `app/data/ShareProfile.kt` | 新增，持久化实体 + `issue()` 校验 + 端口分配 + 随机密码；`ShareIssue` 枚举承载所有校验失败原因 |
| `app/data/ShareCodec.kt` | 新增，`org.json` 编解码，带 `version` 字段；版本不符/坏 JSON 返回 null，单条坏数据只跳过该条 |
| `app/data/ShareMigration.kt` | 新增，`LegacySettings` → `ShareProfile` 的纯函数迁移（`readOnly` 映射成权限预设，空密码补随机值，越界端口回落默认） |
| `app/data/ShareStore.kt` | 新增，`profiles_v2` JSON + `schema_version`；CRUD 全部过校验；8 个上限；首次读到空则迁移或建默认共享 |
| `app/data/AppPrefs.kt` | 改为兼容层：`ServerSettings` 由 `ShareStore.first()` + 两个全局开关拼出，写操作落回 JSON；`autoStart` / `keepScreenOn` 仍用独立键 |
| `app/build.gradle` | 加 `testImplementation junit + org.json`（仅测试期，不影响 APK） |
| `app/src/test/**` | 新增 3 个测试类共 25 项：编解码往返/坏数据、迁移映射、校验矩阵 |

两条为分阶段妥协、P2/P3 会清掉的设计：

1. `AppPrefs.ServerSettings` 保留为「单共享视图」。这样 P1 完全不碰 UI 和 Service，界面行为与升级前一致；P3 做完端口列表后整体删除。
2. `AppSettings`（`autoStart` / `keepScreenOn` / `globalMaxConnections`）暂未拆出独立对象。两个开关仍是独立 key，`globalMaxConnections` 等 P2 接入多实例时再引入，避免现在建一个只有两个字段的空壳。

写路径的行为变化：`AppPrefs.update` 现在先落 `ShareStore` 再按存储结果回填 `_settings`。所以非法改动（例如把密码清空）会被校验拦下并回滚，界面自动恢复原值——升级前是可以存成空密码的。

### P2 落地记录

已完成，`./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug` 全绿（core 25 项 + app 45 项）。

| 文件 | 变更 |
|---|---|
| `app/data/ServerStatus.kt` | 新增 `ShareState`（按共享的运行状态）与 `states: StateFlow<Map<String, ShareState>>`；`ServerState` 降级为聚合视图，从 map 推导（`running` / `starting` / 汇总流量与连接 / 首个错误），保留旧字段让首页一行不改；`beginStart` / `markStarting` / `started` / `stopped` / `failed` / `failGlobal` / `sync` / `clearError`；`ServerLog` 加 `add(tag, …)` 与 `addPort(port, …)`，渲染成 `[2121] …` |
| `app/data/ShareConfig.kt` | 新增，`ShareProfile → FtpConfig` 纯映射，根目录为空时回落默认目录，密码为空时兜底随机值（避免空密码登录） |
| `app/data/ShareStore.kt` | `init` / `commit` 后调用 `ServerStatus.sync`，使状态条目随配置增删自动对齐 |
| `app/service/FtpService.kt` | 重写为 `FtpServerManager` 驱动：`ACTION_START`（全部启用项）/ `ACTION_STOP` / `ACTION_START_PROFILE` / `ACTION_STOP_PROFILE` / `ACTION_RESTART_PROFILE`；每个 profile 单独校验目录、单独报错；通知聚合；ticker 按 id 计算速率；日志带端口前缀；`startProfile` / `stopProfile` / `restartProfile` 静态方法 |
| `app/MainActivity.kt` | `ServerStatus.beginStart()` 代替手写 `starting` 标志 |
| `res/values/strings.xml` | 新增多共享通知、`error_no_profiles`、`error_all_failed`、`log_stopped_profile` |
| `app/src/test/**` | 新增 `ServerStatusTest`（12）、`ShareConfigTest`（3）、`ShareRuntimeTest`（5，真实 socket） |

四条设计取舍：

1. **状态用 map + 聚合视图，而不是把 `ServerState` 直接改成列表**。首页仍在读 `state`，P2 因此零 UI 改动；P3 改读 `states` 时旧字段一并删除。
2. **只启用了一部分的失败不算整体失败**。任一实例起来就保持前台通知，失败项挂在各自的 `ShareState.error` 上；全部失败才走「失败通知 + 2.5 秒后退出」的老路径。原来的 `fail()` 一条错误就掀桌，是这套改造必须破的前提。
3. **停止单个共享走 `startService` 而非 `startForegroundService`**。停最后一个共享时服务会立刻 `stopSelf()`，走前台服务通道等于开局就欠一次 `startForeground`，在部分机型上会撞 `did not then call startForeground` 的异常。
4. **失败通知的延时退出可被后续启动取消**。`notifyFailed` 会挂一个 2.5 秒后自杀的 runnable，同时记在 `failStop` 上；期间用户点了启动就 `cancelFailStop()`，否则定时器会把刚起来的服务掐掉。

`globalMaxConnections` 仍未引入：实例上限已经由 `ShareProfile.maxConnections`（1–32）表达，全局上限需要跨实例的会话配额，改的是 core 的 accept 路径，收益不足。留到有实际反馈再说，规划里 7 节那一行暂时作废。

另外 `AppSettings` 的拆分也一并推到 P3——它唯一的消费方是 `MainScreen`，而 P3 要把整个首页重写，届时连 `ServerPrefs` 兼容层一起删掉更干净。

### P3 落地记录

已完成。

| 文件 | 变更 |
|---|---|
| `ui/HomeScreen.kt` | 新增。总控卡片（状态 + 汇总连接/流量/时长 + 启动全部/停止全部）+ 共享卡片列表 + 添加按钮 + 全局设置卡 + 日志卡，整页 `LazyColumn` |
| `ui/ProfileEditScreen.kt` | 新增。顶栏（返回/保存）+ 基本（名称/端口/根目录）+ 账号（用户名/密码随机与显隐/匿名）+ 权限（3 预设 + 9 开关分组）+ 连接数 + 删除（二次确认）+ 页脚提示 |
| `ui/ProfileUi.kt` | 新增。`permissionPresets`、`permissionsLabel`、`PermissionPresets` chip 组 |
| `ui/MainScreen.kt` | 重写为切屏容器：`Screen.Home` / `Screen.Edit(profile, isNew)`，状态切屏 + `BackHandler`，不再引入 Navigation |
| `data/AppSettings.kt` | 新增，`autoStart` / `keepScreenOn` 独立成全局设置对象；`AppPrefs` 兼容层删除 |
| `FtpApp.kt` | 初始化改为 `ShareStore.init` + `AppSettingsStore.init` |
| `service/BootReceiver.kt` / `FtpService.kt` | 改读 `AppSettingsStore` |
| `ui/Components.kt` | `InfoRow` / `PasswordRow` / `CopyButton` 增加颜色参数（卡片底色变化后仍可读），`SwitchRow` 增加 `enabled`；删掉只有旧首页在用的 `PortField` |

三处设计细节：

1. **权限预设靠 `FtpPermissions` 结构相等判定**。`ReadOnlyAccess` / `UploadAccess` / `FullAccess` 三个常量与用户当前值做 `==`，不相等就显示「自定义」——不需要额外的枚举字段，也不会因为某个开关拨动而丢失预设语义。
2. **`overwrite` 依赖 `upload`**：关掉「允许上传」时强制把 `overwrite` 置 false，且开关在 UI 上置灰，避免出现「不能上传却能覆盖」的矛盾状态。
3. **编辑页不实时生效**：所有字段先存在页面本地状态，点保存时才落库；如果该共享正在运行，保存后自动 `restartProfile`，页脚明确写出「正在传输的文件会中断」。

### P4 落地记录

已完成，并在真机（华为 NOH-AN01 / HarmonyOS，Android 12 基线）上做了完整实测。

| 文件 | 变更 |
|---|---|
| `service/FtpTileService.kt` | 磁贴改为显示在线共享数（`FTP · 2 个共享`），点击仍是全部启停 |
| `res/values/strings.xml` | 新增 `tile_on_count` |
| `AndroidManifest.xml` | `MainActivity` 加 `configChanges`（orientation/screenSize/uiMode/density/...），旋转屏幕不再重建 Activity，编辑页里填了一半的配置不会丢 |
| `README.md` | 功能、快速使用、架构、安全提示全部按多共享重写 |
| `docs/screenshots/` | 用真机截图替换 `home.png` / `edit.png`，删除过时的 `main.png` / `settings.png` |

#### 真机实测结果

环境：华为 NOH-AN01，Android 12 基线，同一 Wi-Fi（手机 `192.168.31.116`，电脑直连，未经 adb 转发）。

预置两个共享：2221 可写 `/sdcard/Download`（账号 `alpha`）、2222 只读 `/sdcard/DCIM`（账号 `beta`）。

| 项目 | 结果 |
|---|---|
| 双端口同时监听 | `/proc/net/tcp6` 中 0x08AD、0x08AE 均为 LISTEN，uid 为 debug 包 |
| 权限位回写 | 2221 目录 `perm=elcwmpdf`；2222 只有 `el`，文件只有 `r` → 客户端可正确置灰 |
| 凭据隔离 | `beta` 登录 2221、`alpha` 登录 2222 均返回 `530 Login incorrect` |
| 可写端口 | `STOR` / `SIZE` / `RETR` / `MKD` / `RMD` 全部正常（226、250） |
| 只读端口 | `STOR` / `MKD` / `DELE` / `RNFR` 全部 `550 Permission denied`，`RETR` 正常 |
| 目录隔离 | 2221 上传的文件在 2222 上 `SIZE` 失败、`NLST` 不含该项 |
| 单端口停止 | 停掉 2221 后该端口拒绝连接，2222 仍能列目录、下载文件 |
| 停止全部 | 服务 `ServiceRecord` 归零、通知消失、两个端口均不再监听 |
| 通知聚合 | 双端口时「FTP 服务 · 2 个共享运行中 / 端口 2221、2222 · 0/16 连接」，只剩一个时回落成单端口文案 |
| 旋转屏幕 | 编辑页停留在原页，已填内容保留 |
| 端口冲突 | 正式版 `com.ftpserver.local` 占着 2121 时，debug 包 2121 标红 `EADDRINUSE`，2222 照常启动 |

一个没覆盖到的场景：P1 的「旧版单共享配置升级」只用单测验证过，没有在真机上做降级→升级。原因是正式版不是 debuggable，`run-as` 读不到它的 `shared_prefs`；不想覆盖用户正在用的包。要验证的话，装一个新版 release 到同一台机器即可（同包名 + 同签名，数据保留）。

## 10. 验收标准

1. 两个端口分别指向不同目录、不同账号密码，同时连接，文件互不可见。
2. 只读端口的 `STOR`/`DELE`/`MKD`/`RNFR`/`MDTM` 全部 550，另一个端口同样命令成功。
3. 关掉 `overwrite` 保留 `upload` 时，上传同名文件返回 553，换个名字能成功。
4. 端口冲突时，另一个端口仍正常启动，UI 只标红冲突项。
5. 升级安装后，原有端口、账号、密码、根目录、只读状态完整保留。
6. 运行中修改某端口配置，只有该端口断开重连，其他端口连接不断。
7. FileZilla 在只读端口上，删除/改名/上传按钮呈灰色（验证 `perm` 回写正确）。
8. 熄屏、通知、磁贴、开机自启在双端口下行为与单端口一致。
