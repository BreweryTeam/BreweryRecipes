package dev.jsinco.recipes.configuration

import eu.okaeri.configs.OkaeriConfig
import eu.okaeri.configs.annotation.Comment
import eu.okaeri.configs.annotation.CustomKey

class AdminGuiConfig : OkaeriConfig() {

    @Comment(
        "Hand out a copy of a brew when clicking it in the admin recipe book?",
        "Left-click: excellent quality, middle-click or F: good quality, right-click: bad quality"
    )
    @CustomKey("give-brews-on-click")
    var giveBrewsOnClick: Boolean = true

    @Comment(
        "Only hand out brews to players who are allowed to spawn in brews?",
        "(brewery.command.replicate for TheBrewingProject, brewery.cmd.create for BreweryX)?"
    )
    @CustomKey("give-brews-require-permission")
    var giveBrewsRequirePermission: Boolean = true
}
