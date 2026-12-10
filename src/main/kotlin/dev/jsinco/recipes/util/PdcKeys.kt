package dev.jsinco.recipes.util

import dev.jsinco.recipes.BreweryRecipes
import org.bukkit.NamespacedKey

object PdcKeys {
    val BOOK_KEY: NamespacedKey = BreweryRecipes.key("recipe-book")
    val ADMIN_BOOK_KEY: NamespacedKey = BreweryRecipes.key("admin-recipe-book")
    val LEGACY_BOOK_KEY: NamespacedKey = NamespacedKey("breweryx", "recipe-book")
    val RECIPE_KEY = BreweryRecipes.key("recipe")
    val FLAW_KEY = BreweryRecipes.key("flaw")
    val RECIPE_VIEW_KEY = BreweryRecipes.key("recipe-view")
    val GUI_RECIPE_KEY = BreweryRecipes.key("gui_recipe")
}
