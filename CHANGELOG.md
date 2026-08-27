# 更新记录

本文件记录 NotifyBridge 产品化阶段的重要变化，不替代 Git 提交历史。

## NotifyBridge 3.5.0

- 建立 NotifyBridge 独立 Android 产品身份，并清理与当前产品定位无关的 legacy 功能入口。
- 保留 Android Notification → Bark 核心桥接链路。
- 修复 NotificationListener reconnect，完善 UID 与应用实例支持，并支持应用分身规则。
- 收口 Bark HTTP 与 Worker 生命周期语义，修复 Logs 最终状态展示。
- 对日志与敏感信息进行脱敏，移除 HTTPS trust-all 行为。
- 增加首页运行状态、电池优化检查与后台状态引导。
- 完成 Rules / Add Rule 与 Bark / Add Bark 的产品化界面。
- 整理默认 Bark 通知展示；默认不显示 UID、包名、JSON 等技术字段，自定义模板仍优先。
- 建立 NotifyBridge 新品牌 Logo，并统一 Adaptive Icon、splash 与 About 页面视觉。
- 完成 Day 5.4 UI 最终收尾。
- 23 个 JVM tests 全部通过；`clean assembleDebug` 通过。
- 已完成 OPPO / ColorOS 真机最终验收。

## 开源来源

NotifyBridge 基于 [SmsForwarder](https://github.com/pppscn/SmsForwarder) 开源项目进行重构。原项目 attribution 与 [BSD 2-Clause License](LICENSE) 保留不变。
