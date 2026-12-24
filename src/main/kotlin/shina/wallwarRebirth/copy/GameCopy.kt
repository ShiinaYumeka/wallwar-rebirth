package shina.wallwarRebirth.copy

import shina.wallwarRebirth.rules.MatchRules

object GameCopy {
    private val buildings = mapOf(
        "base" to listOf(
            "生产基础资源，存入团队仓库",
            "只承受 20% 的爆炸建筑伤害，向下取整",
            "每局可在基地面板发动一次背水一战",
        ),
        "wall" to listOf(
            "阻挡敌人前进",
            "只承受 20% 的爆炸建筑伤害，向下取整",
            "唤灵·蜘蛛会绕过城墙",
        ),
        "tower" to listOf(
            "射程 12/16/20 格，每 ${MatchRules.TOWER_INTERVAL.joinToString("/") { MatchRules.secondsText(it) }} 秒射击一次",
            "箭速 2/3/4，基础伤害 2",
            "没有可直射的目标时，可射掉挡路的木板",
        ),
        "hive" to listOf(
            "建成自带 1 只守卫蜂，最多 ${MatchRules.HIVE_CAPACITY.joinToString("/")} 只",
            "每 ${MatchRules.HIVE_BROOD_SECONDS.joinToString("/")} 秒孵化一只，满巢停产",
            "警戒半径 ${MatchRules.HIVE_RADIUS.joinToString("/")} 格，优先玩家和唤灵，其次建筑",
            "每 ${MatchRules.secondsText(MatchRules.HIVE_ATTACK_TICKS)} 秒蜇击，生物伤害 ${MatchRules.HIVE_STING.toInt()}，建筑伤害 ${MatchRules.HIVE_SIEGE}",
            "远离蜂巢或生命降至 ${MatchRules.HIVE_RETREAT_HP.toInt()} 时撤回，受伤返巢休养 ${MatchRules.HIVE_RECOVERY_TICKS / 20} 秒",
        ),
        "tesla" to listOf(
            "每 5/4/3 秒电击 16 格内的敌人",
            "闪电伤害 6/10/14，优先打玩家",
            "跳过已有蓄风的敌人",
            "给予蓄风 10 秒，玩家减半",
            "命中玩家：失明、缓慢 V 各 1 秒",
            "挖掘疲劳 I、虚弱 I 各 5 秒",
        ),
        "barracks" to listOf(
            "消耗资源生产唤灵",
            "材料不足时暂停计时",
            "2 级生产间隔为 ⅔，3 级减半",
        ),
        "cannon" to listOf(
            "射程 ${MatchRules.CANNON_RANGE.joinToString("/") { it.toInt().toString() }} 格，每 ${MatchRules.CANNON_INTERVAL.joinToString("/") { MatchRules.secondsText(it) }} 秒发射 TNT",
            "中心伤害 ${MatchRules.CANNON_CENTER_DAMAGE.joinToString("/") { it.toInt().toString() }}，建筑伤害 ${MatchRules.CANNON_CENTER_DAMAGE.joinToString("/") { MatchRules.blastDamage(it).toString() }}",
            "优先打唤灵，其次是玩家和建筑",
        ),
        "relay" to listOf(
            "矿工可在此交矿，左键召集最近矿工，Shift+左键召集全部",
            "放置时额外生成 1 只矿工僵尸",
            "可打开本队商店",
        ),
        "farmland" to listOf(
            "放置时生成 1 名农民",
            "农田间距 30 格，农户放置时为 20 格",
            "闲置时可让村民转职为农民，也可右键任意村民直接指派",
            "每 ${MatchRules.FARMLAND_GROWTH_SECONDS.joinToString("/")} 秒生长 1 个阶段",
            "持锄右键农民可交付锄头，右键村民可打开工作指派界面",
        ),
        "library" to listOf(
            "每队限 1 座，不能升级",
            "面板可召集空闲唤灵·村民，无空闲时召集最近农民转职",
            "管理员巡逻连通己方建筑积累记录（最高 60 点），单座冷却 90 秒",
            "记录点按两站水平直线距离给倍率：<6/6~7/8~13/≥14 格为 ×0.5/1.0/1.5/2.0",
            "批量写书，每本耗小麦 ×2、记录点 ×4，耗时 12 秒起最快 4 秒",
            "默认【产书入库】直接入团队仓库；可切换【供给书架】（每 3 本制 1 架）",
            "回收槽放入附魔台掉落的普通书，供给书架时每 3 本直接复用",
        ),
        "enchanting_table" to listOf(
            "每队限 1 座，由图书管理员摆放书架升级（0/8/16 个）",
            "升至 2/3 级时立即回复 20 点生命",
            "自动为 8/16/24 格内有装备己方唤灵随机附魔（每只限 1 次）",
            "每只消耗 1/2/3 青金石，含护甲时消耗翻倍",
            "优先扣附魔台存槽，再扣团队仓库",
            "玩家花 4 个青金石洗主手的一件装备",
            "被摧毁或拆除时按已摆书架数掉落 2 倍普通书",
        ),
        "granary" to listOf(
            "每 10 秒按我方农田总等级（上限 9）产出独立【食物】（上限 120）",
            "食物储量 0~39 / 40~79 / 80~120 为 1 / 2 / 3 档，产速倍率 ×1 / ×1.5 / ×2",
            "每 3 秒治疗 12/18/24 格内受伤友方唤灵，回复 2/4/6 点",
            "每次触发消耗 1/2/3 份食物，同一目标 3 秒内不叠加",
            "面板可用 6 份食物取出 1 个全麦面包（Shift + 左键最多取 5 个）",
        ),
        "scarecrow" to listOf(
            "嘲讽 10/14/18 格内主动索敌的敌方唤灵",
            "强化 I 施加缓慢与虚弱，强化 II 脱战回血",
            "扩散使嘲讽与威慑半径扩大 50%",
        ),
        "brewing_shed" to listOf(
            "每队限 1 座，购买需已放置的大图书馆",
            "消耗小麦排队炼药，优先取用面板暂存",
            "同一时间炼制一瓶，完成后自动入库",
            "治疗和增益仅对友方生效，伤害和减益仅对敌方生效",
            "存活时解锁 2 级哨塔生产唤灵·女巫",
        ),
        "pillager" to listOf(
            "生产掠夺者系唤灵",
            "2 级生产间隔为 ⅔，3 级减半",
            "固守时在固守点 32 格内巡逻",
            "固守期间生产间隔 +50%",
        ),
        "workshop" to listOf(
            "解锁晶化反应炉、晶核制导炮",
            "解锁传送尖塔、晶震装置和重甲尸壳",
            "基地基础出钻概率由 10% 提至 12%",
        ),
        "crystal_furnace" to listOf(
            "每队限 1 座",
            "每批消耗铜锭、铁锭合计 8 个",
            "优先各取 4 个，不足时用另一种补齐",
            "20 秒后产出红石和青金石各 4 个",
            "额外出钻概率 20/30/40%",
            "产物存入团队仓库，超出容量的作废",
            "关闭后仍完成当前批次",
        ),
        "guided_cannon" to listOf(
            "每队限 1 座",
            "16 格内伤建筑，32 格内伤敌方生物",
            "中心伤害 ${MatchRules.GUIDED_CANNON_CENTER_DAMAGE.toInt()}，建筑伤害 ${MatchRules.blastDamage(MatchRules.GUIDED_CANNON_CENTER_DAMAGE)}",
            "摧毁范围内的非建筑木板",
            "在面板开炮，左键选点，再按左键确认",
            "潜行取消，确认后进入冷却",
            "冷却 600/500/400 秒",
        ),
        "teleport_spire" to listOf(
            "每队限 1 座，冷却 480/400/320 秒",
            "将使用者和跟随的同队唤灵送往安全落点",
            "没有安全落点的唤灵留在原地",
            "在面板启动，左键选点，再按左键确认",
            "潜行取消，确认后进入冷却",
        ),
        "quake" to listOf(
            "每 3/2/1 秒震击 24 格内的敌人",
            "溅射半径 3 格，基础伤害 5",
            "只攻击玩家和唤灵，可隔墙攻击",
            "唤灵每次被命中后易伤 +1，上限 30",
            "同队晶震装置共用易伤",
        ),
        "mineral_reactor" to listOf(
            "开局位于两侧角矿，固定 3 级",
            "点击占领，派无职业村民前往接管",
            "占领后也不会扩大己方建筑放置范围",
            "未被占领时生命最低降至 ${MatchRules.MINERAL_REACTOR_NEUTRAL_MIN_HEALTH}/${MatchRules.MINERAL_REACTOR_HEALTH}，占领后才可摧毁",
            "矿物种类与 3 级基地相同，存入团队仓库",
            "基础生产间隔 ${MatchRules.secondsText(MatchRules.MINERAL_REACTOR_PRODUCTION_TICKS)} 秒",
            "宝藏先生占领后，基础间隔改为 ${MatchRules.secondsText(MatchRules.TREASURE_REACTOR_PRODUCTION_TICKS)} 秒",
            "可被夺取，摧毁后本局消失",
        ),
        "wonder" to listOf(
            "尚未上线",
        ),
    )

    private val monsters = mapOf(
        "zombie" to listOf(
            "近战亡灵",
        ),
        "skeleton" to listOf(
            "远程亡灵，弓射程 15 格",
            "箭矢初速 +50%",
        ),
        "spider" to listOf(
            "近战唤灵，无视城墙",
        ),
        "golem" to listOf(
            "重装近战，可用铁锭修复 8 点生命",
        ),
        "miner_zombie" to listOf(
            "挖满 ${MatchRules.MINER_CARGO} 块矿后交回基地或传输装置",
            "右键友方矿工可打开指派界面，指定前往基地或传输装置附近挖矿",
            "每交 2 块矿，触发一次基地生产；铁镐附效率/时运均生效",
            "遇敌军或防御塔自动避险撤离，并规避危险矿区",
        ),
        "husk" to listOf(
            "只攻击敌方建筑，移动速度降低 25%",
            "击退抗性 ${(MatchRules.HUSK_KNOCKBACK_RESISTANCE * 100).toInt()}%",
        ),
        "armored_husk" to listOf(
            "只攻击敌方建筑，移动速度降低 25%",
            "击退抗性 ${(MatchRules.ARMORED_HUSK_KNOCKBACK_RESISTANCE * 100).toInt()}%",
            "需要晶核工坊，阵亡时装备不掉落",
        ),
        "death_knight" to listOf(
            "持铁剑近战，每轮生产 ${MatchRules.DEATH_KNIGHT_BATCH} 只",
        ),
        "creeper" to listOf(
            "生命过半时只主动索敌建筑",
            "半血及以下也会锁定玩家和唤灵",
            "接近目标或生命归零时开始引爆",
            "引信 1.5 秒",
        ),
        "charged_creeper" to listOf(
            "行动与苦力怕相同，爆炸伤害翻倍",
            "接近目标或生命归零时开始引爆",
            "引信 1.5 秒",
        ),
        "zombie_warrior" to listOf(
            "穿铜甲、持铜剑，阵亡时装备不掉落",
        ),
        "villager" to listOf(
            "生命 40，遇敌自动撤向己方防御建筑绕行避险，脱险后继续原工作",
            "右键友方村民可打开指派界面，自由分派至农田、大图书馆或反应堆",
            "农民优先照看本职农田，空闲时仅帮忙收附近无人看管的农田，不抢他人田",
            "图书管理员巡逻连通建筑积累记录，默认产书入库，也可供给书架",
        ),
        "pillager" to listOf(
            "弩射程 8 格，可提前装填",
            "遇敌贴近或空弩时尝试后撤",
            "后撤冷却 10 秒，期间可原地装填",
        ),
        "vindicator" to listOf(
            "持铁斧近战",
        ),
        "illusioner" to listOf(
            "弓射程 15 格，会施展失明和幻象",
        ),
        "evoker" to listOf(
            "20 格内有敌人时拉开距离，以尖牙攻击",
            "3 格内放环形尖牙，10 格内放直线尖牙",
            "更远时在目标脚下施法",
            "接近目标建筑至 24 格时召唤恼鬼",
            "每 ${MatchRules.EVOKER_VEX_COOLDOWN_SECONDS} 秒召唤 1 只，最多同时存活 ${MatchRules.EVOKER_VEX_LIMIT} 只",
        ),
        "vex" to listOf(
            "由唤魔者召唤，空闲时在主人附近飞行",
            "优先攻击主人指定的建筑",
            "自行索敌顺序：建筑 → 唤灵 → 玩家",
        ),
        "witch" to listOf(
            "需己方有存活的酿造药棚",
            "优先用药水治疗 10 格内的受伤友方唤灵",
            "治疗和攻击共用 2 秒投药冷却",
            "远处优先缓慢，近处优先虚弱",
            "敌人进入 6 格时撤往己方防御建筑",
            "撤离最多持续 4 秒，敌人离开 10 格后可再次撤离",
        ),
        "ravager" to listOf(
            "掠夺模式下只攻击建筑",
            "所属哨塔切换固守后改为巡逻",
        ),
    )

    private val modules = mapOf(
        "reinforce" to listOf(
            "装入强化 I 槽，效果见建筑面板",
        ),
        "reinforce2" to listOf(
            "装入强化 II 槽，效果见建筑面板",
        ),
        "diffusion" to listOf(
            "装入扩散槽，效果见建筑面板",
        ),
    )

    val generalSummonRules = listOf(
        "默认优先反击，空闲时主动索敌",
        "16 格内依次锁定敌方建筑、唤灵、玩家",
        "附近无敌人时，转向全图最近的敌方建筑",
        "可反击隐身玩家，主动索敌会跳过他们",
        "固守时在指定点 32 格内巡逻",
        "优先保护被攻击的友方建筑，其次打唤灵和玩家",
        "受困时，近战唤灵可垫木板脱困或拆掉挡路的木板",
    )

    fun buildingLines(id: String): List<String> = buildings[id].orEmpty()

    fun monsterLines(id: String): List<String> = monsters[id].orEmpty()

    fun moduleLines(kind: String): List<String> = modules[kind].orEmpty()
}
