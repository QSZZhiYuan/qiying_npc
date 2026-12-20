# 祈樱 NPC

为 Minecraft Java 版 1.21.1 制作的 NeoForge NPC 模组。

本模组是 CNPC 的精神续作，代码和美术资源均与 CNPC 无关。

在游戏内放置角色、编辑多段对话、编排任务和设置寻路。任务往返按玩家的任务进度独立执行，适合联机地图中的分支剧情。

![NPC 寻路工具](实机截图/任务往返.png)

## 开始使用

- 客户端和服务端安装 NeoForge 21.1.x、GeckoLib 4.9.6 及 `qiying_npc-1.21.1-neoforge-1.0.0.jar`。
- 仅权限等级 2 及以上的 OP 可以使用两件工具。持「祈樱 NPC 编辑器」右键地面放置角色，持「祈樱 NPC 寻路工具」右键角色设置路线。
- 所有玩家都可以空手右键 NPC 开始交谈，按 J 查看任务。
- [使用说明](使用说明.md) 包含交付任务、多选剧情条件、独立任务路线、自定义模型和音频的完整步骤。旧版升级前请先备份世界。

## 构建

使用 JDK 21。Windows 运行 `gradlew.bat build`，Linux 或 macOS 运行 `./gradlew build`。构建会运行编辑器和任务逻辑检查，成品位于 `build/libs/`。开发客户端通过 `gradlew.bat runClient` 启动。

## 许可

项目代码采用 [MIT 许可证](LICENSE)。**[美术资源及 assets 内全部文件](ASSETS-LICENSE.txt) 保留所有权利（ARR）**，范围包括源代码树中的 `src/main/resources/assets/` 以及打包后 JAR 内的 `assets/`。第三方组件保留各自许可。
