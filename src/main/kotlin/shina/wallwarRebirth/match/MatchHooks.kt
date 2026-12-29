package shina.wallwarRebirth.match

import shina.wallwarRebirth.world.ArenaBridges
import shina.wallwarRebirth.world.ArenaRuntime
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.BridgeRepair
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.event.player.*
import net.fabricmc.fabric.api.loot.v3.LootTableEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.BlockTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.animal.Animal
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import shina.wallwarRebirth.item.ModItems
import shina.wallwarRebirth.profession.ProfessionEffects
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.LevelEvent
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.loot.parameters.LootContextParams
import shina.wallwarRebirth.building.*
import shina.wallwarRebirth.combat.FriendlyFire
import shina.wallwarRebirth.item.BuildingCoreItem
import shina.wallwarRebirth.item.ShopTnt
import shina.wallwarRebirth.item.SummonEggItem
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.monster.SummonedVex
import shina.wallwarRebirth.monster.SummonedZombie
import shina.wallwarRebirth.profession.EdgarZombies
import shina.wallwarRebirth.profession.SkillCooldownDisplay
import shina.wallwarRebirth.server.MiningLockAccess
import shina.wallwarRebirth.world.SurfaceOres

object MatchHooks {
    private val COOKED = mapOf(
        Items.BEEF to Items.COOKED_BEEF,
        Items.PORKCHOP to Items.COOKED_PORKCHOP,
        Items.MUTTON to Items.COOKED_MUTTON,
        Items.CHICKEN to Items.COOKED_CHICKEN,
        Items.RABBIT to Items.COOKED_RABBIT,
    )

    @JvmStatic
    fun blocksCraftingTable(level: Level, result: ItemStack): Boolean =
        result.`is`(Items.CRAFTING_TABLE) && Match.isFighting(level) && Match.isArena(level)

    fun init() {
        ServerTickEvents.END_SERVER_TICK.register { server ->
            Match.tick(server)
            shina.wallwarRebirth.tutorial.TutorialManager.tick(server)
            shina.wallwarRebirth.building.BuildingDeployment.tick(server)
        }
        ServerTickEvents.END_WORLD_TICK.register(ReinforcementLoad::tick)
        ServerTickEvents.END_WORLD_TICK.register(BuildingOwnershipParticles::tick)
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ -> Match.onJoin(handler.player) }
        ServerPlayConnectionEvents.DISCONNECT.register { handler, server ->
            shina.wallwarRebirth.building.BuildingDeployment.disconnect(handler.player)
            CannonCrew.disconnect(handler.player)
            SuperWeaponAim.disconnect(handler.player)
            SkillCooldownDisplay.disconnect(handler.player)
            shina.wallwarRebirth.tutorial.TutorialManager.onDisconnect(handler.player)
            Match.onLeave(server)
        }
        ServerPlayerEvents.AFTER_RESPAWN.register { _, newPlayer, _ -> Match.afterRespawn(newPlayer) }
        LootTableEvents.MODIFY_DROPS.register { _, context, drops ->
            if (context.getOptionalParameter(LootContextParams.THIS_ENTITY) !is Animal) return@register
            val list = drops as MutableList<ItemStack>
            for (index in list.indices) {
                val cooked = COOKED[list[index].item] ?: continue
                list[index] = ItemStack(cooked, list[index].count)
            }
        }
        ServerLivingEntityEvents.ALLOW_DEATH.register { entity, _, _ ->
            if (entity is ServerPlayer) {
                if (shina.wallwarRebirth.tutorial.TutorialManager.inTutorial(entity)) {
                    shina.wallwarRebirth.tutorial.TutorialManager.onBeforeDeath(entity)
                    return@register true
                }
                val member = Match.member(entity.uuid)
                if (member != null) {
                    member.championFastRespawn = ProfessionEffects.championArmed(entity)
                    ProfessionEffects.removeChampionHelmetOnDeath(entity)
                }
                BoundItems.stash(entity)
                MatchMenu.stripOnDeath(entity)
            }
            true
        }
        ServerLivingEntityEvents.AFTER_DEATH.register { entity, _ ->
            QuakeWeapon.clear(entity)
            if (entity is SummonedZombie) EdgarZombies.forget(entity)
        }
        ServerLivingEntityEvents.ALLOW_DAMAGE.register { entity, source, _ ->
            if (FriendlyFire.blocked(entity, source)) return@register false
            if (shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(entity.level())) {
                return@register shina.wallwarRebirth.tutorial.TutorialManager.isFighting(entity.level())
            }
            Match.phase != Match.Phase.SETTLE || !Match.isArena(entity.level())
        }
        ServerLivingEntityEvents.AFTER_DAMAGE.register { entity, _, _, damageTaken, _ ->
            if (entity is ServerPlayer && damageTaken > 0f) shina.wallwarRebirth.building.BuildingDeployment.hurt(entity)
        }
        PlayerBlockBreakEvents.AFTER.register { world, _, pos, _, _ ->
            ArenaRuntime.constructionTerrain(world)?.decorations?.forget(pos)
        }
        PlayerBlockBreakEvents.BEFORE.register { world, player, pos, state, _ ->
            if (BuildingMining.holds(world, pos, state)) return@register false
            if (player !is ServerPlayer) return@register true
            if (Match.restricted(player)) return@register false
            if (!SurfaceOres.harvest(world, player, pos, state)) return@register false
            if (Match.isArena(world) && !keepsDrop(state) && world is ServerLevel) {
                world.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, pos, Block.getId(state))
                world.playSound(null, pos, state.soundType.breakSound, SoundSource.BLOCKS, 1f, 1f)
                if (world.destroyBlock(pos, false, player)) ArenaRuntime.constructionTerrain(world)?.decorations?.forget(pos)
                return@register false
            }
            true
        }
        AttackEntityCallback.EVENT.register { player, _, _, _, _ ->
            if (player !is ServerPlayer) return@register InteractionResult.PASS
            val mining = (player.gameMode as? MiningLockAccess)?.miningLocked() == true
            if (mining || CannonCrew.busy(player) || SuperWeaponAim.busy(player)) InteractionResult.FAIL else InteractionResult.PASS
        }
        AttackBlockCallback.EVENT.register { player, _, _, _, _ ->
            if (player is ServerPlayer && (CannonCrew.busy(player) || SuperWeaponAim.busy(player))) InteractionResult.FAIL else InteractionResult.PASS
        }
        UseEntityCallback.EVENT.register { player, _, hand, target, hit ->
            if (player !is ServerPlayer) return@register InteractionResult.PASS
            if ((player.gameMode as? MiningLockAccess)?.miningLocked() == true) {
                BuildingMining.syncRejectedUse(player)
                return@register InteractionResult.FAIL
            }
            if (SuperWeaponAim.busy(player)) return@register InteractionResult.FAIL
            // The client may send INTERACT_AT followed by INTERACT for the same click.
            if (hit == null && !CannonCrew.busy(player) && GranaryWork.feed(player, hand, target)) {
                return@register InteractionResult.SUCCESS_SERVER
            }
            InteractionResult.PASS
        }
        UseItemCallback.EVENT.register { player, _, hand ->
            if (player is ServerPlayer && SuperWeaponAim.busy(player)) {
                return@register InteractionResult.FAIL
            }
            if (player is ServerPlayer && CannonCrew.busy(player)) return@register InteractionResult.FAIL
            if (player is ServerPlayer) {
                val result = ShopTnt.use(player, hand)
                if (result != InteractionResult.PASS) return@register result
            }
            InteractionResult.PASS
        }
        UseBlockCallback.EVENT.register { player, world, hand, hit ->
            if (player !is ServerPlayer) return@register InteractionResult.PASS
            if (SuperWeaponAim.busy(player)) {
                return@register InteractionResult.FAIL
            }
            if (CannonCrew.busy(player)) return@register InteractionResult.FAIL
            val held = player.getItemInHand(hand)
            val bridge = ArenaBridges.head(world, hit.blockPos)
            if (bridge != null && held.item !is BuildingCoreItem && hand == InteractionHand.MAIN_HAND && !player.isShiftKeyDown) {
                val result = BridgeRepair.tryAssign(bridge, player, null, hit.blockPos)
                player.sendSystemMessage(Component.literal(result.second))
                return@register InteractionResult.SUCCESS
            }
            if (world.getBlockEntity(hit.blockPos) is SiteCoreBlockEntity &&
                (held.`is`(ModItems.SKILL_CONQUEROR) || held.`is`(ModItems.SKILL_BASTION) ||
                    held.`is`(ModItems.SKILL_FARMER) || held.`is`(ModItems.SKILL_CARPENTER) ||
                    held.`is`(ModItems.SKILL_TREASURE) || held.`is`(ModItems.SKILL_LORD) || held.`is`(ModItems.SKILL_WORMHOLE) ||
                    held.`is`(ModItems.SKILL_MECHANIC))
            ) {
                val result = Match.useSkill(player, held, UseOnContext(player, hand, hit))
                if (result != InteractionResult.PASS) return@register result
            }
            val thrown = ShopTnt.use(player, hand)
            if (thrown != InteractionResult.PASS) return@register thrown
            if (world is ServerLevel && FarmlandWork.isProtected(world, hit.blockPos)) {
                return@register InteractionResult.FAIL
            }
            val stack = player.getItemInHand(hand)
            val placeAt = placementPos(player, hand, stack, hit)
            if (placeAt != null && world is ServerLevel && SiteCores.insideBuilding(world, placeAt)) {
                player.sendSystemMessage(Component.literal("这个位置不能放置"))
                return@register InteractionResult.FAIL
            }
            if (Match.restricted(player)) {
                if (places(stack)) {
                    player.sendSystemMessage(Component.literal("现在不能放置"))
                    return@register InteractionResult.FAIL
                }
            }
            InteractionResult.PASS
        }
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register { entity, world ->
            if (world.dimension() == MatchRules.DIMENSION && "wallwar_barrier_label" in entity.tags &&
                !shina.wallwarRebirth.world.ArenaBarriers.ownsLabel(entity)) entity.discard()
            if (world.dimension() == MatchRules.DIMENSION && "wallwar_bridge_label" in entity.tags &&
                !ArenaBridges.ownsLabel(entity)) entity.discard()
            if (entity is SummonedVex) SummonedUnits.registerVex(entity)
            else if (entity is SummonedUnit) SummonedUnits.add(entity)
            if (entity is SummonedUnit) shina.wallwarRebirth.profession.Observer.onLoad(entity)
            if (!Match.isArena(world)) return@register
            if (entity is shina.wallwarRebirth.tutorial.TutorialRaiderEntity) return@register
            if (entity is Monster && entity !is SummonedUnit) entity.discard()
            if (entity is Mob && entity !is SummonedUnit && entity.type.category == net.minecraft.world.entity.MobCategory.MONSTER) {
                entity.discard()
            }
        }
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_UNLOAD.register { entity, _ ->
            if (entity is SummonedUnit) {
                SummonedUnits.remove(entity)
                shina.wallwarRebirth.profession.Observer.onUnload(entity)
            }
        }
    }

    private fun keepsDrop(state: BlockState): Boolean {
        val block = state.block
        if (block is SiteCoreBlock || block is SiteStructureBlock) return true
        if (state.`is`(BlockTags.LOGS) || state.`is`(BlockTags.PLANKS)) return true
        return state.`is`(BlockTags.COAL_ORES) ||
            state.`is`(BlockTags.IRON_ORES) ||
            state.`is`(BlockTags.COPPER_ORES) ||
            state.`is`(BlockTags.GOLD_ORES) ||
            state.`is`(BlockTags.REDSTONE_ORES) ||
            state.`is`(BlockTags.LAPIS_ORES) ||
            state.`is`(BlockTags.DIAMOND_ORES) ||
            state.`is`(BlockTags.EMERALD_ORES)
    }

    private fun places(stack: ItemStack): Boolean =
        stack.item is BlockItem || stack.item is BuildingCoreItem || stack.item is SummonEggItem

    private fun placementPos(player: ServerPlayer, hand: InteractionHand, stack: ItemStack, hit: net.minecraft.world.phys.BlockHitResult): BlockPos? {
        val item = stack.item
        if (item is BuildingCoreItem) return hit.blockPos.relative(hit.direction)
        if (item is BlockItem) return BlockPlaceContext(player, hand, stack, hit).clickedPos
        return null
    }
}
