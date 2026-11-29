package dev.jsinco.recipes.configuration

import eu.okaeri.configs.OkaeriConfig
import eu.okaeri.configs.annotation.Comment
import eu.okaeri.configs.annotation.CustomKey

class SoundsConfig : OkaeriConfig() {
    @Comment("Merge sound (redeeming, dropping onto the book, crafting grid)")
    var merge = SoundConfig("item.book.page_turn", volume = 0.5f)

    @Comment("Combine sound (recipe items)")
    var combine = SoundConfig("ui.cartography_table.take_result", volume = 0.5f)

    @Comment("Opening the recipe book")
    var open = SoundConfig("item.book.page_turn", volume = 0.1f, pitch = 1.25f, seed = 0L)

    @Comment("Switching pages")
    var page = SoundConfig("block.copper_bulb.turn_on", volume = 0.5f, pitch = 1.2f)

    @Comment("Switching between fragments and brew notes")
    @CustomKey("mode-switch")
    var modeSwitch = SoundConfig("block.copper_bulb.turn_on", volume = 0.5f, pitch = 1.2f)

    @Comment("Cycling the category filter")
    var category = SoundConfig("block.copper_bulb.turn_on", volume = 0.5f, pitch = 1.2f)

    @Comment("Opening the groups overview or a group from it")
    var groups = SoundConfig("block.copper_bulb.turn_on", volume = 0.5f, pitch = 1.2f)

    @Comment("Clicking a recipe in the recipe book")
    @CustomKey("recipe-click")
    var recipeClick = SoundConfig("block.copper_bulb.turn_off", volume = 0.5f, pitch = 1.2f)

    @Comment("Action denied (cooldowns, nothing new to merge or combine)")
    var denied = SoundConfig("block.note_block.bass", volume = 0.5f)
}
