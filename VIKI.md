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


## Viki UI 落地进度（2026-11-28，Step 1–3）
> 本节是对上文「上报模块未写」的更正与进度记录。

- **Step 1（已出包）**`viki/ui/VikiTheme.kt` + `VikiComponents.kt` + `VikiThemePreview.kt`：16 个语义色明暗两套、字号 56/40/30/26/22/18/18/26/15/14sp、页边 20 / 卡内 20 / 间距 14 / 触控 56 / 主按钮 64 / 圆角 24-20-28-10。主题层零引用，装上无视觉变化。
- **Step 2（已出包）**
  - 设置页整体 Compose 化：`preferences/VikiSettingsFragment` 改为普通 Fragment + `ComposeView`，界面在 `viki/ui/VikiSettingsScreen.kt`；导航入口仍是 `preference_headers.xml` 的 `android:fragment` → `PreferencesFragment.onPreferenceStartFragment`。含每日时长上限 / 三档预设 / 每日新词 / 到点锁定 / 音效 / 深色 / 屏幕常亮 / 上报异常行 / 版本许可，家长锁为 Compose 弹窗（首设 4 位 + 后续校验）。旧 `preferences_viki.xml` 保留作文案与 key 对照，不再加载。
  - 复习页换肤：四档按钮浅红/浅灰/浅绿/浅蓝圆角底 + 深褐字，显示答案换橙色胶囊，顶栏底色 `viki_review_surface`；底色与文字全部走 `values[-night]/viki_colors.xml`，深色模式下不再刺眼。
- **Step 3（已出包，未真机验证）**
  - `viki/ui/VikiStats.kt`：本地统计快照（`revlog` 按 `sched.dayCutoff` 切日 + `sched.counts()` + `WordReport.todayUsedSec`）。
  - `viki/ui/VikiHomeScreen.kt`（今日目标环 / 继续学习 / 三格入口）、`viki/ui/VikiReportScreen.kt`（正确率环 / 本周柱图 / 徽章）、`viki/VikiHomeActivity.kt`（底部四 Tab）。
  - 入口：DeckPicker 溢出菜单 `action_viki_home`；**未替换 launcher**，避免绕开 `IntentHandler` 首启引导与 SAF 导入。
- **预设参数**：三档已写入 `new.perDay` / `new.delays` / `rev.perDay` / `rev.ivlFct`（0.85 / 1.0 / 1.1）。`rev.ivlFct` 键名已用 anki-backend 0.1.77 的 `librsdroid.so` 字符串核实。
- **已知未做**：
  - 「Easy 间隔（4/4/3 天）」未写：旧版对应 `new.ints[1]`，但该后端字符串里检索不到 `ints`（只有 `delays / initialFactor / perDay / ease4 / ivlFct / maxIvl / hardFactor`），盲写会被静默忽略。待真机 dump deck config 后补。
  - 词库页、复习页自绘卡片容器（自动评分）、选择题/拼写小测、报告徽章插画。
  - `styles.xml` 的 `colorBackground` 仍固定 `@color/viki_cream`，深色模式整屏底色偏亮，待真机核过后再改。

## 真机回归 + 词库页（2026-11-28 晚）
- 真机 `192.168.31.78:46449`（24031PN0DC / HyperOS3 / Android16）装 `viki-1128-1756` 逐页核对，修 5 个真缺陷：
  1. 首页底栏「报告/设置」点不动 —— 文字落在系统手势区，底栏加 `navigationBarsPadding()` + `heightIn(48..56)`。
  2. 首页「设置」只弹「出错了，请重试」—— 裸 `Intent(PreferencesActivity)` 缺 `EXTRA_FRAGMENT_NAME`，改 `PreferencesActivity.getIntent(ctx, VikiSettingsFragment::class)`。
  3. 报告本周柱图数字全错 —— `revlog.time` 是毫秒，原按秒除以 60；标签写死「一…日」，今天被塞进「日」。改毫秒除 60_000 + `LocalDate` 生成标签。
  4. 设置页行布局挤压 —— `ValueRow`/`SwitchRow` 改「标题+值一行、副标题整行」。
  5. 复习页换肤未生效 —— `AnswerButtons.getBackgroundColors()` 四档返回同一 ref、`AbstractFlashcardViewer` 重设 flip 背景、`Reviewer` 把答案区涂成纯黑。改四处：四档 viki drawable、`viki_show_answer_ripple`、`viki_review_surface`。
  6. 附带：浅色主题状态栏白字压奶油底 —— `VikiHomeActivity` 按 `Prefs.appTheme`/`uiMode` 设 `isAppearanceLightStatusBars`。
- **词库页**（`viki/ui/VikiLibrary.kt` + `VikiLibraryScreen.kt` + `res/raw/viki_library.json`）
  - 数据：VM 侧 python 把 `wordbank/registry.json` + 已录入的 `BJ-1A.json`/`BS-7A.json` 合成 raw JSON，18 册 / 279 词 / 18558B；`total` 只有 BJ-1A=5、BS-7A=274，其余 0。
  - 界面：版本分段（北京版/北师大版）+ 搜索（单词或中文释义，限当前版本）+ 分册卡（状态 chip 在学/未开始/已学完/待导入/未收录、进度胶囊、已学 x/y）。
  - 进度口径：`decks` 表名同时含版本名与册标题（集合里实际是 `Viki Words\x1f北京版\x1f一年级上`），`cards` 按 did 统计 `sum(reps>0)`；`onResume` 重算，复习完回来进度立即变。
  - 入口：不碰 DeckPicker 主界面，作为 `VikiHomeActivity` 的第三个 Compose tab（`VikiTab.DECKS`）；首页「词库」格与报告页的「词库」都走同一 tab。
  - 真机实测：北京版一年级上「已学 1/5 词」与集合一致；搜 `hello` 命中 `你好；喂 / int. / 北京版 一年级上`；北师大版七年级上「待导入 · 共 274 词」点开进 DeckPicker（导入入口）。明暗双主题均核对过。
  - 待补：其余 16 册词表为空，卡片只能显示「未收录」；词库页尚为 raw 内嵌词表，以后接 `wordbank/` 完整数据需要重新生成 `viki_library.json`。
- **设备状态已还原**：夜间模式回 `yes`，正常重启 App，未改旋转设置。
