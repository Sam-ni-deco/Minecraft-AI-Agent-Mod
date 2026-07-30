# Minecraft AI Agent 开发日志

> 最后整理：2026-07-30  
> 项目目录：`D:\exe\trae\mcmod\mcagent`

## 1. 项目定位

本项目是 Minecraft Java Edition 的 AI Agent Tool Layer。玩家通过 `/ai <自然语言指令>`
向大模型下达目标，大模型负责理解目标、生成步骤并调用 Skill；Minecraft 模组负责执行
Skill、校验权限、管理状态和处理安全事件。

明确禁止让模型直接控制每个 Tick、直接访问 Minecraft 内部对象或模拟键盘鼠标。所有
游戏行为必须经过已经注册的高层 Skill。

支持两个独立构建目标：

- Fabric 1.21.11（Yarn mappings）
- Fabric 26.2（Mojang mappings）

共享模块不得引用 `net.minecraft.*`、`net.fabricmc.*` 或 `baritone.*`。

## 2. 当前模块结构

```text
common/
  context-api
  skill-api
  skill-registry
  protocol
  memory
  safety
  agent-core
platform/
  minecraft-api
  navigation-api
cloud-agent/
  websocket-client
  api-client
fabric-1.21.11/
  minecraft-adapter
  skill-implementation
  mod-entry
fabric-26.2/
  minecraft-adapter
  skill-implementation
  mod-entry
tests/
```

两个 Fabric 版本共享 Skill、协议、安全、记忆和寻路核心，只在 adapter 与 mod-entry
中隔离 Minecraft API 差异。

## 3. 游戏内使用

主要命令：

```text
/ai <自然语言指令>
/ai stop
/ai new
```

- `/ai <自然语言指令>`：让 AI 分析目标、生成计划并依次调用 Skill。
- `/ai stop`：停止当前 AI 任务。
- `/ai new`：清空当前对话上下文并新建对话。

HUD 位于右上角，跟随游戏语言显示中文或英文，展示连接状态、当前 Skill、状态、安全
状态、完整计划和当前执行步骤。自动落地水只在实际触发时显示，不长期占用 HUD。

## 4. 当前注册的 Minecraft Skills

当前共注册 14 个 Minecraft Skills：

| Skill | 用途 |
| --- | --- |
| `minecraft.observe` | 获取有限范围环境、玩家状态和背包物品 |
| `minecraft.navigate` | 寻路到坐标，Y 可省略 |
| `minecraft.find_block` | 搜索玩家 360 度环绕视线中可见的指定方块或所有方块 |
| `minecraft.inventory` | 查看背包、装备、工具和耐久 |
| `minecraft.manage_inventory` | 移动物品、整理快捷栏、丢弃物品等背包管理 |
| `minecraft.interact` | 点击方块、使用物品、打开容器和持续使用食物 |
| `minecraft.mine_block` | 挖掘指定坐标的方块并检查遮挡与合适工具 |
| `minecraft.place_block` | 在指定坐标放置方块，属于普通交互权限 |
| `minecraft.container` | 查看已打开容器的类型和绝对格子编号 |
| `minecraft.container_transfer` | 在玩家背包和容器间转移物品，可指定源格和目标格 |
| `minecraft.craft` | 自动配方合成或按 2×2/3×3 精确网格合成 |
| `minecraft.find_recipe` | 查询游戏内配方书并返回材料、网格和产出 |
| `minecraft.smelt` | 使用熔炉、高炉或烟熏炉烧制 |
| `minecraft.find_dropped_items` | 查询附近掉落物的 ID、数量、距离和坐标 |

`minecraft.collect_dropped_items` 已删除。当前只有掉落物查询 Skill，不存在自动拾取
Skill。模型不得虚构或调用已删除的能力。

## 5. Agent 规划与上下文

自然语言 Agent 在执行新目标前必须先调用 `agent.set_plan`：

- 每一步必须对应一个真实注册的 `minecraft.*` Skill。
- 必须按照计划顺序执行。
- 世界状态或失败结果导致顺序变化时，必须重新提交计划。
- HUD 会同步显示计划、当前步骤和每一步状态。

对话会保存用户指令、最终结果和有限数量的 Skill 执行摘要。详细 Skill 规则不会每次
完整注入模型，而是只告诉模型操作文档的位置；需要时模型通过
`agent.read_document` 读取：

```text
cloud-agent/api-client/src/main/resources/minecraft-agent/SKILL.md
```

模型连续多次调用相同 Skill、相同参数并得到相同结果时，运行时会停止空转。

## 6. 观察、方块搜索与掉落物

### 方块搜索

`minecraft.find_block` 支持两种模式：

1. 指定 `block` 和 `radius`，搜索指定方块。
2. 只指定 `radius`，返回范围内可见方块。

“可见”是玩家位置周围 360 度环绕观察可以看到，而不是只检查当前准星方向。被其他
方块完全遮挡的地下方块不会作为眼前目标返回。指定方块的结果按与玩家的距离排序。

### 掉落物搜索

`minecraft.find_dropped_items` 是只读查询。`item` 参数可选，返回附近掉落物实体的
物品 ID、数量、实体 ID、距离和坐标。它不会移动玩家，也不会拾取物品。

## 7. 挖掘、放置和工具判断

`minecraft.mine_block` 会：

- 转向并检查目标是否真正可见。
- 如果中间存在遮挡方块，返回 `target_blocked`、遮挡方块和坐标，让 AI 重新判断。
- 判断方块是否要求正确工具，避免徒手挖掘石头等不合理行为。
- 尝试选择背包或快捷栏中的合适工具。

普通挖掘和放置均不再视为危险操作，使用正常权限等级。真正的危险由独立 Safety
Controller 判断。

## 8. 容器、精确格子和合成

`minecraft.container` 返回当前界面的绝对 `slot` 编号。

`minecraft.container_transfer` 支持：

```json
{
  "direction": "to_container",
  "item": "minecraft:coal",
  "count": 8,
  "source_slot": 32,
  "target_slot": 5
}
```

- `source_slot`、`target_slot` 为可选参数。
- 提供目标格时使用精确拾取/放置语义。
- 会检查目标格是否接受该物品、是否已有不同物品以及是否已满。
- 不提供目标格时保留旧的快速转移行为。

`minecraft.craft` 支持显式合成网格。背包合成使用 4 项，工作台使用 9 项，均按从左
到右、从上到下排列，空格为 `null`。工作台火把示例：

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

AI 不确定配方时必须先调用 `minecraft.find_recipe`，不能猜测。查询结果会返回配方
类型、产物数量、材料、补齐后的 2×2/3×3 网格以及是否需要工作台。

## 9. 寻路

当前导航使用 `platform/navigation-api` 中的 `BaritonePathfinder`。它是根据
`cabaletta/baritone` 寻路模型实现的增量、分段 A* 核心，但不是直接依赖尚未更新的
Baritone Mod，也不引用 `baritone.*`。

已经处理的重点：

- Y 坐标可省略，自动寻找目标附近可达位置。
- 避免悬崖和危险坠落。
- 允许向下跳 1–3 格的安全落差。
- 识别并避开细雪。
- 头顶有障碍时尝试寻找替代路线。
- 路径失败时扩大候选路径，而不是只接受最直接路线。

第三方来源与许可证见 `THIRD_PARTY_NOTICES.md`。

## 10. 安全、玩家接管与低饱食度

安全优先级高于当前 Skill 和 AI 决策：

```text
Safety > Emergency Response > Player Control > Current Skill > AI Decision
```

当前包括：

- 攻击、敌对生物、着火、溺水、危险坠落等威胁检测。
- 生命值不高于 8 时暂停非必要任务。
- 生命值不高于 2 时停止全部 Skill、保存 checkpoint 并退出世界。
- 任务中断时保存位置、当前 Skill、原因和进度。
- 玩家 WASD、鼠标、攻击、背包或切换物品时进入手动接管。
- 有水桶并发生危险坠落时自动切出水桶落地水，安全后收水并恢复原状态。

低饱食度规则：

- Minecraft 食物值 `<= 6/20`（3 格或更低）视为不能疾跑。
- `minecraft.observe` 返回 `can_sprint: false` 和 `food_warning`。
- Natural Language Agent 在每次模型决策前读取实时饱食度。
- 首次进入低饱食度状态时，自动插入系统级警告并在进度信息中提示玩家。
- 持续低饱食度时不会重复刷提示；恢复后再次降低会重新提示。

## 11. 云端 AI 与联网搜索

支持 OpenAI Compatible Chat Completions API 和 WebSocket Skill Calling。

配置文件：

```text
config/minecraft-ai-agent.json
```

当前配置版本为 4。旧配置会自动迁移。联网搜索相关字段：

```json
{
  "webSearchEnabled": true,
  "webSearchEngine": "BI"
}
```

搜索引擎代码：

- `GL`：Google
- `BD`：百度
- `BI`：Bing

联网搜索启用时，AI 获得 `agent.web_search`。搜索固定访问选定搜索引擎，返回有长度
上限的纯文本结果，避免网页内容无限扩大上下文。修改配置后需要重启客户端。

## 12. 构建与测试

需要 Java 21+；同时构建 Fabric 26.2 时当前环境使用 Java 25。

```powershell
.\gradlew.bat test
.\gradlew.bat :fabric-1.21.11:build
.\gradlew.bat :fabric-26.2:build
```

截至本日志整理时：

- 自动化测试：40 项通过。
- Fabric 1.21.11：构建成功。
- Fabric 26.2：构建成功。

输出文件：

```text
fabric-1.21.11/mod-entry/build/libs/
  minecraft-ai-agent-fabric-1.21.11-0.1.0-SNAPSHOT.jar

fabric-26.2/mod-entry/build/libs/
  minecraft-ai-agent-fabric-26.2-0.1.0-SNAPSHOT.jar
```

## 13. 当前已知限制

- 没有自动收集掉落物 Skill，只有坐标查询。
- 当前寻路是独立实现的 Baritone 风格核心，不是完整 Baritone Mod 的全部行为。
- 配方搜索基于客户端可用的游戏内配方书数据。
- 联网搜索采用搜索结果页面的有限纯文本提取，不等同于完整浏览器。
- 容器和合成涉及服务端同步，新增行为仍应在单人世界和实际服务器分别进行游戏内验证。
- 第一阶段仍坚持基础 Skill，不实现自动挖矿、自动建造、自动农场或自动生存等大型
  Composite Skill。

## 14. 后续开发交接建议

新对话继续开发时，优先读取：

1. 本文件 `DEVELOPMENT_LOG.md`。
2. `cloud-agent/api-client/src/main/resources/minecraft-agent/SKILL.md`。
3. `README.md`。
4. `common/agent-core/src/main/java/io/github/mcagent/core/BuiltinSkills.java`。
5. 两个版本各自的 `FabricMinecraftService` 和 `BaritoneNavigationService`。

修改后始终执行完整测试及两个版本构建。涉及 Minecraft API 的逻辑必须分别修改 Yarn
与 Mojang mappings 的 adapter，不得只修复其中一个版本。
