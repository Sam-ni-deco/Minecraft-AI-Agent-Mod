# Minecraft AI Agent

> A Skill-based AI Agent runtime for Minecraft Java Edition, built with Fabric and OpenAI-compatible tool calling.

Minecraft AI Agent 不是固定任务脚本，也不让大模型逐 Tick 控制玩家。玩家只需在游戏内
输入自然语言目标，AI 会观察环境、生成步骤、调用受控的 Minecraft Skills，并根据每次
执行结果继续规划。

```text
玩家自然语言指令
        ↓
OpenAI Compatible AI / WebSocket
        ↓  Tool Calling
Agent Runtime
        ↓  Schema、权限与安全检查
Minecraft Skills
        ↓
Fabric Client
```

## 特性

- 游戏内使用 `/ai <自然语言指令>` 向 AI 下达目标。
- AI 自动生成有序计划并按照步骤调用 Skills。
- 支持 OpenAI Compatible Chat Completions API。
- 支持异步 WebSocket `skill_call` / `skill_result` 协议。
- Fabric 1.21.11 与 Fabric 26.2 独立构建，共享核心逻辑。
- Baritone 风格的增量、分段 A* 寻路，不依赖尚未更新的 Baritone Mod。
- 360° 可见方块搜索、工具判断、挖掘、放置和掉落物坐标查询。
- 背包管理、指定容器格转移、精确合成网格、游戏内配方查询和烧制。
- 中英文 HUD，显示连接状态、当前 Skill、计划和执行步骤。
- Safety Controller、玩家手动接管、checkpoint、低血量保护和紧急退出。
- 危险坠落时可自动切换水桶落地水，落地后自动收水。
- 低饱食度无法疾跑时自动通知 AI。
- 可选 Google、百度或 Bing 联网搜索。

## 支持版本

| Minecraft | Loader | Java | Mappings / 构建方式 |
| --- | --- | --- | --- |
| 1.21.11 | Fabric Loader 0.19+ | Java 21+ | Yarn + Loom remap |
| 26.2 | Fabric Loader 0.19+ | Java 25 | Mojang mappings / no-remap |

两个版本的 JAR 不能混用。请下载与 Minecraft 版本完全匹配的构建。

## 工作方式

```mermaid
flowchart TD
    U["玩家：/ai 自然语言目标"] --> A["Natural Language Agent"]
    A --> P["agent.set_plan"]
    P --> R["AgentRuntime"]
    R --> V["参数与权限校验"]
    V --> S["Safety Controller"]
    S --> K["Minecraft Skill"]
    K --> M["Minecraft / Navigation Adapter"]
    M --> O["结构化 SkillResult"]
    O --> A
```

AI 不能直接访问 Minecraft 的 `client`、`world` 或 `player` 对象。所有游戏行为都必须
经过注册的 Skill。执行失败时，AI 必须读取结构化错误并重新观察或重新规划，不能假装
操作成功。

## 安装

1. 安装与游戏版本匹配的 Fabric Loader。
2. 安装对应版本的 Fabric API。
3. 从 Releases 下载对应版本的 Minecraft AI Agent JAR。
4. 将 JAR 放入 Minecraft 实例的 `mods` 文件夹。
5. 启动游戏一次，让模组生成配置文件：

```text
config/minecraft-ai-agent.json
```

开发构建的 JAR 位于：

```text
fabric-1.21.11/mod-entry/build/libs/
  minecraft-ai-agent-fabric-1.21.11-0.1.0-SNAPSHOT.jar

fabric-26.2/mod-entry/build/libs/
  minecraft-ai-agent-fabric-26.2-0.1.0-SNAPSHOT.jar
```

> 项目不需要安装 Baritone Mod。寻路核心是本项目针对抽象 `PathWorld` 编写的独立实现。

## 配置 AI

编辑游戏实例中的 `config/minecraft-ai-agent.json`：

```json
{
  "enabled": false,
  "websocketUrl": "ws://127.0.0.1:8765/minecraft",
  "bearerToken": "",
  "maximumPermission": "INTERACT",
  "workerThreads": 2,
  "aiEnabled": true,
  "apiBaseUrl": "https://api.openai.com",
  "apiKey": "YOUR_API_KEY",
  "model": "YOUR_TOOL_CALLING_MODEL",
  "webSearchEnabled": false,
  "webSearchEngine": "BI",
  "configVersion": 4
}
```

主要字段：

| 字段 | 说明 |
| --- | --- |
| `aiEnabled` | 启用游戏内自然语言 AI |
| `apiBaseUrl` | OpenAI Compatible API 根地址，可包含或省略 `/v1` |
| `apiKey` | API 密钥 |
| `model` | 支持 Tool Calling 的模型名称 |
| `maximumPermission` | 最大权限：`READ_ONLY`、`MOVEMENT`、`INTERACT`、`DANGEROUS` |
| `enabled` | 启用独立 WebSocket Skill Calling 客户端 |
| `websocketUrl` | WebSocket 服务地址 |
| `bearerToken` | WebSocket 鉴权令牌 |
| `webSearchEnabled` | 是否向 AI 暴露联网搜索工具 |
| `webSearchEngine` | `GL` Google、`BD` 百度、`BI` Bing |

修改配置后重启客户端。API 密钥以明文保存在本地配置中，请勿提交到 Git。

## 游戏内使用

```text
/ai 帮我寻找附近能看到的铁矿
/ai 制作四个火把
/ai 把煤炭放进这个熔炉的燃料格
/ai stop
/ai new
```

| 命令 | 用途 |
| --- | --- |
| `/ai <指令>` | 提交自然语言目标 |
| `/ai stop` | 停止当前 AI 任务 |
| `/ai new` | 清除对话上下文并开始新对话 |

默认快捷键：

| 按键 | 功能 |
| --- | --- |
| `O` | 打开 Agent 面板 |
| `P` | 暂停 AI |
| `R` | 恢复 AI 或 checkpoint |
| `K` | 紧急停止 |

玩家使用 WASD、空格、鼠标、攻击、背包或切换物品时，AI 会暂停并进入
`MANUAL_CONTROL`，避免与玩家争夺控制权。

## 当前 Skills

| Skill | 权限/用途 |
| --- | --- |
| `minecraft.observe` | 观察有限范围环境、玩家状态和背包 |
| `minecraft.navigate` | 寻路到坐标，Y 坐标可省略 |
| `minecraft.find_block` | 搜索360°环绕视线内可见的指定方块或所有方块 |
| `minecraft.inventory` | 查看背包、装备、工具和耐久 |
| `minecraft.manage_inventory` | 整理背包、快捷栏和物品 |
| `minecraft.interact` | 点击方块、使用物品、打开容器和持续进食 |
| `minecraft.mine_block` | 检查遮挡和工具后挖掘指定方块 |
| `minecraft.place_block` | 在指定位置放置方块 |
| `minecraft.container` | 读取已打开容器及绝对格子编号 |
| `minecraft.container_transfer` | 快速转移或向指定格放入指定数量物品 |
| `minecraft.craft` | 自动配方或精确 2×2/3×3 网格合成 |
| `minecraft.find_recipe` | 查询游戏内配方书 |
| `minecraft.smelt` | 使用熔炉、高炉或烟熏炉烧制 |
| `minecraft.find_dropped_items` | 查询附近掉落物及其坐标 |

`minecraft.collect_dropped_items` 已删除。掉落物 Skill 只负责查询，不会自动寻路或
拾取。

完整参数、返回结构和失败处理规则位于：

[cloud-agent/api-client/src/main/resources/minecraft-agent/SKILL.md](cloud-agent/api-client/src/main/resources/minecraft-agent/SKILL.md)

## 精确容器格与合成网格

先调用 `minecraft.container` 获取界面的绝对格子编号，再指定源格和目标格：

```json
{
  "direction": "to_container",
  "item": "minecraft:coal",
  "count": 8,
  "source_slot": 32,
  "target_slot": 1
}
```

精确工作台网格按从左到右、从上到下排列，空格使用 `null`：

```json
{
  "item": "minecraft:torch",
  "count": 4,
  "grid": [
    null, "minecraft:coal", null,
    null, "minecraft:stick", null,
    null, null, null
  ]
}
```

AI 不确定配方时会先调用 `minecraft.find_recipe`，不能猜测合成表。

## 寻路

寻路核心位于 `platform/navigation-api`，采用 Baritone 启发的 A* 成本与目标估价、
best-so-far 路径、长路径分段执行和世界变化后重新计算。

已经支持：

- 省略 Y 坐标后寻找目标附近可达点。
- 自动调整高度并避免危险悬崖。
- 安全向下跳 1–3 格。
- 避开细雪。
- 头顶存在障碍时寻找替代路线。
- 初次路径失败时尝试更宽的候选路线。

该实现不导入或链接 `baritone.*`。第三方说明见
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## Safety Controller

```text
Safety
  > Emergency Response
  > Player Control
  > Current Skill
  > AI Decision
```

- 检测攻击、敌对生物、低血量、着火、溺水、危险坠落和环境危险。
- 生命值 `<= 8` 时停止非必要任务并寻找安全状态。
- 生命值 `<= 2` 时停止全部 Skills、保存 checkpoint 并退出世界。
- 危险坠落且持有水桶时尝试自动落地水，安全后自动收水。
- 食物值 `<= 6/20` 时标记无法疾跑并自动通知 AI。
- 任务中断时保存当前位置、当前 Skill、原因和进度。

## 多模块架构

```text
common/
  context-api       游戏无关执行上下文
  skill-api         Skill、Schema、Result、Permission
  skill-registry    Skill 注册与查找
  protocol          WebSocket DTO 与编解码
  memory            Checkpoint 与记忆
  safety            Safety Controller
  agent-core        AgentRuntime 与基础 Skills

platform/
  minecraft-api     Minecraft 抽象接口
  navigation-api    导航抽象与共享寻路核心

cloud-agent/
  websocket-client  异步 Skill Calling
  api-client        OpenAI Compatible AI 循环

fabric-1.21.11/     Yarn 版本实现
fabric-26.2/        Mojang mappings 版本实现
tests/              跨模块测试
```

版本差异只能存在于相应的 `fabric-*` 模块。`common` 和 `platform` 共享逻辑不得引用
Minecraft、Fabric 或 Baritone 类。

## 从源码构建

要求：

- Git
- JDK 25（可同时构建两个目标；1.21.11 本身最低为 Java 21）
- 项目自带 Gradle Wrapper

Windows PowerShell：

```powershell
.\gradlew.bat test
.\gradlew.bat :fabric-1.21.11:build
.\gradlew.bat :fabric-26.2:build
```

Linux/macOS：

```bash
./gradlew test
./gradlew :fabric-1.21.11:build
./gradlew :fabric-26.2:build
```

启动开发客户端：

```powershell
.\gradlew.bat :fabric-1.21.11:mod-entry:runClient
.\gradlew.bat :fabric-26.2:mod-entry:runClient
```

当前快照已通过40项自动化测试，并成功构建两个 Fabric 目标。

## 开发文档

- [DEVELOPMENT_LOG.md](DEVELOPMENT_LOG.md)：当前实现、需求演进、已知限制和交接信息。
- [SKILL.md](cloud-agent/api-client/src/main/resources/minecraft-agent/SKILL.md)：AI 可按需读取的 Skill 操作契约。
- [architecture.md](docs/architecture.md)：运行时调用链与线程模型。
- [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)：第三方来源与许可证说明。

## 当前限制

- 当前版本仍处于早期开发阶段，应先在测试世界中使用。
- 没有自动拾取掉落物 Skill，只提供掉落物坐标查询。
- 寻路是独立的 Baritone 风格核心，不包含完整 Baritone Mod 的全部行为。
- 配方查询依赖客户端可用的游戏内配方书数据。
- 联网搜索使用搜索结果页面的有限纯文本提取，不是完整浏览器。
- 尚未实现自动挖矿、自动建造、自动农场、自动探索等大型 Composite Skills。
- 新增容器、合成和寻路行为应分别在单人世界与实际服务器中验证。

## 贡献

欢迎提交 Issue 或 Pull Request。修改代码时请遵守以下规则：

1. 保持 `common` 和 `platform` 与 Minecraft/Fabric 实现解耦。
2. Minecraft API 差异必须同时处理 1.21.11 与 26.2。
3. 新 Skill 必须提供名称、描述、参数 Schema、结果结构和权限等级。
4. 不在游戏主线程执行阻塞扫描或网络请求。
5. 修改后运行测试，并构建两个 Fabric 目标。

