package com.karuhundeveloper.androidvps.core

import android.content.Context

/**
 * Small persisted settings that are not secrets. Tokens and passwords live in
 * EncryptedSharedPreferences instead.
 */
class Settings(ctx: Context) {

    private val prefs = ctx.getSharedPreferences("avps_settings", Context.MODE_PRIVATE)

    var webServer: String
        get() = prefs.getString("web_server", "nginx") ?: "nginx"
        set(value) = prefs.edit().putString("web_server", value).apply()

    var sshEnabled: Boolean
        get() = prefs.getBoolean("ssh_enabled", false)
        set(value) = prefs.edit().putBoolean("ssh_enabled", value).apply()

    var sshPort: Int
        get() = prefs.getInt("ssh_port", 2222)
        set(value) = prefs.edit().putInt("ssh_port", value).apply()

    var sshPasswordAuth: Boolean
        get() = prefs.getBoolean("ssh_password_auth", false)
        set(value) = prefs.edit().putBoolean("ssh_password_auth", value).apply()

    var mariadbEnabled: Boolean
        get() = prefs.getBoolean("mariadb_enabled", false)
        set(value) = prefs.edit().putBoolean("mariadb_enabled", value).apply()

    var postgresEnabled: Boolean
        get() = prefs.getBoolean("postgres_enabled", false)
        set(value) = prefs.edit().putBoolean("postgres_enabled", value).apply()

    var tunnelProtocol: String
        get() = prefs.getString("tunnel_protocol", "auto") ?: "auto"
        set(value) = prefs.edit().putString("tunnel_protocol", value).apply()

    var tunnelMode: String
        get() = prefs.getString("tunnel_mode", "token") ?: "token"
        set(value) = prefs.edit().putString("tunnel_mode", value).apply()

    var serverDesiredRunning: Boolean
        get() = prefs.getBoolean("server_desired_running", false)
        set(value) = prefs.edit().putBoolean("server_desired_running", value).apply()

    var tunnelDesiredRunning: Boolean
        get() = prefs.getBoolean("tunnel_desired_running", false)
        set(value) = prefs.edit().putBoolean("tunnel_desired_running", value).apply()

    var tunnelAutoStart: Boolean
        get() = prefs.getBoolean("tunnel_auto_start", true)
        set(value) = prefs.edit().putBoolean("tunnel_auto_start", value).apply()

    var autoStartOnBoot: Boolean
        get() = prefs.getBoolean("auto_start_on_boot", true)
        set(value) = prefs.edit().putBoolean("auto_start_on_boot", value).apply()

    var terminalFontSize: Int
        get() = prefs.getInt("terminal_font_size", 13).coerceIn(9, 22)
        set(value) = prefs.edit().putInt("terminal_font_size", value.coerceIn(9, 22)).apply()

    var mcpEnabled: Boolean
        get() = prefs.getBoolean("mcp_enabled", false)
        set(value) = prefs.edit().putBoolean("mcp_enabled", value).apply()

    var mcpPort: Int
        get() = prefs.getInt("mcp_port", 8790).coerceIn(1024, 65535)
        set(value) = prefs.edit().putInt("mcp_port", value.coerceIn(1024, 65535)).apply()

    var mcpAllowLan: Boolean
        get() = prefs.getBoolean("mcp_allow_lan", false)
        set(value) = prefs.edit().putBoolean("mcp_allow_lan", value).apply()

    var mcpAllowShell: Boolean
        get() = prefs.getBoolean("mcp_allow_shell", false)
        set(value) = prefs.edit().putBoolean("mcp_allow_shell", value).apply()
}
