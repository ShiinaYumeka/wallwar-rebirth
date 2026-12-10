package shina.wallwarRebirth.building

import com.mojang.serialization.MapCodec
import eu.pb4.polymer.core.api.block.PolymerBlock
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.IronBarsBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.WallBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape
import xyz.nucleoid.packettweaker.PacketContext

class SiteStructureBlock(properties: Properties) : BaseEntityBlock(properties), PolymerBlock {
    override fun codec(): MapCodec<out SiteStructureBlock> = simpleCodec(::SiteStructureBlock)

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = SiteStructureBlockEntity(pos, state)

    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.MODEL

    override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        teslaCollisionAppearance(level, pos)?.let { return it.getCollisionShape(level, pos, context) }
        return super.getCollisionShape(state, level, pos, context)
    }

    override fun overridePlayerCollisionsWithPolymer(level: BlockGetter, pos: BlockPos, state: BlockState, player: ServerPlayer): Boolean =
        teslaCollisionAppearance(level, pos) == null

    private fun teslaCollisionAppearance(level: BlockGetter, pos: BlockPos): BlockState? {
        val part = level.getBlockEntity(pos) as? SiteStructureBlockEntity ?: return null
        val appearance = part.appearance
        val block = appearance.block
        if (block !is WallBlock && block !is IronBarsBlock && block !is StairBlock) return null
        val core = level.getBlockEntity(part.corePos) as? SiteCoreBlockEntity ?: return null
        return appearance.takeIf { core.buildingId == Buildings.TESLA.id }
    }

    override fun getPolymerBlockState(state: BlockState, context: PacketContext): BlockState =
        Blocks.STONE.defaultBlockState()

    override fun onPolymerBlockSend(
        state: BlockState,
        pos: BlockPos.MutableBlockPos,
        context: PacketContext.NotNullWithPlayer,
    ) {
        val player = context.player ?: return
        val immutable = pos.immutable()
        val level = player.level()
        val part = level.getBlockEntity(immutable) as? SiteStructureBlockEntity ?: return
        val owner = SiteCores.find(level, part.corePos)
        val appearance = if (owner != null && BuildingStyles.usesFullBlockAppearances(owner.buildingId)) {
            BuildingStyles.fullBlockAppearance(level, immutable, part.appearance)
        } else {
            part.appearance
        }
        player.connection.send(ClientboundBlockUpdatePacket(immutable, appearance))
    }

    override fun getDestroyProgress(
        state: BlockState,
        player: Player,
        level: BlockGetter,
        pos: BlockPos,
    ): Float = BuildingMining.progress(state, player, level, pos) { super.getDestroyProgress(state, player, level, pos) }

    override fun useWithoutItem(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hit: BlockHitResult,
    ): InteractionResult = SiteCoreBlock.openAt(level, pos, player)

    override fun useItemOn(
        stack: ItemStack,
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hit: BlockHitResult,
    ): InteractionResult {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS
        return SiteCoreBlock.openAt(level, pos, player)
    }
}

class SiteStructureBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(ModSites.STRUCTURE_TYPE, pos, state) {
    var appearance: BlockState = Blocks.STONE.defaultBlockState()
    var corePos: BlockPos = BlockPos.ZERO

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.store("Appearance", BlockState.CODEC, appearance)
        output.putInt("CoreX", corePos.x)
        output.putInt("CoreY", corePos.y)
        output.putInt("CoreZ", corePos.z)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        input.read("Appearance", BlockState.CODEC).orElse(Blocks.STONE.defaultBlockState()).also { state ->
            if (state != null) appearance = state
        }
        corePos = BlockPos(input.getIntOr("CoreX", 0), input.getIntOr("CoreY", 0), input.getIntOr("CoreZ", 0))
    }
}
