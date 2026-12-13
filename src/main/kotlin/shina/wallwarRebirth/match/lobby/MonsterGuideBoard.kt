package shina.wallwarRebirth.match.lobby

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.Items
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.GameCopy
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

class MonsterHomeBoard(private val viewer: ServerPlayer) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        title = line("唤灵", ChatFormatting.YELLOW)
        fillGlass(this)
        setSlot(
            0,
            GuiElement(
                named(
                    Items.BOOK,
                    "通用规则",
                    ChatFormatting.WHITE,
                    loreComponents = GameCopy.generalSummonRules.map { DescriptionStyle.styled(it) },
                ),
            ) { _, _, _, _ -> },
        )
        for ((index, definition) in MonsterGuide.purchasable.withIndex()) {
            val slot = 9 + index
            setSlot(
                slot,
                GuiElement(
                    named(definition.egg, definition.displayName, ChatFormatting.WHITE, listOf("点击查看数值")),
                ) { _, click, _, _ ->
                    if (!click.isLeft || click.shift) return@GuiElement
                    close()
                    MonsterDetailBoard(viewer, definition).open()
                },
            )
        }
        placeBack(this, viewer)
    }
}

private class MonsterDetailBoard(
    private val viewer: ServerPlayer,
    definition: MonsterDefinition,
) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        title = line("唤灵 · ${definition.displayName}", ChatFormatting.YELLOW)
        fillGlass(this)
        setSlot(0, GuiElement(named(definition.egg, definition.displayName, ChatFormatting.WHITE, loreComponents = GameCopy.monsterLines(definition.id).map { DescriptionStyle.styled(it) })) { _, _, _, _ -> })
        val stats = listOf(
            Triple(Items.EXPERIENCE_BOTTLE, "等级 ${definition.rank}", definition.rank),
            Triple(Items.APPLE, "生命 ${definition.health.toInt()}", null),
            Triple(Items.IRON_CHESTPLATE, "盔甲 ${definition.armor.toInt()}", definition.armor.toInt().takeIf { it > 0 }),
            Triple(Items.IRON_SWORD, "对玩家攻击 ${definition.playerAttack.toInt()}", definition.playerAttack.toInt().takeIf { it > 0 }),
            Triple(Items.STONE_BRICKS, "建筑破坏力 ${definition.buildingDamage}", definition.buildingDamage.takeIf { it > 0 }),
            Triple(Items.CLOCK, "拆建筑间隔 ${MatchRules.secondsText(definition.buildingIntervalTicks)} 秒", wholeSeconds(definition.buildingIntervalTicks)),
            Triple(Items.ENDER_EYE, "攻击距离 ${definition.attackRange.toInt()}", definition.attackRange.toInt().takeIf { it > 0 }),
            Triple(Items.BOW, "弓射程 ${definition.bowRange?.toInt()?.toString() ?: "—"}", definition.bowRange?.toInt()?.takeIf { it > 0 }),
            Triple(Items.REDSTONE, "基础产出间隔 ${MatchRules.secondsText(definition.baseProductionTicks)} 秒", wholeSeconds(definition.baseProductionTicks)),
        )
        for ((index, stat) in stats.withIndex()) {
            val (item, name, count) = stat
            setSlot(9 + index, GuiElement(named(item, name, ChatFormatting.WHITE, count = count)) { _, _, _, _ -> })
        }
        var next = 18
        if (definition.cost.isEmpty()) {
            setSlot(next, GuiElement(named(Items.EMERALD, "购买消耗", ChatFormatting.WHITE, listOf("无"))) { _, _, _, _ -> })
            next++
        } else {
            for ((item, count, name) in definition.cost) {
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
                named(
                    if (definition.source == MonsterSource.TOWER) Items.WHITE_BANNER else Items.CRAFTER,
                    "来源",
                    ChatFormatting.WHITE,
                    listOf(
                        when (definition.source) {
                            MonsterSource.TOWER -> "掠夺者哨塔"
                            MonsterSource.SUMMONED -> "唤魔者召唤"
                            else -> "兵营"
                        },
                    ),
                ),
            ) { _, _, _, _ -> },
        )
        setSlot(
            next++,
            GuiElement(
                named(Items.TARGET, "索敌", ChatFormatting.WHITE, seekLines(definition)),
            ) { _, _, _, _ -> },
        )
        val notes = supplement(definition)
        if (notes.isNotEmpty()) {
            setSlot(
                next,
                GuiElement(named(Items.BOOK, "补充说明", ChatFormatting.WHITE, notes)) { _, _, _, _ -> },
            )
        }
        setSlot(
            45,
            GuiElement(named(Items.OAK_DOOR, "返回", ChatFormatting.WHITE)) { _, click, _, _ ->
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
            "不主动攻击，受击时反击",
            "反击结束后恢复挖矿",
        )
        definition.id == Monsters.VILLAGER.id -> listOf("仅转职或参与占领")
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
    return listOf("【掠夺】") + plunder + listOf(
        "【固守】",
        "在固守点 32 格内巡逻，不主动攻城",
        "优先保护受攻击的友方建筑",
        "其次锁定最近的敌方唤灵或玩家",
        "刷怪蛋放出的唤灵采用掠夺模式",
    )
}

private fun supplement(definition: MonsterDefinition): List<String> = buildList {
    definition.knockbackResistance?.let { add("击退抗性 ${(it * 100).toInt()}%") }
    if (definition.explodes) add("爆炸威力 ${MatchRules.CREEPER_POWER.toInt()}")
    if (definition.miner) {
        add("可感知 16 格内的玩家，遇敌时绕塔撤退")
        add("敌人死亡或离开 24 格后恢复挖矿")
        add("近战遇袭时可抗击退并穿过敌人反击")
        add("中箭时搭建 2 至 4 格高的木板掩体")
        add("掩体冷却期间中箭时，加速撤退 2 秒")
    }
}

private fun wholeSeconds(ticks: Int): Int? =
    if (ticks > 0 && ticks % MatchRules.TICKS_PER_SECOND == 0) ticks / MatchRules.TICKS_PER_SECOND else null
