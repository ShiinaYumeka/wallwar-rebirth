package shina.wallwarRebirth.building

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import shina.wallwarRebirth.contract.WallwarTeams

internal object BuildingTeamColors {
    private class Palette(material: String) {
        val blocks: Map<DyeColor, Block> = DyeColor.entries.associateWith {
            BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("${it.serializedName}_$material"))
        }
        val white: Block get() = blocks.getValue(DyeColor.WHITE)
    }

    // These white materials in structure palettes are reserved for team accents.
    private val palettes by lazy {
        listOf("concrete", "terracotta", "wool", "stained_glass", "stained_glass_pane", "glazed_terracotta")
            .map(::Palette).associateBy(Palette::white)
    }

    fun isMarker(state: BlockState): Boolean = state.block in palettes

    fun apply(state: BlockState, color: DyeColor): BlockState =
        palettes[state.block]?.blocks?.getValue(color)?.withPropertiesOf(state) ?: state

    fun dye(level: ServerLevel, team: String): DyeColor =
        WallwarTeams.dye(team, level.server.scoreboard.getPlayerTeam(team)?.color)
}
