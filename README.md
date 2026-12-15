# JdcrPermissions

Android 和 iOS 的 Kotlin Multiplatform 权限库。共享业务代码调用 `PermissionClient`，按能力查询或申请权限，界面自行决定是否解释、降级或引导到设置。Android 兼容原有 `JdcrPermission.with(...)` 链式接口。

| 需要了解 | 文档 |
| --- | --- |
| 旧流程、设计选择、生命周期和扩展位置 | [架构设计与演进](docs/架构设计与演进.md) |
| KMP 接入、平台声明、Android 迁移与示例 | [使用指南](docs/使用指南.md) |
| 自动测试、发布检查和真机验收 | [维护与验证](docs/维护与验证.md) |

[Android 示例应用](app/src/main/java/com/jdcr/jdcrpermissioncommon/MainActivity.kt) 同时演示共享相机申请、请求前说明、设置返回复查和 Android 原生权限组合。运行时只申请宿主明确选择的能力。

[升级与行为变更](docs/升级与行为变更.md) · [自测与覆盖清单](docs/自测与覆盖清单.md)
