package shina.wallwarRebirth.match.lobby

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.DescriptionWrap
import shina.wallwarRebirth.copy.GameCopy
import shina.wallwarRebirth.monster.MonsterCost
import shina.wallwarRebirth.monster.MonsterDefinition
import shina.wallwarRebirth.monster.MonsterSource
import shina.wallwarRebirth.monster.Monsters
import shina.wallwarRebirth.rules.MatchRules

object MonsterGuide {
    val purchasable: List<MonsterDefinition> = listOf(
        Monsters.ZOMBIE,
        Monsters.SKELETON,
        Monsters.SPIDER,
        Monsters.MINER,
        Monsters.HUSK,
        Monsters.ARMORED_HUSK,
        Monsters.DEATH_KNIGHT,
        Monsters.CREEPER,
        Monsters.WARRIOR,
        Monsters.GOLEM,
        Monsters.CHARGED_CREEPER,
        Monsters.PILLAGER,
        Monsters.ILLUSIONER,
        Monsters.VINDICATOR,
        Monsters.EVOKER,
        Monsters.RAVAGER,
        Monsters.WITCH,
        Monsters.VILLAGER,
        Monsters.VEX,
    )
}

private data class GuideMonster(
    val id: String,
    val displayName: String,
    val icon: Item,
    val rank: Int,
    val health: Int,
    val armor: Int,
    val playerAttack: Int,
    val buildingDamage: Int,
    val buildingIntervalTicks: Int,
    val attackRange: Int,
    val bowRange: Int?,
    val baseProductionTicks: Int,
    val cost: List<MonsterCost>,
    val sourceLabel: String,
    val sourceIcon: Item,
    val prerequisite: String?,
    val seek: List<String>,
    val extra: List<String>,
)

private data class MonsterRow(
    val startSlot: Int,
    val badgeIcon: Item,
    val badgeName: String,
    val badgeColor: ChatFormatting,
    val badgeHint: String,
    val entries: List<GuideMonster>,
)

private fun fromDefinition(definition: MonsterDefinition): GuideMonster = GuideMonster(
    id = definition.id,
    displayName = definition.displayName,
    icon = definition.egg,
    rank = definition.rank,
    health = definition.health.toInt(),
    armor = definition.armor.toInt(),
    playerAttack = definition.playerAttack.toInt(),
    buildingDamage = definition.buildingDamage,
    buildingIntervalTicks = definition.buildingIntervalTicks,
    attackRange = definition.attackRange.toInt(),
    bowRange = definition.bowRange?.toInt(),
    baseProductionTicks = definition.baseProductionTicks,
    cost = definition.cost,
    sourceLabel = when (definition.source) {
        MonsterSource.TOWER -> "掠夺者哨塔（${definition.rank} 级解锁）"
        MonsterSource.SUMMONED -> "唤魔者召唤"
        MonsterSource.BARRACKS -> "兵营（${definition.rank} 级解锁）"
    },
    sourceIcon = when (definition.source) {
        MonsterSource.TOWER -> Items.WHITE_BANNER
        MonsterSource.SUMMONED -> Items.EVOKER_SPAWN_EGG
        MonsterSource.BARRACKS -> Items.CRAFTER
    },
    prerequisite = when {
        definition.requiresWorkshop -> "需己方有存活的晶核工坊"
        definition.requiresBrewingShed -> "需己方有存活的酿造药棚"
        else -> null
    },
    seek = seekLines(definition),
    extra = supplement(definition),
)

private fun beeGuideEntry(): GuideMonster = GuideMonster(
    id = "bee",
    displayName = "唤灵·蜜蜂",
    icon = Items.BEE_SPAWN_EGG,
    rank = 1,
    health = MatchRules.HIVE_BEE_HEALTH.toInt(),
    armor = 0,
    playerAttack = MatchRules.HIVE_STING.first(),
    buildingDamage = MatchRules.HIVE_SIEGE,
    buildingIntervalTicks = MatchRules.HIVE_ATTACK_TICKS,
    attackRange = 2,
    bowRange = null,
    baseProductionTicks = MatchRules.HIVE_BROOD_SECONDS * MatchRules.TICKS_PER_SECOND,
    cost = emptyList(),
    sourceLabel = "蜂巢孵化（强化 II 缩短至 ${MatchRules.secondsText(MatchRules.hiveBroodTicks(true))} 秒）",
    sourceIcon = Items.BEE_NEST,
    prerequisite = null,
    seek = listOf(
        "留守蜂：优先攻击警戒圈内的敌方玩家与唤灵，其次攻击建筑",
        "生命低于 30% 或超出警戒圈 ${MatchRules.HIVE_LEASH_EXTRA} 格时返巢休养 ${MatchRules.HIVE_RECOVERY_TICKS / MatchRules.TICKS_PER_SECOND} 秒",
        "出征蜂（扩散溢出或巢毁）：直攻敌方唤灵与建筑，不再返巢",
    ),
    extra = listOf(
        "飞行单位，无视城墙与高低差地形",
        "随蜂巢等级造成 ${MatchRules.HIVE_STING.joinToString("/")} 点伤害，附加 ${MatchRules.HIVE_POISON_SECONDS.joinToString("/")} 秒中毒 I，对亡灵有效",
        "蜇击不会死亡，可被敌方玩家和唤灵反击",
    ),
)

private fun monsterRows(): List<MonsterRow> = listOf(
    MonsterRow(
        startSlot = 9,
        badgeIcon = Items.IRON_SWORD,
        badgeName = "兵营 · 基础与肉盾",
        badgeColor = ChatFormatting.YELLOW,
        badgeHint = "1~2 级常规主力与攻城前排",
        entries = listOf(
            Monsters.ZOMBIE,
            Monsters.SKELETON,
            Monsters.SPIDER,
            Monsters.WARRIOR,
            Monsters.HUSK,
            Monsters.ARMORED_HUSK,
        ).map(::fromDefinition),
    ),
    MonsterRow(
        startSlot = 18,
        badgeIcon = Items.TNT,
        badgeName = "兵营 · 精锐与爆破",
        badgeColor = ChatFormatting.RED,
        badgeHint = "2~3 级高爆发、自爆破墙与重装单位",
        entries = listOf(
            Monsters.DEATH_KNIGHT,
            Monsters.CREEPER,
            Monsters.CHARGED_CREEPER,
            Monsters.GOLEM,
        ).map(::fromDefinition),
    ),
    MonsterRow(
        startSlot = 27,
        badgeIcon = Items.WHITE_BANNER,
        badgeName = "掠夺者哨塔",
        badgeColor = ChatFormatting.LIGHT_PURPLE,
        badgeHint = "农业线兵种 · 支持掠夺与固守双模式",
        entries = listOf(
            Monsters.PILLAGER,
            Monsters.VINDICATOR,
            Monsters.RAVAGER,
            Monsters.WITCH,
            Monsters.ILLUSIONER,
            Monsters.EVOKER,
        ).map(::fromDefinition),
    ),
    MonsterRow(
        startSlot = 36,
        badgeIcon = Items.VILLAGER_SPAWN_EGG,
        badgeName = "经济与衍生单位",
        badgeColor = ChatFormatting.GREEN,
        badgeHint = "采矿、基建与法术/蜂巢衍生单位",
        entries = listOf(
            fromDefinition(Monsters.MINER),
            fromDefinition(Monsters.VILLAGER),
            fromDefinition(Monsters.VEX),
            beeGuideEntry(),
        ),
    ),
)

class MonsterHomeBoard(private val viewer: ServerPlayer) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        title = line("图鉴 · 唤灵", ChatFormatting.YELLOW)
        fillGlass(this)
        setSlot(
            4,
            GuiElement(
                named(
                    Items.BOOK,
                    "唤灵通用规则",
                    ChatFormatting.GOLD,
                    bold = true,
                    loreComponents = GameCopy.generalSummonRules.flatMap {
                        DescriptionWrap.lines(DescriptionStyle.styled(it))
                    },
                ),
            ) { _, _, _, _ -> },
        )
        for (row in monsterRows()) {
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
                        named(entry.icon, entry.displayName, ChatFormatting.WHITE, loreComponents = previewLore(entry)),
                    ) { _, click, _, _ ->
                        if (!click.isLeft || click.shift) return@GuiElement
                        close()
                        MonsterDetailBoard(viewer, entry).open()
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

    private fun previewLore(entry: GuideMonster): List<Component> = buildList {
        GameCopy.monsterTag(entry.id)?.let { tag ->
            addAll(DescriptionWrap.lines(DescriptionStyle.plain("定位：$tag", ChatFormatting.GOLD)))
        }
        val armorText = if (entry.armor > 0) " · 护甲 ${entry.armor}" else ""
        add(line("生命 ${entry.health}$armorText · ${entry.sourceLabel}", ChatFormatting.AQUA))
        val costText = if (entry.cost.isEmpty()) "无需单独购买"
        else entry.cost.joinToString("、") { "${it.name} ×${it.count}" }
        add(line("造价：$costText", ChatFormatting.GRAY))
        entry.prerequisite?.let { add(line(it, ChatFormatting.LIGHT_PURPLE)) }
        add(line("左键查看详细数值与索敌规则", ChatFormatting.YELLOW))
    }
}

private class MonsterDetailBoard(
    private val viewer: ServerPlayer,
    entry: GuideMonster,
) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        title = line("唤灵 · ${entry.displayName}", ChatFormatting.YELLOW)
        fillGlass(this)
        val headLore = buildList {
            GameCopy.monsterTag(entry.id)?.let { tag ->
                addAll(DescriptionWrap.lines(DescriptionStyle.plain("定位：$tag", ChatFormatting.GOLD)))
            }
            GameCopy.monsterLines(entry.id).forEach {
                addAll(DescriptionWrap.lines(DescriptionStyle.styled(it)))
            }
        }
        setSlot(
            0,
            GuiElement(named(entry.icon, entry.displayName, ChatFormatting.WHITE, loreComponents = headLore)) { _, _, _, _ -> },
        )
        val stats = listOf(
            Triple(Items.EXPERIENCE_BOTTLE, "等级 ${entry.rank}", entry.rank),
            Triple(Items.APPLE, "生命 ${entry.health}", null),
            Triple(Items.IRON_CHESTPLATE, "盔甲 ${entry.armor}", entry.armor.takeIf { it > 0 }),
            Triple(Items.IRON_SWORD, if (entry.id == "bee") "对玩家攻击 ${MatchRules.HIVE_STING.joinToString("/")}" else "对玩家攻击 ${entry.playerAttack}", entry.playerAttack.takeIf { it > 0 }),
            Triple(Items.STONE_BRICKS, "建筑破坏力 ${entry.buildingDamage}", entry.buildingDamage.takeIf { it > 0 }),
            Triple(Items.CLOCK, "拆建筑间隔 ${MatchRules.secondsText(entry.buildingIntervalTicks)} 秒", wholeSeconds(entry.buildingIntervalTicks)),
            Triple(Items.ENDER_EYE, "攻击距离 ${entry.attackRange}", entry.attackRange.takeIf { it > 0 }),
            Triple(Items.BOW, "弓/弩射程 ${entry.bowRange?.toString() ?: "—"}", entry.bowRange?.takeIf { it > 0 }),
            Triple(Items.REDSTONE, "基础产出间隔 ${MatchRules.secondsText(entry.baseProductionTicks)} 秒", wholeSeconds(entry.baseProductionTicks)),
        )
        for ((index, stat) in stats.withIndex()) {
            val (item, name, count) = stat
            setSlot(9 + index, GuiElement(named(item, name, ChatFormatting.WHITE, count = count)) { _, _, _, _ -> })
        }
        var next = 18
        if (entry.cost.isEmpty()) {
            setSlot(next, GuiElement(named(Items.EMERALD, "购买消耗", ChatFormatting.WHITE, listOf("无"))) { _, _, _, _ -> })
            next++
        } else {
            for ((item, count, name) in entry.cost) {
                setSlot(
                    next,
                    GuiElement(
                        named(item, "购买消耗 $name ×$count", ChatFormatting.WHITE, count = count),
                    ) { _, _, _, _ -> },
                )
                next++
            }
        }
        setSlot(
            next++,
            GuiElement(
                named(entry.sourceIcon, "来源", ChatFormatting.WHITE, listOfNotNull(entry.sourceLabel, entry.prerequisite)),
            ) { _, _, _, _ -> },
        )
        setSlot(
            next++,
            GuiElement(
                named(
                    Items.TARGET,
                    "索敌与行为",
                    ChatFormatting.WHITE,
                    loreComponents = entry.seek.flatMap { DescriptionWrap.lines(DescriptionStyle.plain(it)) },
                ),
            ) { _, _, _, _ -> },
        )
        if (entry.extra.isNotEmpty()) {
            setSlot(
                next,
                GuiElement(
                    named(
                        Items.BOOK,
                        "补充说明",
                        ChatFormatting.WHITE,
                        loreComponents = entry.extra.flatMap { DescriptionWrap.lines(DescriptionStyle.plain(it)) },
                    ),
                ) { _, _, _, _ -> },
            )
        }
        setSlot(
            45,
            GuiElement(named(Items.OAK_DOOR, "返回", ChatFormatting.WHITE, listOf("返回唤灵图鉴"))) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                close()
                MonsterHomeBoard(viewer).open()
            },
        )
    }
}

private fun seekLines(definition: MonsterDefinition): List<String> {
    val normal = listOf(
        "受击时优先反击",
        "16 格内依次锁定建筑、唤灵、玩家",
        "附近无目标时，转向全图最近的敌方建筑",
        "主动索敌跳过隐身玩家",
    )
    val plunder = when {
        definition.miner -> listOf(
            "不主动攻击，受击时反击并可抗击退",
            "遇敌方玩家、敌军或敌方防御塔时绕塔避险撤离",
            "自动规避刚遇险的危险矿区，脱险后恢复采矿",
            "右键可打开指派界面，指定前往基地或传输装置附近挖矿",
        )
        definition.id == Monsters.VILLAGER.id -> listOf(
            "不主动攻击，遇敌方玩家自动撤向己方防御建筑绕行避险",
            "右键可打开指派界面，分派前往农田、大图书馆、反应堆或断桥",
            "无职业村民可消耗自身占领反应堆或修复坍塌桥梁",
            "空闲时修复受损的己方建筑，每 10 秒回复 1 点生命，城墙与稻草人除外",
            "脱险后自动继续原先的指派或本职工作",
        )
        definition.id == Monsters.EVOKER.id -> listOf(
            "优先锁定弩架、特斯拉电塔和炮台",
            "敌人进入施法距离后会拉开距离",
        )
        definition.id == Monsters.VEX.id -> listOf(
            "优先攻击唤魔者指定的建筑",
            "自行索敌顺序：建筑 → 唤灵 → 玩家",
        )
        definition.buildingsOnly -> listOf("只锁定敌方建筑")
        definition.ignoresDefensive -> normal + "跳过城墙"
        definition.calmAboveHalf -> listOf(
            "生命过半时只锁定建筑",
            "半血及以下也会锁定玩家和唤灵",
        )
        else -> normal
    }
    if (definition.source != MonsterSource.TOWER) return plunder
    return listOf("「掠夺模式」") + plunder + listOf(
        "「固守模式」",
        "在固守点 32 格内巡逻，不主动攻城",
        "优先保护受攻击的友方建筑",
        "其次锁定最近的敌方唤灵或玩家",
        "刷怪蛋放出的唤灵采用掠夺模式",
    )
}

private fun supplement(definition: MonsterDefinition): List<String> = buildList {
    if (definition.requiresWorkshop) add("解锁前置：本队需有存活的晶核工坊")
    if (definition.requiresBrewingShed) add("解锁前置：本队需有存活的酿造药棚")
    definition.knockbackResistance?.let { add("击退抗性 ${(it * 100).toInt()}%") }
    if (definition.explodes) add("爆炸威力 ${MatchRules.CREEPER_POWER.toInt()}")
    if (definition.miner) {
        add("可感知 16 格内的敌方玩家，遇敌时绕塔撤退")
        add("敌人死亡或离开 24 格后恢复挖矿")
        add("近战遇袭时可抗击退并穿过敌人反击")
        add("中箭时搭建 2 至 4 格高的木板掩体")
        add("掩体冷却期间中箭时，加速撤退 2 秒")
    }
    if (definition.id == Monsters.VILLAGER.id) {
        add("农民优先照看本职农田，空闲时仅帮忙收附近无人看管的农田")
        add("修复坍塌桥梁后，桥梁立即获得 ${MatchRules.BRIDGE_REPAIR_INVULNERABLE_TICKS / MatchRules.TICKS_PER_SECOND} 秒无敌")
    }
}

private fun wholeSeconds(ticks: Int): Int? =
    if (ticks > 0 && ticks % MatchRules.TICKS_PER_SECOND == 0) ticks / MatchRules.TICKS_PER_SECOND else null
