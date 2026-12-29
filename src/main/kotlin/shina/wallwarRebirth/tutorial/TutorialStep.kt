package shina.wallwarRebirth.tutorial

import net.minecraft.world.BossEvent

enum class TutorialStep(
    val number: Int,
    val bossText: String,
    val color: BossEvent.BossBarColor = BossEvent.BossBarColor.GREEN,
) {
    WAITING_READY(0, "【新手教程 · 熟图】高空熟悉地形，手持「准备开始教程」右键准备", BossEvent.BossBarColor.BLUE),
    STEP_1_BASE_LV2(1, "【1/10】右键我方基地核心，在「基地总览」将基地升至 2 级（32铁 32铜）"),
    STEP_2A_BARRACKS(2, "【2/10】购买「兵营核心」(24铁)并放置，再切换出征产出第 1 只僵尸"),
    STEP_2B_TOWER(3, "【3/10】购买「弩架核心」(16铜)，放置在远离基地、靠近兵营的标记处"),
    STEP_3_CHAIN_TO_REACTOR(3, "【3/10】利用 16 格延伸规则，把战线拓宽至目标矿物反应堆附近"),
    STEP_4A_PLACE_RELAY(4, "【4/10】把背包里的「传输装置核心」放到绿色标记框内"),
    STEP_4B_MINER_SKILL(4, "【4/10】使用「黄金时刻」(时钟)，挖掘周围矿石或等待矿工交矿（0/10）"),
    STEP_4C_BASE_LV3(4, "【4/10】通过「传输装置」或「便携终端」将基地升至 3 级（64铁 64铜）"),
    STEP_5A_BARRACKS_LV2(5, "【5/10】右键兵营核心，点击经验瓶将兵营升至 2 级（32铁）"),
    STEP_5B_PRODUCE_VILLAGER(5, "【5/10】点选「唤灵·村民」，把背包里的钻石放入兵营左侧材料栏（或团队箱）"),
    STEP_6_CAPTURE_REACTOR(6, "【6/10】右键蓝队矿物反应堆核心，点击「占领」(绿宝石)派村民接管"),
    STEP_7_WALL_DEMO(7, "【7/10】观摩防御演示：城墙承伤、墙顶高地布防与弹道遮挡反面案例", BossEvent.BossBarColor.YELLOW),
    STEP_8A_PLACE_TESLA(8, "【8/10】右键传输装置开商店买「特斯拉塔」(24铜)，放在城墙后方标记处", BossEvent.BossBarColor.RED),
    STEP_8B_MODULE_TWO(8, "【8/10】在传输装置商店买「强化模块 II」(32青金石)，装入电塔「强化模块 II」槽", BossEvent.BossBarColor.RED),
    STEP_8C_UPGRADE_TESLA(8, "【8/10】右键电塔点击「升级」(24铜)升至 2 级，回血并提升火力反杀敌人！", BossEvent.BossBarColor.YELLOW),
    STEP_9_WRECKER_RAID(9, "【9/10】前往东北光柱处，右键「娴熟技巧」隐身双倍拆毁敌方兵营（24HP）", BossEvent.BossBarColor.PURPLE),
    STEP_10_FINAL_PUSH(10, "【10/10】红石爆仓！多建兵营爆兵，摧毁敌方基地核心获胜！", BossEvent.BossBarColor.RED),
    COMPLETED(10, "【新手教程通关】恭喜掌握《战墙·重生》核心玩法！", BossEvent.BossBarColor.GREEN);

    val isFighting: Boolean
        get() = this != WAITING_READY && this != COMPLETED

    val blocksDemolish: Boolean
        get() = this.ordinal in STEP_1_BASE_LV2.ordinal..STEP_9_WRECKER_RAID.ordinal

    val enemyBaseProtected: Boolean
        get() = this.ordinal < STEP_10_FINAL_PUSH.ordinal

    fun progress(): Float = when (this) {
        WAITING_READY -> 0f
        COMPLETED -> 1f
        else -> (number / 10f).coerceIn(0f, 1f)
    }
}
