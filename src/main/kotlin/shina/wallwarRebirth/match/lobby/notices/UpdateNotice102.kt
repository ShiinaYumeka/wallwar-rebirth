package shina.wallwarRebirth.match.lobby.notices

import net.minecraft.world.item.Items
import shina.wallwarRebirth.match.lobby.UpdateEntry
import shina.wallwarRebirth.match.lobby.UpdateNotice

internal val updateNotice102 = UpdateNotice(
    version = "1.0.2",
    icon = Items.CROSSBOW,
    entries = listOf(
        UpdateEntry(
            Items.SKELETON_SPAWN_EGG,
            "骷髅",
            listOf(
                "红石消耗恢复为1个。",
                "生命上限提高至40点。",
                "基础生产间隔改为30秒，2、3级兵营分别为20秒、15秒。",
            ),
        ),
        UpdateEntry(
            Items.IRON_PICKAXE,
            "矿工僵尸",
            listOf(
                "红石消耗降至1个。",
                "基础生产间隔缩短至60秒，2、3级兵营分别为40秒、30秒。",
            ),
        ),
        UpdateEntry(
            Items.WITHER_SKELETON_SPAWN_EGG,
            "骷髅死士",
            listOf("红石消耗降至2个。"),
        ),
        UpdateEntry(
            Items.IRON_GOLEM_SPAWN_EGG,
            "铁傀儡",
            listOf(
                "红石消耗降至4个。",
                "护甲提高至15点。",
            ),
        ),
        UpdateEntry(
            Items.CROSSBOW,
            "弩架",
            listOf(
                "各等级射程均为16格。",
                "1至3级的箭矢速度分别为2、3、4，基础伤害为2点。",
                "射击间隔改为2秒。",
                "购买及两次升级各需铜锭×16。",
                "强化模块2使射击间隔缩短25%，缩短后为1.5秒。",
            ),
        ),
        UpdateEntry(
            Items.BOW,
            "幻术师",
            listOf(
                "调整为2级唤灵。",
                "小麦消耗提高至8个。",
            ),
        ),
        UpdateEntry(
            Items.EVOKER_SPAWN_EGG,
            "唤魔者",
            listOf(
                "调整为3级唤灵。",
                "小麦消耗提高至16个。",
            ),
        ),
        UpdateEntry(
            Items.COMPOSTER,
            "农田",
            listOf(
                "放置后不再自动生成农民。",
                "价格降低为铁锭×24、铜锭×24。",
            ),
        ),
        UpdateEntry(
            Items.FEATHER,
            "驱魔人",
            listOf(
                "在商店购买的剑免费获得亡灵杀手II和节肢杀手II。",
                "被动触发后冷却180秒，冷却期间购买的剑不会获得该附魔。",
                "释放「急速冲刺」时显示被动剩余冷却时间，冷却结束时提示「被动技能已就绪」。",
            ),
        ),
        UpdateEntry(
            Items.HUSK_SPAWN_EGG,
            "尸壳",
            listOf("对建筑伤害降至1点。"),
        ),
        UpdateEntry(
            Items.EXPERIENCE_BOTTLE,
            "破坏手",
            listOf(
                "释放「娴熟技巧」时清除自身的挖掘疲劳与蓄风。",
                "附近8格内有敌方唤灵时才会隐身10秒。",
            ),
        ),
        UpdateEntry(
            Items.BOOK,
            "图鉴",
            listOf(
                "修正建筑图鉴中的强化模块、强化模块2和扩散模块说明，使其对应局内效果。",
                "除生命值外，图鉴中的数值也会通过物品数量显示。",
                "怪物图鉴也以同样方式显示数值。",
            ),
        ),
    ),
)
