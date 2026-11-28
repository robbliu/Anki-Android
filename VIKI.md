# Viki Words 二次开发分支说明

本仓库是 [ankidroid/Anki-Android](https://github.com/ankidroid/Anki-Android) 的 fork，用于家庭自用背单词 App「Viki Words」。

- 上游基线：`639fb1a`（shallow clone，2026-11-28）
- 应用名：Viki Words；包名：`com.robb.vikiwords`（debug 变体带 `.debug` 后缀）
- 目标设备：小米平板 5 Pro（HyperOS 1）、小米 14 Ultra（测试机）
- 设计与规范在同仓外的开发仓库 `robbliu/viki-words`：`docs/SPEC.md`、`docs/UI_SPEC.md`

## 已做的改动

| 文件 | 改动 |
|---|---|
| `AnkiDroid/build.gradle.kts` | `applicationId` 由 `com.ichi2.anki` 改为 `com.robb.vikiwords` |
| `.github/workflows/build-debug.yml` | 推送即出 debug APK artifact（ubuntu runner） |

## 待做（M3）

- Compose 主题 `VikiTheme`（暖橙童趣）与自绘页面：首页/词库/复习/小测/报告/设置
- 上报模块：`sendOrderedBroadcast` + 回执状态机（见 `docs/SPEC.md §9`）
- 关闭 AnkiWeb 同步、Profiles、统计上报等入口（见 `docs/UI_SPEC.md §6.1`）

## 品牌资产（de77cfa）
- 图标定稿 A1-1（白卡 + 橙色 Viki/Words 等宽 + 奶黄星）。
- `drawable-xxxhdpi/viki_foreground.png`：432px 自适应前景，内容占画布 62%（落在 66dp 安全区内）。
- `drawable-xxxhdpi/viki_monochrome.png`：卡片剪影 + Viki/Words 镂空，供 Android 13+ 主题图标。
- `drawable-xxxhdpi/viki_logo.png`：432px 圆角橙色底完整图标，用于启动页与首启页。
- `mipmap-{mdpi..xxxhdpi}/ic_launcher{,_round}.png`：48/72/96/144/192 五档 legacy 位图。
- `mipmap-anydpi-v26/ic_launcher{,_round}.xml`：background `@color/viki_orange` + foreground/monochrome PNG。
- `drawable/launch_screen.xml`：奶油底 + `viki_logo`，去掉上游 `ankidroid_txt`。
- `Theme.AnkiDroid.Launcher`：colorBackground/statusBar/navigationBar 改 `@color/viki_cream`，状态栏浅色图标；
  追加 `windowSplashScreenBackground=@color/viki_cream`、`windowSplashScreenAnimatedIcon=@mipmap/ic_launcher`（Android 12+ 系统启动画面）。
- `drawable/intro_gradient.xml`：`material_light_blue_500 → viki_orange`，末端 `viki_cream`；首启页三段文字加 `@color/viki_ink`。

## CI 同签名（fc5d6fd）
- `AnkiDroid/build.gradle.kts` 新增 `signingConfigs.create("viki")`：读 `VIKI_KEYSTOREPATH` / `VIKI_STOREPWD` / `VIKI_KEYALIAS` / `VIKI_KEYPWD`；仅当 `VIKI_KEYSTOREPATH` 非空才绑定到 debug buildType，否则沿用 AGP 默认 debug 签名。
- `build-debug.yml` 增 `Decode signing keystore`：从 secret `VIKI_KEYSTORE_B64` base64 解码到 `$RUNNER_TEMP/viki-release.jks`。
- Secrets 已配置：`VIKI_KEYSTORE_B64`、`VIKI_STOREPWD`、`VIKI_KEYPWD`（均 `ScreenLock2026`）、`VIKI_KEYALIAS=screenlock`。
- 产物指纹：SHA-256 `3D:A8:FD:77:...:B4:95`，Owner `CN=Screen Lock Release, OU=Family, O=ScreenLock, C=CN` → 与 `com.family.screenlock` 同签名，`WORD_REPORT` 权限可授予。
- 结论：安装不再需要先卸载（签名稳定）；Viki Words 上仍**未**声明 `uses-permission com.family.screenlock.permission.WORD_REPORT`，上报模块未写。

## 本机 Windows 编译（2026-11-28）
- 一键脚本：`scripts/build-pc.ps1`（传 JBR toolchain + 同签名 keystore + 出包后自动 aapt2/apksigner 自检）。
- Gradle toolchain 要求 vendor=JETBRAINS：JBR 21 放 `C:\Users\robb\opt\jbr21`，在 `%USERPROFILE%\.gradle\gradle.properties` 用 `org.gradle.java.installations.paths` 指过去并关 `auto-download`（否则会去连 api.foojay.io，本机连不通）。
- 配置阶段会执行 `git` 取版本号，MinGit 的 `cmd` 目录必须在 PATH 里，否则报 `problem occurred starting process 'command 'git'''`。
- 提交钩子在本机跑不通（`./gradlew` 依赖 `cygpath`）：改代码后先 `gradle :AnkiDroid:ktlintFormat`，提交时用 `git commit --no-verify`。
- 实测：首次全量 9m19s，增量 12~20s；`mergeExtDexFullDebug` 在 16G 机器上无 OOM。

