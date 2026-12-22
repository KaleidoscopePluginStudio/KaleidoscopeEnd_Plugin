# 📘 森罗物语 · 末地 配置与开发手册

> **服主入口**：[配置字段表、默认值、范围与重载方式](SETTINGS.md) · [本模块作物 ID 与产量设置](SETTINGS.md#planting)。下文保留 CE 行为与配方的详细写法。

> 返回主说明文档：[README.md](../README.md) · 前置核心文档：[森罗厨房配置手册](https://github.com/KaleidoscopePluginStudio/KaleidoscopeCookery_Plugin/blob/main/docs/CONFIGURATION_GUIDE.md)

## 基本标识与前置

| 项目 | 说明 |
| --- | --- |
| **包名** | `ict.minesunshineone.end` |
| **主类** | `ict.minesunshineone.end.plugin.KaleidoscopeEndPlugin` |
| **引导类（Bootstrap）** | `ict.minesunshineone.end.bootstrap.EndBootstrap`（负责 `kaleidoscope-lib` ABI 校验与内置数据包注册） |
| **命名空间** | `kaleidoscope_end:` |
| **纯展示模型命名空间** | `show:kaleidoscope_end/...` |
| **必需前置** | **CraftEngine `26.11`** + **同版本 `KaleidoscopeCookeryPlugin`**（提供共享库 `net.kaleidoscope:kaleidoscope-lib`，API 等级 `>= 14`） |
| **服务端平台** | Paper / Folia，Minecraft `1.21.1–26.3`，Java 21+ |

> ⚠️ 修改物品 / 方块 / 行为 Key 的命名空间时，CraftEngine 端 `.yml` 与资源包内的模型、贴图、语言 Key 必须同步修改，否则运行时将无法解析对应条目。

### 📦 安装方式与多包联装提示

- **完整版（开箱即用）**：从 [Releases](https://github.com/KaleidoscopePluginStudio/KaleidoscopeEnd_Plugin/releases) 下载 `KaleidoscopeEndPlugin-<版本>.jar`，放入 `plugins/` 重启即可，插件会自动释放并托管 CraftEngine 内容包至 `plugins/CraftEngine/resources/kaleidoscope_end/`。
- **精简版 + 外置资源包（拆包部署）**：从 [Releases](https://github.com/KaleidoscopePluginStudio/KaleidoscopeEnd_Plugin/releases) 下载 `KaleidoscopeEndPlugin-<版本>-slim.jar` 与 `KaleidoscopeEndPlugin-<版本>-resourcepack.zip`（或取用 [`external-pack`](https://github.com/KaleidoscopePluginStudio/KaleidoscopeEnd_Plugin/tree/external-pack) 分支）。`-slim.jar` 仅内置 `configuration/` 与 `compat/` 配置，不含贴图/模型/音频；需将 `*-resourcepack.zip`（内含 `kaleidoscope_end/resourcepack/` 前缀）直接解压合并至 `plugins/CraftEngine/resources/` 后执行 `/ce reload all`。
- **多包联装方块配额**：同时安装多款森罗系列插件时，建议停服备份后将 `plugins/CraftEngine/config.yml` 中的 `block.serverside-blocks` 调至 `16000` 及以上（已有更高值请勿下调），再冷启动。
- **关键方块自检**：每次 CraftEngine 加载完成后，插件会自动检查 `end_stove`、`end_salad`、`void_tea`、`suspicious_end_stone`、`ender_mint` 五个核心方块是否成功注册，缺失时会在控制台输出告警。

---

## ⚙️ `config.yml`、指令与权限

插件主配置文件位于 `plugins/KaleidoscopeEndPlugin/config.yml`，用于配置运行时玩法开关；玩法数值（如虚空附魔概率/伤害系数 `void_combat.yml`、食物效果 `food_effects.yml`、考古战利品 `archaeology.yml` 与菜谱配方）均托管于 CraftEngine 内容包，修改后执行 `/ce reload all` 即可热重载生效。

`features` 是运行时玩法开关，旧配置缺项保持开启（两个龙蛋开关除外），不会改写已有配置文件。除附魔与海螺开关需要完整重启外，修改后执行 `/ce reload all` 或仅重载本插件 `/ke reload`。

```yaml
features:
  void-conch-double-roll: true  # 海螺双重抽取与合并，完整重启生效。
  void-conch-extra-enchantment: true  # 海螺额外虚空附魔，完整重启生效。
  endermite-feeding: true  # 允许紫水晶碎片喂养和引诱末影螨；已喂养状态及进行中的繁殖保留。
  chorus-flower-shearing: true  # 允许剪刀右键采收紫颂花瓣。
  food-effects: true  # 末地食物效果表，不改原版物品组件或已获得的状态。
  special-plant-worldgen: true  # 新区域生成梦境浆果和末影薄荷。
  suspicious-block-worldgen: true  # 生成可疑末地石，不影响已有方块的考古。
  suspicious-dragon-egg-generation: true  # 只替换新生成的龙蛋方块，不额外生成龙蛋。
  suspicious-dragon-egg-inventory-conversion: true  # 转换击杀者主背包和快捷栏内的全部普通龙蛋。
```

海螺的两项能力独立生效，均受厨房的 `features.custom-enchantments` 总开关限制。厨房 `enchantments.yml` 单独控制四种虚空附魔。关闭其中一种后，其机制和海螺抽取同时停用，图鉴只列实际可以抽到的附魔。两项能力都不可用时隐藏海螺强化页面。详见[服主手册](SETTINGS.md)。

两个龙蛋开关独立生效，未填写的那一项沿用 `suspicious-block-worldgen`。若只想保留击杀者原有的普通龙蛋，将 `suspicious-dragon-egg-inventory-conversion` 设为 `false`，执行 `/ke reload`。

### 指令一览

| 指令 | 权限节点 | 说明 |
| --- | --- | --- |
| `/ke recipes [设备] [页码]` | `kaleidoscope_end.recipe.browse` | 玩家打开森罗末地配方中心 GUI（或直达指定工坊）；控制台分页输出文本列表 |
| `/kerecipe [设备]` | `kaleidoscope_end.recipe.browse` | 玩家快捷打开森罗末地配方指南，支持 Tab 补全工坊 ID |
| `/ke status` | 无需特殊权限 | 查看已加载的 `kaleidoscope_end:` 物品数及 `food_effects` 中尚无提供者的效果列表 |
| `/ke give <玩家> <物品ID> [数量]` | `kaleidoscope_end.admin` | 向在线玩家发放末地自定义物品（可省略 `kaleidoscope_end:` 前缀，数量 `1~64`） |
| `/ke reload` | `kaleidoscope_end.admin` | 重载插件配置（CraftEngine 战斗参数、考古表、配方与效果请执行 `/ce reload all`） |

### 权限节点

| 权限节点 | 默认值 | 用途 |
| --- | --- | --- |
| `kaleidoscope_end.recipe.browse` | `op` | 浏览 `/ke recipes` 与 `/kerecipe` 配方界面 |
| `kaleidoscope_end.admin` | `op` | 执行 `/ke give` 与 `/ke reload` |

---

## 📁 配置目录结构

内容包释放于 `plugins/CraftEngine/resources/kaleidoscope_end/`，包根的 `pack.yml` 声明固定命名空间 `namespace: kaleidoscope_end`：

```text
kaleidoscope_end/
├── pack.yml                                固定 namespace 与版本声明
├── .kaleidoscope-managed.properties        托管文件 SHA-256 索引（升级时自动保留本地改动）
├── configuration/                          ← CraftEngine 实际加载的全部 YAML 配置
│   ├── block/
│   │   ├── archaeology.yml                 3 种可疑考古方块（末地石 / 紫珀块 / 龙蛋）与刷扫战利品表
│   │   ├── dish_blocks.yml                 9 道末地摆盘菜方块定义（联装时由 compat/dish-blocks.yml 替换）
│   │   ├── kitchen_blocks.yml              末地炉灶方块定义（联装时由 compat/kitchen-blocks.yml 替换）
│   │   └── tea_blocks.yml                  4 款末地茶杯摆放方块（联装时由 compat/tea-blocks.yml 替换）
│   ├── compat/
│   │   └── cookery.yml                     联装厨房时自动安装：标签、茶杯/茶壶、砧板、炒锅、高汤锅与龙息汤底
│   ├── crop/
│   │   ├── dream_berry.yml                 梦境浆果藤（head/plant 方块 + 展示物品 + 战利品）
│   │   └── ender_mint.yml                  末影薄荷作物（age 0..7 + 展示物品 + 战利品）
│   ├── effect/
│   │   ├── food_effects.yml                全量末地菜肴/茶饮食物效果表（kaleidoscope_end:food_effects）
│   │   └── void_combat.yml                 龙牙刀末地生物名单与虚空附魔概率/倍率/范围（kaleidoscope_end:void_combat）
│   ├── font/
│   │   └── effect_icons.yml                3 种末地效果的 12px 状态栏字体图标（kaleidoscope_end:effects）
│   ├── furniture/
│   │   └── dragon_egg_shell.yml            龙蛋壳含水容器方块定义（kaleidoscope_end:dragon_egg_shell）
│   ├── gui/
│   │   └── categories.yml                  CraftEngine 物品浏览器分类目录（foods / others）
│   ├── item/
│   │   ├── items.yml                       全部 65 项末地物品（联装时由 compat/kitchen-items.yml 替换）
│   │   ├── dish_models.yml                 9 道末地摆盘菜各口数展示模型
│   │   ├── dragon_shell_models.yml         龙蛋壳展示模型（show:kaleidoscope_end/dragon_egg_shell）
│   │   ├── kitchen_models.yml              末地炉灶熄灭/点燃展示模型
│   │   ├── source_chopping_models.yml      砧板切配紫颂果展示模型（show:kaleidoscope_end/chopping_board/chorus_fruit）
│   │   └── tea_models.yml                  4 款末地茶盘多杯组合展示模型
│   ├── loot/
│   │   └── source_materials.yml            紫颂植物方块掉落与末影龙/末影人/末影螨/潜影贝生物掉落表
│   ├── recipe/
│   │   └── crafting.yml                    合成、锻造台升级（龙牙刀/龙牙镰刀/虚空饭袋）、熔炉、烟熏炉与营火配方
│   └── worldgen/
│       ├── archaeology.yml                 可疑末地石 3 种矿脉（small/large/buried）世界生成配置
│       └── source_plants.yml               末影薄荷与梦境浆果藤的末地群系世界生成配置
├── compat/                                 包内联装变体源文件（不直接被 CE 加载，由安装器按环境分发）
│   ├── cookery.yml
│   ├── dish-blocks.yml
│   ├── kitchen-blocks.yml
│   ├── kitchen-items.yml
│   └── tea-blocks.yml
└── resourcepack/                           模型、贴图与语言文件（slim 版需外置解压至此）
    └── assets/kaleidoscope_end/
        ├── lang/                           en_us.json / zh_cn.json
        ├── models/                         item / block 模型（含虚空饭袋空/满条件模型）
        └── textures/                       物品、方块与 mob_effect 贴图
```

### 🔄 `pack/compat/` 联装替换与升级托管机制

安装器 `ContentInstaller` 检测到 `KaleidoscopeCookeryPlugin` 已加载时，自动执行以下 5 组联装分发：

| 源变体文件（包内） | 写入目标路径 | 联装增补内容 |
| --- | --- | --- |
| `compat/cookery.yml` | `configuration/compat/cookery.yml` | 注入 `item_tags`、`tea_cup`、`chopping_board_raws`、`pot_exact_foods`、`stock_exact_foods`、`teapot_result`、`stock_food_raw`（龙息桶汤底）、`conditional_exact_foods` 与 `<1.21.2` 的 `dish_carrier` |
| `compat/kitchen-items.yml` | `configuration/item/items.yml` | 为 9 道摆盘菜挂载 `source_dish_item`、为 4 款末地茶挂载 `source_teacup_item`、为龙牙镰刀挂载 `kaleidoscopecookery:sickle_range_harvest` |
| `compat/kitchen-blocks.yml` | `configuration/block/kitchen_blocks.yml` | 为末地炉灶启用 `kaleidoscopecookery:stove` 行为 |
| `compat/dish-blocks.yml` | `configuration/block/dish_blocks.yml` | 为 9 道摆盘菜挂载 `kaleidoscopecookery:source_dish`（含双方块 `wide: true`）与 `kaleidoscopecookery:source_dish_quality` 品质战利品函数 |
| `compat/tea-blocks.yml` | `configuration/block/tea_blocks.yml` | 为 4 款末地茶杯方块挂载 `kaleidoscopecookery:source_teacup` 行为与多杯 `cups` 状态映射 |

- **本地修改保护**：升级时已修改的托管 YAML 不会被覆盖，新版将以 `<原文件名>.new` 写出供合并，退役旧文件自动备份至 `.retired/`。

---

## 📛 命名规范、🧩 模板与工厂、🏷️ 物品与方块标签

### 命名规范

所有配置 ID 严格遵循 `<命名空间>:<路径>`（仅允许 `[a-z0-9_.-/]`）：

| 前缀 / 写法 | 用途 | 示例 |
| --- | --- | --- |
| `kaleidoscope_end:` | 本插件的物品、方块、行为、自定义配置段、战利品函数、附魔与效果 | `kaleidoscope_end:archaeology` |
| `show:kaleidoscope_end/...` | 纯展示模型物品（用于茶盘、摆盘菜、炉灶、作物与砧板渲染） | `show:kaleidoscope_end/tea_tray/ender_dragon_tea/6_6` |
| `kaleidoscopecookery:` | 森罗厨房前置提供的行为、物品与效果 | `kaleidoscopecookery:source_teacup` |
| `minecraft:` | 原版物品、方块、附魔、状态效果与音效 | `minecraft:end_stone` |
| `craftengine:<ns>:<id>` | 在 `item_tags` 中引用 CraftEngine 自定义物品 | `craftengine:kaleidoscope_end:dragon_tooth_knife` |

### 🧩 CraftEngine 模板与工厂复用

本插件导出的 YAML 以直观展开结构为主，便于精准查阅单条配置；服主如需批量扩写多套茶盘、摆盘菜或可疑考古方块，同样可以直接在 `configuration/` 中使用 CraftEngine 原生的 `templates:`（`template:` / `arguments:` / `merges:` / `overrides:` 与 `${__ID__}`）和 `config_factory#<名称>:`（`instances:` + `blueprint:`）。

### 🏷️ 物品、附魔与方块标签一览

| 标签 ID | 类型与声明位置 | 成员与用途 |
| --- | --- | --- |
| `kaleidoscopecookery:kitchen_knife` | `item_tags`（`compat/cookery.yml`） | 将 `kaleidoscope_end:dragon_tooth_knife` 注册为森罗厨房菜刀 |
| `kaleidoscopecookery:enchantable/kitchen_knives` | `item_tags`（`configuration/tag/enchantable_knives.yml`） | 龙之刃可在附魔台抽取快刀手，或用铁砧合并快刀手附魔书；受厨房 `enchantments.yml` 中 `kaleidoscope_cookery:quick_knife` 控制 |
| `kaleidoscopecookery:caterpillars` | `item_tags`（`compat/cookery.yml`） | 包含 `kaleidoscope_end:end_caterpillar` |
| `c:cooked_rice` | `item_tags`（`compat/cookery.yml`） | `kaleidoscopecookery:cooked_rice`，供末地盖饭配方载体匹配 |
| `kaleidoscope_end:ke_enchantments` | 数据包附魔标签（`enchantment-data.zip`） | 聚合全部 4 项虚空附魔 |
| `kaleidoscope_end:enchantable/sword` / `ranged_weapon` | 数据包物品标签（`enchantment-data.zip`） | 分别限定虚空强袭/回响与虚空射击可附魔武器集合 |
| `minecraft:mineable/pickaxe` | 方块标签（`kitchen_blocks.yml`） | 末地炉灶挖掘工具判定 |

---

## 🎛️ 方块、作物、考古与行为（behaviors）配置参考

### 🔥 末地炉灶 `kaleidoscope_end:end_stove`

位于 `configuration/block/kitchen_blocks.yml`（联装变体），绑定 `kaleidoscopecookery:stove`（`particle_interval: 20`、`particle_count: 1`），具备 `facing`（4 方向）与 `lit`（boolean）共 8 个状态，点燃亮度 `13`，需镐采集（`hardness: 1.5`、`resistance: 6`）。

### 🏺 末地考古系统 `kaleidoscope_end:archaeology`（`ArchaeologyBehavior`）

位于 `configuration/block/archaeology.yml`，支持原版刷子（`minecraft:brush`）持续右键刷扫 10 次发掘 1 件战利品并还原为基底方块：

| 方块 ID | 还原目标（`turns_into`） | 方块状态 | 获取 / 生成方式与特性 |
| --- | --- | --- | --- |
| `kaleidoscope_end:suspicious_end_stone` | `minecraft:end_stone` | `dusted: 0..3`（借 `note_block`） | `worldgen/archaeology.yml` 以 3 种矿脉（`small`/`large`/`buried`）生成于末地全群系（`y = 0..80`），产出钻石、虚空海螺、附魔书、金锭；支持重力下落（下落破坏不掉落物品） |
| `kaleidoscope_end:suspicious_purpur_block` | `minecraft:purpur_block` | `dusted: 0..3`（借 `note_block`） | 产出虚空海螺、潜影壳、钻石、绿宝石、金锭、附魔书；同样受重力下落且不掉落物品 |
| `kaleidoscope_end:suspicious_dragon_egg` | `minecraft:dragon_egg` | 无 `dusted`（借原版 `minecraft:dragon_egg`） | 击杀末影龙时，`ArchaeologyAcquisition` 按两个独立开关分别转换新生成的龙蛋方块和击杀者背包内的普通龙蛋；产出龙蛋液或龙尘；左键瞬移（`ArchaeologyEggTeleport`）保留已锁定的战利品与进度，碰撞箱 `{1,0,1,15,16,15}` |

**行为与自定义附魔战利品函数示例**：

```yaml
behavior:
  type: kaleidoscope_end:archaeology
  turns_into: minecraft:end_stone   # 仅支持 minecraft:end_stone / purpur_block / dragon_egg
  brush_loot:
    pools:
      - rolls: 1.0
        entries:
          - type: item
            item: kaleidoscope_end:void_conch
            weight: 1
          - type: item
            item: minecraft:enchanted_book
            weight: 1
            functions:
              - type: kaleidoscope_end:archaeology_enchantment
                enchantment: minecraft:sharpness
                level:
                  type: uniform
                  min: 1
                  max: 3
```

- 首次刷扫即锁定本次战利品，中途停止后会按游戏刻自动退回刷扫进度（`suspicious_dragon_egg` 除外）。
- 全部 3 种可疑方块均已注册至 `TreasureTargetRegistry` 与 `EndBlockHud`（刷扫进度 > 0 时注视显示 `brushes / 10` 进度条）。

### 🥚 龙蛋壳 `kaleidoscope_end:dragon_egg_shell`

位于 `configuration/furniture/dragon_egg_shell.yml`，由 `DragonEggShellBehavior` 与 `DragonEggShellController` 驱动：

- **8 槽展示容器**：空手/手持非容器物品右键存入（自动合并同类堆叠，最多 8 组），**潜行右键**按槽位依次取出；拒绝嵌套放入容器类物品及 `kaleidoscopecookery:fruit_basket`。
- **含水与渲染**：状态包含 `waterlogged`（boolean，借 `minecraft:barrier` / `minecraft:barrier[waterlogged=true]` + `fluid_state: water`），碰撞箱 `{1,0,1,15,11,15}`，`push_reaction: immoveable`，内部物品通过 `ItemDisplaySlots` 分 2 排 × 4 列可视化陈列；支持方块注视 HUD（`EndBlockHud`）展示当前占用槽位与内容预览。

### 🌿 末影薄荷 `ender_mint`、梦境浆果藤 `dream_berry` 与紫颂花剪采

- **末影薄荷（`crop/ender_mint.yml`）**：行为 `kaleidoscope_end:ender_mint`（`EnderMintBehavior`），通过 `bush_block` 限定种于 `minecraft:end_stone`。具备 `age: 0..7`，支持骨粉加速（`uniform 2..5`）与 `NativeCropGrowth` 原生随机刻；成熟（`age=7`）空手右键收割退回 `age=5`，镰刀范围收割（`EnderMintSickleListener`）退回 `age=0`；破坏享受时运加成（`extra: 1`）。在末地全群系自然生成（`worldgen/source_plants.yml`）。
- **梦境浆果藤（`crop/dream_berry.yml`）**：头端 `kaleidoscope_end:dream_berry_head`（`berries` + `age 0..25`）与茎体 `kaleidoscope_end:dream_berry_plant`（`berries`），由 `DreamBerryBehavior`（继承 `FruitVineBehavior`，向下垂吊）驱动；物品 `kaleidoscope_end:dream_berry` 绑定 `GuardedBlockItemBehavior` 用于悬挂种植；生成于末地石底面，成熟破坏或采摘产出 `dream_berry`。
- **紫颂花剪采（`ChorusFlowerHarvest`）**：手持原版剪刀右键原版 `minecraft:chorus_flower` 可剪下 2 片 `kaleidoscope_end:chorus_petal`（紫颂花瓣），消耗 1 点剪刀耐久并将紫颂花原位转为连通的 `minecraft:chorus_plant`（遵循 AntiGriefLib 领地保护）。

### 🍽️ 9 道末地摆盘菜（NBT 品质与 2 格宽菜肴）

联装森罗厨房后，`configuration/block/dish_blocks.yml` 为 9 道摆盘菜挂载 `kaleidoscopecookery:source_dish`（物品挂载 `source_dish_item`），品质存于 NBT 并通过 `kaleidoscopecookery:source_dish_quality` 在满口（`bites=0`）破坏时还原：

| 菜肴 ID | 总口数（`bites`） | 每口营养 / 饱食系数 | 满饱可食 | 特殊尺寸 / 属性 | 非满口退还容器 |
| --- | --- | --- | --- | --- | --- |
| `kaleidoscope_end:end_salad` | `3` | `3` / `0.667` | `false` | 标准 1×1 | `minecraft:bowl` |
| `kaleidoscope_end:dark_dragon_steak` | `4` | `6` / `0.8` | `false` | 标准 1×1 | `minecraft:bowl` |
| `kaleidoscope_end:optic_nerve_sweet_and_sour_pork` | `3` | `5` / `0.8` | `true` | 标准 1×1 | `minecraft:bowl` |
| `kaleidoscope_end:void_mutton_steak` | `3` | `4` / `1.2` | `true` | 标准 1×1 | `minecraft:bowl` |
| `kaleidoscope_end:end_caterpillar_sashimi` | `3` | `5` / `1.8` | `true` | 标准 1×1 | `minecraft:bowl` |
| `kaleidoscope_end:dragon_head_with_sauce` | `7` | `6` / `0.8` | `false` | **`wide: true`（2 格宽双方块）**，额外属性 `position` | `minecraft:bowl` |
| `kaleidoscope_end:dark_dragon_egg_stew` | `4` | `4` / `1.8` | `false` | 龙蛋壳碰撞箱（高 11px） | `kaleidoscope_end:dragon_egg_shell` |
| `kaleidoscope_end:dragon_egg_custard` | `3` | `5` / `1.8` | `false` | 龙蛋壳碰撞箱（高 11px） | `kaleidoscope_end:dragon_egg_shell` |
| `kaleidoscope_end:dragon_egg_ice_cream` | `3` | `5` / `1.8` | `true` | 龙蛋壳碰撞箱（高 11px） | `kaleidoscope_end:dragon_egg_shell` |

### 🍵 4 款末地茶杯与茶壶冲泡（`tea_blocks.yml`）

联装后，4 款末地茶饮同时注册至 `configuration/compat/cookery.yml` 的 `tea_cup:` 与 `teapot_result:`（使用对应茶包 + 水在茶壶中 `time: 240` 冲泡，`fixed_servings: 12`），方块定义位于 `configuration/block/tea_blocks.yml`，绑定 `kaleidoscopecookery:source_teacup`（潜行右键放置 `source_teacup_item`）：

| 茶饮 ID | 最大杯数（`max-cups`） | `cups` 状态数量与格式 | 对应茶包 |
| --- | --- | --- | --- |
| `kaleidoscope_end:void_tea`（虚空茶） | `4` | 10 态（`1_1`..`4_4`，格式 `<总杯数>_<剩余有茶杯数>`） | `void_tea_bag` |
| `kaleidoscope_end:ender_mint_tea`（末影薄荷茶） | `4` | 10 态（`1_1`..`4_4`） | `ender_mint_tea_bag` |
| `kaleidoscope_end:chorus_flower_tea`（紫颂花茶） | `4` | 10 态（`1_1`..`4_4`） | `chorus_flower_tea_bag` |
| `kaleidoscope_end:ender_dragon_tea`（末影龙茶） | **`6`** | **21 态**（`1_1`..`6_6`） | `ender_dragon_tea_bag` |

---

## 🌌 装备、梦境机制、附魔与效果参考

### ⚔️ 核心装备与功能物品

| 物品 ID | 获取与关键机制 |
| --- | --- |
| `kaleidoscope_end:dragon_tooth_knife`（龙之刃 / 龙牙刀） | 锻造台由 `ender_dragon_smithing_template` + `kaleidoscopecookery:netherite_kitchen_knife` + `dragon_dust` 升级；耐久 `3542`、基础攻击 `+13.0`、攻速 `-2.4`、防火；`knife.yml` 注册使用 `dragon_tooth` 在铁砧修复；列入 `#kaleidoscopecookery:kitchen_knife`，可附快刀手 I / II；在**末地维度**或攻击 `void_combat.yml` 中 `extra_end_mobs` 时**伤害 ×3** |
| `kaleidoscope_end:dragon_tooth_sickle`（龙牙镰刀） | 锻造台由 `ender_dragon_smithing_template` + `kaleidoscopecookery:sickle` + `dragon_tooth` 升级（`merge_components: true` 保留附魔）；耐久 `3542`、基础攻击 `+10.0`、防火；`DragonToothSickleAnvilListener` 支持用 `dragon_tooth` 铁砧修复；联装挂载 `kaleidoscopecookery:sickle_range_harvest`（`radius: 2`、`height: 2`、`cooldown: 10`、`chain_same_crop: true`、`bonus_drop_fraction: 0.5`） |
| `kaleidoscope_end:void_lunch_bag`（虚空饭袋） | 锻造台由 `ender_dragon_smithing_template` + `kaleidoscopecookery:transmutation_lunch_bag` + `void_conch` 升级（自动迁移旧版 `minecraft:bundle_contents`）；绑定 `kaleidoscope_end:void_lunch_bag`（`VoidLunchBagBehavior`/`Contents`/`Eating`/`Listener`）：最多存放 **256 组**不同堆叠（序列化安全上限 1 MB）的含食物组件物品或可饮用普通药水（`minecraft:potion`），背包内合并叠加，右键自动切换至 `void_lunch_bag_eating` / `void_lunch_bag_drinking` 直接食用或饮用，动态渲染最多 8 行内容预览 Lore 与空/满 `custom_model_data` 模型 |
| `kaleidoscope_end:void_conch`（虚空海螺） | 基底 `minecraft:lapis_lazuli`，可直接放入附魔台青金石槽。由 `ConchEnchantingCompat` 接管附魔列表：触发**双重附魔抽取与合并**（相同附魔等级 +1 且不超过最高等级，冲突附魔自动过滤），并有 **60% 概率**额外附加 1 项兼容的末地专属虚空附魔（支持对普通书生效） |
| `kaleidoscope_end:dragon_breath_bucket`（龙息桶） | 绑定 `kaleidoscope_end:dragon_breath_bucket`（`DragonBreathBucketBehavior` + `DragonBreathBucketHook`）：空铁桶右键收集末影龙吐息云或龙息桶倒出的龙息云，并在 NBT 的 `radius` 记录半径；右键方块倾倒生成持续 `600` tick、附加瞬间伤害 II 的龙息云并返还空桶；同时注册于 `compat/cookery.yml` 的 `stock_food_raw.liquid` 作为高汤锅龙息汤底 |
| `kaleidoscope_end:dragon_dust`（龙尘） | 绑定 `kaleidoscope_end:dragon_dust`（`DragonDustBehavior`）：复用原版骨粉催熟逻辑但**不消耗物品本身**，成功催熟后进入 `100` tick（5 秒）冷却（`minecraft:use_cooldown`），自动校验区块归属与 AntiGriefLib 领地权限 |

### 🐛 末影螨养殖（`EndermiteFarming`）

- 手持 `minecraft:amethyst_shard`（紫水晶碎片）可吸引附近未进入求偶期的末影螨，右键喂食消耗 1 枚碎片，使末影螨进入 `600` tick 求偶状态（标记 `kaleidoscope_end:endermite_fed` 永久禁止远距离刷消失，且不再因 `CLOSEST_PLAYER` 主动攻击玩家）。
- 8 格内两只求偶末影螨贴近 60 tick 后繁殖出新末影螨并触发 `EntityBreedEvent`，双亲进入 `6000` tick 繁殖冷却。

### ✨ 3 种末地自定义状态效果与梦境机制（`EndEffects` / `DreamHooks`）

| 效果 ID | 类别 | 颜色 RGB | 核心机制 |
| --- | --- | --- | --- |
| `kaleidoscope_end:dream`（梦境） | 有益 | `#FFFFFF`（`16777215`） | `DreamHooks` 挂钩实体移动逻辑，使玩家在空气中以流体游动方式随视角俯仰平滑漂浮（`EndEffectRules.dreamLookVelocity`：`vy + (lookY - vy) × 0.06`）；免疫摔落伤害（若同时启用 `void_erosion` 保命且当前血量 `<= 1` 则不免伤）；授予成就 `kaleidoscope_end:dream`；向增强客户端同步 `dream_motion/tracked_v1` |
| `kaleidoscope_end:void_erosion`（虚空侵蚀） | 有益 | `#4B0082`（`4915330`） | **不可被牛奶清除**（`curable=false`）；攻击通过 `DamageArmorHooks`（`ARMOR` 与 `MAGIC` 阶段优先级 `0`，完全穿透优先于部分穿透，默认不限制剩余时长）穿透目标护甲与魔法减伤；授予成就 `kaleidoscope_end:void_erosion` |
| `kaleidoscope_end:mint`（薄荷） | 有益 | `#DA70D6`（`14315734`） | 取消末影人对视激怒事件（`EndermanAttackPlayerEvent`）；默认将所受伤害降至 `20%`，`passives.mint-magic-only: true` 可改为只减免魔法伤害；与其他已接入的百分比减伤默认取最强一项 |

### 🔮 4 项虚空附魔与 `kaleidoscope_end:void_combat` 参数

`EndBootstrap` 在启动引导阶段注册 `enchantment-data.zip`（含 4 项虚空附魔与 10 项 `kaleidoscope_end:*` 成就），战斗数值全部由 `configuration/effect/void_combat.yml`（`VoidCombatSettings`）驱动：

| 附魔 ID | 适用装备 | 最高等级 | 互斥 | 默认机制与参数（`void_combat.yml`） |
| --- | --- | --- | --- | --- |
| `kaleidoscope_end:void_assault`（虚空强袭） | 剑类（主手） | `III` | `void_echo` | 命中时 `void_assault_chance`（默认 `0.15`）概率使伤害乘以 `void_assault_base_multiplier + level`（默认 `1.0 + 等级`）并播放末影人瞬移音效 |
| `kaleidoscope_end:void_echo`（虚空回响） | 剑类（主手） | `IV` | `void_assault` | 命中时 `void_echo_chance`（默认 `0.25`）概率在 `void_echo_radius`（默认 `4.0` 格）内产生监守者音爆粒子与范围 `SONIC_BOOM` 伤害：`incoming × (0.4 + (lv-1)×0.15) + 2.0 + (lv-1)×1.0` |
| `kaleidoscope_end:void_shot`（虚空射击） | 弓 / 弩（主副手） | `IV` | — | 射出箭矢记录等级，命中时 `void_shot_chance`（默认 `0.15`）概率使伤害乘以 `void_shot_base_multiplier + level`（默认 `1.0 + 等级`） |
| `kaleidoscope_end:void_walker`（虚空行者） | 靴子 | `I` | — | 由 `WalkerEnchantments.Mode.VOID` 驱动，在末地高空/虚空行走时于脚下凝结临时踏脚方块 |

### 🍲 食物效果配置 `kaleidoscope_end:food_effects`（`SourceFoodEffectProfiles`）

位于 `configuration/effect/food_effects.yml`，语法与森罗系列一致：
- 支持 `effects`（`id` / `duration` / `amplifier` / `probability`）、`declared_effects` 与 `source_quality`（`true` 时读取 `kaleidoscopecookery:dish_quality.quality` `0..3` 按倍率 `1.2 / 0.9 / 0.6 / 0.3` 缩放有限正时长）。
- **永久原版效果**：当 `source_quality: true` 且效果为 `minecraft:` 命名空间时，`duration: -1` 表示永久持续（如 `kaleidoscope_end:dragon_souffle` 的永久力量 II / 抗性提升 II / 生命恢复 II），缩放策略 `SCALE_FINITE` 会保持 `-1` 不变。
- 部分原版效果（如 `ender_dragon_tea` 的力量 III / 抗性 III / 恢复 III）直接挂在 `items.yml` 的 `events: [on: consume]` 上，同时在 `food_effects.yml` 以 `effects: []` + `declared_effects` 声明给保鲜机制识别。

### 📖 内嵌菜谱指南（`EndRecipeGuide`）

通过 `/kerecipe` 或 `/ke recipes` 可打开森罗末地配方中心（同步接入森罗厨房总食谱中心），包含 3 个工坊：

| 工坊 ID | 显示名称 | 展示内容 |
| --- | --- | --- |
| `smithing` | 末地锻造升级 | 读取 `kaleidoscope_end:` 全部 `smithing_transform` 配方（龙之刃、龙牙镰刀、虚空饭袋） |
| `archaeology` | 可疑方块考古 | 动态读取 3 种可疑方块的 `ArchaeologyBehavior` 战利品池、数量区间、附魔范围与精确权重百分比 |
| `void_conch` | 虚空海螺附魔强化 | 展示虚空海螺双重合并规则与 4 项虚空附魔适用装备及效果说明 |

---

## 🛠️ 常见改动怎么做

### 1. 调整虚空附魔概率、伤害倍率与龙牙刀 3 倍增伤生物名单

编辑 `plugins/CraftEngine/resources/kaleidoscope_end/configuration/effect/void_combat.yml`（全包仅允许存在 1 个条目），改完执行 `/ce reload all`：

```yaml
kaleidoscope_end:void_combat:
  kaleidoscope_end:source:
    extra_end_mobs:                    # 龙牙刀在非末地维度也能触发 3 倍伤害的目标实体列表
      - minecraft:enderman
      - minecraft:endermite
      - minecraft:shulker
      - minecraft:ender_dragon
    void_assault_chance: 0.20          # 0..1
    void_assault_base_multiplier: 1.0  # 1..100
    void_shot_chance: 0.20             # 0..1
    void_shot_base_multiplier: 1.0     # 1..100
    void_echo_chance: 0.30             # 0..1
    void_echo_percent_damage: 0.4      # 0..10
    void_echo_percent_damage_per_level: 0.15
    void_echo_flat_damage: 2.0         # 0..100
    void_echo_flat_damage_per_level: 1.0
    void_echo_radius: 4.0              # 0..64
```

### 2. 调整末地菜肴与茶饮的食物效果

编辑 `configuration/effect/food_effects.yml`，例如把末地沙拉的梦境时长从 `1800` tick 调整为 `3600` tick，并关闭品质缩放：

```yaml
kaleidoscope_end:food_effects:
  kaleidoscope_end:end_salad:
    effects:
      - id: kaleidoscope_end:dream
        duration: 3600
        probability: 1.0
        amplifier: 0
    declared_effects:
      - kaleidoscope_end:dream
    source_quality: false
```

若目标为 9 道摆盘菜之一，请同步修改 `configuration/block/dish_blocks.yml` 中该方块 `behavior.effects`，然后执行 `/ce reload all`。

### 3. 增改可疑方块的考古战利品或概率权重

编辑 `configuration/block/archaeology.yml`，修改目标方块 `behavior.brush_loot.pools[0].entries`：

```yaml
          - type: item
            item: kaleidoscope_end:void_conch
            weight: 3                  # 提高虚空海螺在权重池中的占比
          - type: item
            item: minecraft:enchanted_book
            weight: 1
            functions:
              - type: kaleidoscope_end:archaeology_enchantment
                enchantment: minecraft:unbreaking
                level:
                  type: uniform
                  min: 2
                  max: 3
```

保存后执行 `/ce reload all`，`/kerecipe archaeology` 里的概率预览也会同步自动重算。

### 4. 调整末地茶杯、茶壶冲泡或厨房联装菜谱

编辑 `configuration/compat/cookery.yml`：
- **茶壶冲泡时长与份数**：修改 `teapot_result:` 下对应条目的 `time` 与 `fixed_servings`（默认 `240` tick / `12` 杯）。
- **炒锅 / 高汤锅菜谱**：修改 `pot_exact_foods:`、`stock_exact_foods:` 或 `conditional_exact_foods:`（如 `void_conch_noodle_soup`）；高汤锅龙息汤底声明在 `stock_food_raw.liquid`。
- **生物与紫颂植物掉落**：编辑 `configuration/loot/source_materials.yml`（如调整紫颂植物 `0.01` 概率掉落末地毛毛虫，或末影龙必掉 `dragon_tooth`）。

### 5. 调整龙牙镰刀范围收割参数

编辑 `configuration/item/items.yml`（联装变体生效后的文件）中 `kaleidoscope_end:dragon_tooth_sickle` 的 `behavior:`：

```yaml
    behavior:
      type: kaleidoscopecookery:sickle_range_harvest
      radius: 2                # 水平收割半径（格）
      height: 2                # 垂直收割范围（格）
      cooldown: 10             # 收割冷却（tick）
      chain_same_crop: true    # 是否连锁收割同类成熟作物
      bonus_drop_fraction: 0.5 # 额外增产掉落比例
```

---

## 🌐 多语言、MC 1.21.1–26.3 版本组件门控与客户端增强

### 🌐 多语言与状态栏图标

- 语言文件位于 `resourcepack/assets/kaleidoscope_end/lang/`，内置 **`zh_cn.json`** 与 **`en_us.json`**，随玩家客户端语言自动切换。
- 3 种末地自定义效果图标注册于 `configuration/font/effect_icons.yml`（字体 `kaleidoscope_end:effects`，`height: 12`、`ascent: 10`，对应贴图 `textures/mob_effect/dream.png`、`mint.png`、`void_erosion.png`）。

### 🧩 MC 1.21.1–26.3 版本组件门控

| 版本守卫 | 作用与注意事项 |
| --- | --- |
| `$$>=26.3` / `$$<26.3` | 普通食物在 `26.3+` 显式 `remove_components: [minecraft:compostable]` 避免苹果基底误可堆肥，作物类则声明 `minecraft:compostable`；世界生成 `worldgen/archaeology.yml`、`worldgen/source_plants.yml` 与烟熏炉默认时长（200 vs 100）均按 `26.3` 分支 |
| `$$>=1.21.5` | 为龙牙刀、龙牙镰刀补充 `minecraft:weapon` 组件 |
| `$$>=1.21.2` / `$$<1.21.2` | `1.21.2+` 使用 `minecraft:damage_resistant`、`minecraft:enchantable`、`minecraft:consumable` 与 `use_remainder`；`1.21.1` 回退为 `minecraft:fire_resistant`、茶饮 `minecraft:food` 及 `compat/cookery.yml` 中的 `dish_carrier` 退还容器表 |

### ✨ 可选客户端增强模组（`KaleidoscopeClientEnhanced_Mod`）

玩家使用原版客户端即可体验全部末地内容；若安装可选开源 Fabric 模组 [**KaleidoscopeClientEnhanced_Mod**](https://github.com/KaleidoscopePluginStudio/KaleidoscopeClientEnhanced_Mod)（支持 MC `1.21–26.3`，无需 Fabric API），将额外解锁：
- **原版右上角 24×24 状态效果 HUD 与物品栏效果面板**：原生显示梦境、虚空侵蚀与薄荷 3 种状态效果的图标与剩余时间。
- **梦境空气游动客户端预测**：服务端通过 `dream_motion/tracked_v1` 频道同步梦境状态，消除高延迟下的漂浮拉回感。
- **注视方块 HUD 卡片（`ict_kaleidoscope:block_hud/v1`）**：由 `EndBlockHud` 提供实时数据，注视**龙蛋壳**显示已用槽位（`X / 8`）与内部物品网格预览，注视正在刷扫的**可疑方块**显示 `刷扫进度（X / 10）` 进度条。

## 分模块物品、配方和效果开关

CE 加载后，本插件目录自动生成三份文件。**优先在本插件目录改，执行 `/ce reload all`**。单独重载本插件的 `config.yml` 不会重新编译 CE 配方或食物表。

| 文件 | 改法 |
| --- | --- |
| `items.yml` | 找到完整物品 ID，把 `craftable` 改为 `false` 禁止新制作；`food-effects: false` 禁用插件食用效果。不会创建原本不存在的配方，不回收库存。 |
| `recipes.yml` | 找到完整配方 ID，把 `true` 改为 `false`，仅限制这条路线。若已有旧版 `recipes:` 工作站配置，原文件保留，开关写入 `recipe-switches.yml`。 |
| `effects.yml` | 每个食品 ID 默认是 `[]`，沿用 CE。需要覆盖时替换成列表，字段为 `effect` 和 `duration-ticks`、`amplifier`、`probability` 中的至少一项；分档表可指定 `quality: 1..6`。支持的状态看条目前注释与原表。 |

本地文件顶层直接写完整 ID，不要加 `items:` 等外层节点。新增 ID 在 CE 重新加载后自动追加，不重排旧项，不清除退役 ID。`items.yml` 旧条目会补齐缺少的开关（默认 `true`），保留原有值和注释。重载遇到非法字段或值时，只保留出错文件上次有效的规则；首次启动没有有效历史时按默认规则处理。删除整份文件会恢复该文件的默认值。不要把旧的全局列表格式直接复制到模块文件。

### 单件物品的七个开关

以下为格式示例，实际使用时修改已生成的对应 ID，不要重复添加同名条目：

```yaml
example:food:
  enabled: true          # 整件物品的插件功能总开关
  craftable: true        # 新制作，不影响库存
  usable: true           # 手持右键使用，也控制下面的食用、放置、主动能力
  consumable: true       # 允许食用或饮用
  placeable: true        # 允许玩家放置方块、家具和已接入的摆盘
  food-effects: true     # 插件食用效果，不改原版食物组件
  special-effects: true  # 已接入的额外能力，不等同于食用效果表
```

所有字段默认 `true`。只禁制作时改 `craftable`；允许摆放但不准食用时只关 `consumable`；保留饮食和摆放、仅关闭额外能力时改 `special-effects`。`enabled: false` 同时关闭制作、右键、食用、摆放和插件效果，**不会**注销 CE 的 ID、清空库存、删除世界内已有方块或移除玩家已有状态。取回已有成品不属于新制作。通用开关不拦截第三方直接改世界、命令发放、原版装备属性、普通近战或全部自动化；没有对应能力的物品不会因为 `true` 得到新玩法。

`special-effects` 只对使用了共享判定的特殊机制生效，例如包子投掷、烤串特殊被动、酒品溅射、玩偶投掷。已放置的容器与设备继续按各自规则处理库存与取回。`usable: false` 不会自动禁止新制作；不需要两个功能时请同时关闭 `craftable` 或使用 `enabled: false`。全局 `gameplay.yml` 的 `items` 列表也支持相同七项，但仍使用 `- id: ...` 列表格式。修改后执行 `/ce reload all`。

厨房 `gameplay.yml` 中已有的全局配置不需要迁移。任一禁令都生效，`true` 不会重新开启另一个文件已禁止的功能。效果先匹配精确品质，再匹配无档位；完全相同的目标以全局覆盖为准。原料、产量、加工时间、原版食用组件和新增状态仍在 CE 修改。

## 单件物品能否制作、效果与本模块参数

在厨房插件的 `plugins/KaleidoscopeCookeryPlugin/gameplay.yml` 中，`items` 按完整物品 ID 设置 `craftable: false` 或 `food-effects: false`。只关某条路线用 `crafting.disabled-recipes`，按产物禁用用 `crafting.disabled-results`。`effects.overrides` 可按物品和已有状态覆盖时长、等级、概率，详见厨房配置手册。禁用制作不删除已有物品，也不限制管理员发放。修改后执行 `/ce reload all`。

以下是本插件 `config.yml` 中的默认参数。已有文件缺项时使用默认值；请合并到原有同名段，不要重复顶层键。一般修改后执行 `/ce reload all`。

```yaml
passives:
  mint-damage-multiplier: 0.2  # 0~1，薄荷生效时保留的伤害比例
  mint-magic-only: false       # true 时薄荷仅减免魔法伤害
  dream-vertical-factor: 0.06  # 0~1
  void-erosion:
    prevent-death: true
    bypass-armor: true
    bypass-resistance: true
    max-ticks: 0               # 0 不限制；正数限定虚空侵蚀最大剩余时长（tick）
```

比例字段按小数填写（`0..1`）；`void-erosion.max-ticks` 调低后执行 `/ke reload` 会即时截短在线玩家已生效的剩余时长。
