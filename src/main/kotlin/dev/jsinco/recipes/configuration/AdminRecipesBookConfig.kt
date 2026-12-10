package dev.jsinco.recipes.configuration

import eu.okaeri.configs.OkaeriConfig
import eu.okaeri.configs.annotation.Comment
import eu.okaeri.configs.annotation.CustomKey
import net.kyori.adventure.text.Component
import org.bukkit.Material

class AdminRecipesBookConfig : OkaeriConfig() {

    @Comment(
        "Only allow players who are permitted to view the admin recipe book",
        "(breweryrecipes.override.view.fragments or breweryrecipes.override.view.brewed) to use the admin recipe book item?"
    )
    @CustomKey("require-permission")
    var requirePermission: Boolean = true

    @CustomKey("item")
    var item = ConfigItem.Builder()
        .material(Material.KNOWLEDGE_BOOK)
        .name(Component.translatable("breweryrecipes.item.admin-book"))
        .build()
}
