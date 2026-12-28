package com.movtery.zalithlauncher.discord

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.discord.socialsdk.DiscordSocialSdkInit

/** Sirf main thread se call karein. */
object DiscordPresence {
    private const val APP_ID = 1587007973002313893L
    private val handler = Handler(Looper.getMainLooper())
    private var started = false

    private val pump = object : Runnable {
        override fun run() {
            nativeRunCallbacks()
            handler.postDelayed(this, 500)
        }
    }

    fun start(activity: Activity) {
        runCatching {
            DiscordSocialSdkInit.setEngineActivity(activity)
            if (!started) {
                System.loadLibrary("discord_presence")
                nativeInit(APP_ID)
                handler.post(pump)
                started = true
            }
        }.onFailure { Log.e("DiscordPresence", "start failed", it) }
    }

    fun update(details: String, state: String) {
        if (started) nativeUpdate(details, state)
    }

    fun clear() {
        if (started) nativeClear()
    }

    private external fun nativeInit(appId: Long)
    private external fun nativeUpdate(details: String, state: String)
    private external fun nativeClear()
    private external fun nativeRunCallbacks()
}
