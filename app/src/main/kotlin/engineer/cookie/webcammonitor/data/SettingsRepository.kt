package engineer.cookie.webcammonitor.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AuthMode {
    KEY,
    PASSWORD,
}

data class Settings(
    val host: String = "",
    val port: Int = 22,
    val username: String = "",
    val remotePath: String = "/home/admin/Webcam_Backup",
    val authMode: AuthMode = AuthMode.KEY,
    val autoRefreshOnLaunch: Boolean = true,
    val lastSyncAt: Long = 0L,
) {
    val isConfigured: Boolean
        get() = host.isNotBlank() && username.isNotBlank() && remotePath.isNotBlank()

    val displayTarget: String
        get() = if (username.isBlank() || host.isBlank()) {
            host.ifBlank { "server" }
        } else {
            "$username@$host"
        }
}

class SettingsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )
    private val secretStore = SecretStore(appContext)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    fun save(
        host: String,
        port: Int,
        username: String,
        remotePath: String,
        authMode: AuthMode,
        autoRefreshOnLaunch: Boolean,
        password: String?,
    ) {
        val previous = _settings.value
        val hostChanged = previous.host != host || previous.port != port
        preferences.edit()
            .putString(KEY_HOST, host)
            .putInt(KEY_PORT, port)
            .putString(KEY_USERNAME, username)
            .putString(KEY_REMOTE_PATH, remotePath)
            .putString(KEY_AUTH_MODE, authMode.name)
            .putBoolean(KEY_AUTO_REFRESH, autoRefreshOnLaunch)
            .apply()

        if (authMode == AuthMode.PASSWORD && password != null) {
            if (password.isNotEmpty()) secretStore.setPassword(password)
        }
        if (authMode == AuthMode.KEY) {
            secretStore.setPassword(null)
        }

        if (hostChanged) {
            preferences.edit().remove(KEY_LAST_SYNC_AT).apply()
        }

        _settings.value = load()
    }

    fun updateAutoRefresh(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_AUTO_REFRESH, enabled).apply()
        _settings.value = _settings.value.copy(autoRefreshOnLaunch = enabled)
    }

    fun updateLastSync(at: Long) {
        preferences.edit().putLong(KEY_LAST_SYNC_AT, at).apply()
        _settings.value = _settings.value.copy(lastSyncAt = at)
    }

    fun hasStoredPassword(): Boolean = secretStore.hasPassword()

    fun password(): String? = secretStore.getPassword()

    fun clearPassword() {
        secretStore.setPassword(null)
    }

    private fun load(): Settings {
        val authMode = runCatching {
            AuthMode.valueOf(
                preferences.getString(KEY_AUTH_MODE, AuthMode.KEY.name) ?: AuthMode.KEY.name,
            )
        }.getOrDefault(AuthMode.KEY)

        return Settings(
            host = preferences.getString(KEY_HOST, "") ?: "",
            port = preferences.getInt(KEY_PORT, 22),
            username = preferences.getString(KEY_USERNAME, "") ?: "",
            remotePath = preferences.getString(
                KEY_REMOTE_PATH,
                "/home/admin/Webcam_Backup",
            ) ?: "/home/admin/Webcam_Backup",
            authMode = authMode,
            autoRefreshOnLaunch = preferences.getBoolean(KEY_AUTO_REFRESH, true),
            lastSyncAt = preferences.getLong(KEY_LAST_SYNC_AT, 0L),
        )
    }

    private companion object {
        const val PREFERENCES_NAME = "webcam_monitor_settings"
        const val KEY_HOST = "host"
        const val KEY_PORT = "port"
        const val KEY_USERNAME = "username"
        const val KEY_REMOTE_PATH = "remote_path"
        const val KEY_AUTH_MODE = "auth_mode"
        const val KEY_AUTO_REFRESH = "auto_refresh"
        const val KEY_LAST_SYNC_AT = "last_sync_at"
    }
}
