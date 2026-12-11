package shina.wallwarRebirth.building

import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

internal class BrewingState {
    private val queue = ArrayDeque<BrewOrder>()
    val orders: List<BrewOrder> get() = queue
    var ticksRemaining: Int = 0
        private set

    fun enqueue(recipe: BrewRecipe, count: Int) {
        if (queue.isEmpty()) ticksRemaining = recipe.brewTicks
        repeat(count) { queue.addLast(BrewOrder(recipe, recipe.wheat)) }
    }

    fun advance() {
        if (ticksRemaining > 0) ticksRemaining--
    }

    fun finish() {
        queue.removeFirst()
        ticksRemaining = queue.firstOrNull()?.recipe?.brewTicks ?: 0
    }

    fun clear() {
        queue.clear()
        ticksRemaining = 0
    }

    fun copyFrom(source: BrewingState) {
        queue.clear()
        queue.addAll(source.queue)
        ticksRemaining = source.ticksRemaining
    }

    fun write(output: ValueOutput) {
        if (queue.isEmpty()) return
        output.store("BrewQueue", BrewOrder.CODEC.listOf(), queue.toList())
        output.putInt("BrewTicks", ticksRemaining)
    }

    fun read(input: ValueInput) {
        queue.clear()
        val brewOrders = input.read("BrewQueue", BrewOrder.CODEC.listOf()).orElse(emptyList())
        if (brewOrders != null) {
            brewOrders.filterTo(queue) { it.recipe.rank > 0 }
        }
        if (queue.isEmpty()) {
            val legacyRecipe = BrewRecipe.byName(input.getStringOr("BrewRecipe", ""))
            if (legacyRecipe != null && legacyRecipe.rank > 0) queue.addLast(BrewOrder.legacy(legacyRecipe))
        }
        ticksRemaining = queue.firstOrNull()?.recipe?.let { recipe ->
            input.getIntOr("BrewTicks", recipe.brewTicks).coerceIn(0, recipe.brewTicks)
        } ?: 0
    }
}
