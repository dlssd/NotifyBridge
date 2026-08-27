# NotifyBridge

[中文说明](README.md) · [Changelog](CHANGELOG.md) · [License](LICENSE)

NotifyBridge is an Android notification bridge. It reads Android notifications that you authorize, applies forwarding rules, and sends them to Bark so they can be received on an iPhone or another Apple device with Bark installed.

NotifyBridge focuses on the Android notification → Bark path. You need to prepare Bark and its receiving device yourself.

## Highlights

- Forward Android notifications to Bark
- Create forwarding rules per app
- Choose all app instances or one app instance by package and UID, including cloned-app scenarios
- Manage multiple Bark destinations
- Normalize default notification titles and bodies for daily reading
- Keep advanced custom notification templates
- Review forwarding logs, runtime status, and battery-optimization status
- Redact Bark Device Keys, complete URLs, and Basic Auth from ordinary logs

## Quick start

1. Install NotifyBridge.
2. Enable notification access from Home or Runtime Status.
3. Open **Bark** and choose **Configure Bark**.
4. Enter a name and complete push URL, then tap **Test notification**.
5. Confirm that Bark receives the real test notification on your Apple device.
6. Open **Rules** and choose **Add rule**.
7. Select the Android app to listen to and, if needed, its instance scope.
8. Select a Bark destination, save, and enable the rule.
9. Generate a real notification from the Android app.
10. Check **Logs** for the forwarding result.

## Default notification display

Without a custom template, NotifyBridge turns an Android notification into a readable Bark notification:

```text
WeChat｜Alice

What time should we have dinner?
```

UIDs, package names, JSON, internal field labels, and Device Keys are not shown by default. Existing custom templates still take priority.

## App instances and UID

- **All instances of this app** matches every instance of the chosen app.
- **Only this app instance** matches the instance selected from the app picker.

The latter uses the system-provided UID internally. Most users do not need to enter technical values manually.

## Privacy and security

- Device Keys are not written to ordinary logs; complete Bark URLs are redacted.
- Basic Auth, HTTP request bodies, and notification bodies are not emitted as technical debug logs.
- HTTPS does not use a trust-all certificate policy.
- HTTP remains available only for compatibility with self-hosted Bark services. HTTPS is recommended.

NotifyBridge needs notification access to work. Use it only with devices and Bark services you trust.

## Platform and build status

NotifyBridge currently targets Android, with Bark as the receiving endpoint. It has completed final testing on an OPPO / ColorOS device; this does not claim validation for every Android device or ROM.

Current version: **NotifyBridge 3.5.0**

- 23 JVM tests passed
- `clean assembleDebug` passed
- arm64-v8a debug APK generated

The debug APK is for testing and acceptance, not a formal release package.

## Open source and attribution

NotifyBridge is a focused refactor based on the open-source [SmsForwarder](https://github.com/pppscn/SmsForwarder) project. Thanks to PPPSCN and all upstream contributors. It must not be represented as a project built from scratch.

The upstream origin, copyright, and [BSD 2-Clause License](LICENSE) are retained. Please follow the license terms and assess the legal and operational risks for your own use.

### Upstream acknowledgements

The following projects and support, credited in the upstream README, are also retained here:

- [TranspondSms](https://github.com/xiaoyuanhost/TranspondSms), [XUI](https://github.com/xuexiangjys/XUI), [XUpdate](https://github.com/xuexiangjys/XUpdate), and [XXPermissions](https://github.com/getActivity/XXPermissions)
- [frpc_android](https://github.com/mainfunx/frpc_android), [Cactus](https://github.com/gyf-dev/Cactus), [AndServer](https://github.com/yanzhenjie/AndServer), and [Location](https://github.com/jenly1314/Location)
- [kmnkt](https://gitee.com/xuankaicat/kmnkt) and [JetBrains Open Source Support](https://jb.gg/OpenSourceSupport)

## Further reading

- [NotifyBridge changelog](CHANGELOG.md)
- [Historical architecture audit and refactor plan](REFACTOR_PLAN.md)
- [Upstream SmsForwarder project](https://github.com/pppscn/SmsForwarder)
