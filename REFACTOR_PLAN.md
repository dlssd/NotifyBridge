# NotifyBridge Day 0 架构审计与重构计划

> 审计对象：SmsForwarder，分支 `refactor/notifybridge`，提交 `ce931a03739a6a2b0dfc83161bf812a94fd5e45e`  
> 审计日期：2026-08-24  
> 本文只记录现状、风险和后续计划。本轮未修改任何业务源码、Gradle 配置、依赖、SDK、UI 或业务行为。

## 0. 结论先行

SmsForwarder 已经具备 NotifyBridge 第一版所需的大多数核心构件：`NotificationListenerService`、包名/UID/通知内容规则、模板替换、Bark、Room 日志、WorkManager、前台服务、开机广播、电池优化和厂商自启动引导。最现实的路线不是重写，而是先冻结并验证现有 `NotificationService -> SendWorker -> Rule -> SendUtils -> BarkUtils -> Logs` 链路，再逐步将非核心页面和模块从入口隐藏，最后在测试保护下删除。

当前不能声称“原项目可以稳定构建”。在本机实际执行 `gradlew.bat --version` / `gradlew.bat assembleDebug` 的前置检查时，Gradle Wrapper 因找不到 Java 而停止；同时未发现 Android SDK、`local.properties` 或 `keystore/keystore.properties`。这属于构建环境未就绪，不是已经观测到的源码编译失败。仓库自己的 GitHub Actions 明确使用 JDK 11，并在构建前检出单独的私有 keystore 仓库。

架构上最需要优先保护和验证的事实如下：

- OPPO Reno9 Pro（Android 10+）上，`NotificationService` 会读取 `StatusBarNotification.uid`，`Rule` 和多重规则也支持 UID 匹配。因此代码层面可以区分相同 packageName、不同 UID 的主应用和应用分身。
- UID 只用于首次内存中的匹配；`Msg` 表没有 UID 字段，重试/重新匹配会把 UID 丢为 `0`。重复消息键也不包含 UID/标题。这会破坏“长期可观测、可重试的分身区分”。
- Bark 测试与真实转发共用同一个 `BarkUtils.sendMsg()`；Bark 使用 XHttp2（底层 OkHttp 3.12.13），并不使用 Retrofit。
- `SendWorker` 启动异步 HTTP 后就可能返回 `Result.success()`；WorkManager 并未等待 Bark 回调，因此进程在请求期间被 ColorOS 杀死时，任务无法由 WorkManager 可靠续跑。
- `NotificationService.onListenerDisconnected()` 传给 `requestRebind()` 的组件是框架基类 `NotificationListenerService`，不是本项目的 `NotificationService`，疑似无法按预期重新绑定。
- Bark 当前调用 `ignoreHttpsCert()`，并把完整 URL、请求参数/正文写入日志；Bark device key、Basic Auth 凭据、通知内容和加密材料存在泄露风险。

---

## 1. 当前项目技术栈

| 项目 | 当前值 / 实现 | 证据 |
|---|---|---|
| 语言 | Kotlin 1.7.21；Java source/target 1.8 | `versions.gradle`、`app/build.gradle` |
| Gradle Wrapper | 7.3.3 | `gradle/wrapper/gradle-wrapper.properties` |
| Android Gradle Plugin | 7.2.2 | `versions.gradle` |
| JDK | 项目 CI 使用 JDK 11；本机未安装/未配置 | `.github/workflows/*.yml`、本机实测 |
| compileSdk | 33 | `compileSdkVersion build_versions.target_sdk` |
| targetSdk | 33 | `versions.gradle` |
| minSdk | 19 | `versions.gradle` |
| buildTools | 33.0.1 | `versions.gradle` |
| applicationId / namespace | `cn.ppps.forwarder` | `app/build.gradle` |
| UI | XML + ViewBinding + XUI + XPage/XRouter + SlidingRootNav | `app/build.gradle`、`core/`、`MainActivity.kt` |
| 并发 | Kotlin coroutines、RxJava2、WorkManager 2.8.1 | `app/build.gradle` |
| 数据 | Room 2.5.2（DB v21）、SharedPreferences | `AppDatabase.kt`、`SharedPreference.kt` |
| 网络 | XHttp2 2.0.10 -> OkHttp 3.12.13；Retrofit 2.9.0 也存在但 Bark 未使用 | `x-library.gradle`、`BarkUtils.kt` |
| 后台 | NotificationListenerService、START_STICKY 前台服务、BootReceiver、WorkManager、可选 Cactus | `service/`、`receiver/`、`App.kt` |
| 代码压缩 | Debug 和 Release 都启用 R8/minify + shrinkResources | `app/build.gradle` |
| AOP/路由生成 | XAOP、XRouter、KAPT；Debug 禁用 XAOP/AspectJ task，Release 启用 | `app/build.gradle`、`x-library.gradle` |
| Native/ABI | 预编译 `frpclib.aar`；armeabi-v7a、arm64-v8a、x86、x86_64 + universal APK | `app/libs/`、`app/build.gradle` |

没有配置 `externalNativeBuild` 或固定 NDK 版本；当前源码构建不应要求本地 NDK 编译，FRP native 库来自预构建 AAR。以后删除 FRP 前，ABI/splits 和动态加载代码仍会造成编译及打包耦合。

---

## 2. 当前目录架构

主源码共约 339 个 Kotlin 文件，仍是单一 `:app` 模块。它不是严格分层架构，而是 UI、数据库实体、系统入口、业务工具类和发送通道通过全局 `Core`/`SettingUtils` 相互调用。

| 目录 | 数量（约） | 主要职责 | NotifyBridge 关系 |
|---|---:|---|---|
| `activity/` | 4 | 启动页、主容器、Client/Task 独立容器 | 保留启动/主容器；Client/Task 后续移除 |
| `adapter/` | 33 | 日志、规则、通道、任务、FRP、应用列表 UI 适配 | 部分保留，跟随页面裁剪 |
| `core/` | 26 | Application 级仓库入口、XPage 基类、WebView 基类 | `Core` 和页面基类暂时保留；WebView 后删 |
| `database/` | 35 | Room DB、Entity、DAO、Repository、ViewModel | 核心保留并瘦身 |
| `entity/` | 57 | 消息、Bark/其他 Sender 设置、自动任务条件/动作 | 保留 `MsgInfo`、Bark；其余后删 |
| `fragment/` | 63 | 主页面、规则/日志/Sender 及大量非核心配置页 | 先隐藏后删除 |
| `receiver/` | 10 | 开机、短信、电话、电池、网络、蓝牙、锁屏等广播 | 只长期保留开机与必要健康机制 |
| `server/` | 23 | AndServer 主动控制 API | P3 |
| `service/` | 5 | 通知、前台、HTTP Server、定位、蓝牙扫描 | 保留通知/前台；其余 P3 |
| `utils/` | 68 | 规则、模板、发送分派、各 Sender、保活、网络等 | 高耦合；分阶段抽取 |
| `workers/` | 12 | 发送、日志更新、自动任务、环境条件 | 保留发送/日志更新；其余后删 |

### 2.1 Application、Activity 与导航

| 路径 | 类 / 方法 | 核心职责 |
|---|---|---|
| `app/src/main/kotlin/cn/ppps/forwarder/App.kt` | `App.onCreate()`、`initLibs()` | 初始化 `Core`、SharedPreferences、XHttp/XPage/XRouter/XUI、日志、更新、友盟、WorkManager；启动前台/HTTP/定位/蓝牙服务和 Cactus |
| `app/src/main/kotlin/cn/ppps/forwarder/activity/SplashActivity.kt` | `SplashActivity` | Launcher、隐私/启动流程后进入主界面 |
| `app/src/main/kotlin/cn/ppps/forwarder/activity/MainActivity.kt` | `onCreate()`、`initTab()`、`onItemSelected()` | 主容器；底部 Logs/Rules/Senders/Settings；侧栏打开 Task/Server/Client/FRP 等 |
| `app/src/main/kotlin/cn/ppps/forwarder/core/BaseActivity.kt` | `openPage()`、`switchPage()` | XPage Activity 基类 |
| `app/src/main/kotlin/cn/ppps/forwarder/core/BaseFragment.kt` | 多个 `openPage*()` | XPage Fragment + XRouter 参数注入基类 |

页面导航不是 Jetpack Navigation Component，而是 XPage/XRouter 注解生成路由，主界面再叠加 `SlidingRootNav`。因此直接删除 Fragment 或路由编译器会产生大量生成代码/导航编译错误。

### 2.2 Service

| 路径 | 类 | 职责 |
|---|---|---|
| `service/NotificationService.kt` | `NotificationService` | 捕获应用通知、解析标题/正文/UID、过滤、入发送 Worker |
| `service/ForegroundService.kt` | `ForegroundService` | 常驻通知、START_STICKY、重启通知监听组件、加载应用列表、启动定时任务/FRP、承载警报动作 |
| `service/HttpServerService.kt` | `HttpServerService` | AndServer 主动控制服务，P3 |
| `service/LocationService.kt` | `LocationService` | 定位与定位 Worker，P3 |
| `service/BluetoothScanService.kt` | `BluetoothScanService` | 蓝牙扫描，P3 |

### 2.3 BroadcastReceiver

Manifest 注册：`BootCompletedReceiver`、`BatteryReceiver`、`BluetoothReceiver`、`CallReceiver`、`LockScreenReceiver`、`NetworkChangeReceiver`、`SimStateReceiver`、`SmsReceiver`。`PhoneStateReceiver` 存在源码但未在当前 Manifest 静态注册；`CactusReceiver` 在启用 Cactus 后动态注册。

NotifyBridge 长期只需要 `BootCompletedReceiver`，以及确有运行健康用途时才保留少量电池/屏幕状态监听。短信、电话、SIM、蓝牙、定位/网络自动任务接收器均属于后续 P3。

### 2.4 Worker

| Worker | 职责 | 级别 |
|---|---|---|
| `SendWorker` | 去重、总免打扰、加载/匹配规则、保存 Msg/Logs、启动 Sender | P0 |
| `SendLogicWorker` | 多 Sender ALL/UntilFail/UntilSuccess 链式执行 | P0（精简后可降复杂度） |
| `UpdateLogsWorker` | 写请求过程、成功/失败状态及响应 | P0 |
| `LoadAppListWorker` | 读取安装应用列表，供包名/应用名 UI | P1/P2 |
| `ActionWorker`、`CronWorker` | 自动任务动作/定时任务 | P3 |
| `BatteryWorker`、`BluetoothWorker`、`LockScreenWorker`、`LocationWorker`、`NetworkWorker`、`SimWorker` | 自动任务条件 | P3 |

### 2.5 Repository / DAO / ViewModel

`App` 延迟构造数据库与 Repository；`Core` 以全局单例暴露 `frpc/msg/logs/rule/sender/task`。DAO 与 Repository 基本是一层直接转发；UI 的列表页面另有 `RuleViewModel`、`SenderViewModel`、`LogsViewModel`、`MsgViewModel`、`TaskViewModel`、`FrpcViewModel`。这能工作，但业务规则直接依赖全局数据库入口，不利于单元测试。

---

## 3. Notification -> Bark 完整链路

### 3.1 捕获和解析

1. Android 根据 Manifest 中 `android.service.notification.NotificationListenerService` intent-filter，将通知回调给 `NotificationService.onNotificationPosted(sbn)`。
2. `sbn.notification` 取得 `Notification`，`notification.extras` 取得 extras。
3. `sbn.packageName` 保存为 `from`；本应用包 `cn.ppps.forwarder` 被跳过。
4. 标题取 `Notification.EXTRA_TITLE`。
5. 正文先取 `Notification.EXTRA_TEXT`，API 21+ 优先 `Notification.EXTRA_BIG_TEXT`，仍空时退回 `tickerText`。
6. 标题和正文都空则丢弃；随后应用全局正则黑名单。
7. 构造 `MsgInfo(type="app", from=packageName, content=text, simInfo=title, uid=-1/0)`；Android 10（Q）+ 将 `sbn.uid` 写入 `msgInfo.uid`。
8. 如启用自动消除通知，先同步取得规则并调用 `Rule.checkMsg()`，命中后 `cancelNotification()`。
9. 将 `MsgInfo` 序列化成 JSON，创建 `OneTimeWorkRequest<SendWorker>` 并 enqueue。

注意：通知标题借用了短信时代的 `MsgInfo.simInfo` 字段。语义可用但命名混乱，是后续 Parser DTO 应清理的技术债。

### 3.2 规则匹配、日志和 Sender 选择

1. `SendWorker.doWork()` 反序列化 `MsgInfo`。
2. 执行自动任务支线 `autoTaskProcess()`（NotifyBridge 后续删除）。
3. 应用全局免打扰与重复消息过滤。
4. `Core.rule.getRuleList("app", 1, "SIM0")` -> `RuleRepository.getRuleList()` -> `RuleDao.getRuleList()` 查询已启用应用规则。
5. 逐条调用 `Rule.checkMsg(msgInfo)`：全转发、包名、UID、内容或多重规则。
6. 命中规则后写 `Msg`，为每条规则写一条待处理 `Logs`。
7. `SendUtils.sendMsgSender()` 取 `rule.senderList[senderIndex]`，检查 Sender 状态和规则级免打扰。
8. `sender.type == TYPE_BARK(2)` 时，将 `Sender.jsonSetting` 反序列化为 `BarkSetting`，调用 `BarkUtils.sendMsg()`。

### 3.3 模板、Bark 请求和结果

1. `BarkUtils.sendMsg()` 调用 `MsgInfo.getTitleForSend()` 和 `getContentForSend()`。
2. `MsgInfo.replaceTemplate()` 替换 `{{PACKAGE_NAME}}`、`{{APP_NAME}}`、`{{TITLE}}`、`{{MSG}}/{{SMS}}`、`{{UID}}`、`{{RULE_TITLE}}`、时间、设备名等标签，最后执行规则的逐行正则替换。
3. `BarkUtils` 以 `BarkSetting.server` 作为完整 POST URL。代码没有单独的 device key 字段；device key 通常是 server URL 的路径组成部分。
4. 生成 JSON：`title`、`body`、`isArchive=1`，按配置加入 `group/icon/level/sound/badge/url/call/copy/autoCopy`。
5. 如启用 Bark 加密，生成 `ciphertext` 和 `iv` 表单参数；否则直接上传 JSON。
6. XHttp2 执行 HTTP POST，底层被强制为 OkHttp 3.12.13。`ignoreHttpsCert()` 当前关闭证书校验。
7. 超时由 `XBasicLibInit.initXHttp2()` 设置为 `SettingUtils.requestTimeout`（默认 10 秒）；Bark 请求配置进程内 retry count/delay/increase delay。
8. `LoggingInterceptor` 把请求和响应过程交给 `SendUtils.updateLogs(status=-1)`，最终回调解析 `BarkResult.code == 200` 为成功状态 2，否则状态 0。
9. `UpdateLogsWorker` 调用 `Core.logs.updateStatus()` / `updateResponse()`；DAO 将状态与响应追加到 `Logs.forward_response`。
10. `SendUtils.senderLogic()` 根据 ALL/UntilFail/UntilSuccess 决定是否 enqueue 下一个 `SendLogicWorker`。

### 3.4 文本调用链图

```text
Android Notification
  -> Android framework binds NotificationService
  -> NotificationService.onNotificationPosted(StatusBarNotification)
       -> StatusBarNotification.packageName / uid
       -> Notification.extras[EXTRA_TITLE/EXTRA_TEXT/EXTRA_BIG_TEXT]
       -> isInBlacklist(title, text)
       -> MsgInfo(type=app, from=packageName, simInfo=title, content=text, uid=uid)
       -> WorkManager.enqueue(SendWorker)
  -> SendWorker.doWork()
       -> Core.rule.getRuleList()
          -> RuleRepository.getRuleList()
             -> RuleDao.getRuleList()
       -> Rule.checkMsg()
          -> simple match OR RuleLineUtils.checkRuleLines()
             -> RuleLine.checkMsg()/checkValue()
       -> MsgRepository.insert(Msg)
       -> LogsRepository.insert(Logs: pending)
       -> SendUtils.sendMsgSender()
          -> Sender.type == TYPE_BARK
          -> Gson.fromJson(Sender.jsonSetting, BarkSetting)
          -> BarkUtils.sendMsg()
             -> MsgInfo.getTitleForSend()/getContentForSend()
             -> MsgInfo.replaceTemplate()
             -> XHttp.post(BarkSetting.server)
                -> OkHttp 3.12.13 -> Bark server -> APNs -> iPhone
             -> onSuccess/onError
                -> SendUtils.updateLogs()
                   -> WorkManager.enqueue(UpdateLogsWorker)
                      -> LogsRepository -> LogsDao -> Room
                -> SendUtils.senderLogic()
                   -> optional SendLogicWorker -> next Sender
```

---

## 4. 核心类索引

| 路径 | 类 / 关键方法 | 职责 |
|---|---|---|
| `App.kt` | `App.onCreate()` | 全局初始化和后台机制总入口 |
| `core/Core.kt` | `Core` | WorkManager Configuration.Provider + 全局 Repository Service Locator |
| `service/NotificationService.kt` | `onNotificationPosted()` | 通知捕获和基础 Parser |
| `workers/SendWorker.kt` | `doWork()` | 规则入口、消息/日志落库、首次 Sender 调度 |
| `database/entity/Rule.kt` | `checkMsg()`、`checkValue()` | 简单规则 Matcher |
| `utils/RuleLine.kt` | `checkMsg()`、`checkValue()` | 多重规则单节点解析和匹配 |
| `utils/RuleLineUtils.kt` | `checkRuleLines()`、`checkRuleTree()` | 缩进式多重规则树 |
| `entity/MsgInfo.kt` | `replaceTemplate()` | 模板变量和正则替换核心 |
| `utils/SendUtils.kt` | `sendMsgSender()`、`senderLogic()`、`updateLogs()` | Sender 工厂/分派、链式策略、日志回写 |
| `utils/sender/BarkUtils.kt` | `sendMsg()` | Bark payload、加密、HTTP、结果解析 |
| `entity/setting/BarkSetting.kt` | `BarkSetting` | Bark JSON 配置模型 |
| `fragment/senders/BarkFragment.kt` | `checkSetting()`、`onClick()` | Bark 编辑、保存、测试发送 |
| `database/AppDatabase.kt` | `AppDatabase` | Room v21、实体/DAO、1->21 migration |
| `database/entity/Msg.kt` | `Msg` | 原始 SMS/Call/App 消息；App 标题存在 `sim_info`，当前无 UID |
| `database/entity/Logs.kt` | `Logs` | 每个消息-规则-Sender 的发送状态和响应 |
| `database/entity/Sender.kt` | `Sender` | 通用 Sender，具体设置存 JSON |
| `database/dao/RuleDao.kt` | `getRuleList()` | 按 type/status/SIM 读取候选规则 |
| `service/ForegroundService.kt` | `startForegroundService()` | 常驻通知、监听组件刷新、附带任务/FRP启动 |
| `receiver/BootCompletedReceiver.kt` | `onReceive()` | 开机后尝试启动 SplashActivity |
| `utils/KeepAliveUtils.kt` | `ignoreBatteryOptimization()` | 电池优化检查和系统豁免请求 |
| `fragment/SettingsFragment.kt` | 通知/电池/自启/Cactus相关方法 | 权限及 ColorOS 等厂商设置引导 |

---

## 5. 数据模型与存储

### 5.1 Room

数据库名 `sms_forwarder.db`，版本 21，`exportSchema=false`，包含：

| Entity / View | DAO | Repository | 用途 | NotifyBridge |
|---|---|---|---|---|
| `Msg` | `MsgDao` | `MsgRepository` | 原始消息；应用包名在 `from`、标题在 `sim_info`、正文在 `content` | 保留并增加明确 title/uid 字段 |
| `Logs` / `LogsDetail` | `LogsDao` | `LogsRepository` | 规则/Sender维度的待处理、成功、失败及请求响应 | 保留，收敛敏感日志 |
| `Rule` | `RuleDao` | `RuleRepository` | 匹配、模板、Sender列表/策略、免打扰 | 保留并解耦 Sender converter |
| `Sender` | `SenderDao` | `SenderRepository` | 通道类型、名称、状态和 `json_setting` | 第一版只保留 Bark 类型 |
| `Task` | `TaskDao` | `TaskRepository` | 自动任务条件/动作 | P3 |
| `Frpc` | `FrpcDao` | `FrpcRepository` | FRP配置 | P3 |

关系：`Logs.msg_id -> Msg.id`、`Logs.rule_id -> Rule.id`、`Logs.sender_id -> Sender.id` 都是级联删除；`Rule` 仍保留旧 `sender_id` 外键，同时用 `sender_list` 字符串保存多个 Sender ID。`ConvertersSenderList` 在 Room 类型转换时通过全局 `Core.sender` 再查数据库，形成数据库读取中的隐式数据库访问和高耦合。

潜在问题：删除 Rule 或 Sender 会级联删除历史 Logs，不利于审计；历史日志应保存发送时的不可变快照，而不是完全依赖当前 Rule/Sender。

### 5.2 SharedPreferences

`SharedPreference.init()` 使用包名 `cn.ppps.forwarder` 作为 preferences 文件名；Android N+ 存在 device-protected storage。`SettingUtils` 存全局开关、模板、超时/重试、Cactus、电池/自启相关设置；`HistoryUtils` 另用 `<package>.history` 保存去重时间戳。

`Sender.json_setting` 存在 Room，不在 SharedPreferences。Bark server/device key、Basic Auth、AES key/IV 均以明文 JSON 存在 `Sender` 表。

`backup_descriptor.xml` 排除的是 `forwarder_config.xml` 和 `forwarder_msg.xml`，与当前实际包名 SharedPreferences 文件不一致，可能导致含敏感配置的 preferences 被 Android Auto Backup 备份。

### 5.3 日志状态

- 0：失败。
- 1：待处理（实体默认）。
- 2：成功。
- -1：只追加请求过程，不覆盖状态。

App Notification 没有单独表；统一落在 `Msg(type="app")`，再通过 `MsgAndLogs` / `LogsAndRuleAndSender` 聚合展示。

---

## 6. Rule Engine

### 6.1 数据结构

`Rule` 的关键字段：`type`、`filed`（原拼写如此）、`check`、`value`、`senderList`、`senderLogic`、`smsTemplate`、`regexReplace`、`title`、status 和免打扰配置。

### 6.2 简单匹配

`Rule.checkMsg()` 支持：

- 全部转发：`FILED_TRANSPOND_ALL`。
- packageName：`FILED_PACKAGE_NAME` -> `MsgInfo.from`。
- UID：`FILED_UID` -> `MsgInfo.uid.toString()`。
- 通知正文：`FILED_INFORM_CONTENT` -> `MsgInfo.content`。
- 多重匹配：`FILED_MULTI_MATCH` -> `RuleLineUtils`。
- 比较符：等于、不等于、包含、不包含、开头、结尾、正则。
- `value` 内 `&&` / `||` 还会在单字段内展开；优先级是先按 `||` 分组、每组按 `&&` 全满足。

简单规则当前没有单独的通知标题字段常量/单选项。标题匹配需要使用多重规则。

### 6.3 多重匹配

`RuleLine` 支持包名、UID、通知标题、通知正文及 SMS/Call 遗留字段，并支持“是/不是”与全部比较符。`RuleLineUtils` 以行首空格构造父子/相邻节点，递归组合 AND/OR。

风险：语法依赖本地化字符串（例如“并且/或者/包含”），规则值又是单一文本 DSL；切换语言、空行、缩进错误和深层递归都需要测试。当前仓库没有 `src/test` 或 `src/androidTest` 测试。

### 6.4 UID 与 OPPO 应用分身

Android 的 Linux 应用身份由 UID 表示；同一个 packageName 在不同用户/profile或厂商分身环境中可以得到不同 UID。当前代码在 Android 10+ 读取通知来源 UID，因此主闲鱼和 OPPO 闲鱼分身可创建：

- 两者共同规则：`package_name is com.taobao.idlefish`。
- 主/分身独立规则：`uid is <真机日志中观测值>`。
- 组合规则：packageName 与 UID 同时匹配，避免误配。

但“已经支持”只能限定为首次通知匹配：

- `Msg` 不持久化 UID；重试和重新匹配构造的新 `MsgInfo.uid` 为默认 0。
- 重复消息 MD5 只包含 `type + from + content`，不含 UID 和标题；两个分身同文通知可能互相去重。
- API 29 以下不会写 UID（默认 0）。
- ColorOS 是否把分身通知交给同一 listener、实际 UID 是否稳定，必须在 OPPO Reno9 Pro 上记录验证。

### 6.5 模板系统

规则级 `smsTemplate` 优先；否则使用全局 `SettingUtils.smsTemplate`；否则生成默认模板。Bark 另有标题模板 `BarkSetting.title`、URL模板、autoCopy 模板。变量包括 packageName、应用名、标题、正文、UID、规则标题、接收/当前时间、设备名等，定义/展示映射由 `App.switchLanguage()` 初始化，替换由 `MsgInfo.replaceTemplate()` 执行。

---

## 7. Bark 实现

### 7.1 配置位置

| 配置 | 模型字段 / 生成位置 | 说明 |
|---|---|---|
| Server URL + Device Key | `BarkSetting.server` | 没有独立 device key 字段，完整 URL 直接保存 |
| group | `group` -> payload `group` | 可选 |
| icon | `icon` -> payload `icon` | UI 校验 URL |
| sound | `sound` -> payload `sound` | 可选 |
| badge | `badge` -> payload `badge` | 字符串保存 |
| url | `url` -> 模板替换后 payload `url` | 可选 |
| interruption level | `level` -> payload `level` | 默认 `active` |
| call | `call` -> payload `call` | UI switch 生成 `1/0` |
| encryption | `transformation/key/iv` | AES ECB/CBC/GCM 等 |
| title | `BarkSetting.title` -> `MsgInfo.getTitleForSend()` | Bark标题模板 |
| body | `Rule.smsTemplate` 或全局模板 -> `getContentForSend()` | 无单独 Bark body 字段 |
| copy/autoCopy | `autoCopy` 或验证码识别 | Bark 自动复制 |

UI 是 `fragment/senders/BarkFragment.kt` + `fragment_senders_bark.xml`。保存时构造 `Sender(type=TYPE_BARK, jsonSetting=Gson(BarkSetting))`，经 `SenderViewModel`/`SenderDao` 存 Room。

### 7.2 测试与真实发送

- 测试按钮：`BarkFragment.onClick(btn_test)` -> `checkSetting()` -> 构造测试 `MsgInfo` -> `BarkUtils.sendMsg(settingVo, msgInfo)`。
- 真实转发：`SendUtils.sendMsgSender()` -> `BarkUtils.sendMsg(settingVo, msgInfo, rule, senderIndex, logId, msgId)`。

两者共用同一个 Sender 实现。测试没有 logId，`SendUtils.updateLogs()` 转成 Toast；真实发送会写 Room。

### 7.3 网络、超时、重试和错误

Bark 不是 Retrofit service。XHttp2 建立请求，底层使用被 `resolutionStrategy.force` 固定的 OkHttp 3.12.13。全局超时默认 10 秒；单次 Bark 调用配置 0 次默认重试（可由设置修改）、固定/递增延迟。HTTP/解析异常走 `onError` 或外围异常处理并标失败，Bark JSON `code == 200` 才成功。

当前风险：

- `ignoreHttpsCert()` 接受不可信证书，允许中间人攻击。
- Manifest 和 network security config 允许明文 HTTP；server UI 也允许 HTTP。
- 完整 Bark URL（含 device key）、Basic Auth 用户名/密码匹配结果、请求正文和通知内容可能进入应用日志与 Room response。
- Worker 不等待异步 HTTP，进程死亡后没有 WorkManager 级可靠重试。
- 用户填写固定 IV 时，当前分支没有显式把该 IV 添加到请求参数；只有自动生成 IV 时调用 `request.params("iv", ...)`，需要与 Bark 服务端协议做回归验证。
- AES key/IV 按字符数校验但按 UTF-8 byte 构造，非 ASCII 字符可能通过 UI 长度校验后在 Cipher 初始化失败。

---

## 8. 后台运行机制与 ColorOS 风险

### 8.1 已有机制

| 机制 | 位置 | 当前行为 | 建议 |
|---|---|---|---|
| NotificationListenerService | `NotificationService.kt` | 系统绑定，断线尝试 requestRebind | P0；修正重绑并记录健康状态 |
| 前台服务 | `ForegroundService.kt` | App 启动即启动，常驻高重要性通知，START_STICKY | 第一版保留，后续拆掉 FRP/任务职责 |
| Boot receiver | `BootCompletedReceiver.kt` | BOOT/LOCKED_BOOT 后尝试启动 SplashActivity | 保留意图；改为符合系统限制的服务恢复流程 |
| WorkManager | `SendWorker` 等 | 调度发送/日志；Initializer 被 Manifest 移除，由 App 手工初始化 | 保留，修正异步生命周期 |
| Cactus | `App.kt` | 可选双进程/JobScheduler/WorkManager/1像素/静音音乐 | 暂时保留，真机 A/B 后决定最小集合 |
| 电池优化 | `KeepAliveUtils.kt`、`SettingsFragment.kt` | 检测并请求 Doze 白名单 | 保留检测和引导 |
| 自启动引导 | `SettingsFragment.startToAutoStartSetting()` | 含多个 OPPO/ColorOS Activity fallback | 保留并在 Reno9 Pro 验证 |
| 最近任务隐藏 | `MainActivity`、`SettingsFragment` | 可从 recents 隐藏 | 与保活不是同一机制；不应当作稳定性保证 |
| 通知组件 toggle | `CommonUtils.toggleNotificationListenerService()` | disable/enable 自己的 listener 组件 | 可用于恢复，需节流和状态记录 |

### 8.2 为什么 ColorOS 仍可能杀死

ColorOS 在应用未加入自启动、关联启动、后台运行/耗电白名单或最近任务锁定时，可能在熄屏、长时间闲置、内存压力、系统清理或升级后终止应用进程。前台服务能提高优先级但不是绝对豁免；NotificationListenerService 的授权也不保证厂商一直保持绑定。用户在系统设置中“强行停止”后，BootReceiver/WorkManager 通常也不能自行恢复，必须用户再次启动。

本工程还增加了自身脆弱性：

- 断线 `requestRebind()` 的 ComponentName 疑似错误。
- BootReceiver 从后台直接拉起 Activity，在 Android 10+ 背景 Activity 启动限制和 ColorOS 上可能被拦截。
- HTTP 是脱离 Worker 生命周期的异步回调，Worker 成功结束后进程可立即被回收。
- Cactus 默认为关闭；即使打开，其侵入式机制也可能增加耗电/系统限制风险。
- 前台服务承载 FRP、定时任务、应用列表、警报等大量无关职责，任一异常都可能影响核心保活。
- 没有持久化 `lastNotificationReceivedAt`、`listenerConnected`、`lastForwardSuccessAt`、最近错误等健康指标，用户只能通过“重新打开后恢复”间接判断。

### 8.3 第一版建议保留

保留 NotificationListenerService、最小前台服务、开机恢复入口、WorkManager、通知权限/电池优化/OPPO 自启动检测引导。Cactus 先保留代码和开关，不作为默认唯一方案；完成 Reno9 Pro 对照测试后再决定是否需要其双进程或 JobScheduler，优先避免一像素和静音音乐。最近任务隐藏可删除或改成纯隐私/UI选项，不能宣传为保活。

---

## 9. 第三方依赖审计

| 依赖/组 | 用途 | NotifyBridge 是否需要 | 删除风险 | 相关代码 |
|---|---|---|---|---|
| AndroidX core/activity/fragment/appcompat/material/viewBinding | 基础 Android UI | 必须保留 | 高 | 全 UI |
| WorkManager 2.8.1 / multiprocess | 发送与后台任务 | 必须保留（可后续只留 runtime-ktx） | 高 | `workers/`、Service/Receiver |
| Room 2.5.2 + Paging 3.1.1 | 规则/Sender/日志持久化和列表 | 必须保留 | 高 | `database/`、Adapters |
| Gson 2.10.1 | 配置/Worker DTO 序列化 | 必须保留或等价替换 | 高 | `Sender.jsonSetting`、Workers |
| XHttp2 + OkHttp 3.12.13 | Bark及其他HTTP | 必须保留当前版本 | 高 | `BarkUtils`、所有 Sender |
| RxJava2/RxAndroid | DAO/UI/部分服务 | 暂时保留 | 高 | Repository/UI/ForegroundService |
| XUI/XUtil/XPage/XRouter/XAOP | UI、工具、导航、注解切面 | 暂时必须保留 | 很高 | 几乎所有 Fragment/Base 类 |
| XXPermissions | 通知读取和运行时权限 | 必须保留当前实现 | 中 | Main/Settings |
| Cactus | 保活组合 | 暂时保留、真机评估 | 中高 | `App.kt`、设置页、ProGuard |
| LiveEventBus | Toast/跨组件事件/Sender链 | 暂时保留 | 高 | SendUtils、UI、ForegroundService |
| MultiLanguages | 多语言 | 暂时保留 | 中高 | App/Base/UI |
| SlidingRootNav | 现有侧栏 | P2，UI未收敛前保留 | 中 | `MainActivity` |
| SmartRefreshLayout/vLayout/Broccoli/AutoSize | 列表和视觉组件 | 暂时保留 | 中 | Adapter/布局 |
| Retrofit 2.9.0 | 部分非Bark或遗留网络 | Bark不需要，可后删 | 中 | 搜索现有 Retrofit API 后再删 |
| MQTT Paho | MQTT | 不需要 | 低到中 | MQTT/客户端配置引用 |
| `frpclib.aar` + 动态加载 | FRP | 不需要 | 很高 | App、ForegroundService、Frpc UI/DAO、ABI打包 |
| AndServer plugin/api/processor | 主动控制 Server | 不需要 | 很高 | `server/`、HttpServerService、KAPT/Gradle plugin |
| Jakarta Mail/Activation | Email Sender | 不需要 | 中高 | EmailUtils/EmailFragment |
| BouncyCastle/PGPainless/OpenPGP API | Email加密/签名 | 不需要 | 中高 | `utils/mail/`、Manifest queries |
| Location library | GPS/位置条件 | 不需要 | 中 | LocationService/Utils/Workers |
| CronDroid/Cron parser | 自动任务 | 不需要 | 中高 | Task/Cron scheduler |
| AgentWeb/RichText/MarkdownView/CodeView | Web/说明/配置编辑 | NotifyBridge核心不需要 | 中 | webview/About/Logcat/任务UI |
| Umeng SDK | 统计 | 个人项目不需要，优先评估移除 | 中 | `UMengInit`、BuildConfig |
| img-optimizer / Booster | 构建优化 | 先保留配置；核心运行不需要 | 中高（构建期） | 根 Gradle/App Gradle |
| FRP native ABI splits | 多ABI APK | NotifyBridge不需要 native 后可简化 | 高（当前） | `app/build.gradle` |

高耦合依赖的删除顺序必须遵循“入口/UI -> 业务调用 -> Entity/DAO/Worker -> Manifest/资源 -> 依赖/插件/ProGuard”。直接先删依赖会造成成百上千个编译错误，尤其是 X 系列、AndServer、FRP、Room 和自动任务。

---

## 10. 重构风险分级

### P0：绝对不能先动

- `NotificationService` 及 Manifest listener 声明。
- `MsgInfo` 现有字段语义和 Gson Worker 序列化。
- `SendWorker` / `SendLogicWorker` / `UpdateLogsWorker`。
- `Rule`、`RuleLine`、`RuleLineUtils`、Rule DAO/Repository。
- `Sender` 及 `ConvertersSenderList`。
- `SendUtils` Sender 分派和日志状态机。
- `BarkUtils`、`BarkSetting`、Bark UI/保存流程。
- Room v21 schema、1->21 migrations、Msg/Logs/Rule/Sender 外键。
- WorkManager 初始化、前台服务与通知监听授权流程。
- XHttp2/OkHttp/Gson/Room/WorkManager/XPage/XRouter 等高耦合依赖。

### P1：NotifyBridge 核心

- 通知 Parser DTO 语义化（packageName/title/body/uid/postTime）。
- UID 持久化、日志展示和重试保持。
- 可测试 Rule Engine 和 Template Engine 边界。
- BarkProvider 的同步/协程结果模型、证书校验、脱敏日志。
- Runtime Health：权限、listener连接、前台服务、电池优化、自启动引导、最后收到/转发时间。
- OPPO Reno9 Pro 生命周期与分身测试。

### P2：可以先隐藏

- 主界面侧栏中的 Task、Server、Client、FRP、App Web/About扩展入口。
- Sender 列表中除 Bark 之外的创建入口。
- SMS/电话/定位/蓝牙/远程控制相关设置开关。
- 非核心帮助/更新/统计入口。

隐藏只改导航可见性，不先删类、资源、数据库表或依赖。

### P3：未来可以删除

短信、电话、通话记录、联系人、GPS、蓝牙自动任务、Server/Client、Socket、FRP、MQTT、Email、Telegram、钉钉、企业微信、飞书、PushPlus、Server酱、Gotify、手机短信发送、WOL、自动任务和远程控制。Umeng、WebView/Markdown/更新框架在个人项目不需要时也可删除。

---

## 11. 功能裁剪表

| 功能 | 当前入口/实现 | Day 1-2 | 最终 |
|---|---|---|---|
| APP通知监听 | NotificationService/Settings | 保留 | 保留 |
| 包名/UID/内容/标题规则 | Rule + RuleLine | 保留并补测试 | 保留，统一模型 |
| Bark | BarkFragment/BarkUtils | 保留 | 唯一 Provider |
| 模板 | MsgInfo/Rule/BarkSetting | 保留 | 独立 Template Engine |
| 转发日志 | Msg/Logs/LogsFragment | 保留 | 保留并脱敏/加UID |
| 前台服务/开机/电池 | Foreground/App/Receiver/Settings | 保留 | Runtime Health |
| Cactus | App/Settings | 代码保留、默认策略真机决定 | 视实验保留最小机制 |
| SMS/Call | Receivers/Settings/Rule字段 | 隐藏 | 删除 |
| 非Bark Sender | Senders UI/SendUtils/utils/sender | 隐藏 | 删除 |
| Server/Client/FRP/MQTT | 侧栏/Service/server/DAO/native | 隐藏 | 删除 |
| Tasks/Cron/条件动作 | Task UI/Worker/entity | 隐藏 | 删除 |
| Location/Bluetooth/Contacts | Service/Receiver/Utils | 隐藏 | 删除 |
| Web/About/Update/Analytics | UI/SDK init | 暂留 | 按个人项目需要删除 |

第一批最安全对象是“导航入口和创建入口的可见性”，而不是源码/资源/依赖删除。具体是 MainActivity 侧栏的 Server、Client、FRP、Tasks 入口，以及 Senders 页面除 Bark 外的新增入口。必须在构建基线和 UI 冒烟测试后执行。

---

## 12. NotifyBridge 目标架构（渐进式）

不新建多模块、不引入新的 DI/网络/数据库框架；先在当前 `:app` 内用窄接口包住旧代码。

```text
Android NotificationListenerService
        |
        v
Notification Capture
  NotificationService: 只负责生命周期和 StatusBarNotification 输入
        |
        v
Notification Parser
  ForwardNotification(packageName, sourceUid, title, body, postedAt, key)
        |
        v
Rule Engine
  RuleMatcher + persisted Rule
        |
        v
Template Engine
  TemplateRenderer(ForwardNotification, Rule)
        |
        v
Push Provider
  PushProvider.send(PushRequest): PushResult
        |
        +--> BarkProvider（复用并逐步替代 BarkUtils 内部实现）
        |
        v
Forwarding Log
  message snapshot + rule snapshot + provider + status + sanitized error

Runtime Health
  notificationAccessGranted
  listenerConnected / lastListenerConnectedAt
  foregroundServiceRunning
  batteryOptimizationIgnored
  bootStartConfigured/guideCompleted
  lastNotificationReceivedAt
  lastForwardAttemptAt / lastForwardSuccessAt / lastError
```

渐进迁移方式：

1. 先增加纯 Kotlin DTO/接口和 characterization tests，不改变现有入口。
2. `NotificationService` 仍构造旧 `MsgInfo`，同时通过 adapter 构造新 DTO。
3. 先把 `Rule.checkMsg()` 包进 `RuleMatcher`，不复制规则实现。
4. 先把 `MsgInfo.replaceTemplate()` 包进 `TemplateRenderer`，测试稳定后再移动代码。
5. 把 `BarkUtils` 的 callback 封装成可等待的 `PushResult`，再让 Worker 只有收到结果才完成。
6. 新日志字段通过 Room migration 添加，绝不 destructive migration。
7. 非核心模块先隐藏，待测试覆盖和 Release 可回滚后再物理删除。

---

## 13. 高风险区域、技术债、Bug 与隐私问题

### 核心可靠性

1. `NotificationService.onListenerDisconnected()` 使用 `ComponentName(this, NotificationListenerService::class.java)`；应验证并很可能改为项目 `NotificationService::class.java`。
2. `SendWorker` 不等待 XHttp 异步回调就返回成功，WorkManager 无法保证请求/日志完成；也没有网络 Constraint 或 Worker backoff。
3. UID 未进入 `Msg`，重试/重新匹配 UID 为 0；去重键不含 UID/标题，分身之间可互相吞消息。
4. BootReceiver 直接从后台启动 SplashActivity，Android 10+/ColorOS 可能拦截。
5. 手工 `WorkManager.initialize(Configuration.Builder().build())` 与 `App/Core` 提供的自定义 `Configuration.Provider` 配置不一致；需确认期望进程/执行器实际上是否生效。
6. ForegroundService 是“上帝服务”，把保活、FRP、Cron、应用列表、警报混在一起。
7. `GlobalScope` 和 `observeForever` 存在生命周期泄漏；服务停止时部分 observer 未明确 remove。
8. `AppDatabase.allowMainThreadQueries()` 允许数据库阻塞 UI；`ConvertersSenderList` 又在转换时查数据库。
9. Repository/DAO 大量同步调用和全局 `Core`，难以测试并可能产生并发时序问题。
10. 仓库没有 Android/Kotlin 测试；规则 DSL、模板、数据库 migration 和 Bark payload 均无自动保护。

### 规则和数据

11. 字段名 `filed` 是历史拼写；直接改名会破坏 schema/JSON，必须用兼容迁移。
12. 通知标题存 `simInfo`，简单规则又没有标题字段，语义混乱。
13. Rule 同时保存遗留 `sender_id` 外键和 `sender_list` 字符串；多 Sender 关系没有正规关联表。
14. 删除 Rule/Sender 会级联删除历史 Logs，审计记录不稳定。
15. 日志记录的是当前 Rule/Sender 关系而非发送时完整快照。
16. `UpdateLogsWorker` 用 `Thread.sleep(100)` 规避日志更新时序，是竞态的信号。
17. `switchExcludeFromRecents()` 无论开关值如何都执行 `setExcludeFromRecents(true)`，关闭开关不会恢复。

### 安全与隐私

18. Bark `ignoreHttpsCert()` + 全局允许 cleartext HTTP，可能泄露通知和 device key。
19. `BarkUtils`/`LoggingInterceptor` 可能记录完整 URL、Basic Auth 凭据、通知标题/正文、请求 body；release 的 PARAM 级别仍记录参数。
20. Bark/Email/Webhook 等密钥明文存在 Room；SharedPreferences 也未加密。
21. Auto Backup 排除的 SharedPreferences 文件名与实际文件不一致，敏感配置可能进入云备份。
22. Manifest 请求 QUERY_ALL_PACKAGES、短信、通话记录、联系人、定位、存储、安装包等大量高敏权限；NotifyBridge 裁剪后应最小化。
23. 多个 Activity/Receiver/Service `exported=true`，部分没有权限保护，需逐项收敛攻击面。
24. 友盟统计与通知桥个人项目目标无关，需评估数据收集、隐私声明和移除。
25. 自定义异常处理将 crash 写入 cache 文件但只写 throwable 字符串，不写完整 stack trace，同时可能包含敏感异常信息。
26. Bark 固定 IV 不一定随请求发送；加密 key/IV 使用字符长度而不是 byte 长度校验。
27. Manifest 中 `android.permission.CANCEL_NOTIFICATIONS ` 末尾有空格，权限名无效；同时若只是 listener 自己取消通知，无需这样声明。

---

## 14. Day 1 - Day 5 开发计划

### Day 1：冻结基线 + 核心稳定性最小修复

1. 安装/配置 JDK 11、Android SDK 33、Build Tools 33.0.1 和 keystore；原样跑通 `gradlew.bat assembleDebug`，保存 APK、构建日志、commit ID 和 SHA-256。
2. 在 OPPO Reno9 Pro 建立现状真机基线：普通闲鱼/分身 UID、前后台/熄屏/重启、成功/失败日志。
3. 增加首批纯单元 characterization tests：包名/UID/标题/正文/多重规则、模板变量、Bark payload。
4. 第一处实际业务代码修改：修正 listener rebind 的 ComponentName，并增加 listener connected/disconnected/last notification 时间记录。该改动小而直接关联“重新打开 APP 才恢复”。

### Day 2：新入口与健康页骨架

- 用 adapter 引入 `ForwardNotification`，不一次替换 `MsgInfo`。
- Runtime Health 展示通知读取权限、监听连接、前台服务、电池优化、最后收到/成功/错误时间。
- 主导航只显示 NotifyBridge 需要的日志、规则、Bark、设置/健康；其余只隐藏。

### Day 3：UID 与日志正确性

- Room migration 新增通知 UID 和明确 title 字段；旧数据默认值兼容。
- 去重键加入 source UID 和必要通知身份；验证两个闲鱼实例不互相去重。
- 重试/重新匹配保留 UID、标题和原始时间。
- 日志敏感字段脱敏；不记录 Bark key/Basic Auth/完整 body。

### Day 4：BarkProvider 可靠发送

- 用可等待的 coroutine/suspend 或同步 Worker 内调用封装现有 XHttp/OkHttp，让 Worker 在获得结果后才结束。
- 添加网络 Constraint、明确 retry/backoff、错误分类（网络/HTTP/Bark业务/解析/加密）。
- 移除忽略证书的默认行为；如必须支持自签名服务器，做显式高风险开关而非全局绕过。
- 测试发送与真实发送继续共用 Provider。

### Day 5：真机耐久和首个 NotifyBridge Release 候选

- OPPO Reno9 Pro 8-24 小时熄屏/后台/网络切换/重启/清理测试。
- 对照 Cactus 开/关、电池豁免、自启动、最近任务锁定组合，记录功耗与丢消息率。
- 确认核心链路稳定后开始物理删除第一批孤立模块；每组删除后构建和真机冒烟。
- 生成 changelog、签名 APK、校验和、回滚说明；不沿用上游未授权的发布密钥。

---

## 15. Build 验证流程

### 15.1 当前要求

- Windows x64。
- JDK 11（上游 CI 的已知基线；AGP 7.2.2 不用升级）。
- Android SDK Platform 33。
- Android SDK Build-Tools 33.0.1。
- 可访问 Google、Maven Central、JitPack、Sonatype 以及项目配置仓库；XUI 是 SNAPSHOT，首次解析尤其依赖网络。
- `local.properties` 指向 SDK，例如 `sdk.dir=C:\\Users\\<user>\\AppData\\Local\\Android\\Sdk`。
- `keystore/keystore.properties` 与其引用的 keystore。当前 Gradle 同时重写 release/debug signing，且 `isNeedPackage=true` 时 Debug 明确使用 release signing config；不能假设自动使用默认 debug keystore。
- 建议至少 16 GB RAM；项目给 Gradle daemon 配置了 `-Xmx16g`，若机器内存不足应先评估本机参数，而不是升级构建系统。
- 不要求单独 NDK；ABI 由预编译 FRP AAR 提供。

### 15.2 本机实测状态

| 检查 | 结果 |
|---|---|
| `java -version` / `javac -version` | 命令不存在 |
| `JAVA_HOME` | 未设置 |
| `ANDROID_HOME` / `ANDROID_SDK_ROOT` | 未设置 |
| 常见路径 Android SDK | 未发现 |
| `local.properties` | 不存在 |
| `keystore/keystore.properties` | 不存在 |
| `gradlew.bat --version` | 失败：找不到 Java/JAVA_HOME |
| `gradlew.bat assembleDebug` | 当前不可直接执行；会在同一 Java 前置条件停止 |
| 现成 APK | 未发现 |

### 15.3 最稳的首次构建步骤

1. 安装带 JDK 11 的 Android Studio 版本或独立 Zulu/Temurin JDK 11；仅配置环境，不改仓库版本。
2. 用 SDK Manager 安装 Platform 33、Build-Tools 33.0.1、platform-tools。
3. 创建不提交 Git 的 `local.properties`。
4. 准备个人 debug keystore 和 `keystore.properties`；不要请求/复用上游 release 私钥。若构建脚本不接受独立 debug key，Day 0.5 只做最小签名配置修复并单独提交，但本轮不改。
5. 先运行 `gradlew.bat --version`，确认 JVM 是 11。
6. 再运行 `gradlew.bat :app:dependencies --configuration debugRuntimeClasspath`，确认依赖可解析。
7. 运行 `gradlew.bat assembleDebug --stacktrace`。当前 Debug 同样 minify/shrink，首次构建会包含 R8，不能把它等同于普通未混淆 debug。
8. 检查 `build/app/outputs/apk/debug/` 下 universal 和四 ABI APK、`output-metadata.json`、mapping/usage 输出。
9. 使用 `adb install -r` 安装 universal 或 arm64-v8a APK，记录 SHA-256、commit 和完整日志。
10. 再做一次 `gradlew.bat assembleDebug --offline`（依赖已缓存后）验证可复现性。

构建失败时先按顺序分类：JDK -> SDK/build-tools -> keystore -> 仓库/SNAPSHOT依赖 -> KAPT/XRouter/XAOP -> R8/ProGuard -> 源码。禁止用“升级到最新版”作为首要解法。

---

## 16. 真机测试流程（OPPO Reno9 Pro）

### 16.1 准备

1. 安装签名稳定的 Debug APK；记录 ColorOS/Android 版本、APK SHA-256。
2. 开启通知读取权限和 NotifyBridge APP 通知权限。
3. ColorOS 中设为允许自启动、关联启动、后台运行；关闭电池优化；将最近任务锁定状态单独记录。
4. 配置 Bark 并点击测试；确认 iPhone 收到且 Android 日志为成功。
5. 建立包名规则 `com.taobao.idlefish`，分别触发普通闲鱼和分身通知，记录 packageName、UID、title、body。

### 16.2 UID 用例

| 用例 | 期望 |
|---|---|
| 仅 packageName 规则 | 主应用和分身都转发 |
| packageName + 主应用 UID | 只转发主应用 |
| packageName + 分身 UID | 只转发分身 |
| 两个 UID 独立模板 | iPhone 能分辨来源 |
| 两个实例同正文、开启去重 | 两条都应保留（Day 3 修复后） |
| 对失败日志点击重试 | 保留原 UID/标题并成功（Day 3 修复后） |

### 16.3 生命周期用例

- 前台、切后台、熄屏 5/30/120 分钟。
- Wi-Fi/蜂窝/无网后恢复；Bark server 5xx/超时。
- 清理最近任务（锁定/未锁定两组）。
- 系统重启、用户解锁前后、APP升级覆盖安装。
- NotificationListenerService 被系统断开后的自动重绑。
- ColorOS 一键清理与“强行停止”分别记录；强行停止应明确提示需要用户重新打开。
- Cactus 开/关、电池优化开/关四组对照，至少 8 小时。

每条通知记录：source package/UID、系统 post time、listener receive time、Worker start/end、HTTP start/end、Bark结果、iPhone到达时间、前台服务/电池状态。目标是区分“系统没交付通知”“规则丢弃”“网络失败”“进程死亡”“Bark/APNs 延迟”。

---

## 17. 后续 GitHub Release 计划

1. Day 0 打标签/分支记录上游基线 commit，不发布 APK。
2. `0.1.0-alpha1`：只隐藏非核心入口，核心行为不变；附已知问题和 OPPO测试矩阵。
3. `0.1.0-alpha2`：UID持久化、健康状态、可靠 Bark Worker、隐私脱敏。
4. `0.1.0-beta1`：开始物理删除已验证无引用的 P3 模块和高敏权限。
5. `1.0.0`：只保留 Notification -> Bark、规则、模板、日志、Runtime Health；完成 24 小时 Reno9 Pro 测试。

每个 Release：

- 使用 NotifyBridge 自己的 keystore，并离线备份；绝不依赖上游私有 keystore。
- 上传 universal/arm64-v8a APK（移除 native 后再考虑取消 ABI 分包）。
- 附 SHA-256、commit ID、构建环境版本、权限清单、数据库 migration 版本。
- Changelog 明确数据迁移、配置兼容、已知 ColorOS 限制和回滚方法。
- Release 构建前执行单元测试、Room migration 测试、`assembleDebug`、`assembleRelease`、R8安装冒烟和 OPPO 核心用例。

---

## 18. Day 1 的第一件事

第一件事不是删除功能，也不是改 UI：先用 JDK 11 + SDK 33 + Build Tools 33.0.1 + 个人 keystore 在当前 commit 上产出可安装、可重复的 Debug APK，并在 OPPO Reno9 Pro 记录普通闲鱼/分身的 packageName 与 UID 基线。

基线通过后的第一处业务代码修改，应是修正 `NotificationService.onListenerDisconnected()` 的 rebind 目标，并同时加最小运行健康记录。它直接对应“长时间后不再转发、重新打开才恢复”的核心故障，而且变更面比裁剪任何模块都小。
