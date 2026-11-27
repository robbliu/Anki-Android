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
