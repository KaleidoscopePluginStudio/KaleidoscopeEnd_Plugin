package ict.minesunshineone.end.ui;

import ict.minesunshineone.end.block.ArchaeologyBehavior;
import net.kaleidoscope.lib.recipe.RecipeEntry;
import net.kaleidoscope.lib.recipe.RecipeHub;
import net.kaleidoscope.lib.ui.GuiIcons;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.item.recipe.CustomSmithingTransformRecipe;
import net.momirealms.craftengine.core.item.recipe.Ingredient;
import net.momirealms.craftengine.core.item.recipe.Recipe;
import net.momirealms.craftengine.core.item.recipe.RecipeManager;
import net.momirealms.craftengine.core.item.recipe.RecipeType;
import net.momirealms.craftengine.core.plugin.CraftEngine;
import net.momirealms.craftengine.core.util.Key;
import net.momirealms.craftengine.core.util.UniqueKey;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

public final class EndRecipeGuide {
    private static final String NAMESPACE = "kaleidoscope_end";
    private static final List<String> ARCHAEOLOGY_BLOCKS = List.of(
            "suspicious_end_stone",
            "suspicious_purpur_block",
            "suspicious_dragon_egg"
    );

    private EndRecipeGuide() { }

    public static List<RecipeHub.Station> stations() {
        return List.of(
                RecipeHub.Station.of(
                        "smithing",
                        "末地锻造升级",
                        "minecraft:smithing_table",
                        List.of("使用末影龙锻造模板在锻造台升级厨刀", "保留原装备组件并强化为龙之刃"),
                        EndRecipeGuide::smithingEntries
                ),
                RecipeHub.Station.of(
                        "archaeology",
                        "可疑方块考古",
                        "minecraft:brush",
                        List.of("使用刷子刷扫末地可疑方块发掘珍稀战利品", "展示全部可能产出、数量区间与权重概率"),
                        EndRecipeGuide::archaeologyEntries
                ),
                RecipeHub.Station.of(
                        "void_conch",
                        "虚空海螺附魔强化",
                        "kaleidoscope_end:void_conch",
                        List.of("附魔台以虚空海螺替代青金石触发双重附魔合并", "60% 概率附加末地专属虚空附魔"),
                        EndRecipeGuide::voidConchEntries
                )
        );
    }

    public static Set<String> stationIds() {
        return Set.of("smithing", "archaeology", "void_conch");
    }

    public static List<String> describe(String station) {
        List<String> lines = new ArrayList<>();
        for (RecipeHub.Station entry : stations()) {
            if (!"all".equalsIgnoreCase(station) && !entry.id().equalsIgnoreCase(station)) {
                continue;
            }
            for (RecipeEntry recipe : entry.snapshot()) {
                String inputs = recipe.inputs().stream()
                        .map(slot -> String.join("/", slot.choices()) + (slot.count() > 1 ? " ×" + slot.count() : ""))
                        .collect(Collectors.joining(" + "));
                lines.add(entry.title() + ": " + inputs + " → " + recipe.result().itemId() + " ×" + recipe.result().count());
            }
        }
        return lines;
    }

    private static List<RecipeEntry> smithingEntries() {
        RecipeManager manager = CraftEngine.instance().recipeManager();
        List<RecipeEntry> list = new ArrayList<>();
        for (Recipe recipe : manager.recipesByType(RecipeType.SMITHING)) {
            if (!NAMESPACE.equals(recipe.id().namespace()) || !(recipe instanceof CustomSmithingTransformRecipe smithing)) {
                continue;
            }
            List<String> templateIds = ingredientIds(smithing.template());
            List<String> baseIds = ingredientIds(smithing.base());
            List<String> additionIds = ingredientIds(smithing.addition());
            if (baseIds.isEmpty()) {
                continue;
            }
            RecipeEntry.Builder builder = RecipeEntry.builder(
                            smithing.id().asString(),
                            smithing.result().item().id().asString(),
                            clampCount(smithing.result().count())
                    )
                    .ordered(true)
                    .note("在锻造台按顺序放入：锻造模板 → 基底装备 → 升级材料")
                    .searchTerm("锻造")
                    .searchTerm("smithing")
                    .searchTerm("龙之刃")
                    .searchTerm("龙牙刀");
            if (!templateIds.isEmpty()) {
                builder.input(new RecipeEntry.InputSlot(
                        templateIds,
                        clampCount(smithing.template().count()),
                        false,
                        null,
                        List.of("锻造台槽位 1：锻造模板")
                ));
            }
            builder.input(new RecipeEntry.InputSlot(
                    baseIds,
                    clampCount(smithing.base().count()),
                    false,
                    null,
                    List.of("锻造台槽位 2：基底装备")
            ));
            if (!additionIds.isEmpty()) {
                builder.input(new RecipeEntry.InputSlot(
                        additionIds,
                        clampCount(smithing.addition().count()),
                        false,
                        null,
                        List.of("锻造台槽位 3：升级材料")
                ));
            }
            if (smithing.mergeComponents()) {
                builder.note("升级时保留原基底装备的附魔与自定义数据");
            }
            list.add(builder.build());
        }
        list.sort(Comparator.comparing(RecipeEntry::id));
        return list;
    }

    private static List<RecipeEntry> archaeologyEntries() {
        List<RecipeEntry> list = new ArrayList<>();
        for (String name : ARCHAEOLOGY_BLOCKS) {
            Key key = Key.of(NAMESPACE + ":" + name);
            BlockDefinition def = CraftEngineBlocks.byId(key);
            if (def == null) {
                continue;
            }
            ArchaeologyBehavior behavior = ArchaeologyBehavior.from(def.defaultState());
            if (behavior == null) {
                continue;
            }
            List<ArchaeologyBehavior.LootPreview> previews = behavior.lootPreviews();
            if (previews.isEmpty() && behavior.emptyPurpurLoot()) {
                BlockDefinition fallbackDef = CraftEngineBlocks.byId(Key.of(NAMESPACE + ":suspicious_end_stone"));
                ArchaeologyBehavior fallback = fallbackDef == null ? null : ArchaeologyBehavior.from(fallbackDef.defaultState());
                if (fallback != null) {
                    previews = fallback.lootPreviews();
                }
            }
            String blockTitle = switch (name) {
                case "suspicious_end_stone" -> "可疑末地石 · 考古战利品";
                case "suspicious_purpur_block" -> "可疑紫珀块 · 考古战利品";
                case "suspicious_dragon_egg" -> "可疑龙蛋 · 考古战利品";
                default -> name + " · 考古战利品";
            };
            String turnsIntoName = GuiIcons.itemReference("minecraft:" + behavior.turnsInto.name().toLowerCase(Locale.ROOT));
            int totalWeight = previews.stream().mapToInt(ArchaeologyBehavior.LootPreview::weight).sum();

            List<String> summaryLore = new ArrayList<>();
            summaryLore.add("刷扫完成后变为：" + turnsIntoName);
            summaryLore.add("共 " + previews.size() + " 种可能战利品（总权重 " + totalWeight + "）：");
            for (ArchaeologyBehavior.LootPreview preview : previews) {
                String countText = preview.minCount() == preview.maxCount()
                        ? "×" + preview.minCount()
                        : "×" + preview.minCount() + "~" + preview.maxCount();
                String pct = String.format(Locale.ROOT, "%.1f%%", preview.probability() * 100.0);
                String extra = preview.note().isEmpty() ? "" : "（" + preview.note() + "）";
                summaryLore.add("· " + GuiIcons.itemReference(preview.itemId()) + " " + countText + extra + " [" + pct + "]");
            }

            RecipeEntry.Builder builder = RecipeEntry.builder(key.asString(), key.asString(), 1)
                    .resultName(blockTitle)
                    .resultLore(summaryLore.toArray(String[]::new))
                    .input(new RecipeEntry.InputSlot(
                            List.of("minecraft:brush"),
                            1,
                            true,
                            "刷子（消耗耐久，不消耗物品）",
                            List.of("持续右键刷扫 10 次完成考古")
                    ))
                    .input(new RecipeEntry.InputSlot(
                            List.of(key.asString()),
                            1,
                            false,
                            null,
                            List.of("考古目标方块", "完成后转化为：" + turnsIntoName)
                    ))
                    .note("手持刷子右键持续刷扫 10 次可挖掘出 1 件战利品")
                    .note("战利品在首次刷扫时锁定，完成后方块转化为 " + turnsIntoName)
                    .searchTerm("考古")
                    .searchTerm("刷子")
                    .searchTerm("archaeology")
                    .searchTerm(name);
            if (behavior.egg()) {
                builder.note("可疑龙蛋左键瞬移会保留已锁定的战利品与进度");
            }
            for (ArchaeologyBehavior.LootPreview preview : previews) {
                String countText = preview.minCount() == preview.maxCount()
                        ? "数量：" + preview.minCount()
                        : "数量：" + preview.minCount() + "~" + preview.maxCount();
                String pct = String.format(Locale.ROOT, "%.1f%%", preview.probability() * 100.0);
                List<String> lootLore = new ArrayList<>();
                lootLore.add(countText + " · 权重：" + preview.weight() + "/" + totalWeight + "（" + pct + "）");
                if (!preview.note().isEmpty()) {
                    lootLore.add(preview.note());
                }
                builder.byproduct(new RecipeEntry.ByproductSlot(
                        preview.itemId(),
                        clampCount(preview.maxCount()),
                        preview.probability(),
                        lootLore
                ));
                builder.note("· " + GuiIcons.itemReference(preview.itemId()) + " " + countText
                        + (preview.note().isEmpty() ? "" : " · " + preview.note())
                        + "（权重 " + preview.weight() + "/" + totalWeight + "，" + pct + "）");
                builder.searchTerm(preview.itemId());
            }
            list.add(builder.build());
        }
        return list;
    }

    private static List<RecipeEntry> voidConchEntries() {
        List<RecipeEntry> list = new ArrayList<>();
        list.add(RecipeEntry.builder(NAMESPACE + ":void_conch/overview", "minecraft:enchanted_book", 1)
                .resultName("虚空海螺 · 双重附魔强化")
                .resultLore(
                        "在附魔台副槽放入虚空海螺替代青金石",
                        "自动额外抽取一次附魔结果并与原结果合并",
                        "相同附魔等级 +1（不超过附魔最高等级）",
                        "60% 概率额外附加 1 项末地专属虚空附魔"
                )
                .input(new RecipeEntry.InputSlot(
                        List.of("minecraft:diamond_sword", "minecraft:bow", "minecraft:crossbow", "minecraft:netherite_boots", "minecraft:book"),
                        1,
                        false,
                        "任意可附魔装备或普通书",
                        List.of("放在附魔台左槽", "支持普通书附加虚空附魔")
                ))
                .input(new RecipeEntry.InputSlot(
                        List.of("kaleidoscope_end:void_conch"),
                        1,
                        false,
                        null,
                        List.of("放在附魔台青金石槽", "替代青金石消耗")
                ))
                .ordered(true)
                .note("附魔台界面：左槽放装备或书，右槽放虚空海螺")
                .note("触发双重附魔列表合并，相同附魔等级 +1（受限于最高等级）")
                .note("60% 概率额外抽取虚空突袭 / 虚空回响 / 虚空射击 / 虚空行者")
                .searchTerm("虚空海螺")
                .searchTerm("附魔")
                .searchTerm("void_conch")
                .build());

        list.add(voidEnchantEntry(
                "void_assault",
                "虚空突袭（Void Assault I~III）",
                List.of("minecraft:netherite_sword", "minecraft:diamond_sword", "minecraft:book"),
                "剑类武器 / 书 · 最高 III 级",
                "攻击时有概率大幅倍增本次伤害（与虚空回响互斥）"
        ));
        list.add(voidEnchantEntry(
                "void_echo",
                "虚空回响（Void Echo I~IV）",
                List.of("minecraft:netherite_sword", "minecraft:diamond_sword", "minecraft:book"),
                "剑类武器 / 书 · 最高 IV 级",
                "攻击时有概率触发范围音爆回响伤害（与虚空突袭互斥）"
        ));
        list.add(voidEnchantEntry(
                "void_shot",
                "虚空射击（Void Shot I~IV）",
                List.of("minecraft:bow", "minecraft:crossbow", "minecraft:book"),
                "弓 / 弩 / 书 · 最高 IV 级（主副手均可）",
                "射出的箭矢命中目标时有概率大幅倍增伤害"
        ));
        list.add(voidEnchantEntry(
                "void_walker",
                "虚空行者（Void Walker I）",
                List.of("minecraft:netherite_boots", "minecraft:diamond_boots", "minecraft:book"),
                "靴子 / 书 · 最高 I 级",
                "在虚空或末地高空行走时于脚下凝结临时踏脚方块"
        ));
        return list;
    }

    private static RecipeEntry voidEnchantEntry(String id, String title, List<String> targets,
                                                String slotInfo, String effectDesc) {
        return RecipeEntry.builder(NAMESPACE + ":void_conch/" + id, "minecraft:enchanted_book", 1)
                .resultName(title)
                .resultLore(slotInfo, effectDesc)
                .input(new RecipeEntry.InputSlot(
                        targets,
                        1,
                        false,
                        "目标装备或普通书",
                        List.of("放在附魔台左槽")
                ))
                .input(new RecipeEntry.InputSlot(
                        List.of("kaleidoscope_end:void_conch"),
                        1,
                        false,
                        null,
                        List.of("放在附魔台青金石槽", "60% 概率附加专属虚空附魔")
                ))
                .ordered(true)
                .note("获取方式：附魔台放入目标装备/书与虚空海螺进行附魔")
                .note("适用范围：" + slotInfo)
                .note("效果说明：" + effectDesc)
                .searchTerm("虚空海螺")
                .searchTerm("虚空附魔")
                .searchTerm(id)
                .searchTerm(title)
                .build();
    }

    private static List<String> ingredientIds(Ingredient ingredient) {
        if (ingredient == null) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        for (UniqueKey uniqueKey : ingredient.items()) {
            String key = uniqueKey.key().asString();
            if (!ids.contains(key)) {
                ids.add(key);
            }
        }
        ids.sort(String::compareTo);
        return ids;
    }

    private static int clampCount(int count) {
        return Math.max(1, Math.min(64, count));
    }
}
