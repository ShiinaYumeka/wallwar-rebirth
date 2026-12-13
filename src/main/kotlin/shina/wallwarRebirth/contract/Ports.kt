package shina.wallwarRebirth.contract

/** Assembled from [shina.wallwarRebirth.WallwarRebirth.onInitialize]. */
object Ports {
    lateinit var match: MatchPort
    lateinit var buildings: BuildingQuery
    lateinit var summons: SummonPort
    lateinit var teams: Teams
    internal lateinit var gameplayEvents: GameplayEvents
    lateinit var buildingRules: BuildingRules
}
