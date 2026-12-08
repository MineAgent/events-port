<!-- SPDX-License-Identifier: CC-BY-NC-SA-4.0 -->

# MC-event

把 Minecraft 里的游戏事件以 JSON 实时 POST 到本机 `127.0.0.1:3422`，供外部程序订阅。

| 目录 | 内容 |
|---|---|
| [`server/tcp_server.py`](server/tcp_server.py) | 接收端：只依赖 Python 标准库的 TCP/HTTP 服务，把事件按行打印到屏幕 |
| [`mod/`](mod/) | NeoForge 模组 **MC Event Reporter 1.0.0**：**纯客户端**，Minecraft 1.21.1 + NeoForge 21.1.268（Java 21），不依赖 Fabric API、不需要服务端安装 |

**首个 NeoForge 版本，移植自 Fabric 1.2.0**（上游：<https://github.com/MineAgent/events>）。
目标环境：Minecraft 1.21.1 / NeoForge 21.1.268 / Java 21；构建用 Gradle 9.2.0 +
ModDevGradle 2.0.141（foojay-resolver 自动寻找 JDK 21 toolchain）。Gradle 工程保持在
[`mod/`](mod/) 子目录（`mod/build.gradle`、`mod/settings.gradle`、`mod/src`）。

## 1. 启动接收端

```sh
python3 server/tcp_server.py
# 事件服务器已启动：http://127.0.0.1:3422/  （Ctrl+C 退出）
```

可改监听地址/端口：`python3 server/tcp_server.py --host 127.0.0.1 --port 3422`。

每收到一个事件打印一行，`[类型]` 后面是完整 JSON：

```
[2026-11-06 23:49:07.652] 127.0.0.1:35688 [item_pickup] {"type":"item_pickup","time":206199,...}
```

没跑游戏时也可以先手工验证：

```sh
curl -X POST -H 'Content-Type: application/json' \
     --data '{"type":"hello","data":{}}' http://127.0.0.1:3422/
```

## 2. 构建、安装模组

需要 JDK 21（`java -version` 为 21；Gradle 通过 foojay-resolver 自动使用/下载 21 toolchain）。
首次构建要下载 NeoForge / NeoForm 制品，之后有缓存会快很多。

```sh
cd mod
./gradlew build
cp build/libs/mc-event-1.0.0.jar ~/.minecraft/mods/
```

把 jar 放进 **1.21.1-NeoForge** 实例（`versions/1.21.1-NeoForge/mods/`）后正常启动游戏即可。
模组元数据在 [`META-INF/neoforge.mods.toml`](mod/src/main/resources/META-INF/neoforge.mods.toml)。
内部 mod id 是 `mc_event`：NeoForge 21.1.268 的 loader 只接受
`^[a-z][a-z0-9_]{1,63}$`（不允许连字符），上游 Fabric 的历史 id `mc-event` 会被判定为
`InvalidModFileException`，因此改用下划线；jar 文件名（`mc-event-1.0.0.jar`）、显示名、
HTTP 3422 协议和 `/evt/` 都不变。

目标地址默认是 `http://127.0.0.1:3422/`，需要改的话给 JVM 加参数
`-Dmcevent.endpoint=http://127.0.0.1:其它端口/`。

### 可选依赖

* **MGHttpdProvider**：`neoforge.mods.toml` 里声明为 **optional**（对应 Fabric 时代的
  `recommends`），编译期用 `mod/libs/httpdprovider-1.0.0.jar`（`compileOnly`，不会打进模组）。
  装了 provider 才会额外挂 `/evt/` 目录；没装时跳过，其它功能不受影响。
* **Baritone**：按 mod id `baritone` 在运行时探测，通过反射调用其稳定的
  `baritone.api`（详见 [`BaritoneHook`](mod/src/main/java/com/mineagent/mcevent/BaritoneHook.java)）。
  没装 Baritone 时不会加载任何 Baritone 类，也不影响启动。仓库里的
  `mod/libs/baritone-api-fabric-1.19.0.jar` 是 Minecraft 1.19 / Fabric 构建，**不能**直接用于
  NeoForge 1.21.1，因此已不参与编译，只保留作参考。

### 3420 `/evt/` 事件目录（可选）

装了 MGHttpdProvider 时会额外在共享服务上挂一个只读目录：

```sh
curl -s http://127.0.0.1:3420/evt/
```

每行是「事件 type + `data` 里的字段名」，用空格分隔，字段顺序与 JSON 里的顺序一致：

```
player_hurt damage_type attacker_type attacker health_before health_after absorption_before absorption_after health_lost absorption_lost damage_taken max_health hits_same_tick
item_pickup item count
chat message
hunger_change from to threshold
can_sleep reason
baritone_task_end result goal
dimension_change from to
player_death message damage_type attacker attacker_type
player_respawn dimension
```

这是静态目录，不返回事件内容；实际事件仍然 POST 到 `127.0.0.1:3422`。
没装 MGHttpdProvider 时该端点不存在，模组其它功能不受影响。

## 3. 事件格式

所有事件共用一个信封，`data` 里放各事件自己的字段：

```json
{
  "type": "item_pickup",
  "time": 206199,
  "position": {"x": 2.5, "y": 134.0, "z": 6.5},
  "data": {"item": "minecraft:stone", "count": 7}
}
```

| 信封字段 | 说明 |
|---|---|
| `type` | 事件名，见下表 |
| `time` | **游戏刻**（`level.getGameTime()`，世界创建以来的总 tick 数）；单调递增，方便排序 |
| `position` | 事件发生时玩家坐标（保留 2 位小数）；玩家不在世界时没有该字段 |
| `data` | 事件自己的字段 |

不包含玩家名、UUID、维度等重复信息；需要维度的只有 `dimension_change` 自己带 `from`/`to`。
1.21.1 移植没有改动 envelope 和任何 `data` 字段名，接收端与 3422 的协议保持兼容。

| 事件 `type` | 触发时机 |
|---|---|
| `player_hurt` | 玩家受到伤害（包括被伤害吸收挡下、生命值没掉的情况） |
| `item_pickup` | 本地玩家捡起物品 |
| `chat` | 聊天栏收到任意一行文本 |
| `hunger_change` | 饥饿值向下跨过 18 / 6 / 0 |
| `can_sleep` | 从不能睡变为能睡（1.21.1 里即入夜） |
| `baritone_task_end` | Baritone 任务结束（装了 Baritone 才会上报） |
| `dimension_change` | 客户端维度发生变化 |
| `player_death` | 本机玩家死亡 |
| `player_respawn` | 死亡后重生 |

### `player_hurt`（受伤）

| `data` 字段 | 说明 |
|---|---|
| `damage_type` | 伤害类型 ID，如 `minecraft:fall`、`minecraft:generic` |
| `attacker` / `attacker_type` | 造成伤害的实体名称 / 类型 ID，没有则为 `null` |
| `health_before` / `health_after` | 受伤前后的生命值（20 = 满血） |
| `absorption_before` / `absorption_after` | 受伤前后的伤害吸收值 |
| `health_lost` | 实际掉的生命值 |
| `absorption_lost` | 被伤害吸收吃掉的量 |
| `damage_taken` | `health_lost + absorption_lost` |
| `max_health` | 最大生命值 |
| `hits_same_tick` | 同一 tick 内的受伤次数 |

**「受伤」和「生命值降低」不是一回事**：事件以原版真正发出的伤害事件
（`ClientboundDamageEventPacket`）为触发条件，被伤害吸收全部吃掉或被盾牌挡下时生命值不变，
但仍会上报（`health_lost = 0`、`absorption_lost > 0`）。上游 1.2.0 / 26.3 实测：

```json
// /damage @s 4
"health_before":17.5,"health_after":13.5,"health_lost":4.0,"damage_taken":4.0

// 有 4 点伤害吸收时 /damage @s 2：血没掉，但受伤事件照样上报
"health_before":13.5,"health_after":13.5,"absorption_before":4.0,"absorption_after":2.0,
"health_lost":0.0,"absorption_lost":2.0,"damage_taken":2.0
```

### `item_pickup`（获得物品）

只上报本地玩家自己捡起的物品，经验球忽略。

| `data` 字段 | 说明 |
|---|---|
| `item` | 物品 ID，如 `minecraft:stone` |
| `count` | 这次捡起的数量 |

```json
{"item":"minecraft:stone","count":7}
```

### `chat`（聊天栏输出）

聊天栏收到的每一行文本，包括玩家聊天、指令反馈、系统提示以及 Baritone / hint 等模组输出。

| `data` 字段 | 说明 |
|---|---|
| `message` | 这一行文本（已去掉颜色，保留玩家名等前缀） |

```json
{"type":"chat","time":208056,"position":{...},"data":{"message":"[Baritone] Going to: GoalBlock{x=4,y=134,z=6}"}}
```

### `hunger_change`（饥饿值跨阈值）

只在**向下**跨过关键阈值时上报，吃东西或普通变化不报：

| `threshold` | 条件 | 游戏内影响 |
|---|---|---|
| 18 | `from >= 18` 且 `to < 18` | 停止自然回血 |
| 6 | `from > 6` 且 `to <= 6` | 不能疾跑 |
| 0 | `from > 0` 且 `to == 0` | 开始饿掉血 |

| `data` 字段 | 说明 |
|---|---|
| `from` / `to` | 变化前后的饥饿值（0–20） |
| `threshold` | 本次跨过的阈值（18 / 6 / 0） |

```json
{"data":{"from":18,"to":17,"threshold":18}}
{"data":{"from":7,"to":6,"threshold":6}}
{"data":{"from":1,"to":0,"threshold":0}}
```

### `can_sleep`（可以睡觉了）

只在**从不能睡变为能睡**的那一 tick 上报一次，`reason` 说明是哪一种情况让睡觉变为可行：

| `reason` | 触发原因 |
|---|---|
| `night` | 入夜 / 天空变暗；雷暴没有参与这次状态变化 |
| `thunder` | 雷暴使天空变暗并解锁睡觉 |

26.3 的“能睡”取自原版环境属性 `BED_RULE`。**1.21.1 没有 `BED_RULE`**，这里按原版
`ServerPlayer#startSleepInBed` 的判定复刻：维度必须 `dimensionType().natural()`（下界 / 末地
等不自然维度返回 false），且 `Level#isDay()` 为 false。1.21.1 的 `isDay()` 已经计入天空
变暗（`skyDarken < 4`），所以夜晚与雷暴都能解锁睡觉，与原版提示
“You can only sleep at night or during a thunderstorm”一致。

进入世界、重生、切换维度的第一 tick 只记录基线，不会因为“进去时正好是夜晚”补报；
已经在能睡状态时雷暴开始也不会重复上报。

| `data` 字段 | 说明 |
|---|---|
| `reason` | `night` 或 `thunder` |

```json
{"type":"can_sleep","time":208100,"position":{"x":2.5,"y":134.0,"z":6.5},"data":{"reason":"night"}}
{"type":"can_sleep","time":214600,"position":{"x":2.5,"y":134.0,"z":6.5},"data":{"reason":"thunder"}}
```

### `baritone_task_end`（Baritone 任务结束）

仅当安装了 Baritone（mod id `baritone`）时注册；没装时不会加载任何 Baritone 类。
任务进行时 Baritone 的当前目标非空，任务结束（到达 / 被取消 / 计算失败）后目标被清空，
模组在清空 2 tick 后上报一次。

| `data` 字段 | 说明 |
|---|---|
| `result` | `completed`（结束时玩家在目标内）或 `canceled`（没在目标内） |
| `goal` | 任务的 Baritone 目标描述 |

```json
{"data":{"result":"canceled","goal":"GoalBlock{x=-5,y=122,z=2}"}}
```

**移植说明**：仓库里的 `baritone-api-fabric-1.19.0.jar` 是 Fabric / Minecraft 1.19 构建，
其 `baritone.api` 类型名虽然是官方名，但内部实现类（`baritone.a` 等）按 1.19 混淆名编译，
放进 NeoForge 1.21.1 的 `mods/` 无法加载。NeoForge 需要单独安装 **1.21.1 的 Baritone**。
由于无法在本地核对那个构建的 API 二进制兼容性，[`BaritoneHook`](mod/src/main/java/com/mineagent/mcevent/BaritoneHook.java)
改为按 Baritone 长期稳定的 API 形状反射调用（`BaritoneAPI#getProvider`、
`IBaritone#getPathingBehavior`、`IPathingBehavior#getGoal`、`Goal#isInGoal(BlockPos)`）。
反射失败只会让本事件被停用并打一条 warn，不会影响游戏启动或其它事件。

### `dimension_change`（切换维度）

每 tick 比较当前维度；从主世界进下界、从下界回主世界、进出模组维度都会各上报一条。
死亡后同维度重生不报。

| `data` 字段 | 说明 |
|---|---|
| `from` / `to` | 变化前后的维度 ID |

```json
{"data":{"from":"minecraft:overworld","to":"minecraft:the_nether"}}
```

### `player_death`（死亡）

收到本机玩家的死亡消息包时上报；`damage_type` / `attacker` / `attacker_type` 取自最近一次
`player_hurt`，没有受伤记录（例如 `/kill`）时为 `null`。

| `data` 字段 | 说明 |
|---|---|
| `message` | 原版死亡消息全文（含玩家名） |
| `damage_type` | 最近一次伤害类型 |
| `attacker` / `attacker_type` | 最近一次伤害的造成者名称 / 类型 |

```json
{"type":"player_death","time":217242,
 "data":{"message":"Steve 试图在熔岩里游泳","damage_type":"minecraft:lava","attacker":null,"attacker_type":null}}
```

### `player_respawn`（重生）

死亡后在重生界面点重生时上报，`dimension` 是重生后的维度。传送门跨维度不会触发它，
只会触发 `dimension_change`。

| `data` 字段 | 说明 |
|---|---|
| `dimension` | 重生后的维度 ID |

```json
{"type":"player_respawn","time":217442,"data":{"dimension":"minecraft:overworld"}}
```

## 4. 以后加新事件

接收端不用改（按 JSON 的 `type` 打印）。模组这边两步：

1. 新建一个 Tracker 类，组装 `Map<String, Object>` 后调用
   `Events.report("你的事件名", data)`；
2. 在 [`MinecraftMixin`](mod/src/main/java/com/mineagent/mcevent/mixin/MinecraftMixin.java)
   的 tick 里调用它，或另写 mixin 挂客户端原版包/事件；记得把新事件加进
   [`EventCatalog`](mod/src/main/java/com/mineagent/mcevent/EventCatalog.java) 的静态目录。

`data` 支持字符串、数字、布尔、`Map`、`Iterable` 和 `null`，会被
[`Json`](mod/src/main/java/com/mineagent/mcevent/Json.java) 直接序列化。

## 5. 实现说明与坑

* **纯客户端**：只读客户端本来就会收到的原版网络包和客户端状态，不改服务端逻辑，
  单人、连原版服务器都能用。
* **客户端包会被处理两次**：第一次在网络线程，原版随后会把包重新排队到主线程。
  1.21.1 的 `Minecraft#getRunningThread()` 是 `protected`，这里改用继承自
  `BlockableEventLoop` 的公开方法 `Minecraft#isSameThread()` 做同样的判断，
  否则同一个事件会重复上报。
* **客户端拿不到伤害原始数值**：只能拿到生命值/伤害吸收的变化量，`damage_taken` 是
  结算后的实际损失；结算等生命值同步包（最多 10 tick）。完全被挡下的事件要等这 10 tick。
* **同一 tick 多次受伤**：按次数各上报一条，共享同一份生命值差值，用 `hits_same_tick` 标注。
* **Baritone 的 `PathEvent.AT_GOAL` 在这个版本里不可靠**（空闲时还会每 tick 刷 `CANCELED`），
  所以任务结束改用每 tick 观察 `getGoal()` 是否被清空来判定；1.21.1 版仍按此逻辑，只是
  调用路径改成反射。
* 事件发送在独立守护线程里，接收端没开不会卡游戏，只在日志里记一次警告。

### 1.21.1 移植映射（26.3 → 1.21.1）

| 26.3 / Fabric | 1.21.1 / NeoForge |
|---|---|
| `fabric.mod.json` | `META-INF/neoforge.mods.toml`（`[[mods]]` / `[[mixins]]` / `[[dependencies.mc_event]]`） |
| `ClientModInitializer` | `@Mod(value = "mc_event", dist = Dist.CLIENT)` + 构造器 |
| `FabricLoader#isModLoaded` | `ModList.get().isLoaded` |
| `Identifier` | `ResourceLocation` |
| `ResourceKey#identifier()` | `ResourceKey#location()` |
| `ChatComponent#addMessage(Component, MessageSignature, GuiMessageSource, GuiMessageTag)` | `ChatComponent#addMessage(Component, MessageSignature, GuiMessageTag)`；单参版本也委托给它 |
| `EnvironmentAttributes.BED_RULE` / `BedRule` | `dimensionType().natural() && level.isNight()`（复刻 `ServerPlayer#startSleepInBed`） |
| `Minecraft#getRunningThread()`（26.3 公开） | 1.21.1 为 `protected`，改用 `Minecraft#isSameThread()` |
| mixin `compatibilityLevel: JAVA_25` | `JAVA_21`，官方名，不需要 refmap |

mixin 注入目标已用 javap 对 1.21.1 官方名 jar 核对：

* `ClientPacketListener#handleDamageEvent(ClientboundDamageEventPacket)`、
  `handleTakeItemEntity(ClientboundTakeItemEntityPacket)`、
  `handlePlayerCombatKill(ClientboundPlayerCombatKillPacket)`、
  `handleRespawn(ClientboundRespawnPacket)`；
* `ChatComponent#addMessage(Component, MessageSignature, GuiMessageTag)`；
* `Minecraft#tick()`。

1.21.1 不需要对 `Gui` 注入：`Gui#getChat()` 返回 `ChatComponent`，聊天 HUD 的消息最终都进
`ChatComponent#addMessage`。包字段也做了对应核对：`ClientboundDamageEventPacket#entityId/
sourceType/getSource`、`ClientboundTakeItemEntityPacket#getItemId/getPlayerId/getAmount`、
`ClientboundPlayerCombatKillPacket#playerId/message`、
`ClientboundRespawnPacket#commonPlayerSpawnInfo().dimension().location()`。

**移植验证状态**：本次只做了 `javac --release 21` 静态编译检查（MC 1.21.1 官方名 jar +
NeoForge 21.1.268 universal/loader/bus + mixin + log4j + `httpdprovider-1.0.0.jar`），
没有启动游戏实测；首次在 1.21.1-NeoForge 实例启动后，建议先看
`versions/1.21.1-NeoForge/logs/latest.log` 里的 `mc-event:` 行确认入口与可选依赖状态。

## 许可证

本项目按**代码与文档**分别许可：

| 范围 | 内容 | 许可 |
| --- | --- | --- |
| 代码（模组） | [`mod/`](mod/) 下的 Java 源码与 Gradle 构建脚本 | [GNU Lesser General Public License v3.0 only](LICENSE)（`LGPL-3.0-only`） |
| 代码（接收端） | [`server/tcp_server.py`](server/tcp_server.py) | 公共领域（[Unlicense](https://unlicense.org/)，声明全文内嵌在文件头，无需额外文件） |
| 文档 | [`README.md`](README.md) 及仓库中的其他说明文字 | [CC BY-NC-SA 4.0](LICENSE.CC-BY-NC-SA-4.0) |

`LGPL-3.0-only` 的完整文本见 [`LICENSE`](LICENSE)，其中引用的 GPL-3.0 文本见 [`LICENSE.GPL-3.0`](LICENSE.GPL-3.0)；
`CC BY-NC-SA 4.0` 的完整文本见 [`LICENSE.CC-BY-NC-SA-4.0`](LICENSE.CC-BY-NC-SA-4.0)。

源码文件头部标有 `SPDX-License-Identifier: LGPL-3.0-only`，模组元数据
[`META-INF/neoforge.mods.toml`](mod/src/main/resources/META-INF/neoforge.mods.toml) 的 `license` 字段同为
`LGPL-3.0-only`。[`server/tcp_server.py`](server/tcp_server.py) 则标为
`SPDX-License-Identifier: Unlicense`，以公共领域释放。
