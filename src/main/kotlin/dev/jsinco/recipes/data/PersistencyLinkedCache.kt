package dev.jsinco.recipes.data

import java.util.UUID

interface PersistencyLinkedCache {
    fun initiateCacheFor(playerUuid: UUID)

    /**
     * Evicts any in-memory cached state for the player without deleting persistent storage records.
     */
    fun evictCacheFor(playerUuid: UUID)
}