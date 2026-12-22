package shina.wallwarRebirth.world.maps

import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.ArenaLayout
import shina.wallwarRebirth.world.ArenaTheme
import shina.wallwarRebirth.world.ArenaOres
import net.minecraft.server.level.ServerLevel

internal object PlainsMap {
    fun layout(size: Int, level: ServerLevel? = null, decorated: Boolean = true) = ArenaLayout(size, ArenaTheme.PLAINS, decorated).apply {
        val b = min + 1 + MatchRules.BASE_INSET
        base = surface(b, b).above()
        reactor = surface(b, -1 - b).above()
        prepare(level)
        ArenaOres.pile(this, b + 11, b, 32)
        ArenaOres.pile(this, b, b + 11, 32)
        ArenaOres.pile(this, b, -1, 48)
        ArenaOres.pile(this, -1, b, 48)
        ArenaOres.pile(this, b + 10, -1 - b - 10, MatchRules.CORNER_ORE_COLUMNS, deep = true)
        val split = size / 9 + 1
        for (x in -3..-1) for (z in -split..split) reserve(surface(x, z))
        ArenaOres.pile(this, -split, -split, MatchRules.CENTER_ORE_COLUMNS / 2, deep = true, center = true)
        ArenaOres.scatter(this)
        if (decorated) scenery.plan(this)
    }
}
