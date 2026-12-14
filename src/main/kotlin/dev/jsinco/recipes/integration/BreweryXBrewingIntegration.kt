package dev.jsinco.recipes.integration

import com.dre.brewery.BPlayer
import com.dre.brewery.configuration.ConfigManager
import com.dre.brewery.configuration.files.Config
import com.dre.brewery.recipe.BRecipe
import com.dre.brewery.utility.BUtil
import dev.jsinco.recipes.BreweryRecipes
import dev.jsinco.recipes.recipe.BreweryRecipe
import dev.jsinco.recipes.util.BreweryXRecipeConverter
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
import org.bukkit.Color
import org.bukkit.OfflinePlayer
import org.bukkit.inventory.ItemStack

object BreweryXBrewingIntegration : BrewingIntegration {


    private lateinit var recipeMap: Map<String, BreweryRecipe>

    override fun createItem(identifier: String): ItemStack? {
        val recipe = BRecipe.getRecipes().first { it.id.equals(identifier, true) } ?: return null
        return recipe.createBrew(10).createItem()
    }

    override fun createBrew(identifier: String, quality: BrewSpawnQuality): ItemStack? {
        val recipe = BRecipe.getRecipes().firstOrNull { it.id.equals(identifier, true) } ?: return null
        val breweryXQuality = when (quality) {
            BrewSpawnQuality.EXCELLENT -> 10
            BrewSpawnQuality.GOOD -> 5
            BrewSpawnQuality.BAD -> 1
        }
        return recipe.createBrew(breweryXQuality).createItem(recipe)
    }

    override fun spawnBrewPermission() = "brewery.cmd.create"

    override fun brewDisplayName(identifier: String, goodQuality: Boolean): Component? {
        val recipe = BRecipe.getRecipes().firstOrNull { it.id.equals(identifier, true) } ?: return null
        val quality = if (goodQuality) 5 else 10
        return LegacyComponentSerializer.legacySection().deserialize(BUtil.color(recipe.getName(quality)))
    }

    override fun cookingMinuteTicks(): Long {
        return 20 * 60 // not configurable
    }

    override fun agingYearTicks(): Long {
        try {
            Class.forName("com.dre.brewery.configuration.ConfigManager")
            return (ConfigManager.getConfig(Config::class.java).agingYearDuration * 60 * 20).toLong();
        } catch (e: ClassNotFoundException) {
            return 20 * 60 * 20 // default
        }
    }

    override fun allRecipes(): Collection<BreweryRecipe> {
        return getRecipeMap().values
    }

    override fun getRecipe(id: String): BreweryRecipe? {
        return getRecipeMap()[id]
    }

    private fun getRecipeMap(): Map<String, BreweryRecipe> {
        if (this::recipeMap.isInitialized && !recipeMap.isEmpty()) {
            return recipeMap
        }
        recipeMap = BRecipe.getRecipes()
            .map { BreweryXRecipeConverter.convert(it) }
            .associateBy { it.identifier }
        return recipeMap
    }

    override fun reload() {
        recipeMap = BRecipe.getRecipes()
            .map { BreweryXRecipeConverter.convert(it) }
            .associateBy { it.identifier }
    }

    override fun enable(breweryRecipes: BreweryRecipes) {
    }

    override fun brewIngredientColor(ingredientKey: String): Color? =
        BRecipe.getRecipes().firstOrNull { it.id.equals(ingredientKey, ignoreCase = true) }?.color?.color

    override fun ingredientColor(ingredientKey: String): Color? = null

    override fun score(recipe: BreweryRecipe): Double = 1.0

    override fun drunkenness(player: OfflinePlayer): Double =
        BPlayer.get(player)?.drunkenness?.toDouble() ?: 0.0

}