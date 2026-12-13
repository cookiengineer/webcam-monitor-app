package engineer.cookie.webcammonitor.ssh

import android.content.Context

/** Stores the trusted host key fingerprint, pinned on first use. */
class HostKeyStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )

    fun get(host: String, port: Int): HostPin? {
        val pinnedHost = preferences.getString(KEY_HOST, null) ?: return null
        val pinnedPort = preferences.getInt(KEY_PORT, -1)
        if (pinnedHost != host || pinnedPort != port) return null
        val type = preferences.getString(KEY_TYPE, null) ?: return null
        val key = preferences.getString(KEY_BLOB, null) ?: return null
        val fingerprint = preferences.getString(KEY_FINGERPRINT, null) ?: return null
        return HostPin(host, port, type, key, fingerprint)
    }

    fun store(pin: HostPin) {
        preferences.edit()
            .putString(KEY_HOST, pin.host)
            .putInt(KEY_PORT, pin.port)
            .putString(KEY_TYPE, pin.type)
            .putString(KEY_BLOB, pin.keyBase64)
            .putString(KEY_FINGERPRINT, pin.fingerprint)
            .apply()
    }

    fun clear() {
        preferences.edit().clear().apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "webcam_monitor_host_key"
        const val KEY_HOST = "host"
        const val KEY_PORT = "port"
        const val KEY_TYPE = "type"
        const val KEY_BLOB = "blob"
        const val KEY_FINGERPRINT = "fingerprint"
    }
}
