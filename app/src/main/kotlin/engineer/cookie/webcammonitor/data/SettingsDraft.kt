package engineer.cookie.webcammonitor.data

/** Editable settings form state, independent of Android preferences. */
data class SettingsDraft(
    val host: String,
    val port: String,
    val username: String,
    val remotePath: String,
    val authMode: AuthMode,
    val autoRefreshOnLaunch: Boolean,
) {
    fun portOrNull(): Int? = port.trim().toIntOrNull()?.takeIf { it in 1..65535 }

    fun validate(hasStoredPassword: Boolean, password: String): SettingsError? {
        if (host.isBlank()) return SettingsError.MISSING_HOST
        if (portOrNull() == null) return SettingsError.INVALID_PORT
        if (username.isBlank()) return SettingsError.MISSING_USERNAME
        if (remotePath.isBlank()) return SettingsError.MISSING_PATH
        if (authMode == AuthMode.PASSWORD && password.isEmpty() && !hasStoredPassword) {
            return SettingsError.MISSING_PASSWORD
        }
        return null
    }

    fun toSettings(lastSyncAt: Long): Settings = Settings(
        host = host.trim(),
        port = portOrNull() ?: 22,
        username = username.trim(),
        remotePath = remotePath.trim(),
        authMode = authMode,
        autoRefreshOnLaunch = autoRefreshOnLaunch,
        lastSyncAt = lastSyncAt,
    )

    companion object {
        fun from(settings: Settings): SettingsDraft = SettingsDraft(
            host = settings.host,
            port = settings.port.toString(),
            username = settings.username,
            remotePath = settings.remotePath,
            authMode = settings.authMode,
            autoRefreshOnLaunch = settings.autoRefreshOnLaunch,
        )
    }
}

enum class SettingsError {
    MISSING_HOST,
    INVALID_PORT,
    MISSING_USERNAME,
    MISSING_PATH,
    MISSING_PASSWORD,
    SAVE_FAILED,
}
