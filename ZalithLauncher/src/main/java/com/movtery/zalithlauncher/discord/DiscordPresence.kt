package com.movtery.zalithlauncher.discord

import java.io.File
import java.io.RandomAccessFile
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
            checkLog()
            handler.postDelayed(this, 2000)
        }
    }

    private const val LOGO = "https://raw.githubusercontent.com/saeedaffan099-hub/Doctor-Craft/main/dr-craft-premium-logo.png"
    private var log: File? = null
    private var readTo = 0L
    private var idle = "" to ""

    /** Follows the game log and shows the server being played on. */
    fun watch(file: File, details: String, state: String) {
        log = file
        readTo = 0L
        idle = details to state
        update(details, state)
    }

    private fun checkLog() {
        val file = log ?: return
        runCatching {
            if (file.length() < readTo) readTo = 0L
            if (file.length() == readTo) return
            RandomAccessFile(file, "r").use { input ->
                input.seek(maxOf(readTo, input.length() - 65536))
                val bytes = ByteArray((input.length() - input.filePointer).toInt())
                input.readFully(bytes)
                readTo = input.filePointer
                var change: String? = null
                String(bytes).lineSequence().forEach { line ->
                    val match = Regex("Connecting to ([A-Za-z0-9.-]+), (\\d+)").find(line)
                    if (match != null) change = match.groupValues[1].trimEnd('.')
                    else if ("Starting integrated minecraft server" in line) change = ""
                }
                change?.let { showServer(it) }
            }
        }
    }

    private fun showServer(host: String) {
        // Numeric and local addresses may be someone's home network, so they stay private
        val hidden = host.isEmpty() || host == "localhost" || host.endsWith(".local") ||
                host.all { it.isDigit() || it == '.' }
        if (hidden) update(idle.first, idle.second)
        else update("Playing on $host", idle.first, "https://api.mcsrvstat.us/icon/$host")
    }

    fun start(activity: Activity) {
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

    fun update(details: String, state: String, image: String = LOGO) {
        if (started) nativeUpdate(details, state, image)
    }

    fun clear() {
        if (started) nativeClear()
    }

    private external fun nativeInit(appId: Long)
    private external fun nativeUpdate(details: String, state: String, image: String)
    private external fun nativeClear()
    private external fun nativeRunCallbacks()
}
