package dev.jsinco.recipes.recipe

import dev.jsinco.recipes.BreweryRecipes
import dev.jsinco.recipes.data.PersistencyLinkedCache
import dev.jsinco.recipes.data.storage.StorageImpl
import java.util.*
import java.util.Collections.synchronizedMap

class RecipeViewManager(private val storageImpl: StorageImpl) : PersistencyLinkedCache {
    companion object {
        const val CACHE_LIFETIME: Int = 60000 // ms
    }

    private sealed interface PendingViewOp {
        data class Upsert(val view: RecipeView) : PendingViewOp
        data class Remove(val recipeKey: String) : PendingViewOp
        data object ClearAll : PendingViewOp
    }

    val backing: MutableMap<UUID, MutableList<RecipeView>> = synchronizedMap(mutableMapOf())
    private var nextGeneration: Long = 0L
    private val generations: MutableMap<UUID, Long> = mutableMapOf()
    private val pendingOps: MutableMap<UUID, MutableList<PendingViewOp>> = mutableMapOf()

    override fun initiateCacheFor(playerUuid: UUID) {
        val loadGeneration = synchronized(backing) {
            val next = ++nextGeneration
            generations[playerUuid] = next
            next
        }
        storageImpl.recipeViewSession().selectRecipeViews(playerUuid)
            .thenAccept { loaded ->
                val updated = synchronized(backing) {
                    if (generations[playerUuid] != loadGeneration) {
                        return@synchronized false
                    }
                    val ops = pendingOps.remove(playerUuid)
                    generations.remove(playerUuid)
                    if (loaded == null) {
                        return@synchronized false
                    }
                    val list = loaded.toMutableList()
                    ops?.forEach { op ->
                        when (op) {
                            is PendingViewOp.Upsert -> {
                                list.removeIf { it.recipeIdentifier == op.view.recipeIdentifier }
                                list.add(op.view)
                            }
                            is PendingViewOp.Remove -> {
                                list.removeIf { it.recipeIdentifier == op.recipeKey }
                            }
                            PendingViewOp.ClearAll -> list.clear()
                        }
                    }
                    backing[playerUuid] = list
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

    fun getViews(playerUuid: UUID): List<RecipeView> {
        return synchronized(backing) {
            backing[playerUuid]?.toList() ?: emptyList()
        }
    }

    fun contains(playerUuid: UUID, recipeKey: String): Boolean {
        return synchronized(backing) {
            backing[playerUuid]?.any { it.recipeIdentifier == recipeKey } ?: false
        }
    }

    fun insertOrUpdateView(playerUuid: UUID, recipeView: RecipeView) {
        synchronized(backing) {
            val recipeViews = backing.computeIfAbsent(playerUuid) {
                mutableListOf()
            }
            recipeViews.removeIf { it.recipeIdentifier == recipeView.recipeIdentifier }
            recipeViews.add(recipeView)
            if (generations.containsKey(playerUuid)) {
                pendingOps.computeIfAbsent(playerUuid) { mutableListOf() }.add(PendingViewOp.Upsert(recipeView))
            }
        }
        storageImpl.recipeViewSession().insertOrUpdateRecipeView(playerUuid, recipeView)
        BreweryRecipes.recipeGuiItemCache.invalidate(playerUuid, recipeView.recipeIdentifier)
    }

    fun insertOrMergeView(playerUuid: UUID, incoming: RecipeView) {
        val minimalized = synchronized(backing) {
            val list = backing.computeIfAbsent(playerUuid) { mutableListOf() }
            val idx = list.indexOfFirst { it.recipeIdentifier == incoming.recipeIdentifier }
            val result = if (idx < 0) {
                RecipeViewLoreWriter.clearRedundantFlaws(incoming).also { list.add(it) }
            } else {
                val existing = list[idx]
                val merged = RecipeViewLoreWriter.mergeFlaws(existing, incoming)
                RecipeViewLoreWriter.clearRedundantFlaws(merged).also { list[idx] = it }
            }
            if (generations.containsKey(playerUuid)) {
                pendingOps.computeIfAbsent(playerUuid) { mutableListOf() }.add(PendingViewOp.Upsert(result))
            }
            result
        }
        storageImpl.recipeViewSession().insertOrUpdateRecipeView(playerUuid, minimalized)
        BreweryRecipes.recipeGuiItemCache.invalidate(playerUuid, minimalized.recipeIdentifier)
    }

    fun removeView(playerUuid: UUID, recipeKey: String) {
        synchronized(backing) {
            val recipeViews = backing.computeIfAbsent(playerUuid) {
                mutableListOf()
            }
            recipeViews.removeIf { it.recipeIdentifier == recipeKey }
            if (generations.containsKey(playerUuid)) {
                pendingOps.computeIfAbsent(playerUuid) { mutableListOf() }.add(PendingViewOp.Remove(recipeKey))
            }
        }
        storageImpl.recipeViewSession().removeRecipeView(playerUuid, recipeKey)
        BreweryRecipes.recipeGuiItemCache.invalidate(playerUuid, recipeKey)
    }

    fun removeAll(playerUuid: UUID) {
        val views = synchronized(backing) {
            if (generations.containsKey(playerUuid)) {
                pendingOps.computeIfAbsent(playerUuid) { mutableListOf() }.add(PendingViewOp.ClearAll)
            }
            backing.remove(playerUuid)
        }
        views?.forEach {
            storageImpl.recipeViewSession().removeRecipeView(playerUuid, it.recipeIdentifier)
        }
        BreweryRecipes.recipeGuiItemCache.clearAll(playerUuid)
    }

}