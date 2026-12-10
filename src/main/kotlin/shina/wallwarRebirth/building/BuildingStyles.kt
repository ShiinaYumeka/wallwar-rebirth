package shina.wallwarRebirth.building

import net.fabricmc.loader.api.FabricLoader
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.minecraft.core.Vec3i
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.NbtUtils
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
import net.minecraft.world.level.block.entity.StructureBlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate
import net.minecraft.world.phys.AABB
import java.nio.file.Path
import kotlin.math.max
import kotlin.math.min

object BuildingStyles {
    private data class Piece(val x: Int, val y: Int, val z: Int, val state: BlockState)
    private data class Loaded(val pieces: List<Piece>, val axis: String)

    fun save(level: ServerLevel, structurePos: BlockPos, buildingId: String, rank: Int): String {
        val definition = Buildings.byId(buildingId) ?: return "没有这种建筑"
        if (rank !in 1..definition.maxLevel) return "等级要在 1 到 ${definition.maxLevel} 之间"
        val blockEntity = level.getBlockEntity(structurePos) as? StructureBlockEntity ?: return "没有看向结构方块"
        val corner = structurePos.offset(blockEntity.structurePos)
        val far = corner.offset(blockEntity.structureSize).offset(-1, -1, -1)
        val min = BlockPos(min(corner.x, far.x), min(corner.y, far.y), min(corner.z, far.z))
        val max = BlockPos(max(corner.x, far.x), max(corner.y, far.y), max(corner.z, far.z))
        val size = Vec3i(max.x - min.x + 1, max.y - min.y + 1, max.z - min.z + 1)
        if (size.x < 1 || size.y < 1 || size.z < 1) return "结构方块没有尺寸"
        val beacons = ArrayList<BlockPos>()
        for (x in min.x..max.x) {
            for (y in min.y..max.y) {
                for (z in min.z..max.z) {
                    val pos = BlockPos(x, y, z)
                    if (level.getBlockState(pos).`is`(Blocks.BEACON)) beacons.add(pos)
                }
            }
        }
        if (beacons.isEmpty()) return "区域里没有信标"
        if (beacons.size > 1) return "区域里有多个信标"
        val beacon = beacons[0]
        val offset = BlockPos(beacon.x - min.x, beacon.y - min.y, beacon.z - min.z)
        val template = StructureTemplate()
        template.fillFromWorld(level, min, size, false, listOf(Blocks.BEACON))
        val tag = CompoundTag()
        template.save(tag)
        val lookup = level.registryAccess().lookupOrThrow(Registries.BLOCK)
        val pieces = piecesOf(tag, lookup, offset)
        val axis = when (definition.footprint) {
            Footprint.SQUARE_7, Footprint.SQUARE_9, Footprint.SQUARE_5, Footprint.SQUARE_3, Footprint.SQUARE_1 -> {
                if (pieces.any { !BuildingFootprints.inside(definition, it.x, it.z) }) return "样式超出占地"
                "x"
            }
            Footprint.WALL_9 -> wallAxis(pieces) ?: return "样式超出占地"
            Footprint.RECT_11_9 -> {
                if (pieces.any { !BuildingFootprints.inside(definition, it.x, it.z) }) return "样式超出占地"
                "x"
            }
        }
        val folder = folder(buildingId)
        java.nio.file.Files.createDirectories(folder)
        NbtIo.writeCompressed(tag, folder.resolve("level_$rank.nbt"))
        folder.resolve("level_$rank.json").toFile().writeText(
            """{"x":${offset.x},"y":${offset.y},"z":${offset.z},"axis":"$axis"}""",
        )
        return "已保存${definition.displayName} $rank 级样式"
    }

    fun rejection(
        level: ServerLevel,
        origin: BlockPos,
        definition: BuildingDefinition,
        rank: Int,
        facing: Direction,
        checkBlocks: Boolean = true,
        except: BlockPos? = null,
    ): String? {
        val loaded = load(level, definition, rank) ?: return null
        val rotation = rotation(definition, loaded.axis, facing)
        val placed = loaded.pieces.map { rotate(it, rotation) }
        if (placed.any { !BuildingFootprints.inside(definition, it.x, it.z) }) return "样式超出占地"
        if (checkBlocks && placed.any { piece ->
            val pos = origin.offset(piece.x, piece.y, piece.z)
            blocked(level, pos, origin, except) && (!canCover(definition, piece.y) || !coverable(level, pos))
        }) return BLOCKED
        return null
    }

    internal fun hasUpgradeLayout(level: ServerLevel, definition: BuildingDefinition, rank: Int): Boolean =
        load(level, definition, rank) != null

    private fun hasTeamFoundation(definition: BuildingDefinition): Boolean =
        definition.id == Buildings.TOWER.id || definition.id == Buildings.CANNON.id

    fun coreLift(
        level: ServerLevel,
        definition: BuildingDefinition,
        rank: Int,
        facing: Direction,
    ): Int {
        val loaded = load(level, definition, rank) ?: return 0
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
        val tint = definition.id != Buildings.FARMLAND.id
        val fullBlocks = usesFullBlockAppearances(definition.id)
        val loaded = load(level, definition, rank)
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
                pos.takeIf { current == piece.state || (current.`is`(Blocks.WHEAT) && piece.state.`is`(Blocks.WHEAT)) }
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
            val tinted = if (tint) BuildingTeamColors.apply(relative.state, dye) else relative.state
            val appearance = if (fullBlocks) fullBlockAppearance(level, pos, tinted) else tinted
            val real = realWorldState(definition, relative, appearance)
            if (real != null) {
                level.setBlock(pos, real, Block.UPDATE_ALL)
                placed.add(pos)
                continue
            }
            if (placeStructurePart(level, origin, pos, appearance)) placed.add(pos)
        }
        if (definition.id == Buildings.RELAY.id) {
            for (dy in 1..2) {
                val pos = origin.offset(0, dy, 0)
                if (pos == origin || level.isOutsideBuildHeight(pos)) continue
                level.setBlock(pos, Blocks.BARRIER.defaultBlockState(), Block.UPDATE_ALL)
                placed.add(pos)
            }
        }
        return placed
    }

    private fun placeStructurePart(level: ServerLevel, origin: BlockPos, pos: BlockPos, appearance: BlockState): Boolean {
        level.setBlock(pos, ModSites.STRUCTURE.defaultBlockState(), Block.UPDATE_ALL)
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
        val loaded = load(level, definition, site.buildingLevel) ?: return true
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
                if (current != wanted && !current.hasBlockEntity() && current.isCollisionShapeFullBlock(level, pos)) {
                    level.setBlock(pos, wanted, Block.UPDATE_ALL)
                }
            }
        }
        return complete
    }

    private fun wallAxis(pieces: List<Piece>): String? {
        val alongX = pieces.all { it.z == 0 && it.x in -4..4 }
        val alongZ = pieces.all { it.x == 0 && it.z in -4..4 }
        return when {
            alongX -> "x"
            alongZ -> "z"
            else -> null
        }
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
        val loaded = load(level, Buildings.ENCHANTING_TABLE, rank) ?: return null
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
        if (state.block is SiteStructureBlock) {
            val owner = (level.getBlockEntity(pos) as? SiteStructureBlockEntity)?.corePos
            return owner != origin
        }
        return !isNonSolid(level, pos)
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
            definition.id == Buildings.RELAY.id

    internal fun usesFullBlockAppearances(buildingId: String): Boolean =
        buildingId == Buildings.LIBRARY.id || buildingId == Buildings.ENCHANTING_TABLE.id || buildingId == Buildings.GRANARY.id

    internal fun fullBlockAppearance(level: BlockGetter, pos: BlockPos, state: BlockState): BlockState {
        if (state.isCollisionShapeFullBlock(level, pos)) return state
        return (fullBlockReplacements[state.block] ?: Blocks.STONE).defaultBlockState()
    }

    private val fullBlockReplacements = mapOf(
        Blocks.OAK_SLAB to Blocks.OAK_PLANKS,
        Blocks.DARK_OAK_SLAB to Blocks.DARK_OAK_PLANKS,
        Blocks.STONE_BRICK_SLAB to Blocks.STONE_BRICKS,
        Blocks.STONE_BRICK_WALL to Blocks.STONE_BRICKS,
        Blocks.STONE_BRICK_STAIRS to Blocks.STONE_BRICKS,
        Blocks.SPRUCE_STAIRS to Blocks.SPRUCE_PLANKS,
        Blocks.SPRUCE_FENCE to Blocks.SPRUCE_PLANKS,
        Blocks.SPRUCE_FENCE_GATE to Blocks.SPRUCE_PLANKS,
        Blocks.SPRUCE_TRAPDOOR to Blocks.SPRUCE_PLANKS,
        Blocks.GRAY_CANDLE to Blocks.GRAY_TERRACOTTA,
        Blocks.LANTERN to Blocks.OCHRE_FROGLIGHT,
        Blocks.SMOOTH_QUARTZ_STAIRS to Blocks.SMOOTH_QUARTZ,
        Blocks.SMOOTH_QUARTZ_SLAB to Blocks.SMOOTH_QUARTZ,
        Blocks.DIORITE_WALL to Blocks.DIORITE,
        Blocks.SOUL_LANTERN to Blocks.SEA_LANTERN,
        Blocks.END_ROD to Blocks.PEARLESCENT_FROGLIGHT,
        Blocks.MAGENTA_STAINED_GLASS_PANE to Blocks.MAGENTA_STAINED_GLASS,
        Blocks.BRICK_STAIRS to Blocks.BRICKS,
        Blocks.MANGROVE_STAIRS to Blocks.MANGROVE_PLANKS,
    )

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
        if (Buildings.byId(core.buildingId)?.realWorldParts == true) return true
        return when (core.buildingId) {
            Buildings.TESLA.id -> state.block == Blocks.POLISHED_DIORITE_STAIRS
            Buildings.RELAY.id -> state.block == Blocks.BARRIER
            else -> false
        }
    }

    fun isProtectedPart(level: BlockGetter, pos: BlockPos): Boolean {
        val world = level as? ServerLevel ?: return false
        return SiteCores.all().any { core ->
            core.level === world && !core.isRemoved && isProtectedPart(core, pos)
        }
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
        SiteCores.all().firstOrNull { core ->
            core.level === level && !core.isRemoved && isUnbreakablePart(core, pos)
        }

    fun ensureRealParts(site: SiteCoreBlockEntity, level: ServerLevel) {
        if (!site.fullBlockAppearancesReady && usesFullBlockAppearances(site.buildingId)) {
            site.fullBlockAppearancesReady = upgradeFullBlockAppearances(site, level)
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

    private fun upgradeFullBlockAppearances(site: SiteCoreBlockEntity, level: ServerLevel): Boolean {
        var complete = true
        for (pos in site.partPositions) {
            val chunk = level.chunkSource.getChunkNow(SectionPos.blockToSectionCoord(pos.x), SectionPos.blockToSectionCoord(pos.z))
            if (chunk == null) {
                complete = false
                continue
            }
            val part = chunk.getBlockEntity(pos) as? SiteStructureBlockEntity ?: continue
            if (part.corePos != site.blockPos) continue
            val appearance = fullBlockAppearance(level, pos, part.appearance)
            if (part.appearance == appearance) continue
            part.appearance = appearance
            part.setChanged()
            level.chunkSource.blockChanged(pos)
        }
        return complete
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
            Buildings.byId(core.buildingId)?.realWorldParts == true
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
            Buildings.SCARECROW.id -> CoreForm.HAY_BLOCK
            Buildings.BREWING_SHED.id -> CoreForm.BREWING_STAND
            else -> CoreForm.BEACON
        }
        if (state.getValue(SiteCoreBlock.FORM) != form) {
            level.setBlock(origin, state.setValue(SiteCoreBlock.FORM, form), Block.UPDATE_ALL)
        }
    }

    private fun load(level: ServerLevel, definition: BuildingDefinition, rank: Int): Loaded? {
        val template = level.structureManager.get(definition.structure(rank)).orElse(null) ?: return null
        val saved = CompoundTag()
        template.save(saved)
        val tag = saved
        val meta = readMeta(definition.id, rank)
        val lookup = level.registryAccess().lookupOrThrow(Registries.BLOCK)
        return Loaded(piecesOf(tag, lookup, BlockPos(meta.x, meta.y, meta.z)), meta.axis)
    }

    private fun piecesOf(
        tag: CompoundTag,
        lookup: net.minecraft.core.HolderGetter<Block>,
        offset: BlockPos,
    ): List<Piece> {
        val palette = tag.getListOrEmpty("palette")
        val blocks = tag.getListOrEmpty("blocks")
        val pieces = ArrayList<Piece>()
        for (index in 0 until blocks.size) {
            val block = blocks.getCompoundOrEmpty(index)
            val pos = coordinates(block) ?: continue
            val state = NbtUtils.readBlockState(lookup, palette.getCompoundOrEmpty(block.getIntOr("state", 0)))
            if (state.isAir) continue
            val x = pos[0] - offset.x
            val y = pos[1] - offset.y
            val z = pos[2] - offset.z
            if (x == 0 && y == 0 && z == 0) continue
            pieces.add(Piece(x, y, z, state))
        }
        return pieces
    }

    private fun coordinates(block: CompoundTag): IntArray? {
        val array = block.getIntArray("pos").orElse(null)
        if (array != null && array.size >= 3) return array
        val list = block.getListOrEmpty("pos")
        if (list.size < 3) return null
        return intArrayOf(list.getIntOr(0, 0), list.getIntOr(1, 0), list.getIntOr(2, 0))
    }

    private data class Meta(val x: Int, val y: Int, val z: Int, val axis: String)

    private fun readMeta(buildingId: String, rank: Int): Meta {
        val text = BuildingStyles::class.java.getResourceAsStream("/data/wallwar-rebirth/building_style/$buildingId/level_$rank.json")
            ?.bufferedReader()?.use { it.readText() }
            ?: return Meta(0, 0, 0, "x")
        fun number(key: String): Int =
            Regex(""""$key"\s*:\s*(-?\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val axis = Regex(""""axis"\s*:\s*"([^"]*)"""").find(text)?.groupValues?.get(1) ?: "x"
        return Meta(number("x"), number("y"), number("z"), axis)
    }

    private fun folder(buildingId: String): Path =
        FabricLoader.getInstance().gameDir.resolve("structures").resolve("building").resolve(buildingId)

    const val BLOCKED = "这个位置有方块挡着"

    private const val CLEAR =
        Block.UPDATE_CLIENTS or
            Block.UPDATE_SUPPRESS_DROPS or
            Block.UPDATE_KNOWN_SHAPE
}

