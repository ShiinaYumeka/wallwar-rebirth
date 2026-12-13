package shina.wallwarRebirth.profession

import net.minecraft.ChatFormatting
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.UseOnContext
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.DefenseFormation
import shina.wallwarRebirth.building.FarmlandWork
import shina.wallwarRebirth.building.ModuleSlot
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.item.ModItems
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.match.PortableShop
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.util.showActionBar
import kotlin.math.min

object Classes {
    const val MINER = "miner"
    const val WRECKER = "wrecker"
    const val BASTION = "bastion"
    const val SWORDSMAN = "swordsman"
    const val CONQUEROR = "conqueror"
    const val CHAMPION = "champion"
    const val COMMANDER = "commander"
    const val EDGAR = "edgar"
    const val FARMER = "farmer"
    const val CARPENTER = "carpenter"
    const val TREASURE = "treasure"
    const val LORD = "lord"
    const val WORMHOLE = "wormhole"
    const val MECHANIC = "workshop_mechanic"

    data class Spec(
        val id: String,
        val displayName: String,
        val item: () -> Item,
        val icon: Item,
        val passive: String,
        val active: String,
    )

    val specs = listOf(
        Spec(
            MINER,
            "矿工",
            { ModItems.SKILL_MINER },
            Items.CLOCK,
            "挖矿时必定额外掉落 1 次",
            "黄金时刻：获得急迫 II，持续 30 秒\n冷却 60 秒",
        ),
        Spec(
            WRECKER,
            "破坏手",
            { ModItems.SKILL_WRECKER },
            Items.EXPERIENCE_BOTTLE,
            "拆毁敌方建筑时返还 25% 建筑花费，向上取整",
            "娴熟技巧：清除挖掘疲劳与蓄风\n8 格内有敌方唤灵时，隐身 10 秒\n隐身期间挖掘敌方建筑伤害翻倍，冷却 90 秒",
        ),
        Spec(
            BASTION,
            "堡垒",
            { ModItems.SKILL_BASTION },
            Items.SLIME_BALL,
            "购买或升级城墙返还 25%，向上取整",
            "强力粘合剂：右键我方城墙核心\n回复相当于最大生命值 50% 的血量\n冷却 60 秒",
        ),
        Spec(
            SWORDSMAN,
            "驱魔人",
            { ModItems.SKILL_SWORDSMAN },
            Items.FEATHER,
            "商店购剑或矛附带亡灵杀手 III、节肢杀手 III\n被动冷却 180 秒",
            "急速冲刺：获得速度 II，持续 5 秒\n冷却 30 秒",
        ),
        Spec(
            CONQUEROR,
            "征服者",
            { ModItems.SKILL_CONQUEROR },
            Items.IRON_AXE,
            "装有任一模块的建筑会显示金色粒子\n摧毁敌方建筑时返还全部模块青金石费用",
            "镇压：瞄准 4 格内的敌方防御建筑核心\n基础伤害 8，目标每装 1 个模块再加 4 点\n扩散模块也计入，冷却 60 秒",
        ),
        Spec(
            CHAMPION,
            "冠军",
            { ModItems.SKILL_CHAMPION },
            Items.GOLDEN_APPLE,
            "穿齐钻石护甲时，生命上限为 40\n复活时间减半，免疫击退\n受到的非玩家伤害降低 50%\n对非玩家生物增伤 50%，挖建筑伤害翻倍\n触发后头盔获得绑定诅咒，死亡时消失",
            "加冕：回满饱食度\n穿齐钻石护甲时，额外回满饱和度\n清除状态效果并回复 20 点生命\n冷却 90 秒",
        ),
        Spec(
            COMMANDER,
            "指挥官",
            { ModItems.SKILL_COMMANDER },
            Items.GOAT_HORN,
            "开局获得 3 级兵营，无法另购或另建\n可远离己方建筑放置，不能延伸建造范围\n兵营免伤，所受伤害双倍转给我方基地",
            "调度：回收满血的专属兵营，可重新放置\n冷却 60 秒",
        ),
        Spec(
            EDGAR,
            "埃德加博士",
            { ModItems.SKILL_EDGAR },
            Items.ROTTEN_FLESH,
            "你放置的兵营生产普通僵尸的基础间隔为 12 秒\n特殊僵尸攻击力和建筑伤害各 +1\n生命上限 ${MatchRules.EDGAR_ZOMBIE_HEALTH.toInt()}\n外观为僵尸村民，名称仍为唤灵·僵尸",
            "僵尸援军：召唤 1 只随行的特殊僵尸\n最多同时存活 3 只，冷却 60 秒",
        ),
        Spec(
            FARMER,
            "农户",
            { ModItems.SKILL_FARMER },
            Items.WHEAT,
            "你放置农田时，最小间距由 30 格降至 20 格",
            "催熟：右键农田核心，推进 ${MatchRules.FARMER_GROWTH_STAGES} 个生长阶段\n冷却 60 秒",
        ),
        Spec(
            CARPENTER,
            "木匠",
            { ModItems.SKILL_CARPENTER },
            Items.WOODEN_AXE,
            "放置 1 级弩架时直接升至 2 级\n回收后重放的 1 级弩架也可触发\n被动冷却 30 秒",
            "拆装：右键我方弩架核心，回收成物品\n冷却 30 秒",
        ),
        Spec(
            TREASURE,
            "宝藏先生",
            { ModItems.SKILL_TREASURE },
            Items.DIAMOND,
            "你占领的反应堆基础生产间隔为 ${MatchRules.secondsText(MatchRules.TREASURE_REACTOR_PRODUCTION_TICKS)} 秒",
            "钻石馈赠：获得 1 颗钻石\n冷却 300 秒",
        ),
        Spec(
            LORD,
            "城主",
            { ModItems.SKILL_LORD },
            Items.SHIELD,
            "你放置的弩架和特斯拉电塔生命上限 +5",
            "防御阵型：使 16 格内我方弩架和电塔\n25 秒内免受唤灵攻击，冷却 120 秒",
        ),
        Spec(
            WORMHOLE,
            "虫洞管理员",
            { ModItems.SKILL_WORMHOLE },
            Items.ENDER_CHEST,
            "为我方基地装上扩散模块时，返还全部青金石费用",
            "便携商店：远程打开本队商店\n冷却 1 秒",
        ),
        Spec(
            MECHANIC,
            "观察者",
            { ModItems.SKILL_MECHANIC },
            Items.SPYGLASS,
            "手持技能物品时显示全图双方存活唤灵数量",
            "战术标记：俯瞰 ${MatchRules.MECHANIC_AIM_SECONDS} 秒，左键标记\n可标记对局地图内任意地表点\n使 ${MatchRules.MECHANIC_MARK_RADIUS.toInt()} 格内敌人发光 ${MatchRules.MECHANIC_GLOW_SECONDS} 秒，并在左侧聊天栏记录分类数量\n传送尖塔与晶核制导炮可联动\n标记、超时或按 Shift 结束后冷却 ${MatchRules.MECHANIC_SKILL_COOLDOWN_SECONDS} 秒",
        ),
    )

    val selectable = specs.map { it.id }

    private val byId = specs.associateBy { it.id }

    fun normalize(id: String): String = if (id in byId) id else MINER

    fun name(id: String): String = byId[normalize(id)]?.displayName ?: "矿工"

    fun spec(id: String): Spec = byId[normalize(id)]!!

    fun isClass(classLocked: Boolean, classId: String, expected: String): Boolean =
        classLocked && classId == expected

    fun isMiner(classLocked: Boolean, classId: String): Boolean = isClass(classLocked, classId, MINER)

    fun isWrecker(classLocked: Boolean, classId: String): Boolean = isClass(classLocked, classId, WRECKER)

    fun isBastion(classLocked: Boolean, classId: String): Boolean = isClass(classLocked, classId, BASTION)

    fun isSwordsman(classLocked: Boolean, classId: String): Boolean = isClass(classLocked, classId, SWORDSMAN)

    fun isConqueror(classLocked: Boolean, classId: String): Boolean = isClass(classLocked, classId, CONQUEROR)

    fun isChampion(classLocked: Boolean, classId: String): Boolean = isClass(classLocked, classId, CHAMPION)

    fun isCommander(classLocked: Boolean, classId: String): Boolean = isClass(classLocked, classId, COMMANDER)

    fun hasProfession(player: ServerPlayer, id: String): Boolean {
        val member = Match.member(player.uuid) ?: return false
        return isClass(member.classLocked, member.classId, id)
    }

    class Cast(val message: String?, val readyAt: Long?, val cooldownSeconds: Long = 0)

    fun useSkill(
        classLocked: Boolean,
        classId: String,
        readyAt: Long,
        fighting: Boolean,
        now: Long,
        player: ServerPlayer,
        stack: ItemStack,
        context: UseOnContext?,
    ): Cast? {
        if (!classLocked) return null
        val spec = byId[classId] ?: return null
        if (!stack.`is`(spec.item())) return null
        if (!fighting) return Cast("现在不能释放", null)
        if (readyAt > now) {
            return Cast(null, null, SkillCooldownDisplay.secondsLeft(readyAt, now))
        }
        return when (classId) {
            MINER -> Cast(null, now + MatchRules.MINER_SKILL_COOLDOWN_TICKS)
            WRECKER -> Cast(null, now + MatchRules.WRECKER_SKILL_COOLDOWN_TICKS)
            SWORDSMAN -> Cast(null, now + MatchRules.SWORDSMAN_SKILL_COOLDOWN_TICKS)
            BASTION -> repair(now, context)
            CONQUEROR -> suppress(now, player, context)
            CHAMPION -> crown(now, player)
            COMMANDER -> CommandPosts.reclaim(player, now)
            EDGAR -> EdgarZombies.summon(player, now)
            FARMER -> cultivate(now, player, context)
            CARPENTER -> CarpenterTowers.reclaim(player, context, now)
            TREASURE -> {
                ProfessionEffects.grantResource(player, ItemStack(Items.DIAMOND))
                Cast(null, now + MatchRules.TREASURE_SKILL_COOLDOWN_TICKS)
            }
            LORD -> {
                val count = DefenseFormation.activate(player)
                if (count == 0) Cast("16格内没有友方弩架或特斯拉电塔", null)
                else Cast(null, now + MatchRules.LORD_SKILL_COOLDOWN_TICKS)
            }
            WORMHOLE -> if (PortableShop.openForProfession(player)) {
                Cast(null, now + MatchRules.WORMHOLE_SKILL_COOLDOWN_TICKS)
            } else {
                Cast("己方基地不在", null)
            }
            MECHANIC -> if (shina.wallwarRebirth.building.SuperWeaponAim.tryStartRecon(player)) {
                Cast(null, null)
            } else {
                Cast("现在不能进入战术标记视角", null)
            }
            else -> null
        }
    }

    private fun repair(now: Long, context: UseOnContext?): Cast? {
        val player = context?.player as? ServerPlayer ?: return null
        val level = context.level as? ServerLevel ?: return null
        val site = level.getBlockEntity(context.clickedPos) as? SiteCoreBlockEntity ?: return null
        if (site.buildingId != Buildings.WALL.id) return null
        if (site.team.isNotEmpty() && !site.isAlly(player)) return Cast(null, null)
        val max = Buildings.WALL.maxHealth(site.buildingLevel)
        if (max <= 0) return Cast(null, null)
        if (site.health >= max) return Cast("这座城墙已满血", null)
        val heal = max / 2
        site.health = min(max, site.health + heal)
        site.setChanged()
        return Cast(null, now + MatchRules.BASTION_SKILL_COOLDOWN_TICKS)
    }

    private fun suppress(now: Long, player: ServerPlayer, context: UseOnContext?): Cast {
        val site = ProfessionEffects.facingDefense(player, context)
            ?: return Cast("没有面向敌方防御建筑的核心", null)
        val modules = ModuleSlot.entries.count { !site.moduleStack(it).isEmpty }
        val damage = MatchRules.CONQUEROR_DAMAGE + modules * MatchRules.CONQUEROR_DAMAGE_PER_MODULE
        site.damage(damage, site.blockPos, player.scoreboardName, player)
        return Cast(null, now + MatchRules.CONQUEROR_SKILL_COOLDOWN_TICKS)
    }

    private fun crown(now: Long, player: ServerPlayer): Cast {
        val armed = ProfessionEffects.championArmed(player)
        val food = player.foodData
        food.foodLevel = 20
        if (armed) {
            ProfessionEffects.syncChampion(player)
            food.setSaturation(20f)
            player.removeAllEffects()
            player.heal(MatchRules.CHAMPION_CROWN_HEAL)
        }
        return Cast(null, now + MatchRules.CHAMPION_SKILL_COOLDOWN_TICKS)
    }

    private fun cultivate(now: Long, player: ServerPlayer, context: UseOnContext?): Cast {
        val site = ProfessionEffects.targetCore(player, context, Buildings.FARMLAND)
            ?: return Cast("请右键农田核心", null)
        if (!FarmlandWork.grow(site, player.level(), MatchRules.FARMER_GROWTH_STAGES)) {
            return Cast("这座农田没有可催熟的小麦", null)
        }
        return Cast(null, now + MatchRules.FARMER_SKILL_COOLDOWN_TICKS)
    }

    fun applyEffect(player: ServerPlayer, classId: String) {
        when (classId) {
            MINER -> player.addEffect(
                MobEffectInstance(MobEffects.HASTE, MatchRules.MINER_ACTIVE_TICKS, 1, false, true),
            )
            SWORDSMAN -> player.addEffect(
                MobEffectInstance(MobEffects.SPEED, MatchRules.SWORDSMAN_ACTIVE_TICKS, 1, false, true),
            )
            WRECKER -> {
                player.removeEffect(MobEffects.MINING_FATIGUE)
                player.removeEffect(MobEffects.WIND_CHARGED)
                val member = Match.member(player.uuid)
                if (wreckerCanHide(player)) {
                    player.addEffect(
                        MobEffectInstance(
                            MobEffects.INVISIBILITY,
                            MatchRules.WRECKER_INVISIBILITY_TICKS,
                            0,
                            false,
                            true,
                        ),
                    )
                    val now = player.level().server.overworld().gameTime
                    if (member != null) member.wreckerStealthUntil = now + MatchRules.WRECKER_INVISIBILITY_TICKS
                    val seconds = MatchRules.WRECKER_INVISIBILITY_TICKS / MatchRules.TICKS_PER_SECOND
                    player.sendSystemMessage(
                        Component.literal("已触发隐身（$seconds 秒），期间挖掘敌方建筑伤害翻倍").withStyle(ChatFormatting.AQUA),
                    )
                    player.showActionBar(
                        Component.literal("隐身已触发（$seconds 秒）· 挖掘建筑伤害翻倍").withStyle(ChatFormatting.AQUA),
                    )
                    player.playNotifySound(SoundEvents.ILLUSIONER_MIRROR_MOVE, SoundSource.PLAYERS, 0.9f, 1.2f)
                } else {
                    if (member != null) member.wreckerStealthUntil = 0L
                }
            }
        }
    }

    fun isWreckerStealthActive(player: ServerPlayer): Boolean {
        val member = Match.member(player.uuid) ?: return false
        if (!isWrecker(member.classLocked, member.classId)) return false
        if (!player.hasEffect(MobEffects.INVISIBILITY)) return false
        val now = player.level().server.overworld().gameTime
        return now < member.wreckerStealthUntil
    }

    internal fun wreckerCanHide(player: ServerPlayer): Boolean =
        SummonedUnits.hasNearbyHostile(player, MatchRules.WRECKER_INVISIBILITY_RANGE)

    fun applySwordEnchants(player: ServerPlayer, stack: ItemStack) {
        enchant(player, stack, MatchRules.SMITE_PATH, MatchRules.SMITE_LEVEL)
        enchant(player, stack, MatchRules.BANE_OF_ARTHROPODS_PATH, MatchRules.BANE_OF_ARTHROPODS_LEVEL)
    }

    private fun enchant(player: ServerPlayer, stack: ItemStack, path: String, level: Int) {
        val registry = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
        val key = ResourceKey.create(
            Registries.ENCHANTMENT,
            Identifier.fromNamespaceAndPath("minecraft", path),
        )
        val holder = registry.get(key).orElse(null) ?: return
        stack.enchant(holder, level)
    }
}
