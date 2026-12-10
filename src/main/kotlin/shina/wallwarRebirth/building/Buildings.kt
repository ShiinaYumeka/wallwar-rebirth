package shina.wallwarRebirth.building

import net.minecraft.tags.ItemTags
import net.minecraft.world.item.Items
import shina.wallwarRebirth.WallwarMod
import shina.wallwarRebirth.rules.MatchRules
import kotlin.math.ceil
import kotlin.math.floor

object Buildings {
    val BASE = BuildingDefinition(
        id = "base",
        displayName = "基地",
        category = BuildingCategory.CORE,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/base/level_$level") },
        upgrades = listOf(
            UpgradeCost(
                2,
                listOf(
                    ItemAmount(Items.COPPER_INGOT, MatchRules.BASE_UPGRADE_2_COPPER, "铜锭"),
                    ItemAmount(Items.IRON_INGOT, MatchRules.BASE_UPGRADE_2_IRON, "铁锭"),
                ),
            ),
            UpgradeCost(
                3,
                listOf(
                    ItemAmount(Items.IRON_INGOT, MatchRules.BASE_UPGRADE_3_IRON, "铁锭"),
                    ItemAmount(Items.COPPER_INGOT, MatchRules.BASE_UPGRADE_3_COPPER, "铜锭"),
                ),
            ),
        ),
        production = listOf(
            ProductionRule(
                1,
                MatchRules.BASE_IRON_TICKS,
                listOf(
                    ItemAmount(Items.IRON_INGOT, MatchRules.BASE_IRON_COUNT, "铁锭"),
                    ItemAmount(Items.COPPER_INGOT, MatchRules.BASE_COPPER_COUNT, "铜锭"),
                ),
            ),
            ProductionRule(
                1,
                MatchRules.BASE_REDSTONE_TICKS,
                listOf(
                    ItemAmount(Items.REDSTONE, MatchRules.BASE_REDSTONE_COUNT, "红石"),
                    ItemAmount(Items.LAPIS_LAZULI, MatchRules.BASE_LAPIS_COUNT, "青金石"),
                ),
            ),
            ProductionRule(
                3,
                MatchRules.BASE_DIAMOND_TICKS,
                listOf(ItemAmount(Items.DIAMOND, MatchRules.BASE_DIAMOND_COUNT, "钻石")),
                chancePercent = MatchRules.BASE_DIAMOND_PERCENT,
            ),
        ),
        healthByLevel = List(3) { MatchRules.BASE_HEALTH },
        icon = Items.BEACON,
        summary = "生产矿物并存入团队仓库",
        acceptsModules = true,
        acceptsDiffusion = true,
    )

    val WALL = BuildingDefinition(
        purchaseCosts = listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.WALL_PRICE_COPPER, "铜锭")),
        id = "wall",
        displayName = "城墙",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/wall/level_$level") },
        upgrades = listOf(
            UpgradeCost(2, listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.WALL_UPGRADE_2_COPPER, "铜锭"))),
            UpgradeCost(3, listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.WALL_UPGRADE_3_COPPER, "铜锭"))),
        ),
        production = emptyList(),
        healthByLevel = MatchRules.WALL_HEALTH,
        icon = Items.STONE_BRICKS,
        summary = "阻挡敌人，蜘蛛会绕过",
        footprint = Footprint.WALL_9,
        acceptsModules = true,
        acceptsDiffusion = true,
        defensive = true,
    )

    val TOWER = BuildingDefinition(
        purchaseCosts = listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.TOWER_PRICE_COPPER, "铜锭")),
        id = "tower",
        displayName = "弩架",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/tower/level_$level") },
        upgrades = listOf(
            UpgradeCost(2, listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.TOWER_UPGRADE_2_COPPER, "铜锭"))),
            UpgradeCost(3, listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.TOWER_UPGRADE_3_COPPER, "铜锭"))),
        ),
        production = emptyList(),
        healthByLevel = MatchRules.TOWER_HEALTH,
        icon = Items.CROSSBOW,
        summary = "向射程内的敌人射箭",
        footprint = Footprint.SQUARE_1,
        details = listOf(
            LevelNote(1, towerNote(0)),
            LevelNote(2, towerNote(1)),
            LevelNote(3, towerNote(2)),
        ),
        acceptsModules = true,
        acceptsDiffusion = true,
        defensive = true,
    )

    val TESLA = BuildingDefinition(
        purchaseCosts = listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.TESLA_PRICE_COPPER, "铜锭")),
        id = "tesla",
        displayName = "特斯拉塔",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { _ -> WallwarMod.idOf("building/tesla/level_1") },
        upgrades = listOf(
            UpgradeCost(2, listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.TESLA_UPGRADE_2_COPPER, "铜锭"))),
            UpgradeCost(3, listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.TESLA_UPGRADE_3_COPPER, "铜锭"))),
        ),
        production = emptyList(),
        healthByLevel = MatchRules.TESLA_HEALTH,
        icon = Items.LIGHTNING_ROD,
        summary = "电击敌人并留下蓄风",
        footprint = Footprint.SQUARE_3,
        details = listOf(
            LevelNote(1, teslaNote(0)),
            LevelNote(2, teslaNote(1)),
            LevelNote(3, teslaNote(2)),
        ),
        acceptsModules = true,
        acceptsDiffusion = true,
        defensive = true,
    )

    val BARRACKS = BuildingDefinition(
        purchaseCosts = listOf(ItemAmount(Items.IRON_INGOT, MatchRules.BARRACKS_PRICE_IRON, "铁锭")),
        id = "barracks",
        displayName = "兵营",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/barracks/level_$level") },
        upgrades = listOf(
            UpgradeCost(2, listOf(ItemAmount(Items.IRON_INGOT, MatchRules.BARRACKS_UPGRADE_2_IRON, "铁锭"))),
            UpgradeCost(
                3,
                listOf(
                    ItemAmount(Items.IRON_INGOT, MatchRules.BARRACKS_UPGRADE_3_IRON, "铁锭"),
                    ItemAmount(Items.DIAMOND, MatchRules.BARRACKS_UPGRADE_3_DIAMOND, "钻石"),
                ),
            ),
        ),
        production = emptyList(),
        healthByLevel = MatchRules.BARRACKS_HEALTH,
        icon = Items.CRAFTER,
        summary = "消耗资源生产唤灵",
        details = listOf(
            LevelNote(
                1,
                "解锁僵尸、蜘蛛和骷髅",
            ),
            LevelNote(2, "解锁尸壳、重甲尸壳、苦力怕、僵尸战士"),
            LevelNote(2, "解锁骷髅死士、矿工僵尸和村民"),
            LevelNote(3, "解锁高压苦力怕和铁傀儡"),
        ),
        acceptsModules = true,
        acceptsDiffusion = true,
    )

    val CANNON = BuildingDefinition(
        purchaseCosts = listOf(
            ItemAmount(Items.COPPER_INGOT, MatchRules.CANNON_PRICE_COPPER, "铜锭"),
        ),
        id = "cannon",
        displayName = "炮台",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/cannon/level_$level") },
        upgrades = listOf(
            UpgradeCost(2, listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.CANNON_UPGRADE_2_COPPER, "铜锭"))),
            UpgradeCost(3, listOf(ItemAmount(Items.COPPER_INGOT, MatchRules.CANNON_UPGRADE_3_COPPER, "铜锭"))),
        ),
        production = emptyList(),
        healthByLevel = MatchRules.CANNON_HEALTH,
        icon = Items.DISPENSER,
        summary = "向敌人或建筑发射 TNT",
        footprint = Footprint.SQUARE_1,
        details = listOf(
            LevelNote(1, cannonNote(0)),
            LevelNote(2, cannonNote(1)),
            LevelNote(3, cannonNote(2)),
        ),
        acceptsModules = true,
        acceptsDiffusion = true,
        defensive = true,
    )

    val RELAY = BuildingDefinition(
        purchaseCosts = listOf(
            ItemAmount(Items.IRON_INGOT, MatchRules.RELAY_PRICE_IRON, "铁锭"),
            ItemAmount(Items.COPPER_INGOT, MatchRules.RELAY_PRICE_COPPER, "铜锭"),
        ),
        id = "relay",
        displayName = "传输装置",
        category = BuildingCategory.NORMAL,
        maxLevel = 1,
        structure = { _ -> WallwarMod.idOf("building/relay/level_1") },
        upgrades = emptyList(),
        production = emptyList(),
        healthByLevel = listOf(MatchRules.RELAY_HEALTH),
        icon = Items.HOPPER,
        summary = "为矿工提供交矿点",
        footprint = Footprint.SQUARE_3,
    )

    val FARMLAND = BuildingDefinition(
        purchaseCosts = listOf(
            ItemAmount(Items.IRON_INGOT, MatchRules.FARMLAND_PRICE_IRON, "铁锭"),
            ItemAmount(Items.COPPER_INGOT, MatchRules.FARMLAND_PRICE_COPPER, "铜锭"),
        ),
        id = "farmland",
        displayName = "农田",
        category = BuildingCategory.NORMAL,
        maxLevel = MatchRules.FARMLAND_GROWTH_SECONDS.size,
        structure = { level -> WallwarMod.idOf("building/farmland/level_$level") },
        upgrades = listOf(
            UpgradeCost(2, listOf(ItemAmount(Items.OAK_LOG, MatchRules.FARMLAND_UPGRADE_TWO_LOGS, "原木", ItemTags.LOGS))),
            UpgradeCost(3, listOf(ItemAmount(Items.OAK_LOG, MatchRules.FARMLAND_UPGRADE_THREE_LOGS, "原木", ItemTags.LOGS))),
        ),
        production = emptyList(),
        healthByLevel = List(MatchRules.FARMLAND_GROWTH_SECONDS.size) { MatchRules.FARMLAND_HEALTH },
        icon = Items.COMPOSTER,
        summary = "放置时生成一名农民，种植并收获小麦",
        details = MatchRules.FARMLAND_GROWTH_SECONDS.mapIndexed { index, seconds ->
            LevelNote(index + 1, "小麦每 $seconds 秒生长 1 个阶段。")
        },
        realWorldParts = true,
    )

    val WORKSHOP = BuildingDefinition(
        purchaseCosts = listOf(
            ItemAmount(Items.DIAMOND, MatchRules.WORKSHOP_PRICE_DIAMOND, "钻石"),
            ItemAmount(Items.LAPIS_LAZULI, MatchRules.WORKSHOP_PRICE_LAPIS, "青金石"),
        ),
        id = "workshop",
        displayName = "晶核工坊",
        category = BuildingCategory.NORMAL,
        maxLevel = 1,
        structure = { _ -> WallwarMod.idOf("building/workshop/level_1") },
        upgrades = emptyList(),
        production = emptyList(),
        healthByLevel = listOf(MatchRules.WORKSHOP_HEALTH),
        icon = Items.BLAST_FURNACE,
        summary = "解锁高级建筑，提高基地出钻概率",
        footprint = Footprint.SQUARE_9,
        coverBelowLayers = 2,
        realWorldParts = true,
    )

    private val crystalFurnaceCosts = listOf(
        ItemAmount(Items.IRON_INGOT, MatchRules.CRYSTAL_FURNACE_COST_PER_METAL, "铁锭"),
        ItemAmount(Items.COPPER_INGOT, MatchRules.CRYSTAL_FURNACE_COST_PER_METAL, "铜锭"),
    )

    val CRYSTAL_FURNACE = BuildingDefinition(
        purchaseCosts = crystalFurnaceCosts,
        id = "crystal_furnace",
        displayName = "晶化反应炉",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/crystal_furnace/level_$level") },
        upgrades = listOf(
            UpgradeCost(2, crystalFurnaceCosts),
            UpgradeCost(3, crystalFurnaceCosts),
        ),
        production = emptyList(),
        healthByLevel = List(3) { MatchRules.CRYSTAL_FURNACE_HEALTH },
        icon = Items.FURNACE,
        summary = "消耗铜锭与铁锭，转化为红石、青金石和钻石",
        details = listOf(
            LevelNote(1, furnaceNote(0)),
            LevelNote(2, furnaceNote(1)),
            LevelNote(3, furnaceNote(2)),
        ),
        coverBelowLayers = 3,
        requiresWorkshop = true,
        teamUnique = true,
        realWorldParts = true,
    )

    val GUIDED_CANNON = BuildingDefinition(
        purchaseCosts = listOf(
            ItemAmount(Items.COPPER_INGOT, MatchRules.GUIDED_CANNON_PRICE_COPPER, "铜锭"),
            ItemAmount(Items.IRON_INGOT, MatchRules.GUIDED_CANNON_PRICE_IRON, "铁锭"),
            ItemAmount(Items.DIAMOND, MatchRules.GUIDED_CANNON_PRICE_DIAMOND, "钻石"),
        ),
        id = "guided_cannon",
        displayName = "晶核制导炮",
        category = BuildingCategory.SUPERWEAPON,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/guided_cannon/level_$level") },
        upgrades = listOf(
            UpgradeCost(
                2,
                listOf(
                    ItemAmount(Items.DIAMOND, MatchRules.SUPER_WEAPON_UPGRADE_DIAMOND, "钻石"),
                ),
            ),
            UpgradeCost(
                3,
                listOf(
                    ItemAmount(Items.DIAMOND, MatchRules.SUPER_WEAPON_UPGRADE_DIAMOND, "钻石"),
                ),
            ),
        ),
        production = emptyList(),
        healthByLevel = List(3) { MatchRules.GUIDED_CANNON_HEALTH },
        icon = Items.TNT,
        summary = "确认选点后远程轰击",
        footprint = Footprint.SQUARE_9,
        details = listOf(
            LevelNote(1, guidedNote(0)),
            LevelNote(2, guidedNote(1)),
            LevelNote(3, guidedNote(2)),
        ),
        coverBelowLayers = 3,
        requiresWorkshop = true,
        teamUnique = true,
        realWorldParts = true,
    )

    val TELEPORT_SPIRE = BuildingDefinition(
        purchaseCosts = GUIDED_CANNON.purchaseCosts,
        id = "teleport_spire",
        displayName = "传送尖塔",
        category = BuildingCategory.SUPERWEAPON,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/teleport_spire/level_$level") },
        upgrades = GUIDED_CANNON.upgrades,
        production = emptyList(),
        healthByLevel = List(3) { MatchRules.TELEPORT_SPIRE_HEALTH },
        icon = Items.AMETHYST_SHARD,
        summary = "将使用者和跟随的唤灵传送至安全落点",
        footprint = Footprint.SQUARE_9,
        details = listOf(
            LevelNote(1, spireNote(0)),
            LevelNote(2, spireNote(1)),
            LevelNote(3, spireNote(2)),
        ),
        coverBelowLayers = 3,
        requiresWorkshop = true,
        teamUnique = true,
        realWorldParts = true,
    )

    val QUAKE = BuildingDefinition(
        purchaseCosts = listOf(ItemAmount(Items.DIAMOND, MatchRules.QUAKE_PRICE_DIAMOND, "钻石")),
        id = "quake",
        displayName = "晶震装置",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/quake/level_$level") },
        upgrades = listOf(
            UpgradeCost(2, listOf(ItemAmount(Items.DIAMOND, MatchRules.QUAKE_UPGRADE_DIAMOND, "钻石"))),
            UpgradeCost(3, listOf(ItemAmount(Items.DIAMOND, MatchRules.QUAKE_UPGRADE_DIAMOND, "钻石"))),
        ),
        production = emptyList(),
        healthByLevel = MatchRules.QUAKE_HEALTH,
        icon = Items.LODESTONE,
        summary = "震击敌人，给唤灵叠加易伤",
        footprint = Footprint.SQUARE_5,
        details = listOf(
            LevelNote(1, quakeNote(0)),
            LevelNote(2, quakeNote(1)),
            LevelNote(3, quakeNote(2)),
        ),
        acceptsModules = true,
        acceptsDiffusion = true,
        defensive = true,
        coverBelowLayers = 1,
        requiresWorkshop = true,
        realWorldParts = true,
    )

    val PILLAGER = BuildingDefinition(
        purchaseCosts = listOf(ItemAmount(Items.IRON_INGOT, MatchRules.PILLAGER_TOWER_PRICE_IRON, "铁锭")),
        id = "pillager",
        displayName = "掠夺者哨塔",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/pillager/level_$level") },
        upgrades = listOf(
            UpgradeCost(2, listOf(ItemAmount(Items.IRON_INGOT, MatchRules.PILLAGER_TOWER_UPGRADE_2_IRON, "铁锭"))),
            UpgradeCost(
                3,
                listOf(
                    ItemAmount(Items.IRON_INGOT, MatchRules.PILLAGER_TOWER_UPGRADE_3_IRON, "铁锭"),
                    ItemAmount(Items.DIAMOND, MatchRules.PILLAGER_TOWER_UPGRADE_3_DIAMOND, "钻石"),
                ),
            ),
        ),
        production = emptyList(),
        healthByLevel = MatchRules.PILLAGER_TOWER_HEALTH,
        icon = Items.WHITE_BANNER,
        summary = "生产掠夺者系唤灵，可切换掠夺与固守",
        details = listOf(
            LevelNote(
                1,
                "解锁掠夺者",
            ),
            LevelNote(2, "产出速度加快 50%，间隔变为原来的 2/3"),
            LevelNote(3, "产出速度加快 100%，间隔变为原来的一半"),
        ),
        acceptsModules = true,
        acceptsDiffusion = true,
    )

    val MINERAL_REACTOR = BuildingDefinition(
        id = "mineral_reactor",
        displayName = "矿物反应堆",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { _ -> WallwarMod.idOf("building/mineral_reactor/level_3") },
        upgrades = emptyList(),
        production = BASE.production.map { it.copy(everyTicks = MatchRules.MINERAL_REACTOR_PRODUCTION_TICKS) },
        healthByLevel = List(3) { MatchRules.MINERAL_REACTOR_HEALTH },
        icon = Items.FURNACE,
        summary = "占领后为本队生产资源",
        footprint = Footprint.SQUARE_5,
        acceptsModules = true,
        acceptsDiffusion = false,
        coverBelowLayers = 2,
        realWorldParts = true,
        neutral = true,
    )

    val LIBRARY = BuildingDefinition(
        purchaseCosts = listOf(ItemAmount(Items.WHEAT, MatchRules.LIBRARY_PRICE_WHEAT, "小麦")),
        id = "library",
        displayName = "大图书馆",
        category = BuildingCategory.NORMAL,
        maxLevel = 1,
        structure = { _ -> WallwarMod.idOf("building/library/level_1") },
        upgrades = emptyList(),
        production = emptyList(),
        healthByLevel = listOf(MatchRules.LIBRARY_HEALTH),
        icon = Items.LECTERN,
        summary = "召集图书管理员巡逻写书并搬运书架升级附魔台",
        details = listOf(
            LevelNote(1, "每队限 1 座，不能升级\n批量写书，每本耗小麦 ×1、记录点 ×3\n每 3 本制成 1 个书架，每趟最多搬 4 个"),
        ),
        footprint = Footprint.RECT_11_9,
        acceptsModules = false,
        acceptsDiffusion = false,
        teamUnique = true,
    )

    val ENCHANTING_TABLE = BuildingDefinition(
        purchaseCosts = listOf(
            ItemAmount(Items.IRON_INGOT, MatchRules.ENCHANTING_TABLE_PRICE_IRON, "铁锭"),
            ItemAmount(Items.DIAMOND, MatchRules.ENCHANTING_TABLE_PRICE_DIAMOND, "钻石"),
        ),
        id = "enchanting_table",
        displayName = "附魔台",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { level -> WallwarMod.idOf("building/enchanting_table/level_$level") },
        upgrades = emptyList(),
        production = emptyList(),
        healthByLevel = List(3) { MatchRules.ENCHANTING_TABLE_HEALTH },
        icon = Items.ENCHANTING_TABLE,
        summary = "自动为附近有装备的友方唤灵附魔，也可供玩家洗词条",
        details = listOf(
            LevelNote(1, "需书架 0 个 · 自动附魔半径 8 格\n唤灵耗青金石 ×1，含护甲时 ×2\n玩家洗主手装备耗青金石 ×4"),
            LevelNote(2, "需书架 8 个 · 自动附魔半径 16 格\n唤灵耗青金石 ×2，含护甲时 ×4\n玩家洗主手装备耗青金石 ×4"),
            LevelNote(3, "需书架 16 个 · 自动附魔半径 24 格\n唤灵耗青金石 ×3，含护甲时 ×6\n玩家洗主手装备耗青金石 ×4"),
        ),
        footprint = Footprint.SQUARE_9,
        acceptsModules = false,
        acceptsDiffusion = false,
        teamUnique = true,
    )

    val GRANARY = BuildingDefinition(
        id = "granary",
        displayName = "粮屯",
        category = BuildingCategory.NORMAL,
        maxLevel = 1,
        structure = { WallwarMod.idOf("building/granary/level_1") },
        upgrades = emptyList(),
        production = emptyList(),
        healthByLevel = listOf(30),
        icon = Items.BARREL,
        summary = "按团队仓库的存粮治疗友方唤灵，并生产全麦面包",
        details = listOf(LevelNote(1, "每 3 秒治疗一次，同一目标不叠加\n每 30 / 20 / 15 秒消耗 3 小麦产出面包")),
        purchaseCosts = listOf(ItemAmount(Items.WHEAT, 32, "小麦")),
    )

    private val scarecrowCost = listOf(ItemAmount(Items.WHEAT, 16, "小麦"))
    val SCARECROW = BuildingDefinition(
        id = "scarecrow",
        displayName = "稻草人",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { WallwarMod.idOf("building/scarecrow/level_$it") },
        upgrades = listOf(UpgradeCost(2, scarecrowCost), UpgradeCost(3, scarecrowCost)),
        production = emptyList(),
        healthByLevel = listOf(30, 60, 90),
        icon = Items.HAY_BLOCK,
        summary = "吸引范围内敌方唤灵优先攻击这里",
        details = listOf(LevelNote(1, "嘲讽半径 10 / 14 / 18 格")),
        footprint = Footprint.SQUARE_5,
        acceptsModules = true,
        acceptsDiffusion = true,
        defensive = true,
        purchaseCosts = scarecrowCost,
    )

    val BREWING_SHED = BuildingDefinition(
        id = "brewing_shed",
        displayName = "酿造药棚",
        category = BuildingCategory.NORMAL,
        maxLevel = 3,
        structure = { WallwarMod.idOf("building/brewing_shed/level_$it") },
        upgrades = listOf(UpgradeCost(2, brewingCost(2, 32)), UpgradeCost(3, brewingCost(4, 48))),
        production = emptyList(),
        healthByLevel = listOf(40, 40, 40),
        icon = Items.BREWING_STAND,
        summary = "消耗小麦炼制喷溅药水，并解锁唤灵·女巫",
        details = listOf(LevelNote(1, "每队限 1 座，需已放置的大图书馆才能购买\n消耗小麦排队炼药，完成后自动入库\n增益只对友方生效，减益只对敌方生效")),
        teamUnique = true,
        purchaseCosts = brewingCost(4, 48),
    )

    private fun brewingCost(diamonds: Int, wheat: Int) =
        listOf(ItemAmount(Items.DIAMOND, diamonds, "钻石"), ItemAmount(Items.WHEAT, wheat, "小麦"))

    private val all = listOf(BASE, WALL, TOWER, TESLA, BARRACKS, CANNON, RELAY, PILLAGER, FARMLAND, LIBRARY, ENCHANTING_TABLE, GRANARY, SCARECROW, BREWING_SHED, WORKSHOP, CRYSTAL_FURNACE, GUIDED_CANNON, TELEPORT_SPIRE, QUAKE, MINERAL_REACTOR)

    fun byId(id: String): BuildingDefinition? = all.firstOrNull { it.id == id }

    fun neutral(id: String): Boolean = byId(id)?.neutral == true

    fun isCombatDefense(id: String): Boolean =
        id == TOWER.id || id == TESLA.id || id == CANNON.id || id == QUAKE.id

    private fun towerNote(index: Int): String {
        val range = MatchRules.TOWER_RANGE[index].toInt()
        val speed = MatchRules.TOWER_SPEED[index]
        val damage = ceil(speed * MatchRules.TOWER_ARROW_BASE_DAMAGE).toInt()
        val seconds = MatchRules.TOWER_INTERVAL[index].toDouble() / MatchRules.TICKS_PER_SECOND
        val interval = if (seconds == seconds.toInt().toDouble()) seconds.toInt().toString() else seconds.toString()
        return "射程 $range 格，箭速 ${speed.toInt()}\n伤害 $damage（护甲前），间隔 $interval 秒"
    }

    private fun teslaNote(index: Int): String {
        val wind = MatchRules.secondsText(MatchRules.TESLA_WIND_TICKS)
        val playerWind = MatchRules.secondsText(MatchRules.TESLA_WIND_TICKS / 2)
        val seconds = MatchRules.TESLA_INTERVAL[index] / MatchRules.TICKS_PER_SECOND
        return "射程 ${MatchRules.TESLA_RANGE.toInt()} 格，伤害 ${MatchRules.TESLA_DAMAGE[index].toInt()}，间隔 $seconds 秒\n蓄风 $wind 秒，玩家 $playerWind 秒"
    }

    private fun guidedNote(index: Int): String {
        val seconds = MatchRules.GUIDED_CANNON_COOLDOWN[index] / MatchRules.TICKS_PER_SECOND
        return "冷却 $seconds 秒，中心伤害 ${MatchRules.GUIDED_CANNON_CENTER_DAMAGE.toInt()}，建筑伤害 ${floor(MatchRules.GUIDED_CANNON_CENTER_DAMAGE * MatchRules.CANNON_BUILDING_FRACTION + 0.5).toInt()}"
    }

    private fun spireNote(index: Int): String {
        val seconds = MatchRules.TELEPORT_SPIRE_COOLDOWN[index] / MatchRules.TICKS_PER_SECOND
        return "冷却 $seconds 秒"
    }

    private fun furnaceNote(index: Int): String {
        val rate = MatchRules.CRYSTAL_FURNACE_SUCCESS_RATE[index]
        val seconds = MatchRules.CRYSTAL_FURNACE_CONVERT_TICKS / MatchRules.TICKS_PER_SECOND
        return "成功率 $rate%，转化 $seconds 秒"
    }

    private fun quakeNote(index: Int): String {
        val seconds = MatchRules.QUAKE_INTERVAL[index] / MatchRules.TICKS_PER_SECOND
        return "射程 ${MatchRules.QUAKE_RANGE.toInt()}，间隔 $seconds 秒，基础伤害 ${MatchRules.QUAKE_DAMAGE}，溅射 ${MatchRules.QUAKE_SPLASH}"
    }

    private fun cannonNote(index: Int): String {
        val center = MatchRules.CANNON_CENTER_DAMAGE[index]
        val building = floor(center * MatchRules.CANNON_BUILDING_FRACTION + 0.5).toInt()
        val seconds = MatchRules.CANNON_INTERVAL / MatchRules.TICKS_PER_SECOND
        return "射程 ${MatchRules.CANNON_RANGE.toInt()}，间隔 $seconds 秒，中心伤害 ${center.toInt()}，建筑伤害 $building"
    }
}
