package shina.wallwarRebirth.copy

import shina.wallwarRebirth.rules.MatchRules

object GameCopy {
    private val buildingTags = mapOf(
        "base" to "阵营核心 · 持续产矿并解锁全队商店",
        "wall" to "前排屏障 · 低耗阻挡敌人与吸收爆炸",
        "tower" to "常规防空/点杀 · 稳定直射唤灵与玩家",
        "hive" to "农业蜂群防塔 · 孵化剧毒蜜蜂巡逻护阵",
        "tesla" to "反玩家高压电塔 · 强控失明缓慢与虚弱",
        "barracks" to "常规出兵建筑 · 消耗矿物生产主力唤灵",
        "cannon" to "抛物线曲射重炮 · 群体轰炸与跨墙拆塔",
        "relay" to "矿区前哨 · 矿工就近交矿并可直开商店",
        "farmland" to "农业经济基础 · 绑定农民持续产出小麦",
        "library" to "农业产书核心 · 巡逻写书入库或供书架",
        "enchanting_table" to "农矿合流强化 · 自动附魔唤灵与洗词条",
        "granary" to "农业续航后勤 · 群体回血与换全麦面包",
        "scarecrow" to "农业嘲讽肉盾 · 吸引敌方唤灵保护后排",
        "brewing_shed" to "农业高阶支援 · 炼制阵营药水并解锁女巫",
        "pillager" to "农业系出兵塔 · 生产掠夺者并支持固守",
        "workshop" to "矿业科技枢钮 · 解锁高阶设施与提钻率",
        "crystal_furnace" to "资源转化炉 · 铁铜批量转化红石青金石钻石",
        "guided_cannon" to "超级战略武器 · 全图定点高伤核爆打击",
        "teleport_spire" to "超级战略武器 · 携带随行唤灵全图空降",
        "quake" to "穿墙范围强攻 · 高血目标优先并叠易伤",
        "mineral_reactor" to "中立资源据点 · 无职业村民占领后高速产矿",
    )

    private val buildingFootprints = mapOf(
        "base" to "7×7",
        "wall" to "1×9",
        "tower" to "1×1",
        "hive" to "1×1",
        "tesla" to "3×3",
        "barracks" to "7×7",
        "cannon" to "1×1",
        "relay" to "3×3",
        "farmland" to "7×7",
        "library" to "11×9",
        "enchanting_table" to "9×9",
        "granary" to "7×7",
        "scarecrow" to "5×5",
        "brewing_shed" to "7×7",
        "pillager" to "7×7",
        "workshop" to "9×9",
        "crystal_furnace" to "7×7",
        "guided_cannon" to "9×9",
        "teleport_spire" to "9×9",
        "quake" to "5×5",
        "mineral_reactor" to "5×5",
    )

    private val monsterTags = mapOf(
        "zombie" to "低费基础近战 · 兵营常规前排",
        "skeleton" to "低费远程弓手 · 15 格高速箭矢压制",
        "spider" to "绕墙突袭近战 · 无视城墙切入后排",
        "golem" to "重装拆迁核心 · 高血高甲可用铁锭修复",
        "miner_zombie" to "经济采矿单位 · 挖矿交仓并可右键指派",
        "husk" to "高血攻城肉盾 · 只打建筑且抗击退",
        "armored_husk" to "重甲攻城坦克 · 免疫击退（需晶核工坊）",
        "death_knight" to "爆发脆皮剑群 · 每轮 3 只高频突击",
        "creeper" to "自爆破墙专家 · 优先爆破敌方建筑",
        "charged_creeper" to "高压毁灭自爆 · 双倍爆炸伤害拆防线",
        "zombie_warrior" to "铜装精锐近战 · 兼顾坦度与近战输出",
        "villager" to "全能功能村民 · 种田、写书、占点与修桥",
        "pillager" to "农业基础射手 · 8 格连弩并会拉扯后撤",
        "vindicator" to "高伤斧兵近战 · 农业线主力近战输出",
        "illusioner" to "致盲干扰射手 · 施放失明与分身扰敌",
        "evoker" to "召唤尖牙法师 · 召唤穿墙恼鬼拆防御塔",
        "vex" to "穿墙飞行单位 · 唤魔者召唤直切目标建筑",
        "witch" to "群体奶妈辅控 · 奶友军砸减益（需酿造药棚）",
        "ravager" to "超高血巨兽 · 200 血强推防线或固守巡逻",
        "bee" to "剧毒飞行守卫 · 蜂巢升级可提高伤害并延长中毒",
    )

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
            "建成自带 1 只唤灵·蜜蜂，最多 ${MatchRules.HIVE_CAPACITY.joinToString("/")} 只",
            "每 ${MatchRules.HIVE_BROOD_SECONDS} 秒孵化一只，基础警戒半径 ${MatchRules.HIVE_RADIUS} 格",
            "唤灵·蜜蜂 ${MatchRules.HIVE_BEE_HEALTH.toInt()} 点生命，每 1.5 秒蜇击一次，对建筑造成 1 点伤害",
            "蜇击造成 ${MatchRules.HIVE_STING.joinToString("/")} 点伤害，附加 ${MatchRules.HIVE_POISON_SECONDS.joinToString("/")} 秒中毒 I，对亡灵也有效",
            "留守蜂生命低于 30% 或远离蜂巢时撤回，受伤返巢休养 8 秒",
            "巢毁后存活的蜜蜂全部出征，出征后不返巢",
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
            "专业农耕锄附效率 II 和时运 I，农民每次收割有 1/3 概率多收 1 个小麦",
        ),
        "library" to listOf(
            "可建多座，每馆 1 名管理员，不能升级",
            "面板可召集空闲唤灵·村民，无空闲时召集最近农民转职",
            "只记录本馆水平半径 ${MatchRules.LIBRARY_RECORD_RADIUS} 格内的己方建筑，最多 60 点，单座冷却 90 秒",
            "记录点按两站水平直线距离给倍率：<6/6~7/8~13/≥14 格为 ×0.5/1.0/1.5/2.0",
            "批量写书，每本耗小麦 ×2、记录点 ×4，耗时 12 秒起最快 4 秒",
            "默认「产书入库」直接入团队仓库；可切换「供给书架」（每 3 本制 1 架）",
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
            "每 10 秒按我方农田总等级（上限 9）产出独立「食物」（上限 120）",
            "食物储量 0~39 / 40~79 / 80~120 为 1 / 2 / 3 档，产速倍率 ×1 / ×1.5 / ×2",
            "每 3 秒治疗 12/18/24 格内受伤友方唤灵，回复 2/4/6 点",
            "每次触发消耗 1/2/3 份食物，同一目标 3 秒内不叠加",
            "面板可用 6 份食物取出 1 个全麦面包（Shift + 左键最多取 5 个）",
            "右键喂食受伤的己方村民或哨塔兵，立即回复 ${MatchRules.FULL_BREAD_HEAL} 点生命",
        ),
        "scarecrow" to listOf(
            "嘲讽 10/14/18 格内主动索敌的敌方唤灵",
            "强化 I 使嘲讽与威慑半径扩大 50%，强化 II 脱战回血",
            "扩散使范围内敌方唤灵获得缓慢 I 和虚弱 I",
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
            "绿色表示自动转化已开启，灰色表示已关闭",
            "左键切换，关闭后完成当前批次再停机",
        ),
        "guided_cannon" to listOf(
            "每队限 1 座",
            "16 格内伤建筑，32 格内伤敌方生物",
            "中心伤害 ${MatchRules.GUIDED_CANNON_CENTER_DAMAGE.toInt()}，建筑伤害 ${MatchRules.blastDamage(MatchRules.GUIDED_CANNON_CENTER_DAMAGE)}",
            "摧毁范围内的非建筑木板",
            "在面板开炮，左键选点，再按左键确认",
            "开炮前潜行取消，确认后进入冷却",
            "开炮者跟随炮弹，爆炸 2 秒后返回炮旁，潜行可提前返回",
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
            "固定 3 级中立建筑，位置随地图地形分布",
            "右键面板点击占领，派无职业村民前往接管",
            "占领后不会扩大己方建筑放置范围",
            "未被占领时生命最低降至 ${MatchRules.MINERAL_REACTOR_NEUTRAL_MIN_HEALTH}/${MatchRules.MINERAL_REACTOR_HEALTH}，占领后才可摧毁",
            "矿物种类与 3 级基地相同，存入团队仓库",
            "基础生产间隔 ${MatchRules.secondsText(MatchRules.MINERAL_REACTOR_PRODUCTION_TICKS)} 秒",
            "宝藏先生占领后，基础间隔改为 ${MatchRules.secondsText(MatchRules.TREASURE_REACTOR_PRODUCTION_TICKS)} 秒",
            "可被夺取，摧毁后本局消失",
        ),
    )

    private const val CONVERSION = "击杀敌方村民后，将其转化为己方僵尸村民，属性与埃德加博士的特殊僵尸相同"
    private const val FEEDING = "可由己方玩家右键喂食全麦面包，立即回复 ${MatchRules.FULL_BREAD_HEAL} 点生命"

    private val monsters = mapOf(
        "zombie" to listOf(
            CONVERSION,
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
            CONVERSION,
            "挖满 ${MatchRules.MINER_CARGO} 块矿后交回基地或传输装置",
            "右键友方矿工可打开指派界面，指定前往基地或传输装置附近挖矿",
            "每交 2 块矿，触发一次基地生产；铁镐附效率/时运均生效",
            "遇敌军或防御塔自动避险撤离，并规避危险矿区",
        ),
        "husk" to listOf(
            CONVERSION,
            "只攻击敌方建筑，移动速度降低 25%",
            "击退抗性 ${(MatchRules.HUSK_KNOCKBACK_RESISTANCE * 100).toInt()}%",
        ),
        "armored_husk" to listOf(
            CONVERSION,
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
            CONVERSION,
            "穿铜甲、持铜剑，阵亡时装备不掉落",
        ),
        "villager" to listOf(
            FEEDING,
            "生命 40，遇敌自动撤向己方防御建筑绕行避险，脱险后继续原工作",
            "右键友方村民可打开指派界面，自由分派至农田、大图书馆、反应堆或断桥",
            "无职业村民可消耗自身占领反应堆，或修复坍塌桥梁（修好后获 30 秒无敌）",
            "无职业村民空闲时修复友方建筑，每 10 秒回复 1 点生命，城墙与稻草人除外",
            "农民优先照看本职农田，空闲时仅帮忙收附近无人看管的农田，不抢他人田",
            "图书管理员只记录所属馆周围 32 格内的己方建筑，可写书入库或供给书架",
        ),
        "pillager" to listOf(
            FEEDING,
            "弩射程 8 格，可提前装填",
            "遇敌贴近或空弩时尝试后撤",
            "后撤冷却 10 秒，期间可原地装填",
        ),
        "vindicator" to listOf(
            FEEDING,
            "持铁斧近战",
        ),
        "illusioner" to listOf(
            FEEDING,
            "弓射程 15 格，会施展失明和幻象",
        ),
        "evoker" to listOf(
            FEEDING,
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
            FEEDING,
            "需己方有存活的酿造药棚",
            "优先用药水治疗 10 格内的受伤友方唤灵",
            "治疗和攻击共用 2 秒投药冷却",
            "远处优先缓慢，近处优先虚弱",
            "敌人进入 6 格时撤往己方防御建筑",
            "撤离最多持续 4 秒，敌人离开 10 格后可再次撤离",
        ),
        "ravager" to listOf(
            FEEDING,
            "掠夺模式下只攻击建筑",
            "所属哨塔切换固守后改为巡逻",
        ),
        "bee" to listOf(
            "由蜂巢孵化，飞行无视地形，生命 ${MatchRules.HIVE_BEE_HEALTH.toInt()}",
            "每 1.5 秒蜇击一次，随蜂巢等级造成 ${MatchRules.HIVE_STING.joinToString("/")} 点伤害，附加 ${MatchRules.HIVE_POISON_SECONDS.joinToString("/")} 秒中毒 I（对亡灵有效）",
            "对敌方建筑造成 1 点伤害，敌方唤灵可反击",
            "留守蜂低于 30% 血或超出警戒圈 3 格时返巢休养 8 秒",
            "蜂巢装扩散模块后溢出蜜蜂、或巢毁后存活蜜蜂会直接出征且不再返巢",
        ),
    )

    private val modules = mapOf(
        "reinforce" to listOf(
            "打开建筑面板，鼠标拿起本模块左键点击「强化模块 I」槽装配",
            "装配后不可拆卸，各建筑具体加成见建筑面板或图鉴",
        ),
        "reinforce2" to listOf(
            "打开建筑面板，鼠标拿起本模块左键点击「强化模块 II」槽装配",
            "装配后不可拆卸，各建筑具体加成见建筑面板或图鉴",
        ),
        "diffusion" to listOf(
            "打开建筑面板，鼠标拿起本模块左键点击「扩散模块」槽装配",
            "装配后不可拆卸，各建筑具体特殊效果见建筑面板或图鉴",
        ),
    )

    val generalSummonRules = listOf(
        "默认优先反击，空闲时主动索敌",
        "16 格内依次锁定敌方建筑、唤灵、玩家",
        "附近无敌人时，转向全图最近的敌方建筑",
        "可反击隐身玩家，主动索敌会跳过他们",
        "固守时在指定点 32 格内巡逻",
        "优先保护被攻击的友方建筑，其次打唤灵和玩家",
        "受困时，近战唤灵可拆掉挡路木板，或沿可达地形绕行",
    )

    fun buildingTag(id: String): String? = buildingTags[id]

    fun buildingFootprint(id: String): String? = buildingFootprints[id]

    fun monsterTag(id: String): String? = monsterTags[id]

    fun buildingLines(id: String): List<String> = buildings[id].orEmpty()

    fun monsterLines(id: String): List<String> = monsters[id].orEmpty()

    fun moduleLines(kind: String): List<String> = modules[kind].orEmpty()
}
