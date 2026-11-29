package dev.jsinco.recipes.listeners

import dev.jsinco.recipes.BreweryRecipes
import dev.jsinco.recipes.gui.CooldownManager
import dev.jsinco.recipes.recipe.RecipeView
import dev.jsinco.recipes.recipe.RecipeViewLoreWriter
import dev.jsinco.recipes.util.BookUtil
import dev.jsinco.recipes.util.RecipeItemUtil
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.translation.Argument
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.inventory.PrepareItemCraftEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack
import java.util.UUID

class RecipeItemListener : Listener {

    companion object {
        private val MERGE_CLICKS = setOf(ClickType.LEFT, ClickType.RIGHT, ClickType.CREATIVE)
    }

    private val config get() = BreweryRecipes.recipesConfig.recipeItems

    private val lastRedundancyNotice: MutableMap<UUID, Any> = mutableMapOf()

    @EventHandler(priority = EventPriority.NORMAL)
    fun onPlayerInteract(event: PlayerInteractEvent) {
        if (event.action != Action.RIGHT_CLICK_BLOCK && event.action != Action.RIGHT_CLICK_AIR) return
        if (!config.enabled || !config.redeemOnRightClick) return

        val item = event.item ?: return
        if (!RecipeItemUtil.isRecipeItem(item)) return

        val player = event.player
        val recipeView = RecipeItemUtil.readView(item)?.takeIf { RecipeItemUtil.isKnownRecipe(it) } ?: run {
            player.sendMessage(Component.translatable("breweryrecipes.spawning.item.expired"))
            return
        }
        if (BreweryRecipes.recipeViewManager.getViews(player.uniqueId)
                .filter { it.recipeIdentifier == recipeView.recipeIdentifier }
                .any { it.fragmentation() == 0.0 }
        ) {
            player.sendMessage(Component.translatable("breweryrecipes.spawning.item.already-complete"))
            return
        }

        mergeIntoBook(player, recipeView, "breweryrecipes.spawning.item.redeemed")
        BreweryRecipes.recipesConfig.sounds.merge.play(player)
        item.amount -= 1
    }

    @EventHandler(ignoreCancelled = true)
    fun onRecipeBookClick(event: InventoryClickEvent) {
        if (!config.enabled || !config.mergeOntoRecipeBook) return
        //if (event.clickedInventory !is PlayerInventory) return
        if (event.click !in MERGE_CLICKS) return

        val clicked = event.currentItem ?: return
        if (!BookUtil.isBook(clicked)) return

        val cursor = event.cursor
        if (!RecipeItemUtil.isRecipeItem(cursor)) return

        val player = event.whoClicked as? Player ?: return
        val recipeView = RecipeItemUtil.readView(cursor)?.takeIf { RecipeItemUtil.isKnownRecipe(it) } ?: run {
            player.sendMessage(Component.translatable("breweryrecipes.spawning.item.expired"))
            return
        }

        event.isCancelled = true
        if (!config.mergeRedundant && !revealsNewInfo(bookView(player, recipeView.recipeIdentifier), recipeView)) {
            player.sendActionBar(Component.translatable("breweryrecipes.recipe-item.nothing-new"))
            player.playSound(CooldownManager.getSound())
            player.updateInventory()
            return
        }
        mergeIntoBook(player, recipeView)
        BreweryRecipes.recipesConfig.sounds.merge.play(player)

        // Someone please fix events in creative mode
        if (event.click != ClickType.CREATIVE) {
            val remaining = cursor.clone().also { it.amount -= 1 }
            player.setItemOnCursor(if (remaining.isEmpty) null else remaining)
        }
        player.updateInventory()
    }

    @EventHandler
    fun onPrepareCraft(event: PrepareItemCraftEvent) {
        if (!config.enabled) return
        if (event.recipe != null) return // don't override registered recipes
        val player = event.view.player as? Player ?: return
        val plan = craftPlan(player, event.inventory.matrix)
        if (plan == null) {
            lastRedundancyNotice.remove(player.uniqueId)
            return
        }
        event.inventory.result = plan.result
        notifyRedundancy(player, event.inventory.matrix, plan)
    }

    @EventHandler
    fun onInventoryClose(event: InventoryCloseEvent) {
        lastRedundancyNotice.remove(event.player.uniqueId)
    }

    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        lastRedundancyNotice.remove(event.player.uniqueId)
    }

    private fun notifyRedundancy(player: Player, matrix: Array<ItemStack?>, plan: RecipeCraftPlan) {
        if (plan.skippedSlots.isEmpty()) {
            lastRedundancyNotice.remove(player.uniqueId)
            return
        }
        if (plan.result != null) return
        val notice = plan.skippedSlots.associateWith { matrix[it]?.asOne() }
        if (lastRedundancyNotice[player.uniqueId] == notice) return
        lastRedundancyNotice[player.uniqueId] = notice

        player.sendActionBar(Component.translatable("breweryrecipes.recipe-item.nothing-new"))
        player.playSound(CooldownManager.getSound())
    }

    @EventHandler(ignoreCancelled = true)
    fun onCraftResultClick(event: InventoryClickEvent) {
        if (event.slotType != InventoryType.SlotType.RESULT) return
        if (!config.enabled) return

        val inventory = event.inventory as? CraftingInventory ?: return
        val player = event.whoClicked as? Player ?: return
        val plan = craftPlan(player, inventory.matrix) ?: return

        if (plan.result == null) {
            if (inventory.result?.isEmpty != false) {
                event.isCancelled = true
                player.sendActionBar(Component.translatable("breweryrecipes.recipe-item.nothing-new"))
                player.playSound(CooldownManager.getSound())
            }
            return
        }

        // Don't interfere with any other crafting recipes
        if (inventory.result?.isSimilar(plan.result) != true) return

        event.isCancelled = true
        if (!deliverResult(player, event.click, plan.result)) return
        plan.viewsToMerge.forEach { mergeIntoBook(player, it) }
        consumeMatrix(inventory, plan.slotsToConsume)
        val sounds = BreweryRecipes.recipesConfig.sounds
        (if (plan.viewsToMerge.isEmpty()) sounds.combine else sounds.merge).play(player)
        player.updateInventory()
    }

    // result is null when nothing in the grid would add new info
    private data class RecipeCraftPlan(
        val result: ItemStack?,
        val viewsToMerge: List<RecipeView>,
        val slotsToConsume: Set<Int>,
        val skippedSlots: Set<Int>
    )

    private data class SlotView(val slot: Int, val view: RecipeView)

    private fun craftPlan(player: Player, matrix: Array<ItemStack?>): RecipeCraftPlan? {
        val occupied = matrix.withIndex().filter { (_, stack) -> stack != null && !stack.isEmpty }
        val bookSlots = occupied.filter { BookUtil.isBook(it.value!!) }.map { it.index }
        val recipeSlots = occupied.filter { RecipeItemUtil.isRecipeItem(it.value!!) }
        if (recipeSlots.isEmpty() || bookSlots.size + recipeSlots.size != occupied.size) return null
        val recipeViews = recipeSlots.mapNotNull { (slot, stack) ->
            RecipeItemUtil.readView(stack!!)
                ?.takeIf { RecipeItemUtil.isKnownRecipe(it) }
                ?.let { SlotView(slot, it) }
        }
        if (recipeViews.size != recipeSlots.size) return null // shouldn't happen

        if (bookSlots.size == 1) {
            if (!config.mergeInCraftingGrid) return null
            return mergePlan(player, matrix[bookSlots.first()]!!, bookSlots.first(), recipeViews)
        }
        if (bookSlots.isEmpty() && recipeViews.size > 1) {
            if (!config.combineInCraftingGrid) return null
            return combinePlan(recipeViews)
        }
        return null
    }

    private fun mergePlan(player: Player, book: ItemStack, bookSlot: Int, recipeViews: List<SlotView>): RecipeCraftPlan {
        val consumed = recipeViews.groupBy { it.view.recipeIdentifier }
            .flatMap { (identifier, slotViews) ->
                if (config.mergeRedundant) slotViews
                else selectNonRedundant(bookView(player, identifier), slotViews)
            }
        val allSlots = recipeViews.map { it.slot }.toSet()
        if (consumed.isEmpty()) return RecipeCraftPlan(null, listOf(), setOf(), allSlots)

        val consumedSlots = consumed.map { it.slot }.toSet()
        return RecipeCraftPlan(
            book.clone().also { it.amount = 1 },
            consumed.groupBy { it.view.recipeIdentifier }
                .values
                .mapNotNull { group -> RecipeItemUtil.mergeManyViews(group.map { it.view }) },
            consumedSlots + bookSlot,
            allSlots - consumedSlots
        )
    }

    private fun combinePlan(recipeViews: List<SlotView>): RecipeCraftPlan? {
        if (recipeViews.map { it.view.recipeIdentifier }.distinct().size != 1) return null

        val consumed = if (config.combineRedundant) recipeViews else selectNonRedundant(null, recipeViews)
        val allSlots = recipeViews.map { it.slot }.toSet()
        if (consumed.size < 2) return RecipeCraftPlan(null, listOf(), setOf(), allSlots)

        val merged = RecipeItemUtil.mergeManyViews(consumed.map { it.view }) ?: return null
        val consumedSlots = consumed.map { it.slot }.toSet()
        return RecipeCraftPlan(
            RecipeItemUtil.createRecipeItem(merged) ?: return null,
            listOf(),
            consumedSlots,
            allSlots - consumedSlots
        )
    }

    private fun bookView(player: Player, recipeIdentifier: String): RecipeView? {
        return BreweryRecipes.recipeViewManager.getViews(player.uniqueId)
            .firstOrNull { it.recipeIdentifier == recipeIdentifier }
    }

    // Find the combinations that would add new info about the recipe
    private fun selectNonRedundant(start: RecipeView?, candidates: List<SlotView>): List<SlotView> {
        val minimalizedStart = start?.let { RecipeViewLoreWriter.clearRedundantFlaws(it) }
        val sorted = candidates
            .map { it to RecipeViewLoreWriter.clearRedundantFlaws(it.view) }
            .sortedBy { (_, minimalized) -> minimalized.fragmentation() }

        val selected = mutableListOf<Pair<SlotView, RecipeView>>()
        var current = minimalizedStart
        for (candidate in sorted) {
            if (current != null && current.fragmentation() == 0.0) break
            current = mergeIfNotRedundant(current, candidate.second) ?: continue
            selected += candidate
        }

        val target = current?.fragmentation() ?: return listOf()
        for (candidate in selected.toList()) {
            val others = selected.filter { it !== candidate }.map { it.second }
            val without = mergeAll(listOfNotNull(minimalizedStart) + others) ?: continue
            if (without.fragmentation() <= target) selected.remove(candidate)
        }
        return selected.map { it.first }
    }

    private fun mergeAll(views: List<RecipeView>): RecipeView? {
        if (views.isEmpty()) return null
        return RecipeViewLoreWriter.clearRedundantFlaws(views.reduce(RecipeViewLoreWriter::mergeFlaws))
    }

    private fun revealsNewInfo(base: RecipeView?, incoming: RecipeView): Boolean {
        return mergeIfNotRedundant(base?.let { RecipeViewLoreWriter.clearRedundantFlaws(it) }, incoming) != null
    }

    // null when merging <incoming> wouldn't reveal anything new about the recipe
    private fun mergeIfNotRedundant(current: RecipeView?, incoming: RecipeView): RecipeView? {
        if (current == null) return RecipeViewLoreWriter.clearRedundantFlaws(incoming)
        val merged = RecipeViewLoreWriter.clearRedundantFlaws(RecipeViewLoreWriter.mergeFlaws(current, incoming))
        return merged.takeIf { it.fragmentation() < current.fragmentation() }
    }

    private fun deliverResult(player: Player, click: ClickType, result: ItemStack): Boolean {
        return when (click) {
            ClickType.LEFT, ClickType.RIGHT -> {
                val cursor = player.itemOnCursor
                when {
                    cursor.isEmpty -> {
                        player.setItemOnCursor(result)
                        true
                    }
                    cursor.isSimilar(result) && cursor.amount < cursor.maxStackSize -> {
                        player.setItemOnCursor(cursor.clone().also { it.amount += 1 })
                        true
                    }
                    else -> false
                }
            }
            ClickType.SHIFT_LEFT, ClickType.SHIFT_RIGHT -> player.inventory.addItem(result).isEmpty()
            else -> false
        }
    }

    private fun consumeMatrix(inventory: CraftingInventory, slots: Set<Int>) {
        inventory.result = null // prevent dupes
        val matrix = inventory.matrix
        for (i in slots) {
            val stack = matrix.getOrNull(i) ?: continue
            if (stack.isEmpty) continue
            val remaining = stack.clone().also { it.amount -= 1 }
            matrix[i] = if (remaining.isEmpty) null else remaining
        }
        inventory.matrix = matrix
    }

    private fun mergeIntoBook(
        player: Player,
        recipeView: RecipeView,
        translationKey: String = "breweryrecipes.recipe-item.merged"
    ) {
        BreweryRecipes.recipeViewManager.insertOrMergeView(player.uniqueId, recipeView)
        player.sendMessage(
            Component.translatable(
                translationKey,
                Argument.component(
                    "recipe_name",
                    BreweryRecipes.brewingIntegration.brewDisplayName(
                        recipeView.recipeIdentifier,
                        BreweryRecipes.guiConfig.recipes.useGoodQualityName
                    )
                        ?: Component.text(recipeView.recipeIdentifier)
                )
            )
        )
    }
}
