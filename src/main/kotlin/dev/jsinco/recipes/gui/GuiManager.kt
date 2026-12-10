package dev.jsinco.recipes.gui

import dev.jsinco.recipes.BreweryRecipes
import dev.jsinco.recipes.configuration.GroupPosition
import dev.jsinco.recipes.configuration.SortOrder
import dev.jsinco.recipes.configuration.Visibility
import dev.jsinco.recipes.recipe.BreweryRecipeGroup
import dev.jsinco.recipes.recipe.UndiscoveredRecipe
import dev.jsinco.recipes.recipe.RecipeDetails
import dev.jsinco.recipes.recipe.RecipeDisplay
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import net.kyori.adventure.translation.GlobalTranslator
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import kotlin.collections.sortedByDescending

object GuiManager {

    fun openGui(
        viewer: Player,
        target: OfflinePlayer = viewer,
        admin: Boolean = false
    ) {
        if (!CooldownManager.tryOpen(viewer)) return
        BreweryRecipes.soundsConfig.open.play(viewer)
        when (BreweryRecipes.guiConfig.defaultView) {
            RecipeBookView.RECIPES -> openRecipesGui(BreweryRecipes.guiConfig.defaultMode, viewer, target, null, admin)
            RecipeBookView.GROUPS -> {
                if (BreweryRecipes.brewingIntegration.hasCustomGroups()) {
                    openRecipesGui(BreweryRecipes.guiConfig.defaultMode, viewer, target, null, admin)
                } else {
                    openGroupsGui(BreweryRecipes.guiConfig.defaultMode, viewer, target, admin)
                }
            }
        }
    }

    fun canViewAdminGui(player: Player) = RecipeBookMode.entries.any { it.hasOverridePermission(player) }

    fun adminMode(player: Player): RecipeBookMode {
        val defaultMode = BreweryRecipes.guiConfig.defaultMode
        return if (defaultMode.hasOverridePermission(player) || !canViewAdminGui(player)) defaultMode else defaultMode.next()
    }

    fun openAdminGui(viewer: Player) {
        if (!CooldownManager.tryOpen(viewer)) return
        BreweryRecipes.soundsConfig.open.play(viewer)
        openRecipesGui(adminMode(viewer), viewer, admin = true)
    }

    fun openRecipesGui(
        mode: RecipeBookMode,
        viewer: Player,
        target: OfflinePlayer = viewer,
        group: BreweryRecipeGroup? = null,
        admin: Boolean = false
    ) {
        val recipeDisplays: Collection<RecipeDisplay> = if (admin) {
            when (mode) {
                RecipeBookMode.FRAGMENTS -> BreweryRecipes.brewingIntegration.allRecipes().map { it.generateCompletedView() }
                RecipeBookMode.BREWED -> BreweryRecipes.brewingIntegration.allRecipes()
            }
        } else {
            when (mode) {
                RecipeBookMode.FRAGMENTS -> {
                    val recipeViews = BreweryRecipes.recipeViewManager.getViews(target.uniqueId)
                        .associateBy { it.recipeIdentifier }
                    BreweryRecipes.brewingIntegration.allRecipes()
                        .map { it.recipeKey() }
                        .mapNotNull { identifier ->
                            val details = RecipeDetails.fromConfig(BreweryRecipes.detailsConfig, identifier)
                            when (details.visibility) {
                                Visibility.VISIBLE -> recipeViews[identifier] ?: UndiscoveredRecipe(identifier)
                                Visibility.SECRET -> recipeViews[identifier]
                                Visibility.HIDDEN -> null
                            }
                        }
                }
                RecipeBookMode.BREWED -> {
                    val completedRecipes = BreweryRecipes.completedRecipeManager.getCompletedRecipes(target.uniqueId)
                        .associateBy { it.identifier }
                    BreweryRecipes.brewingIntegration.allRecipes()
                        .map { it.recipeKey() }
                        .mapNotNull { identifier ->
                            val details = RecipeDetails.fromConfig(BreweryRecipes.detailsConfig, identifier)
                            when (details.visibility) {
                                Visibility.VISIBLE, Visibility.SECRET -> completedRecipes[identifier]
                                Visibility.HIDDEN -> null
                            }
                        }
                }
            }
        }

        val gui = RecipesGui(
            viewer,
            target,
            mode,
            group,
            admin,
            sortDisplays(recipeDisplays, mode),
            { display ->
                BreweryRecipes.recipeGuiItemCache.resolve(target.uniqueId, display.recipeKey(), admin, mode) {
                    BreweryRecipes.brewingIntegration.createGuiItem(display)
                }
            }
        )
        gui.render()
        gui.open()
    }

    private fun sortDisplays(displays: Collection<RecipeDisplay>, mode: RecipeBookMode): List<RecipeDisplay> {
        val baseSorted = when (BreweryRecipes.recipesConfig.recipeSortOrder) {
            SortOrder.AS_PROVIDED -> displays.toList()
            SortOrder.ALPHABETICAL_IDENTIFIER ->
                displays.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.recipeKey() })

            SortOrder.ALPHABETICAL_NAME ->
                displays.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { plainName(it.recipeKey()) })
        }

        return when (mode) {
            RecipeBookMode.FRAGMENTS if BreweryRecipes.recipesConfig.groupFragmentsByCompleteness ->
                baseSorted.sortedBy { it.fragmentationGroup() }

            RecipeBookMode.BREWED if BreweryRecipes.recipesConfig.groupBrewNotesByScore ->
                baseSorted.sortedByDescending { if (it is UndiscoveredRecipe) -1.0 else it.scoreEquivalent() }

            else -> baseSorted
        }
    }

    private fun plainName(recipeId: String): String {
        val component = BreweryRecipes.brewingIntegration.brewDisplayName(recipeId, BreweryRecipes.guiConfig.recipes.useGoodQualityName) ?: return recipeId
        val rendered = GlobalTranslator.render(component, BreweryRecipes.recipesConfig.language)
        return PlainTextComponentSerializer.plainText().serialize(rendered)
    }

    fun groupOrder(includeAll: Boolean): List<BreweryRecipeGroup?> {
        val groupsConfig = BreweryRecipes.guiConfig.groups
        val groups = BreweryRecipes.brewingIntegration.allGroups()
            .filter { id -> groupsConfig.hiddenGroups.none { hidden -> hidden.equals(id, ignoreCase = true) } }
            .mapNotNull { id -> BreweryRecipes.brewingIntegration.getGroup(id) }
        val sorted: MutableList<BreweryRecipeGroup?> = when (groupsConfig.groupSortOrder) {
            SortOrder.AS_PROVIDED -> groups
            SortOrder.ALPHABETICAL_IDENTIFIER ->
                groups.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.id })
            SortOrder.ALPHABETICAL_NAME ->
                groups.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) {
                    val rendered = GlobalTranslator.render(it.displayName, BreweryRecipes.recipesConfig.language)
                    PlainTextComponentSerializer.plainText().serialize(rendered)
                })
        }.toMutableList()
        if (includeAll) {
            when (groupsConfig.allRecipesPosition) {
                GroupPosition.START -> sorted.addFirst(null)
                GroupPosition.END -> sorted.addLast(null)
            }
        }
        return sorted
    }

    fun openGroupsGui(
        mode: RecipeBookMode,
        viewer: Player,
        target: OfflinePlayer = viewer,
        admin: Boolean = false
    ) {
        val gui = GroupsGui(viewer, target, mode, admin)
        gui.render()
        gui.open()
    }

}
