package shina.wallwarRebirth.match.lobby.notices

import net.minecraft.world.item.Items
import shina.wallwarRebirth.match.lobby.UpdateEntry
import shina.wallwarRebirth.match.lobby.UpdateNotice

internal val updateNotice116 = UpdateNotice(
    version = "1.1.6",
    icon = Items.DEEPSLATE_IRON_ORE,
    entries = listOf(
        UpdateEntry(
            Items.FURNACE,
            "矿物反应堆",
            listOf(
                "基础生命上限降至30点。",
                "强化模块改为生命上限和当前生命各增加10点。",
                "强化模块2每10秒回复1点生命。",
            ),
        ),
        UpdateEntry(
            Items.SKELETON_SPAWN_EGG,
            "唤灵·骷髅",
            listOf("基础生产间隔从30秒缩短至25秒。"),
        ),
        UpdateEntry(
            Items.CROSSBOW,
            "弩架",
            listOf("1至3级的生命上限分别改为10、15、20点。"),
        ),
        UpdateEntry(
            Items.IRON_PICKAXE,
            "建筑挖掘",
            listOf(
                "进食或使用物品会中断当前的建筑挖掘。",
                "使用物品期间无法对建筑累积挖掘进度。",
            ),
        ),
        UpdateEntry(
            Items.DEEPSLATE_COPPER_ORE,
            "竞技场矿区",
            listOf(
                "中矿总量增至原来的3倍，均分在中央附近的两座矿堆。",
                "矿量与间距随地图大小调整。",
                "深层矿从同一处向外生成，修复矿堆中间的裂缝。",
                "地表散矿优先在两队基地附近的对应位置成对生成。",
            ),
        ),
        UpdateEntry(
            Items.SPYGLASS,
            "俯瞰视角",
            listOf("超级武器和「战术标记」可自由转动视角，飞行高度固定。"),
        ),
        UpdateEntry(
            Items.COMPASS,
            "工坊械师",
            listOf("「战术标记」的俯瞰时限结束后，退出视角并进入60秒冷却。"),
        ),
    ),
)
