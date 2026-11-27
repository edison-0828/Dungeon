# TapTap H5 手机竖屏开发

后续产品开发以 TapTap H5、手机触屏、竖屏、简体中文为默认目标，具体协作约束见根目录 `AGENTS.md`。

## 运行与构建

```powershell
.\gradlew.bat :html:check :html:packageTapTap
```

默认只加载核心、服务和 H5 模块，不再加载 Android/iOS/桌面工具链。网页产物位于 `html/build/dist/webapp`，可上传的 ZIP 位于 `html/build/packages`。

TapTap H5 ZIP 根目录必须且只能有一个游戏文件夹，入口必须直接位于其中，即 `game/index.html`。不要直接压缩 `webapp` 内的散文件，也不要在根目录额外放置许可证、说明文件或其他目录；许可证放入 `game/assets/LICENSE.txt`。`packageTapTap` 固定生成这一结构，并排除调试时保留的旧版 `game.*.js`、Cherry 的 `.well-known` 文件以及 Java Web 的 `WEB-INF` 配置。

交付前运行 `taptap-cli materials +inspect <zip相对路径>`。确认 `archive_preflight.top_level_entries` 仅包含 `game`，并检查 `violations` 与 `warnings`。这属于本地预检，不能当作 TapTap 服务端上传或解析成功。如果平台仍返回相同目录数量，应核对实际上传文件名及对应上传记录，不能将猜测当作失败根因。

仅对已经构建并验证过的现有网页重新打包时，可以执行：

```powershell
.\gradlew.bat :html:packageTapTap -x :html:distWeb
```

需要维护原生历史版本时，显式传入 `-PnativePlatforms=true`，例如：

```powershell
.\gradlew.bat -PnativePlatforms=true :desktop:debug
```

## 语言与画面

- 玩家界面固定简体中文；旧语言偏好不再影响显示，设置中没有语言选择页。
- H5 产物仅携带 `messages` 下的 `_zh.properties`。上游其他语言源文件保留在源码中，用于历史参考，不会进入 H5 分发包。
- 中文资源直接作为根语言包加载，不回退到英文。新增文案必须补齐简体中文。
- 游戏保持 480×800 的竖屏画布，按可用视口等比缩放并居中显示；横向视口也使用竖屏布局。
- H5 固定手机界面，旧的桌面界面和横屏偏好不再生效。设置不提供桌面界面模式或键盘配置入口。
- 页面留出安全区，并响应动态视口变化。手机地址栏、软键盘和方向变化后重新计算可用尺寸。

## 手机适配验证

至少检查 320×568、360×800、390×844、430×932；另检查 844×390 横向视口仍完整显示竖屏画布。

新增功能需要验证触屏操作、主要按钮点击区域、中文换行、弹窗关闭、滚动/输入、安全区、软键盘、切后台及回前台。浏览器模拟与 TapTap 真机验证分别记录，不把模拟成功视为平台验收。
