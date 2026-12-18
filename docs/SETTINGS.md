# 末地 · 服主配置字段表

[返回首页](../README.md) · [默认 config.yml](../src/main/resources/config.yml) · [CE 内容、配方、权限与开发手册](CONFIGURATION_GUIDE.md)

编辑 **`plugins/KaleidoscopeEndPlugin/config.yml`**。表中点号表示 YAML 层级，例如 `features.food-effects` 是 `features:` 下的 `food-effects:`，不是带点号的键。布尔值写 `true` 或 `false`，不要加引号。20 tick 约为 1 秒。

这份说明对应共享库 **API 12** 的 `26.12.19` 同版本更新。首次升级请停服备份，配套更换核心和所用附属，完整重启。旧版同名文件不保证包含种植配置。日常修改执行 `/ce reload all` 并等待工作流完成；表中注明重启的设置除外。只改本模块一般玩法参数也可用 `/ke reload`，它不能重新编译 CE 内容或厨房的全局规则。旧配置不会自动补齐所有新键；缺项可对照上方默认文件手动合并。

**只想调产量？** 请改厨房目录的 [crops.yml](#planting)，不是本模块的 CE 模型或配方文件。

## config.yml 逐项说明

### 玩法开关

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `features.endermite-feeding` | `true` | 布尔 | 允许紫水晶碎片喂养和引诱末影螨；已喂养状态及进行中的繁殖保留。 |
| `features.chorus-flower-shearing` | `true` | 布尔 | 允许剪刀右键采收紫颂花瓣。 |
| `features.food-effects` | `true` | 布尔 | 末地食物效果表，不改原版物品组件或已获得的状态。 |
| `features.special-plant-worldgen` | `true` | 布尔 | 新区域生成梦境浆果和末影薄荷。 |
| `features.suspicious-block-worldgen` | `true` | 布尔 | 生成可疑末地石并自动转换龙蛋，不清除存档或禁用已有方块的考古。 |

### 统计与版本提示

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `metrics.enabled` | `true` | 布尔 | 是否在启用插件时启动 bStats 匿名统计。改后重启。 |
| `update-checker.enabled` | `true` | 布尔 | 是否参加异步版本检查；厨房关闭时所有模块停止统一检查，不会自动下载或安装。改后重启。 |
| `update-checker.notify-op` | `true` | 布尔 | 是否向有权限的管理员提示更新；同时受厨房通知开关约束。改后重启。 |

### `passives`

| 字段路径 | 出厂值 | 类型或范围 | 作用与限制 |
|---|---|---|---|
| `passives.mint-damage-multiplier` | `0.2` | 数值 0～1 | 薄荷生效时的剩余伤害比例，0.2 表示保留 20%，不是只减少 20%。 |
| `passives.dream-vertical-factor` | `0.06` | 数值 0～1 | 梦境中垂直速度每次向视线 Y 方向靠拢的比例。0 不调整，1 直接取目标值。 |

## 额外战斗表

在 CE 的 `effect/void_combat.yml` 中只保留一组 `kaleidoscope_end:void_combat` 配置。`extra_end_mobs` 是实体 ID 列表，默认有末影人、末影螨、潜影贝、末影龙。下表不是 `config.yml` 的字段。

| 字段 | 默认 | 范围和作用 |
|---|---|---|
| `void_assault_chance` / `void_shot_chance` | 0.15 / 0.15 | 0～1，各自触发概率 |
| `void_assault_base_multiplier` / `void_shot_base_multiplier` | 1 / 1 | 1～100，基础倍率 |
| `void_echo_chance` | 0.25 | 0～1，回响概率 |
| `void_echo_percent_damage` / `void_echo_percent_damage_per_level` | 0.4 / 0.15 | 0～10，来伤比例及每级增量 |
| `void_echo_flat_damage` / `void_echo_flat_damage_per_level` | 2 / 1 | 0～100，固定伤害及每级增量 |
| `void_echo_radius` | 4 | 0～64，范围半径 |

每级增量从 II 级算起。JAR 内 `knife.yml` 的 `knife-repair.item`、`ingredient` 是内置修复配对，并非磁盘配置入口。

## 逐件调整：三个自动生成的文件

首次加载 CraftEngine 后在本插件目录生成。顶层直接写完整 ID，不要加 `items:`、`recipes:` 或 `effects:`。改完执行 `/ce reload all`。新条目会补齐，原有值、注释和退役 ID 保留；本地存在旧结构 `recipes.yml` 时，开关表改用 `recipe-switches.yml`。不要重复声明同名键。

| 文件 / 字段 | 默认 | 改动范围 |
|---|---|---|
| `items.yml` → `enabled` | `true` | 单件总开关。关闭会限制制作、主动使用及表内效果，不清理库存、不注销物品。 |
| `craftable` | `true` | 是否允许新制作该产物，不改变管理员发放、既有库存或取回已完成的产物。 |
| `usable` | `true` | 右键使用的上级开关，关闭时也禁止食用、放置及已接入的主动能力。 |
| `consumable` | `true` | 只开关食用或饮用。 |
| `placeable` | `true` | 只开关放置方块、家具和已接入的摆盘。 |
| `food-effects` | `true` | 控制插件发放的食物效果，不移除基础营养、容器返还或原版物品组件。 |
| `special-effects` | `true` | 已接入的额外能力；没有此能力的物品不会因此新增能力。 |
| `recipes.yml` → `<配方ID>` | `true` | 布尔值。`false` 仅禁一条制作路线，不是禁整个产物。 |
| `effects.yml` → `<物品ID>` | `[]` | 效果覆盖列表；空列表沿用原表，并非禁用。 |

`effects.yml` 的每行覆盖写在目标物品下面：`effect` 是必填的已有状态 ID；`quality` 可选，仅分档表使用 1～6。`duration-ticks`（1～20000000）、`amplifier`（0～255，0 为 I 级）、`probability`（0～1）至少填一个。这里**不写** `item`。同一物品、效果和档位不要重复；精确档整条优先于无档项。修改已有表项不会新增状态机制。

```yaml
# items.yml：只禁制作，保留已有物品的使用；保留同 ID 下其他现有字段。
kaleidoscope_end:ender_mint:
  craftable: false
```

出现禁令时，模块、物品和全局中任一处的禁止都会生效，其他位置的 `true` 不能绕过。全局规则位于 `plugins/KaleidoscopeCookeryPlugin/gameplay.yml`，同一目标同一档位的全局效果覆盖优先。文件校验失败时保留该文件上次有效的规则，首次无历史时用默认值。

<a id="planting"></a>

## 种植与采收：厨房目录的 crops.yml

全服共用 `plugins/KaleidoscopeCookeryPlugin/crops.yml`。下表是本模块自动补齐的**方块 ID**。只需把已有行的 `{}` 替换为对应设置；不必复制整份默认值。详见[所有字段、计算顺序与数值范围](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/blob/main/docs/CROPS.md)。

| 作物 | `crops` 下的键 | 成品 | 独立种子或返还物 | 可重置阶段 |
|---|---|---|---|---|
| 末影薄荷 | `kaleidoscope_end:ender_mint` | `kaleidoscope_end:ender_mint` | — | 0～6 |
| 梦境浆果 | `kaleidoscope_end:dream_berry_head`；同时管理 `kaleidoscope_end:dream_berry_plant` | `kaleidoscope_end:dream_berry` | — | 不适用 |

薄荷默认成熟手采回到 5/7，镰刀回到 0/7。浆果藤身继承藤头，`fruit-chance` 调自然延伸时的结果率。龙牙镰刀的额外奖励单独抽取，按组向下取半，再应用顶层 `sickle.bonus-drop-multiplier`；`max-chain-blocks` 控制额外连锁数，不是整刀总数。

`defaults` 提供全局初值，单个 ID 逐字段覆盖。`growth-multiplier` 控制自然生长；`yield-multiplier`、`seed-multiplier` 分别控制成品与独立种子。`right-click`、`break`、`sickle` 可再分途径乘一次，默认倍率均为 1。小数部分按概率补 1；将数量调为 0 仍会完成采收。要阻止采收，请关 `right-click-harvest` 或 `sickle-harvest`。

例如，只让末影薄荷自然生长速度降为 80%，不改变单次收获量：

```yaml
crops:
  kaleidoscope_end:ender_mint:
    growth-multiplier: 0.8
```

跨模块制作与效果控制请查看[厨房全局参数说明](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/blob/main/docs/SETTINGS.md)。

## 修改原料、配方和资源

CE 内容目录：`plugins/CraftEngine/resources/kaleidoscope_end/configuration/`。常用入口：`recipe/crafting.yml`、`effect/void_combat.yml`、`crop/`。

原料、产物和耗时改对应 CE 原表；只禁路线改 `recipes.yml`。先备份，保留 `$$` 版本条件。升级留下 `.new` 时应手动合并，尤其是作物行为和掉落池；修改模型、字体或语言资源还需重新生成并下发资源包。注册和数据包变更按开发手册冷启动。重载后查看控制台并使用新物品、新批次或新植株验收。

## 末地效果平衡（config.yml）

- `passives.mint-magic-only: false`：默认对所有伤害生效。改为 `true` 只减免 `minecraft:magic` 和 `minecraft:indirect_magic`。不影响直视末影人的保护。
- `passives.void-erosion.prevent-death`、`bypass-armor`、`bypass-resistance` 默认均为 `true`，分别控制保命、穿透护甲、穿透魔法减伤和抗性。不影响牛奶不可解除的规则。完全穿甲先于部分穿甲处理。
- `passives.void-erosion.max-ticks: 0`：默认不截短已有或新获状态。设为正数可限定剩余时长（例如 1200 为 60 秒），覆盖食物、饭袋、热食、隐藏层及旧存档。`0` 不限制，最大 2147483647。调低后重载会截短已生效的计时，调高不补回已截短时间。此项限制单次可储存的时间，不是再次进食的冷却。
