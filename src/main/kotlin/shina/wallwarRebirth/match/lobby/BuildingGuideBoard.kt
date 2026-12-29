package shina.wallwarRebirth.match.lobby

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import shina.wallwarRebirth.building.*
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.DescriptionWrap
import shina.wallwarRebirth.copy.GameCopy
import shina.wallwarRebirth.rules.MatchRules
import kotlin.math.ceil

private data class GuideBuilding(
    val definition: BuildingDefinition,
    val icon: Item,
)

private data class BuildingRow(
    val startSlot: Int,
    val badgeIcon: Item,
    val badgeName: String,
    val badgeColor: ChatFormatting,
    val badgeHint: String,
    val entries: List<GuideBuilding>,
)

private data class GuideOption(
    val item: Item,
    val name: String,
    val lore: List<String> = emptyList(),
    val count: Int? = null,
    val stack: ItemStack? = null,
)

class BuildingHomeBoard(private val viewer: ServerPlayer) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        title = line("图鉴 · 建筑", ChatFormatting.YELLOW)
        fillGlass(this)
        for (row in buildingRows()) {
            setSlot(
                row.startSlot,
                GuiElement(
                    named(row.badgeIcon, row.badgeName, row.badgeColor, listOf(row.badgeHint), bold = true),
                ) { _, _, _, _ -> },
            )
            for ((index, entry) in row.entries.withIndex()) {
                setSlot(
                    row.startSlot + 1 + index,
                    GuiElement(
                        named(
                            entry.icon,
                            entry.definition.displayName,
                            ChatFormatting.WHITE,
                            stack = iconStack(entry),
                            loreComponents = previewLore(entry.definition),
                        ),
                    ) { _, click, _, _ ->
                        if (!click.isLeft || click.shift) return@GuiElement
                        close()
                        BuildingDetailBoard(viewer, entry).open()
                    },
                )
            }
        }
        setSlot(
            45,
            GuiElement(named(Items.OAK_DOOR, "返回", ChatFormatting.WHITE, listOf("返回图鉴"))) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                close()
                CompendiumBoard(viewer).open()
            },
        )
    }

    private fun iconStack(entry: GuideBuilding): ItemStack {
        val stack = ItemStack(entry.icon)
        if (entry.definition.id == Buildings.PILLAGER.id) OminousBanners.apply(stack, viewer.registryAccess())
        return stack
    }

    private fun previewLore(definition: BuildingDefinition): List<Component> = buildList {
        GameCopy.buildingTag(definition.id)?.let { tag ->
            addAll(DescriptionWrap.lines(DescriptionStyle.plain("定位：$tag", ChatFormatting.GOLD)))
        }
        add(line("占地：${footprintText(definition.footprint)} · 生命：${healthSummary(definition)}", ChatFormatting.AQUA))
        add(line("造价：${purchaseSummary(definition)}", ChatFormatting.GRAY))
        val tags = specialTags(definition)
        if (tags.isNotEmpty()) add(line(tags.joinToString(" · "), ChatFormatting.LIGHT_PURPLE))
        add(line("左键查看各级数值与模块效果", ChatFormatting.YELLOW))
    }
}

private class BuildingDetailBoard(
    private val viewer: ServerPlayer,
    entry: GuideBuilding,
) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        val definition = entry.definition
        title = line("建筑 · ${definition.displayName}", ChatFormatting.YELLOW)
        fillGlass(this)
        val icon = ItemStack(entry.icon).also {
            if (definition.id == Buildings.PILLAGER.id) OminousBanners.apply(it, viewer.registryAccess())
        }
        val titleLore = GameCopy.buildingTag(definition.id)?.let {
            DescriptionWrap.lines(DescriptionStyle.plain("定位：$it", ChatFormatting.GOLD))
        }
        setSlot(
            0,
            GuiElement(
                named(entry.icon, definition.displayName, ChatFormatting.WHITE, stack = icon, loreComponents = titleLore),
            ) { _, _, _, _ -> },
        )
        val categoryLore = specialTags(definition)
        setSlot(9, GuiElement(named(Items.NAME_TAG, "类别 ${definition.categoryText()}", ChatFormatting.WHITE, categoryLore)) { _, _, _, _ -> })
        setSlot(10, GuiElement(named(Items.GRASS_BLOCK, "占地 ${footprintText(definition.footprint)}", ChatFormatting.WHITE)) { _, _, _, _ -> })
        setSlot(
            11,
            GuiElement(
                named(
                    Items.BOOK,
                    "说明",
                    ChatFormatting.WHITE,
                    loreComponents = GameCopy.buildingLines(definition.id).flatMap {
                        DescriptionWrap.lines(DescriptionStyle.styled(it))
                    },
                ),
            ) { _, _, _, _ -> },
        )
        placeOptions(12, costOptions(definition), 6)
        placeOptions(18, moduleOptions(definition), 3)
        val seek = seekLines(definition)
        if (seek.isNotEmpty()) {
            setSlot(21, GuiElement(named(Items.TARGET, "索敌", ChatFormatting.WHITE, seek)) { _, _, _, _ -> })
        }
        val levelCount = if (definition.maxLevel <= 1) 1 else definition.maxLevel
        val levelStarts = listOf(27, 36, 46)
        for (level in 1..levelCount) {
            val start = levelStarts.getOrElse(level - 1) { 27 + (level - 1) * 9 }
            val limit = if (start == 46) 7 else 9
            placeOptions(start, levelOptions(definition, level, icon), limit)
        }
        setSlot(
            45,
            GuiElement(named(Items.OAK_DOOR, "返回", ChatFormatting.WHITE, listOf("返回建筑图鉴"))) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                close()
                BuildingHomeBoard(viewer).open()
            },
        )
    }

    private fun placeOptions(start: Int, options: List<GuideOption>, limit: Int) {
        for ((index, option) in options.withIndex()) {
            if (index >= limit) break
            setSlot(
                start + index,
                GuiElement(
                    named(
                        option.item,
                        option.name,
                        ChatFormatting.WHITE,
                        option.lore,
                        stack = option.stack ?: ItemStack(option.item),
                        count = option.count,
                    ),
                ) { _, _, _, _ -> },
            )
        }
    }
}

private fun buildingRows(): List<BuildingRow> = listOf(
    BuildingRow(
        startSlot = 9,
        badgeIcon = Items.GOLD_INGOT,
        badgeName = "资源与经济",
        badgeColor = ChatFormatting.GOLD,
        badgeHint = "阵营核心、矿区前哨与农业经济链",
        entries = listOf(
            GuideBuilding(Buildings.BASE, Items.BEACON),
            GuideBuilding(Buildings.MINERAL_REACTOR, Buildings.MINERAL_REACTOR.icon),
            GuideBuilding(Buildings.RELAY, Items.HOPPER),
            GuideBuilding(Buildings.FARMLAND, Items.COMPOSTER),
            GuideBuilding(Buildings.GRANARY, Items.BARREL),
            GuideBuilding(Buildings.LIBRARY, Items.LECTERN),
            GuideBuilding(Buildings.ENCHANTING_TABLE, Items.ENCHANTING_TABLE),
        ),
    ),
    BuildingRow(
        startSlot = 18,
        badgeIcon = Items.CRAFTER,
        badgeName = "出兵与科技",
        badgeColor = ChatFormatting.AQUA,
        badgeHint = "主力兵营、哨塔、药棚与矿业科技",
        entries = listOf(
            GuideBuilding(Buildings.BARRACKS, Items.CRAFTER),
            GuideBuilding(Buildings.PILLAGER, Items.WHITE_BANNER),
            GuideBuilding(Buildings.BREWING_SHED, Items.BREWING_STAND),
            GuideBuilding(Buildings.WORKSHOP, Items.BLAST_FURNACE),
            GuideBuilding(Buildings.CRYSTAL_FURNACE, Items.FURNACE),
        ),
    ),
    BuildingRow(
        startSlot = 27,
        badgeIcon = Items.SHIELD,
        badgeName = "防御与火力",
        badgeColor = ChatFormatting.YELLOW,
        badgeHint = "前排屏障、嘲讽、常规塔与重炮",
        entries = listOf(
            GuideBuilding(Buildings.WALL, Items.STONE_BRICKS),
            GuideBuilding(Buildings.SCARECROW, Items.HAY_BLOCK),
            GuideBuilding(Buildings.TOWER, Items.CROSSBOW),
            GuideBuilding(Buildings.HIVE, Items.BEE_NEST),
            GuideBuilding(Buildings.TESLA, Items.LIGHTNING_ROD),
            GuideBuilding(Buildings.CANNON, Items.DISPENSER),
            GuideBuilding(Buildings.QUAKE, Items.LODESTONE),
        ),
    ),
    BuildingRow(
        startSlot = 36,
        badgeIcon = Items.NETHER_STAR,
        badgeName = "超级武器",
        badgeColor = ChatFormatting.LIGHT_PURPLE,
        badgeHint = "需晶核工坊 · 每队限 1 座",
        entries = listOf(
            GuideBuilding(Buildings.GUIDED_CANNON, Items.TNT),
            GuideBuilding(Buildings.TELEPORT_SPIRE, Items.AMETHYST_SHARD),
        ),
    ),
)

private fun healthSummary(definition: BuildingDefinition): String {
    val distinct = definition.healthByLevel.distinct()
    return if (distinct.size == 1) "${distinct.first()}" else definition.healthByLevel.joinToString("/")
}

private fun purchaseSummary(definition: BuildingDefinition): String = when {
    definition.id == Buildings.BASE.id -> "开局自带，每队 1 座"
    definition.neutral -> "中立据点 · 无职业村民占领"
    definition.purchaseCosts.isEmpty() -> "不可购买"
    else -> definition.purchaseCosts.joinToString("、") { "${it.name} ×${it.count}" }
}

private fun specialTags(definition: BuildingDefinition): List<String> = buildList {
    if (definition.teamUnique) add("每队限 1 座")
    if (definition.requiresWorkshop) add("前置：晶核工坊")
    if (definition.id == Buildings.BREWING_SHED.id) add("前置：大图书馆")
    if (definition.maxLevel <= 1) add("不可升级")
}

private fun footprintText(footprint: Footprint): String = when (footprint) {
    Footprint.SQUARE_7 -> "7×7"
    Footprint.SQUARE_9 -> "9×9"
    Footprint.SQUARE_5 -> "5×5"
    Footprint.SQUARE_3 -> "3×3"
    Footprint.SQUARE_1 -> "1×1"
    Footprint.WALL_9 -> "1×9"
    Footprint.RECT_11_9 -> "11×9"
}

private fun costOptions(definition: BuildingDefinition): List<GuideOption> {
    val purchase = if (definition.id == Buildings.BASE.id) {
        listOf("开局由地图放好，每队一座。不能购买、放置或拆除。")
    } else if (definition.neutral) {
        listOf("地图开局自带中立建筑，由无职业村民占领。")
    } else {
        val costs = definition.purchaseCosts
        if (costs.isEmpty()) listOf("不能购买") else costs.map { "${it.name} ×${it.count}" }
    }
    val options = ArrayList<GuideOption>()
    options.add(GuideOption(Items.GOLD_INGOT, "1 级", purchase, 1))
    for (upgrade in definition.upgrades) {
        options.add(
            GuideOption(
                Items.GOLD_INGOT,
                "${upgrade.toLevel} 级",
                upgrade.costs.map { "${it.name} ×${it.count}" },
                upgrade.toLevel,
            ),
        )
    }
    if (definition.id == Buildings.ENCHANTING_TABLE.id) {
        options.add(GuideOption(Items.BOOKSHELF, "2 级", listOf("由图书管理员摆放 ${MatchRules.ENCHANTING_TABLE_LV2_SHELVES} 个书架"), 2))
        options.add(GuideOption(Items.BOOKSHELF, "3 级", listOf("由图书管理员摆放 ${MatchRules.ENCHANTING_TABLE_LV3_SHELVES} 个书架"), 3))
    }
    return options
}

private fun moduleOptions(definition: BuildingDefinition): List<GuideOption> {
    if (!definition.acceptsModules) return listOf(GuideOption(Items.BARRIER, "模块", listOf("本建筑无模块槽")))
    val diffusionOption = if (definition.acceptsDiffusion) {
        GuideOption(
            Items.PURPLE_GLAZED_TERRACOTTA,
            "扩散模块",
            BuildingModuleEffects.lines(definition, ModuleSlot.DIFFUSION),
        )
    } else {
        GuideOption(Items.BARRIER, "扩散模块", listOf("本建筑不支持扩散模块"))
    }
    return listOf(
        GuideOption(
            Items.LIGHT_BLUE_GLAZED_TERRACOTTA,
            "强化模块 I",
            BuildingModuleEffects.lines(definition, ModuleSlot.PRIMARY),
        ),
        GuideOption(
            Items.LIGHT_GRAY_GLAZED_TERRACOTTA,
            "强化模块 II",
            BuildingModuleEffects.lines(definition, ModuleSlot.SECONDARY),
        ),
        diffusionOption,
    )
}

private fun levelOptions(definition: BuildingDefinition, level: Int, icon: ItemStack): List<GuideOption> {
    val health = definition.maxHealth(level)
    val index = (level - 1).coerceAtLeast(0)
    val combat = combatOptions(definition, index)
    val notes = ArrayList<String>()
    if (combat.isEmpty()) {
        notes.addAll(definition.details.filter { it.minLevel == level }.flatMap { it.text.lines() })
        notes.addAll(definition.activeProduction(level).filter { it.minLevel == level }.map { it.describe() })
    }
    if (definition.maxLevel <= 1) notes.add("不能升级")
    val options = ArrayList<GuideOption>()
    options.add(
        GuideOption(
            definition.icon,
            "${level} 级",
            notes,
            count = level,
            stack = icon.copy(),
        ),
    )
    options.add(GuideOption(Items.APPLE, "生命 $health"))
    options.addAll(combat)
    return options
}

private fun combatOptions(definition: BuildingDefinition, index: Int): List<GuideOption> = when (definition.id) {
    Buildings.TOWER.id -> {
        val range = MatchRules.TOWER_RANGE[index].toInt()
        val speed = MatchRules.TOWER_SPEED[index].toInt()
        val damage = ceil(MatchRules.TOWER_SPEED[index] * MatchRules.TOWER_ARROW_BASE_DAMAGE).toInt()
        val intervalTicks = MatchRules.TOWER_INTERVAL[index]
        listOf(
            GuideOption(Items.ENDER_EYE, "射程 $range", count = range),
            GuideOption(Items.ARROW, "箭速 $speed", count = speed),
            GuideOption(Items.SPECTRAL_ARROW, "盔甲前伤害 $damage", count = damage),
            intervalOption(intervalTicks),
        )
    }
    Buildings.HIVE.id -> {
        val cap = MatchRules.HIVE_CAPACITY[index]
        listOf(
            GuideOption(Items.BEE_SPAWN_EGG, "留守上限 $cap 只", listOf("建成自带 1 只唤灵·蜜蜂"), count = cap),
            GuideOption(Items.ENDER_EYE, "警戒半径 ${MatchRules.HIVE_RADIUS} 格", count = MatchRules.HIVE_RADIUS),
            GuideOption(Items.CLOCK, "孵化间隔 ${MatchRules.HIVE_BROOD_SECONDS} 秒", count = MatchRules.HIVE_BROOD_SECONDS),
            GuideOption(
                Items.HONEYCOMB,
                "蜜蜂属性",
                listOf(
                    "生命 ${MatchRules.HIVE_BEE_HEALTH.toInt()} · 每 ${MatchRules.secondsText(MatchRules.HIVE_ATTACK_TICKS)} 秒蜇击",
                    "生物伤害 ${MatchRules.HIVE_STING[index]} + ${MatchRules.HIVE_POISON_SECONDS[index]} 秒中毒 I（对亡灵有效）",
                    "对建筑伤害 ${MatchRules.HIVE_SIEGE} 点",
                ),
            ),
        )
    }
    Buildings.SCARECROW.id -> {
        val radius = listOf(10, 14, 18)[index]
        listOf(
            GuideOption(Items.ENDER_EYE, "嘲讽半径 $radius 格", listOf("吸引范围内主动索敌的敌方唤灵"), count = radius),
        )
    }
    Buildings.FARMLAND.id -> {
        val sec = MatchRules.FARMLAND_GROWTH_SECONDS[index]
        listOf(
            GuideOption(Items.CLOCK, "生长 ${sec} 秒/阶段", count = sec),
            GuideOption(
                Items.WHEAT,
                "最小间距 ${MatchRules.FARMLAND_PLACEMENT_SPACING.toInt()} 格",
                listOf("农户放置时降至 ${MatchRules.FARMER_FARMLAND_PLACEMENT_SPACING.toInt()} 格"),
            ),
        )
    }
    Buildings.GRANARY.id -> listOf(
        GuideOption(
            Items.WHEAT,
            "食物储量上限 ${MatchRules.GRANARY_MAX_FOOD}",
            listOf("每 10 秒按我方农田总等级（上限 ${MatchRules.GRANARY_FARM_LEVEL_CAP}）产粮"),
        ),
        GuideOption(
            Items.GOLD_INGOT,
            "三档倍率",
            listOf(
                "1 档（0~39）：产速 ×1 · 半径 12 格每 3 秒回 2 血（耗 1 食物）",
                "2 档（40~79）：产速 ×1.5 · 半径 18 格每 3 秒回 4 血（耗 2 食物）",
                "3 档（80~120）：产速 ×2 · 半径 24 格每 3 秒回 6 血（耗 3 食物）",
            ),
        ),
        GuideOption(
            Items.BREAD,
            "兑换全麦面包",
            listOf("消耗 ${MatchRules.GRANARY_BREAD_FOOD_COST} 份食物取出 1 个", "Shift + 左键最多一次取 5 个", "右键喂食友方村民或哨塔兵，回复 12 点生命"),
            count = MatchRules.GRANARY_BREAD_FOOD_COST,
        ),
    )
    Buildings.LIBRARY.id -> listOf(
        GuideOption(
            Items.WRITABLE_BOOK,
            "记录上限 ${MatchRules.LIBRARY_MAX_NOTES} 点",
            listOf("巡逻本馆周围 32 格内的友方建筑，单座冷却 ${MatchRules.LIBRARY_RECORD_COOLDOWN_TICKS / MatchRules.TICKS_PER_SECOND} 秒", "两站水平直线距离越远倍率越高（×0.5 ~ ×2.0）"),
            count = MatchRules.LIBRARY_MAX_NOTES,
        ),
        GuideOption(
            Items.BOOK,
            "写书消耗",
            listOf("每本耗小麦 ×${MatchRules.LIBRARY_BOOK_WHEAT}、记录点 ×${MatchRules.LIBRARY_BOOK_NOTES}", "耗时 ${MatchRules.LIBRARY_WRITE_BASE_TICKS / MatchRules.TICKS_PER_SECOND} 秒起，最快 ${MatchRules.LIBRARY_WRITE_MIN_TICKS / MatchRules.TICKS_PER_SECOND} 秒/本"),
        ),
        GuideOption(
            Items.BOOKSHELF,
            "双输出模式",
            listOf("默认「产书入库」直接进团队仓库", "可切换「供给书架」每 ${MatchRules.LIBRARY_BOOKS_PER_SHELF} 本制 1 架送往附魔台"),
        ),
    )
    Buildings.TESLA.id -> {
        val range = MatchRules.TESLA_RANGE.toInt()
        val damage = MatchRules.TESLA_DAMAGE[index].toInt()
        val wind = MatchRules.TESLA_WIND_TICKS
        val playerWind = MatchRules.TESLA_WIND_TICKS / 2
        listOf(
            GuideOption(Items.ENDER_EYE, "射程 $range", count = range),
            GuideOption(Items.LIGHTNING_ROD, "闪电伤害 $damage", count = damage),
            GuideOption(Items.WIND_CHARGE, "蓄风 ${MatchRules.secondsText(wind)} 秒", count = wholeSeconds(wind)),
            GuideOption(Items.SUGAR, "玩家蓄风 ${MatchRules.secondsText(playerWind)} 秒", count = wholeSeconds(playerWind)),
            intervalOption(MatchRules.TESLA_INTERVAL[index]),
        )
    }
    Buildings.CANNON.id -> {
        val range = MatchRules.CANNON_RANGE[index].toInt()
        val center = MatchRules.CANNON_CENTER_DAMAGE[index].toInt()
        val building = MatchRules.blastDamage(MatchRules.CANNON_CENTER_DAMAGE[index])
        listOf(
            GuideOption(Items.ENDER_EYE, "射程 $range", count = range),
            intervalOption(MatchRules.CANNON_INTERVAL[index]),
            GuideOption(Items.TNT, "中心伤害 $center", count = center),
            GuideOption(Items.STONE_BRICKS, "建筑伤害 $building", listOf("对基地与城墙造成 ${MatchRules.reducedBlastDamage(building)} 点"), count = building),
        )
    }
    Buildings.CRYSTAL_FURNACE.id -> {
        val rate = MatchRules.CRYSTAL_FURNACE_SUCCESS_RATE[index]
        val ticks = MatchRules.CRYSTAL_FURNACE_CONVERT_TICKS
        listOf(
            GuideOption(Items.CLOCK, "转化 ${MatchRules.secondsText(ticks)} 秒", count = wholeSeconds(ticks)),
            GuideOption(Items.DIAMOND, "额外产出钻石的概率 $rate%", count = rate),
        )
    }
    Buildings.GUIDED_CANNON.id -> {
        val cooldown = MatchRules.GUIDED_CANNON_COOLDOWN[index]
        val center = MatchRules.GUIDED_CANNON_CENTER_DAMAGE.toInt()
        val building = MatchRules.blastDamage(MatchRules.GUIDED_CANNON_CENTER_DAMAGE)
        listOf(
            GuideOption(Items.CLOCK, "冷却 ${MatchRules.secondsText(cooldown)} 秒", count = wholeSeconds(cooldown)),
            GuideOption(Items.TNT, "中心伤害 $center", count = center),
            GuideOption(Items.STONE_BRICKS, "建筑伤害 $building", listOf("对基地与城墙造成 ${MatchRules.reducedBlastDamage(building)} 点"), count = building),
        )
    }
    Buildings.TELEPORT_SPIRE.id -> {
        val cooldown = MatchRules.TELEPORT_SPIRE_COOLDOWN[index]
        listOf(GuideOption(Items.CLOCK, "冷却 ${MatchRules.secondsText(cooldown)} 秒", count = wholeSeconds(cooldown)))
    }
    Buildings.ENCHANTING_TABLE.id -> {
        val radius = MatchRules.ENCHANTING_TABLE_RADIUS[index].toInt()
        val mobCost = MatchRules.ENCHANTING_TABLE_MOB_LAPIS[index]
        val playerCost = MatchRules.ENCHANTING_TABLE_PLAYER_LAPIS
        val shelves = when (index) {
            0 -> 0
            1 -> MatchRules.ENCHANTING_TABLE_LV2_SHELVES
            else -> MatchRules.ENCHANTING_TABLE_LV3_SHELVES
        }
        listOf(
            GuideOption(Items.BOOKSHELF, "所需书架 $shelves", count = shelves.coerceAtLeast(1)),
            GuideOption(Items.ENDER_EYE, "自动附魔半径 $radius 格", count = radius),
            GuideOption(Items.LAPIS_LAZULI, "唤灵单次 $mobCost 青金石", listOf("含护甲时消耗 ${mobCost * 2} 青金石"), count = mobCost),
            GuideOption(Items.ENCHANTED_BOOK, "主手洗词条 $playerCost 青金石", count = playerCost),
        )
    }
    Buildings.BREWING_SHED.id -> BrewRecipe.available.filter { it.rank == index + 1 }.map { recipe ->
        GuideOption(Items.SPLASH_POTION, "${recipe.title}药水", listOf("每瓶耗 ${recipe.wheat} 小麦 · ${recipe.seconds} 秒"))
    }
    Buildings.QUAKE.id -> {
        val range = MatchRules.QUAKE_RANGE.toInt()
        listOf(
            GuideOption(Items.ENDER_EYE, "射程 $range", count = range),
            intervalOption(MatchRules.QUAKE_INTERVAL[index]),
            GuideOption(Items.IRON_SWORD, "基础伤害 ${MatchRules.QUAKE_DAMAGE}", count = MatchRules.QUAKE_DAMAGE),
            GuideOption(Items.FIRE_CHARGE, "溅射 ${MatchRules.QUAKE_SPLASH.toInt()}", count = MatchRules.QUAKE_SPLASH.toInt()),
        )
    }
    else -> emptyList()
}

private fun intervalOption(ticks: Int): GuideOption =
    GuideOption(Items.CLOCK, "间隔 ${MatchRules.secondsText(ticks)} 秒", count = wholeSeconds(ticks))

private fun wholeSeconds(ticks: Int): Int? =
    if (ticks > 0 && ticks % MatchRules.TICKS_PER_SECOND == 0) ticks / MatchRules.TICKS_PER_SECOND else null

private fun seekLines(definition: BuildingDefinition): List<String> = when (definition.id) {
    Buildings.TOWER.id -> listOf(
        "优先直射无遮挡的唤灵，其次是玩家",
        "无直射目标时，可射掉挡路的木板",
    )
    Buildings.HIVE.id -> listOf(
        "优先攻击附近的敌方玩家和唤灵，其次攻击敌方建筑",
        "留守蜂超出警戒圈 ${MatchRules.HIVE_LEASH_EXTRA} 格或生命低于 30% 时返巢",
        "出征蜂攻击敌方唤灵和建筑，不再返巢",
    )
    Buildings.SCARECROW.id -> listOf(
        "强制吸引嘲讽半径内主动索敌的敌方唤灵",
    )
    Buildings.TESLA.id -> listOf(
        "跳过有蓄风的目标，优先电击玩家",
    )
    Buildings.CANNON.id -> listOf("唤灵 → 玩家 → 建筑（含基地）")
    Buildings.QUAKE.id -> listOf(
        "优先生命上限最高的敌人",
        "依次比较距离和当前生命，越小越优先",
        "可隔墙攻击，溅射伤害相同",
    )
    else -> emptyList()
}
