package com.movtery.zalithlauncher.ui.screens.content

import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.net.HttpURLConnection
import java.net.URL
import android.app.ActivityManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.movtery.zalithlauncher.game.version.installed.Version
import com.movtery.zalithlauncher.setting.GameSettings
import java.io.File
import java.time.LocalDate

/** Game time, shared between the game process and the launcher through a file. */
object Playtime {
    private var since = 0L
    private var session = 0L

    private fun file(context: Context) = File(context.filesDir, "playtime.txt")
    private fun marker(context: Context) = File(context.filesDir, "good_session")

    fun resume(context: Context) {
        since = System.currentTimeMillis()
    }

    fun pause(context: Context) {
        if (since == 0L) return
        val seconds = (System.currentTimeMillis() - since) / 1000
        since = 0L
        session += seconds
        runCatching {
            file(context).appendText("${LocalDate.now()} $seconds\n")
            // Three minutes in game counts as a working setup
            if (session >= 180) marker(context).writeText("ok")
        }
    }

    fun summary(context: Context): String {
        val entries = runCatching { file(context).readLines() }.getOrDefault(emptyList())
            .mapNotNull { line ->
                val parts = line.split(" ")
                val date = runCatching { LocalDate.parse(parts[0]) }.getOrNull()
                val seconds = parts.getOrNull(1)?.toLongOrNull()
                if (date != null && seconds != null) date to seconds else null
            }
        fun format(s: Long) = "${s / 3600}h ${s / 60 % 60}m"
        val today = LocalDate.now()
        return "Today ${format(entries.filter { it.first == today }.sumOf { it.second })}  •  " +
                "7 days ${format(entries.filter { it.first > today.minusDays(7) }.sumOf { it.second })}  •  " +
                "Total ${format(entries.sumOf { it.second })}"
    }

    /** True once after a good session. */
    fun takeGoodSession(context: Context): Boolean = marker(context).delete()
}

private fun mods(version: Version) = File(version.getGameDir(), "mods")
private fun backup(version: Version) = File(version.getVersionPath(), "doctor_backup")
private fun modFiles(dir: File) = dir.listFiles()?.filter { it.isFile } ?: emptyList()

private fun saveSetup(version: Version) {
    val target = backup(version)
    target.deleteRecursively()
    target.mkdirs()
    modFiles(mods(version)).forEach { it.copyTo(File(target, it.name), overwrite = true) }
}

private fun restoreSetup(version: Version): String {
    val source = backup(version)
    if (!source.isDirectory) return "No working setup saved yet. Play for 3 minutes, then open Home."
    // Current mods are moved aside, never deleted
    val aside = File(version.getVersionPath(), "doctor_removed/${System.currentTimeMillis()}")
    aside.mkdirs()
    mods(version).mkdirs()
    modFiles(mods(version)).forEach {
        it.copyTo(File(aside, it.name))
        it.delete()
    }
    modFiles(source).forEach { it.copyTo(File(mods(version), it.name)) }
    return "Working mods restored. Previous mods are in doctor_removed."
}

private fun diagnose(version: Version): String {
    val log = version.getLatestLog()
    if (!log.isFile) return "No game log yet."
    // Read only the end of the log
    val text = log.useLines { lines ->
        val tail = ArrayDeque<String>()
        lines.forEach {
            tail.addLast(it)
            if (tail.size > 1500) tail.removeFirst()
        }
        tail.joinToString("\n")
    }
    val rules = listOf(
        "OutOfMemoryError" to "Out of memory. Raise RAM a little, or remove heavy mods and packs.",
        "UnsupportedClassVersionError" to "Wrong Java version. Choose a newer Java for this version.",
        "Incompatible mods found" to "Some mods do not match. Check their versions.",
        "requires any version of" to "A required mod is missing. Install the dependency named in the log.",
        "Duplicate mods found" to "The same mod is installed twice. Delete one.",
        "Mixin apply failed" to "A mod conflicts with the game or another mod. Try Restore.",
        "GLFW error" to "Graphics problem. Try another renderer.",
    )
    val found = rules.filter { text.contains(it.first) }.map { "• ${it.second}" }
    return if (found.isEmpty()) "No known problem found in the last log." else found.joinToString("\n")
}

private fun autoProfile(context: Context, version: Version?): String {
    val info = ActivityManager.MemoryInfo()
    (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
    val gb = info.totalMem / 1_000_000_000.0
    val ram = when {
        gb <= 4.5 -> 1024
        gb <= 6.5 -> 1536
        gb <= 8.5 -> 2048
        else -> 2560
    }
    GameSettings.ramAllocation.save(ram)
    val memory = "Game memory set to $ram MB. Per-version memory settings still take priority."
    if (version == null) return "$memory Select a version to set graphics too."

    val chunks = when {
        gb <= 4.5 -> 4
        gb <= 6.5 -> 6
        gb <= 8.5 -> 8
        else -> 10
    }
    val values = mapOf(
        "renderDistance" to chunks.toString(),
        "simulationDistance" to "5",
        "maxFps" to if (gb <= 6.5) "60" else "90",
    )
    // Change only these lines of Minecraft's options.txt, keep everything else
    val options = File(version.getGameDir(), "options.txt")
    val lines = if (options.isFile) options.readLines() else emptyList()
    if (options.isFile) options.copyTo(File(options.parentFile, "options.doctor_backup.txt"), overwrite = true)
    val kept = lines.filterNot { it.substringBefore(':') in values }
    options.parentFile?.mkdirs()
    options.writeText((kept + values.map { "${it.key}:${it.value}" }).joinToString("\n") + "\n")
    return "$memory Render distance set to $chunks chunks. Start the game again to apply."
}

// Removes account details before a log leaves the launcher
private fun redact(text: String) = text
    .replace(Regex("(?i)((access_?token|session id is|--accessToken|--uuid|--username|setting user:)\\W+)\\S+"), "$1[hidden]")
    .replace(Regex("eyJ[\\w-]+\\.[\\w-]+\\.[\\w-]+"), "[hidden]")
    .replace(Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+"), "[hidden]")
    .replace(Regex("\\b(\\d{1,3}\\.){3}\\d{1,3}\\b"), "[hidden]")

private fun aiQuestion(context: Context, version: Version): String {
    val info = ActivityManager.MemoryInfo()
    (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
    val log = version.getLatestLog()
    val tail = if (log.isFile) log.useLines { lines ->
        val last = ArrayDeque<String>()
        lines.forEach {
            last.addLast(it)
            if (last.size > 150) last.removeFirst()
        }
        last.joinToString("\n")
    } else "No log yet."
    val names = modFiles(mods(version)).map { it.name }.filter { it.endsWith(".jar") }
    return "I play Minecraft ${version.getVersionInfo()?.minecraftVersion} Java on an Android phone " +
            "(${android.os.Build.MODEL}, ${info.totalMem / 1_000_000_000} GB RAM). " +
            "Explain in simple words what is wrong or slow, and how to fix it.\n\n" +
            "Mods: ${names.joinToString()}\n\nEnd of the game log:\n" + redact(tail)
}

/** Closes background apps, but never Discord or this launcher. */
private fun boost(context: Context): String {
    if (android.os.Build.VERSION.SDK_INT >= 34) {
        return "Android 14 and newer does not let apps close other apps. Close them from Recent apps and keep Discord."
    }
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    fun freeMb(): Long {
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.availMem / 1_048_576
    }
    val before = freeMb()
    val launchable = android.content.Intent(android.content.Intent.ACTION_MAIN)
        .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
    val apps = context.packageManager.queryIntentActivities(launchable, 0)
        .map { it.activityInfo.packageName }
        .distinct()
        .filter { it != context.packageName && !it.startsWith("com.discord") }
    apps.forEach { manager.killBackgroundProcesses(it) }
    Thread.sleep(600)
    return "Free RAM: $before MB before, ${freeMb()} MB now. Discord was left running."
}

private fun sha1(file: File): String =
    MessageDigest.getInstance("SHA-1").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

// Only enabled jars go into the code, identified by their exact file hash
private fun setupCode(version: Version) =
    "DC2|${version.getVersionInfo()?.minecraftVersion}|" +
            modFiles(mods(version)).filter { it.name.endsWith(".jar") }.joinToString(",") { sha1(it) }

/** Downloads the exact same mod files from Modrinth. */
private fun install(version: Version, code: String): String {
    val parts = code.trim().split("|")
    require(parts.size == 3 && parts[0] == "DC2") { "That is not a Doctor Craft code." }
    val mine = version.getVersionInfo()?.minecraftVersion
    require(parts[1] == mine) { "This code is for Minecraft ${parts[1]}. Select that version with the same mod loader." }
    val hashes = parts[2].split(",").filter { it.matches(Regex("[0-9a-f]{40}")) }.distinct()

    val connection = URL("https://api.modrinth.com/v2/version_files").openConnection() as HttpURLConnection
    connection.requestMethod = "POST"
    connection.doOutput = true
    connection.connectTimeout = 15000
    connection.readTimeout = 30000
    connection.setRequestProperty("Content-Type", "application/json")
    connection.setRequestProperty("User-Agent", "saeedaffan099-hub/Doctor-Craft")
    val body = JSONObject().put("hashes", JSONArray(hashes)).put("algorithm", "sha1")
    connection.outputStream.use { it.write(body.toString().toByteArray()) }
    val found = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })

    val dir = mods(version).apply { mkdirs() }
    val have = modFiles(dir).filter { it.name.endsWith(".jar") }.map { sha1(it) }.toSet()
    var added = 0
    var missing = 0
    for (hash in hashes) {
        if (hash in have) continue
        val files = found.optJSONObject(hash)?.getJSONArray("files")
        val match = (0 until (files?.length() ?: 0)).map { files!!.getJSONObject(it) }
            .firstOrNull { it.getJSONObject("hashes").getString("sha1") == hash }
        if (match == null) {
            missing++
            continue
        }
        val target = File(dir, File(match.getString("filename")).name)
        val temp = File(dir, "${target.name}.part")
        URL(match.getString("url")).openStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
        if (sha1(temp) == hash && !target.exists() && temp.renameTo(target)) added++ else {
            temp.delete()
            missing++
        }
    }
    val extra = (have - hashes.toSet()).size
    return "Added $added mods. Not available: $missing. " +
            "You also have $extra mods that are not in the code."
}

/** Playtime line and the Doctor Tools panel for the Home screen. */
@Composable
fun DoctorPanel(version: Version?) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val playtime = remember(open) { Playtime.summary(context) }

    LaunchedEffect(version) {
        if (version != null && Playtime.takeGoodSession(context)) {
            runCatching { saveSetup(version) }
        }
    }

    Column {
        Text(playtime)
        Button(onClick = { open = true }) { Text("Doctor Tools") }
        val uriHandler = LocalUriHandler.current
        Button(onClick = { uriHandler.openUri("https://discord.gg/jRVvUFQ2hh") }) { Text("Join Discord") }
    }

    if (!open) return
    fun act(block: () -> String) {
        result = runCatching(block).getOrElse { "Failed: ${it.message}" }
    }
    AlertDialog(
        onDismissRequest = { open = false },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
        title = { Text("Doctor Tools") },
        text = {
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                Text(result)
                TextButton(onClick = { act { boost(context) } }) { Text("Game booster") }
                TextButton(onClick = { act { autoProfile(context, version) } }) { Text("Auto performance profile") }
                if (version == null) return@Column
                TextButton(onClick = { act { diagnose(version) } }) { Text("Crash doctor") }
                TextButton(onClick = {
                    act {
                        clipboard.setText(AnnotatedString(aiQuestion(context, version)))
                        "Question copied. Open an AI chat and paste it. Check it for private details first."
                    }
                }) { Text("Ask AI (copy crash details)") }
                TextButton(onClick = { act { restoreSetup(version) } }) { Text("Restore last working mods") }
                TextButton(onClick = {
                    act {
                        clipboard.setText(AnnotatedString(setupCode(version)))
                        "Friend code copied."
                    }
                }) { Text("Copy my friend code") }
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Friend's code") },
                    singleLine = true
                )
                TextButton(onClick = {
                    result = "Downloading..."
                    scope.launch {
                        result = withContext(Dispatchers.IO) {
                            runCatching { install(version, code) }.getOrElse { "Failed: ${it.message}" }
                        }
                    }
                }) { Text("Install friend's mods") }
            }
        }
    )
}
