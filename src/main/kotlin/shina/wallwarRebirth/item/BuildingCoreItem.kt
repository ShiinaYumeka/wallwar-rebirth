package shina.wallwarRebirth.item

import eu.pb4.polymer.core.api.item.SimplePolymerItem
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import shina.wallwarRebirth.building.BuildingPlacement
import shina.wallwarRebirth.building.BuildingDeployment
import shina.wallwarRebirth.building.BuildingStyles
import shina.wallwarRebirth.building.CoreReservations
import shina.wallwarRebirth.building.SuperWeapons
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.OminousBanners
import shina.wallwarRebirth.building.ModSites
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.building.reportBuilding
import shina.wallwarRebirth.contract.Ports
import shina.wallwarRebirth.item.core.PolymerInteractionType
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchPersistence
import shina.wallwarRebirth.match.MatchPlacement
import shina.wallwarRebirth.world.ArenaRuntime
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.profession.CarpenterTowers
import shina.wallwarRebirth.profession.CommandPosts
import shina.wallwarRebirth.rules.MatchRules
import xyz.nucleoid.packettweaker.PacketContext

class BuildingCoreItem(
    properties: Properties,
    polymerItem: Item,
    private val buildingId: String,
) : SimplePolymerItem(properties, polymerItem, false) {
    private val interactionType = PolymerInteractionType.SERVER

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level
        if (level.isClientSide) return InteractionResult.SUCCESS
        val player = context.player as? ServerPlayer ?: return InteractionResult.PASS
        val world = level as? ServerLevel ?: return InteractionResult.PASS
        if (BuildingDeployment.pending(player)) return InteractionResult.SUCCESS
        return place(context, player, world, player.direction, allowDeployment = true)
    }

    private fun place(
        context: UseOnContext,
        player: ServerPlayer,
        world: ServerLevel,
        facing: Direction,
        allowDeployment: Boolean,
    ): InteractionResult {
        if (!Match.isArena(world)) {
            player.sendSystemMessage(Component.literal("只能放在对局地图里"))
            return InteractionResult.FAIL
        }
        if (!shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(world) &&
            Match.phase != Match.Phase.LOBBY && !Match.isFight()
        ) {
            player.reportBuilding("现在不能放置")
            return InteractionResult.FAIL
        }
        val definition = Buildings.byId(buildingId) ?: return InteractionResult.FAIL
        val teamName = player.team?.name ?: ""
        if (definition.teamUnique && !CoreReservations.valid(teamName, definition.id, context.itemInHand)) {
            player.reportBuilding("这个核心已失效或不属于本队")
            return InteractionResult.FAIL
        }
        if (definition.teamUnique && SuperWeapons.placed(world, teamName, definition.id)) {
            player.reportBuilding("本队已有一座${definition.displayName}")
            return InteractionResult.FAIL
        }
        val commandPost = buildingId == Buildings.BARRACKS.id && CommandPosts.isTagged(context.itemInHand)
        if (buildingId == Buildings.BARRACKS.id) {
            val member = Match.member(player.uuid)
            val commander = member != null && Classes.isCommander(member.classLocked, member.classId)
            if (commander && !commandPost) {
                player.reportBuilding("不能再放置兵营")
                return InteractionResult.FAIL
            }
            if (!commander && commandPost) {
                player.reportBuilding("只有指挥官可以放置这座兵营")
                return InteractionResult.FAIL
            }
            if (commandPost && !Match.isFight()) {
                player.reportBuilding("对局开始后才能放置这座兵营")
                return InteractionResult.FAIL
            }
            if (commandPost && CommandPosts.placed(world, player.uuid) != null) {
                player.reportBuilding("这座兵营已经放下")
                return InteractionResult.FAIL
            }
        }
        val feet = context.clickedPos.relative(context.clickedFace)
        if (world.isOutsideBuildHeight(feet) || SiteCores.ownsBlock(world, feet)) {
            player.reportBuilding("这个位置不能放置")
            return InteractionResult.FAIL
        }
        val hit = BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(feet), context.clickedFace, feet, false)
        val place = BlockPlaceContext(player, context.hand, ItemStack.EMPTY, hit)
        if (!world.getBlockState(feet).canBeReplaced(place) && !ArenaRuntime.replaceableDecoration(world, feet)) {
            player.reportBuilding("这个位置不能放置")
            return InteractionResult.FAIL
        }
        val replaced = world.getBlockState(feet)
        val towerState = if (buildingId == Buildings.TOWER.id) CarpenterTowers.read(context.itemInHand) else null
        val member = Match.member(player.uuid)
        val now = world.server.overworld().gameTime
        val carpenterUpgrade = buildingId == Buildings.TOWER.id && (towerState?.level ?: 1) == 1 &&
            member != null && Classes.isClass(member.classLocked, member.classId, Classes.CARPENTER) &&
            member.carpenterPassiveReadyAt <= now
        val initialLevel = when {
            commandPost -> definition.maxLevel
            carpenterUpgrade -> MatchRules.CARPENTER_TOWER_LEVEL
            else -> towerState?.level ?: 1
        }
        val farmSpacing = if (buildingId == Buildings.FARMLAND.id && Classes.hasProfession(player, Classes.FARMER)) {
            MatchRules.FARMER_FARMLAND_PLACEMENT_SPACING
        } else MatchRules.FARMLAND_PLACEMENT_SPACING
        val lift = BuildingStyles.coreLift(world, definition, initialLevel, facing)
        val origin = feet.above(lift)
        val deployTicks = if (allowDeployment && Match.isFighting(player)) {
            MatchPlacement.deploymentTicks(world, origin, teamName)
        } else 0
        if (deployTicks > 0) {
            val refusal = BuildingPlacement.rejection(
                world, origin, definition, initialLevel, facing, teamName, commandPost, except = feet.takeIf { lift > 0 },
                farmSpacing = farmSpacing,
            )
            if (refusal != null) {
                player.reportBuilding(refusal)
                return InteractionResult.FAIL
            }
            BuildingDeployment.start(
                player, context.clickedPos, context.hand, context.itemInHand, definition.displayName, deployTicks,
            ) {
                place(context, player, world, facing, allowDeployment = false) == InteractionResult.SUCCESS
            }
            return InteractionResult.SUCCESS
        }
        if (!world.setBlock(feet, ModSites.CORE.defaultBlockState(), Block.UPDATE_ALL)) {
            player.reportBuilding("这个位置不能放置")
            return InteractionResult.FAIL
        }
        val site = world.getBlockEntity(feet) as? SiteCoreBlockEntity
        val error = site?.assign(
            definition, false, teamName, facing, initialLevel = initialLevel,
            independent = commandPost, farmSpacing = farmSpacing,
        )
        val placed = placedSite(world, feet, definition.id)
        if (site == null || error != null || placed == null) {
            world.setBlock(feet, replaced, Block.UPDATE_CLIENTS or Block.UPDATE_SUPPRESS_DROPS)
            player.reportBuilding(error ?: "这个位置不能放置")
            return InteractionResult.FAIL
        }
        if (!BuildingPlacement.spawnAfterPlace(world, placed)) {
            placed.destroy()
            world.setBlock(feet, replaced, Block.UPDATE_CLIENTS or Block.UPDATE_SUPPRESS_DROPS)
            player.reportBuilding("附近没有可供工人落脚的位置，请换个地点")
            return InteractionResult.FAIL
        }
        if (commandPost) CommandPosts.install(placed, player)
        if (Classes.hasProfession(player, Classes.LORD)) placed.applyLordFortification()
        if (towerState != null) CarpenterTowers.restore(placed, towerState)
        if (carpenterUpgrade) {
            member.carpenterPassiveReadyAt = now + MatchRules.CARPENTER_PASSIVE_COOLDOWN_TICKS
        }
        if (buildingId == Buildings.BARRACKS.id && Classes.hasProfession(player, Classes.EDGAR)) {
            placed.edgarBarracks = true
            placed.setChanged()
        }
        if (definition.teamUnique) CoreReservations.placed(teamName, definition.id)
        context.itemInHand.shrink(1)
        if (carpenterUpgrade || (definition.teamUnique && world.dimension() == MatchRules.DIMENSION)) MatchPersistence.save(world.server)
        Ports.gameplayEvents.onBuildingPlaced(player, placed)
        player.sendSystemMessage(Component.literal("已放置${definition.displayName}"))
        return InteractionResult.SUCCESS
    }

    override fun isPolymerBlockInteraction(
        state: BlockState?,
        player: ServerPlayer?,
        hand: InteractionHand?,
        stack: ItemStack?,
        world: ServerLevel?,
        blockHitResult: BlockHitResult?,
        actionResult: InteractionResult?,
    ): Boolean = interactionType.blockInteraction

    override fun isPolymerEntityInteraction(
        player: ServerPlayer?,
        hand: InteractionHand?,
        stack: ItemStack?,
        world: ServerLevel?,
        entity: Entity?,
        actionResult: InteractionResult?,
    ): Boolean = interactionType.entityInteraction

    override fun isPolymerItemInteraction(
        player: ServerPlayer?,
        hand: InteractionHand?,
        stack: ItemStack?,
        world: ServerLevel?,
        actionResult: InteractionResult?,
    ): Boolean = interactionType.itemInteraction

    override fun isIgnoringBlockInteractionPlaySoundExceptedEntity(
        state: BlockState?,
        player: ServerPlayer?,
        hand: InteractionHand?,
        stack: ItemStack?,
        world: ServerLevel?,
        blockHitResult: BlockHitResult?,
    ): Boolean = interactionType.blockInteractionPlaySound

    override fun modifyBasePolymerItemStack(out: ItemStack, stack: ItemStack, context: PacketContext) {
        super.modifyBasePolymerItemStack(out, stack, context)
        if (buildingId != Buildings.PILLAGER.id) return
        val lookup = context.registryWrapperLookup ?: return
        OminousBanners.apply(out, lookup)
    }

    fun coreBuildingId(): String = buildingId

    private fun placedSite(world: ServerLevel, feet: net.minecraft.core.BlockPos, id: String): SiteCoreBlockEntity? {
        val here = world.getBlockEntity(feet) as? SiteCoreBlockEntity
        if (here != null && !here.isRemoved && here.buildingId == id) return here
        var pos = feet.above()
        repeat(64) {
            val found = world.getBlockEntity(pos) as? SiteCoreBlockEntity
            if (found != null && !found.isRemoved && found.buildingId == id) return found
            pos = pos.above()
        }
        return null
    }

    override fun isIgnoringItemInteractionPlaySoundExceptedEntity(
        player: ServerPlayer?,
        hand: InteractionHand?,
        stack: ItemStack?,
        world: ServerLevel?,
    ): Boolean = interactionType.itemInteractionPlaySound
}
