# NotifyBridge

[English](README_en.md) · [更新记录](CHANGELOG.md) · [许可证](LICENSE)

NotifyBridge 是一个 Android 通知桥接工具：它读取你授权的 Android 通知，按转发规则发送到 Bark，让你可在 iPhone 或其他安装 Bark 的 Apple 设备上接收通知。

NotifyBridge 专注于“Android 通知 → Bark”这一条链路，不把它包装成通用消息平台。Bark App 及其接收设备需要由你自行准备和配置。

## 核心功能

- 将 Android 通知转发到 Bark
- 按应用创建通知转发规则
- 支持按包名与 UID 选择“此应用的所有实例”或“仅当前应用实例”，适用于应用分身等场景
- 管理多个 Bark destination（接收设备）
- 将默认通知整理为适合日常阅读的标题与正文
- 支持高级自定义通知模板
- 提供转发日志、后台运行状态和电池优化检查
- 普通日志会脱敏 Bark Device Key、完整 URL 与 Basic Auth；不会记录 HTTP body 或通知正文作为技术调试内容

## 快速开始

1. 安装 NotifyBridge。
2. 在首页或“运行状态”中开启**通知读取**权限。
3. 打开 **Bark**，选择“配置 Bark”。
4. 填写名称和完整推送地址，然后点击**测试通知**。
5. 确认 iPhone / Apple 设备上的 Bark 已收到真实测试推送。
6. 打开 **规则**，选择“添加规则”。
7. 选择需要监听的 Android 应用，并按需要选择应用实例范围。
8. 选择要发送到的 Bark destination，保存并启用规则。
9. 让该 Android 应用产生一条真实通知。
10. 在 **Logs** 中确认转发状态。

如果通知无法稳定送达，请同时检查：通知读取权限、规则是否启用、Bark destination 是否启用、系统后台限制和电池优化设置。

## 默认通知展示

未设置自定义模板时，NotifyBridge 会整理 Android 原始通知，以便在 Bark 中直接阅读：

```text
微信｜张三

今晚几点吃饭？
```

默认展示不会包含 UID、packageName、JSON、内部字段名、Bark Device Key 或其他技术调试字段。已有自定义模板仍然优先，并继续可以使用高级模板变量。

## 应用实例与 UID

部分 Android 系统可以同时运行同一应用的多个实例，例如应用分身。创建规则时可选择：

- **此应用的所有实例**：该应用的全部实例都匹配此规则。
- **仅当前应用实例**：仅匹配从应用选择器中选定的实例。

后者会使用系统提供的应用实例标识（UID）完成匹配；你通常不需要手动填写技术字段。

## 隐私与安全

- Bark Device Key 不会进入普通日志；完整 Bark URL 会脱敏。
- Basic Auth、HTTP request body 和通知正文不会作为技术调试日志输出。
- HTTPS 不使用 trust-all 证书策略。
- HTTP 仅用于兼容自建 Bark 服务；推荐优先使用 HTTPS。
- NotifyBridge 需要通知读取权限才能工作。请只在你信任的设备和 Bark 服务上使用，并按自己的隐私要求评估通知内容。

## 平台与验证

NotifyBridge 当前主要面向 Android，Bark 作为 Apple 设备上的接收端。

本版本已在 OPPO / ColorOS 真机环境完成最终验收；这不代表所有 Android 设备、系统版本或第三方 ROM 均已逐一验证。

## 构建信息

当前版本：**NotifyBridge 3.5.0**

- 23 个 JVM tests 已通过
- `clean assembleDebug` 已通过
- 已生成 arm64-v8a debug APK

Debug APK 用于测试和验收，不等同于正式 Release 包。

## 开源来源与许可证

NotifyBridge 基于 [SmsForwarder](https://github.com/pppscn/SmsForwarder) 开源项目进行重构。感谢 PPPSCN 及原项目贡献者；本项目不应被描述为从零开发。

原项目的真实来源、版权与 [BSD 2-Clause License](LICENSE) 均予以保留。使用、分发或修改时，请遵守许可证条款，并自行判断适用法律与使用风险。

### 原项目致谢

上游项目 README 中列出的以下开源项目与支持亦予以保留致谢：

- [TranspondSms](https://github.com/xiaoyuanhost/TranspondSms)、[XUI](https://github.com/xuexiangjys/XUI)、[XUpdate](https://github.com/xuexiangjys/XUpdate)、[XXPermissions](https://github.com/getActivity/XXPermissions)
- [frpc_android](https://github.com/mainfunx/frpc_android)、[Cactus](https://github.com/gyf-dev/Cactus)、[AndServer](https://github.com/yanzhenjie/AndServer)、[Location](https://github.com/jenly1314/Location)
- [kmnkt](https://gitee.com/xuankaicat/kmnkt) 与 [JetBrains Open Source Support](https://jb.gg/OpenSourceSupport)

## 相关文档

- [NotifyBridge 产品化更新记录](CHANGELOG.md)
- [历史架构审计与重构计划](REFACTOR_PLAN.md)
- [上游 SmsForwarder 项目](https://github.com/pppscn/SmsForwarder)
