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
import shina.wallwarRebirth.rules.MatchRules

class RulesGuideBoard(private val viewer: ServerPlayer) : SimpleGui(MenuType.GENERIC_9x6, viewer, false) {
    init {
        title = line("大厅终端 · 玩法规则", ChatFormatting.YELLOW)
        fillGlass(this)

        card(
            slot = 19,
            icon = Items.BEACON,
            name = "胜负与经济",
            color = ChatFormatting.GOLD,
            rows = listOf(
                "摧毁敌方基地核心即获胜，也可在基地总览发起全队投降。",
                "开局有 ${MatchRules.WATCH_TICKS / MatchRules.TICKS_PER_SECOND} 秒观察期，期间不可购买或攻击，结束后进入战斗。",
                "基地、矿物反应堆与矿工交矿产出均自动存入团队共享仓库。",
                "升级建筑后立即回满至新等级血量（附魔台升级回 20 点生命）。",
            ),
        )

        card(
            slot = 21,
            icon = Items.CLOCK,
            name = "建造连通与敌区部署",
            color = ChatFormatting.AQUA,
            rows = listOf(
                "新建筑须落在任意己方建筑 ${MatchRules.BUILDING_PLACE_NEAR.toInt()} 格内（反应堆不扩大建造圈）。",
                "冰封高地、裂谷要塞与苔石遗迹校验真实通行路径，不可隔崖或隔墙延伸。",
                "在敌方建筑 ${MatchRules.BUILDING_PLACE_NEAR.toInt()} 格内建造会进入 ${MatchRules.secondsText(MatchRules.BUILDING_DEPLOYMENT_MIN_TICKS)}~${MatchRules.secondsText(MatchRules.BUILDING_DEPLOYMENT_MAX_TICKS)} 秒动态部署落位。",
                "周边己方建筑更占优时落位更快，敌方建筑更密集时落位更慢。",
            ),
        )

        card(
            slot = 23,
            icon = Items.IRON_PICKAXE,
            name = "挖掘防护与爆炸减伤",
            color = ChatFormatting.YELLOW,
            rows = listOf(
                "破坏敌方建筑请直接挖掘其核心或可破结构，建筑屋顶与地基受保护。",
                "基地与城墙只承受 20% 的爆炸建筑伤害（向下取整）。",
                "玩家放置的木板可被弩架射毁、炮台/TNT 炸毁，或被受困唤灵拆掉。",
                "地图受保护地标与固定桥墩不可挖掘，其余地表与矿脉可按地形规则开采。",
            ),
        )

        card(
            slot = 25,
            icon = Items.PURPLE_GLAZED_TERRACOTTA,
            name = "模块装配与限购补领",
            color = ChatFormatting.LIGHT_PURPLE,
            rows = listOf(
                "在商店「建筑」最右列购买强化模块 I、强化模块 II 与扩散模块。",
                "打开建筑面板，鼠标拿起模块左键点击对应槽位装配，装配后不可拆卸。",
                "每队限 1 座的核心若丢失或持有者离线，可在商店免费补领（原核心失效）。",
                "基地装配扩散模块后，手持局内终端即可随时远程打开商店购物。",
            ),
        )

        card(
            slot = 29,
            icon = Items.VILLAGER_SPAWN_EGG,
            name = "工人指派与地形交互",
            color = ChatFormatting.GREEN,
            rows = listOf(
                "右键己方村民或矿工，可打开专属界面指派其前往指定建筑工作。",
                "左键传输装置召集最近矿工，Shift + 左键召集全部己方矿工。",
                "无职业村民可消耗自身占领反应堆，或修复坍塌桥梁（修后 ${MatchRules.BRIDGE_REPAIR_INVULNERABLE_TICKS / MatchRules.TICKS_PER_SECOND} 秒无敌）。",
                "无职业村民空闲时会修复己方建筑，每 10 秒回复 1 点生命，城墙与稻草人除外。",
                "拿全麦面包右键喂食己方村民或哨塔兵，回复 12 点生命。",
                "持农耕锄右键己方农民可交付锄头；村民与矿工遇敌均会自动绕塔避险。",
            ),
        )

        card(
            slot = 31,
            icon = Items.NETHER_STAR,
            name = "背水一战与超级武器",
            color = ChatFormatting.RED,
            rows = listOf(
                "每队每局可在基地总览左键点两下发动一次「背水一战」，发动后不可撤销。",
                "发动后基地产矿翻倍、全队获唤灵杀手 III 剑，玩家 8 格内友军获速度与抗性。",
                "代价：基地每秒扣 1 血，低于 20 血时按钻石 → 青金石+红石 → 铁+铜顺序抵伤。",
                "建造晶核工坊后解锁投掷 TNT、晶化反应炉、晶震装置与两座超级武器。",
            ),
        )

        card(
            slot = 33,
            icon = Items.COMPASS,
            name = "快捷操作速查",
            color = ChatFormatting.WHITE,
            rows = listOf(
                "指挥号角：按副手键（默认 F）切跟随/出征，右键单指、潜行右键群指 8 格。",
                "扩散炮台：本队玩家潜行右键发射载人 TNT，飞行期间实时显示剩余引信。",
                "掠夺之旗：持旗右键方块，重设所属掠夺者哨塔的固守点。",
                "批量操作：酿造药棚与粮屯支持 Shift + 左键一次排队或取出最多 5 份。",
                "观察者空中指挥：右键远程管理 1 座己方建筑，按 Shift 提前返回。",
            ),
        )

        placeBack(this, viewer)
    }

    private fun card(slot: Int, icon: Item, name: String, color: ChatFormatting, rows: List<String>) {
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
