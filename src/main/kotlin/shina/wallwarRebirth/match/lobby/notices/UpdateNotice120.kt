package shina.wallwarRebirth.match.lobby.notices

import net.minecraft.world.item.Items
import shina.wallwarRebirth.match.lobby.UpdateEntry
import shina.wallwarRebirth.match.lobby.UpdateNotice

internal val updateNotice120 = UpdateNotice(
    version = "1.2.0",
    icon = Items.ENCHANTING_TABLE,
    entries = listOf(
        UpdateEntry(
            Items.LECTERN,
            "新建筑：大图书馆",
            listOf(
                "农业流派新建筑，每队限 1 座，生命 30，购买消耗小麦 ×24、原木 ×24，不能升级。",
                "可在面板召集无职业唤灵·村民成为图书管理员（若旧馆被拆而管理员存活，新馆将等待其自动回来认领）。",
                "图书管理员按 16 格建筑连通链巡逻己方建筑积累记录点（最高 60 点），受建筑造价、等级与模块加成。",
                "回馆消耗小麦 ×4 与记录 ×5 编写书籍（记录越多速度越快），每 3 本制成 1 个书架搬运至同队附魔台。",
                "面板设有藏书回收槽，放入附魔台掉落的普通书每 3 本可直接凑成书架，无需再次写书。",
            ),
        ),
        UpdateEntry(
            Items.ENCHANTING_TABLE,
            "新建筑：附魔台",
            listOf(
                "农业流派新建筑，每队限 1 座，生命 40，购买消耗钻石 ×4、铁锭 ×48，无需前置。",
                "由同队图书管理员在周围 16 个预留槽实际摆放书架升级：满 8 个升 2 级、满 16 个升 3 级，升级回复 20 点生命。",
                "开启自动附魔后，进入 8 / 16 / 24 格内且持有有效装备的己方唤灵消耗 1 / 2 / 3 青金石随机附魔（每只限 1 次）。",
                "跳过无装备或仅戴队色皮帽的唤灵防止浪费；矿工僵尸的铁镐可受益于效率与时运附魔。",
                "己方玩家可在面板消耗 8 / 16 / 24 青金石为主手武器/工具与身上护甲重新随机附魔，可反复洗词条（保留绑定诅咒）。",
                "附魔台被摧毁或拆除时，按已摆书架数量掉落 2 倍普通书，可回收至大图书馆复用。",
            ),
        ),
        UpdateEntry(
            Items.IRON_CHESTPLATE,
            "护甲保护附魔数值还原",
            listOf(
                "将保护、爆炸保护、弹射物保护与火焰保护的底层减伤公式还原为原版 Minecraft 线性数值。",
                "移除原版战墙数据包附带的低级高额通用减伤，匹配 1~3 级附魔台的成长梯度。",
                "各装备附魔池均加入「耐久」作为稀释词条，平衡多装备唤灵的整体强度。",
            ),
        ),
    ),
)
