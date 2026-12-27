package shina.wallwarRebirth.building

import eu.pb4.polymer.core.api.entity.PolymerEntity
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.BlockTags
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.arrow.Arrow
import net.minecraft.world.level.Level
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import shina.wallwarRebirth.monster.HiveBee
import shina.wallwarRebirth.monster.SummonedUnit
import shina.wallwarRebirth.targeting.Targeting
import xyz.nucleoid.packettweaker.PacketContext

class TowerArrow(type: EntityType<out TowerArrow>, level: Level) : Arrow(type, level), PolymerEntity {
    var towerTeam: String = ""
    internal var sourceCore: BlockPos? = null

    fun ignoresOriginBlock(level: BlockGetter, pos: BlockPos): Boolean {
        val origin = sourceCore ?: return false
        if (pos.x != origin.x || pos.z != origin.z) return false
        val core = (level.getBlockEntity(origin) as? SiteCoreBlockEntity)?.takeUnless { it.isRemoved } ?: return false
        return core.buildingId == Buildings.TOWER.id && core.team == towerTeam &&
            (pos == origin || pos in core.partPositions)
    }

    fun flightClip(context: ClipContext): ClipContext = object : ClipContext(context.from, context.to, Block.COLLIDER, Fluid.NONE, this@TowerArrow) {
        override fun getBlockShape(state: BlockState, level: BlockGetter, pos: BlockPos): VoxelShape =
            if (ignoresOriginBlock(level, pos)) Shapes.empty() else super.getBlockShape(state, level, pos)
    }

    init {
        pickup = Pickup.DISALLOWED
        isNoGravity = false
    }

    override fun getPolymerEntityType(context: PacketContext): EntityType<*> = EntityType.ARROW

    override fun getTypeName(): Component = EntityType.ARROW.description

    fun setPierceHits(hits: Int) {
        setPierceLevel((hits - 1).toByte())
    }

    override fun canHitEntity(target: Entity): Boolean {
        if (!super.canHitEntity(target)) return false
        if (target is Player && !Targeting.canTargetPlayer(target)) return false
        val other = when (target) {
            is Player -> target.team?.name ?: ""
            is HiveBee -> return target.hostileTo(towerTeam)
            is SummonedUnit -> target.summonedTeam
            is shina.wallwarRebirth.tutorial.TutorialRaiderEntity -> target.raiderTeam
            else -> return false
        }
        return Targeting.hostile(towerTeam, other)
    }

    override fun onHitBlock(result: BlockHitResult) {
        val server = level() as? ServerLevel
        if (server != null) {
            val pos = result.blockPos
            if (isBreakablePlank(server, pos)) {
                server.destroyBlock(pos, true, this)
                discard()
                return
            }
        }
        super.onHitBlock(result)
    }

    override fun addAdditionalSaveData(output: ValueOutput) {
        super.addAdditionalSaveData(output)
        output.putString("TowerTeam", towerTeam)
        sourceCore?.let { output.store("TowerCore", BlockPos.CODEC, it) }
    }

    override fun readAdditionalSaveData(input: ValueInput) {
        super.readAdditionalSaveData(input)
        towerTeam = input.getStringOr("TowerTeam", "")
        sourceCore = input.read("TowerCore", BlockPos.CODEC).orElse(null)
        pickup = Pickup.DISALLOWED
        isNoGravity = false
    }

    companion object {
        internal fun isBreakablePlank(level: ServerLevel, pos: BlockPos, state: BlockState = level.getBlockState(pos)): Boolean =
            state.`is`(BlockTags.PLANKS) && !SiteCores.ownsBlock(level, pos)
    }
}
