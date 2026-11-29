package dev.jsinco.recipes.listeners

import dev.jsinco.recipes.BreweryRecipes
import dev.jsinco.recipes.recipe.flaws.creation.RecipeViewCreator
import dev.jsinco.recipes.util.PdcKeys
import dev.jsinco.recipes.util.RecipeItemUtil
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.translation.Argument
import org.bukkit.NamespacedKey
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.persistence.PersistentDataType
import kotlin.random.Random

class RecipeListener : Listener {

    private val legacyRecipeKeys = listOf(
        NamespacedKey("brewery", "recipe-key"),
        NamespacedKey("breweryx", "recipe-key")
    )

    @EventHandler(priority = EventPriority.NORMAL)
    fun onPlayerInteract(event: PlayerInteractEvent) {
        if (event.action != Action.RIGHT_CLICK_BLOCK && event.action != Action.RIGHT_CLICK_AIR) return
        val item = event.item ?: return
        if (item.isEmpty) return
        if (RecipeItemUtil.isRecipeItem(item)) return // handled by RecipeItemListener

        val pdc = item.persistentDataContainer
        val legacyIdentifier = legacyRecipeKeys.firstNotNullOfOrNull { pdc.get(it, PersistentDataType.STRING) }
        if (BreweryRecipes.recipesConfig.migrate && legacyIdentifier != null) {
            val recipe = BreweryRecipes.brewingIntegration.getRecipe(legacyIdentifier) ?: run {
                event.player.sendMessage(Component.translatable("breweryrecipes.spawning.item.expired"))
                return
            }
            BreweryRecipes.recipeViewManager.insertOrMergeView(event.player.uniqueId, recipe.generateCompletedView())
            event.player.sendMessage(
                Component.translatable(
                    "breweryrecipes.spawning.item.redeemed",
                    Argument.component(
                        "recipe_name",
                        BreweryRecipes.brewingIntegration.brewDisplayName(recipe.identifier, BreweryRecipes.guiConfig.recipes.useGoodQualityName)
                            ?: Component.text("Unknown")
                    )
                )
            )
            BreweryRecipes.recipesConfig.sounds.merge.play(event.player)
            item.amount -= 1
            return
        }

        if (!pdc.has(PdcKeys.RECIPE_KEY, PersistentDataType.STRING)) return
        val recipeIdentifier = pdc.get(PdcKeys.RECIPE_KEY, PersistentDataType.STRING) ?: return
        val flaw = if (pdc.has(PdcKeys.FLAW_KEY)) {
            val actual = pdc.get(PdcKeys.FLAW_KEY, PersistentDataType.STRING)
            RecipeViewCreator.Type.entries.first { it.name.equals(actual, true) }
        } else null
        val recipe = BreweryRecipes.brewingIntegration.getRecipe(recipeIdentifier) ?: run {
            event.player.sendMessage(Component.translatable("breweryrecipes.spawning.item.expired"))
            return
        }
        if (BreweryRecipes.recipeViewManager.getViews(event.player.uniqueId)
                .filter {
                    it.recipeIdentifier == recipeIdentifier
                }.any { it.fragmentation() == 0.0 }
        ) {
            event.player.sendMessage(Component.translatable("breweryrecipes.spawning.item.already-complete"))
            return
        }
        val recipeView = flaw?.let {
            recipe.generate(Random.nextDouble(50.0, 100.0), it)
        } ?: recipe.generate(0.0)
        BreweryRecipes.recipeViewManager.insertOrMergeView(event.player.uniqueId, recipeView)
        event.player.sendMessage(
            Component.translatable(
                "breweryrecipes.spawning.item.redeemed",
                Argument.component(
                    "recipe_name",
                    BreweryRecipes.brewingIntegration.brewDisplayName(recipe.identifier, BreweryRecipes.guiConfig.recipes.useGoodQualityName) ?: Component.text("Unknown")
                )
            )
        )
        BreweryRecipes.recipesConfig.sounds.merge.play(event.player)
        item.amount -= 1
    }
}