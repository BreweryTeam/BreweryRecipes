package dev.jsinco.recipes.integration

import dev.jsinco.recipes.BreweryRecipes
import dev.jsinco.recipes.gui.GuiItem
import dev.jsinco.recipes.recipe.BreweryRecipe
import dev.jsinco.recipes.recipe.BreweryRecipeGroup
import dev.jsinco.recipes.recipe.UndiscoveredRecipe
import dev.jsinco.recipes.recipe.RecipeDisplay
import dev.jsinco.recipes.util.PdcKeys
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.ItemLore
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.translation.GlobalTranslator
import org.bukkit.Color
import org.bukkit.OfflinePlayer
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

interface BrewingIntegration {
    fun createGuiItem(recipeDisplay: RecipeDisplay): GuiItem? {
        return createDisplayItem(
            recipeDisplay,
            goodQualityName = BreweryRecipes.guiConfig.recipes.useGoodQualityName
        )?.let { item ->
            item.editPersistentDataContainer {
                it.set(PdcKeys.GUI_RECIPE_KEY, PersistentDataType.STRING, recipeDisplay.recipeKey())
            }
            GuiItem(item, GuiItem.Type.RECIPE)
        }
    }

    fun createDisplayItem(
        recipeDisplay: RecipeDisplay,
        base: ItemStack? = null,
        goodQualityName: Boolean = false
    ): ItemStack? {
        val item = base ?: if (recipeDisplay is UndiscoveredRecipe) {
            BreweryRecipes.guiConfig.recipes.undiscoveredItem.generateItem()
        } else {
            val customItemConfig = BreweryRecipes.guiConfig.recipes.customItem
            if (customItemConfig.enabled) {
                customItemConfig.item.generateItem()
            } else {
                createItem(recipeDisplay.recipeKey()) ?: return null
            }
        }
        val brewDisplayName = brewDisplayName(recipeDisplay.recipeKey(), goodQualityName)
            ?.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)
            ?: return null
        val displayName = recipeDisplay.displayName(brewDisplayName)
        val lore = recipeDisplay.toLore() ?: return null
        item.setData(
            DataComponentTypes.CUSTOM_NAME,
            GlobalTranslator.render(displayName, BreweryRecipes.recipesConfig.language)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)
                .colorIfAbsent(NamedTextColor.WHITE)
        )
        item.setData(DataComponentTypes.LORE, ItemLore.lore(lore))
        return item
    }

    fun createItem(identifier: String): ItemStack?
    fun createBrew(identifier: String, quality: BrewSpawnQuality): ItemStack?
    fun spawnBrewPermission(): String
    fun brewDisplayName(identifier: String, goodQuality: Boolean = false): Component?
    fun brewIngredientColor(ingredientKey: String): Color?
    fun ingredientColor(ingredientKey: String): Color?
    fun cookingMinuteTicks(): Long
    fun agingYearTicks(): Long
    fun allRecipes(): Collection<BreweryRecipe>
    fun getRecipe(id: String): BreweryRecipe?
    fun allGroups(): Collection<String> = emptyList()
    fun hasCustomGroups(): Boolean {
        val groups = allGroups()
        return groups.size > 1 || (groups.size == 1 && groups.first() != "recipes")
    }
    fun getGroup(id: String): BreweryRecipeGroup? = null
    fun reload()

    fun enable(breweryRecipes: BreweryRecipes)
    fun score(recipe: BreweryRecipe): Double
    fun scoreDisplayName(recipe: BreweryRecipe): Component? = null

    /**
     * The player's drunkenness, from 0.0 to 100.0
     */
    fun drunkenness(player: OfflinePlayer): Double
}