package shina.wallwarRebirth.building

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.BlockTags
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.CampfireBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.StainedGlassPaneBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import shina.wallwarRebirth.building.BuildingTemplates.Piece
import shina.wallwarRebirth.world.ArenaRuntime
import shina.wallwarRebirth.rules.MatchRules

object BuildingStyles {
    fun rejection(
        level: ServerLevel,
        origin: BlockPos,
        definition: BuildingDefinition,
        rank: Int,
        facing: Direction,
        except: BlockPos? = null,
        replacing: SiteCoreBlockEntity? = null,
    ): String? {
        val loaded = BuildingTemplates.load(level, definition, rank) ?: return null
        val rotation = rotation(definition, loaded.axis, facing)
        val placed = loaded.pieces.map { rotate(it, rotation) }
        if (placed.any { !BuildingFootprints.inside(definition, it.x, it.z) }) return "样式超出占地"
        // Upgrades may replace ordinary terrain, never another building.
        fun foreign(pos: BlockPos): Boolean {
            if (pos == except || pos == replacing?.blockPos) return false
            val state = level.getBlockState(pos)
            if (state.block is SiteCoreBlock) {
                // During assign() the new, as yet unconfigured core is already in the world.
                val core = level.getBlockEntity(pos) as? SiteCoreBlockEntity
                return replacing != null || pos != origin || core?.buildingId != ""
            }
            if (state.block is SiteStructureBlock) {
                val owner = (level.getBlockEntity(pos) as? SiteStructureBlockEntity)?.corePos
                return replacing == null || owner != replacing.blockPos
            }
            return SiteCores.partOwner(level, pos, replacing) != null
        }
        if (foreign(origin)) return BLOCKED
        if (definition.id == Buildings.RELAY.id && (1..2).any { foreign(origin.above(it)) }) return BLOCKED
        if (placed.any { piece ->
            val pos = origin.offset(piece.x, piece.y, piece.z)
            foreign(pos) || (replacing == null && blocked(level, pos, origin, except) &&
                (!canCover(definition, piece.y) || !coverable(level, pos)))
        }) return BLOCKED
        return null
    }

    internal fun replacementRejection(
        level: ServerLevel, site: SiteCoreBlockEntity, definition: BuildingDefinition, rank: Int,
        origin: BlockPos = site.blockPos,
    ): String? {
        val facing = site.facingDirection()
        return BuildingFootprints.rejection(level, site.blockPos, definition, facing)
            ?: rejection(level, origin, definition, rank, facing, replacing = site)
    }

    internal fun hasUpgradeLayout(level: ServerLevel, definition: BuildingDefinition, rank: Int): Boolean =
        BuildingTemplates.load(level, definition, rank) != null

    private fun hasTeamFoundation(definition: BuildingDefinition): Boolean =
        definition.id == Buildings.TOWER.id || definition.id == Buildings.CANNON.id || definition.id == Buildings.HIVE.id

    fun coreLift(
        level: ServerLevel,
        definition: BuildingDefinition,
        rank: Int,
        facing: Direction,
    ): Int {
        val loaded = BuildingTemplates.load(level, definition, rank) ?: return 0
        val rotation = rotation(definition, loaded.axis, facing)
        var minY = 0
        for (piece in loaded.pieces) {
            val relative = rotate(piece, rotation)
            if (!BuildingFootprints.inside(definition, relative.x, relative.z)) continue
            if (skipRelative(definition, relative)) continue
            if (relative.y < minY) minY = relative.y
        }
        return -minY
    }

    fun apply(
        level: ServerLevel,
        origin: BlockPos,
        definition: BuildingDefinition,
        rank: Int,
        facing: Direction,
        previousParts: List<BlockPos>,
        remember: (BlockPos, BlockState) -> Unit = { _, _ -> },
    ): List<BlockPos> {
        val core = level.getBlockEntity(origin) as? SiteCoreBlockEntity
        val dye = BuildingTeamColors.dye(level, core?.team.orEmpty())
        val shapedParts = usesShapedTemplateParts(definition.id)
        val placementFlags = if (shapedParts) CLEAR else Block.UPDATE_ALL
        val loaded = BuildingTemplates.load(level, definition, rank)
        if (loaded == null) {
            setCoreForm(level, origin, definition)
            return emptyList()
        }
        val rotation = rotation(definition, loaded.axis, facing)
        val preserved = if (definition.id == Buildings.FARMLAND.id && previousParts.isNotEmpty()) {
            val owned = previousParts.toHashSet()
            loaded.pieces.mapNotNullTo(HashSet()) { piece ->
                if (skipRelative(definition, piece)) return@mapNotNullTo null
                val pos = origin.offset(piece.x, piece.y, piece.z)
                if (pos !in owned) return@mapNotNullTo null
                val current = level.getBlockState(pos)
                pos.takeIf {
                    current == BuildingTeamColors.apply(piece.state, dye) ||
                        (current.`is`(Blocks.WHEAT) && piece.state.`is`(Blocks.WHEAT))
                }
            }
        } else emptySet()
        clearOwned(level, origin, previousParts.filterNot { it in preserved })
        setCoreForm(level, origin, definition)
        val bookshelfLimit = if (definition.id == Buildings.ENCHANTING_TABLE.id) {
            core?.enchantBookshelves ?: 0
        } else {
            Int.MAX_VALUE
        }
        var bookshelfSeen = 0
        val placed = ArrayList<BlockPos>()
        for (piece in loaded.pieces) {
            val relative = rotate(piece, rotation)
            if (!BuildingFootprints.inside(definition, relative.x, relative.z)) continue
            val pos = origin.offset(relative.x, relative.y, relative.z)
            if (pos == origin || level.isOutsideBuildHeight(pos)) continue
            if (skipRelative(definition, relative)) continue
            if (definition.id == Buildings.ENCHANTING_TABLE.id && relative.state.block == Blocks.BOOKSHELF) {
                val index = bookshelfSeen++
                if (index >= bookshelfLimit) continue
            }
            if (hasTeamFoundation(definition) && pos == origin.below() && pos !in previousParts &&
                !canAddTeamFoundation(level, pos)
            ) continue
            if (pos in preserved) {
                placed.add(pos)
                continue
            }
            if (canCover(definition, relative.y)) {
                val current = level.getBlockState(pos)
                if (!current.isAir &&
                    current.block !is SiteCoreBlock &&
                    current.block !is SiteStructureBlock
                ) {
                    remember(pos, current)
                }
            }
            val appearance = BuildingTeamColors.apply(relative.state, dye)
            val real = if (shapedParts && !appearance.isCollisionShapeFullBlock(level, pos)) appearance
                else realWorldState(definition, relative, appearance)
            if (real != null) {
                level.setBlock(pos, real, placementFlags)
                placed.add(pos)
                continue
            }
            if (placeStructurePart(level, origin, pos, appearance, placementFlags)) placed.add(pos)
        }
        if (definition.id == Buildings.RELAY.id) {
            for (dy in 1..2) {
                val pos = origin.offset(0, dy, 0)
                if (pos == origin || level.isOutsideBuildHeight(pos)) continue
                level.setBlock(pos, Blocks.BARRIER.defaultBlockState(), Block.UPDATE_ALL)
                placed.add(pos)
            }
        }
        if (shapedParts) core?.shapedPartsReady = true
        return placed
    }

    private fun placeStructurePart(
        level: ServerLevel, origin: BlockPos, pos: BlockPos, appearance: BlockState, flags: Int = Block.UPDATE_ALL,
    ): Boolean {
        level.setBlock(pos, ModSites.STRUCTURE.defaultBlockState(), flags)
        val entity = level.getBlockEntity(pos) as? SiteStructureBlockEntity ?: return false
        entity.appearance = appearance
        entity.corePos = origin
        entity.setChanged()
        level.chunkSource.blockChanged(pos)
        return true
    }

    private fun canAddTeamFoundation(level: ServerLevel, pos: BlockPos): Boolean =
        coverable(level, pos) && !level.getBlockState(pos).hasBlockEntity() && !SiteCores.ownsBlock(level, pos)

    internal fun refreshTeamColors(
        level: ServerLevel,
        site: SiteCoreBlockEntity,
        definition: BuildingDefinition,
        dye: DyeColor,
    ): Boolean {
        val origin = site.blockPos
        val retrofitFoundation = hasTeamFoundation(definition) && site.partPositions.isEmpty()
        if (retrofitFoundation) setCoreForm(level, origin, definition)
        val loaded = BuildingTemplates.load(level, definition, site.buildingLevel) ?: return true
        val rotation = rotation(definition, loaded.axis, site.facingDirection())
        var complete = true
        for (piece in loaded.pieces) {
            if (!BuildingTeamColors.isMarker(piece.state)) continue
            val relative = rotate(piece, rotation)
            val pos = origin.offset(relative.x, relative.y, relative.z)
            val retrofit = retrofitFoundation && pos == origin.below()
            if (pos !in site.partPositions && !retrofit) continue
            if (level.isOutsideBuildHeight(pos)) continue
            if (!level.chunkSource.hasChunk(SectionPos.blockToSectionCoord(pos.x), SectionPos.blockToSectionCoord(pos.z))) {
                complete = false
                continue
            }
            val wanted = BuildingTeamColors.apply(relative.state, dye)
            if (retrofit) {
                if (!canAddTeamFoundation(level, pos)) continue
                if (level.getEntitiesOfClass(LivingEntity::class.java, AABB(pos)).any { it.isAlive }) {
                    complete = false
                    continue
                }
                val previous = level.getBlockState(pos)
                if (!placeStructurePart(level, origin, pos, wanted)) {
                    complete = false
                    continue
                }
                if (!previous.isAir) site.rememberCovered(pos, previous)
                site.partPositions.add(pos)
                site.setChanged()
                continue
            }
            val part = level.getBlockEntity(pos) as? SiteStructureBlockEntity
            if (part != null) {
                if (part.corePos == origin && part.appearance != wanted) {
                    part.appearance = wanted
                    part.setChanged()
                    level.chunkSource.blockChanged(pos)
                }
            } else if (definition.realWorldParts) {
                val current = level.getBlockState(pos)
                if (current.hasBlockEntity()) continue
                val replacement = when {
                    // Keep the live connections and waterlogging of glass panes.
                    wanted.block is StainedGlassPaneBlock && current.block is StainedGlassPaneBlock ->
                        wanted.block.withPropertiesOf(current)
                    current.isCollisionShapeFullBlock(level, pos) -> wanted
                    else -> continue
                }
                if (current != replacement) level.setBlock(pos, replacement, Block.UPDATE_ALL)
            }
        }
        return complete
    }

    private fun rotation(definition: BuildingDefinition, axis: String, facing: Direction): Rotation {
        if (definition.footprint != Footprint.WALL_9 && definition.footprint != Footprint.RECT_11_9) return Rotation.NONE
        val target = if (facing.axis == Direction.Axis.Z) "x" else "z"
        return when {
            axis == target -> Rotation.NONE
            axis == "x" -> Rotation.CLOCKWISE_90
            else -> Rotation.COUNTERCLOCKWISE_90
        }
    }

    internal fun enchantingBookshelfPos(
        level: ServerLevel,
        origin: BlockPos,
        rank: Int,
        facing: Direction,
        slotIndex: Int,
    ): BlockPos? {
        val loaded = BuildingTemplates.load(level, Buildings.ENCHANTING_TABLE, rank) ?: return null
        val rotation = rotation(Buildings.ENCHANTING_TABLE, loaded.axis, facing)
        var seen = 0
        for (piece in loaded.pieces) {
            val relative = rotate(piece, rotation)
            if (relative.state.block != Blocks.BOOKSHELF) continue
            if (seen == slotIndex) return origin.offset(relative.x, relative.y, relative.z)
            seen++
        }
        return null
    }

    internal fun canPlaceBookshelf(level: ServerLevel, site: SiteCoreBlockEntity, pos: BlockPos, replacingOwnParts: Boolean): Boolean {
        if (pos == site.blockPos || level.isOutsideBuildHeight(pos)) return false
        if (level.getBlockState(pos).isAir) return true
        return replacingOwnParts && (level.getBlockEntity(pos) as? SiteStructureBlockEntity)?.corePos == site.blockPos
    }

    internal fun placeBookshelfPart(level: ServerLevel, origin: BlockPos, pos: BlockPos): Boolean =
        placeStructurePart(level, origin, pos, Blocks.BOOKSHELF.defaultBlockState())

    private fun rotate(piece: Piece, rotation: Rotation): Piece {
        val (x, z) = when (rotation) {
            Rotation.CLOCKWISE_90 -> -piece.z to piece.x
            Rotation.CLOCKWISE_180 -> -piece.x to -piece.z
            Rotation.COUNTERCLOCKWISE_90 -> piece.z to -piece.x
            else -> piece.x to piece.z
        }
        val state = if (rotation == Rotation.NONE) piece.state else piece.state.rotate(rotation)
        return piece.copy(x = x, z = z, state = state)
    }

    private fun skipRelative(definition: BuildingDefinition, relative: Piece): Boolean =
        definition.id == Buildings.FARMLAND.id && relative.x == 0 && relative.y == 1 && relative.z == 0

    private fun coverable(level: ServerLevel, pos: BlockPos): Boolean {
        val state = level.getBlockState(pos)
        if (state.block is SiteCoreBlock || state.block is SiteStructureBlock) return false
        return state.block != Blocks.BARRIER && state.block != Blocks.BEDROCK
    }

    private fun canCover(definition: BuildingDefinition, relativeY: Int): Boolean {
        val layers = definition.coverBelowLayers.coerceAtLeast(0)
        return relativeY < 0 && relativeY >= -layers
    }

    private fun blocked(level: ServerLevel, pos: BlockPos, origin: BlockPos, except: BlockPos?): Boolean {
        if (pos == origin || pos == except) return false
        val state = level.getBlockState(pos)
        if (state.isAir) return false
        return !isNonSolid(level, pos) && !ArenaRuntime.replaceableDecoration(level, pos)
    }

    fun isNonSolid(level: Level, pos: BlockPos): Boolean {
        val state = level.getBlockState(pos)
        if (state.isAir) return true
        if (!state.fluidState.isEmpty) return false
        if (state.`is`(BlockTags.LEAVES) || state.`is`(BlockTags.FLOWERS) || state.`is`(BlockTags.SAPLINGS)) return true
        if (state.block == Blocks.SHORT_GRASS ||
            state.block == Blocks.TALL_GRASS ||
            state.block == Blocks.FERN ||
            state.block == Blocks.LARGE_FERN) return true
        return state.getCollisionShape(level, pos).isEmpty
    }

    fun hasRealWorldParts(definition: BuildingDefinition): Boolean =
        definition.realWorldParts ||
            definition.id == Buildings.TESLA.id ||
            definition.id == Buildings.RELAY.id ||
            usesShapedTemplateParts(definition.id)

    private fun usesShapedTemplateParts(buildingId: String): Boolean =
        buildingId == Buildings.LIBRARY.id || buildingId == Buildings.ENCHANTING_TABLE.id ||
            buildingId == Buildings.GRANARY.id || buildingId == Buildings.SCARECROW.id ||
            buildingId == Buildings.BREWING_SHED.id

    private fun realWorldState(definition: BuildingDefinition, relative: Piece, appearance: BlockState): BlockState? {
        if (definition.realWorldParts && !appearance.isAir) return appearance
        if (definition.id == Buildings.TESLA.id &&
            relative.y == -1 &&
            relative.state.block == Blocks.POLISHED_DIORITE_STAIRS
        ) {
            return appearance
        }
        return null
    }

    fun isProtectedPart(core: SiteCoreBlockEntity, pos: BlockPos): Boolean {
        if (pos == core.blockPos || pos !in core.partPositions) return false
        val world = core.level as? ServerLevel ?: return false
        val state = world.getBlockState(pos)
        if (state.block is SiteCoreBlock || state.block is SiteStructureBlock) return false
        if (Buildings.byId(core.buildingId)?.realWorldParts == true || usesShapedTemplateParts(core.buildingId)) return true
        return when (core.buildingId) {
            Buildings.TESLA.id -> state.block == Blocks.POLISHED_DIORITE_STAIRS
            Buildings.RELAY.id -> state.block == Blocks.BARRIER
            else -> false
        }
    }

    fun isProtectedPart(level: BlockGetter, pos: BlockPos): Boolean {
        val world = level as? ServerLevel ?: return false
        val block = level.getBlockState(pos).block
        if (block is SiteCoreBlock || block is SiteStructureBlock) return false
        val core = SiteCores.partOwner(world, pos) ?: return false
        return isProtectedPart(core, pos)
    }

    fun hasUnbreakableParts(id: String): Boolean =
        id == Buildings.FARMLAND.id || id == Buildings.WORKSHOP.id

    fun isUnbreakablePart(core: SiteCoreBlockEntity, pos: BlockPos): Boolean =
        hasUnbreakableParts(core.buildingId) && pos != core.blockPos && pos in core.partPositions

    fun monsterCoreOnly(id: String): Boolean =
        id == Buildings.FARMLAND.id ||
            id == Buildings.WORKSHOP.id ||
            id == Buildings.BASE.id ||
            id == Buildings.GUIDED_CANNON.id ||
            id == Buildings.TELEPORT_SPIRE.id

    fun monsterIgnoresPart(core: SiteCoreBlockEntity, pos: BlockPos): Boolean =
        monsterCoreOnly(core.buildingId) && pos != core.blockPos && pos in core.partPositions

    fun ownerOfProtectedPart(level: ServerLevel, pos: BlockPos): SiteCoreBlockEntity? =
        SiteCores.partOwner(level, pos)?.takeIf { hasUnbreakableParts(it.buildingId) && pos != it.blockPos }

    fun ensureRealParts(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (!site.shapedPartsReady && usesShapedTemplateParts(site.buildingId) &&
            (level.gameTime + site.blockPos.asLong()) % MatchRules.TICKS_PER_SECOND == 0L
        ) {
            site.shapedPartsReady = restoreShapedParts(site, level)
        }
        var changed = false
        if (Buildings.byId(site.buildingId)?.realWorldParts == true) {
            for (pos in site.partPositions) {
                if (pos == site.blockPos) continue
                val entity = level.getBlockEntity(pos) as? SiteStructureBlockEntity ?: continue
                level.setBlock(pos, entity.appearance, Block.UPDATE_ALL)
                changed = true
            }
        }
        if (site.buildingId == Buildings.TESLA.id) {
            for (pos in site.partPositions) {
                if (pos == site.blockPos || pos.y != site.blockPos.y - 1) continue
                val entity = level.getBlockEntity(pos) as? SiteStructureBlockEntity ?: continue
                if (entity.appearance.block != Blocks.POLISHED_DIORITE_STAIRS) continue
                level.setBlock(pos, entity.appearance, Block.UPDATE_ALL)
                changed = true
            }
        }
        if (site.buildingId == Buildings.WORKSHOP.id) {
            val under = site.blockPos.below()
            if (under in site.partPositions && level.getBlockState(under).block == Blocks.FIRE) {
                level.setBlock(under, Blocks.DEEPSLATE_TILE_SLAB.defaultBlockState(), Block.UPDATE_ALL)
                changed = true
            }
            val hearth = under.below()
            if (hearth in site.partPositions && level.getBlockState(hearth).block == Blocks.NETHERRACK) {
                level.setBlock(
                    hearth,
                    Blocks.CAMPFIRE.defaultBlockState()
                        .setValue(CampfireBlock.LIT, true)
                        .setValue(CampfireBlock.FACING, Direction.NORTH),
                    Block.UPDATE_ALL,
                )
                changed = true
            }
        }
        if (site.buildingId == Buildings.RELAY.id) {
            for (dy in 1..2) {
                val pos = site.blockPos.offset(0, dy, 0)
                if (level.isOutsideBuildHeight(pos) || pos == site.blockPos) continue
                val state = level.getBlockState(pos)
                if (state.block == Blocks.BARRIER) {
                    if (pos !in site.partPositions) {
                        site.partPositions.add(pos)
                        changed = true
                    }
                    continue
                }
                if (state.isAir || state.block is SiteStructureBlock) {
                    level.setBlock(pos, Blocks.BARRIER.defaultBlockState(), Block.UPDATE_ALL)
                    if (pos !in site.partPositions) site.partPositions.add(pos)
                    changed = true
                }
            }
        }
        if (changed) site.setChanged()
    }

    private fun restoreShapedParts(site: SiteCoreBlockEntity, level: ServerLevel): Boolean {
        if (site.partPositions.any {
                level.chunkSource.getChunkNow(SectionPos.blockToSectionCoord(it.x), SectionPos.blockToSectionCoord(it.z)) == null
            }
        ) return false
        val definition = Buildings.byId(site.buildingId) ?: return false
        val template = BuildingTemplates.load(level, definition, site.buildingLevel) ?: return false
        val rotation = rotation(definition, template.axis, site.facingDirection())
        val tracked = site.partPositions.toHashSet()
        val origin = site.blockPos
        for (piece in template.pieces) {
            val relative = rotate(piece, rotation)
            val pos = origin.offset(relative.x, relative.y, relative.z)
            if (pos !in tracked || relative.state.isCollisionShapeFullBlock(level, pos)) continue
            val part = level.getBlockEntity(pos) as? SiteStructureBlockEntity ?: continue
            if (part.corePos == origin) level.setBlock(pos, relative.state, CLEAR)
        }
        return true
    }

    fun clearTrackedParts(level: ServerLevel, origin: BlockPos, parts: List<BlockPos>, realWorldParts: Boolean) {
        for (pos in parts) {
            if (pos == origin || level.isOutsideBuildHeight(pos)) continue
            val state = level.getBlockState(pos)
            if (state.block is SiteStructureBlock ||
                (realWorldParts && !state.isAir && state.block !is SiteCoreBlock)
            ) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), CLEAR)
            }
        }
    }

    private fun clearOwned(level: ServerLevel, origin: BlockPos, previous: List<BlockPos>) {
        val real = (level.getBlockEntity(origin) as? SiteCoreBlockEntity)?.let { core ->
            Buildings.byId(core.buildingId)?.realWorldParts == true || usesShapedTemplateParts(core.buildingId)
        } == true
        clearTrackedParts(level, origin, previous, real)
    }

    private fun setCoreForm(level: ServerLevel, origin: BlockPos, definition: BuildingDefinition) {
        val state = level.getBlockState(origin)
        if (state.block !is SiteCoreBlock) return
        val form = when (definition.id) {
            Buildings.WALL.id -> CoreForm.COPPER_BULB
            Buildings.TOWER.id -> CoreForm.FLETCHING_TABLE
            Buildings.BARRACKS.id -> CoreForm.CRAFTER
            Buildings.CANNON.id -> CoreForm.DISPENSER
            Buildings.TESLA.id -> CoreForm.LIGHTNING_ROD
            Buildings.RELAY.id -> CoreForm.HOPPER
            Buildings.PILLAGER.id -> CoreForm.PILLAGER_BANNER
            Buildings.FARMLAND.id -> CoreForm.COMPOSTER
            Buildings.WORKSHOP.id -> CoreForm.BLAST_FURNACE
            Buildings.CRYSTAL_FURNACE.id, Buildings.MINERAL_REACTOR.id -> CoreForm.FURNACE
            Buildings.GUIDED_CANNON.id -> CoreForm.REDSTONE_LAMP
            Buildings.TELEPORT_SPIRE.id -> CoreForm.SEA_LANTERN
            Buildings.QUAKE.id -> CoreForm.LODESTONE
            Buildings.LIBRARY.id -> CoreForm.LECTERN
            Buildings.ENCHANTING_TABLE.id -> CoreForm.ENCHANTING_TABLE
            Buildings.GRANARY.id -> CoreForm.BARREL
            Buildings.HIVE.id -> CoreForm.BEE_NEST
            Buildings.SCARECROW.id -> CoreForm.HAY_BLOCK
            Buildings.BREWING_SHED.id -> CoreForm.BREWING_STAND
            else -> CoreForm.BEACON
        }
        if (state.getValue(SiteCoreBlock.FORM) != form) {
            level.setBlock(origin, state.setValue(SiteCoreBlock.FORM, form), Block.UPDATE_ALL)
        }
    }

    const val BLOCKED = "这个位置有方块挡着"

    private const val CLEAR =
        Block.UPDATE_CLIENTS or
            Block.UPDATE_SUPPRESS_DROPS or
            Block.UPDATE_KNOWN_SHAPE
}

