package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import kotlin.math.abs

/**
 * Small terrain templates. A column starts at the local ground + 1; unsupported
 * beams and broken arches are explicit. Defer palette lookup until worldgen so
 * geometry, collision and server-independent tests share exactly the same model.
 */
internal class Landmark(val name: String, val submerged: Boolean = false, draw: Landmark.() -> Unit) {
    class Piece(val across: Boolean, val material: () -> Block)
    val blocks = linkedMapOf<BlockPos, Piece>()
    val footprint: Set<BlockPos>

    init {
        draw()
        footprint = blocks.keys.mapTo(linkedSetOf()) { it.atY(0) }
    }

    private fun put(x: Int, z: Int, y: Int, across: Boolean = false, material: () -> Block) {
        blocks[BlockPos(x, y, z)] = Piece(across, material)
    }

    private fun post(x: Int, z: Int, h: Int, material: () -> Block) {
        for (y in 1..h) put(x, z, y, material = material)
    }

    companion object {
        // Western half of a roofless sanctuary. Mirroring joins the four
        // arches around an open oculus, with an eight-wide cross at ground level.
        val TEMPLE = Landmark("sunken_sanctuary") {
            for (x in -7..-1) for (z in -7..6) {
                val u = -1 - x
                val v = maxOf(z, -1 - z)
                val radius = maxOf(u, v)
                val lane = minOf(u, v)
                val patina = (x * 13 + z * 7 + x * z).mod(11)
                if (lane >= 4) {
                    if (lane == 6) continue
                    put(x, z, 1) { Blocks.MOSSY_COBBLESTONE }
                    put(x, z, 2) { Blocks.CHISELED_STONE_BRICKS }
                    if (radius == 5 || lane == 5) {
                        for (y in 3..5) put(x, z, y) {
                            when {
                                y == 4 && lane == 5 && radius == 6 -> Blocks.SEA_LANTERN
                                y == 4 -> Blocks.CHISELED_STONE_BRICKS
                                (patina + y) % 3 == 0 -> Blocks.MOSSY_STONE_BRICKS
                                else -> Blocks.TUFF_BRICKS
                            }
                        }
                    }
                }
                if (radius !in 4..6 || lane == 6) continue
                // Stepped corbels and a copper frieze, broken at the corners.
                if (lane >= 3) put(x, z, 6) { Blocks.CHISELED_STONE_BRICKS }
                if (lane >= 2) put(x, z, 7) { Blocks.MOSSY_STONE_BRICKS }
                if (radius == 5 || lane >= 3) put(x, z, 8) {
                    if (patina < 4) Blocks.MOSSY_COBBLESTONE else Blocks.STONE_BRICKS
                }
                if (radius == 5) put(x, z, 9) {
                    if (lane == 0) Blocks.CHISELED_STONE_BRICKS else Blocks.WAXED_OXIDIZED_CUT_COPPER
                }
                if (radius == 6 && lane < 3) put(x, z, 8) {
                    if (lane == 0) Blocks.SEA_LANTERN else Blocks.CHISELED_STONE_BRICKS
                }
                if (lane >= 4) {
                    if (radius != 5) put(x, z, 9) { Blocks.MOSS_BLOCK }
                    if (radius == 5) put(x, z, 10) { Blocks.CRACKED_STONE_BRICKS }
                    if (lane == 5) {
                        put(x, z, 11) { Blocks.SEA_LANTERN }
                        put(x, z, 12) { Blocks.WAXED_OXIDIZED_CUT_COPPER }
                    }
                } else if (lane == 0 && radius == 5) {
                    put(x, z, 10) { Blocks.WAXED_CUT_COPPER }
                } else if (radius == 4 && lane == 3 && patina < 6) {
                    put(x, z, 9) { Blocks.MOSS_BLOCK }
                }
            }
        }

        val CAMP = Landmark("survey_camp") {
            // A slumped canvas ridge tent, two guy posts and a cold fire pit.
            for (x in -3..1) for (z in -2..2) {
                val y = 3 - abs(z)
                if (x == -3 || x == 1 && z == 0) post(x, z, y) { Blocks.STRIPPED_SPRUCE_LOG }
                if (x != 1 || z != 2) put(x, z, y) {
                    if (x == -3 || z == 0) Blocks.BROWN_TERRACOTTA else Blocks.WHITE_TERRACOTTA
                }
            }
            for (z in listOf(-2, 2)) post(2, z, 1) { Blocks.OAK_LOG }
            put(4, 0, 1) { Blocks.BLACKSTONE }
            for (i in listOf(-1, 1)) {
                put(4, i, 1) { Blocks.COBBLESTONE_SLAB }
                put(4 + i, 0, 1) { Blocks.ANDESITE_SLAB }
            }
        }

        val FALLEN = Landmark("nurse_log") {
            for (x in -2..2) put(x, 0, 1, true) { Blocks.OAK_LOG }
            put(-2, 0, 2) { Blocks.MOSS_BLOCK }
            put(-2, -1, 1) { Blocks.ROOTED_DIRT }
            put(-1, 1, 1) { Blocks.MOSSY_COBBLESTONE_SLAB }
            put(1, -1, 1) { Blocks.OAK_WOOD }
            put(3, 1, 1) { Blocks.OAK_LOG }
        }

        val CAIRN = Landmark("waystone") {
            post(-1, 0, 2) { Blocks.MOSSY_COBBLESTONE }
            post(0, 0, 3) { Blocks.ANDESITE }
            put(0, 0, 4) { Blocks.CHISELED_STONE_BRICKS }
            put(0, 1, 1) { Blocks.COBBLESTONE_SLAB }
            put(1, 0, 1) { Blocks.MOSSY_COBBLESTONE }
            put(2, -1, 1) { Blocks.ANDESITE_SLAB }
        }

        val WRECK = Landmark("broken_keel", submerged = true) {
            // Deck is at sea level. One gunwale has collapsed below the water.
            for (x in -5..5) {
                val half = when (abs(x)) { 5 -> 0; 4 -> 1; else -> 2 }
                for (z in -half..half) {
                    val rim = abs(z) == half
                    val top = when {
                        x == -5 -> 3
                        x == 5 -> 2
                        z > 0 && x in -2..1 -> -1
                        rim -> 1 + (if (x < -2) 1 else 0)
                        else -> 0
                    }
                    for (y in -2 + abs(z) / 2..top) put(x, z, y, true) {
                        when {
                            rim && x % 3 == 0 -> Blocks.DARK_OAK_LOG
                            rim && y == top -> Blocks.STRIPPED_SPRUCE_LOG
                            rim || y < 0 -> Blocks.DARK_OAK_PLANKS
                            else -> Blocks.SPRUCE_PLANKS
                        }
                    }
                }
            }
            post(-2, 0, 7) { Blocks.SPRUCE_LOG }
            for (z in -2..2) put(-2, z, 5) { Blocks.SPRUCE_WOOD }
            for (z in listOf(-2, -1, 1, 2)) for (y in (if (z == 1 || z == -2) 3 else 4)..4)
                put(-2, z, y) { Blocks.WHITE_TERRACOTTA }
            post(3, 0, 2) { Blocks.STRIPPED_SPRUCE_LOG }
            for (x in 1..3) put(x, 1, 1, true) { Blocks.SPRUCE_LOG }
        }

        val REEF = Landmark("reef", submerged = true) {
            for (x in -2..2) for (z in -2..2) {
                if (x*x + z*z > 5 || x == 2 && z < 1) continue
                val top = if (x == z || x == -1 && z == 0) -1 else -2
                for (y in -3..top) put(x, z, y) {
                    when {
                        y != top -> Blocks.DEAD_BRAIN_CORAL_BLOCK
                        x < 0 -> Blocks.BRAIN_CORAL_BLOCK
                        z < 0 -> Blocks.TUBE_CORAL_BLOCK
                        x == z -> Blocks.HORN_CORAL_BLOCK
                        else -> Blocks.FIRE_CORAL_BLOCK
                    }
                }
            }
        }

        val SERAC = Landmark("serac") {
            for ((x, z, h) in listOf(Triple(-2, 1, 3), Triple(-1, 0, 6), Triple(0, 0, 8),
                Triple(0, 1, 4), Triple(1, 0, 5), Triple(1, -1, 6), Triple(2, -1, 3))) {
                for (y in 1..h) put(x, z, y) {
                    when {
                        y == h && h < 6 -> Blocks.SNOW_BLOCK
                        y + x <= h / 2 -> Blocks.BLUE_ICE
                        else -> Blocks.PACKED_ICE
                    }
                }
            }
        }

        val DRIFT = Landmark("glacial_erratic") {
            for (x in -2..2) for (z in -1..1) {
                val h = 3 - abs(x) - abs(z) + if (x == -1 && z != 1) 1 else 0
                if (h < 1) continue
                post(x, z, h) { if (x + z < 0) Blocks.ANDESITE else Blocks.COBBLED_DEEPSLATE }
                put(x, z, h + 1) { Blocks.SNOW_BLOCK }
            }
        }

        val CRAG = Landmark("nunatak") {
            // A dark fin breaking through the crown, with a cornice on the lee side.
            for ((x, h) in listOf(-3 to 2, -2 to 4, -1 to 5, 0 to 8, 1 to 6, 2 to 3, 3 to 1)) {
                val bend = if (x >= 2) 1 else 0
                for (z in -1..1) {
                    val cap = h - (if (z == 0) 0 else if (z == 1) 2 else 3)
                    for (y in 1..cap) put(x, z + bend, y) {
                        when {
                            y == cap -> Blocks.SNOW_BLOCK
                            z == 1 && y > 2 -> Blocks.PACKED_ICE
                            y + x < 3 -> Blocks.COBBLED_DEEPSLATE
                            else -> Blocks.ANDESITE
                        }
                    }
                }
            }
        }

        val RIBS = Landmark("fossil") {
            for (x in -4..4) put(x, 0, 1, true) { Blocks.BONE_BLOCK }
            for (x in -3..3 step 2) for (side in listOf(-1, 1)) {
                val height = 4 - abs(x) / 2 - if (x == 1 && side > 0) 2 else 0
                put(x, side, 1) { Blocks.BONE_BLOCK }
                post(x, 2 * side, height) { Blocks.BONE_BLOCK }
                if (height > 2) put(x, side, height) { Blocks.BONE_BLOCK }
            }
        }

        val ADIT = Landmark("collapsed_adit") {
            for (x in -4..4) for (z in -2..0) {
                val h = 5 - (abs(x) + z + 2) / 2
                for (y in 1..h) put(x, z, y) {
                    when {
                        z == 0 && abs(x) <= 1 && y < 4 -> Blocks.BLACKSTONE
                        y == 3 -> Blocks.BROWN_TERRACOTTA
                        y == h -> Blocks.ORANGE_TERRACOTTA
                        else -> Blocks.RED_SANDSTONE
                    }
                }
            }
            for (x in listOf(-2, 2)) post(x, 1, 3) { Blocks.DARK_OAK_LOG }
            for (x in -3..3) put(x, 1, 4, true) { Blocks.DARK_OAK_LOG }
            for (z in 1..5 step 2) for (x in -1..1) put(x, z, 1) { Blocks.SPRUCE_SLAB }
            post(3, 2, 2) { Blocks.RED_TERRACOTTA }
            put(2, 3, 1) { Blocks.CUT_RED_SANDSTONE_SLAB }
        }

        val ARCH = Landmark("wind_arch") {
            for (i in -4..4) {
                val rise = when (abs(i)) { 4 -> 3; 3 -> 5; 2 -> 6; else -> 7 }
                for (y in 1..rise) {
                    if (abs(i) <= 2 && y < 5 - abs(i) / 2) continue
                    put(i, 0, y) { if (y == 4) Blocks.WHITE_TERRACOTTA else Blocks.RED_SANDSTONE }
                    if (y < rise) put(i, -1, y) { if (y == 4) Blocks.WHITE_TERRACOTTA else Blocks.TERRACOTTA }
                }
                if (abs(i) >= 3) post(i, 1, rise - 2) { Blocks.ORANGE_TERRACOTTA }
            }
        }

        val TALUS = Landmark("talus") {
            post(-1, 0, 2) { Blocks.RED_SANDSTONE }
            post(0, 0, 2) { Blocks.TERRACOTTA }
            put(0, 0, 3) { Blocks.CUT_RED_SANDSTONE_SLAB }
            put(0, 1, 1) { Blocks.RED_SANDSTONE }
            put(1, 0, 1) { Blocks.CUT_RED_SANDSTONE_SLAB }
            put(-2, -1, 1) { Blocks.ORANGE_TERRACOTTA }
        }

        val IDOL = Landmark("stone_mask") {
            for (x in -2..2) for (z in -1..1) {
                val h = if (abs(x) == 2) 4 else 6
                for (y in 1..h) put(x, z, y) {
                    when {
                        y == h && x <= 0 -> Blocks.MOSS_BLOCK
                        z == 1 && y == 4 && abs(x) == 1 -> Blocks.POLISHED_BLACKSTONE
                        y == 2 && z == 1 && abs(x) <= 1 -> Blocks.CRACKED_STONE_BRICKS
                        y == 5 || y == 1 -> Blocks.CHISELED_STONE_BRICKS
                        (x + y + z).mod(4) == 0 -> Blocks.TUFF_BRICKS
                        else -> Blocks.MOSSY_STONE_BRICKS
                    }
                }
            }
            for (x in -1..1) put(x, 2, 5) { Blocks.STONE_BRICK_SLAB }
            post(0, 2, 4) { Blocks.POLISHED_TUFF }
            put(-2, 1, 5) { Blocks.JUNGLE_WOOD }
            post(-2, 2, 3) { Blocks.JUNGLE_WOOD }
            put(-1, 2, 1) { Blocks.MOSS_BLOCK }
            put(-3, 2, 1) { Blocks.MOSSY_COBBLESTONE }
        }

        val COLONNADE = Landmark("sunken_portico") {
            for ((x, h) in listOf(-4 to 2, -1 to 5, 2 to 5, 5 to 3)) {
                post(x, 0, h) { Blocks.MOSSY_STONE_BRICKS }
                put(x, 0, h) { Blocks.CHISELED_STONE_BRICKS }
                put(x, 1, 1) { Blocks.MOSSY_COBBLESTONE_SLAB }
                put(x, -1, 1) { Blocks.CRACKED_STONE_BRICKS }
            }
            for (x in -2..3) put(x, 0, 6) { if (x % 2 == 0) Blocks.MOSS_BLOCK else Blocks.TUFF_BRICKS }
            put(3, 1, 1) { Blocks.MOSSY_STONE_BRICKS }
            put(4, 1, 1) { Blocks.CHISELED_STONE_BRICKS }
        }
    }
}
