package shina.wallwarRebirth.item

import net.minecraft.ChatFormatting
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.item.component.ItemLore
import shina.wallwarRebirth.WallwarMod
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.DescriptionWrap
import shina.wallwarRebirth.copy.GameCopy
import shina.wallwarRebirth.item.core.PolymerInteractionType
import shina.wallwarRebirth.profession.Classes

object ModItems {
    @JvmField
    val MENU: Item = register("match_menu") { properties ->
        MatchMenuItem(
            properties = properties.stacksTo(1)
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal("大厅终端").withStyle { style -> style.withItalic(false).withColor(ChatFormatting.WHITE) },
                )
                .component(
                    DataComponents.LORE,
                    ItemLore(listOf(
                        Component.literal("右键打开大厅主菜单").withStyle { style -> style.withItalic(false).withColor(ChatFormatting.YELLOW) },
                        Component.literal("组队选图、新手教程、玩法规则、图鉴与更新公告").withStyle { style -> style.withItalic(false).withColor(ChatFormatting.GRAY) },
                    )),
                ),
            polymerItem = Items.COMPASS,
        )
    }

    @JvmField
    val REINFORCE: Item = module(
        "reinforce_module",
        "强化模块 I",
        Items.LIGHT_BLUE_GLAZED_TERRACOTTA,
        GameCopy.moduleLines("reinforce"),
    )

    @JvmField
    val REINFORCE_TWO: Item = module(
        "reinforce_module_2",
        "强化模块 II",
        Items.LIGHT_GRAY_GLAZED_TERRACOTTA,
        GameCopy.moduleLines("reinforce2"),
    )

    @JvmField
    val DIFFUSION: Item = module(
        "diffusion_module",
        "扩散模块",
        Items.PURPLE_GLAZED_TERRACOTTA,
        GameCopy.moduleLines("diffusion"),
    )

    @JvmField
    val SKILL_MINER: Item = professionSkill("skill_golden_hour", "黄金时刻", Classes.MINER, useIcon = true)

    @JvmField
    val SKILL_WRECKER: Item = skill(
        "skill_practiced",
        "娴熟技巧",
        Items.EXPERIENCE_BOTTLE,
        Classes.spec(Classes.WRECKER).active,
        Classes.spec(Classes.WRECKER).passive,
        polymerItem = Items.PAPER, // 防止客户端右键时按原版经验瓶扣除物品
    )

    @JvmField
    val SKILL_BASTION: Item = professionSkill("skill_binder", "强力粘合剂", Classes.BASTION, useIcon = true)

    @JvmField
    val SKILL_SWORDSMAN: Item = professionSkill("skill_sprint", "急速冲刺", Classes.SWORDSMAN, useIcon = true)

    @JvmField
    val SKILL_CONQUEROR: Item = professionSkill("skill_suppress", "镇压", Classes.CONQUEROR, useIcon = true)

    @JvmField
    val SKILL_CHAMPION: Item = professionSkill("skill_crown", "加冕", Classes.CHAMPION)

    @JvmField
    val SKILL_COMMANDER: Item = professionSkill("skill_dispatch", "调度", Classes.COMMANDER, useIcon = true)

    @JvmField
    val SKILL_EDGAR: Item = professionSkill("skill_zombie_reinforcements", "僵尸援军", Classes.EDGAR)

    @JvmField
    val SKILL_FARMER: Item = professionSkill("skill_ripen", "催熟", Classes.FARMER)

    @JvmField
    val SKILL_CARPENTER: Item = professionSkill("skill_relocate_crossbow", "拆装", Classes.CARPENTER)

    @JvmField
    val SKILL_TREASURE: Item = professionSkill("skill_diamond_gift", "钻石馈赠", Classes.TREASURE)

    @JvmField
    val SKILL_LORD: Item = professionSkill("skill_defense_formation", "防御阵型", Classes.LORD)

    @JvmField
    val SKILL_WORMHOLE: Item = professionSkill("skill_portable_shop", "便携商店", Classes.WORMHOLE)

    val SKILL_MECHANIC: Item = professionSkill("skill_tactical_mark", "空中指挥", Classes.MECHANIC)

    @JvmField
    val TERMINAL: Item = register("portable_terminal") { properties ->
        PortableTerminalItem(
            properties = properties.stacksTo(1)
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal("局内终端").withStyle { style -> style.withItalic(false).withColor(ChatFormatting.WHITE) },
                )
                .component(
                    DataComponents.LORE,
                    ItemLore(listOf(
                        Component.literal("右键打开本队团队箱与基地总览").withStyle { style ->
                            style.withItalic(false).withColor(ChatFormatting.YELLOW)
                        },
                        Component.literal("基地装配扩散模块后，可远程购买商店物品").withStyle { style ->
                            style.withItalic(false).withColor(ChatFormatting.GRAY)
                        },
                    )),
                ),
            polymerItem = Items.RECOVERY_COMPASS,
        )
    }

    @JvmField
    val COMMAND: Item = register("command_horn") { properties ->
        CommandItem(
            properties = properties.stacksTo(1)
                .component(ModComponents.COMMAND_FOLLOW, true)
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal("指挥：跟随").withStyle { style ->
                        style.withItalic(false).withColor(ChatFormatting.WHITE)
                    },
                )
                .component(
                    DataComponents.LORE,
                    ItemLore(listOf(
                        Component.literal("按交换副手键（默认 F）切换跟随／出征").withStyle { style ->
                            style.withItalic(false).withColor(ChatFormatting.GRAY)
                        },
                        Component.literal("右键指挥面前的 1 只友方唤灵").withStyle { style ->
                            style.withItalic(false).withColor(ChatFormatting.GRAY)
                        },
                        Component.literal("潜行右键指挥 8 格内的友方唤灵").withStyle { style ->
                            style.withItalic(false).withColor(ChatFormatting.GRAY)
                        },
                    )),
                ),
            polymerItem = Items.GOAT_HORN,
        )
    }

    @JvmField
    val PLUNDER_BANNER: Item = register("plunder_banner") { properties ->
        PlunderBannerItem(
            properties = properties.stacksTo(1)
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal("掠夺之旗").withStyle { style ->
                        style.withItalic(false).withColor(ChatFormatting.WHITE)
                    },
                )
                .component(
                    DataComponents.LORE,
                    ItemLore(listOf(
                        Component.literal("持旗右键方块，更改所属掠夺者哨塔的固守点").withStyle { style ->
                            style.withItalic(false).withColor(ChatFormatting.GRAY)
                        },
                    )),
                ),
            polymerItem = Items.WHITE_BANNER,
        )
    }

    @JvmField
    val SWITCH_TEAM: Item = register("switch_team") { properties ->
        SwitchTeamItem(
            properties = properties.stacksTo(1)
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal("换队伍").withStyle { style -> style.withItalic(false).withColor(ChatFormatting.WHITE) },
                )
                .component(
                    DataComponents.LORE,
                    ItemLore(listOf(
                        Component.literal("右键换队").withStyle { style ->
                            style.withItalic(false).withColor(ChatFormatting.GRAY)
                        },
                    )),
                ),
            polymerItem = Items.ORANGE_BANNER,
        )
    }

    @JvmField
    val RETURN_LOBBY: Item = register("return_lobby") { properties ->
        ReturnLobbyItem(
            properties = properties.stacksTo(1)
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal("返回大厅").withStyle { style -> style.withItalic(false).withColor(ChatFormatting.WHITE) },
                )
                .component(
                    DataComponents.LORE,
                    ItemLore(listOf(
                        Component.literal("打开背包，点击此物品返回大厅").withStyle { style ->
                            style.withItalic(false).withColor(ChatFormatting.GRAY)
                        },
                    )),
                ),
            polymerItem = Items.OAK_DOOR,
        )
    }

    @JvmField
    val TUTORIAL_READY: Item = register("tutorial_ready") { properties ->
        TutorialReadyItem(
            properties = properties.stacksTo(1)
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal("准备开始教程").withStyle { style -> style.withItalic(false).withColor(ChatFormatting.GREEN) },
                )
                .component(
                    DataComponents.LORE,
                    ItemLore(listOf(
                        Component.literal("右键切换准备／取消准备").withStyle { style ->
                            style.withItalic(false).withColor(ChatFormatting.GRAY)
                        },
                    )),
                ),
            polymerItem = Items.EMERALD,
        )
    }

    @JvmField
    val SETTLE_RESET: Item = register("settle_reset") { properties ->
        SettleResetItem(
            properties = properties.stacksTo(1)
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal("重置对局").withStyle { style -> style.withItalic(false).withColor(ChatFormatting.WHITE) },
                )
                .component(
                    DataComponents.LORE,
                    ItemLore(listOf(
                        Component.literal("点击投票，再点取消").withStyle { style ->
                            style.withItalic(false).withColor(ChatFormatting.GRAY)
                        },
                    )),
                ),
            polymerItem = Items.BARRIER,
        )
    }

    @JvmField
    val EGG_ZOMBIE: Item = egg("summon_zombie", "唤灵·僵尸", Items.ZOMBIE_SPAWN_EGG, "zombie")

    @JvmField
    val EGG_SKELETON: Item = egg("summon_skeleton", "唤灵·骷髅", Items.SKELETON_SPAWN_EGG, "skeleton")

    @JvmField
    val EGG_GOLEM: Item = egg("summon_golem", "唤灵·铁傀儡", Items.IRON_GOLEM_SPAWN_EGG, "golem")

    @JvmField
    val EGG_SPIDER: Item = egg("summon_spider", "唤灵·蜘蛛", Items.SPIDER_SPAWN_EGG, "spider")

    @JvmField
    val EGG_MINER: Item = egg("summon_miner", "矿工僵尸", Items.ZOMBIE_SPAWN_EGG, "miner_zombie")

    @JvmField
    val EGG_HUSK: Item = egg("summon_husk", "唤灵·尸壳", Items.HUSK_SPAWN_EGG, "husk")

    @JvmField
    val EGG_ARMORED_HUSK: Item = egg("summon_armored_husk", "唤灵·重甲尸壳", Items.HUSK_SPAWN_EGG, "armored_husk")

    @JvmField
    val EGG_DEATH_KNIGHT: Item = egg("summon_death_knight", "唤灵·骷髅死士", Items.SKELETON_SPAWN_EGG, "death_knight")

    @JvmField
    val EGG_CREEPER: Item = egg("summon_creeper", "唤灵·苦力怕", Items.CREEPER_SPAWN_EGG, "creeper")

    @JvmField
    val EGG_CHARGED_CREEPER: Item = egg("summon_charged_creeper", "唤灵·高压苦力怕", Items.CREEPER_SPAWN_EGG, "charged_creeper")

    @JvmField
    val EGG_WARRIOR: Item = egg("summon_warrior", "唤灵·僵尸战士", Items.ZOMBIE_SPAWN_EGG, "zombie_warrior")

    @JvmField
    val EGG_PILLAGER: Item = egg("summon_pillager", "唤灵·掠夺者", Items.PILLAGER_SPAWN_EGG, "pillager")

    @JvmField
    val EGG_VINDICATOR: Item = egg("summon_vindicator", "唤灵·卫道士", Items.VINDICATOR_SPAWN_EGG, "vindicator")

    @JvmField
    val EGG_EVOKER: Item = egg("summon_evoker", "唤灵·唤魔者", Items.EVOKER_SPAWN_EGG, "evoker")

    @JvmField
    val EGG_ILLUSIONER: Item = egg("summon_illusioner", "唤灵·幻术师", Items.EVOKER_SPAWN_EGG, "illusioner")

    @JvmField
    val EGG_VILLAGER: Item = egg("summon_villager", "唤灵·村民", Items.VILLAGER_SPAWN_EGG, "villager")

    @JvmField
    val BREWED_POTION: Item = register("brewed_potion", ::BrewedPotionItem)
    val EGG_WITCH: Item = egg("summon_witch", "唤灵·女巫", Items.WITCH_SPAWN_EGG, "witch")
    val EGG_RAVAGER: Item = egg("summon_ravager", "唤灵·劫掠兽", Items.RAVAGER_SPAWN_EGG, "ravager")

    @JvmField
    val CORE_WALL: Item = core("core_wall", "城墙核心", Items.STONE_BRICKS, "wall")

    @JvmField
    val CORE_TOWER: Item = core("core_tower", "弩架核心", Items.CROSSBOW, "tower")

    @JvmField
    val CORE_HIVE: Item = core("core_hive", "蜂巢核心", Items.BEE_NEST, "hive")

    @JvmField
    val CORE_TESLA: Item = core("core_tesla", "特斯拉塔核心", Items.LIGHTNING_ROD, "tesla")

    @JvmField
    val CORE_BARRACKS: Item = core("core_barracks", "兵营核心", Blocks.CRAFTER.asItem(), "barracks")

    @JvmField
    val CORE_CANNON: Item = core("core_cannon", "炮台核心", Items.DISPENSER, "cannon")

    @JvmField
    val CORE_RELAY: Item = core("core_relay", "传输装置核心", Items.HOPPER, "relay")

    @JvmField
    val CORE_PILLAGER: Item = core("core_pillager", "掠夺者哨塔核心", Items.WHITE_BANNER, "pillager")

    @JvmField
    val CORE_FARMLAND: Item = core("core_farmland", "农田核心", Items.COMPOSTER, "farmland")

    @JvmField
    val CORE_LIBRARY: Item = core("core_library", "大图书馆核心", Items.LECTERN, "library")

    @JvmField
    val CORE_GRANARY: Item = core("core_granary", "粮屯核心", Items.BARREL, "granary")
    val CORE_SCARECROW: Item = core("core_scarecrow", "稻草人核心", Items.HAY_BLOCK, "scarecrow")
    val CORE_BREWING_SHED: Item = core("core_brewing_shed", "酿造药棚核心", Items.BREWING_STAND, "brewing_shed")
    val CORE_ENCHANTING_TABLE: Item = core("core_enchanting_table", "附魔台核心", Items.ENCHANTING_TABLE, "enchanting_table")

    @JvmField
    val CORE_WORKSHOP: Item = core("core_workshop", "晶核工坊核心", Items.BLAST_FURNACE, "workshop")

    @JvmField
    val CORE_CRYSTAL_FURNACE: Item = core("core_crystal_furnace", "晶化反应炉核心", Items.FURNACE, "crystal_furnace")

    @JvmField
    val CORE_GUIDED_CANNON: Item = core("core_guided_cannon", "晶核制导炮核心", Items.TNT, "guided_cannon")

    @JvmField
    val CORE_TELEPORT_SPIRE: Item = core("core_teleport_spire", "传送尖塔核心", Items.AMETHYST_SHARD, "teleport_spire")

    @JvmField
    val CORE_QUAKE: Item = core("core_quake", "晶震装置核心", Items.LODESTONE, "quake")

    fun init() {
        MENU
        SKILL_MINER
        SKILL_WRECKER
        SKILL_BASTION
        SKILL_SWORDSMAN
        SKILL_CONQUEROR
        SKILL_CHAMPION
        SKILL_COMMANDER
        SKILL_EDGAR
        SKILL_FARMER
        SKILL_CARPENTER
        SKILL_TREASURE
        SKILL_LORD
        SKILL_WORMHOLE
        SKILL_MECHANIC
        REINFORCE
        REINFORCE_TWO
        DIFFUSION
        TERMINAL
        COMMAND
        PLUNDER_BANNER
        SWITCH_TEAM
        RETURN_LOBBY
        TUTORIAL_READY
        SETTLE_RESET
        EGG_ZOMBIE
        EGG_SKELETON
        EGG_GOLEM
        EGG_SPIDER
        EGG_MINER
        EGG_HUSK
        EGG_ARMORED_HUSK
        EGG_DEATH_KNIGHT
        EGG_CREEPER
        EGG_CHARGED_CREEPER
        EGG_WARRIOR
        EGG_PILLAGER
        EGG_VINDICATOR
        EGG_EVOKER
        EGG_ILLUSIONER
        EGG_RAVAGER
        EGG_WITCH
        BREWED_POTION
        EGG_VILLAGER
        CORE_WALL
        CORE_TOWER
        CORE_HIVE
        CORE_TESLA
        CORE_BARRACKS
        CORE_CANNON
        CORE_RELAY
        CORE_PILLAGER
        CORE_FARMLAND
        CORE_LIBRARY
        CORE_ENCHANTING_TABLE
        CORE_GRANARY
        CORE_SCARECROW
        CORE_BREWING_SHED
        CORE_WORKSHOP
        CORE_CRYSTAL_FURNACE
        CORE_GUIDED_CANNON
        CORE_TELEPORT_SPIRE
        CORE_QUAKE
    }

    private fun professionSkill(path: String, name: String, classId: String, useIcon: Boolean = false): Item {
        val spec = Classes.spec(classId)
        return skill(path, name, spec.icon, spec.active, spec.passive, polymerItem = if (useIcon) spec.icon else Items.PAPER)
    }

    private fun skill(
        path: String,
        name: String,
        icon: Item,
        active: String,
        passive: String,
        polymerItem: Item = icon,
    ): Item = register(path) { properties ->
        val loreLines = buildList {
            add(DescriptionStyle.plain("主动（右键释放）", ChatFormatting.AQUA))
            active.removePrefix("$name：").lines().forEach { addAll(DescriptionWrap.lines(DescriptionStyle.plain(it))) }
            add(DescriptionStyle.plain("职业被动", ChatFormatting.GOLD))
            passive.lines().forEach { addAll(DescriptionWrap.lines(DescriptionStyle.plain(it))) }
        }
        SkillItem(
            properties = properties.stacksTo(1)
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal(name).withStyle { style -> style.withItalic(false).withColor(ChatFormatting.AQUA) },
                )
                .component(DataComponents.LORE, ItemLore(loreLines)),
            polymerItem = polymerItem,
            icon = icon,
        )
    }

    private fun module(path: String, name: String, icon: Item, lore: List<String>): Item = register(path) { properties ->
        SimpleModdedItem(
            properties = properties.stacksTo(1)
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal(name).withStyle { style -> style.withItalic(false).withColor(ChatFormatting.AQUA) },
                )
                .component(DataComponents.LORE, descriptionLore(lore)),
            polymerItem = icon,
            interactionType = PolymerInteractionType.CLASSIC,
        )
    }

    private fun egg(path: String, name: String, icon: Item, monsterId: String): Item = register(path) { properties ->
        val loreLines = buildList {
            GameCopy.monsterTag(monsterId)?.let { tag ->
                addAll(DescriptionWrap.lines(DescriptionStyle.plain("定位：$tag", ChatFormatting.GOLD)))
            }
            GameCopy.monsterLines(monsterId).forEach { addAll(DescriptionWrap.lines(DescriptionStyle.plain(it))) }
        }
        SummonEggItem(
            properties = properties
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal(name).withStyle { style -> style.withItalic(false) },
                )
                .component(DataComponents.LORE, ItemLore(loreLines)),
            polymerItem = icon,
            monsterId = monsterId,
        )
    }

    private fun core(path: String, name: String, icon: Item, buildingId: String): Item = register(path) { properties ->
        val loreLines = buildList {
            GameCopy.buildingTag(buildingId)?.let { tag ->
                addAll(DescriptionWrap.lines(DescriptionStyle.plain("定位：$tag", ChatFormatting.GOLD)))
            }
            GameCopy.buildingFootprint(buildingId)?.let { footprint ->
                add(DescriptionStyle.plain("占地：$footprint", ChatFormatting.AQUA))
            }
            GameCopy.buildingLines(buildingId).forEach { addAll(DescriptionWrap.lines(DescriptionStyle.plain(it))) }
        }
        BuildingCoreItem(
            properties = properties
                .component(
                    DataComponents.CUSTOM_NAME,
                    Component.literal(name).withStyle { style -> style.withItalic(false) },
                )
                .component(DataComponents.LORE, ItemLore(loreLines)),
            polymerItem = icon,
            buildingId = buildingId,
        )
    }

    private fun descriptionLore(rows: List<String>): ItemLore =
        ItemLore(rows.flatMap { DescriptionWrap.lines(DescriptionStyle.plain(it)) })

    private fun <T : Item> register(path: String, constructor: (Item.Properties) -> T): T {
        val id = WallwarMod.idOf(path)
        val key = ResourceKey.create(Registries.ITEM, id)
        return Registry.register(BuiltInRegistries.ITEM, key, constructor(Item.Properties().setId(key)))
    }
}
