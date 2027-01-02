package com.movtery.zalithlauncher.discord

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.discord.socialsdk.DiscordSocialSdkInit

/** Call from the main thread. */
object DiscordPresence {
    private const val APP_ID = 1587007973002313893L
    private val handler = Handler(Looper.getMainLooper())
    private var started = false

    private val pump = object : Runnable {
        override fun run() {
            nativeRunCallbacks()
            handler.postDelayed(this, 2000)
        }
    }

    // On phones under about 8 GB, keep Discord's SDK out of the game process to save memory
    private fun skipForGame(activity: Activity): Boolean {
        if (activity.javaClass.simpleName != "VMActivity") return false
        val info = android.app.ActivityManager.MemoryInfo()
        (activity.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
            .getMemoryInfo(info)
        return info.totalMem < 6_500_000_000L
    }

    fun start(activity: Activity) {
        if (skipForGame(activity)) return
        runCatching {
            DiscordSocialSdkInit.setEngineActivity(activity)
            if (!started) {
                System.loadLibrary("doctorcraft_discord")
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
