package shina.wallwarRebirth.tutorial

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.EntityType
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.ModuleSlot
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.item.ModItems
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchRoster
import shina.wallwarRebirth.monster.ModMonsters
import shina.wallwarRebirth.monster.MonsterDefinition
import shina.wallwarRebirth.monster.Monsters
import shina.wallwarRebirth.monster.SummonedVillager
import shina.wallwarRebirth.monster.Summoning
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.profession.SkillInventory
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.TeamWarehouses
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.util.showActionBar
import shina.wallwarRebirth.util.showTitle
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

object TutorialDirector {
    private const val STEP_4B_ORE_GOAL = 10

    internal fun startPlayer(player: ServerPlayer, level: ServerLevel, session: TutorialSession) {
        val spawn = TutorialMap.at(session.originX, TutorialMap.RED_SPAWN_OFFSET)
        TutorialManager.landPlayerForPlay(player, level, session, spawn, yawToward(spawn, session.redBasePos))
    }

    fun beginStep1(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.step = TutorialStep.STEP_1_BASE_LV2
        session.stepTicks = 0
        session.updateBossBar()

        for (player in session.onlinePlayers(server)) startPlayer(player, level, session)
        // Grant standard starting resources to warehouse / first player (128 iron + 128 copper).
        TeamWarehouses.deposit(session.redTeam, ItemStack(Items.IRON_INGOT, 64))
        TeamWarehouses.deposit(session.redTeam, ItemStack(Items.IRON_INGOT, 64))
        TeamWarehouses.deposit(session.redTeam, ItemStack(Items.COPPER_INGOT, 64))
        TeamWarehouses.deposit(session.redTeam, ItemStack(Items.COPPER_INGOT, 64))

        session.broadcastTitle(server, "战墙：重生 · 新手教程", "摧毁敌方基地核心获胜，守护我方基地", ChatFormatting.GOLD)
        session.broadcastMessage(server, "欢迎来到「战墙：重生」教程，这是一款即时战略向的小游戏。你的目标是利用资源、购买防御塔建立自己的防线，增强自己的兵力攻势，最终摧毁敌方的基地核心。", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "身旁的建筑是我方的基地，右键核心（信标）可打开商店，有各种物品供你选择。现在打开商店后，点击右上角的「基地总览」，将基地升至 2 级吧！", ChatFormatting.WHITE)
        session.broadcastSound(server, SoundEvents.PLAYER_LEVELUP, 0.8f, 1.1f)
    }

    fun tick(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.stepTicks++
        if (session.stepTicks % 10 == 0) emitGuidanceParticles(level, session)
        if (session.stepTicks % 20 == 0) checkFallbacks(server, level, session)

        when (session.step) {
            TutorialStep.STEP_7_WALL_DEMO -> tickStep7Demo(server, level, session)
            TutorialStep.STEP_8C_UPGRADE_TESLA -> tickStep8Finale(server, level, session)
            TutorialStep.STEP_9_WRECKER_RAID -> tickStep9(server, level, session)
            TutorialStep.COMPLETED -> tickVictory(server, session)
            else -> Unit
        }
    }

    fun onBuildingUpgraded(server: MinecraftServer, level: ServerLevel, session: TutorialSession, site: SiteCoreBlockEntity) {
        if (site.team != session.redTeam) return
        when (session.step) {
            TutorialStep.STEP_1_BASE_LV2 -> {
                if (site.buildingId == Buildings.BASE.id && site.buildingLevel >= 2) {
                    completeCue(server, session, "✔ 基地除了是决定游戏胜负的关键外，它还会自动为你的队伍产出铜、铁等资源。具体数值可在「基地总览」内查看。")
                    advanceToStep2A(server, session)
                }
            }
            TutorialStep.STEP_4C_BASE_LV3 -> {
                if (site.buildingId == Buildings.BASE.id && site.buildingLevel >= 3) {
                    completeCue(server, session, "✔ 基地已升至 3 级！")
                    advanceToStep5A(server, level, session)
                }
            }
            TutorialStep.STEP_5A_BARRACKS_LV2 -> {
                if (site.buildingId == Buildings.BARRACKS.id && site.buildingLevel >= 2) {
                    session.playerBarracksPos = site.blockPos.immutable()
                    completeCue(server, session, "✔ 兵营已升至 2 级！出兵提速 50%，并解锁村民、苦力怕、尸壳等 2 级单位。")
                    advanceToStep5B(server, level, session)
                }
            }
            TutorialStep.STEP_8C_UPGRADE_TESLA -> {
                if (site.buildingId == Buildings.TESLA.id && site.buildingLevel >= 2) {
                    completeCue(server, session, "✔ 电塔已升至 2 级！普通建筑升级立刻回复 50% 上限生命，伤害提升至 10 点！")
                    // Release AI health lock so the upgraded Tesla finishes the AI off dramatically!
                    val raider = session.raiderId?.let { level.getEntity(it) as? TutorialRaiderEntity }
                    if (raider != null && raider.isAlive) {
                        raider.healthFloor = 0f
                        if (raider.health > 10f) raider.health = 10f
                        // Let Tesla fire soon if cooling down.
                        site.actionAge = (MatchRules.TESLA_INTERVAL[1] - 10).coerceAtLeast(site.actionAge)
                        session.step8KillTimer = 0
                    } else {
                        advanceToStep9(server, level, session)
                    }
                }
            }
            else -> Unit
        }
    }

    fun onBuildingPlaced(server: MinecraftServer, level: ServerLevel, session: TutorialSession, player: ServerPlayer, site: SiteCoreBlockEntity) {
        if (site.team != session.redTeam) return
        when (session.step) {
            TutorialStep.STEP_2A_BARRACKS -> {
                if (site.buildingId == Buildings.BARRACKS.id) {
                    session.playerBarracksPos = site.blockPos.immutable()
                    ensureTeamResource(server, session, Items.REDSTONE, 4)
                    // Start resting so the player learns to switch from 休整 to 出征; speed up 1st zombie to ~4s once marching!
                    val interval = MatchRules.ZOMBIE_PRODUCTION_TICKS
                    site.marching = false
                    site.actionAge = (interval - 4 * MatchRules.TICKS_PER_SECOND).coerceAtLeast(0)
                    site.setChanged()
                    session.updateBossBar("【2/10】右键兵营核心，将其从「休整」改为「出征」模式，产出第 1 只僵尸")
                    session.broadcastMessage(server, "兵营是最基础的怪物源，当你放下兵营核心后，它会消耗红石产出己方的各种怪物。打开兵营核心，你可以在右侧点击怪物蛋选择对应的怪物生成，它会优先消耗左侧空位中的材料，其次消耗团队箱中的材料。", ChatFormatting.WHITE)
                    session.broadcastMessage(server, "tips：绝大部分怪物的生成都需要红石，因此在放置足够多的兵营之前，要注意己方红石的量哦。", ChatFormatting.YELLOW)
                    session.broadcastMessage(server, "现在你的兵营处于休整状态，把它改为出征模式，产出第一只僵尸吧！", ChatFormatting.AQUA)
                }
            }
            TutorialStep.STEP_2B_TOWER -> {
                if (site.buildingId == Buildings.TOWER.id) {
                    val distToBase = horizontal(site.blockPos, session.redBasePos)
                    if (distToBase > MatchRules.BUILDING_PLACE_NEAR) {
                        session.playerTowerPos = site.blockPos.immutable()
                        completeCue(server, session, "✔ 弩架是最基础的防御设施，它会自动朝着范围内的敌方玩家/怪物发射弩箭，造成伤害。")
                        advanceToStep3(server, session)
                    } else {
                        player.sendSystemMessage(
                            Component.literal("这座弩架还在基地 16 格范围内哦，请再买一座放到远离基地、靠近兵营的绿色标记处试试！").withStyle(ChatFormatting.YELLOW),
                        )
                        ensureTeamResource(server, session, Items.COPPER_INGOT, 16)
                    }
                }
            }
            TutorialStep.STEP_3_CHAIN_TO_REACTOR -> {
                checkStep3Reached(server, level, session)
            }
            TutorialStep.STEP_4A_PLACE_RELAY -> {
                if (site.buildingId == Buildings.RELAY.id) {
                    val distToReactor = horizontal(site.blockPos, session.reactorPos)
                    if (distToReactor <= 24.0) {
                        session.playerRelayPos = site.blockPos.immutable()
                        completeCue(server, session, "✔ 传输装置已放置！")
                        advanceToStep4B(server, session)
                    } else {
                        player.sendSystemMessage(Component.literal("传输装置放太远啦，再送你一个，放到左侧矿井旁吧！").withStyle(ChatFormatting.YELLOW))
                        giveItem(player, ItemStack(ModItems.CORE_RELAY))
                    }
                }
            }
            TutorialStep.STEP_8A_PLACE_TESLA -> {
                if (site.buildingId == Buildings.TESLA.id) {
                    val distToWall = horizontal(site.blockPos, session.wallBPos)
                    if (distToWall <= 15.0) {
                        session.playerTeslaPos = site.blockPos.immutable()
                        completeCue(server, session, "✔ 特斯拉电塔已就位！")
                        advanceToStep8B(server, level, session)
                    } else {
                        player.sendSystemMessage(Component.literal("电塔离城墙太远打不到敌方玩家，请放到城墙后方绿色标记处！").withStyle(ChatFormatting.YELLOW))
                        ensureTeamResource(server, session, Items.COPPER_INGOT, 24)
                    }
                }
            }
            else -> Unit
        }
    }

    fun onBarracksProduced(server: MinecraftServer, level: ServerLevel, session: TutorialSession, site: SiteCoreBlockEntity, definition: MonsterDefinition, spawned: List<net.minecraft.world.entity.LivingEntity>) {
        if (site.team != session.redTeam) return
        when (session.step) {
            TutorialStep.STEP_2A_BARRACKS -> {
                if (definition.id == Monsters.ZOMBIE.id) {
                    session.playerBarracksPos = site.blockPos.immutable()
                    site.marching = false
                    site.actionAge = 0
                    site.setChanged()
                    completeCue(server, session, "✔ 第 1 只唤灵·僵尸已经出发！产出教学结束，已为你将兵营暂时切至【休整模式】停止出怪。")
                    advanceToStep2B(server, session)
                }
            }
            TutorialStep.STEP_5B_PRODUCE_VILLAGER -> {
                if (definition.id == Monsters.VILLAGER.id) {
                    val villager = spawned.firstOrNull { it is SummonedVillager }
                    if (villager != null) {
                        session.protectedVillagerId = villager.uuid
                        villager.isInvulnerable = true
                    }
                    // Switch barracks back to Zombie and pause until Step 10 so it doesn't drain redstone or trickle zombies!
                    site.producedMonster = Monsters.ZOMBIE.id
                    site.marching = false
                    site.actionAge = 0
                    site.setChanged()
                    completeCue(server, session, "✔ 唤灵·村民已产出！已为你切回僵尸并暂置休整模式（否则钻石用完后兵营会缺料停产哦）。")
                    advanceToStep6(server, level, session)
                }
            }
            else -> Unit
        }
    }

    fun onBarracksSelectMonster(server: MinecraftServer, session: TutorialSession, player: ServerPlayer, site: SiteCoreBlockEntity, monster: MonsterDefinition) {
        if (session.step != TutorialStep.STEP_5B_PRODUCE_VILLAGER) return
        if (monster.id != Monsters.VILLAGER.id) return
        if (!site.marching) {
            site.marching = true
            site.setChanged()
        }
        val hasDiamondInDepot = countInContainer(site.barracksMaterials, Items.DIAMOND) > 0 ||
            TeamWarehouses.count(session.redTeam, Items.DIAMOND) > 0
        if (!hasDiamondInDepot && !session.villagerShortageHinted) {
            session.villagerShortageHinted = true
            player.sendSystemMessage(
                Component.literal("看，钻石还在你背包里时，因为兵营左侧和团队仓库都缺钻石，生产计时会直接停住！把背包里的钻石放进兵营左侧材料栏（或团队箱），村民就会立刻开始生产！").withStyle(ChatFormatting.AQUA),
            )
        }
    }

    fun onBarracksTick(session: TutorialSession, site: SiteCoreBlockEntity) {
        if (session.step != TutorialStep.STEP_5B_PRODUCE_VILLAGER) return
        if (site.team != session.redTeam || site.producedMonster != Monsters.VILLAGER.id) return
        // Accelerate tutorial villager production from 20s to ~5s once diamond is supplied.
        val interval = shina.wallwarRebirth.building.BarracksWork.productionTicks(site, Monsters.VILLAGER)
        val minStart = (interval - 5 * MatchRules.TICKS_PER_SECOND).coerceAtLeast(0)
        if (site.actionAge in 1 until minStart) {
            site.actionAge = minStart
        }
    }

    fun onSkillUsed(server: MinecraftServer, session: TutorialSession, player: ServerPlayer, classId: String) {
        if (session.step == TutorialStep.STEP_4B_MINER_SKILL && classId == Classes.MINER) {
            session.minerSkillUsed = true
            session.broadcastMessage(server, "✔ 已开启「黄金时刻」！获得急迫 II，持续 30 秒。", ChatFormatting.GREEN)
            updateStep4BProgress(server, session)
        }
        if (session.step == TutorialStep.STEP_9_WRECKER_RAID && classId == Classes.WRECKER) {
            session.wreckerCooldownRefreshAt = server.overworld().gameTime + 15 * MatchRules.TICKS_PER_SECOND
            if (Classes.isWreckerStealthActive(player)) {
                session.broadcastMessage(server, "✔ 娴熟技巧已触发 10 秒隐身并清除了疲劳与蓄风，隐身期间挖建筑双倍伤害，趁现在速拆兵营！", ChatFormatting.AQUA)
            } else {
                session.broadcastMessage(server, "提示：已清除疲劳与蓄风，靠近敌方矿工僵尸（${MatchRules.WRECKER_INVISIBILITY_RANGE.toInt()} 格内）开技能才能触发 10 秒隐身与双倍拆家！", ChatFormatting.YELLOW)
            }
        }
    }

    fun onOreMined(server: MinecraftServer, session: TutorialSession, player: ServerPlayer) {
        if (session.step != TutorialStep.STEP_4B_MINER_SKILL) return
        session.oresMined++
        updateStep4BProgress(server, session)
    }

    fun onMinerDelivered(server: MinecraftServer, session: TutorialSession, delivered: Int) {
        if (session.step != TutorialStep.STEP_4B_MINER_SKILL) return
        val gain = minOf(delivered, 2).coerceAtLeast(1)
        session.oresMined += gain
        val shown = session.oresMined.coerceAtMost(STEP_4B_ORE_GOAL)
        session.broadcastMessage(server, "矿工僵尸交回了一批矿石！采矿进度 +$gain（当前 $shown/$STEP_4B_ORE_GOAL）", ChatFormatting.GREEN)
        updateStep4BProgress(server, session)
    }

    fun onReactorCaptureStart(server: MinecraftServer, level: ServerLevel, session: TutorialSession, site: SiteCoreBlockEntity, villager: SummonedVillager) {
        if (session.step != TutorialStep.STEP_6_CAPTURE_REACTOR) return
        if (site.blockPos != session.reactorPos) return
        villager.isInvulnerable = true
        session.protectedVillagerId = villager.uuid
        // If the villager is far away, bring it within visible walking distance (~11 blocks) with Speed II so the player watches it arrive in ~4s.
        val dist = horizontal(villager.blockPosition(), site.blockPos)
        if (dist > 16.0) {
            val approach = TutorialMap.surfacePos(session.originX, -24, -14)
            villager.snapTo(approach.x + 0.5, approach.y.toDouble(), approach.z + 0.5, villager.yRot, 0f)
        }
        villager.addEffect(MobEffectInstance(MobEffects.SPEED, 20 * 20, 1, false, false))
        session.broadcastMessage(server, "无职业村民正在快步赶来接管矿物反应堆，请稍候！", ChatFormatting.GREEN)
    }

    fun onReactorCaptured(server: MinecraftServer, level: ServerLevel, session: TutorialSession, site: SiteCoreBlockEntity) {
        if (session.step != TutorialStep.STEP_6_CAPTURE_REACTOR) return
        if (site.blockPos != session.reactorPos || site.team != session.redTeam) return
        completeCue(server, session, "✔ 反应堆在游戏中有 3 级基地的产速，在未被占领时没有任何作用；如果我们能在游戏中占到反应堆，那么就会比敌方有更多的基础资源产量！")
        advanceToStep7(server, level, session)
    }

    fun onModuleInstalled(server: MinecraftServer, level: ServerLevel, session: TutorialSession, site: SiteCoreBlockEntity, slot: ModuleSlot) {
        if (session.step != TutorialStep.STEP_8B_MODULE_TWO) return
        if (site.team != session.redTeam || site.buildingId != Buildings.TESLA.id) return
        if (slot != ModuleSlot.SECONDARY) return
        completeCue(server, session, "✔ 强化模块 II 已装配，特斯拉电塔的生命值与生命上限各提高了 10 点！")
        advanceToStep8C(server, session)
    }

    fun onBuildingDestroyed(server: MinecraftServer, level: ServerLevel, session: TutorialSession, site: SiteCoreBlockEntity) {
        if (session.step == TutorialStep.STEP_9_WRECKER_RAID && site.blockPos == session.enemyBarracksPos) {
            completeCue(server, session, "✔ 敌方兵营已摧毁！为正面战场减轻了很大压力。")
            advanceToStep10(server, level, session)
        }
    }

    fun onBaseFallen(server: MinecraftServer, level: ServerLevel, session: TutorialSession, fallenTeam: String) {
        if (session.step == TutorialStep.COMPLETED) return
        if (fallenTeam == session.blueTeam) {
            session.step = TutorialStep.COMPLETED
            session.stepTicks = 0
            session.victoryTicks = 6 * MatchRules.TICKS_PER_SECOND
            session.updateBossBar()
            session.broadcastTitle(server, "新手教程通关！", "你已掌握《战墙：重生》核心玩法", ChatFormatting.GOLD)
            session.broadcastSound(server, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f)
            session.broadcastMessage(server, "恭喜你通过了新手教程！通过本教程，你应该已经了解了大致的游戏玩法。现在你可以召集朋友，或者与路人一起，通过大厅终端加入游戏，来一场实战！", ChatFormatting.GREEN)
            session.broadcastMessage(server, "当然，如果你还想再体验一遍新手教程，我还在这里等你~（6 秒后自动返回大厅）", ChatFormatting.AQUA)
            // Celebratory particles at player positions.
            for (player in session.onlinePlayers(server)) {
                level.sendParticles(ParticleTypes.FIREWORK, player.x, player.y + 1.5, player.z, 35, 0.8, 0.8, 0.8, 0.15)
            }
        }
    }

    fun clampBuildingDamage(session: TutorialSession, site: SiteCoreBlockEntity, incoming: Int): Int {
        // Enemy base and its perimeter defenses are invulnerable until Step 10
        // (excluding Step 9's enemy barracks/tesla outpost).
        if (site.team == session.blueTeam && session.step.enemyBaseProtected &&
            site.blockPos != session.enemyBarracksPos && site.blockPos != session.enemyTeslaPos
        ) {
            return 0
        }
        // Own base protected during Steps 1-9.
        if (site.buildingId == Buildings.BASE.id && site.team == session.redTeam && session.step.ordinal < TutorialStep.STEP_10_FINAL_PUSH.ordinal) {
            return if (site.health <= 30) 0 else incoming
        }
        // Wall A protected >= 15 during Step 7.
        if (site.blockPos == session.wallAPos && session.step == TutorialStep.STEP_7_WALL_DEMO) {
            return minOf(incoming, (site.health - 15).coerceAtLeast(0))
        }
        // Wall B protected >= 15 during Step 8.
        if (site.blockPos == session.wallBPos && session.step.number == 8) {
            return minOf(incoming, (site.health - 15).coerceAtLeast(0))
        }
        // Player's Step 8 Tesla protected >= 3 until Step 8 finishes.
        if (site.blockPos == session.playerTeslaPos && (session.step == TutorialStep.STEP_8B_MODULE_TWO || session.step == TutorialStep.STEP_8C_UPGRADE_TESLA)) {
            return minOf(incoming, (site.health - 3).coerceAtLeast(0))
        }
        return incoming
    }

    // ---- Step transitions ----

    private fun advanceToStep2A(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_2A_BARRACKS
        session.stepTicks = 0
        session.updateBossBar()
        ensureTeamResource(server, session, Items.IRON_INGOT, 24)
        ensureTeamResource(server, session, Items.REDSTONE, 4)
        session.broadcastTitle(server, "建造兵营", "在「建筑」页购买并放置「兵营核心」", ChatFormatting.GREEN)
        session.broadcastMessage(server, "基地升至 2 级后，产出红石、青金石的速率从 14 秒 1 个变为 7 秒 1 个！", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "现在，打开基地商店，进入「建筑」页，购买一个「兵营核心」，随后将其放置在绿色粒子围成的圈中吧！", ChatFormatting.WHITE)
    }

    private fun advanceToStep2B(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_2B_TOWER
        session.stepTicks = 0
        session.updateBossBar()
        ensureTeamResource(server, session, Items.COPPER_INGOT, 16)
        session.broadcastTitle(server, "前线布防与延伸", "购买「弩架核心」并放置在指定位置", ChatFormatting.GREEN)
        session.broadcastMessage(server, "现在，回到基地商店，购买一个「弩架核心」，然后放置在指定位置吧！", ChatFormatting.WHITE)
        session.broadcastMessage(server, "tips：在本游戏中，所有己方的建筑都必须放在任意己方建筑 16 格范围内。", ChatFormatting.YELLOW)
    }

    private fun advanceToStep3(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_3_CHAIN_TO_REACTOR
        session.stepTicks = 0
        session.updateBossBar()
        ensureTeamResource(server, session, Items.COPPER_INGOT, 32)
        session.broadcastTitle(server, "拓宽战线", "一步步把建筑延伸至目标反应堆附近", ChatFormatting.GOLD)
        session.broadcastMessage(server, "现在，把你的战线一步步拓宽，直到可以把建筑放在目标反应堆附近吧！", ChatFormatting.WHITE)
    }

    private fun advanceToStep4A(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_4A_PLACE_RELAY
        session.stepTicks = 0
        session.updateBossBar()
        val players = session.onlinePlayers(server)
        players.firstOrNull()?.let { giveItem(it, ItemStack(ModItems.CORE_RELAY)) }
        session.broadcastTitle(server, "建立前线据点", "把「传输装置核心」放在绿色标记框内", ChatFormatting.AQUA)
        session.broadcastMessage(server, "注意，你的背包里面多出来一个「传输装置核心」（别称 UDP），把它放在绿色标记框内吧！", ChatFormatting.WHITE)
    }

    private fun advanceToStep4B(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_4B_MINER_SKILL
        session.stepTicks = 0
        session.minerSkillUsed = false
        session.oresMined = 0
        for (member in session.memberStates.values) member.skillReadyAt = 0L
        session.updateBossBar("【4/10】使用「黄金时刻」(时钟)，挖矿或等待矿工交矿（0/$STEP_4B_ORE_GOAL）")
        session.broadcastTitle(server, "矿工技能：黄金时刻", "右键时钟开急迫，挖掘周围矿石！", ChatFormatting.GOLD)
        session.broadcastMessage(server, "传输装置是一个便携的商店，你可以通过传输打开己方基地的商店。除此之外，传输被放下后，还会自动在附近生成一只己方的矿工僵尸。", ChatFormatting.WHITE)
        session.broadcastMessage(server, "矿工僵尸还可在兵营到达 2 级时生成，它会挖掘离它最近的矿物，随后回到基地处，视为基地完成一次生产，因此它挖掘的是铁铜，却可以为你产出红石与青金石哦。并且，矿工僵尸还会寻路到最近的传输装置处完成交矿工作。", ChatFormatting.GRAY)
        session.broadcastMessage(server, "矿工挖矿时必定额外掉落一份。使用「黄金时刻」（时钟）可获得急迫 II，持续 30 秒。", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "尝试使用你的技能，挖掘周围的矿石吧！（矿工僵尸交矿也会增加进度）", ChatFormatting.AQUA)
    }

    private fun updateStep4BProgress(server: MinecraftServer, session: TutorialSession) {
        val count = session.oresMined.coerceAtMost(STEP_4B_ORE_GOAL)
        val skillHint = if (session.minerSkillUsed) "✔技能已开" else "请右键「黄金时刻」"
        session.updateBossBar("【4/10】$skillHint · 挖矿/矿工交矿进度（$count/$STEP_4B_ORE_GOAL）")
        if (session.minerSkillUsed && session.oresMined >= STEP_4B_ORE_GOAL) {
            completeCue(server, session, "✔ 采矿完成！")
            advanceToStep4C(server, session)
        }
    }

    private fun advanceToStep4C(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_4C_BASE_LV3
        session.stepTicks = 0
        session.updateBossBar()
        // Ensure players have enough iron & copper to upgrade Base to Lv3 immediately after mining 10 ores.
        ensureTeamResource(server, session, Items.IRON_INGOT, 64)
        ensureTeamResource(server, session, Items.COPPER_INGOT, 64)
        session.broadcastTitle(server, "远程升级 3 级基地", "可用「传输装置」或随身「便携终端」升级", ChatFormatting.AQUA)
        session.broadcastMessage(server, "现在，尝试将你的基地升为 3 级吧。还记得传输装置吗？你可以使用它来远程升级你的基地；除此之外，你背包中的便携终端也可以用来管理你的团队箱，以及对基地进行升级等操作。", ChatFormatting.WHITE)
    }

    private fun advanceToStep5A(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.step = TutorialStep.STEP_5A_BARRACKS_LV2
        session.stepTicks = 0
        session.updateBossBar()
        ensureTeamResource(server, session, Items.IRON_INGOT, 32)
        // Give 1 Diamond directly into player backpack to teach barracks material deduction in Step 5b!
        session.onlinePlayers(server).firstOrNull()?.let { giveItem(it, ItemStack(Items.DIAMOND, 1)) }

        val barracksPos = session.playerBarracksPos ?: TutorialMap.at(session.originX, TutorialMap.BARRACKS_HINT_OFFSET)
        val tpPos = TutorialMap.surfacePos(session.originX, (barracksPos.x - session.originX) + 4, barracksPos.z)
        val yaw = yawToward(tpPos, barracksPos)
        for (player in session.onlinePlayers(server)) {
            MatchRoster.teleport(player, level, tpPos.x + 0.5, tpPos.y.toDouble(), tpPos.z + 0.5, yaw)
        }

        session.broadcastTitle(server, "解锁钻石与村民", "兵营升至 2 级并生产 1 只「村民」", ChatFormatting.AQUA)
        session.broadcastMessage(server, "基地到达 3 级后，每 7 秒会有 10% 概率额外产出 1 颗钻石。", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "看！你手里已经有一颗钻石啦，是送你的哦。注意到刚刚反应堆的炉子周围有敌方队伍的粒子环绕了吗？它已经被敌方占领了，咱们如果想把它占回来，需要用到「村民」。", ChatFormatting.WHITE)
        session.broadcastMessage(server, "现在，把你的兵营升至 2 级，然后尝试生成一只村民吧！注意不要忘记把钻石放到兵营左侧空位或者团队箱中哦，兵营不会偷吃你身上的资源的。", ChatFormatting.AQUA)

        // If player somehow already upgraded barracks to Lv2 earlier, jump straight to 5B!
        val barracks = SiteCores.find(level, barracksPos)
        if (barracks != null && barracks.buildingLevel >= 2) {
            advanceToStep5B(server, level, session)
            return
        }
    }

    private fun advanceToStep5B(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.step = TutorialStep.STEP_5B_PRODUCE_VILLAGER
        session.stepTicks = 0
        session.villagerShortageHinted = false
        session.updateBossBar()
        session.playerBarracksPos?.let { pos ->
            val barracks = SiteCores.find(level, pos)
            if (barracks != null && !barracks.marching) {
                barracks.marching = true
                barracks.setChanged()
            }
        }
        session.broadcastMessage(server, "兵营已恢复出征状态！右键 2 级兵营点选右侧「唤灵·村民」，把钻石放到兵营左侧空位或团队箱中即可开始生产（教程已将村民产出加速至 5 秒）。", ChatFormatting.WHITE)
    }

    private fun advanceToStep6(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.step = TutorialStep.STEP_6_CAPTURE_REACTOR
        session.stepTicks = 0
        session.updateBossBar()
        val tpPos = TutorialMap.surfacePos(session.originX, -27, -22)
        val yaw = yawToward(tpPos, session.reactorPos)
        for (player in session.onlinePlayers(server)) {
            MatchRoster.teleport(player, level, tpPos.x + 0.5, tpPos.y.toDouble(), tpPos.z + 0.5, yaw)
        }
        session.broadcastTitle(server, "争夺矿物反应堆", "打开矿物反应堆并点击「占领」", ChatFormatting.GOLD)
        session.broadcastMessage(server, "现在咱们也有村民啦，打开矿物反应堆，然后把它占领回来吧！", ChatFormatting.WHITE)
    }

    private fun advanceToStep7(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.step = TutorialStep.STEP_7_WALL_DEMO
        session.stepTicks = 0
        session.demoStage = 0
        session.demoMobIds.clear()
        session.updateBossBar()

        val vantage = TutorialMap.vantagePos(session.originX)
        val yaw = yawToward(vantage, session.wallAPos)
        for (player in session.onlinePlayers(server)) {
            player.addEffect(MobEffectInstance(MobEffects.INVISIBILITY, 20 * MatchRules.TICKS_PER_SECOND, 0, false, false, false))
            MatchRoster.teleport(player, level, vantage.x + 0.5, vantage.y.toDouble(), vantage.z + 0.5, yaw)
        }
        session.broadcastTitle(server, "防御布阵演示", "注意观察城墙承伤与炮台摆位对比！", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "城墙是最基础的防御单位，相比其他建筑它的基础生命值很高，同时会吸引绝大多数敌方怪物前进摧毁。现在，让咱们看看防御塔们配合的表现吧！", ChatFormatting.WHITE)
    }

    private fun tickStep7Demo(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        if (session.stepTicks % 20 == 0) {
            for (player in session.onlinePlayers(server)) {
                player.addEffect(MobEffectInstance(MobEffects.INVISIBILITY, 4 * MatchRules.TICKS_PER_SECOND, 0, false, false, false))
            }
        }
        val wallSite = SiteCores.find(level, session.wallAPos)
        if (session.demoStage == 0 && session.stepTicks >= 10) {
            session.demoStage = 1
            // Spawn 3 enemy mobs outside Wall A (east side) to attack Wall A.
            val spawnPoints = listOf(
                TutorialMap.surfacePos(session.originX, -1, 6) to Monsters.ZOMBIE,
                TutorialMap.surfacePos(session.originX, 0, 8) to Monsters.HUSK,
                TutorialMap.surfacePos(session.originX, -1, 10) to Monsters.ZOMBIE,
            )
            for ((pos, def) in spawnPoints) {
                val mob = Summoning.place(level, def, session.blueTeam, pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5, 90f)
                if (mob != null) {
                    mob.health = minOf(mob.health, 24f)
                    session.demoMobIds.add(mob.uuid)
                }
            }
        }
        if (session.demoStage == 1 && session.stepTicks >= 55) {
            session.demoStage = 2
            val wallX = wallSite?.blockPos?.x ?: (session.originX + TutorialMap.WALL_A_OFFSET.x)
            val wallZ = wallSite?.blockPos?.z ?: TutorialMap.WALL_A_OFFSET.z
            val wallBaseY = wallSite?.partPositions?.minOfOrNull { it.y } ?: TutorialMap.surfaceY(TutorialMap.WALL_A_OFFSET.x, TutorialMap.WALL_A_OFFSET.z)
            val wallTopY = wallSite?.partPositions?.maxOfOrNull { it.y } ?: (wallBaseY + 5)

            // 1. Good Crossbow Tower ON TOP of Wall A (north side).
            TutorialMap.placeBuildingForced(level, BlockPos(wallX, wallTopY + 1, wallZ - 2), Buildings.TOWER, session.redTeam, Direction.EAST, 1)
            // 2. Good Cannon ON TOP of Wall A (south side).
            val topCannon = TutorialMap.placeBuildingForced(level, BlockPos(wallX, wallTopY + 1, wallZ + 2), Buildings.CANNON, session.redTeam, Direction.EAST, 1)
            if (topCannon != null) topCannon.actionAge = MatchRules.CANNON_INTERVAL.first() - 10
            // 3. BAD Cannon directly BEHIND Wall A on ground level -> 60-deg arc slams right into the wall!
            val badCannon = TutorialMap.placeBuildingForced(level, BlockPos(wallX - 2, wallBaseY, wallZ), Buildings.CANNON, session.redTeam, Direction.EAST, 1)
            if (badCannon != null) {
                badCannon.actionAge = MatchRules.CANNON_INTERVAL.first() - 10
                session.badCannonPos = badCannon.blockPos.immutable()
                val label = Display.TextDisplay(EntityType.TEXT_DISPLAY, level).apply {
                    setPos(badCannon.blockPos.x + 0.5, badCannon.blockPos.y + 1.8, badCannon.blockPos.z + 0.5)
                    billboardConstraints = Display.BillboardConstraints.CENTER
                    text = Component.literal("❌ 反面案例：被城墙遮挡，炮弹撞墙").withStyle(ChatFormatting.RED)
                    backgroundColor = 0xAA000000.toInt()
                }
                if (level.addFreshEntity(label)) session.badCannonLabelId = label.uuid
            }
            session.broadcastSound(server, SoundEvents.STONE_PLACE, 1f, 0.9f)
        }
        if (session.demoStage == 2 && session.stepTicks >= 95) {
            session.demoStage = 3
            session.broadcastTitle(server, "高地布防 vs 弹道遮挡", "把炮台和弩架架在城墙上，切忌放在实心墙后！", ChatFormatting.GOLD)
            session.broadcastMessage(server, "✔ 墙顶的弩架与炮台视野开阔，且敌方唤灵会先拆支撑它们的城墙。", ChatFormatting.GREEN)
            session.broadcastMessage(server, "✘ 地面那座城墙后的炮台，炮弹直接撞上了身前的城墙，完全打不到墙外敌人！", ChatFormatting.RED)
        }
        if (session.demoStage >= 3) {
            val aliveDemo = session.demoMobIds.count { id -> level.getEntity(id)?.isAlive == true }
            if ((aliveDemo == 0 && session.stepTicks >= 170) || session.stepTicks >= 290) {
                for (id in session.demoMobIds) level.getEntity(id)?.discard()
                session.demoMobIds.clear()
                session.badCannonPos?.let { pos -> SiteCores.find(level, pos)?.destroy() }
                session.badCannonPos = null
                session.badCannonLabelId?.let { level.getEntity(it)?.discard() }
                session.badCannonLabelId = null
                advanceToStep8A(server, level, session)
            }
        }
    }

    private fun advanceToStep8A(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.step = TutorialStep.STEP_8A_PLACE_TESLA
        session.stepTicks = 0
        session.step8KillTimer = -1
        session.updateBossBar()

        // Ensure enough resources for Tesla (24 copper) + Reinforce Module 2 (32 lapis) + Upgrade Lv2 (24 copper).
        ensureTeamResource(server, session, Items.COPPER_INGOT, 48)
        ensureTeamResource(server, session, Items.LAPIS_LAZULI, 32)

        // Ensure a friendly Relay exists near Wall B in case player put Relay far away.
        if (session.playerRelayPos == null || SiteCores.find(level, session.playerRelayPos!!) == null) {
            val fallbackRelay = TutorialMap.placeBuildingForced(level, TutorialMap.at(session.originX, TutorialMap.RELAY_HINT_OFFSET), Buildings.RELAY, session.redTeam, Direction.EAST, 1)
            session.playerRelayPos = fallbackRelay?.blockPos?.immutable()
        }

        val tpPos = TutorialMap.surfacePos(session.originX, -18, -14)
        val yaw = yawToward(tpPos, session.wallBPos)
        for (player in session.onlinePlayers(server)) {
            player.removeEffect(MobEffects.INVISIBILITY)
            MatchRoster.teleport(player, level, tpPos.x + 0.5, tpPos.y.toDouble(), tpPos.z + 0.5, yaw)
        }

        // Spawn scripted AI Raider outside Wall B.
        val raiderPos = TutorialMap.surfacePos(session.originX, -4, -11)
        val raider = TutorialRaiderEntity(ModMonsters.TUTORIAL_RAIDER, level).apply {
            raiderTeam = session.blueTeam
            slotIndex = session.slotIndex
            targetPos = session.wallBPos
            healthFloor = 8f
            digMinHealth = 15
            digIntervalTicks = 28
            snapTo(raiderPos.x + 0.5, raiderPos.y.toDouble(), raiderPos.z + 0.5, 90f, 0f)
        }
        val board = server.scoreboard
        board.getPlayerTeam(session.blueTeam)?.let { board.addPlayerToTeam(raider.scoreboardName, it) }
        if (level.addFreshEntity(raider)) {
            session.raiderId = raider.uuid
        }

        session.broadcastTitle(server, "敌方玩家来袭！", "购买「特斯拉电塔」(24铜)阻挡推进", ChatFormatting.RED)
        session.broadcastMessage(server, "有一名敌方玩家过来了，他正在破坏我们的城墙。以防万一，我们可以购买「特斯拉电塔」来阻挡敌方玩家的推进！", ChatFormatting.WHITE)
    }

    private fun advanceToStep8B(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.step = TutorialStep.STEP_8B_MODULE_TWO
        session.stepTicks = 0
        session.updateBossBar()
        ensureTeamResource(server, session, Items.LAPIS_LAZULI, 32)
        val raider = session.raiderId?.let { level.getEntity(it) as? TutorialRaiderEntity }
        if (raider != null) {
            raider.targetPos = session.playerTeslaPos
            raider.digMinHealth = 3
            raider.digIntervalTicks = 22
            raider.healthFloor = 8f
        }
        session.broadcastTitle(server, "电塔告急！", "购买「强化模块 II」为特斯拉电塔装配！", ChatFormatting.RED)
        session.broadcastMessage(server, "在放下特斯拉电塔后，它会自动攻击范围内的敌方玩家/怪物（优先攻击玩家），被命中单位会被施加失明、缓慢、挖掘疲劳与虚弱。", ChatFormatting.WHITE)
        session.broadcastMessage(server, "tips：当你无法保证自己能够凭靠能力击杀敌方玩家时，放一个特斯拉电塔总归是对的。", ChatFormatting.GRAY)
        session.broadcastMessage(server, "1 级的电塔基础只有 10 点生命，且它的攻击并不高，在没有玩家/防御设施配合时很难防住敌方玩家。我们的团队箱中有很多青金石，可以在「建筑」页购买强化模块 II 为特斯拉电塔装配。", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "特斯拉电塔装备强化模块 II 后，它的生命值与生命上限都将提高 10 点。", ChatFormatting.AQUA)
    }

    private fun advanceToStep8C(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_8C_UPGRADE_TESLA
        session.stepTicks = 0
        session.step8KillTimer = -1
        session.updateBossBar()
        ensureTeamResource(server, session, Items.COPPER_INGOT, 24)
        session.broadcastTitle(server, "进攻是最好的防守！", "升级特斯拉电塔，提升它的基础攻击吧！", ChatFormatting.GOLD)
        session.broadcastMessage(server, "进攻是最好的防守！升级特斯拉电塔，提升它的基础攻击吧！", ChatFormatting.WHITE)
        session.broadcastMessage(server, "tips：除基地外，任意可升级建筑在升级时都能立即回复 50% 的最大生命。", ChatFormatting.YELLOW)
    }

    private fun tickStep8Finale(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        val tesla = session.playerTeslaPos?.let { SiteCores.find(level, it) } ?: return
        if (tesla.buildingLevel < 2) return
        val raider = session.raiderId?.let { level.getEntity(it) as? TutorialRaiderEntity }
        if (raider == null || !raider.isAlive) {
            session.raiderId = null
            session.broadcastMessage(server, "✔ 看，我们靠着升级电塔击杀了敌方玩家，守住了我们的防线！", ChatFormatting.GREEN)
            advanceToStep9(server, level, session)
            return
        }
        if (session.step8KillTimer >= 0) {
            session.step8KillTimer++
            if (session.step8KillTimer >= 120) {
                raider.hurtServer(level, level.damageSources().lightningBolt(), 100f)
            }
        }
    }

    private fun advanceToStep9(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.step = TutorialStep.STEP_9_WRECKER_RAID
        session.stepTicks = 0
        session.wreckerCooldownRefreshAt = 0L
        session.enemyMinerIds.clear()
        session.updateBossBar()

        // Spawn enemy outpost: Lv1 Barracks (resting) + Lv1 Tesla + 2 No-AI invulnerable Enemy Miner Zombies.
        val eBarracks = TutorialMap.placeBuildingForced(level, TutorialMap.at(session.originX, TutorialMap.ENEMY_BARRACKS_OFFSET), Buildings.BARRACKS, session.blueTeam, Direction.WEST, 1)
        if (eBarracks != null) {
            eBarracks.marching = false
            eBarracks.setChanged()
            session.enemyBarracksPos = eBarracks.blockPos.immutable()
        }
        val eTesla = TutorialMap.placeBuildingForced(level, TutorialMap.at(session.originX, TutorialMap.ENEMY_TESLA_OFFSET), Buildings.TESLA, session.blueTeam, Direction.WEST, 1)
        if (eTesla != null) {
            eTesla.actionAge = MatchRules.TESLA_INTERVAL[0] - 10
            session.enemyTeslaPos = eTesla.blockPos.immutable()
        }
        for (offset in listOf(TutorialMap.ENEMY_MINER_1_OFFSET, TutorialMap.ENEMY_MINER_2_OFFSET)) {
            val pos = TutorialMap.at(session.originX, offset)
            val miner = Summoning.place(level, Monsters.MINER, session.blueTeam, pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5, 45f)
            if (miner is net.minecraft.world.entity.Mob) {
                miner.isNoAi = true
                miner.isInvulnerable = true
                session.enemyMinerIds.add(miner.uuid)
            }
        }

        // Switch players to Wrecker profession & give iron pickaxe (do NOT teleport; let players run to the outpost).
        for (player in session.onlinePlayers(server)) {
            val member = session.memberStates[player.uuid]
            if (member != null) {
                member.classId = Classes.WRECKER
                member.classLocked = true
                member.skillReadyAt = 0L
                member.wreckerStealthUntil = 0L
            }
            SkillInventory.strip(player)
            TutorialManager.syncItems(player)
            if (!hasItem(player, Items.IRON_PICKAXE)) giveItem(player, ItemStack(Items.IRON_PICKAXE))
        }

        val salvagePercent = MatchRules.WRECKER_SALVAGE_NUM * 100 / MatchRules.WRECKER_SALVAGE_DEN
        val stealthRange = MatchRules.WRECKER_INVISIBILITY_RANGE.toInt()
        session.broadcastTitle(server, "临时职业：破坏手", "前往东北光柱处，隐身拆掉敌方兵营！", ChatFormatting.LIGHT_PURPLE)
        session.broadcastMessage(server, "现在你的职业是「破坏手」，它的被动效果让你在拆除掉敌方的建筑后，会返还 ${salvagePercent}% 的造价（包含升级的造价哦）。", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "主动技能「娴熟技巧」在使用后会立即清除你的挖掘疲劳与蓄风，同时若周围 ${stealthRange} 格内有敌方唤灵，还可以让你进入 10 秒的隐身状态。当你隐身时，你对建筑造成的伤害为 2（基础为 1）。", ChatFormatting.AQUA)
        session.broadcastMessage(server, "看！敌方布置了特斯拉电塔与兵营，现在没有玩家防守。我们可以利用敌方的矿工进入隐身，破坏掉敌方的特斯拉电塔，随后再破坏掉敌方的兵营，为正面战场减轻压力。", ChatFormatting.WHITE)
    }

    private fun tickStep9(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        val now = server.overworld().gameTime
        if (session.wreckerCooldownRefreshAt in 1..now) {
            session.wreckerCooldownRefreshAt = 0L
            for (member in session.memberStates.values) {
                if (member.skillReadyAt > now) member.skillReadyAt = 0L
            }
            session.broadcastMessage(server, "提示：「娴熟技巧」冷却已为你刷新，可再次右键隐身拆完敌方兵营！", ChatFormatting.AQUA)
        }
    }

    private fun advanceToStep10(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.step = TutorialStep.STEP_10_FINAL_PUSH
        session.stepTicks = 0
        session.updateBossBar()

        // Clean up enemy outpost remnants.
        session.enemyTeslaPos?.let { SiteCores.find(level, it)?.destroy() }
        session.enemyTeslaPos = null
        for (id in session.enemyMinerIds) level.getEntity(id)?.discard()
        session.enemyMinerIds.clear()

        // Clear any stray allied summons lingering near the enemy base before Step 10 unlocks.
        val enemyArea = net.minecraft.world.phys.AABB(
            (session.blueBasePos.x - 20).toDouble(),
            level.minY.toDouble(),
            (session.blueBasePos.z - 20).toDouble(),
            (session.blueBasePos.x + 20).toDouble(),
            level.maxY.toDouble(),
            (session.blueBasePos.z + 20).toDouble(),
        )
        for (entity in level.getEntities(null as net.minecraft.world.entity.Entity?, enemyArea) {
            it is shina.wallwarRebirth.monster.SummonedUnit && it.summonedTeam == session.redTeam
        }) {
            entity.discard()
        }

        // Unlock enemy base and tune HP to 80 for a crisp yet satisfying finale.
        val blueBase = SiteCores.find(level, session.blueBasePos)
        if (blueBase != null && blueBase.health > 80) {
            blueBase.health = 80
            blueBase.setChanged()
        }

        // Resume all paused red-team barracks so the player's existing barracks joins the final push!
        for (site in SiteCores.inLevel(level)) {
            if (site.team == session.redTeam && site.buildingId == Buildings.BARRACKS.id && !site.marching && session.bounds.contains(site.blockPos)) {
                site.marching = true
                site.setChanged()
            }
        }

        // Guarantee overflowing redstone + iron + copper for big army push!
        ensureTeamResource(server, session, Items.IRON_INGOT, 128)
        ensureTeamResource(server, session, Items.COPPER_INGOT, 64)
        ensureTeamResource(server, session, Items.REDSTONE, 64)

        val spawn = TutorialMap.at(session.originX, TutorialMap.RED_SPAWN_OFFSET)
        val yaw = yawToward(spawn, session.blueBasePos)
        for (player in session.onlinePlayers(server)) {
            MatchRoster.teleport(player, level, spawn.x + 0.5, spawn.y.toDouble(), spawn.z + 0.5, yaw)
        }

        session.broadcastTitle(server, "引导完成 · 总攻时刻！", "建立自己的防线与攻势，赢下胜利吧！", ChatFormatting.RED)
        session.broadcastMessage(server, "就在刚刚的时间，基地与反应堆已经囤积了大量红石以及其他矿物资源。现在建立自己的防线与攻势，赢下本场游戏的胜利吧！", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "你可以买更多的兵营同时出兵，也可以升级兵营以生成更强力的怪物；当然，也可以购买大量弩架、城墙以及其他建筑，铺设到敌方基地处，让其退无可退！", ChatFormatting.WHITE)
        session.broadcastMessage(server, "作为玩家，你当然也可以使用你的镐破坏敌方的建筑哦！", ChatFormatting.AQUA)
    }

    private fun tickVictory(server: MinecraftServer, session: TutorialSession) {
        if (session.victoryTicks < 0) return
        session.victoryTicks--
        if (session.victoryTicks > 0 && session.victoryTicks % MatchRules.TICKS_PER_SECOND == 0) {
            val sec = session.victoryTicks / MatchRules.TICKS_PER_SECOND
            for (player in session.onlinePlayers(server)) {
                player.showActionBar(Component.literal("即将返回大厅：$sec 秒").withStyle(ChatFormatting.GREEN))
            }
        }
        if (session.victoryTicks == 0) {
            for (player in session.onlinePlayers(server).toList()) {
                TutorialManager.leave(player)
            }
        }
    }

    // ---- Helpers: particles, fallbacks, geometry ----

    private fun checkStep3Reached(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        val target = TutorialMap.at(session.originX, TutorialMap.RELAY_HINT_OFFSET)
        val reached = SiteCores.inLevel(level).any { site ->
            site.team == session.redTeam &&
                site.health > 0 &&
                site.blockPos != session.wallAPos &&
                site.blockPos != session.wallBPos &&
                horizontal(site.blockPos, target) <= 14.0
        }
        if (reached) {
            completeCue(server, session, "✔ 布线完成！目标矿井区域已进入我方建筑覆盖范围。")
            advanceToStep4A(server, session)
        }
    }

    private fun hasAnyOreInPile(level: ServerLevel, session: TutorialSession): Boolean {
        val origin = TutorialMap.at(session.originX, TutorialMap.ORE_ORIGIN_OFFSET)
        for (dx in 0 until 8) {
            for (dz in 0 until 4) {
                for (dy in 0..1) {
                    val pos = BlockPos(origin.x + dx, origin.y + dy, origin.z + dz)
                    if (shina.wallwarRebirth.world.SurfaceOres.isMineableOre(level, pos)) return true
                }
            }
        }
        return false
    }

    private fun checkFallbacks(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        when (session.step) {
            TutorialStep.STEP_1_BASE_LV2 -> {
                ensureTeamResource(server, session, Items.IRON_INGOT, 32)
                ensureTeamResource(server, session, Items.COPPER_INGOT, 32)
            }
            TutorialStep.STEP_2A_BARRACKS -> {
                if (session.playerBarracksPos == null) ensureTeamResource(server, session, Items.IRON_INGOT, 24)
                ensureTeamResource(server, session, Items.REDSTONE, 2)
            }
            TutorialStep.STEP_2B_TOWER -> ensureTeamResource(server, session, Items.COPPER_INGOT, 16)
            TutorialStep.STEP_3_CHAIN_TO_REACTOR -> {
                checkStep3Reached(server, level, session)
                ensureTeamResource(server, session, Items.COPPER_INGOT, 16)
            }
            TutorialStep.STEP_4A_PLACE_RELAY -> {
                val hasRelayItem = session.onlinePlayers(server).any { hasItem(it, ModItems.CORE_RELAY) }
                if (!hasRelayItem && session.playerRelayPos == null) {
                    session.onlinePlayers(server).firstOrNull()?.let { giveItem(it, ItemStack(ModItems.CORE_RELAY)) }
                }
            }
            TutorialStep.STEP_4B_MINER_SKILL -> {
                if (session.oresMined < STEP_4B_ORE_GOAL && !hasAnyOreInPile(level, session)) {
                    TutorialMap.placeOrePile(level, TutorialMap.at(session.originX, TutorialMap.ORE_ORIGIN_OFFSET))
                    session.broadcastMessage(server, "周围矿堆已被挖空，已为你重新补充一批深层矿石！", ChatFormatting.AQUA)
                }
            }
            TutorialStep.STEP_5A_BARRACKS_LV2 -> ensureTeamResource(server, session, Items.IRON_INGOT, 32)
            TutorialStep.STEP_5B_PRODUCE_VILLAGER -> {
                val barracks = session.playerBarracksPos?.let { SiteCores.find(level, it) }
                val totalDiamonds = TeamWarehouses.count(session.redTeam, Items.DIAMOND) +
                    (barracks?.let { countInContainer(it.barracksMaterials, Items.DIAMOND) } ?: 0) +
                    session.onlinePlayers(server).sumOf { countInInventory(it, Items.DIAMOND) }
                if (totalDiamonds == 0) {
                    session.onlinePlayers(server).firstOrNull()?.let {
                        giveItem(it, ItemStack(Items.DIAMOND, 1))
                        it.sendSystemMessage(Component.literal("已为你补发 1 颗教学钻石，请放入兵营左侧材料栏生产村民。").withStyle(ChatFormatting.YELLOW))
                    }
                }
            }
            TutorialStep.STEP_8A_PLACE_TESLA -> ensureTeamResource(server, session, Items.COPPER_INGOT, 24)
            TutorialStep.STEP_8B_MODULE_TWO -> {
                val hasMod2 = session.onlinePlayers(server).any { hasItem(it, ModItems.REINFORCE_TWO) }
                if (!hasMod2) ensureTeamResource(server, session, Items.LAPIS_LAZULI, 32)
            }
            TutorialStep.STEP_8C_UPGRADE_TESLA -> ensureTeamResource(server, session, Items.COPPER_INGOT, 24)
            else -> Unit
        }
    }

    private fun emitGuidanceParticles(level: ServerLevel, session: TutorialSession) {
        when (session.step) {
            TutorialStep.STEP_1_BASE_LV2 -> pillar(level, session.redBasePos)
            TutorialStep.STEP_2A_BARRACKS -> if (session.playerBarracksPos == null) {
                squareFrame(level, TutorialMap.at(session.originX, TutorialMap.BARRACKS_HINT_OFFSET), 3)
            }
            TutorialStep.STEP_2B_TOWER -> ring(level, towerHintPos(session), 1.5)
            TutorialStep.STEP_3_CHAIN_TO_REACTOR -> {
                ring(level, TutorialMap.at(session.originX, TutorialMap.CHAIN_HINT_1_OFFSET), 1.5)
                ring(level, TutorialMap.at(session.originX, TutorialMap.CHAIN_HINT_2_OFFSET), 1.5)
                pillar(level, session.reactorPos)
            }
            TutorialStep.STEP_4A_PLACE_RELAY -> squareFrame(level, TutorialMap.at(session.originX, TutorialMap.RELAY_HINT_OFFSET), 1)
            TutorialStep.STEP_4B_MINER_SKILL -> ring(level, TutorialMap.at(session.originX, TutorialMap.ORE_ORIGIN_OFFSET).offset(4, 1, 2), 3.0)
            TutorialStep.STEP_4C_BASE_LV3 -> session.playerRelayPos?.let { pillar(level, it) }
            TutorialStep.STEP_5A_BARRACKS_LV2, TutorialStep.STEP_5B_PRODUCE_VILLAGER ->
                (session.playerBarracksPos ?: TutorialMap.at(session.originX, TutorialMap.BARRACKS_HINT_OFFSET)).let { pillar(level, it) }
            TutorialStep.STEP_6_CAPTURE_REACTOR -> pillar(level, session.reactorPos)
            TutorialStep.STEP_8A_PLACE_TESLA -> {
                session.playerRelayPos?.let { pillar(level, it) }
                squareFrame(level, TutorialMap.at(session.originX, TutorialMap.TESLA_HINT_OFFSET), 1)
            }
            TutorialStep.STEP_8B_MODULE_TWO, TutorialStep.STEP_8C_UPGRADE_TESLA ->
                session.playerTeslaPos?.let { pillar(level, it) }
            TutorialStep.STEP_9_WRECKER_RAID -> session.enemyBarracksPos?.let { pillar(level, it) }
            TutorialStep.STEP_10_FINAL_PUSH -> pillar(level, session.blueBasePos)
            else -> Unit
        }
    }

    private fun towerHintPos(session: TutorialSession): BlockPos {
        val barracks = session.playerBarracksPos ?: return TutorialMap.at(session.originX, TutorialMap.TOWER_HINT_OFFSET)
        val defaultHint = TutorialMap.at(session.originX, TutorialMap.TOWER_HINT_OFFSET)
        if (horizontal(barracks, defaultHint) <= MatchRules.BUILDING_PLACE_NEAR - 1.0 &&
            horizontal(defaultHint, session.redBasePos) > MatchRules.BUILDING_PLACE_NEAR + 1.0
        ) {
            return defaultHint
        }
        val dx = (barracks.x - session.redBasePos.x).toDouble()
        val dz = (barracks.z - session.redBasePos.z).toDouble()
        val len = hypot(dx, dz).coerceAtLeast(1.0)
        val tx = (barracks.x + dx / len * 11.0).toInt().coerceIn(session.bounds.minX + 4, session.bounds.maxX - 4)
        val tz = (barracks.z + dz / len * 11.0).toInt().coerceIn(session.bounds.minZ + 4, session.bounds.maxZ - 4)
        return TutorialMap.surfacePos(session.originX, tx - session.originX, tz)
    }

    private fun pillar(level: ServerLevel, pos: BlockPos) {
        for (dy in 1..6) {
            level.sendParticles(ParticleTypes.END_ROD, pos.x + 0.5, pos.y + dy.toDouble(), pos.z + 0.5, 1, 0.1, 0.0, 0.1, 0.01)
        }
    }

    private fun ring(level: ServerLevel, center: BlockPos, radius: Double) {
        for (step in 0 until 12) {
            val angle = step * (Math.PI * 2.0 / 12.0)
            val px = center.x + 0.5 + cos(angle) * radius
            val pz = center.z + 0.5 + sin(angle) * radius
            val py = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, kotlin.math.floor(px).toInt(), kotlin.math.floor(pz).toInt()) + 0.35
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, px, py, pz, 1, 0.0, 0.0, 0.0, 0.0)
        }
    }

    private fun squareFrame(level: ServerLevel, center: BlockPos, half: Int) {
        fun emit(x: Int, z: Int) {
            val py = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) + 0.35
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, x + 0.5, py, z + 0.5, 1, 0.0, 0.0, 0.0, 0.0)
        }
        for (d in -half..half) {
            emit(center.x + d, center.z - half)
            emit(center.x + d, center.z + half)
            emit(center.x - half, center.z + d)
            emit(center.x + half, center.z + d)
        }
    }

    private fun completeCue(server: MinecraftServer, session: TutorialSession, message: String) {
        session.broadcastMessage(server, message, ChatFormatting.GREEN)
        session.broadcastSound(server, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.9f, 1.2f)
    }

    private fun ensureTeamResource(server: MinecraftServer, session: TutorialSession, item: Item, minAmount: Int) {
        val total = TeamWarehouses.count(session.redTeam, item) +
            session.onlinePlayers(server).sumOf { countInInventory(it, item) }
        val deficit = minAmount - total
        if (deficit <= 0) return
        var remaining = deficit
        while (remaining > 0) {
            val batch = minOf(remaining, 64)
            TeamWarehouses.deposit(session.redTeam, ItemStack(item, batch))
            remaining -= batch
        }
    }

    private fun countInInventory(player: ServerPlayer, item: Item): Int {
        var total = 0
        for (slot in 0 until player.inventory.containerSize) {
            val stack = player.inventory.getItem(slot)
            if (stack.`is`(item)) total += stack.count
        }
        return total
    }

    private fun countInContainer(container: net.minecraft.world.Container, item: Item): Int {
        var total = 0
        for (slot in 0 until container.containerSize) {
            val stack = container.getItem(slot)
            if (stack.`is`(item)) total += stack.count
        }
        return total
    }

    private fun hasItem(player: ServerPlayer, item: Item): Boolean = countInInventory(player, item) > 0

    private fun giveItem(player: ServerPlayer, stack: ItemStack) {
        if (!player.inventory.add(stack)) player.drop(stack, false)
    }

    private fun horizontal(a: BlockPos, b: BlockPos): Double =
        hypot((a.x - b.x).toDouble(), (a.z - b.z).toDouble())

    private fun yawToward(from: BlockPos, to: BlockPos): Float =
        Math.toDegrees(atan2(-(to.x - from.x).toDouble(), (to.z - from.z).toDouble())).toFloat()
}
