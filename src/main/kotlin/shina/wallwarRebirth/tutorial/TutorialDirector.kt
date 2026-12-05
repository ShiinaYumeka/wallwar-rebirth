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

    fun beginStep1(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        session.step = TutorialStep.STEP_1_BASE_LV2
        session.stepTicks = 0
        session.updateBossBar()

        val spawn = TutorialMap.at(session.originX, TutorialMap.RED_SPAWN_OFFSET)
        val yaw = yawToward(spawn, session.redBasePos)
        for (player in session.onlinePlayers(server)) {
            TutorialManager.landPlayerForPlay(player, level, session, spawn, yaw)
        }
        // Grant standard starting resources to warehouse / first player (128 iron + 128 copper).
        TeamWarehouses.deposit(session.redTeam, ItemStack(Items.IRON_INGOT, 64))
        TeamWarehouses.deposit(session.redTeam, ItemStack(Items.IRON_INGOT, 64))
        TeamWarehouses.deposit(session.redTeam, ItemStack(Items.COPPER_INGOT, 64))
        TeamWarehouses.deposit(session.redTeam, ItemStack(Items.COPPER_INGOT, 64))

        session.broadcastTitle(server, "战墙·重生 · 新手教程", "摧毁敌方基地核心获胜，守护我方基地", ChatFormatting.GOLD)
        session.broadcastMessage(server, "欢迎来到《战墙·重生》！你的目标是用资源造兵营、建防塔，摧毁东北方的敌方基地核心。", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "先试试右键我方基地核心（信标）打开商店，进入右上角【基地总览】将基地升至 2 级（需 铁锭×32、铜锭×32）。", ChatFormatting.WHITE)
        session.broadcastMessage(server, "基地会自动产出矿物并存入团队仓库，升至 2 级后红石和青金石产量直接翻倍！", ChatFormatting.GRAY)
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
                    completeCue(server, session, "✔ 基地已升至 2 级！红石与青金石产出间隔由 14 秒缩短至 7 秒。")
                    advanceToStep2A(server, session)
                }
            }
            TutorialStep.STEP_4C_BASE_LV3 -> {
                if (site.buildingId == Buildings.BASE.id && site.buildingLevel >= 3) {
                    completeCue(server, session, "✔ 基地已升至 3 级！现在有概率产出稀有资源「钻石」了。")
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
                    // Speed up the very first tutorial zombie so the player sees it spawn in ~4 seconds.
                    val interval = MatchRules.ZOMBIE_PRODUCTION_TICKS
                    site.actionAge = (interval - 4 * MatchRules.TICKS_PER_SECOND).coerceAtLeast(0)
                    site.setChanged()
                    session.broadcastMessage(server, "兵营并非免费出怪！每产 1 只唤灵·僵尸需要消耗 红石×1。", ChatFormatting.YELLOW)
                    session.broadcastMessage(server, "扣料顺序：优先扣除【兵营左侧材料栏】，不够再自动从【团队仓库】扣除（不会直接扣个人背包！）。", ChatFormatting.AQUA)
                    session.broadcastMessage(server, "注意：两边材料都不够时，兵营会暂停计时、停止出怪！右键兵营核心可查看倒计时与兵种。", ChatFormatting.GRAY)
                }
            }
            TutorialStep.STEP_2B_TOWER -> {
                if (site.buildingId == Buildings.TOWER.id) {
                    val distToBase = horizontal(site.blockPos, session.redBasePos)
                    if (distToBase > MatchRules.BUILDING_PLACE_NEAR) {
                        session.playerTowerPos = site.blockPos.immutable()
                        completeCue(server, session, "✔ 漂亮！你刚利用兵营的 16 格延伸范围，把弩架建到了基地原本够不到的前线！")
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
                        completeCue(server, session, "✔ 传输装置落地时自动附赠了 1 只矿工僵尸帮你挖矿，右键它还能随时远程打开商店！")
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
                        completeCue(server, session, "✔ 特斯拉塔已就位！电塔会优先电击敌方玩家并施加失明、缓慢与挖掘疲劳！")
                        advanceToStep8B(server, level, session)
                    } else {
                        player.sendSystemMessage(Component.literal("电塔离城墙 B 太远打不到敌方玩家，请放到城墙 B 后方绿色标记处！").withStyle(ChatFormatting.YELLOW))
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
            session.broadcastMessage(server, "✔ 已开启「黄金时刻」！30 秒急迫 I 期间，挖矿 100% 必出双倍锭！", ChatFormatting.GREEN)
            updateStep4BProgress(server, session)
        }
        if (session.step == TutorialStep.STEP_9_WRECKER_RAID && classId == Classes.WRECKER) {
            session.wreckerCooldownRefreshAt = server.overworld().gameTime + 15 * MatchRules.TICKS_PER_SECOND
            if (Classes.isWreckerStealthActive(player)) {
                session.broadcastMessage(server, "✔ 娴熟技巧已触发 10 秒隐身并清除了疲劳与蓄风，隐身期间挖建筑双倍伤害，趁现在速拆兵营！", ChatFormatting.AQUA)
            } else {
                session.broadcastMessage(server, "提示：已清除疲劳与蓄风，靠近敌方矿工僵尸（16 格内）开技能才能触发 10 秒隐身与双倍拆家！", ChatFormatting.YELLOW)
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
        completeCue(server, session, "✔ 占领成功！现在你拥有主基地 + 矿物反应堆双倍 3 级产矿效率！")
        advanceToStep7(server, level, session)
    }

    fun onModuleInstalled(server: MinecraftServer, level: ServerLevel, session: TutorialSession, site: SiteCoreBlockEntity, slot: ModuleSlot) {
        if (session.step != TutorialStep.STEP_8B_MODULE_TWO) return
        if (site.team != session.redTeam || site.buildingId != Buildings.TESLA.id) return
        if (slot != ModuleSlot.SECONDARY) return
        completeCue(server, session, "✔ 强化模块 2 已装入！特斯拉塔生命上限与当前生命瞬间各 +10（3/10 → 13/20）！")
        advanceToStep8C(server, session)
    }

    fun onBuildingDestroyed(server: MinecraftServer, level: ServerLevel, session: TutorialSession, site: SiteCoreBlockEntity) {
        if (session.step == TutorialStep.STEP_9_WRECKER_RAID && site.blockPos == session.enemyBarracksPos) {
            completeCue(server, session, "✔ 敌方兵营已摧毁！破坏手隐身期间拆建筑伤害翻倍，拆毁还返还 20% 造价，实战偷家极强！")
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
            session.broadcastTitle(server, "新手教程通关！", "你已掌握《战墙·重生》核心玩法", ChatFormatting.GOLD)
            session.broadcastSound(server, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f)
            session.broadcastMessage(server, "🎉 恭喜通关《战墙·重生》新手教程！", ChatFormatting.GREEN)
            session.broadcastMessage(server, "你已掌握：基地升级、兵营扣料与出兵、16格布线、传输与矿工、村民占矿井、城墙高地布防、电塔强化与升级回血、破坏手隐身拆家、红石爆兵平推！", ChatFormatting.YELLOW)
            session.broadcastMessage(server, "6 秒后自动返回大厅。回到大厅后右键【大厅终端】可浏览全部 14 种职业、唤灵与建筑图鉴，组队开战！", ChatFormatting.AQUA)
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
        session.broadcastTitle(server, "建造兵营", "在商店买「兵营」(24铁)并放置，开始出僵尸", ChatFormatting.GREEN)
        session.broadcastMessage(server, "右键基地核心 → 点击【建筑】栏购买「兵营核心」(铁锭×24)，放到前方绿色标记框内！", ChatFormatting.WHITE)
    }

    private fun advanceToStep2B(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_2B_TOWER
        session.stepTicks = 0
        session.updateBossBar()
        ensureTeamResource(server, session, Items.COPPER_INGOT, 16)
        session.broadcastTitle(server, "前线布防与延伸", "买「弩架」(16铜)，放在远离基地、靠近兵营处", ChatFormatting.GREEN)
        session.broadcastMessage(server, "所有建筑必须放在任意己方建筑 16 格内！借助兵营，把「弩架核心」(铜锭×16)放到远离基地、靠近兵营的绿色标记处。", ChatFormatting.WHITE)
    }

    private fun advanceToStep3(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_3_CHAIN_TO_REACTOR
        session.stepTicks = 0
        session.updateBossBar()
        ensureTeamResource(server, session, Items.COPPER_INGOT, 32)
        session.broadcastTitle(server, "向外布线", "一路铺设建筑，推进至左侧的矿物反应堆", ChatFormatting.GOLD)
        session.broadcastMessage(server, "用便宜的「城墙」(12铜)或「弩架」(16铜)，每步不超过 16 格接力往西北方向布线，直到抵达蓝队占领的矿物反应堆旁！", ChatFormatting.WHITE)
        session.broadcastMessage(server, "提示：顺着地上的绿色中继标记点铺过去，只要有建筑靠近目标光柱就算布线成功。", ChatFormatting.GRAY)
    }

    private fun advanceToStep4A(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_4A_PLACE_RELAY
        session.stepTicks = 0
        session.updateBossBar()
        val players = session.onlinePlayers(server)
        players.firstOrNull()?.let { giveItem(it, ItemStack(ModItems.CORE_RELAY)) }
        session.broadcastTitle(server, "建立前线据点", "在矿井旁放下获赠的「传输装置」", ChatFormatting.AQUA)
        session.broadcastMessage(server, "已赠予 1 个「传输装置核心」！请将它放在矿物反应堆与矿堆之间的绿色标记框内。", ChatFormatting.WHITE)
        session.broadcastMessage(server, "传输装置落地会自动赠送 1 只矿工僵尸帮你采矿，既能就近交矿，右键还能远程打开商店！", ChatFormatting.GRAY)
    }

    private fun advanceToStep4B(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_4B_MINER_SKILL
        session.stepTicks = 0
        session.minerSkillUsed = false
        session.oresMined = 0
        for (member in session.memberStates.values) member.skillReadyAt = 0L
        session.updateBossBar("【4/10】手持「黄金时刻」右键开矿工技能，挖矿或矿工交矿（0/$STEP_4B_ORE_GOAL）")
        session.broadcastTitle(server, "矿工技能：黄金时刻", "右键时钟开急迫，挖掘周围深层矿石！", ChatFormatting.GOLD)
        session.broadcastMessage(server, "你的默认职业是「矿工」：挖矿有 50% 概率双倍掉落，右键【黄金时刻】(时钟)获得 30 秒急迫 I 后双倍掉落 100% 触发！而且挖矿直接掉锭（矿工僵尸交矿也会增加进度）！", ChatFormatting.WHITE)
    }

    private fun updateStep4BProgress(server: MinecraftServer, session: TutorialSession) {
        val count = session.oresMined.coerceAtMost(STEP_4B_ORE_GOAL)
        val skillHint = if (session.minerSkillUsed) "✔技能已开" else "请右键「黄金时刻」"
        session.updateBossBar("【4/10】$skillHint · 挖矿/矿工交矿进度（$count/$STEP_4B_ORE_GOAL）")
        if (session.minerSkillUsed && session.oresMined >= STEP_4B_ORE_GOAL) {
            completeCue(server, session, "✔ 采矿完成！矿工技能配合急迫刷矿效率极高。")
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
        session.broadcastTitle(server, "远程升级 3 级基地", "可用「传输装置」或随身「局内终端」升级", ChatFormatting.AQUA)
        session.broadcastMessage(server, "不用跑回老家！有两种办法可以远程将基地升至 3 级（铁锭×64、铜锭×64）：", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "① 右键面前的【传输装置】→【打开商店】→【基地总览】升级（还能买建筑与装备）；", ChatFormatting.WHITE)
        session.broadcastMessage(server, "② 直接右键背包里的【局内终端】(追溯指针)！哪怕基地还没装扩散模块，终端也随时能用「团队箱」和「基地总览」远程升级基地！", ChatFormatting.AQUA)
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

        // If player somehow already upgraded barracks to Lv2 earlier, jump straight to 5B!
        val barracks = SiteCores.find(level, barracksPos)
        if (barracks != null && barracks.buildingLevel >= 2) {
            advanceToStep5B(server, level, session)
            return
        }
        session.broadcastTitle(server, "解锁钻石与村民", "先将兵营升至 2 级（32铁），再产出村民", ChatFormatting.AQUA)
        session.broadcastMessage(server, "3 级基地已解锁钻石产出，这里先发你 1 颗钻石放在背包里！", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "「唤灵·村民」是 2 级单位，请先右键兵营核心，点击左上角经验瓶将兵营升至 2 级（需 铁锭×32）。", ChatFormatting.WHITE)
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
        session.broadcastMessage(server, "兵营已恢复出兵状态！现在右键 2 级兵营，点选右侧【唤灵·村民】，再把背包里的钻石放进【兵营左侧材料栏】（或团队箱）开始生产！", ChatFormatting.WHITE)
        session.broadcastMessage(server, "提示：记得我们在第 2 步提过的吗——兵营不扣个人背包，缺料时会暂停计时！（教程已为你将村民产出加速至 5 秒，正式局 2 级兵营为 20 秒）", ChatFormatting.GRAY)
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
        session.broadcastTitle(server, "争夺矿物反应堆", "右键蓝队矿物反应堆核心，点击「占领」", ChatFormatting.GOLD)
        session.broadcastMessage(server, "右键面前的蓝队矿物反应堆核心，点击下方绿宝石【占领】，全图最近的无职业村民就会自动赶来接管！", ChatFormatting.WHITE)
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
        session.broadcastMessage(server, "已为你开启临时隐身避免被敌方唤灵索敌。城墙能吸引并阻挡绝大多数敌方唤灵前进（蜘蛛会爬墙绕过），看看接下来几座防塔的表现吧！", ChatFormatting.WHITE)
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
            if (topCannon != null) topCannon.actionAge = MatchRules.CANNON_INTERVAL - 10
            // 3. BAD Cannon directly BEHIND Wall A on ground level -> 60-deg arc slams right into the wall!
            val badCannon = TutorialMap.placeBuildingForced(level, BlockPos(wallX - 2, wallBaseY, wallZ), Buildings.CANNON, session.redTeam, Direction.EAST, 1)
            if (badCannon != null) {
                badCannon.actionAge = MatchRules.CANNON_INTERVAL - 10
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

        session.broadcastTitle(server, "敌方玩家来袭！", "通过传输装置购买「特斯拉塔」(24铜)反制", ChatFormatting.RED)
        session.broadcastMessage(server, "有一名敌方玩家正在强拆前线城墙！快右键旁边的【传输装置】→【打开商店】购买「特斯拉塔」(铜锭×24)，放到城墙后方绿色标记处！", ChatFormatting.WHITE)
        session.broadcastMessage(server, "特斯拉塔优先电击敌方玩家，造成闪电伤害并附带失明、缓慢、挖掘疲劳与虚弱！", ChatFormatting.GRAY)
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
        session.broadcastTitle(server, "电塔告急！", "用青金石在传输买「强化模块 2」装入电塔！", ChatFormatting.RED)
        session.broadcastMessage(server, "敌方玩家转头来拆电塔了！电塔基础只有 10 点生命，快去传输装置用 青金石×32 购买【强化模块 2】，右键电塔装入中间的【强化槽 II】！", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "给特斯拉塔装上「强化模块 2」可立刻让当前生命与生命上限各 +10！", ChatFormatting.AQUA)
    }

    private fun advanceToStep8C(server: MinecraftServer, session: TutorialSession) {
        session.step = TutorialStep.STEP_8C_UPGRADE_TESLA
        session.stepTicks = 0
        session.step8KillTimer = -1
        session.updateBossBar()
        ensureTeamResource(server, session, Items.COPPER_INGOT, 24)
        session.broadcastTitle(server, "升级抬血 · 火力反杀", "右键电塔点击「升级」(24铜)升至 2 级！", ChatFormatting.GOLD)
        session.broadcastMessage(server, "小技巧：除了基地以外，升级任何普通建筑都能立刻回复 50% 最大生命值！", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "现在右键电塔点击左上角经验瓶将其升至 2 级（铜锭×24），瞬间回满 20/20 血并将闪电伤害从 6 提到 10，直接反杀敌人！", ChatFormatting.WHITE)
    }

    private fun tickStep8Finale(server: MinecraftServer, level: ServerLevel, session: TutorialSession) {
        val tesla = session.playerTeslaPos?.let { SiteCores.find(level, it) } ?: return
        if (tesla.buildingLevel < 2) return
        val raider = session.raiderId?.let { level.getEntity(it) as? TutorialRaiderEntity }
        if (raider == null || !raider.isAlive) {
            session.raiderId = null
            session.broadcastMessage(server, "✔ 敌方玩家已被 2 级特斯拉塔闪电反杀！强化模块与升级回血都是关键保塔手段。", ChatFormatting.GREEN)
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

        session.broadcastTitle(server, "临时职业：破坏手", "前往东北光柱处，隐身拆掉敌方兵营！", ChatFormatting.LIGHT_PURPLE)
        session.broadcastMessage(server, "东北方刷出了敌方兵营、特斯拉塔与 2 只敌方矿工僵尸（见前方光柱）！你已切换为【破坏手】，并发放了铁镐与技能【娴熟技巧】(经验瓶)。", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "破坏手被动：拆毁敌方建筑返还 20% 造价！", ChatFormatting.WHITE)
        session.broadcastMessage(server, "主动「娴熟技巧」：立刻清除电塔施加的挖掘疲劳与蓄风；靠近敌方矿工僵尸（16 格内）还会触发 10 秒隐身——隐身期间避开电塔锁定，且用镐挖敌方建筑伤害翻倍（2 血/次）！", ChatFormatting.AQUA)
        session.broadcastMessage(server, "提示：请挖掘兵营墙体或核心，最底层的木板地基挖不动；就算不幸阵亡也不会重置兵营血量，放心冲！", ChatFormatting.GRAY)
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

        session.broadcastTitle(server, "引导完成 · 总攻时刻！", "红石爆仓啦！多建兵营爆兵，突破敌方防线！", ChatFormatting.RED)
        session.broadcastMessage(server, "主基地和矿物反应堆已经为你囤积了大量红石，东北方的敌方基地建有城墙与弩架防线，单座兵营根本打不穿！", ChatFormatting.YELLOW)
        session.broadcastMessage(server, "现在完全自由发挥：多买几座兵营同时出兵，或者升级兵营出苦力怕/僵尸战士，也可以亲自冲锋拆掉东北方的敌方基地核心获胜！", ChatFormatting.WHITE)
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
