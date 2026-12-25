package dev.jsinco.recipes.recipe

import dev.jsinco.recipes.BreweryRecipes
import dev.jsinco.recipes.data.PersistencyLinkedCache
import dev.jsinco.recipes.data.StorageType
import dev.jsinco.recipes.data.storage.CompletedRecipeStorageSession
import dev.jsinco.recipes.data.storage.RecipeViewStorageSession
import dev.jsinco.recipes.data.storage.StorageImpl
import dev.jsinco.recipes.gui.RecipeBookMode
import dev.jsinco.recipes.gui.RecipeGuiItemCache
import dev.jsinco.recipes.listeners.PlayerEventListener
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID
import java.util.concurrent.CompletableFuture

class PlayerCacheLifecycleTest {

    private lateinit var viewSession: FakeRecipeViewSession
    private lateinit var completionSession: FakeCompletedRecipeSession
    private lateinit var viewManager: RecipeViewManager
    private lateinit var completionManager: RecipeCompletionManager
    private lateinit var guiItemCache: RecipeGuiItemCache

    @BeforeEach
    fun setUp() {
        viewSession = FakeRecipeViewSession()
        completionSession = FakeCompletedRecipeSession()
        val storage = FakeStorageImpl(viewSession, completionSession)
        guiItemCache = RecipeGuiItemCache()
        BreweryRecipes.recipeGuiItemCache = guiItemCache
        viewManager = RecipeViewManager(storage)
        completionManager = RecipeCompletionManager(storage)
    }

    @Test
    fun `RecipeViewManager refreshes already cached player including empty list and clears gui cache`() {
        val uuid = UUID.randomUUID()
        // Initial empty load caches an empty list
        viewSession.nextSelect = CompletableFuture.completedFuture(emptyList())
        viewManager.initiateCacheFor(uuid)
        assertTrue(viewManager.backing.containsKey(uuid))
        assertTrue(viewManager.getViews(uuid).isEmpty())

        // Populate GUI cache entry (caching null exercises the map entry without Bukkit ItemStack)
        var builderCalls = 0
        guiItemCache.resolve(uuid, "ale", admin = false, mode = RecipeBookMode.FRAGMENTS) {
            builderCalls++
            null
        }
        guiItemCache.resolve(uuid, "ale", admin = false, mode = RecipeBookMode.FRAGMENTS) {
            builderCalls++
            null
        }
        assertEquals(1, builderCalls)

        // Simulate recipe recorded on another server, then player reconnects
        viewSession.nextSelect = CompletableFuture.completedFuture(listOf(RecipeView.of("ale", emptyList())))
        viewManager.initiateCacheFor(uuid)

        assertTrue(viewManager.contains(uuid, "ale"))
        assertEquals(2, viewSession.selectCalls)

        // GUI cache must have been invalidated by the refresh
        guiItemCache.resolve(uuid, "ale", admin = false, mode = RecipeBookMode.FRAGMENTS) {
            builderCalls++
            null
        }
        assertEquals(2, builderCalls)
    }

    @Test
    fun `RecipeViewManager ignores stale async load superseded by newer load`() {
        val uuid = UUID.randomUUID()
        val staleFuture = CompletableFuture<List<RecipeView>?>()
        val freshFuture = CompletableFuture<List<RecipeView>?>()

        viewSession.nextSelect = staleFuture
        viewManager.initiateCacheFor(uuid)

        viewSession.nextSelect = freshFuture
        viewManager.initiateCacheFor(uuid)

        freshFuture.complete(listOf(RecipeView.of("mead", emptyList())))
        assertTrue(viewManager.contains(uuid, "mead"))

        // Old query completes later with outdated data; must not overwrite newer cache
        staleFuture.complete(listOf(RecipeView.of("old_recipe", emptyList())))
        assertTrue(viewManager.contains(uuid, "mead"))
        assertFalse(viewManager.contains(uuid, "old_recipe"))
    }

    @Test
    fun `RecipeViewManager ignores async load completing after eviction`() {
        val uuid = UUID.randomUUID()
        val inFlight = CompletableFuture<List<RecipeView>?>()
        viewSession.nextSelect = inFlight
        viewManager.initiateCacheFor(uuid)

        viewManager.evictCacheFor(uuid)
        inFlight.complete(listOf(RecipeView.of("ale", emptyList())))

        assertFalse(viewManager.backing.containsKey(uuid))
        assertEquals(0, viewSession.removeCalls)
    }

    @Test
    fun `RecipeViewManager preserves in-flight mutations while loading other recipes from database`() {
        val uuid = UUID.randomUUID()
        val inFlight = CompletableFuture<List<RecipeView>?>()
        viewSession.nextSelect = inFlight
        viewManager.initiateCacheFor(uuid)

        viewManager.insertOrUpdateView(uuid, RecipeView.of("local_new", emptyList()))
        viewManager.removeView(uuid, "removed_recipe")

        inFlight.complete(
            listOf(
                RecipeView.of("from_other_server", emptyList()),
                RecipeView.of("removed_recipe", emptyList())
            )
        )

        assertTrue(viewManager.contains(uuid, "from_other_server"))
        assertTrue(viewManager.contains(uuid, "local_new"))
        assertFalse(viewManager.contains(uuid, "removed_recipe"))
    }

    @Test
    fun `RecipeViewManager evictCacheFor does not delete database records`() {
        val uuid = UUID.randomUUID()
        viewSession.nextSelect = CompletableFuture.completedFuture(listOf(RecipeView.of("ale", emptyList())))
        viewManager.initiateCacheFor(uuid)

        viewManager.evictCacheFor(uuid)

        assertFalse(viewManager.backing.containsKey(uuid))
        assertEquals(0, viewSession.removeCalls)
    }

    @Test
    fun `RecipeCompletionManager refreshes cache, clears gui cache, and evicts without db delete`() {
        val uuid = UUID.randomUUID()
        val ale = BreweryRecipe("ale", emptyList(), 0.0, 9.0)
        completionSession.nextSelect = CompletableFuture.completedFuture(listOf(ale))
        completionManager.initiateCacheFor(uuid)
        assertTrue(completionManager.contains(uuid, "ale"))

        var builderCalls = 0
        guiItemCache.resolve(uuid, "ale", admin = false, mode = RecipeBookMode.BREWED) {
            builderCalls++
            null
        }
        assertEquals(1, builderCalls)

        val mead = BreweryRecipe("mead", emptyList(), 0.0, 8.0)
        completionSession.nextSelect = CompletableFuture.completedFuture(listOf(ale, mead))
        completionManager.initiateCacheFor(uuid)
        assertTrue(completionManager.contains(uuid, "mead"))

        guiItemCache.resolve(uuid, "ale", admin = false, mode = RecipeBookMode.BREWED) {
            builderCalls++
            null
        }
        assertEquals(2, builderCalls)

        completionManager.evictCacheFor(uuid)
        assertFalse(completionManager.backing.containsKey(uuid))
        assertEquals(0, completionSession.removeCalls)
    }

    @Test
    fun `RecipeCompletionManager preserves in-flight mutations and ignores stale loads`() {
        val uuid = UUID.randomUUID()
        val staleFuture = CompletableFuture<List<BreweryRecipe>?>()
        val freshFuture = CompletableFuture<List<BreweryRecipe>?>()

        completionSession.nextSelect = staleFuture
        completionManager.initiateCacheFor(uuid)

        completionSession.nextSelect = freshFuture
        completionManager.initiateCacheFor(uuid)

        completionManager.insertOrUpdateRecipeCompletion(uuid, BreweryRecipe("local_brew", emptyList(), 0.0, 10.0))
        completionManager.removeCompletion(uuid, "removed_brew")

        freshFuture.complete(
            listOf(
                BreweryRecipe("remote_brew", emptyList(), 0.0, 7.0),
                BreweryRecipe("removed_brew", emptyList(), 0.0, 5.0)
            )
        )
        staleFuture.complete(listOf(BreweryRecipe("stale_brew", emptyList(), 0.0, 1.0)))

        assertTrue(completionManager.contains(uuid, "remote_brew"))
        assertTrue(completionManager.contains(uuid, "local_brew"))
        assertFalse(completionManager.contains(uuid, "removed_brew"))
        assertFalse(completionManager.contains(uuid, "stale_brew"))
    }

    @Test
    fun `PlayerEventListener tick evicts all caches for expired players only`() {
        val expiredUuid = UUID.randomUUID()
        val activeUuid = UUID.randomUUID()

        val evictedByCache = mutableListOf<Pair<String, UUID>>()
        val cacheA = RecordingCache("view", evictedByCache)
        val cacheB = RecordingCache("completion", evictedByCache)
        val cacheC = RecordingCache("gui", evictedByCache)

        val listener = PlayerEventListener(cacheA, cacheB, cacheC)
        listener.forRemoval[expiredUuid] = System.currentTimeMillis() - 1
        listener.forRemoval[activeUuid] = System.currentTimeMillis() + 60_000

        listener.tick()

        assertFalse(listener.forRemoval.containsKey(expiredUuid))
        assertTrue(listener.forRemoval.containsKey(activeUuid))
        assertEquals(
            listOf("view" to expiredUuid, "completion" to expiredUuid, "gui" to expiredUuid),
            evictedByCache
        )
    }

    private class RecordingCache(
        private val name: String,
        private val evicted: MutableList<Pair<String, UUID>>
    ) : PersistencyLinkedCache {
        override fun initiateCacheFor(playerUuid: UUID) {}
        override fun evictCacheFor(playerUuid: UUID) {
            evicted.add(name to playerUuid)
        }
    }

    private class FakeStorageImpl(
        private val viewSession: RecipeViewStorageSession,
        private val completionSession: CompletedRecipeStorageSession
    ) : StorageImpl {
        override fun getType(): StorageType = StorageType.MySQL
        override fun recipeViewSession(): RecipeViewStorageSession = viewSession
        override fun completedRecipeSession(): CompletedRecipeStorageSession = completionSession
        override fun createTables() {}
        override fun close() {}
    }

    private class FakeRecipeViewSession : RecipeViewStorageSession {
        var nextSelect: CompletableFuture<List<RecipeView>?> = CompletableFuture.completedFuture(emptyList())
        var selectCalls: Int = 0
        var removeCalls: Int = 0

        override fun insertOrUpdateRecipeView(playerUuid: UUID, recipeView: RecipeView): CompletableFuture<Void?> =
            CompletableFuture.completedFuture(null)

        override fun removeRecipeView(playerUuid: UUID, recipeKey: String): CompletableFuture<Void?> {
            removeCalls++
            return CompletableFuture.completedFuture(null)
        }

        override fun selectRecipeViews(playerUuid: UUID): CompletableFuture<List<RecipeView>?> {
            selectCalls++
            return nextSelect
        }
    }

    private class FakeCompletedRecipeSession : CompletedRecipeStorageSession {
        var nextSelect: CompletableFuture<List<BreweryRecipe>?> = CompletableFuture.completedFuture(emptyList())
        var removeCalls: Int = 0

        override fun insertOrUpdateRecipeCompletion(playerUuid: UUID, recipe: BreweryRecipe): CompletableFuture<Void?> =
            CompletableFuture.completedFuture(null)

        override fun removeRecipeCompletion(playerUuid: UUID, recipeKey: String): CompletableFuture<Void?> {
            removeCalls++
            return CompletableFuture.completedFuture(null)
        }

        override fun selectRecipeCompletions(playerUuid: UUID): CompletableFuture<List<BreweryRecipe>?> =
            nextSelect
    }
}
