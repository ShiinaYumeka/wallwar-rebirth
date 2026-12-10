package shina.wallwarRebirth.item

import eu.pb4.polymer.core.api.item.SimplePolymerItem
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import shina.wallwarRebirth.building.AgricultureWork
import shina.wallwarRebirth.building.BrewedSplash
import shina.wallwarRebirth.targeting.Targeting

internal class BrewedPotionItem(properties: Properties) : SimplePolymerItem(properties.stacksTo(1), Items.SPLASH_POTION, false) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        if (!AgricultureWork.active(level, player.blockPosition()) || !Targeting.canTargetPlayer(player) ||
            BrewedSplash.actorTeam(player).isEmpty()
        ) return InteractionResult.FAIL
        val stack = player.getItemInHand(hand)
        BrewedSplash.throwFromHand(level, player, stack)
        level.playSound(null, player.x, player.y, player.z, SoundEvents.SPLASH_POTION_THROW, SoundSource.PLAYERS, 0.5f, 1f)
        stack.consume(1, player)
        return InteractionResult.SUCCESS
    }
}
