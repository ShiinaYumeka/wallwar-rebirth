package shina.wallwarRebirth.shop.match

import eu.pb4.sgui.api.ClickType
import eu.pb4.sgui.api.elements.GuiElement
import eu.pb4.sgui.api.elements.GuiElementInterface
import net.minecraft.ChatFormatting
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.EquipmentSlotGroup
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ItemAttributeModifiers
import net.minecraft.world.item.enchantment.Enchantments
import shina.wallwarRebirth.WallwarMod
import shina.wallwarRebirth.building.BuildingDefinition
import shina.wallwarRebirth.building.SuperWeaponAim
import shina.wallwarRebirth.building.BuildingMenus
import shina.wallwarRebirth.building.Buildings
import shina.wallwarRebirth.building.CoreReservations
import shina.wallwarRebirth.match.MatchPersistence
import shina.wallwarRebirth.building.ModuleSlot
import shina.wallwarRebirth.building.SiteCoreBlockEntity
import shina.wallwarRebirth.building.SiteCores
import shina.wallwarRebirth.building.SuperWeapons
import shina.wallwarRebirth.item.BuildingCoreItem
import shina.wallwarRebirth.gui.ItemStackBuilder
import shina.wallwarRebirth.item.ModItems
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.profession.Classes
import shina.wallwarRebirth.profession.ProfessionEffects
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.shop.ShopSession
import shina.wallwarRebirth.shop.element.BaseShopItem
import shina.wallwarRebirth.shop.element.ShopItemWithIndex
import shina.wallwarRebirth.shop.element.ShopLayer
import shina.wallwarRebirth.shop.element.view.ShopItemViewModel
import shina.wallwarRebirth.shop.gui.ShopGui
import shina.wallwarRebirth.util.hideTooltip

object BaseShop {
    enum class Access { CORE, TERMINAL }

    enum class Page(val title: String, val icon: ItemStack, val tabSlot: Int, val summary: String) {
        WAREHOUSE("团队箱", ItemStack(Items.CHEST), 0, "存取本队共享资源（共 2 页）"),
        BUILDING("建筑", ItemStack(Items.BRICKS), 1, "左起按列：资源 / 生产 / 防御 / 炮台 / 超武 / 模块"),
        WEAPON("武器", ItemStack(Items.IRON_SWORD), 2, "武器工具、农耕锄、弓弩、木板与投掷 TNT"),
        ARMOR("护甲", ItemStack(Items.IRON_CHESTPLATE), 3, "铜、铁、钻石护甲与盾牌"),
        BASE("基地总览", ItemStack(Items.BEACON), 8, "基地升级、模块装配、产矿计时与背水一战"),
    }

    private const val ROWS = 3
    private const val PAGE_SLOT = 53
    private val LOCKED_PAGES = setOf(Page.BUILDING, Page.WEAPON, Page.ARMOR)

    fun open(
        player: ServerPlayer,
        site: SiteCoreBlockEntity,
        page: Page = Page.WAREHOUSE,
        sheet: Int = 0,
        access: Access = Access.CORE,
    ) {
        if (!SuperWeaponAim.allowsPanel(player, site)) return
        val inTutorial = shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(player.level())
        if (!inTutorial && Match.phase != Match.Phase.WATCH && Match.phase != Match.Phase.FIGHT && Match.phase != Match.Phase.SETTLE) {
            player.sendSystemMessage(Component.literal("现在不能打开商店"))
            return
        }
        if (!site.isAlly(player)) {
            player.sendSystemMessage(Component.literal("敌方打不开"))
            return
        }
        val remote = SuperWeaponAim.reconActive(player)
        val currentPage = when {
            remote -> Page.BASE
            locked(site, page, access) -> Page.WAREHOUSE
            else -> page
        }
        val goods = listings(currentPage, player)
        val sheets = when (currentPage) {
            Page.WAREHOUSE -> 2
            Page.BASE, Page.BUILDING -> 1
            else -> (goods.maxOfOrNull { it.row / ROWS } ?: 0) + 1
        }
        val current = sheet.coerceIn(0, (sheets - 1).coerceAtLeast(0))
        val items = ArrayList<ShopItemWithIndex>()
        if (!remote) for (tab in Page.entries) {
            items.add(Tab(tab.tabSlot, tab, currentPage, site, access))
        }
        if (currentPage == Page.BUILDING) {
            for ((row, column, item) in goods) {
                items.add(BuildingOffer(buildingSlot(row, column), item, site))
            }
        } else {
            for ((row, column, item, requiresWorkshop, hints) in goods) {
                if (row / ROWS != current) continue
                items.add(Offer(slotOf(row % ROWS, column), item, requiresWorkshop, hints))
            }
            if (sheets > 1) items.add(PageTurn(PAGE_SLOT, site, currentPage, current, sheets, access))
        }
        val reserved = items.map { it.index() }.toSet()
        PageGui(
            ShopSession(useTeamWarehouse = true),
            player,
            listOf(ShopLayer(6, items)),
            currentPage.title,
            site,
            currentPage,
            current,
            reserved,
        ).open()
    }

    fun hasFlux(site: SiteCoreBlockEntity): Boolean =
        !site.moduleStack(ModuleSlot.DIFFUSION).isEmpty

    fun locked(site: SiteCoreBlockEntity, page: Page, access: Access): Boolean =
        access == Access.TERMINAL && !hasFlux(site) && page in LOCKED_PAGES

    private fun slotOf(row: Int, column: Int): Int = (row + 2) * 9 + column

    private fun buildingSlot(row: Int, column: Int): Int = (row + 1) * 9 + column


    private fun listings(page: Page, player: ServerPlayer): List<Listing> = when (page) {
        Page.WEAPON -> listOf(
            tool(0, 0, Items.IRON_SWORD, "iron", MatchRules.SWORD_MATERIAL),
            tool(0, 1, Items.IRON_AXE, "iron", MatchRules.AXE_MATERIAL),
            tool(0, 2, Items.IRON_PICKAXE, "iron", MatchRules.PICKAXE_MATERIAL),
            tool(0, 3, Items.IRON_SHOVEL, "iron", MatchRules.SHOVEL_MATERIAL),
            listing(
                0, 4,
                farmingHoe(player, Items.IRON_HOE, "基础农耕锄", "成为农夫的第一步", ChatFormatting.YELLOW, 3, 1.6, 3.0),
                mapOf(WallwarMod.idOf("iron") to MatchRules.BASIC_HOE_IRON, WallwarMod.idOf("wheat") to MatchRules.BASIC_HOE_WHEAT),
            ),
            tool(0, 6, Items.BOW, "iron", MatchRules.BOW_IRON),
            tool(1, 0, Items.DIAMOND_SWORD, "diamond", MatchRules.SWORD_MATERIAL),
            tool(1, 1, Items.DIAMOND_AXE, "diamond", MatchRules.AXE_MATERIAL),
            tool(1, 2, Items.DIAMOND_PICKAXE, "diamond", MatchRules.PICKAXE_MATERIAL),
            tool(1, 3, Items.DIAMOND_SHOVEL, "diamond", MatchRules.SHOVEL_MATERIAL),
            listing(
                1, 4,
                farmingHoe(player, Items.DIAMOND_HOE, "专业农耕锄", "休养生息，备战待敌。", ChatFormatting.AQUA, 5, 1.8, 3.5, professional = true),
                mapOf(WallwarMod.idOf("wheat") to MatchRules.PROFESSIONAL_HOE_WHEAT),
            ),
            tool(1, 6, Items.CROSSBOW, "iron", MatchRules.CROSSBOW_IRON),
            tool(1, 7, Items.DIAMOND_SPEAR, "diamond", MatchRules.SPEAR_MATERIAL),
            tool(2, 0, Items.COOKED_BEEF, "iron", MatchRules.BEEF_IRON, MatchRules.BEEF_COUNT),
            tool(
                2, 1, Items.OAK_PLANKS, "iron", MatchRules.PLANK_IRON, MatchRules.PLANK_COUNT,
                hints = listOf(
                    shopLine("可临时搭桥、垫脚或作掩体"),
                    shopLine("可被弩架射毁、炮台/TNT 炸毁，或被受困唤灵拆掉"),
                ),
            ),
            tool(2, 6, Items.ARROW, "iron", MatchRules.ARROW_IRON, MatchRules.ARROW_COUNT),
            listing(
                2,
                7,
                shopTnt(),
                mapOf(
                    WallwarMod.idOf("diamond") to MatchRules.SHOP_TNT_DIAMOND,
                    WallwarMod.idOf("redstone") to MatchRules.SHOP_TNT_REDSTONE,
                ),
                requiresWorkshop = true,
            ),
        )
        Page.ARMOR -> listOf(
            tool(0, 0, Items.COPPER_HELMET, "copper", MatchRules.HELMET_MATERIAL),
            tool(0, 1, Items.COPPER_CHESTPLATE, "copper", MatchRules.CHESTPLATE_MATERIAL),
            tool(0, 2, Items.COPPER_LEGGINGS, "copper", MatchRules.LEGGINGS_MATERIAL),
            tool(0, 3, Items.COPPER_BOOTS, "copper", MatchRules.BOOTS_MATERIAL),
            tool(0, 4, Items.SHIELD, "diamond", MatchRules.SHIELD_DIAMOND),
            tool(1, 0, Items.IRON_HELMET, "iron", MatchRules.HELMET_MATERIAL),
            tool(1, 1, Items.IRON_CHESTPLATE, "iron", MatchRules.CHESTPLATE_MATERIAL),
            tool(1, 2, Items.IRON_LEGGINGS, "iron", MatchRules.LEGGINGS_MATERIAL),
            tool(1, 3, Items.IRON_BOOTS, "iron", MatchRules.BOOTS_MATERIAL),
            tool(2, 0, Items.DIAMOND_HELMET, "diamond", MatchRules.HELMET_MATERIAL),
            tool(2, 1, Items.DIAMOND_CHESTPLATE, "diamond", MatchRules.CHESTPLATE_MATERIAL),
            tool(2, 2, Items.DIAMOND_LEGGINGS, "diamond", MatchRules.LEGGINGS_MATERIAL),
            tool(2, 3, Items.DIAMOND_BOOTS, "diamond", MatchRules.BOOTS_MATERIAL),
        )
        Page.BASE, Page.WAREHOUSE -> emptyList()
        Page.BUILDING -> listOf(
            building(0, 0, ModItems.CORE_RELAY, Buildings.RELAY),
            building(1, 0, ModItems.CORE_FARMLAND, Buildings.FARMLAND),
            building(2, 0, ModItems.CORE_LIBRARY, Buildings.LIBRARY),
            building(3, 0, ModItems.CORE_ENCHANTING_TABLE, Buildings.ENCHANTING_TABLE),
            building(4, 0, ModItems.CORE_GRANARY, Buildings.GRANARY),
            building(0, 1, ModItems.CORE_BARRACKS, Buildings.BARRACKS),
            building(1, 1, ModItems.CORE_PILLAGER, Buildings.PILLAGER),
            building(2, 1, ModItems.CORE_WORKSHOP, Buildings.WORKSHOP),
            building(3, 1, ModItems.CORE_CRYSTAL_FURNACE, Buildings.CRYSTAL_FURNACE),
            building(4, 1, ModItems.CORE_BREWING_SHED, Buildings.BREWING_SHED),
            building(0, 2, ModItems.CORE_WALL, Buildings.WALL),
            building(1, 2, ModItems.CORE_TOWER, Buildings.TOWER),
            building(2, 2, ModItems.CORE_TESLA, Buildings.TESLA),
            building(3, 2, ModItems.CORE_SCARECROW, Buildings.SCARECROW),
            building(4, 2, ModItems.CORE_HIVE, Buildings.HIVE),
            building(0, 3, ModItems.CORE_CANNON, Buildings.CANNON),
            building(1, 3, ModItems.CORE_QUAKE, Buildings.QUAKE),
            building(0, 4, ModItems.CORE_GUIDED_CANNON, Buildings.GUIDED_CANNON),
            building(1, 4, ModItems.CORE_TELEPORT_SPIRE, Buildings.TELEPORT_SPIRE),
            listing(0, 5, ItemStack(ModItems.REINFORCE), lapis(MatchRules.MODULE_LAPIS)),
            listing(1, 5, ItemStack(ModItems.REINFORCE_TWO), lapis(MatchRules.MODULE_TWO_LAPIS)),
            listing(2, 5, ItemStack(ModItems.DIFFUSION), lapis(MatchRules.MODULE_DIFFUSION_LAPIS)),
        )
    }

    private fun farmingHoe(
        player: ServerPlayer,
        item: Item,
        name: String,
        description: String,
        color: ChatFormatting,
        attackDamage: Int,
        attackSpeed: Double,
        attackRange: Double,
        professional: Boolean = false,
    ): ItemStack {
        fun line(text: String, color: ChatFormatting) =
            Component.literal(text).withStyle { it.withColor(color).withItalic(false) }
        fun modifier(amount: Double) = AttributeModifier(WallwarMod.idOf("farming_hoe"), amount, AttributeModifier.Operation.ADD_VALUE)
        val rangeText = if (attackRange == attackRange.toInt().toDouble()) attackRange.toInt().toString() else attackRange.toString()
        val attributes = ItemAttributeModifiers.builder()
            .add(Attributes.ATTACK_DAMAGE, modifier(attackDamage - 1.0), EquipmentSlotGroup.MAINHAND)
            .add(Attributes.ATTACK_SPEED, modifier(attackSpeed - 4.0), EquipmentSlotGroup.MAINHAND)
            .add(Attributes.ENTITY_INTERACTION_RANGE, modifier(attackRange - 3.0), EquipmentSlotGroup.MAINHAND)
            .build()
        return ItemStackBuilder.of(item)
            .set(DataComponents.ITEM_NAME, line(name, color))
            .appendLore(line(description, ChatFormatting.GRAY), line("右键交给己方农民，可缩短收割间隔", ChatFormatting.GRAY))
            .appendLore(
                line("主手伤害 $attackDamage · 攻速 $attackSpeed", ChatFormatting.DARK_GREEN),
                line("攻击距离 $rangeText 格", ChatFormatting.DARK_GREEN),
            )
            .set(DataComponents.ATTRIBUTE_MODIFIERS, attributes)
            .hideComponent(DataComponents.ATTRIBUTE_MODIFIERS, true)
            .setEnchantment(player, Enchantments.EFFICIENCY, if (professional) 2 else 1)
            .apply {
                if (professional) {
                    setEnchantment(player, Enchantments.FORTUNE, 1)
                    appendLore(line("农民收割时有 1/3 概率多收 1 个小麦", ChatFormatting.GRAY))
                }
            }
            .build()
    }

    private fun shopLine(text: String, color: ChatFormatting = ChatFormatting.GRAY): Component =
        Component.literal(text).withStyle { it.withColor(color).withItalic(false) }

    private fun shopTnt(): ItemStack {
        val center = MatchRules.SHOP_TNT_CENTER_DAMAGE.toInt()
        val building = MatchRules.blastDamage(MatchRules.SHOP_TNT_CENTER_DAMAGE)
        val reduced = MatchRules.reducedBlastDamage(building)
        val fuse = MatchRules.secondsText(MatchRules.SHOP_TNT_FUSE_TICKS)
        return ItemStackBuilder.of(Items.TNT)
            .appendLore(
                shopLine("右键投掷 · 引信 $fuse 秒 · 需晶核工坊", ChatFormatting.GOLD),
                shopLine("中心伤害 $center · 一般建筑 $building 点 · 基地/城墙 $reduced 点"),
                shopLine("摧毁范围内非建筑木板"),
            )
            .build()
    }

    private fun tool(
        row: Int,
        column: Int,
        item: Item,
        material: String,
        cost: Int,
        count: Int = 1,
        requiresWorkshop: Boolean = false,
        hints: List<Component> = emptyList(),
    ) = listing(row, column, ItemStack(item, count), mapOf(WallwarMod.idOf(material) to cost), requiresWorkshop, hints)

    private fun building(row: Int, column: Int, item: Item, definition: BuildingDefinition): Listing {
        val costs = definition.purchaseCosts.associate { cost ->
            val material = when (cost.item) {
                Items.COPPER_INGOT -> "copper"
                Items.IRON_INGOT -> "iron"
                Items.DIAMOND -> "diamond"
                Items.LAPIS_LAZULI -> "lapis"
                Items.WHEAT -> "wheat"
                Items.BOOK -> "book"
                Items.OAK_LOG -> "logs"
                else -> error("Unsupported building currency: ${cost.item}")
            }
            WallwarMod.idOf(material) to cost.count
        }
        return listing(row, column, ItemStack(item), costs)
    }

    private fun lapis(count: Int) = mapOf(WallwarMod.idOf("lapis") to count)

    private fun listing(
        row: Int,
        column: Int,
        stack: ItemStack,
        costs: Map<Identifier, Int>,
        requiresWorkshop: Boolean = false,
        hints: List<Component> = emptyList(),
    ): Listing {
        val item = BaseShopItem(
            stack,
            costs,
            emptyList(),
            true,
            0,
            false,
            Component.literal("战斗开始后可购买"),
        )
        return Listing(row, column, item, requiresWorkshop, hints)
    }
}

private data class Listing(
    val row: Int,
    val column: Int,
    val item: BaseShopItem,
    val requiresWorkshop: Boolean = false,
    val hints: List<Component> = emptyList(),
)

private fun deliverOffer(player: ServerPlayer, item: BaseShopItem, materialSuffix: Component?) {
    if (!ProfessionEffects.givePurchased(player, item)) {
        val stack = item.icon.copy()
        player.inventory.add(stack)
        check(stack.isEmpty) { "无法把商品放入背包" }
    }
    if (!item.hideBuyText) player.sendSystemMessage(ProfessionEffects.boughtMessage(item, materialSuffix))
}

private class PageGui(
    session: ShopSession,
    player: ServerPlayer,
    layers: Collection<ShopLayer>,
    heading: String,
    private val site: SiteCoreBlockEntity,
    private val page: BaseShop.Page,
    sheet: Int,
    reserved: Set<Int>,
) : ShopGui(session, player, layers, 6) {
    init {
        title = Component.literal(heading)
        val border = ItemStack(Items.GRAY_STAINED_GLASS_PANE).hideTooltip()
        for (slot in 0 until size) {
            if (slot !in reserved) setSlot(slot, GuiElement(border, GuiElementInterface.EMPTY_CALLBACK))
        }
        val barrier = ItemStack(Items.BARRIER).hideTooltip()
        for (slot in 4..7) setSlot(slot, GuiElement(barrier, GuiElementInterface.EMPTY_CALLBACK))
        if (page != BaseShop.Page.WAREHOUSE && page != BaseShop.Page.BUILDING) {
            val marker = ItemStack(Items.LIME_STAINED_GLASS_PANE).hideTooltip()
            setSlot(9 + page.tabSlot, GuiElement(marker, GuiElementInterface.EMPTY_CALLBACK))
        }
        if (page == BaseShop.Page.WAREHOUSE) fillWarehouse(sheet)
        if (page == BaseShop.Page.BASE) BuildingMenus.paintBaseShop(this, site)
    }

    fun siteTeam(): String = site.team

    override fun canSpectatorsClick(): Boolean = true

    override fun onTick() {
        val valid = stillOpen()
        session.valid = valid
        if (page == BaseShop.Page.BASE && valid) BuildingMenus.paintBaseShop(this, site)
        super.onTick()
    }

    private fun fillWarehouse(sheet: Int) {
        val box = TeamWarehouses.of(site.team) ?: return
        val width = 36
        val start = sheet * width
        for (offset in 0 until width) {
            val index = start + offset
            if (index >= box.containerSize) break
            setSlotRedirect(9 + offset, TeamWarehouses.slot(box, index))
        }
    }

    fun stillOpen(): Boolean {
        if (SuperWeaponAim.reconActive(player) && page != BaseShop.Page.BASE) return false
        val world = site.level
        if (world == null || world.getBlockEntity(site.blockPos) !== site) return false
        val inTutorial = shina.wallwarRebirth.tutorial.TutorialManager.isTutorialWorld(world)
        if (!inTutorial && Match.phase != Match.Phase.WATCH && Match.phase != Match.Phase.FIGHT && Match.phase != Match.Phase.SETTLE) {
            return false
        }
        return site.isAlly(player)
    }
}

private class Tab(
    private val slot: Int,
    private val page: BaseShop.Page,
    private val current: BaseShop.Page,
    private val site: SiteCoreBlockEntity,
    private val access: BaseShop.Access,
) : ShopItemWithIndex {
    override fun index(): Int = slot

    override fun getDefaultIcon(): ItemStack = icon()

    override fun getIcon(gui: ShopGui, viewModel: ShopItemViewModel): ItemStack = icon()

    override fun getBaseItem(gui: ShopGui, clickType: ClickType, viewModel: ShopItemViewModel): BaseShopItem =
        BaseShopItem(icon(), emptyMap(), emptyList(), false, 0, true, null)

    override fun executeBuying(item: BaseShopItem, gui: ShopGui, clickType: ClickType, materialSuffix: Component?) {
        if (page == current) return
        if (BaseShop.locked(site, page, access)) return
        val player = gui.player
        gui.close()
        player.level().server.execute { BaseShop.open(player, site, page, 0, access) }
    }

    private fun icon(): ItemStack {
        if (BaseShop.locked(site, page, access)) {
            return ItemStackBuilder.of(Items.BARRIER)
                .setName(Component.literal(page.title).withStyle { style ->
                    style.withColor(ChatFormatting.RED).withItalic(false)
                })
                .appendLore(Component.literal("需要我方基地装配扩散模块").withStyle { style ->
                    style.withColor(ChatFormatting.GRAY).withItalic(false)
                })
                .build()
        }
        val active = page == current
        val builder = ItemStackBuilder.of(page.icon.copy())
            .setName(Component.literal(page.title).withStyle { style ->
                style.withColor(if (active) ChatFormatting.GREEN else ChatFormatting.YELLOW).withItalic(false)
            })
            .appendLore(Component.literal(page.summary).withStyle { style ->
                style.withColor(ChatFormatting.GRAY).withItalic(false)
            })
        if (active) {
            builder.appendLore(Component.literal("当前页面").withStyle { style ->
                style.withColor(ChatFormatting.GREEN).withItalic(false)
            })
        }
        val built = builder.build()
        if (active) built[DataComponents.ENCHANTMENT_GLINT_OVERRIDE] = true
        return built
    }
}

private class PageTurn(
    private val slot: Int,
    private val site: SiteCoreBlockEntity,
    private val page: BaseShop.Page,
    private val sheet: Int,
    private val sheets: Int,
    private val access: BaseShop.Access,
) : ShopItemWithIndex {
    override fun index(): Int = slot

    override fun getDefaultIcon(): ItemStack = icon()

    override fun getIcon(gui: ShopGui, viewModel: ShopItemViewModel): ItemStack = icon()

    override fun getBaseItem(gui: ShopGui, clickType: ClickType, viewModel: ShopItemViewModel): BaseShopItem =
        BaseShopItem(icon(), emptyMap(), emptyList(), false, 0, true, null)

    override fun executeBuying(item: BaseShopItem, gui: ShopGui, clickType: ClickType, materialSuffix: Component?) {
        val player = gui.player
        gui.close()
        player.level().server.execute { BaseShop.open(player, site, page, (sheet + 1) % sheets, access) }
    }

    private fun icon(): ItemStack =
        ItemStackBuilder.of(Items.ARROW)
            .setName(Component.literal("翻页（第 ${sheet + 1}/$sheets 页）").withStyle { style -> style.withColor(ChatFormatting.WHITE).withItalic(false) })
            .appendLore(Component.literal("点击切换下一页").withStyle { style -> style.withColor(ChatFormatting.GRAY).withItalic(false) })
            .build()
}

private class Offer(
    private val slot: Int,
    private val offer: BaseShopItem,
    private val requiresWorkshop: Boolean = false,
    private val hints: List<Component> = emptyList(),
) : ShopItemWithIndex {
    override fun index(): Int = slot

    override fun getDefaultIcon(): ItemStack = shown(null, workshopLock(null))

    override fun getIcon(gui: ShopGui, viewModel: ShopItemViewModel): ItemStack = shown(gui, lockReason(gui))

    override fun getBaseItem(gui: ShopGui, clickType: ClickType, viewModel: ShopItemViewModel): BaseShopItem = offer

    override fun isLocked(gui: ShopGui, item: BaseShopItem?): Boolean = !Match.isFighting(gui.player) || workshopLock(gui) != null

    override fun updateView(gui: ShopGui, viewModel: ShopItemViewModel) {
        val page = gui as? PageGui
        gui.session.valid = page?.stillOpen() == true
    }

    override fun executeBuying(item: BaseShopItem, gui: ShopGui, clickType: ClickType, materialSuffix: Component?) {
        check(workshopLock(gui) == null)
        deliverOffer(gui.player, item, materialSuffix)
    }

    private fun workshopLock(gui: ShopGui?): String? {
        if (!requiresWorkshop) return null
        val player = gui?.player ?: return "需要本队已放下且仍存在的晶核工坊"
        val world = player.level()
        val page = gui as? PageGui
        val team = page?.siteTeam() ?: (player.team?.name ?: "")
        if (team.isEmpty() || !SiteCores.hasLiveWorkshop(world, team)) {
            return "需要本队已放下且仍存在的晶核工坊"
        }
        return null
    }

    private fun lockReason(gui: ShopGui?): String? = workshopLock(gui)

    private fun shown(gui: ShopGui?, reason: String?): ItemStack {
        if (reason != null) {
            return ItemStackBuilder.of(Items.BARRIER)
                .setName(Component.literal(offer.icon.hoverName.string).withStyle { style ->
                    style.withColor(ChatFormatting.RED).withItalic(false)
                })
                .appendLore(Component.literal(reason).withStyle { style ->
                    style.withColor(ChatFormatting.GRAY).withItalic(false)
                })
                .build()
        }
        val locked = gui != null && !Match.isFighting(gui.player)
        val builder = ItemStackBuilder.of(offer.icon)
        for (hint in hints) builder.appendLore(hint)
        val built = if (gui == null) {
            builder.build()
        } else {
            builder.addCostInfo(gui.player, offer, locked, useTeamWarehouse = true).build()
        }
        built.remove(DataComponents.CUSTOM_MODEL_DATA)
        return built
    }
}


private class BuildingOffer(
    private val slot: Int,
    private val offer: BaseShopItem,
    private val site: SiteCoreBlockEntity,
) : ShopItemWithIndex {
    private val uniqueId = (offer.icon.item as? BuildingCoreItem)?.coreBuildingId()
        ?.takeIf { Buildings.byId(it)?.teamUnique == true }

    private fun replacement() = uniqueId != null && CoreReservations.pending(site.team, uniqueId)

    override fun index(): Int = slot

    override fun getDefaultIcon(): ItemStack = shown(null, lockReason(null))

    override fun getIcon(gui: ShopGui, viewModel: ShopItemViewModel): ItemStack = shown(gui, lockReason(gui))

    override fun getBaseItem(gui: ShopGui, clickType: ClickType, viewModel: ShopItemViewModel): BaseShopItem =
        if (replacement()) offer.copy(costs = emptyMap()) else offer

    override fun isLocked(gui: ShopGui, item: BaseShopItem?): Boolean = !Match.isFighting(gui.player) || lockReason(gui) != null

    override fun updateView(gui: ShopGui, viewModel: ShopItemViewModel) {
        val page = gui as? PageGui
        gui.session.valid = page?.stillOpen() == true
    }

    override fun executeBuying(item: BaseShopItem, gui: ShopGui, clickType: ClickType, materialSuffix: Component?) {
        check(lockReason(gui) == null)
        val id = uniqueId
        if (id != null) {
            val player = gui.player
            check(site.team == player.team?.name)
            val replacing = replacement()
            check(item.costs == if (replacing) emptyMap() else offer.costs)
            val stack = item.icon.copy()
            CoreReservations.issue(site.team, id, stack) {
                player.inventory.add(stack)
                check(stack.isEmpty) { "无法把核心放入背包" }
                if (!shina.wallwarRebirth.tutorial.TutorialManager.isTutorialTeam(site.team)) {
                    MatchPersistence.save(player.level().server)
                }
            }
            player.sendSystemMessage(if (replacing) Component.literal("已免费补领，原核心已失效")
                else ProfessionEffects.boughtMessage(item, materialSuffix))
            return
        }
        deliverOffer(gui.player, item, materialSuffix)
        ProfessionEffects.refundIfBastionWall(gui.player, item)
    }

    private fun lockReason(gui: ShopGui?): String? {
        val player = gui?.player ?: return null
        val world = player.level()
        val team = site.team.ifEmpty { player.team?.name ?: "" }
        val item = offer.icon.item as? BuildingCoreItem ?: return null
        val definition = Buildings.byId(item.coreBuildingId()) ?: return null
        if (definition.teamUnique) {
            if (SuperWeapons.placed(world, team, definition.id)) return "本队已有一座${definition.displayName}"
            if (SuperWeapons.hasUnplacedCore(world, team, definition.id)) return "本队背包或仓库中已有此核心"
            if (replacement()) return null
        }
        if (definition.requiresWorkshop && !SiteCores.hasLiveWorkshop(world, team)) {
            return "需要本队已放下且仍存在的晶核工坊"
        }
        if (definition.id == Buildings.BREWING_SHED.id && !SiteCores.hasLiveBuilding(world, team, Buildings.LIBRARY.id)) {
            return "需要本队已放下且仍存在的大图书馆"
        }
        if (definition.id == Buildings.BARRACKS.id) {
            val member = Match.member(player.uuid)
            if (member != null && Classes.isCommander(member.classLocked, member.classId)) {
                return "指挥官不能再购买兵营"
            }
        }
        return null
    }

    private fun shown(gui: ShopGui?, reason: String?): ItemStack {
        if (reason != null) {
            return ItemStackBuilder.of(Items.BARRIER)
                .setName(Component.literal(offer.icon.hoverName.string).withStyle { style ->
                    style.withColor(ChatFormatting.RED).withItalic(false)
                })
                .appendLore(Component.literal(reason).withStyle { style ->
                    style.withColor(ChatFormatting.GRAY).withItalic(false)
                })
                .build()
        }
        if (gui != null && replacement()) {
            return ItemStackBuilder.of(offer.icon)
                .appendLore(Component.literal("免费补领，原核心将失效").withStyle(ChatFormatting.YELLOW))
                .build()
        }
        val built = if (gui == null) {
            ItemStackBuilder.of(offer.icon).build()
        } else {
            ItemStackBuilder.of(offer.icon).addCostInfo(gui.player, offer, !Match.isFighting(gui.player), useTeamWarehouse = true).build()
        }
        built.remove(DataComponents.CUSTOM_MODEL_DATA)
        return built
    }
}
