package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block

object BuildingStructure {
    fun placeUnselected(level: ServerLevel, pos: BlockPos) {
        setForm(level, pos, CoreForm.BEACON)
    }

    private fun setForm(level: ServerLevel, pos: BlockPos, form: CoreForm) {
        val state = level.getBlockState(pos)
        if (state.block !is SiteCoreBlock || state.getValue(SiteCoreBlock.FORM) == form) return
        level.setBlock(pos, state.setValue(SiteCoreBlock.FORM, form), Block.UPDATE_ALL)
    }
}
