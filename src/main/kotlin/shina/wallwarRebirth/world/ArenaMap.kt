package shina.wallwarRebirth.world

import net.minecraft.core.BlockPos
import net.minecraft.world.item.Item
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Items
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.maps.CoralIslandsMap
import shina.wallwarRebirth.world.maps.PlainsMap
import shina.wallwarRebirth.world.maps.FrozenHighlandsMap
import shina.wallwarRebirth.world.maps.CanyonFortressMap
import shina.wallwarRebirth.world.maps.MossyRuinsMap

internal data class ArenaMapSpec(
    val id: String, val name: String, val icon: Item, val subtitle: String,
    val description: List<String>, private val factory: (Int, ServerLevel?, Boolean) -> ArenaLayout,
) {
    fun layout(size: Int, level: ServerLevel?, decorated: Boolean = true) = factory(size, level, decorated)
}

internal object ArenaMaps {
    const val RANDOM_ID = "random"
    const val PLAINS_ID = "plains"
    const val CORAL_ID = "coral_islands"
    const val FROZEN_ID = "frozen_highlands"
    const val CANYON_ID = "canyon_fortress"
    const val RUINS_ID = "mossy_ruins"
    val maps = listOf(
        ArenaMapSpec(PLAINS_ID, "起伏平原", Items.GRASS_BLOCK, "对角开局 · 开阔缓坡 · 中央富矿",
            listOf("平原 · 固定对称矿脉", "沿两翼抢占反应堆，向中央争夺富矿"), PlainsMap::layout),
        ArenaMapSpec(CORAL_ID, "珊瑚群岛", Items.BRAIN_CORAL_BLOCK, "深水隔断 · 双矿环线 · 反应堆桥需先修复",
            listOf("暖水海洋 · 九岛十二桥", "宽桥可建造，短桥可修复", "无职业村民可消耗自身修复断桥"), CoralIslandsMap::layout),
        ArenaMapSpec(FROZEN_ID, "冰封高地", Items.BLUE_ICE, "山脚蓝冰 · 双层盘山雪山 · 反侧破冰登顶",
            listOf("高耸双层雪山 · 山脚环绕蓝冰快道", "两条盘山路登临山腰，绕至另一侧破冰墙抢峰顶大矿", "外围雪原对称布局基地与两翼反应堆"),
            { size, _, decorated -> FrozenHighlandsMap.layout(size, decorated) }),
        ArenaMapSpec(CANYON_ID, "裂谷要塞", Items.RED_SANDSTONE, "弯曲大裂谷 · 谷底反应堆 · 四角深矿高台",
            listOf("红砂岩裂谷 · 东西左右对峙", "四角高台藏深矿，反应堆坐落两端谷底", "凿开主桥崩岩或修通中桥发起总攻"),
            { size, _, decorated -> CanyonFortressMap.layout(size, decorated) }),
        ArenaMapSpec(RUINS_ID, "苔石遗迹", Items.MOSSY_STONE_BRICKS, "苔石古城 · 宽街暗院 · 中心四矿神庙环",
            listOf("对角古城遗迹 · 窄林隔断与宽阔主街", "中央神庙四面通行，东西路口争夺深矿", "击破内外腐木栅栏，争夺隐藏矿院深矿"),
            { size, _, decorated -> MossyRuinsMap.layout(size, decorated) }),
    )

    fun find(id: String) = maps.find { it.id == id }
    fun active() = find(Match.activeMapId) ?: maps.first()
    fun draw() = find(Match.selectedMapId) ?: maps.random()
}

internal enum class ArenaTheme { PLAINS, CORAL_ISLANDS, FROZEN_HIGHLANDS, CANYON_FORTRESS, MOSSY_RUINS }

internal class ArenaLayout(
    val size: Int,
    val theme: ArenaTheme,
    val decorated: Boolean = true,
    val gated: Boolean = false,
    val temple: Boolean = false,
) {
    val scenery = ArenaScenery()
    val decorations = if (gated) ArenaDecorations() else null

    // Use the original terrain columns, never a tower's height or player scaffolding.
    fun canExtend(source: BlockPos, target: BlockPos): Boolean =
        !gated || requireNotNull(terrainRoutes).within(source, target, MatchRules.BUILDING_ROUTE_LIMIT)

    fun crossesSummit(origin: BlockPos, cells: Set<BlockPos>): Boolean {
        if (!gated || theme != ArenaTheme.FROZEN_HIGHLANDS) return false
        // A one-step transition on the open ramp is a valid foundation.
        // Never let a wide footprint straddle the unconnected cliff instead.
        val floor = surface(origin.x, origin.z).y
        return cells.any {
            val y = surface(it.x, it.z).y
            (floor >= 77) != (y >= 77) && kotlin.math.abs(floor - y) > 1
        }
    }

    val ocean get() = theme == ArenaTheme.CORAL_ISLANDS
    val canyon get() = theme == ArenaTheme.CANYON_FORTRESS
    // Shared by repeated matches of the same map, independent of server seed and draw order.
    val seed = when (theme) {
        ArenaTheme.CORAL_ISLANDS -> 0x43_4F_52_41_4CL
        ArenaTheme.PLAINS -> 0x50_4C_41_49_4EL
        ArenaTheme.FROZEN_HIGHLANDS -> 0x46_52_4F_53_54L
        ArenaTheme.CANYON_FORTRESS -> 0x43_41_4E_59_4FL
        ArenaTheme.MOSSY_RUINS -> 0x4D_4F_53_53L
    }
    val min = -size / 2
    val max = -min - 1
    private val land = IntArray(size * size) {
        when {
            ocean -> 0
            canyon && it / size >= size / 2 -> 2
            else -> 1
        }
    }
    val bed = when (theme) {
        ArenaTheme.CORAL_ISLANDS -> MatchRules.CORAL_SEA_LEVEL - MatchRules.CORAL_WATER_DEPTH
        ArenaTheme.CANYON_FORTRESS -> CanyonFortressMap.FLOOR
        else -> 60
    }
    private val heights = IntArray(size * size) { if (ocean) MatchRules.CORAL_SEA_LEVEL + 1 else 65 }
    lateinit var base: BlockPos
    lateinit var reactor: BlockPos
    val bridges = mutableListOf<BridgeSpan>()
    val fixedBridges = mutableListOf<BridgeSpan>()
    private val fixedDeck = hashMapOf<BlockPos, BridgeSpan>()
    fun fixedAt(p: BlockPos) = fixedDeck[p.atY(0)]
    val ores = linkedMapOf<BlockPos, Boolean>()
    val scatterSeeds = mutableListOf<BlockPos>()
    val scatter = linkedMapOf<BlockPos, Boolean>() // true for iron, false for copper
    private val clear = BooleanArray(size * size)
    fun reserve(p: BlockPos) {
        clear[index(p.x, p.z)] = true
        clear[index(-1 - p.x, -1 - p.z)] = true
    }
    fun reserved(p: BlockPos) = clear[index(p.x, p.z)]
    private val forbidden = BooleanArray(size * size)
    private val protectedBlocks = hashSetOf<BlockPos>()
    val barriers = mutableListOf<BarrierSpan>()
    private val closed = hashSetOf<BlockPos>()
    val paths = hashSetOf<BlockPos>()
    fun path(p: BlockPos) {
        paths += p
        paths += mirror(p)
        reserve(p)
    }
    val crossings = mutableListOf<Crossing>()
    val city = if (theme == ArenaTheme.MOSSY_RUINS) CityGrid(size) else null
    val terrainRoutes = if (city != null || canyon || theme == ArenaTheme.FROZEN_HIGHLANDS) TerrainRoutes(this) else null
    fun blocked(p: BlockPos) = p.atY(0) in closed
    val walls = linkedSetOf<BlockPos>()
    val wallHeight = hashMapOf<BlockPos, Int>()

    fun forbidBuild(x: Int, z: Int) {
        forbidden[index(x, z)] = true
        forbidden[index(-1 - x, -1 - z)] = true
        reserve(surface(x, z))
    }

    fun indestructible(x: Int, z: Int, yRange: IntRange) {
        for (y in yRange) {
            val p = BlockPos(x, y, z)
            protectedBlocks.add(p)
            protectedBlocks.add(mirror(p))
        }
    }

    // Deposits replace surface blocks and must remain harvestable on protected terrain.
    fun protected(p: BlockPos) = p in protectedBlocks && p !in ores && p !in scatter
    fun isBuildForbidden(p: BlockPos) =
        (island(p.x, p.z) == 0 && fixedAt(p) == null) || forbidden[index(p.x, p.z)] ||
        blocked(p) || (canyon && heights[index(p.x, p.z)] < CanyonFortressMap.LAND && p.y <= CanyonFortressMap.LAND)

    fun barrierPair(id: String, names: Pair<String, String>, blocks: List<BlockPos>, style: BarrierStyle) {
        for ((key, name, parts) in listOf(Triple(id, names.first, blocks),
            Triple(id + "_opposite", names.second, blocks.map(::mirror)))) {
            val top = parts.maxOf { it.y }
            val label = parts[parts.size / 2].atY(top + 1)
            // Old saves keep their original gate geometry and durability.
            val hp = when {
                gated -> style.hp
                style == BarrierStyle.ICE -> 50
                style == BarrierStyle.FENCE -> 40
                else -> style.hp
            }
            barriers += BarrierSpan(key, name, parts, hp, label, style)
            for (p in parts) {
                reserve(p)
                closed.add(p.atY(0))
            }
        }
    }

    fun open(span: BarrierSpan) {
        terrainRoutes?.invalidate()
        for (p in span.blocks) closed.remove(p.atY(0))
    }

    fun prepare(level: ServerLevel? = null) {
        for (span in bridges) {
            for (p in span.deck) forbidden[index(p.x, p.z)] = true
        }
        for (span in fixedBridges) for (p in span.deck) {
            fixedDeck[p.atY(0)] = span
            indestructible(p.x, p.z, bed..p.y)
        }
        for (span in bridges + fixedBridges) for (lane in span.landingLanes) for (step in 0..4) {
            reserve(span.at(-step, lane))
            reserve(span.at(span.length + 1 + step, lane))
        }
        for (p in listOf(base, reactor)) {
            val r = if (p == base) 5 else 4
            for (a in -r..r) for (b in -r..r) reserve(p.offset(a, 0, b))
        }
        // Keep the rear build area clear on west/east starts.
        if (canyon) {
            for (x in -10..-4) for (z in -11..11) reserve(base.offset(x, 0, z))
        } else reserve(base.offset(-6, 0, -6))
        if (ocean) {
            for (a in -13..-7) for (b in 5..11) reserve(base.offset(a, 0, b))
            for (a in 1..11) for (b in 7..15) reserve(base.offset(a, 0, b))
        }
        if (ocean || theme == ArenaTheme.PLAINS) {
            ArenaRelief.shape(this, level)
            base = surface(base.x, base.z)
            reactor = surface(reactor.x, reactor.z)
        }
        base = base.above()
        reactor = reactor.above()
    }
    fun mirror(p: BlockPos) = BlockPos(-1 - p.x, p.y, -1 - p.z)
    private fun index(x: Int, z: Int) = (x - min) * size + z - min
    fun island(x: Int, z: Int) = if (x in min..max && z in min..max) land[index(x, z)] else 0
    fun surface(x: Int, z: Int) = BlockPos(x, heights[index(x, z)], z)
    fun height(x: Int, z: Int, y: Int) { heights[index(x, z)] = y }

    fun mark(x: Int, z: Int, id: Int) {
        val edge = MatchRules.BUILDING_BORDER_CLEARANCE + 2
        check(x in min + edge..max - edge && z in min + edge..max - edge)
        check(island(x, z) == 0 || island(x, z) == id)
        land[index(x, z)] = id
    }
}

internal enum class CityCell { COURT, STREET, ALLEY, PLAZA, POCKET, GATE, GROVE, WALL, POOL }

internal class CityGrid(private val size: Int) {
    private val tiles = Array(size * size) { CityCell.COURT }
    private fun index(x: Int, z: Int) = (x + size / 2) * size + z + size / 2
    operator fun get(x: Int, z: Int) = tiles[index(x, z)]
    operator fun get(p: BlockPos) = get(p.x, p.z)
    operator fun set(x: Int, z: Int, tile: CityCell) {
        val i = index(x, z)
        tiles[i] = tile
        tiles[tiles.lastIndex - i] = tile
    }
}

internal data class Crossing(val center: Int, val z: Int, val barrierId: String? = null, val main: Boolean = true) {
    val rows = when {
        main -> z - 3..z + 3
        z < 0 -> z - 2..z + 1
        else -> z - 1..z + 2
    }
    val span = center - 6 until center + 6
    fun pier(x: Int) = x == span.first || x == span.last
}

internal class BridgeSpan(val id: String, val name: String, val from: BlockPos, val to: BlockPos, val startsBroken: Boolean = false,
                          val halfWidth: Int = 2) {
    val lanes = -halfWidth..halfWidth
    val landingLanes = -halfWidth - 1..halfWidth + 1
    val dx = (to.x - from.x).coerceIn(-1, 1)
    val dz = (to.z - from.z).coerceIn(-1, 1)
    val length = from.distManhattan(to) - 1
    fun at(step: Int, lane: Int = 0) = from.offset(dx * step - dz * lane, 0, dz * step + dx * lane)
    val deck = (1..length).flatMap { step -> lanes.map { at(step, it) } }
    val heads = listOf(from, to)
}
