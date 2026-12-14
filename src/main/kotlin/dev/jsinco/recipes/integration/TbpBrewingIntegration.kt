package dev.jsinco.recipes.integration

import dev.jsinco.brewery.api.brew.Brew
import dev.jsinco.brewery.api.brew.BrewQuality
import dev.jsinco.brewery.api.brew.BrewScore
import dev.jsinco.brewery.api.ingredient.IngredientGroup
import dev.jsinco.brewery.bukkit.api.TheBrewingProjectApi
import dev.jsinco.recipes.BreweryRecipes
import dev.jsinco.recipes.listeners.TheBrewingProjectListener
import dev.jsinco.recipes.recipe.BreweryRecipe
import dev.jsinco.recipes.recipe.BreweryRecipeGroup
import dev.jsinco.recipes.util.Logger
import dev.jsinco.recipes.util.TBPRecipeConverter
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.OfflinePlayer
import org.bukkit.inventory.ItemStack
import kotlin.jvm.java
import kotlin.jvm.optionals.getOrNull

object TbpBrewingIntegration : BrewingIntegration {

    private lateinit var tbpApi: TheBrewingProjectApi
    private lateinit var recipeMap: Map<String, BreweryRecipe>

    fun getApi(): TheBrewingProjectApi {
        if (!this::tbpApi.isInitialized) {
            this.tbpApi = Bukkit.getServicesManager().load(TheBrewingProjectApi::class.java)!!
        }
        return tbpApi
    }

    override fun createItem(identifier: String): ItemStack? {
        val recipe = getApi().recipeRegistry.getRecipe(identifier).getOrNull() ?: return null
        return recipe.getRecipeResult(BrewQuality.EXCELLENT).newLorelessItem()
    }

    override fun createBrew(identifier: String, quality: BrewSpawnQuality): ItemStack? {
        val api = getApi()
        val recipe = api.recipeRegistry.getRecipe(identifier).getOrNull() ?: return null
        val brew = api.brewManager.createBrew(recipe.steps)
        val tbpQuality = when (quality) {
            BrewSpawnQuality.EXCELLENT -> BrewQuality.EXCELLENT
            BrewSpawnQuality.GOOD -> BrewQuality.GOOD
            BrewSpawnQuality.BAD -> BrewQuality.BAD
        }
        val match = api.brewManager.matcher()
            .matchAgainstOnly(recipe)
            .build()
            .match(brew)
        overrideScoreQuality(match.score(), tbpQuality)
        return match.toItem(Brew.State.Other(), tbpQuality)
    }

    // The brew is replicated perfectly, so its score (and the star rating in its lore) would always be excellent
    // TBP's own replicate command overrides the quality of the score, which sadly isn't exposed in the API yet
    private fun overrideScoreQuality(score: BrewScore, quality: BrewQuality) {
        try {
            score.javaClass.getMethod("setQualityOverride", BrewQuality::class.java).invoke(score, quality)
        } catch (e: ReflectiveOperationException) {
            Logger.logErr("Could not override the quality of a replicated brew, its lore may show the wrong score")
            Logger.logErr(e)
        }
    }

    override fun spawnBrewPermission() = "brewery.command.replicate"

    override fun brewDisplayName(identifier: String, goodQuality: Boolean): Component? {
        val recipe = getApi().recipeRegistry.getRecipe(identifier).getOrNull() ?: return null
        val quality = if (goodQuality) BrewQuality.GOOD else BrewQuality.EXCELLENT
        return recipe.getRecipeResult(quality).displayName()
    }

    override fun cookingMinuteTicks(): Long {
        try {
            Class.forName("dev.jsinco.brewery.api.config.Configuration")
            return getApi().configuration.cauldrons().cookingMinuteTicks()
        } catch (e: ClassNotFoundException) {
            return 20 * 60 // default
        }
    }

    override fun agingYearTicks(): Long {
        try {
            Class.forName("dev.jsinco.brewery.api.config.Configuration")
            return getApi().configuration.barrels().agingYearTicks()
        } catch (_: ClassNotFoundException) {
            return 20 * 60 * 20 // default
        }
    }

    override fun allRecipes(): Collection<BreweryRecipe> {
        return getRecipeMap().values
    }

    override fun getRecipe(id: String): BreweryRecipe? {
        return getRecipeMap()[id]
    }

    override fun allGroups(): Collection<String> {
        return getApi().recipeRegistry.recipeGroups.map { it.id() }
    }

    override fun getGroup(id: String): BreweryRecipeGroup? {
        val group = getApi().recipeRegistry.getRecipeGroup(id).getOrNull() ?: return null
        return BreweryRecipeGroup(group.id(), group.displayName(), group.recipes().mapNotNull { getRecipe(it.recipeName) })
    }

    override fun reload() {
        recipeMap = getApi().recipeRegistry.recipes
            .map { TBPRecipeConverter.convert(it) }
            .associateBy { it.identifier }
    }

    private fun getRecipeMap(): Map<String, BreweryRecipe> {
        if (this::recipeMap.isInitialized && !recipeMap.isEmpty()) {
            return recipeMap
        }
        if (!Bukkit.getServicesManager().isProvidedFor(TheBrewingProjectApi::class.java)) {
            return mapOf()
        }
        val provider = getApi()
        recipeMap = provider.recipeRegistry.recipes
            .map { TBPRecipeConverter.convert(it) }
            .associateBy { it.identifier }
        return recipeMap
    }

    override fun brewIngredientColor(ingredientKey: String): Color? {
        val normalizedKey = ingredientKey.substringAfterLast(':')
        return (getApi().recipeRegistry.getRecipe(normalizedKey).getOrNull()
            ?: getApi().recipeRegistry.getRecipe(ingredientKey).getOrNull())
            ?.getRecipeResult(BrewQuality.EXCELLENT)
            ?.newLorelessItem()
            ?.getData(DataComponentTypes.POTION_CONTENTS)
            ?.customColor()
    }

    override fun ingredientColor(ingredientKey: String): Color? {
        val manager = getApi().resolvedIngredientManager;
        if (!manager.isDone) return null;
        val ingredient = manager.join().getIngredient(ingredientKey)?.getOrNull() ?: return null;
        val baseIngredient = if (ingredient is IngredientGroup) {
            ingredient.alternatives().firstOrNull()?.toBaseIngredient()
        } else ingredient.toBaseIngredient()
        return baseIngredient
            ?.color()
            ?.orElse(null)
            ?.let { Color.fromRGB(it.red, it.green, it.blue) }
    }

    override fun enable(breweryRecipes: BreweryRecipes) {
        Bukkit.getPluginManager().registerEvents(TheBrewingProjectListener(getApi()), breweryRecipes)
    }

    override fun score(recipe: BreweryRecipe): Double {
        val steps = TBPRecipeConverter.convert(recipe)
        val brew = getApi().brewManager.createBrew(steps)
        val tbpRecipe = getApi().recipeRegistry.getRecipe(recipe.identifier).orElse(null) ?: return 0.0
        return brew.score(tbpRecipe).score()
    }

    override fun scoreDisplayName(recipe: BreweryRecipe): Component? {
        val steps = TBPRecipeConverter.convert(recipe)
        val brew = getApi().brewManager.createBrew(steps)
        val tbpRecipe = getApi().recipeRegistry.getRecipe(recipe.identifier).orElse(null) ?: return null
        return brew.score(tbpRecipe).displayName()
    }

    override fun drunkenness(player: OfflinePlayer): Double {
        val drunkState = getApi().drunksManager.getDrunkState(player.uniqueId) ?: return 0.0
        for ((modifier, value) in drunkState.modifiers()) {
            if (modifier.name == "alcohol") {
                val range = modifier.maxValue - modifier.minValue
                if (range == 0.0) return 0.0
                return 100.0 * (value - modifier.minValue) / range
            }
        }
        return 0.0
    }

}