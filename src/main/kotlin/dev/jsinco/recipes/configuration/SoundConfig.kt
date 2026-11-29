package dev.jsinco.recipes.configuration

import eu.okaeri.configs.OkaeriConfig
import eu.okaeri.configs.annotation.Comment
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import org.bukkit.entity.Player

class SoundConfig() : OkaeriConfig() {

    constructor(sound: String, volume: Float = 1.0f, pitch: Float = 1.0f) : this() {
        this.sound = Key.key(sound)
        this.volume = volume
        this.pitch = pitch
    }

    var enabled: Boolean = true

    @Comment("e.g. minecraft:item.book.page_turn")
    var sound: Key? = null

    @Comment("MASTER, MUSIC, RECORD, WEATHER, BLOCK, HOSTILE, NEUTRAL, PLAYER, AMBIENT, VOICE, UI")
    var source: Sound.Source = Sound.Source.MASTER

    var volume: Float = 1.0f

    var pitch: Float = 1.0f

    fun play(player: Player) {
        if (!enabled) return
        val key = sound ?: return
        player.playSound(Sound.sound(key, source, volume, pitch))
    }
}
