package dev.jsinco.recipes.util

import dev.jsinco.recipes.BreweryRecipes
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

object BookUtil {

    fun createBook(): ItemStack {
        val item = BreweryRecipes.recipesConfig.book.item.generateItem()
        item.editPersistentDataContainer { pdc ->
            pdc.set(PdcKeys.BOOK_KEY, PersistentDataType.INTEGER, 1)
        }
        return item
    }

    fun createAdminBook(): ItemStack {
        val item = BreweryRecipes.recipesConfig.adminBook.item.generateItem()
        item.editPersistentDataContainer { pdc ->
            pdc.set(PdcKeys.ADMIN_BOOK_KEY, PersistentDataType.INTEGER, 1)
        }
        return item
    }

    fun isBook(item: ItemStack): Boolean {
        val pdc = item.persistentDataContainer
        return pdc.has(PdcKeys.BOOK_KEY, PersistentDataType.INTEGER) || pdc.has(PdcKeys.LEGACY_BOOK_KEY)
    }

    fun isAdminBook(item: ItemStack): Boolean {
        return item.persistentDataContainer.has(PdcKeys.ADMIN_BOOK_KEY, PersistentDataType.INTEGER)
    }
}
