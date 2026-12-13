package shina.wallwarRebirth.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.IntegerArgumentType
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import shina.wallwarRebirth.building.BuildingTemplates
import shina.wallwarRebirth.contract.WallwarTeams
import shina.wallwarRebirth.item.ModItems
import shina.wallwarRebirth.match.Match
import shina.wallwarRebirth.match.MatchGui
import shina.wallwarRebirth.monster.Monsters
import shina.wallwarRebirth.monster.Summoning
import shina.wallwarRebirth.shop.PlayerShopSettings
import shina.wallwarRebirth.shop.ShopLayerRegistry
import shina.wallwarRebirth.shop.ShopLayerTags
import shina.wallwarRebirth.shop.ShopSession
import shina.wallwarRebirth.shop.gui.ShopGui
import shina.wallwarRebirth.util.command.builder.*
import shina.wallwarRebirth.util.command.context.CommandContext

object WallwarCommands {
    val root = literalCommand("ww") {
        literal("match") {
            executes { openMatch() }
            literal("reset") {
                requires { Commands.LEVEL_GAMEMASTERS.check(permissions()) }
                executes { resetMatch() }
            }
        }
        literal("tutorial") {
            executes { goToTutorialGate() }
            literal("start") {
                executes { startTutorial() }
            }
            literal("leave") {
                executes { leaveTutorial() }
            }
            literal("setgate") {
                requires { Commands.LEVEL_GAMEMASTERS.check(permissions()) }
                executes { setTutorialGate() }
            }
        }
        literal("test") {
            requires { Commands.LEVEL_GAMEMASTERS.check(permissions()) }
            literal("game") {
                executes { startTestGame() }
            }
            literal("shop") {
                executes { openShop() }
                literal("teamrepo") {
                    executes { toggleTeamRepo() }
                }
            }
            literal("build") {
                executes { placeSite() }
            }
            literal("zombie") {
                executes { placeZombie() }
            }
            literal("side") {
                literal("red") {
                    executes { joinSide(WallwarTeams.RED) }
                }
                literal("blue") {
                    executes { joinSide(WallwarTeams.BLUE) }
                }
            }
            literal("style") {
                wordArgument("building") {
                    intArgument("level", 1, 3) {
                        executes { saveStyle() }
                    }
                }
            }
            literal("module") {
                executes { giveModules() }
            }
        }
    }

    private fun CommandContext.startTestGame(): Int {
        val player = context.source.playerOrException
        Match.startTestGame(player)
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.openShop(): Int {
        val player = context.source.playerOrException
        val layers = ShopLayerRegistry.getTag(ShopLayerTags.STANDARD_TAG)
        if (layers.isEmpty()) {
            sendFailure(Component.translatable("text.wallwar.shop.empty"))
            return 0
        }
        ShopGui(ShopSession(supportsFurnaceUpgrade = true), player, layers).open()
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.toggleTeamRepo(): Int {
        val player = context.source.playerOrException
        val preference = PlayerShopSettings.of(player)
        preference.shopTeamRepoEnabled = !preference.shopTeamRepoEnabled
        val key = if (preference.shopTeamRepoEnabled) {
            "text.wallwar.shop.team_repo.enabled"
        } else {
            "text.wallwar.shop.team_repo.disabled"
        }
        sendSystemMessage(Component.translatable(key))
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.placeSite(): Int {
        context.source.sendFailure(Component.literal("对局里要购买建筑核心再放置"))
        return 0
    }

    private fun CommandContext.saveStyle(): Int {
        val player = context.source.playerOrException
        val level = player.level()
        val building: String by this
        val rank = IntegerArgumentType.getInteger(context, "level")
        val eye = player.eyePosition
        val end = eye.add(player.lookAngle.scale(6.0))
        val hit = level.clip(ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player))
        if (hit.type != HitResult.Type.BLOCK) {
            context.source.sendFailure(Component.literal("没有看向结构方块"))
            return 0
        }
        val message = BuildingTemplates.save(level, hit.blockPos, building, rank)
        player.sendSystemMessage(Component.literal(message))
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.giveModules(): Int {
        val player = context.source.playerOrException
        player.inventory.add(ItemStack(ModItems.REINFORCE))
        player.inventory.add(ItemStack(ModItems.REINFORCE_TWO))
        player.inventory.add(ItemStack(ModItems.DIFFUSION))
        player.sendSystemMessage(Component.literal("已获得强化模块、强化模块 2 和扩散模块"))
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.placeZombie(): Int {
        val player = context.source.playerOrException
        val level = player.level()
        val eye = player.eyePosition
        val end = eye.add(player.lookAngle.scale(6.0))
        val hit = level.clip(ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player))
        if (hit.type != HitResult.Type.BLOCK) {
            context.source.sendFailure(Component.literal("没有看向可放置的方块"))
            return 0
        }
        val destination = hit.blockPos.above()
        val head = destination.above()
        if (level.isOutsideBuildHeight(destination) || level.isOutsideBuildHeight(head)) {
            context.source.sendFailure(Component.literal("这个位置不能放置"))
            return 0
        }
        if (!canReplace(player, destination) || !canReplace(player, head)) {
            context.source.sendFailure(Component.literal("这个位置不能放置"))
            return 0
        }
        val spawned = Summoning.spawn(
            level,
            Monsters.ZOMBIE,
            player.team?.name ?: "",
            destination.x + 0.5,
            destination.y.toDouble(),
            destination.z + 0.5,
            player.yRot,
        )
        if (!spawned) {
            context.source.sendFailure(Component.literal("这个位置不能放置"))
            return 0
        }
        val teamLabel = (player.team?.name ?: "").ifEmpty { "无" }
        player.sendSystemMessage(Component.literal("已放置唤灵·僵尸，队伍：$teamLabel"))
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.joinSide(name: String): Int {
        val player = context.source.playerOrException
        val board = player.level().server.scoreboard
        val team = board.getPlayerTeam(name)
        if (team == null) {
            context.source.sendFailure(Component.literal("队伍不存在"))
            return 0
        }
        if (Match.phase != Match.Phase.LOBBY) {
            context.source.sendFailure(Component.literal("对局已经开始，不能中途加入"))
            return 0
        }
        Match.assign(player, name)
        player.sendSystemMessage(Component.literal("已加入$name"))
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.openMatch(): Int {
        MatchGui.openEntry(context.source.playerOrException)
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.goToTutorialGate(): Int {
        shina.wallwarRebirth.tutorial.TutorialManager.sendToLobbyGate(context.source.playerOrException)
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.startTutorial(): Int {
        shina.wallwarRebirth.tutorial.TutorialManager.enter(context.source.playerOrException)
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.leaveTutorial(): Int {
        shina.wallwarRebirth.tutorial.TutorialManager.leave(context.source.playerOrException)
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.setTutorialGate(): Int {
        val player = context.source.playerOrException
        val facing = net.minecraft.core.Direction.fromYRot(player.yRot.toDouble())
        shina.wallwarRebirth.tutorial.TutorialManager.setLobbyGate(player.blockPosition(), facing)
        player.sendSystemMessage(
            Component.literal("已将当前位置设为大厅教程入口：${player.blockX}, ${player.blockY}, ${player.blockZ}（玩家将传送至前方 5 格处面向入口）"),
        )
        return Command.SINGLE_SUCCESS
    }

    private fun CommandContext.resetMatch(): Int {
        val player = context.source.player
        if (!Match.reset(player)) {
            context.source.sendFailure(Component.literal("对局重置失败，请查看服务器日志"))
            return 0
        }
        if (player == null) context.source.sendSystemMessage(Component.literal("对局已重置"))
        return Command.SINGLE_SUCCESS
    }

    private fun canReplace(player: net.minecraft.server.level.ServerPlayer, pos: net.minecraft.core.BlockPos): Boolean {
        val state = player.level().getBlockState(pos)
        val placeHit = BlockHitResult(Vec3.atCenterOf(pos), net.minecraft.core.Direction.UP, pos, false)
        val placeContext = BlockPlaceContext(player, InteractionHand.MAIN_HAND, ItemStack.EMPTY, placeHit)
        return state.canBeReplaced(placeContext)
    }
}
