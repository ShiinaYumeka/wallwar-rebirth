package shina.wallwarRebirth.match.lobby.notices

import net.minecraft.world.item.Items
import shina.wallwarRebirth.match.lobby.UpdateEntry
import shina.wallwarRebirth.match.lobby.UpdateNotice

internal val updateNotice122 = UpdateNotice(
    version = "1.2.2",
    icon = Items.BEE_NEST,
    entries = listOf(
        UpdateEntry(
            Items.BEE_NEST,
            "新增防御建筑「蜂巢」",
            listOf(
                "花费 32 小麦建造，升至二、三级分别需要 32、48 小麦。占地 5×5。",
                "建成自带 1 只守卫蜂。各级每 18 / 15 / 12 秒补充一只，最多容纳 2 / 3 / 4 只。",
                "警戒半径为 10 / 12 / 14 格。蜂群优先攻击敌方玩家和唤灵，再攻击敌方建筑。",
                "每 1.5 秒蜇击一次，对生物造成 3 点伤害，对建筑造成 1 点伤害。",
            ),
        ),
        UpdateEntry(
            Items.HONEYCOMB,
            "蜂群出战与返巢",
            listOf(
                "守卫蜂生命降至 3 点或飞出警戒圈 3 格时撤回。受伤返巢休养 8 秒，阵亡后重新孵化。",
                "敌方战斗唤灵可以反击守卫蜂。蜜蜂会尝试翻越矮墙，遇到封闭目标会转攻其他敌人。",
                "多座蜂巢错峰出蜂，共享同巢路线，降低集中交战时的寻路开销。",
            ),
        ),
        UpdateEntry(
            Items.SPYGLASS,
            "观察者「空中指挥」",
            listOf(
                "俯瞰战场 10 秒，瞄准己方建筑右键打开面板，可升级、调整生产和操作模块。",
                "远程操作期间无法购物，右键己方基地只打开基地总览。",
                "按 Shift 或时间耗尽后关闭面板并返回原位。冷却缩短至 30 秒。",
                "手持技能物品仍可查看双方存活唤灵数量。",
            ),
        ),
        UpdateEntry(
            Items.SHIELD,
            "城主「防御阵型」",
            listOf(
                "冷却从 120 秒缩短至 90 秒。",
                "仍可保护 16 格内的己方弩架和电塔，持续 25 秒。",
            ),
        ),
        UpdateEntry(
            Items.STONE_BRICKS,
            "建筑防护与爆炸判定",
            listOf(
                "修复玩家能挖掘屋顶和基座的问题。攻击建筑时请瞄准核心或可挖掘的墙柱。",
                "爆炸波及核心、侧墙、屋顶或基座均能造成伤害。同一次爆炸对每座建筑只扣一次生命。",
                "苦力怕爆炸可同时伤及范围内的多座敌方建筑，投掷 TNT 也能伤及敌方基地。",
            ),
        ),
        UpdateEntry(
            Items.DISPENSER,
            "调整普通炮台伤害和射速",
            listOf(
                "各级中心伤害从 20 / 30 / 40 调至 10 / 20 / 30，发射间隔从 10 秒缩短到 9 秒。",
                "建筑伤害仍按中心伤害的 25% 计算，普通炮弹为 3 / 5 / 8，载人炮弹为 3 / 6 / 9。",
                "晶核制导炮仍为中心伤害 120、建筑伤害 30，手投 TNT 的伤害也保持不变。",
            ),
        ),
        UpdateEntry(
            Items.BLUE_ICE,
            "冰封高地 · 沿山路争夺峰顶",
            listOf(
                "调整山脊、盘山路和登顶入口。山腰有伴生矿，山顶保留整片深层富矿。",
                "冰墙生命降至 30 点。普通建筑不能隔着断崖或完整冰墙向峰顶延伸。",
            ),
        ),
        UpdateEntry(
            Items.MOSSY_STONE_BRICKS,
            "苔石遗迹 · 神庙与两翼矿院",
            listOf(
                "中央广场建起神庙，周围四堆矿缩小并改为浅层矿。两翼增矿，东西外环各新增一处深层矿。",
                "扩大隐藏矿院，院内改为深层矿，封闭侧面捷径。击破 20 点生命的腐木栅栏即可进入。",
                "调整街区残墙和散矿布局，为外线推进留出更多空间。",
            ),
        ),
        UpdateEntry(
            Items.MOSS_BLOCK,
            "地形与建筑连通",
            listOf(
                "冰封高地与苔石遗迹的装饰可破坏，建造时可清理占地内的装饰。",
                "两图的普通建筑需沿可达路线延伸，指挥官独立放置的兵营不受连通限制。",
                "改善唤灵绕过残墙、前往矿点和利用新通路时的寻路。",
            ),
        ),
    ),
)
