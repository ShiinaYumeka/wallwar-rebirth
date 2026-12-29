package shina.wallwarRebirth.building

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.PositionMoveRotation
import net.minecraft.world.entity.Relative
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.CropBlock
import net.minecraft.world.level.block.FarmBlock
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchRoster
import shina.wallwarRebirth.monster.SummonedUnits
import shina.wallwarRebirth.monster.Summoning
import shina.wallwarRebirth.profession.Observer
import shina.wallwarRebirth.rules.MatchRules
import shina.wallwarRebirth.targeting.Targeting
import shina.wallwarRebirth.util.clearTitle
import shina.wallwarRebirth.util.playNotifySound
import shina.wallwarRebirth.util.showTitle
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

object SuperWeaponAim {
    private enum class Kind { STRIKE, TELEPORT, RECON }

    private data class Recon(val origin: Vec3, val team: String, val startTick: Int) {
        // Bind to the actual core, not its coordinates. A replacement is a new building.
        var panel: SiteCoreBlockEntity? = null

        fun remainingTicks(server: MinecraftServer): Int =
            MatchRules.MECHANIC_AIM_SECONDS * MatchRules.TICKS_PER_SECOND - (server.tickCount - startTick)
    }

    private class Session(
        val site: SiteCoreBlockEntity?,
        val kind: Kind,
        val flightY: Double,
        val recon: Recon? = null,
        var selected: BlockPos? = null,
        var shot: CannonShell? = null,
        var lastClickTick: Long = Long.MIN_VALUE,
        var sneakArmed: Boolean = false,
    )

    private val sessions = HashMap<UUID, Session>()
    private val keepHorizontalMovement = setOf(Relative.X, Relative.Z, Relative.DELTA_X, Relative.DELTA_Z, Relative.X_ROT, Relative.Y_ROT)

    @JvmStatic
    fun busy(player: Player): Boolean = sessions.containsKey(player.uuid)

    fun tryStart(site: SiteCoreBlockEntity, player: ServerPlayer, teleport: Boolean): Boolean {
        if (site.isRemoved || site.health <= 0 || !site.isAlly(player)) return false
        if (Match.phase != Match.Phase.FIGHT) return false
        if (!SuperWeapons.ready(site)) return false
        if (busy(player) || CannonCrew.busy(player)) return false
        val level = site.level as? ServerLevel ?: return false
        if (!Match.isArena(level) || player.level() !== level) return false
        return startSession(player, level, if (teleport) Kind.TELEPORT else Kind.STRIKE, site)
    }

    internal fun tryStartRecon(player: ServerPlayer): Boolean {
        val team = player.team?.name.orEmpty()
        if (!Observer.canAim(player, team) || busy(player) || CannonCrew.busy(player)) return false
        val level = player.level()
        val recon = Recon(player.position(), team, level.server.tickCount)
        return startSession(player, level, Kind.RECON, null, recon)
    }

    private fun startSession(player: ServerPlayer, level: ServerLevel, kind: Kind, site: SiteCoreBlockEntity?, recon: Recon? = null): Boolean {
        if (!player.isAlive || !canUseAimView(player)) return false
        val ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, player.blockX, player.blockZ)
        val session = Session(site, kind, aimHeight(ground, level.maxY - 2), recon)
        // Use the acknowledged player teleport so the client also enters the aiming plane.
        if (!player.teleportTo(level, player.x, session.flightY, player.z, emptySet(), player.yRot, 90f, false)) return false
        player.closeContainer()
        if (recon != null) {
            session.sneakArmed = !player.lastClientInput.shift()
        }
        sessions[player.uuid] = session
        conceal(player, session)
        prompt(player, session)
        return true
    }

    fun tick(server: MinecraftServer) {
        SuperWeaponParticles.tick(server)
        val arena = server.getLevel(MatchRules.DIMENSION) ?: return
        for (id in sessions.keys.toList()) {
            val session = sessions[id] ?: continue
            val player = server.playerList.getPlayer(id)
            if (player == null) {
                sessions.remove(id)
                Targeting.setAiming(id, false)
                continue
            }
            val site = siteOf(arena, session)
            if (!canContinue(player, arena, session, site)) {
                cancel(player, site)
                continue
            }
            if (expireRecon(player, session)) continue
            conceal(player, session)
            if (session.shot == null) prompt(player, session)
            if (session.recon != null) continue
            val marked = session.selected
            if (marked != null && site != null) {
                val age = arena.gameTime - session.lastClickTick
                if (age > 0) showPreview(arena, site, session.kind, marked, age)
            }
            if (!player.isShiftKeyDown) {
                session.sneakArmed = true
                continue
            }
            if (!session.sneakArmed) continue
            cancel(player, site)
        }
    }

    @JvmStatic
    fun handleClick(player: ServerPlayer): Boolean {
        val session = sessions[player.uuid] ?: return false
        if (expireRecon(player, session)) return true
        if (session.recon != null || session.shot != null) return true
        val level = player.level()
        val site = siteOf(level, session)
        if (!canContinue(player, level, session, site)) {
            cancel(player, site)
            return true
        }
        val surface = surfaceOf(level, player) ?: return true
        val now = level.gameTime
        if (session.lastClickTick != Long.MIN_VALUE && now - session.lastClickTick < 4L) return true
        session.lastClickTick = now
        site ?: return true
        val selected = session.selected
        if (selected == null || selected != surface) {
            session.selected = surface
            prompt(player, session)
            showPreview(level, site, session.kind, surface, age = 0)
            return true
        }
        confirm(player, site, session, surface)
        return true
    }

    fun reconActive(player: Player): Boolean = sessions[player.uuid]?.recon != null

    // Menu shortcuts and delayed reopen callbacks must respect the same selection.
    internal fun allowsPanel(player: Player, site: SiteCoreBlockEntity): Boolean {
        val recon = sessions[player.uuid]?.recon ?: return true
        return recon.panel === site
    }

    @JvmStatic
    fun reconUse(player: ServerPlayer): Boolean {
        val session = sessions[player.uuid] ?: return false
        if (session.recon == null) return false
        if (expireRecon(player, session)) return true
        val level = player.level()
        if (!canContinue(player, level, session, null)) {
            cancel(player, null)
            return true
        }
        if (player.containerMenu !== player.inventoryMenu || session.lastClickTick == level.gameTime) return true
        session.lastClickTick = level.gameTime
        // Ignore packet block coordinates. Resolve the first real hit, including roofs
        // made from vanilla blocks that have no SiteStructureBlockEntity.
        // Stop the ray at the arena edge before Minecraft asks for off-map chunks.
        val first = -Match.mapSize / 2
        val eye = player.eyePosition
        val look = player.getViewVector(1f)
        fun reach(pos: Double, direction: Double) = when {
            direction > 0 -> (first + Match.mapSize - pos) / direction
            direction < 0 -> (first - pos) / direction
            else -> Double.POSITIVE_INFINITY
        }
        val limit = minOf(512.0, reach(eye.x, look.x), reach(eye.z, look.z))
        if (limit <= 0.0) return true
        val hit = player.pick(limit, 1f, false) as? net.minecraft.world.phys.BlockHitResult ?: return true
        if (hit.type != net.minecraft.world.phys.HitResult.Type.BLOCK) return true
        val pos = hit.blockPos
        if (pos.x !in first until first + Match.mapSize || pos.z !in first until first + Match.mapSize) return true
        val site = SiteCores.find(level, pos) ?: SiteCores.partOwner(level, pos) ?: return true
        if (!site.canManage(player)) {
            player.sendSystemMessage(Component.literal("只能远程操作己方建筑"))
            return true
        }
        val recon = session.recon
        if (recon.panel != null && recon.panel !== site) {
            player.sendSystemMessage(Component.literal("本次空中指挥只能重复打开已选建筑"))
            return true
        }
        val previous = recon.panel
        recon.panel = site
        try {
            BuildingMenus.open(player, site)
        } finally {
            if (player.containerMenu === player.inventoryMenu) recon.panel = previous
        }
        return true
    }

    @JvmStatic
    fun reconInput(player: ServerPlayer, shift: Boolean) {
        val session = sessions[player.uuid] ?: return
        if (session.recon == null) return
        if (expireRecon(player, session)) return
        if (!shift) {
            session.sneakArmed = true
            return
        }
        if (!session.sneakArmed) return
        finishRecon(player, session)
    }

    private fun finishRecon(player: ServerPlayer, session: Session) {
        val charge = canContinue(player, player.level(), session, null)
        cancel(player, null)
        if (charge) startReconCooldown(player)
    }

    fun disconnect(player: ServerPlayer) {
        val session = sessions[player.uuid] ?: return
        if (session.recon != null) finishRecon(player, session)
        else cancel(player, siteOf(player.level(), session))
    }

    fun settle(server: MinecraftServer) {
        for (id in sessions.keys.toList()) {
            val player = server.playerList.getPlayer(id)
            if (player == null) {
                sessions.remove(id)
                Targeting.setAiming(id, false)
                continue
            }
            val session = sessions[id] ?: continue
            val site = siteOf(player.level(), session)
            cancel(player, site)
        }
    }

    private fun confirm(player: ServerPlayer, site: SiteCoreBlockEntity, session: Session, surface: BlockPos) {
        if (session.kind == Kind.TELEPORT) {
            sessions.remove(player.uuid)
            reveal(player)
            player.clearTitle()
            SuperWeapons.startCooldown(site)
            teleport(player, site, surface)
            return
        }

        val shell = CannonShell.launchGuided(player.level(), site, surface)
        if (shell == null) {
            cancel(player, site)
            player.sendSystemMessage(Component.literal("炮弹发射失败，未进入冷却"))
            return
        }
        SuperWeapons.startCooldown(site)
        session.selected = null
        session.shot = shell
        session.sneakArmed = !player.isShiftKeyDown
        player.clearTitle()
        player.displayClientMessage(Component.literal("正在跟随炮弹，潜行可提前返回炮旁"), true)
        conceal(player, session)
    }

    private fun canContinue(player: ServerPlayer, level: ServerLevel, session: Session, site: SiteCoreBlockEntity?): Boolean {
        if (player.level() !== level || !Match.isArena(level) || !Match.isFight() || !player.isAlive || !canUseAimView(player)) return false
        if (session.recon != null) return Observer.canAim(player, session.recon.team)
        if (site == null || !site.isAlly(player)) return false
        val shell = session.shot ?: return SuperWeapons.ready(site)
        return observingShot(level.gameTime, session.lastClickTick, shell.guidedImpactTick, shell.isRemoved)
    }

    internal fun observingShot(now: Long, fired: Long, impact: Long?, removed: Boolean): Boolean {
        // Impact discards the projectile immediately. Keep its last position through the shockwave.
        if (impact != null) return now - impact < 2 * MatchRules.TICKS_PER_SECOND
        return !removed && now - fired < 30 * MatchRules.TICKS_PER_SECOND
    }

    private fun startReconCooldown(player: ServerPlayer) {
        val now = player.level().server.overworld().gameTime
        Match.completeSkill(player, now + MatchRules.MECHANIC_SKILL_COOLDOWN_SECONDS * MatchRules.TICKS_PER_SECOND)
    }

    private fun expireRecon(player: ServerPlayer, session: Session): Boolean {
        val recon = session.recon ?: return false
        val level = player.level()
        if (recon.remainingTicks(level.server) > 0) return false
        finishRecon(player, session)
        return true
    }

    private fun cancel(player: ServerPlayer, site: SiteCoreBlockEntity?) {
        val session = sessions.remove(player.uuid) ?: return
        if (session.recon != null && player.containerMenu !== player.inventoryMenu) player.closeContainer()
        reveal(player)
        player.clearTitle()
        val recon = session.recon
        if (recon != null && player.isAlive && Match.isArena(player.level())) {
            returnFromRecon(player, recon)
            return
        }
        val returnSite = site ?: session.site
        if (player.isAlive && returnSite != null && player.level() === returnSite.level) appearBeside(player, returnSite)
    }

    private fun returnFromRecon(player: ServerPlayer, recon: Recon) {
        val origin = BlockPos.containing(recon.origin)
        val level = player.level()
        val nearby = if (usable(level, origin)) null else standableNear(level, origin, null)
        if (nearby == null) snap(player, origin, recon.origin) else snap(player, nearby)
    }

    private fun teleport(player: ServerPlayer, site: SiteCoreBlockEntity, surface: BlockPos) {
        val level = site.level as? ServerLevel ?: return
        val feet = standableAt(level, surface) ?: standableNear(level, surface, null)
        val dest = feet ?: surface.above()
        snap(player, dest)
        SuperWeaponParticles.arrival(level, player.position())
        val used = HashSet<BlockPos>()
        used.add(dest)
        for (unit in SummonedUnits.all()) {
            val living = unit.living()
            if (!living.isAlive) continue
            if (living.level() !== level) continue
            if (unit.summonedTeam != site.team) continue
            if (!unit.mind.follows(player)) continue
            val spot = standableNear(level, dest, used) ?: continue
            used.add(spot)
            if (!living.teleportTo(level, spot.x + 0.5, spot.y.toDouble(), spot.z + 0.5, emptySet(), living.yRot, living.xRot, false)) continue
            living.deltaMovement = Vec3.ZERO
            living.fallDistance = 0.0
            (living as? Mob)?.navigation?.stop()
            SuperWeaponParticles.followerArrival(level, living.position())
        }
        announceArrival(level, site, player)
    }

    private fun announceArrival(level: ServerLevel, site: SiteCoreBlockEntity, player: ServerPlayer) {
        val color = when (site.team) {
            WallwarTeams.RED -> ChatFormatting.RED
            WallwarTeams.BLUE -> ChatFormatting.BLUE
            else -> ChatFormatting.WHITE
        }
        val title = Component.literal("传送尖塔").withStyle(color)
        val subtitle = Component.literal(player.scoreboardName).append(" 已抵达")
        for (viewer in level.players()) {
            viewer.showTitle(title, subtitle, 5, 40, 10)
            viewer.playNotifySound(SoundEvents.CHORUS_FRUIT_TELEPORT, SoundSource.PLAYERS, 1f, 0.7f)
        }
    }

    internal fun aimHeight(ground: Int, oldPlane: Int): Double {
        val surface = ground.coerceAtMost(oldPlane)
        return surface + (oldPlane - surface) * MatchRules.SUPER_WEAPON_AIM_HEIGHT_FACTOR
    }

    private fun canUseAimView(player: ServerPlayer): Boolean =
        player.gameMode.gameModeForPlayer == GameType.SURVIVAL || player.gameMode.gameModeForPlayer == GameType.ADVENTURE

    private fun conceal(player: ServerPlayer, session: Session) {
        Targeting.setAiming(player.uuid, true)
        val abilities = player.abilities
        if (!abilities.mayfly || !abilities.flying || !abilities.invulnerable) {
            abilities.mayfly = true
            abilities.flying = true
            abilities.invulnerable = true
            player.onUpdateAbilities()
        }
        player.isInvulnerable = true
        player.isInvisible = true
        player.noPhysics = true
        player.releaseUsingItem()
        player.deltaMovement = Vec3.ZERO
        player.fallDistance = 0.0
        val shell = session.shot
        if (shell == null) {
            keepFlightHeight(player, session.flightY)
        } else {
            val view = shell.position().add(0.0, 24.0, 0.0)
            if (player.position().distanceToSqr(view) > 1.0e-4 || player.xRot != 90f) {
                player.connection.teleport(PositionMoveRotation(view, Vec3.ZERO, player.yRot, 90f), emptySet())
            }
        }
        MatchRoster.followChunks(player)
    }

    @JvmStatic
    fun keepFlightHeight(player: ServerPlayer) {
        val session = sessions[player.uuid] ?: return
        if (session.shot == null && Match.isArena(player.level())) keepFlightHeight(player, session.flightY)
    }

    private fun keepFlightHeight(player: ServerPlayer, height: Double) {
        if (abs(player.y - height) <= 1.0e-4) return
        player.connection.teleport(PositionMoveRotation(Vec3(0.0, height, 0.0), Vec3.ZERO, 0f, 0f), keepHorizontalMovement)
    }

    private fun reveal(player: ServerPlayer) {
        Targeting.setAiming(player.uuid, false)
        val mode = player.gameMode.gameModeForPlayer
        val abilities = player.abilities
        mode.updatePlayerAbilities(abilities)
        if (!player.isSpectator) abilities.flying = false
        player.onUpdateAbilities()
        player.isInvisible = player.isSpectator || player.hasEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY)
        player.isInvulnerable = false
        player.noPhysics = player.isSpectator
    }

    private fun showPreview(level: ServerLevel, site: SiteCoreBlockEntity, kind: Kind, surface: BlockPos, age: Long) {
        val center = Vec3.atCenterOf(surface).add(0.0, 0.7, 0.0)
        SuperWeaponParticles.preview(level, site.team, center, kind == Kind.STRIKE, age)
    }

    private fun appearBeside(player: ServerPlayer, site: SiteCoreBlockEntity) {
        val level = site.level as? ServerLevel ?: return
        val spot = beside(level, site)
        snap(player, BlockPos.containing(spot.x, spot.y, spot.z), spot)
    }

    private fun snap(player: ServerPlayer, feet: BlockPos, exact: Vec3? = null) {
        val level = player.level()
        val dest = exact ?: Vec3(feet.x + 0.5, feet.y.toDouble(), feet.z + 0.5)
        player.fallDistance = 0.0
        player.deltaMovement = Vec3.ZERO
        player.teleportTo(level, dest.x, dest.y, dest.z, emptySet(), player.yRot, 0f, false)
        player.deltaMovement = Vec3.ZERO
        player.fallDistance = 0.0
        MatchRoster.followChunks(player)
    }

    private fun prompt(player: ServerPlayer, session: Session) {
        val recon = session.recon
        if (recon != null) {
            val seconds = Math.ceilDiv(recon.remainingTicks(player.level().server), MatchRules.TICKS_PER_SECOND)
            player.showTitle(Component.literal("空中指挥 · ${seconds}秒"), Component.literal(if (recon.panel == null) "右键选择一座己方建筑，Shift 返回" else "可重复打开已选建筑，Shift 返回"), 0, 30, 0)
            return
        }
        val selected = session.selected != null
        val title = if (session.kind == Kind.TELEPORT) {
            if (selected) "已选定传送地点" else "选定传送地点"
        } else {
            if (selected) "已选定打击地点" else "选定打击地点"
        }
        val subtitle = if (session.kind == Kind.TELEPORT) {
            if (selected) "再按左键确认传送，潜行取消" else "左键选点，潜行取消"
        } else {
            if (selected) "再按左键确认开炮，潜行取消" else "左键选点，潜行取消"
        }
        player.showTitle(Component.literal(title), Component.literal(subtitle), 0, 30, 0)
    }

    private fun siteOf(level: ServerLevel, session: Session): SiteCoreBlockEntity? {
        val site = session.site ?: return null
        if (site.level !== level || SiteCores.find(level, site.blockPos) !== site) return null
        if (site.isRemoved || site.health <= 0) return null
        val expected = if (session.kind == Kind.TELEPORT) Buildings.TELEPORT_SPIRE.id else Buildings.GUIDED_CANNON.id
        if (site.buildingId != expected) return null
        return site
    }

    private fun surfaceOf(level: ServerLevel, player: ServerPlayer): BlockPos? {
        val hit = player.pick(512.0, 0f, false)
        val looked = if (hit is net.minecraft.world.phys.BlockHitResult && hit.type != net.minecraft.world.phys.HitResult.Type.MISS) {
            hit.blockPos
        } else {
            val look = player.lookAngle
            if (abs(look.y) < 1.0e-6) return null
            val t = (level.maxY - player.y) / look.y
            if (t < 0) return null
            val point = player.eyePosition.add(look.scale(t.coerceAtMost(512.0)))
            BlockPos.containing(point.x, point.y, point.z)
        }
        return highestSurface(level, looked.x, looked.z)
    }

    private fun highestSurface(level: ServerLevel, x: Int, z: Int): BlockPos? {
        var y = level.maxY
        while (y >= level.minY) {
            val pos = BlockPos(x, y, z)
            val state = level.getBlockState(pos)
            if (!state.getCollisionShape(level, pos).isEmpty && state.fluidState.isEmpty) {
                return pos
            }
            y--
        }
        return null
    }

    private fun standableAt(level: ServerLevel, surface: BlockPos): BlockPos? {
        val feet = surface.above()
        return if (usable(level, feet)) feet else null
    }

    private fun standableNear(level: ServerLevel, origin: BlockPos, used: Set<BlockPos>?): BlockPos? {
        val spots = ArrayList<BlockPos>()
        val radius = MatchRules.TELEPORT_SPOT_SEARCH_RADIUS
        for (dy in intArrayOf(0, 1, -1, 2, -2)) {
            for (dx in -radius..radius) {
                for (dz in -radius..radius) {
                    spots.add(origin.offset(dx, dy, dz))
                }
            }
        }
        spots.sortWith(
            compareBy<BlockPos> { abs(it.y - origin.y) }
                .thenBy { max(abs(it.x - origin.x), abs(it.z - origin.z)) }
                .thenBy { it.x }
                .thenBy { it.z },
        )
        return spots.firstOrNull { (used == null || it !in used) && usable(level, it) }
    }

    private fun usable(level: ServerLevel, pos: BlockPos): Boolean {
        if (level.isOutsideBuildHeight(pos) || level.isOutsideBuildHeight(pos.above())) return false
        if (!Summoning.canOccupy(level, pos, null) || !Summoning.canOccupy(level, pos.above(), null)) return false
        val state = level.getBlockState(pos)
        if (!state.fluidState.isEmpty) return false
        if (state.block is CropBlock || state.block is FarmBlock) return false
        val belowPos = pos.below()
        if (level.isOutsideBuildHeight(belowPos)) return false
        val below = level.getBlockState(belowPos)
        if (!below.fluidState.isEmpty) return false
        if (below.getCollisionShape(level, belowPos).isEmpty) return false
        return true
    }

    fun beside(level: ServerLevel, site: SiteCoreBlockEntity): Vec3 {
        val facing = site.facingDirection()
        val order = listOf(facing, facing.clockWise, facing.counterClockWise, facing.opposite)
        for (dir in order) {
            val feet = site.blockPos.relative(dir)
            if (open(level, feet)) return Vec3(feet.x + 0.5, feet.y.toDouble(), feet.z + 0.5)
        }
        val above = site.blockPos.above()
        if (open(level, above)) return Vec3(above.x + 0.5, above.y.toDouble(), above.z + 0.5)
        val fallback = site.blockPos.relative(if (facing.axis == Direction.Axis.Y) Direction.NORTH else facing)
        return Vec3(fallback.x + 0.5, fallback.y.toDouble(), fallback.z + 0.5)
    }

    private fun open(level: Level, feet: BlockPos): Boolean {
        val head = feet.above()
        if (level.isOutsideBuildHeight(feet) || level.isOutsideBuildHeight(head)) return false
        if (!level.getBlockState(feet).isAir || !level.getBlockState(head).isAir) return false
        val server = level as? ServerLevel ?: return true
        return !SiteCores.insideBuilding(server, feet) && !SiteCores.insideBuilding(server, head)
    }
}
