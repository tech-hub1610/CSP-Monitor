package com.cspmonitor.app.online

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.cspmonitor.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkUrls: List<String>,
    val sha256: String,
    val sizeBytes: Long,
    val notes: List<String>,
    val mandatory: Boolean,
    val publishedAt: String
) {
    fun isNewerThan(currentVersionCode: Int): Boolean = versionCode > currentVersionCode

    companion object {
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private val shaPattern = Regex("^[0-9a-fA-F]{64}$")

        fun parse(raw: String): UpdateManifest? = runCatching {
            val obj = json.parseToJsonElement(raw).jsonObject
            val versionCode = obj.int("versionCode") ?: return null
            val versionName = obj.string("versionName").orEmpty().trim()
            val apkUrls = buildList {
                obj.string("apkUrl")?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
                (obj["apkUrls"] as? JsonArray)?.forEach { element ->
                    (element as? JsonPrimitive)?.contentOrNull?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { add(it) }
                }
            }.filter { it.startsWith("https://") }.distinct()
            val sha256 = obj.string("sha256").orEmpty().trim()
            val sizeBytes = obj.long("sizeBytes") ?: 0L
            val mandatory = obj.bool("mandatory") ?: false
            val publishedAt = obj.string("publishedAt").orEmpty()
            val notes = obj["notes"].let { element ->
                when (element) {
                    is JsonArray -> element.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                    is JsonPrimitive -> listOfNotNull(element.contentOrNull?.trim())
                    else -> emptyList()
                }
            }.filter { it.isNotEmpty() }

            if (versionCode <= 0) return null
            if (versionName.isBlank()) return null
            if (apkUrls.isEmpty()) return null
            if (!shaPattern.matches(sha256) || sha256.all { it == '0' }) return null
            if (sizeBytes < 0) return null

            UpdateManifest(
                versionCode = versionCode,
                versionName = versionName,
                apkUrl = apkUrls.first(),
                apkUrls = apkUrls,
                sha256 = sha256.lowercase(Locale.US),
                sizeBytes = sizeBytes,
                notes = notes.take(8),
                mandatory = mandatory,
                publishedAt = publishedAt
            )
        }.getOrNull()

        /**
         * Accepts either a raw JSON manifest or the rendered HTML page that
         * hosts it. The public release page is markdown-based, so its raw route
         * is not always available; the rendered article still carries the JSON.
         */
        fun extractJson(text: String): String? {
            val trimmed = text.trim()
            if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed

            // Rentry renders the manifest inside an article as text with <br>
            // breaks and <a> links around the URLs. Strip markup from the whole
            // document: the first <article> is sometimes an unrelated warning
            // banner, and a naive first-brace/last-brace slice spans several
            // script blocks and fails to parse.
            val normalized = unescapeHtml(
                text.replace(Regex("(?i)<br\\s*/?>"), "\n")
                    .replace(Regex("(?s)<[^>]+>"), "")
            )

            val anchors = mutableListOf<Int>()
            var cursor = normalized.indexOf("\"versionCode\"")
            while (cursor >= 0) {
                anchors += cursor
                cursor = normalized.indexOf("\"versionCode\"", cursor + 1)
            }
            if (anchors.isEmpty()) {
                anchors += normalized.indexOf('{')
            }
            for (anchor in anchors) {
                if (anchor < 0) continue
                val start = normalized.lastIndexOf('{', anchor)
                if (start < 0) continue
                val end = matchingBrace(normalized, start) ?: continue
                val candidate = normalized.substring(start, end + 1)
                if (parse(candidate) != null) return candidate
            }
            return null
        }

        /** Finds the brace that closes the object opened at [start], ignoring braces in strings. */
        private fun matchingBrace(text: String, start: Int): Int? {
            var depth = 0
            var inString = false
            var escaped = false
            var index = start
            while (index < text.length) {
                val ch = text[index]
                when {
                    escaped -> escaped = false
                    ch == '\\' && inString -> escaped = true
                    ch == '"' -> inString = !inString
                    !inString && ch == '{' -> depth++
                    !inString && ch == '}' -> {
                        depth--
                        if (depth == 0) return index
                    }
                }
                index++
            }
            return null
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.int(key: String): Int? =
            (this[key] as? JsonPrimitive)?.intOrNull

        private fun JsonObject.long(key: String): Long? =
            (this[key] as? JsonPrimitive)?.longOrNull

        private fun JsonObject.bool(key: String): Boolean? =
            (this[key] as? JsonPrimitive)?.booleanOrNull

        private fun unescapeHtml(value: String): String {
            var out = Regex("&#x([0-9a-fA-F]+);").replace(value) { match ->
                match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
            }
            out = Regex("&#([0-9]+);").replace(out) { match ->
                match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value
            }
            val named = listOf(
                "&quot;" to "\"",
                "&#34;" to "\"",
                "&apos;" to "'",
                "&#39;" to "'",
                "&lt;" to "<",
                "&gt;" to ">",
                "&nbsp;" to " ",
                "&amp;" to "&"
            )
            named.forEach { (entity, char) -> out = out.replace(entity, char) }
            return out
        }
    }
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Checking(val manual: Boolean) : UpdateState
    data class UpToDate(val manual: Boolean) : UpdateState
    data class Available(val manifest: UpdateManifest) : UpdateState
    data class Downloading(
        val manifest: UpdateManifest,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateState
    data class ReadyToInstall(val manifest: UpdateManifest, val file: File) : UpdateState
    data class NeedsInstallPermission(val manifest: UpdateManifest, val file: File) : UpdateState
    data class Failed(
        val message: String,
        val manifest: UpdateManifest? = null,
        val manual: Boolean = true
    ) : UpdateState
}

/**
 * Checks a public release manifest, downloads the APK with integrity
 * verification, and hands it to the system package installer.
 */
class UpdateManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var checkJob: Job? = null
    private var downloadJob: Job? = null

    val currentVersionCode: Int get() = BuildConfig.VERSION_CODE
    val currentVersionName: String get() = BuildConfig.VERSION_NAME

    init {
        restoreCachedManifest()
    }

    fun checkForUpdates(manual: Boolean = false) {
        if (downloadJob?.isActive == true) return
        if (checkJob?.isActive == true) return
        if (!manual) {
            val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
            val recentlyChecked = System.currentTimeMillis() - lastCheck < CHECK_INTERVAL_MS
            val existing = _state.value
            if (recentlyChecked && (existing is UpdateState.Available || existing is UpdateState.UpToDate)) {
                return
            }
        }
        checkJob = scope.launch {
            _state.value = UpdateState.Checking(manual)
            when (val fetched = fetchManifest()) {
                is FetchOutcome.Error -> {
                    if (manual) {
                        _state.value = UpdateState.Failed(fetched.message, manual = true)
                    }
                    return@launch
                }
                is FetchOutcome.Ok -> applyManifest(fetched, manual)
            }
        }
    }

    /**
     * Background entry point used by [UpdateCheckWorker]. Returns the newer
     * manifest (or null) and updates [state] so the in-app dialog stays current.
     */
    fun pollForUpdate(): UpdateManifest? {
        if (!BuildConfig.UPDATE_MANIFEST_URL.isBlank()) {
            val fetched = fetchManifest()
            if (fetched is FetchOutcome.Ok) {
                applyManifest(fetched, manual = false)
                return fetched.manifest.takeIf { it.isNewerThan(currentVersionCode) }
            }
        }
        return null
    }

    private fun applyManifest(fetched: FetchOutcome.Ok, manual: Boolean) {
        scope.launch {
            val (raw, manifest) = fetched
            prefs.edit()
                .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                .putString(KEY_CACHED_MANIFEST, raw)
                .apply()

            if (!manifest.isNewerThan(currentVersionCode)) {
                _state.value = UpdateState.UpToDate(manual)
                return@launch
            }
            if (!manual && prefs.getInt(KEY_DISMISSED_VERSION, 0) >= manifest.versionCode) {
                _state.value = UpdateState.Idle
                return@launch
            }
            _state.value = UpdateState.Available(manifest)
        }
    }

    fun downloadAndInstall() {
        val manifest = when (val current = _state.value) {
            is UpdateState.Available -> current.manifest
            is UpdateState.Failed -> current.manifest
            else -> null
        } ?: return
        startDownload(manifest)
    }

    fun installDownloaded() {
        val manifest: UpdateManifest
        val file: File
        when (val current = _state.value) {
            is UpdateState.ReadyToInstall -> {
                manifest = current.manifest
                file = current.file
            }
            is UpdateState.NeedsInstallPermission -> {
                manifest = current.manifest
                file = current.file
            }
            else -> return
        }
        if (!canInstallPackages()) {
            _state.value = UpdateState.NeedsInstallPermission(manifest, file)
            openInstallPermissionSettings()
            return
        }
        launchInstaller(file, manifest)
    }

    fun openInstallPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${appContext.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }.onFailure {
            _state.value = UpdateState.Failed(
                "Open Android Settings and allow installs from CSP Monitor, then try again.",
                (_state.value as? UpdateState.NeedsInstallPermission)?.manifest,
                manual = true
            )
        }
    }

    fun cancelDownload() {
        val manifest = (_state.value as? UpdateState.Downloading)?.manifest
        downloadJob?.cancel()
        downloadJob = null
        _state.value = manifest?.let { UpdateState.Available(it) } ?: UpdateState.Idle
    }

    fun dismiss() {
        val current = _state.value
        if (current is UpdateState.Available && current.manifest.mandatory) return
        if (current is UpdateState.Available) {
            prefs.edit().putInt(KEY_DISMISSED_VERSION, current.manifest.versionCode).apply()
        }
        _state.value = UpdateState.Idle
    }

    private fun startDownload(manifest: UpdateManifest) {
        downloadJob?.cancel()
        _state.value = UpdateState.Downloading(
            manifest = manifest,
            downloadedBytes = 0L,
            totalBytes = manifest.sizeBytes
        )
        downloadJob = scope.launch {
            try {
                val file = downloadApk(manifest)
                _state.value = UpdateState.ReadyToInstall(manifest, file)
                if (canInstallPackages()) {
                    launchInstaller(file, manifest)
                } else {
                    _state.value = UpdateState.NeedsInstallPermission(manifest, file)
                    openInstallPermissionSettings()
                }
            } catch (_: CancellationException) {
                _state.value = UpdateState.Available(manifest)
            } catch (error: Throwable) {
                _state.value = UpdateState.Failed(
                    error.message?.takeIf { it.isNotBlank() }
                        ?: "The update could not be downloaded.",
                    manifest,
                    manual = true
                )
            }
        }
    }

    private fun downloadApk(manifest: UpdateManifest): File {
        var lastError: Throwable? = null
        val mirrors = manifest.apkUrls.ifEmpty { listOf(manifest.apkUrl) }
        for (url in mirrors) {
            try {
                return downloadFrom(mirrorUrl = url, manifest = manifest)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                lastError = error
            }
        }
        throw lastError ?: IllegalStateException("No update download mirror is available.")
    }

    private fun downloadFrom(mirrorUrl: String, manifest: UpdateManifest): File {
        val dir = File(appContext.cacheDir, UPDATE_DIR).apply { mkdirs() }
        val safeName = manifest.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "CSP-Monitor-$safeName.apk")
        val part = File(dir, "${target.name}.part")

        dir.listFiles()?.forEach { cached ->
            if (cached != target && cached != part) cached.delete()
        }
        part.delete()

        var connection: HttpURLConnection? = null
        try {
            connection = (URL(mirrorUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                // Public mirrors often show an interactive warning to browser
                // user agents; download clients receive the artifact directly.
                setRequestProperty("User-Agent", "Wget/1.21.3")
                setRequestProperty("Accept", "*/*")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Update server returned HTTP $code.")
            }
            if (connection.contentType.orEmpty().startsWith("text/html", ignoreCase = true)) {
                throw IllegalStateException("The update mirror returned a web page instead of an APK.")
            }
            val total = connection.contentLengthLong.takeIf { it > 0L }
                ?: manifest.sizeBytes.takeIf { it > 0L }
                ?: 0L
            var downloaded = 0L
            var lastEmit = 0L
            connection.inputStream.use { input ->
                FileOutputStream(part).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= PROGRESS_INTERVAL_MS) {
                            lastEmit = now
                            _state.value = UpdateState.Downloading(manifest, downloaded, total)
                        }
                    }
                }
            }
            _state.value = UpdateState.Downloading(manifest, downloaded, total)

            if (manifest.sizeBytes > 0L && part.length() != manifest.sizeBytes) {
                throw IllegalStateException("The downloaded update is incomplete.")
            }
            val digest = sha256(part)
            if (!digest.equals(manifest.sha256, ignoreCase = true)) {
                throw IllegalStateException("The downloaded update failed its integrity check.")
            }
            target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            return target
        } catch (error: Throwable) {
            part.delete()
            throw error
        } finally {
            connection?.disconnect()
        }
    }

    private fun launchInstaller(file: File, manifest: UpdateManifest) {
        val archive = archiveInfo(file)
        if (archive == null ||
            archive.packageName != appContext.packageName ||
            archiveVersionCode(archive) < manifest.versionCode
        ) {
            _state.value = UpdateState.Failed(
                "The downloaded file is not a valid CSP Monitor update.",
                manifest,
                manual = true
            )
            return
        }
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            appContext.startActivity(intent)
            _state.value = UpdateState.ReadyToInstall(manifest, file)
        } catch (_: Throwable) {
            _state.value = UpdateState.Failed(
                "No package installer is available on this device.",
                manifest,
                manual = true
            )
        }
    }

    private fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            appContext.packageManager.canRequestPackageInstalls()

    private fun archiveInfo(file: File): PackageInfo? = runCatching {
        val manager = appContext.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.getPackageArchiveInfo(
                file.absolutePath,
                PackageManager.PackageInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            manager.getPackageArchiveInfo(file.absolutePath, 0)
        }
    }.getOrNull()

    private fun restoreCachedManifest() {
        val cached = prefs.getString(KEY_CACHED_MANIFEST, null) ?: return
        val manifest = UpdateManifest.parse(cached) ?: return
        if (manifest.isNewerThan(currentVersionCode) &&
            prefs.getInt(KEY_DISMISSED_VERSION, 0) < manifest.versionCode
        ) {
            _state.value = UpdateState.Available(manifest)
        }
    }

    private sealed interface FetchOutcome {
        data class Ok(val raw: String, val manifest: UpdateManifest) : FetchOutcome
        data class Error(val message: String, val offline: Boolean) : FetchOutcome
    }

    /**
     * The release page can move hosts, and rendering quirks differ per mirror,
     * so every known mirror is tried before reporting a failure. A missing
     * network is reported separately from an unreachable page.
     */
    private fun fetchManifest(): FetchOutcome {
        val sources = manifestSources()
        var sawPage = false
        var sawJson = false
        var lastCode = 0

        for (source in sources) {
            repeat(2) { attempt ->
                val response = httpGet(source)
                if (response == null) return@repeat
                lastCode = response.code
                if (response.code !in 200..299) return@repeat
                sawPage = true
                val raw = UpdateManifest.extractJson(response.body)
                if (raw == null) return@repeat
                val manifest = UpdateManifest.parse(raw)
                if (manifest == null) return@repeat
                sawJson = true
                return FetchOutcome.Ok(raw, manifest)
            }
        }

        if (!isOnline()) {
            return FetchOutcome.Error(
                "You're offline. Connect to the internet, then try again.",
                offline = true
            )
        }
        if (sawPage && !sawJson) {
            return FetchOutcome.Error(
                "The update service answered, but no release information was found. Try again in a few minutes.",
                offline = false
            )
        }
        val hint = if (lastCode != 0) " (HTTP $lastCode)" else ""
        return FetchOutcome.Error(
            "The update service could not be reached$hint. Check your connection and retry.",
            offline = false
        )
    }

    private data class HttpResponse(val code: Int, val body: String)

    private fun httpGet(url: String): HttpResponse? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 25_000
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
                )
                setRequestProperty("Accept", "text/html,application/json,*/*")
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            HttpResponse(code, body)
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun manifestSources(): List<String> {
        val configured = BuildConfig.UPDATE_MANIFEST_URL.trim()
        if (configured.isBlank()) return emptyList()
        val sources = linkedSetOf(configured)
        if (configured.contains("rentry.co/")) {
            sources += configured.replaceFirst("rentry.co/", "rentry.org/")
        }
        if (configured.contains("rentry.org/")) {
            sources += configured.replaceFirst("rentry.org/", "rentry.co/")
        }
        if (!configured.endsWith("/raw")) {
            sources += configured.trimEnd('/') + "/raw"
        }
        return sources.filter { it.startsWith("https://") }
    }

    private fun isOnline(): Boolean {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte ->
            String.format(Locale.US, "%02x", byte)
        }
    }

    private fun archiveVersionCode(archive: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archive.versionCode.toLong()
        }

    private companion object {
        const val PREFS = "app_updates"
        const val KEY_LAST_CHECK = "last_check"
        const val KEY_CACHED_MANIFEST = "cached_manifest"
        const val KEY_DISMISSED_VERSION = "dismissed_version"
        const val UPDATE_DIR = "updates"
        const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
        const val PROGRESS_INTERVAL_MS = 200L
    }
}
