package moe.meorion.filebox

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class ServerProfile(val id: String = UUID.randomUUID().toString(), val name: String, val url: String, val token: String)

/** Keeps existing single-server settings when upgrading to the server list. */
internal class ServerProfileStore(private val preferences: SharedPreferences) {
    fun load(legacyUrl: String, legacyToken: String): List<ServerProfile> {
        val encoded = preferences.getString("profiles", null)
        if (encoded != null) return runCatching {
            val array = JSONArray(encoded)
            List(array.length()) { index ->
                val value = array.getJSONObject(index)
                ServerProfile(value.getString("id"), value.getString("name"), value.getString("url"), value.optString("token"))
            }
        }.getOrDefault(emptyList())
        return if (legacyUrl.isBlank()) emptyList() else listOf(ServerProfile(name = "远程服务器", url = legacyUrl, token = legacyToken)).also(::save)
    }

    fun save(profiles: List<ServerProfile>) {
        val array = JSONArray()
        profiles.forEach { profile -> array.put(JSONObject().put("id", profile.id).put("name", profile.name).put("url", profile.url).put("token", profile.token)) }
        preferences.edit().putString("profiles", array.toString()).apply()
    }
}
