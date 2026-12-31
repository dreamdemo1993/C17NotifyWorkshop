# C17NotifyWorkshop（C17通知工坊）

> **⚠️ v1.0 为破坏性更新**
>
> 包名、Kotlin namespace 与 Xposed 入口已从 `com.c17.notify.replace` 统一改为 `com.c17.notify.workshop` / `com.c17.notify.workshop.hook.ModuleMain_YukiHookXposedInit`。
>
> 新版本不会覆盖旧版，也不会继承旧版的规则、映射、主题设置或 LSPosed 作用域授权。请先停用/卸载旧模块，安装新版后在 LSPosed 中重新勾选作用域并重启设备；文本流体云映射需要重新添加，规则库重新同步一次即可。完整说明见 [v1.0 更新日志](release-notes/v1.0.md)。

本仓库为自用改动线，用于个人设备。

## 命名

| 项目 | 值 |
| --- | --- |
| 项目 / 英文名 | `C17NotifyWorkshop` |
| 当前版本 | `v3.0.1`（versionCode `2026122902`） |
| 桌面显示名 | `C17通知工坊` |
| 应用 ID | `com.c17.notify.workshop` |
| Kotlin namespace / 入口包名 | `com.c17.notify.workshop` |
| Xposed 入口（注解声明） | `com.c17.notify.workshop.hook.ModuleMain` |
| Xposed 入口（KSP 生成） | `com.c17.notify.workshop.hook.ModuleMain_YukiHookXposedInit` |
| 日志 TAG / 线程名 | `C17NotifyWorkshop` |
| 日常 CI 产物名 | `C17NotifyWorkshop-<version>-<shortSHA>.apk` |

## 上游来源

- [fankes/ColorOSNotifyIcon](https://github.com/fankes/ColorOSNotifyIcon)：原项目，版权归 Fankes Studio 所有
- [Mangi-11/Glyph](https://github.com/Mangi-11/Glyph)：基于原项目，使用 YukiHook 和 KavaRef 重写 Hook 层、用 Miuix 重写 UI；本仓库通过 robojamu/Glyph 延续这一实现。

## 技术栈

- Hook 框架：YukiHook 1.5.0（`yukihook-runtime-libxposed`，libxposed API 102 底座）
- 反射：KavaRef 1.1.1
- 模块入口与 `module.prop` / `scope.list` / `java_init.list` 由 KSP 在编译期生成，不再手写 `META-INF/xposed` 资源
- UI：Jetpack Compose + Miuix 0.9.5-rc06
- 构建：Temurin 21、Android SDK 37.2、Build Tools 36.0.0，使用仓库 Gradle Wrapper。minSdk 29 是安装下限，不代表所有系统均受支持。
- [robojamu/Glyph](https://github.com/robojamu/Glyph)：基于该项目，把状态栏图标改为规则图标、下拉栏使用主题图标，并加入锁屏与锁屏岛图标替换；本仓库以该分支最新 release `3.4.5-cn` 为源码基线。
- [Android Notification Icon Project](https://github.com/BetterAndroid/android-notification-icon-project)：通知图标规则库，规则由该项目维护

## 说明

- 本仓库与上述项目无隶属关系，非官方发布。
- 上游仓库不负责本仓库的改动；相关问题与改动记录留在本仓库。
- 构建使用仓库内附带的公共开发证书（非生产密钥），任何人可用同一证书重新签名，不作官方发布使用。
- 本仓库以 `robojamu/Glyph` 的最新 release `3.4.5-cn` 为源码基线重建（该版本自身基于 `Mangi-11/Glyph`）；改动明细与日期见 git 提交记录。
- 应用 ID、Kotlin namespace 与 Xposed 入口统一为 `com.c17.notify.workshop` / `com.c17.notify.workshop.hook.ModuleMain`。与原项目 `ColorOSNotifyIcon` 的 `com.fankes.coloros.notify` 完全分离；从旧版 `com.c17.notify.replace` 升级时属于新包，不会继承旧版数据或覆盖旧版。

## 规则来源

沿用 [Android Notification Icon Project (ANIP)](https://github.com/BetterAndroid/android-notification-icon-project) 规则仓库：

- [Android Notification Icon Project](https://github.com/BetterAndroid/android-notification-icon-project)
- [ColorOS 规则清单](https://raw.githubusercontent.com/BetterAndroid/android-notification-icon-project/main/icons/system/coloros/manifest.json)
- [游戏规则清单](https://raw.githubusercontent.com/BetterAndroid/android-notification-icon-project/main/icons/game/manifest.json)
- [APP 规则清单](https://raw.githubusercontent.com/BetterAndroid/android-notification-icon-project/main/icons/app/manifest.json)

同步时按 ColorOS → 游戏 → APP 合并。同一包名出现多次的，以后者为准。别名共用一次图标下载。确认缺图的项会跳过；传输失败或超过整库限制时停止更新，保留原本的规则库。下载成功与框架应用成功是两个独立状态。

## 更新

App 内「关于 → 检查更新」读取本仓库的 Releases。

规则图标单独同步：首页「更新规则」按钮拉取ANIP清单，无后台自动同步；补充规则应向 ANIP 提交。

完整更新记录见 [CHANGELOG.md](CHANGELOG.md)，当前版本请先阅读 [v3.0.1 更新日志](release-notes/v3.0.1.md)。

## 流体云

- **文本意图流体云（如微信里的「打开 App」卡片）**：设置 → 流体云链接应用映射，可维护「原目标应用 → 替换应用」的通用列表；卡片图标、点击打开行为与卡片显示名一起切换。需要启用 `com.oplus.metis` 作用域。
- **MCS 生成的流体云通知图标**：设置 → 流体云通知图标，默认开启；把 MCS 生成的 `app_icon_*` 文件重写为当前桌面主题图标。需要启用 `com.heytap.mcs` 作用域；不影响媒体封面、头像和分享图片。媒体通知图标开关也位于设置 → 流体云分组。

## 发版

自用发布：先在 `gradle.properties` 更新 `versionName`（如 `v1.0`）、基准 `versionCode`（每版至少增加 100）并准备 `release-notes/v1.0.md`。发布接受 `v1.0` 这类语义化标签（也保留旧的 `re25` 标签支持），手动运行也必须选择标签。测试、Lint、构建与产物检查全部通过后，创建含 `C17NotifyWorkshop.apk` 和校验文件的新 Release，不覆盖已发布资产。

日常 master 构建只检出触发提交，不再让机器人回写计数。基准版本变更提交为 `.1`，之后按第一父链提交数递增（忽略历史计数机器人），重跑同一 SHA 版本相同，最多 `.99`；APK 与 R8 mapping 分开留档。无需重置旧的计数文件。请勿改写已发布的版本历史。

自用包使用随仓库提供的公开开发私钥，不是独占身份凭证。仅安装来源可信的包。签名不同或版本码倒退时不能假定能覆盖安装；改签前应另做数据迁移安排。独立生产签名流程不参与自用发布。

基础作用域为 `system`、`com.android.systemui`；游戏助手另需 `com.oplus.games`；文本意图流体云需 `com.oplus.metis`；MCS 流体云图标需 `com.heytap.mcs`。升级后重载对应进程；应用内重启功能会请求终止 SystemUI 和正在运行的游戏助手，不会重载 system_server，涉及系统服务变更时需重启设备。媒体通知与媒体面板仍支持；文本意图流体云与 MCS 生成的流体云应用图标按映射/桌面主题图标替换。

## 注意事项

1. 本软件免费、兴趣驱动，仅供学习交流；付费获取的版本均非官方渠道。
2. 本软件采用 **AGPL 3.0** 许可证。分发或修改时必须遵守条款并提供源代码。
3. 保留原始版权声明与许可证信息，不得冒用原作者名义。
4. 本仓库为自用改动线，与上游作者无隶属关系；相关问题与改动记录留在本仓库，无需提交到上游仓库。

## 隐私政策

- [PRIVACY](PRIVACY.md)

## 许可证

- [AGPL-3.0](https://www.gnu.org/licenses/agpl-3.0.html)

代码可自由查看、修改、分发，条件是保持同样的自由：分发修改版时保留版权声明、标明改动并提供源码。

原始项目版权归 Fankes Studio(qzmmcn@163.com) 所有；上游 Glyph 分支由 [Mangi-11](https://github.com/Mangi-11/Glyph) 维护；
本仓库的改动同样按 AGPL-3.0 发布。

## 致谢

感谢原作者 [fankes](https://github.com/fankes) 的开源基础，以及各位图标规则维护者的持续付出。

感谢 [Mangi-11](https://github.com/Mangi-11/Glyph) 用 libxposed API 102 重写 Hook 层、用 Miuix 重写 UI，Glyph 分支的形态来自这里。

特别感谢 [robojamu](https://github.com/robojamu/Glyph)：本仓库直接以该分支的最新 release `3.4.5-cn` 为源码基线，锁屏与锁屏岛的图标替换、个人头像角标、以及「状态栏规则图标 / 下拉栏主题图标」这三项行为的原始实现与调优都来自该分支，本仓库在此之上继续修正时序与配色问题。

通用占位符采用 Google Material Icons 的 [`circle_notifications`](https://github.com/google/material-design-icons)，按 [Apache-2.0](third_party/material-design-icons/LICENSE) 许可证使用。
