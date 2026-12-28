package com.movtery.zalithlauncher.discord

import android.app.Activity

/**
 * Discord Rich Presence disabled in Doctor Craft.
 * Kept as no-op methods for compatibility.
 */
object DiscordPresence {
    fun start(activity: Activity) = Unit
    fun update(details: String, state: String) = Unit
    fun clear() = Unit
}
