package dev.jsinco.recipes.recipe

import dev.jsinco.recipes.BreweryRecipes
import dev.jsinco.recipes.data.PersistencyLinkedCache
import dev.jsinco.recipes.data.storage.StorageImpl
import dev.jsinco.recipes.recipe.process.Step
import dev.jsinco.recipes.recipe.process.steps.AgeStep
import dev.jsinco.recipes.recipe.process.steps.CookStep
import dev.jsinco.recipes.recipe.process.steps.DistillStep
import dev.jsinco.recipes.recipe.process.steps.MixStep
import java.util.*
import java.util.Collections.synchronizedMap

class RecipeCompletionManager(private val storageImpl: StorageImpl) : PersistencyLinkedCache {

    private sealed interface PendingCompletionOp {
        data class Upsert(val recipe: BreweryRecipe) : PendingCompletionOp
        data class Remove(val recipeKey: String) : PendingCompletionOp
        data object ClearAll : PendingCompletionOp
    }

    val backing = synchronizedMap(mutableMapOf<UUID, MutableMap<String, BreweryRecipe>>())
    private var nextGeneration: Long = 0L
    private val generations: MutableMap<UUID, Long> = mutableMapOf()
    private val pendingOps: MutableMap<UUID, MutableList<PendingCompletionOp>> = mutableMapOf()

    fun insertOrUpdateRecipeCompletion(uuid: UUID, recipe: BreweryRecipe) {
        val accepted = synchronized(backing) {
            val existing = backing[uuid]?.get(recipe.identifier)
            if (existing != null) {
                if (existing.score > recipe.score) return@synchronized false
                if (existing.score == recipe.score) {
                    val ideal = BreweryRecipes.brewingIntegration.getRecipe(recipe.identifier) ?: return@synchronized false
                    val existingMismatches = typeMismatches(existing.steps, ideal.steps)
                    val newMismatches = typeMismatches(recipe.steps, ideal.steps)
                    if (existingMismatches < newMismatches) return@synchronized false
                    if (existingMismatches == newMismatches) {
                        if (stepDeviation(existing.steps, ideal.steps) <= stepDeviation(recipe.steps, ideal.steps)) {
                            return@synchronized false
                        }
                    }
                }
            }
            backing.computeIfAbsent(uuid) { mutableMapOf() }[recipe.identifier] = recipe
            if (generations.containsKey(uuid)) {
                pendingOps.computeIfAbsent(uuid) { mutableListOf() }.add(PendingCompletionOp.Upsert(recipe))
            }
            true
        }
        if (!accepted) return
        storageImpl.completedRecipeSession()
            .insertOrUpdateRecipeCompletion(uuid, recipe)
        BreweryRecipes.recipeGuiItemCache.invalidate(uuid, recipe.identifier)
    }

    fun removeCompletion(uuid: UUID, recipeKey: String) {
        synchronized(backing) {
            backing[uuid]?.remove(recipeKey)
            if (generations.containsKey(uuid)) {
                pendingOps.computeIfAbsent(uuid) { mutableListOf() }.add(PendingCompletionOp.Remove(recipeKey))
            }
        }
        storageImpl.completedRecipeSession()
            .removeRecipeCompletion(uuid, recipeKey)
        BreweryRecipes.recipeGuiItemCache.invalidate(uuid, recipeKey)
    }

    fun contains(playerUuid: UUID, recipeKey: String): Boolean {
        return synchronized(backing) {
            backing[playerUuid]?.containsKey(recipeKey) ?: false
        }
    }

    fun removeAll(playerUuid: UUID) {
        val recipes = synchronized(backing) {
            if (generations.containsKey(playerUuid)) {
                pendingOps.computeIfAbsent(playerUuid) { mutableListOf() }.add(PendingCompletionOp.ClearAll)
            }
            backing.remove(playerUuid)
        }
        recipes?.forEach {
            storageImpl.completedRecipeSession().removeRecipeCompletion(playerUuid, it.key)
        }
        BreweryRecipes.recipeGuiItemCache.clearAll(playerUuid)
    }

    override fun initiateCacheFor(playerUuid: UUID) {
        val loadGeneration = synchronized(backing) {
            val next = ++nextGeneration
            generations[playerUuid] = next
            next
        }
        storageImpl.completedRecipeSession()
            .selectRecipeCompletions(playerUuid)
            .thenAccept { completed ->
                val updated = synchronized(backing) {
                    if (generations[playerUuid] != loadGeneration) {
                        return@synchronized false
                    }
                    val ops = pendingOps.remove(playerUuid)
                    generations.remove(playerUuid)
                    if (completed == null) {
                        return@synchronized false
                    }
                    val map = completed.associateBy { it.recipeKey() }.toMutableMap()
                    ops?.forEach { op ->
                        when (op) {
                            is PendingCompletionOp.Upsert -> map[op.recipe.identifier] = op.recipe
                            is PendingCompletionOp.Remove -> map.remove(op.recipeKey)
                            PendingCompletionOp.ClearAll -> map.clear()
                        }
                    }
                    backing[playerUuid] = map
                    true
                }
                if (updated) {
                    BreweryRecipes.recipeGuiItemCache.clearAll(playerUuid)
                }
            }
    }

    override fun evictCacheFor(playerUuid: UUID) {
        synchronized(backing) {
            generations.remove(playerUuid)
            pendingOps.remove(playerUuid)
            backing.remove(playerUuid)
        }
        BreweryRecipes.recipeGuiItemCache.clearAll(playerUuid)
    }

    fun getCompletedRecipes(playerUuid: UUID): Collection<BreweryRecipe> {
        return synchronized(backing) {
            backing[playerUuid]?.values?.toList() ?: emptyList()
        }
    }

    private fun stepDeviation(actual: List<Step>, ideal: List<Step>): Long {
        return actual.zip(ideal).sumOf { (a, i) ->
            when {
                a is CookStep && i is CookStep -> Math.abs(a.cookingTicks - i.cookingTicks)
                a is MixStep && i is MixStep -> Math.abs(a.mixingTicks - i.mixingTicks)
                a is DistillStep && i is DistillStep -> Math.abs(a.count - i.count)
                a is AgeStep && i is AgeStep -> Math.abs(a.agingTicks - i.agingTicks)
                else -> Long.MAX_VALUE / ideal.size
            }
        }
    }

    private fun typeMismatches(actual: List<Step>, ideal: List<Step>): Int {
        return actual.zip(ideal).count { (a, i) ->
            when {
                a is CookStep && i is CookStep -> a.cauldronType != i.cauldronType
                a is MixStep && i is MixStep -> a.cauldronType != i.cauldronType
                a is AgeStep && i is AgeStep -> i.barrelType != AgeStep.BarrelType.ANY && a.barrelType != i.barrelType
                else -> false
            }
        }
    }
}