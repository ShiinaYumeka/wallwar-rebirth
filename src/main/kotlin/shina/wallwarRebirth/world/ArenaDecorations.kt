package shina.wallwarRebirth.world

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import it.unimi.dsi.fastutil.longs.LongArrayList
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import shina.wallwarRebirth.building.SiteCores

/** Only the generated pieces are replaceable. Never grant a blanket exception
 * for an entire column, material, building or the ground beneath a landmark. */
internal class ArenaDecorations {
    private val pieces = Long2ObjectOpenHashMap<Block>()
    private var saved: CompoundTag? = null

    fun record(pos: BlockPos, block: Block) {
        pieces.put(pos.asLong(), block)
        saved = null
    }

    fun forget(pos: BlockPos) {
        if (pieces.remove(pos.asLong()) != null) saved = null
    }

    fun nearGround(floor: BlockPos): Boolean {
        for (y in floor.y..floor.y + 2) {
            if (pieces.containsKey(BlockPos.asLong(floor.x, y, floor.z))) return true
        }
        return false
    }

    fun afterExplosion(level: ServerLevel, positions: List<BlockPos>) {
        for (pos in positions) {
            val block = pieces.get(pos.asLong()) ?: continue
            if (level.getBlockState(pos).block !== block) forget(pos)
        }
    }

    fun replaceable(level: ServerLevel, pos: BlockPos): Boolean {
        val block = pieces.get(pos.asLong()) ?: return false
        val state = level.getBlockState(pos)
        return state.block === block && !state.hasBlockEntity() &&
            !ArenaRuntime.protectedBlock(level, pos) && !SiteCores.ownsBlock(level, pos)
    }

    // Run only after placement succeeds. Leave a neighbouring structure
    // and any player changes intact, even if they intersect the old model.
    fun clearFootprint(level: ServerLevel, cells: Set<BlockPos>, baseY: Int, topY: Int) {
        val cursor = BlockPos.MutableBlockPos()
        for (cell in cells) for (y in baseY..topY) {
            cursor.set(cell.x, y, cell.z)
            if (!pieces.containsKey(cursor.asLong())) continue
            if (replaceable(level, cursor)) level.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
            forget(cursor)
        }
    }

    // Vanilla tree features use world state. Persist their actual positions
    // alongside the other props instead of replaying a feature on a live save.
    fun save(): CompoundTag {
        saved?.let { return it }
        val byMaterial = hashMapOf<Block, LongArrayList>()
        for (entry in pieces.long2ObjectEntrySet()) {
            byMaterial.getOrPut(entry.value) { LongArrayList() }.add(entry.longKey)
        }
        val tag = CompoundTag()
        for ((block, positions) in byMaterial) {
            tag.putLongArray(BuiltInRegistries.BLOCK.getKey(block).toString(), positions.toLongArray())
        }
        saved = tag
        return tag
    }

    fun restore(tag: CompoundTag) {
        for (key in tag.keySet()) {
            val block = BuiltInRegistries.BLOCK.getValue(Identifier.tryParse(key) ?: continue)
            if (block == Blocks.AIR) continue
            val positions = tag.getLongArray(key).orElse(null) ?: continue
            for (pos in positions) pieces.put(pos, block)
        }
    }
}
