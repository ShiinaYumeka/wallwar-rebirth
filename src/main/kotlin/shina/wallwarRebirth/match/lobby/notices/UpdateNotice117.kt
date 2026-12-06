package shina.wallwarRebirth.match.lobby.notices

import net.minecraft.world.item.Items
import shina.wallwarRebirth.match.lobby.UpdateEntry
import shina.wallwarRebirth.match.lobby.UpdateNotice

internal val updateNotice117 = UpdateNotice(
    version = "1.1.7",
    icon = Items.WRITABLE_BOOK,
    entries = listOf(
        UpdateEntry(
            Items.WRITABLE_BOOK,
            "新手教程",
            listOf(
                "在大厅终端新增「新手教程」入口，支持高空熟图与多人结伴开局。",
                "独立教学维度采用起伏平原地形与多槽位隔离，不影响正式对局。",
                "完整涵盖基地升级、兵营扣料、16 格布线、传输矿工、村民占矿、城墙布防、电塔保塔、破坏手偷家与红石爆兵。",
                "优化教学节奏：产兵教学后兵营暂置休整、矿工交矿计入采矿进度、观摩演示期间给予隐身、破坏手环节改为自主突袭。",
            ),
        ),
        UpdateEntry(
            Items.EXPERIENCE_BOTTLE,
            "破坏手",
            listOf(
                "移除被动永久挖掘建筑双倍伤害效果，拆毁返还造价由 20% 提升至 25%。",
                "「娴熟技巧」隐身触发检测半径由 16 格调整为 8 格。",
                "挖掘敌方建筑双倍伤害改为仅在「娴熟技巧」触发的 10 秒隐身期间生效。",
                "技能成功触发隐身时，新增提示文字与音效反馈。",
            ),
        ),
        UpdateEntry(
            Items.FURNACE,
            "矿物反应堆",
            listOf(
                "未被占领时生命最低降至 15/30，无法被提前破坏。",
                "被任意队伍占领后才可被完全摧毁。",
            ),
        ),
        UpdateEntry(
            Items.COMPOSTER,
            "建筑生命调整",
            listOf(
                "农田 1 至 3 级生命统一调整为 20 点。",
                "晶核工坊生命调整为 30 点。",
                "传送尖塔 1 至 3 级生命统一调整为 50 点。",
            ),
        ),
    ),
)
