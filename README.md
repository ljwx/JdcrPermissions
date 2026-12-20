# JdcrPermissions

新项目引入 `com.github.ljwx.JdcrPermissions:permissions`。Android 保留 `jdcrlog` 的权限诊断，见[如何核对申请和回调](docs/使用指南.md#可选日志)。

Android 和 iOS 的 Kotlin Multiplatform 权限库。共享业务代码调用 `PermissionClient`，按能力查询或申请权限，界面自行决定是否解释、降级或引导到设置。Android 兼容原有 `JdcrPermission.with(...)` 链式接口。

[文档导航](docs/文档导航.md) · [使用指南](docs/使用指南.md) · [架构设计与演进](docs/架构设计与演进.md) · [离线开发百科](docs/开发百科.html)

下载后用浏览器打开 `docs/开发百科.html`，可离线搜索正文和代码、放大流程图。

## 本地集成版

[使用指南](docs/使用指南.md) 给出 `2026.12.20.1` 的最小依赖。应用只需要已发布的项目 Maven 目录。 从源码运行本仓库示例时，默认查找同级 `JdcrDependencies/sdk-repo`，也可用 `-PjdcrRepo=/绝对路径/sdk-repo` 指定。
