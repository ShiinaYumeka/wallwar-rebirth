package shina.wallwarRebirth.contract

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import shina.wallwarRebirth.building.SiteCoreBlockEntity

/** Synchronous rules applied before advancing building work or changing a building. */
interface BuildingRules {
    fun isFrozen(level: Level, pos: BlockPos): Boolean
    fun adjustBarracksProgress(site: SiteCoreBlockEntity)
    fun clampDamage(site: SiteCoreBlockEntity, incoming: Int): Int
    fun blocksDemolish(player: ServerPlayer, site: SiteCoreBlockEntity): Boolean
}
