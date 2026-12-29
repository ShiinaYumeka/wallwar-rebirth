package shina.wallwarRebirth.match.lobby

import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.gui.SimpleGui
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import shina.wallwarRebirth.copy.DescriptionStyle
import shina.wallwarRebirth.copy.DescriptionWrap
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.world.ArenaMapSpec
import shina.wallwarRebirth.world.ArenaMaps

class CompendiumBoard(private val viewer: ServerPlayer) : SimpleGui(MenuType.GENERIC_9x3, viewer, false) {
    init {
        title = line("大厅终端 · 图鉴", ChatFormatting.YELLOW)
        fillGlass(this)

        setSlot(
            11,
            GuiElement(
                named(
                    Items.BRICKS,
                    "建筑图鉴",
                    ChatFormatting.YELLOW,
                    listOf(
                        "收录全部 21 座建筑，按职能分类排列",
                        "查看定位、占地、造价、各级数值与模块效果",
                        "左键进入",
                    ),
                    bold = true,
                ),
            ) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                close()
                BuildingHomeBoard(viewer).open()
            },
        )

        setSlot(
            13,
            GuiElement(
                named(
                    Items.ZOMBIE_SPAWN_EGG,
                    "唤灵图鉴",
                    ChatFormatting.AQUA,
                    listOf(
                        "收录全部 20 种唤灵（兵营、哨塔与衍生单位）",
                        "查看通用索敌规则、属性、造价与专属机制",
                        "左键进入",
                    ),
                    bold = true,
                ),
            ) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                close()
                MonsterHomeBoard(viewer).open()
            },
        )

        setSlot(
            15,
            GuiElement(
                named(
                    Items.FILLED_MAP,
                    "地图图鉴",
                    ChatFormatting.GREEN,
                    listOf(
                        "收录全部 5 张固定对称主题地图",
                        "查看地形布局、矿脉反应堆分布与专属机关",
                        "左键进入",
                    ),
                    bold = true,
                ),
            ) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                close()
                MapGuideBoard(viewer).open()
            },
        )

        placeBack(this, viewer, slot = 22)
    }
}

class MapGuideBoard(private val viewer: ServerPlayer) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        title = line("图鉴 · 地图", ChatFormatting.YELLOW)
        fillGlass(this)

        setSlot(
            4,
            GuiElement(
                named(
                    Items.COMPASS,
                    "地图机制总览",
                    ChatFormatting.GOLD,
                    listOf(
                        "五张地图均采用固定对称矿脉，避免随机矿位失衡",
                        "大厅可固定选图或等概率随机，边长支持 ${MatchRules.minimumMapSize()}~${MatchRules.maximumMapSize()} 格",
                        "左键任意地图卡片查看地形、矿脉与机关详解",
                    ),
                ),
            ) { _, _, _, _ -> },
        )

        val slots = listOf(20, 21, 22, 23, 24)
        val currentId = if (Match.phase == Match.Phase.LOBBY) Match.selectedMapId else Match.activeMapId
        for ((index, spec) in ArenaMaps.maps.withIndex()) {
            val selected = currentId == spec.id
            val lore = ArrayList<Component>()
            lore.add(line(spec.subtitle, ChatFormatting.GOLD))
            for (row in spec.description) {
                lore.addAll(DescriptionWrap.lines(DescriptionStyle.plain(row, ChatFormatting.GRAY)))
            }
            if (selected) {
                lore.add(
                    line(
                        if (Match.phase == Match.Phase.LOBBY) "当前大厅已选地图" else "当前对局地图",
                        ChatFormatting.GREEN,
                    ),
                )
            }
            lore.add(line("左键查看地图详解", ChatFormatting.YELLOW))
            setSlot(
                slots[index],
                GuiElement(
                    named(
                        spec.icon,
                        spec.name,
                        ChatFormatting.AQUA,
                        glow = selected,
                        bold = true,
                        loreComponents = lore,
                    ),
                ) { _, click, _, _ ->
                    if (!click.isLeft || click.shift) return@GuiElement
                    close()
                    MapDetailBoard(viewer, spec).open()
                },
            )
        }

        setSlot(
            45,
            GuiElement(named(Items.OAK_DOOR, "返回", ChatFormatting.WHITE, listOf("返回图鉴"))) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                close()
                CompendiumBoard(viewer).open()
            },
        )
    }
}

internal class MapDetailBoard(
    private val viewer: ServerPlayer,
    private val spec: ArenaMapSpec,
    private val returnToSelect: Boolean = false,
) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        title = line("地图 · ${spec.name}", ChatFormatting.YELLOW)
        fillGlass(this)

        val profile = mapProfile(spec.id)
        setSlot(
            4,
            GuiElement(
                named(
                    spec.icon,
                    spec.name,
                    ChatFormatting.AQUA,
                    bold = true,
                    loreComponents = listOf(line(spec.subtitle, ChatFormatting.GOLD)) +
                        spec.description.flatMap { DescriptionWrap.lines(DescriptionStyle.plain(it, ChatFormatting.GRAY)) },
                ),
            ) { _, _, _, _ -> },
        )

        detailCard(19, Items.COMPASS, "格局与开局", ChatFormatting.YELLOW, profile.layout)
        detailCard(21, Items.DIAMOND_ORE, "矿脉与反应堆", ChatFormatting.AQUA, profile.resources)
        detailCard(23, profile.mechanicIcon, "专属地形与机关", ChatFormatting.GOLD, profile.mechanics)
        detailCard(25, Items.KNOWLEDGE_BOOK, "实战提示", ChatFormatting.GREEN, profile.tips)

        val backHint = if (returnToSelect) "返回选择地图" else "返回地图图鉴"
        setSlot(
            45,
            GuiElement(named(Items.OAK_DOOR, "返回", ChatFormatting.WHITE, listOf(backHint))) { _, click, _, _ ->
                if (!click.isLeft || click.shift) return@GuiElement
                close()
                if (returnToSelect && Match.canConfigureLobby() && LobbyTerminal.isLobby(viewer)) {
                    MapSelectBoard(viewer).open()
                } else {
                    MapGuideBoard(viewer).open()
                }
            },
        )
    }

    private fun detailCard(slot: Int, icon: Item, name: String, color: ChatFormatting, rows: List<String>) {
        val components = ArrayList<Component>()
        for (row in rows) {
            components.addAll(DescriptionWrap.lines(DescriptionStyle.plain("· $row", ChatFormatting.GRAY)))
        }
        setSlot(
            slot,
            GuiElement(named(icon, name, color, bold = true, loreComponents = components)) { _, _, _, _ -> },
        )
    }
}

private data class MapProfile(
    val layout: List<String>,
    val resources: List<String>,
    val mechanicIcon: Item,
    val mechanics: List<String>,
    val tips: List<String>,
)

private fun mapProfile(id: String): MapProfile = when (id) {
    ArenaMaps.PLAINS_ID -> MapProfile(
        layout = listOf(
            "对角开局，视野开阔且地形以自然缓坡为主。",
            "全图无封锁障碍与断桥，适合快速推进与多线拉扯。",
        ),
        resources = listOf(
            "双方基地旁各有固定家矿，两翼对角外侧各坐落 1 座矿物反应堆。",
            "地图正中央分布大片高价值富矿区，是中后期争夺焦点。",
        ),
        mechanicIcon = Items.GRASS_BLOCK,
        mechanics = listOf(
            "标准建筑连通规则：距离任意己方建筑 ${MatchRules.BUILDING_PLACE_NEAR.toInt()} 格内即可建造。",
            "地表营地、倒木与野花坡仅作自然地形与视觉参考，无特殊封路机关。",
        ),
        tips = listOf(
            "前期可优先向两翼延伸保护或抢占矿物反应堆。",
            "由于缺乏天然隘口，城墙与弩架/稻草人的阵型纵深尤为重要。",
            "矿业流、农业流与快攻流均在此图发挥均衡。",
        ),
    )

    ArenaMaps.CORAL_ID -> MapProfile(
        layout = listOf(
            "九座岛屿由十二座桥梁相连，深海（海面 ${MatchRules.CORAL_SEA_LEVEL}、深 ${MatchRules.CORAL_WATER_DEPTH} 格）隔断陆行。",
            "双方主岛背后直连三座后方岛屿，中心小岛为纯战略枢纽。",
        ),
        resources = listOf(
            "主岛后方延伸出两座散矿岛与一座反应堆岛，组成稳定后勤纵深。",
            "中心战略岛不含矿脉，但连通全图多条桥线，是控图与跳板要地。",
        ),
        mechanicIcon = Items.OAK_PLANKS,
        mechanics = listOf(
            "宽桥为固定石桥，不可破坏且允许直接在桥面放置建筑。",
            "短桥生命 ${MatchRules.BRIDGE_MAX_HEALTH} 点可被摧毁；通往反应堆的短桥开局处于坍塌状态。",
            "仅无职业村民可消耗自身修复断桥，修好后桥梁获得 ${MatchRules.BRIDGE_REPAIR_INVULNERABLE_TICKS / MatchRules.TICKS_PER_SECOND} 秒无敌。",
        ),
        tips = listOf(
            "尽早生产无职业村民修通后方反应堆桥并占领，否则会落后整条经济线。",
            "在宽桥桥头布防炮台或城墙可牢牢卡住跨海攻势。",
            "必要时拆毁敌方关键短桥，逼迫对手反复消耗钻石造村民抢修。",
        ),
    )

    ArenaMaps.FROZEN_ID -> MapProfile(
        layout = listOf(
            "对角雪原基地环绕中央双层高耸雪山，山脚铺设环形蓝冰快道。",
            "山体分两层，需沿两条盘山路上至山腰，再绕至另一侧登顶。",
        ),
        resources = listOf(
            "外围雪原对称分布基地家矿与两翼矿物反应堆。",
            "雪山峰顶独占核心深层大矿，视野与高地压制力极强。",
        ),
        mechanicIcon = Items.BLUE_ICE,
        mechanics = listOf(
            "峰顶入口处封锁着 ${MatchRules.BARRIER_ICE_HEALTH} 血可破坏冰墙，击破后才能抢占峰顶大矿。",
            "严禁隔断崖或未打通冰墙延伸建造，建筑链必须沿真实可达道路推进。",
            "雪山表层 2 格可挖掘修路，但底层山体岩基受保护不可挖穿。",
        ),
        tips = listOf(
            "利用山脚蓝冰河道快速支援两翼反应堆或绕后偷袭。",
            "山腰与峰顶入口狭窄，先手破冰并在高台架设炮台/电塔收益极高。",
            "防守方可在盘山拐角布防，拖慢对手登顶节奏。",
        ),
    )

    ArenaMaps.CANYON_ID -> MapProfile(
        layout = listOf(
            "红砂岩大裂谷竖向切开东西两半场，双方左右正面隔谷对峙。",
            "峡谷上架设两座宽石桥与一座中央窄桥，南北谷底有缓坡直通。",
        ),
        resources = listOf(
            "四角高台藏有深层大矿，坡道狭窄、易守难攻。",
            "两座矿物反应堆位于南北边界旁的峡谷底端，两侧均有平滑小路抵达。",
        ),
        mechanicIcon = Items.RED_SANDSTONE,
        mechanics = listOf(
            "两座主石桥开局被 ${MatchRules.BARRIER_ROCK_HEALTH} 血崩塌巨岩阻断，击破后才能通行主力。",
            "中央窄桥开局坍塌（生命 ${MatchRules.BRIDGE_MAX_HEALTH} 点），需无职业村民消耗自身修复（修后 ${MatchRules.BRIDGE_REPAIR_INVULNERABLE_TICKS / MatchRules.TICKS_PER_SECOND} 秒无敌）。",
            "不可隔着未通行的峡谷延伸建造，谷底低洼处受限不可随意填谷起塔。",
        ),
        tips = listOf(
            "前期既要守好本侧四角高台深矿，也要派村民下谷抢占南北反应堆。",
            "破开主桥崩岩前，可先在桥头架设防线或修通中桥打对手措手不及。",
            "控制桥头与高台视野后，炮台与远程兵种的火力压制效果极佳。",
        ),
    )

    else -> MapProfile(
        layout = listOf(
            "对角苔石古城遗迹，由窄林墙带、宽阔主街与暗院组成田字格局。",
            "正中央为四面通行的神庙空地，连接各条主干道与矿院。",
        ),
        resources = listOf(
            "基地旁各有家矿，东西两翼外围各坐落 1 座矿物反应堆。",
            "中央神庙四周对称环绕 4 堆中型富矿，暗院内亦藏有可争矿点。",
        ),
        mechanicIcon = Items.MOSSY_STONE_BRICKS,
        mechanics = listOf(
            "暗院与捷径路口封有 ${MatchRules.BARRIER_FENCE_HEALTH} 血腐木栅栏，击破后可进入矿院或抄近道奇袭。",
            "建筑延伸严格按实际通行路线校验，不可隔古城墙直接向墙另一侧建造。",
            "主城石墙受保护不可拆毁，但柱廊、石碑、树根等残破装饰可挖掘清理。",
        ),
        tips = listOf(
            "尽早打破本侧内院腐木栅栏，安全吃下隐藏矿点并拓宽部队通道。",
            "中央神庙四通八达，适合作为推进跳板，但也容易遭到侧翼夹击。",
            "善用城墙掩体规避敌方弩架直射，或用曲射炮台与晶震装置隔墙消耗。",
        ),
    )
}
