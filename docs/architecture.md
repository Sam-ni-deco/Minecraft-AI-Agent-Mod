# Architecture

## 调用路径

```text
Cloud AI
  -> WebSocket skill_call
  -> ProtocolCodec
  -> AgentRuntime
  -> Safety interlock
  -> SkillRegistry
  -> schema validation
  -> permission policy
  -> Skill
  -> MinecraftService / NavigationService
  -> skill_result
```

所有可能访问 Minecraft 状态的实现必须通过平台接口。Skill 不持有
Minecraft client、world、player 或 Baritone 对象。

## 线程模型

- WebSocket listener 只负责解码和投递，不等待 Minecraft 主线程。
- `SkillContext.workerExecutor()` 用于有界扫描和序列化。
- `SkillContext.gameThreadExecutor()` 用于必须访问客户端对象的短操作。
- Adapter 先在游戏线程制作不可变快照，再在 worker 中筛选/编码。
- `observe`/`find_block` 必须限制 radius、已加载 chunk 和结果数。

## Safety 优先级

```text
EMERGENCY_EXIT
  > SURVIVAL_MODE
  > MANUAL_CONTROL
  > current Skill
  > AI decision
```

Safety 转入非 NORMAL 状态时先暂停并保存 checkpoint。临界血量还会取消任务，
再调用平台 `exitWorld()`。这些动作是接口化的，单元测试不会启动 Minecraft。

## 版本策略

1.21.11 仍是混淆版本，使用 Yarn 和 remap Loom。26.2 已是非混淆版本，不能声明
Yarn/official mappings，也不能用旧 `fabric-loom` legacy/remap 流程。两个 mod-entry
分别选择插件，所有版本差异只能向内落在相应 `fabric-*` 目录。
