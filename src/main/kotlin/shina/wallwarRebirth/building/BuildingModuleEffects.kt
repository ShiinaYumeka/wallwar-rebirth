package shina.wallwarRebirth.building

import shina.wallwarRebirth.rules.MatchRules

object BuildingModuleEffects {
    private val towerIntervals = MatchRules.TOWER_INTERVAL.indices.joinToString("/") {
        MatchRules.secondsText(MatchRules.towerInterval(it, reinforced = true))
    }
    private val cannonIntervals = MatchRules.CANNON_INTERVAL.indices.joinToString("/") {
        MatchRules.secondsText(MatchRules.cannonInterval(it, reinforced = true))
    }

    fun lines(definition: BuildingDefinition, slot: ModuleSlot): List<String> = when (definition.id) {
        Buildings.SCARECROW.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("嘲讽与威慑半径扩大 50%")
            ModuleSlot.SECONDARY -> listOf("麦秆自愈：脱战后每 2 秒回复 1 点生命")
            ModuleSlot.DIFFUSION -> listOf("麦田威慑：范围内敌方唤灵获得缓慢 I 和虚弱 I")
        }
        Buildings.BASE.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("矿物生产速度 +40%")
            ModuleSlot.SECONDARY -> listOf("每 5 秒回复 1 点生命。")
            ModuleSlot.DIFFUSION -> listOf("解锁移动终端的购买功能。")
        }
        Buildings.MINERAL_REACTOR.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("生命上限和当前生命各 +${MatchRules.MINERAL_REACTOR_REINFORCE_HEALTH}")
            ModuleSlot.SECONDARY -> listOf("每 ${MatchRules.secondsText(MatchRules.MINERAL_REACTOR_REGEN_TICKS)} 秒回复 1 点生命")
            ModuleSlot.DIFFUSION -> emptyList()
        }
        Buildings.WALL.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("未被攻击时每 2 秒回复 1 点生命。")
            ModuleSlot.SECONDARY -> listOf("被攻击时反伤 4 点。")
            ModuleSlot.DIFFUSION -> listOf("32 格内的友方城墙共享本墙的强化", "效果不叠加，只传播一层")
        }
        Buildings.HIVE.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("警戒半径提高 50%，达到 ${MatchRules.hiveRadius(true)} 格")
            ModuleSlot.SECONDARY -> listOf("孵化时间减少 40%，每 ${MatchRules.secondsText(MatchRules.hiveBroodTicks(true))} 秒孵化一只")
            ModuleSlot.DIFFUSION -> listOf("满巢后继续孵化，溢出的蜜蜂立即出征", "攻击敌方唤灵和建筑，不再返巢")
        }
        Buildings.TOWER.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("箭矢最多穿透 3 个敌人")
            ModuleSlot.SECONDARY -> listOf("各级射击间隔缩短至 $towerIntervals 秒")
            ModuleSlot.DIFFUSION -> listOf("每次射出 3 支箭")
        }
        Buildings.BARRACKS.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("生产的唤灵永久获得速度 I")
            ModuleSlot.SECONDARY -> listOf("凑满 1 至 5 轮后统一放出", "骷髅死士每轮 3 只，默认 1 轮")
            ModuleSlot.DIFFUSION -> listOf("给全队发放指挥物品，兵营拆除后收回")
        }
        Buildings.PILLAGER.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("之后生产的唤灵有 5 点基础护甲")
            ModuleSlot.SECONDARY -> listOf("32 格内处于固守的友方唤灵获得抗性提升 I")
            ModuleSlot.DIFFUSION -> listOf("给全队发放掠夺之旗", "持旗右键方块可更改本塔的固守点")
        }
        Buildings.TESLA.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("攻击范围扩大 50%。")
            ModuleSlot.SECONDARY -> listOf("生命上限和当前生命各 +${MatchRules.TESLA_REINFORCE_TWO_HEALTH}")
            ModuleSlot.DIFFUSION -> listOf("电击时同时伤害射程内已有蓄风的敌方唤灵")
        }
        Buildings.QUAKE.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("溅射半径从 3 格变为 4.5 格。")
            ModuleSlot.SECONDARY -> listOf("每次叠加的易伤提高至 +2，上限 60")
            ModuleSlot.DIFFUSION -> listOf("自身无目标时，借 24 格内的友方晶震装置攻击", "沿用本塔的攻击间隔")
        }
        Buildings.CANNON.id -> when (slot) {
            ModuleSlot.PRIMARY -> listOf("爆炸半径 +50%", "6 格内伤建筑，12 格内伤生物")
            ModuleSlot.SECONDARY -> listOf("各级发射间隔缩短至 $cannonIntervals 秒")
            ModuleSlot.DIFFUSION -> listOf("本队生存玩家可潜行右键发射载人 TNT", "撞上敌人或实心方块时爆炸，最长 5 秒", "爆炸伤害 +25%，摧毁非建筑木板")
        }
        else -> emptyList()
    }
}
