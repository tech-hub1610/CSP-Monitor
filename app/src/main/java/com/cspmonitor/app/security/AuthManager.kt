package com.cspmonitor.app.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.cspmonitor.app.online.BackendHttp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class AuthRole(val label: String) {
    ADMIN("Administrator"),
    SUPERVISOR("Supervisor")
}

data class AuthSession(
    val userId: String,
    val username: String,
    val displayName: String,
    val role: AuthRole
)

data class DefaultCredential(
    val username: String,
    val password: String,
    val role: AuthRole
)

data class ManagedUser(
    val userId: String,
    val username: String,
    val displayName: String,
    val role: AuthRole
)

/**
 * Session owner for the hosted workspace. Credentials are verified by the
 * backend; only short-lived tokens and the profile are cached on device.
 */
class AuthManager(context: Context) {

    private val prefs: SharedPreferences = createPrefs(context.applicationContext)
    private val http = BackendHttp()

    private val _session = MutableStateFlow<AuthSession?>(null)
    val session: StateFlow<AuthSession?> = _session.asStateFlow()

    private val _assignments = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val assignments: StateFlow<Map<String, Set<String>>> = _assignments.asStateFlow()

    private val _grants = MutableStateFlow<Map<String, Set<ServiceKey>>>(emptyMap())
    val grants: StateFlow<Map<String, Set<ServiceKey>>> = _grants.asStateFlow()

    @Volatile
    private var accessToken: String? = null

    @Volatile
    private var refreshToken: String? = null

    @Volatile
    private var accessExpiresAt: Long = 0L

    @Volatile
    private var lastActivityAt: Long = 0L

    @Volatile
    private var idleTimeoutMinutes: Int = SESSION_TIMEOUT_MINUTES

    @Volatile
    private var autoLockEnabled: Boolean = true

    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    fun configureAutoLock(enabled: Boolean, minutes: Int) {
        autoLockEnabled = enabled
        idleTimeoutMinutes = minutes.coerceIn(1, 240)
        if (!enabled && _locked.value) _locked.value = false
    }

    fun lock() {
        if (_session.value == null) return
        if (!autoLockEnabled) return
        _locked.value = true
    }

    fun unlock() {
        _locked.value = false
        markActivity()
    }

    @Volatile
    private var backgroundedAt: Long = 0L

    @Volatile
    private var lastPersistedAt: Long = 0L

    private var knownUsers: Map<String, String> = emptyMap()

    init {
        restoreSession()
    }

    fun ensureDefaults() {
        // Accounts and reference data are provisioned on the backend.
    }

    suspend fun login(username: String, password: String): Boolean {
        val clean = username.trim().lowercase(Locale.US)
        if (clean.isEmpty() || password.isEmpty()) return false
        val email = if (clean.contains('@')) clean else "$clean@cspmonitor.local"

        val auth = http.request(
            method = "POST",
            path = "/auth/v1/token?grant_type=password",
            body = JSONObject()
                .put("email", email)
                .put("password", password)
                .toString()
        )
        if (!auth.isSuccess) return false
        val authJson = auth.jsonObject() ?: return false
        val userId = applyTokenResponse(authJson) ?: return false
        val token = accessToken ?: return false

        val profileResponse = http.request(
            method = "GET",
            path = "/rest/v1/profiles?select=user_id,username,display_name,role&user_id=eq.${http.encode(userId)}",
            accessToken = token
        )
        val profile = profileResponse.jsonArray()?.optJSONObject(0) ?: return false
        val storedUsername = profile.optString("username").ifBlank { clean }
        val displayName = profile.optString("display_name").ifBlank { storedUsername }
        val role = runCatching {
            AuthRole.valueOf(profile.optString("role").uppercase(Locale.US))
        }.getOrDefault(AuthRole.SUPERVISOR)

        val now = System.currentTimeMillis()
        lastActivityAt = now
        lastPersistedAt = now
        backgroundedAt = 0L
        _locked.value = false
        knownUsers = knownUsers + (storedUsername to userId)
        _session.value = AuthSession(userId, storedUsername, displayName, role)
        loadOwnAccess(token, storedUsername)
        persistSession()
        return true
    }

    fun logout() {
        _locked.value = false
        clearLocalSession()
    }

    fun onSignedOut() {
        clearLocalSession()
    }

    fun markActivity() {
        val current = _session.value ?: return
        val now = System.currentTimeMillis()
        lastActivityAt = now
        if (now - lastPersistedAt >= SESSION_PERSIST_INTERVAL_MS) {
            lastPersistedAt = now
            persistSession()
        }
        if (current.userId.isBlank()) return
    }

    fun onAppBackgrounded() {
        if (_session.value == null) return
        backgroundedAt = System.currentTimeMillis()
        lastPersistedAt = backgroundedAt
        persistSession(blocking = true)
    }

    fun onAppForegrounded() {
        if (_session.value == null) {
            backgroundedAt = 0L
            return
        }
        val now = System.currentTimeMillis()
        if (isSessionIdle(now)) {
            // Keep the session so the lock screen can unlock with PIN, password
            // or fingerprint instead of forcing a full sign-in.
            lock()
            backgroundedAt = 0L
        } else {
            lastActivityAt = now
            backgroundedAt = 0L
            lastPersistedAt = now
            persistSession()
        }
    }

    fun isSessionIdle(now: Long = System.currentTimeMillis()): Boolean {
        if (_session.value == null) return false
        if (!autoLockEnabled) return false
        val timeout = idleTimeoutMinutes * 60 * 1000L
        if (now - lastActivityAt >= timeout) return true
        return backgroundedAt > 0L && now - backgroundedAt >= timeout
    }

    suspend fun validAccessToken(): String? {
        val now = System.currentTimeMillis()
        val current = accessToken
        if (current != null && now < accessExpiresAt - 60_000L) return current
        val refresh = refreshToken ?: return current?.takeIf { now < accessExpiresAt }
        val response = http.request(
            method = "POST",
            path = "/auth/v1/token?grant_type=refresh_token",
            body = JSONObject().put("refresh_token", refresh).toString()
        )
        if (!response.isSuccess) return null
        val json = response.jsonObject() ?: return null
        applyTokenResponse(json)
        persistSession()
        return accessToken
    }

    suspend fun changePassword(
        username: String,
        currentPassword: String,
        newPassword: String
    ): Boolean {
        if (newPassword.length < MIN_PASSWORD_LENGTH) return false
        val clean = session.value?.username ?: username.trim().lowercase(Locale.US)
        if (clean.isEmpty()) return false
        val email = if (clean.contains('@')) clean else "$clean@cspmonitor.local"
        val verify = http.request(
            method = "POST",
            path = "/auth/v1/token?grant_type=password",
            body = JSONObject().put("email", email).put("password", currentPassword).toString()
        )
        if (!verify.isSuccess) return false
        val verifyJson = verify.jsonObject() ?: return false
        val freshToken = verifyJson.optString("access_token").takeIf { it.isNotBlank() } ?: return false
        val update = http.request(
            method = "PUT",
            path = "/auth/v1/user",
            accessToken = freshToken,
            body = JSONObject().put("password", newPassword).toString()
        )
        return update.isSuccess
    }

    fun activeDefaultCredentials(): List<DefaultCredential> = emptyList()

    // --- users and access ---

    suspend fun listUsers(): List<ManagedUser> {
        val token = validAccessToken() ?: return emptyList()
        val response = http.request(
            method = "GET",
            path = "/rest/v1/profiles?select=user_id,username,display_name,role&order=username.asc",
            accessToken = token
        )
        val array = response.jsonArray() ?: return emptyList()
        val users = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val userId = item.optString("user_id")
                val username = item.optString("username")
                if (userId.isBlank() || username.isBlank()) continue
                add(
                    ManagedUser(
                        userId = userId,
                        username = username,
                        displayName = item.optString("display_name").ifBlank { username },
                        role = runCatching {
                            AuthRole.valueOf(item.optString("role").uppercase(Locale.US))
                        }.getOrDefault(AuthRole.SUPERVISOR)
                    )
                )
            }
        }
        knownUsers = users.associate { it.username to it.userId }
        loadAllAccess(token, users)
        return users
    }

    suspend fun createUser(
        username: String,
        password: String,
        displayName: String,
        role: AuthRole
    ): Boolean {
        val token = validAccessToken() ?: return false
        val response = http.request(
            method = "POST",
            path = "/rest/v1/rpc/admin_create_app_user",
            accessToken = token,
            body = JSONObject()
                .put("p_username", username.trim().lowercase(Locale.US))
                .put("p_password", password)
                .put("p_display_name", displayName.trim())
                .put("p_role", role.name.lowercase(Locale.US))
                .toString()
        )
        return response.isSuccess
    }

    suspend fun updateUser(username: String, displayName: String, role: AuthRole): Boolean {
        val token = validAccessToken() ?: return false
        val response = http.request(
            method = "POST",
            path = "/rest/v1/rpc/admin_update_app_user",
            accessToken = token,
            body = JSONObject()
                .put("p_username", username.trim().lowercase(Locale.US))
                .put("p_display_name", displayName.trim())
                .put("p_role", role.name.lowercase(Locale.US))
                .toString()
        )
        if (response.isSuccess) {
            val current = _session.value
            if (current != null && current.username.equals(username.trim(), ignoreCase = true)) {
                _session.value = current.copy(displayName = displayName.trim(), role = role)
                persistSession()
            }
        }
        return response.isSuccess
    }

    suspend fun deleteUser(username: String): Boolean {
        val token = validAccessToken() ?: return false
        val response = http.request(
            method = "POST",
            path = "/rest/v1/rpc/admin_delete_app_user",
            accessToken = token,
            body = JSONObject().put("p_username", username.trim().lowercase(Locale.US)).toString()
        )
        return response.isSuccess
    }

    suspend fun adminResetPassword(username: String, newPassword: String): Boolean {
        val token = validAccessToken() ?: return false
        val response = http.request(
            method = "POST",
            path = "/rest/v1/rpc/admin_reset_user_password",
            accessToken = token,
            body = JSONObject()
                .put("p_username", username.trim().lowercase(Locale.US))
                .put("p_password", newPassword)
                .toString()
        )
        return response.isSuccess
    }

    fun assignmentsFor(username: String): Set<String> =
        _assignments.value[username.lowercase(Locale.US)].orEmpty()

    suspend fun setAssignments(username: String, cspIds: Set<String>) {
        val token = validAccessToken() ?: return
        val userId = resolveUserId(username, token) ?: return
        val delete = http.request(
            method = "DELETE",
            path = "/rest/v1/supervisor_csps?user_id=eq.${http.encode(userId)}",
            accessToken = token
        )
        if (!delete.isSuccess) return
        val cleaned = cspIds.filter { it.isNotBlank() }.toSet()
        if (cleaned.isNotEmpty()) {
            val rows = JSONArray()
            cleaned.forEach { cspId ->
                rows.put(JSONObject().put("user_id", userId).put("csp_id", cspId))
            }
            http.request(
                method = "POST",
                path = "/rest/v1/supervisor_csps",
                accessToken = token,
                body = rows.toString(),
                prefer = "resolution=merge-duplicates,return=minimal"
            )
        }
        val updated = _assignments.value.toMutableMap()
        val key = username.lowercase(Locale.US)
        if (cleaned.isEmpty()) updated.remove(key) else updated[key] = cleaned
        _assignments.value = updated
        persistSession()
    }

    fun effectiveServices(username: String?, role: AuthRole?): Set<ServiceKey> {
        if (role == AuthRole.ADMIN) return ServiceKey.all.toSet()
        if (username == null) return emptySet()
        return _grants.value[username.lowercase(Locale.US)] ?: ServiceKey.supervisorDefaults
    }

    fun canAccess(username: String?, role: AuthRole?, service: ServiceKey): Boolean =
        service in effectiveServices(username, role)

    fun canAccess(service: ServiceKey): Boolean {
        val current = _session.value ?: return false
        return canAccess(current.username, current.role, service)
    }

    fun grantsFor(username: String): Set<ServiceKey> =
        _grants.value[username.lowercase(Locale.US)] ?: ServiceKey.supervisorDefaults

    fun hasCustomGrants(username: String): Boolean =
        _grants.value.containsKey(username.lowercase(Locale.US))

    suspend fun setServiceGrants(username: String, services: Set<ServiceKey>) {
        val token = validAccessToken() ?: return
        val userId = resolveUserId(username, token) ?: return
        val delete = http.request(
            method = "DELETE",
            path = "/rest/v1/user_services?user_id=eq.${http.encode(userId)}",
            accessToken = token
        )
        if (!delete.isSuccess) return
        if (services.isNotEmpty()) {
            val rows = JSONArray()
            services.forEach { service ->
                rows.put(JSONObject().put("user_id", userId).put("service_key", service.name))
            }
            http.request(
                method = "POST",
                path = "/rest/v1/user_services",
                accessToken = token,
                body = rows.toString(),
                prefer = "resolution=merge-duplicates,return=minimal"
            )
        }
        val updated = _grants.value.toMutableMap()
        updated[username.lowercase(Locale.US)] = services
        _grants.value = updated
    }

    // --- internals ---

    private fun applyTokenResponse(json: JSONObject): String? {
        val token = json.optString("access_token").takeIf { it.isNotBlank() } ?: return null
        val refresh = json.optString("refresh_token")
        val expiresIn = json.optLong("expires_in", 3600L)
        val userId = json.optJSONObject("user")?.optString("id").orEmpty()
        accessToken = token
        if (refresh.isNotBlank()) refreshToken = refresh
        accessExpiresAt = System.currentTimeMillis() + expiresIn * 1000L
        return userId.ifBlank { null }
    }

    private suspend fun loadOwnAccess(token: String, username: String) {
        val services = http.request(
            method = "GET",
            path = "/rest/v1/user_services?select=service_key&user_id=eq.${http.encode(_session.value?.userId.orEmpty())}",
            accessToken = token
        ).jsonArray()
        val grants = buildSet {
            if (services != null) {
                for (index in 0 until services.length()) {
                    val item = services.optJSONObject(index) ?: continue
                    runCatching { ServiceKey.valueOf(item.optString("service_key")) }
                        .getOrNull()?.let { add(it) }
                }
            }
        }
        _grants.value = _grants.value + (username to grants)

        val assignments = http.request(
            method = "GET",
            path = "/rest/v1/supervisor_csps?select=csp_id&user_id=eq.${http.encode(_session.value?.userId.orEmpty())}",
            accessToken = token
        ).jsonArray()
        val csps = buildSet {
            if (assignments != null) {
                for (index in 0 until assignments.length()) {
                    val item = assignments.optJSONObject(index) ?: continue
                    item.optString("csp_id").takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }
        _assignments.value = _assignments.value + (username to csps)
    }

    private suspend fun loadAllAccess(token: String, users: List<ManagedUser>) {
        val byId = users.associate { it.userId to it.username }
        val services = http.request(
            method = "GET",
            path = "/rest/v1/user_services?select=user_id,service_key",
            accessToken = token
        ).jsonArray()
        if (services != null) {
            val map = mutableMapOf<String, MutableSet<ServiceKey>>()
            users.forEach { map[it.username] = mutableSetOf() }
            for (index in 0 until services.length()) {
                val item = services.optJSONObject(index) ?: continue
                val username = byId[item.optString("user_id")] ?: continue
                val service = runCatching { ServiceKey.valueOf(item.optString("service_key")) }
                    .getOrNull() ?: continue
                map.getOrPut(username) { mutableSetOf() }.add(service)
            }
            _grants.value = map.mapValues { it.value.toSet() }
        }

        val assignments = http.request(
            method = "GET",
            path = "/rest/v1/supervisor_csps?select=user_id,csp_id",
            accessToken = token
        ).jsonArray()
        if (assignments != null) {
            val map = mutableMapOf<String, MutableSet<String>>()
            users.forEach { map[it.username] = mutableSetOf() }
            for (index in 0 until assignments.length()) {
                val item = assignments.optJSONObject(index) ?: continue
                val username = byId[item.optString("user_id")] ?: continue
                val cspId = item.optString("csp_id")
                if (cspId.isNotBlank()) map.getOrPut(username) { mutableSetOf() }.add(cspId)
            }
            _assignments.value = map.mapValues { it.value.toSet() }
        }
    }

    private suspend fun resolveUserId(username: String, token: String): String? {
        val key = username.lowercase(Locale.US)
        knownUsers[key]?.let { return it }
        val response = http.request(
            method = "GET",
            path = "/rest/v1/profiles?select=user_id&username=eq.${http.encode(key)}",
            accessToken = token
        )
        val userId = response.jsonArray()?.optJSONObject(0)?.optString("user_id")
        if (!userId.isNullOrBlank()) {
            knownUsers = knownUsers + (key to userId)
            return userId
        }
        return null
    }

    private fun restoreSession() {
        val userId = prefs.getString(KEY_USER_ID, null) ?: return
        val username = prefs.getString(KEY_USERNAME, null) ?: return
        val displayName = prefs.getString(KEY_DISPLAY, null) ?: username
        val role = runCatching {
            AuthRole.valueOf(prefs.getString(KEY_ROLE, null).orEmpty())
        }.getOrDefault(AuthRole.SUPERVISOR)

        accessToken = prefs.getString(KEY_ACCESS_TOKEN, null)
        refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null)
        accessExpiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        if (accessToken.isNullOrBlank() || refreshToken.isNullOrBlank()) {
            clearLocalSession()
            return
        }

        val now = System.currentTimeMillis()
        lastActivityAt = now
        lastPersistedAt = now
        backgroundedAt = 0L
        knownUsers = knownUsers + (username to userId)
        _session.value = AuthSession(userId, username, displayName, role)
        _grants.value = readSet(KEY_GRANTS).mapValues { (_, names) ->
            names.mapNotNull { runCatching { ServiceKey.valueOf(it) }.getOrNull() }.toSet()
        }
        _assignments.value = readSet(KEY_ASSIGNMENTS)
        persistSession()
    }

    private fun persistSession(blocking: Boolean = false) {
        val current = _session.value ?: return
        val editor = prefs.edit()
            .putString(KEY_USER_ID, current.userId)
            .putString(KEY_USERNAME, current.username)
            .putString(KEY_DISPLAY, current.displayName)
            .putString(KEY_ROLE, current.role.name)
            .putLong(KEY_SESSION_ACTIVITY, lastActivityAt)
        accessToken?.let { editor.putString(KEY_ACCESS_TOKEN, it) }
        refreshToken?.let { editor.putString(KEY_REFRESH_TOKEN, it) }
        editor.putLong(KEY_EXPIRES_AT, accessExpiresAt)

        val grants = JSONObject()
        _grants.value[current.username]?.let { set ->
            grants.put(current.username, JSONArray(set.map { it.name }))
        }
        editor.putString(KEY_GRANTS, grants.toString())
        val assignments = JSONObject()
        _assignments.value[current.username]?.let { set ->
            assignments.put(current.username, JSONArray(set.toList()))
        }
        editor.putString(KEY_ASSIGNMENTS, assignments.toString())
        if (blocking) editor.commit() else editor.apply()
    }

    private fun readSet(key: String): Map<String, Set<String>> {
        val raw = prefs.getString(key, null) ?: return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            buildMap {
                root.keys().forEach { name ->
                    val array = root.optJSONArray(name) ?: return@forEach
                    val values = buildSet {
                        for (index in 0 until array.length()) {
                            array.optString(index).takeIf { it.isNotBlank() }?.let { add(it) }
                        }
                    }
                    if (values.isNotEmpty()) put(name, values)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun clearLocalSession() {
        _session.value = null
        _grants.value = emptyMap()
        _assignments.value = emptyMap()
        accessToken = null
        refreshToken = null
        accessExpiresAt = 0L
        lastActivityAt = 0L
        backgroundedAt = 0L
        lastPersistedAt = 0L
        knownUsers = emptyMap()
        prefs.edit()
            .remove(KEY_USER_ID)
            .remove(KEY_USERNAME)
            .remove(KEY_DISPLAY)
            .remove(KEY_ROLE)
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT)
            .remove(KEY_GRANTS)
            .remove(KEY_ASSIGNMENTS)
            .remove(KEY_SESSION_ACTIVITY)
            .apply()
    }

    private fun createPrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Throwable) {
            context.getSharedPreferences(PREFS_FILE_FALLBACK, Context.MODE_PRIVATE)
        }
    }

    companion object {
        private const val PREFS_FILE = "csp_monitor_auth_prefs"
        private const val PREFS_FILE_FALLBACK = "csp_monitor_auth_prefs_fallback"
        private const val KEY_USER_ID = "remote_user_id"
        private const val KEY_USERNAME = "remote_username"
        private const val KEY_DISPLAY = "remote_display"
        private const val KEY_ROLE = "remote_role"
        private const val KEY_ACCESS_TOKEN = "remote_access_token"
        private const val KEY_REFRESH_TOKEN = "remote_refresh_token"
        private const val KEY_EXPIRES_AT = "remote_expires_at"
        private const val KEY_GRANTS = "remote_grants"
        private const val KEY_ASSIGNMENTS = "remote_assignments"
        private const val KEY_SESSION_ACTIVITY = "remote_session_activity"
        private const val SESSION_PERSIST_INTERVAL_MS = 30_000L
        private const val MIN_PASSWORD_LENGTH = 6

        const val SESSION_TIMEOUT_MINUTES = 10
        const val SESSION_TIMEOUT_MS = SESSION_TIMEOUT_MINUTES * 60 * 1000L
    }
}
