package dev.roxas458.cleanhud.profiles

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

enum class MaskStyle { BLUR, SOLID, EDGE_RESTORE }

data class MaskRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val style: MaskStyle = MaskStyle.BLUR,
) {
    fun normalized(): MaskRegion {
        val l = min(left, right).coerceIn(0f, 1f)
        val r = max(left, right).coerceIn(0f, 1f)
        val t = min(top, bottom).coerceIn(0f, 1f)
        val b = max(top, bottom).coerceIn(0f, 1f)
        return copy(left = l, top = t, right = r, bottom = b)
    }

    val isUsable: Boolean
        get() = right - left >= 0.012f && bottom - top >= 0.012f
}

data class GameProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val packageName: String = "",
    val regions: List<MaskRegion> = emptyList(),
    val previewImageUri: String = "",
)

class GameProfileStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun all(): List<GameProfile> {
        val raw = preferences.getString(KEY_PROFILES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    val regionsJson = item.optJSONArray("regions") ?: JSONArray()
                    val regions = buildList {
                        for (j in 0 until regionsJson.length()) {
                            val rect = regionsJson.getJSONObject(j)
                            val style = runCatching {
                                MaskStyle.valueOf(rect.optString("style", MaskStyle.BLUR.name))
                            }.getOrDefault(MaskStyle.BLUR)
                            add(
                                MaskRegion(
                                    rect.optDouble("left", 0.0).toFloat(),
                                    rect.optDouble("top", 0.0).toFloat(),
                                    rect.optDouble("right", 0.0).toFloat(),
                                    rect.optDouble("bottom", 0.0).toFloat(),
                                    style,
                                ).normalized(),
                            )
                        }
                    }
                    add(
                        GameProfile(
                            id = item.optString("id", UUID.randomUUID().toString()),
                            name = item.optString("name", "Game profile"),
                            packageName = item.optString("packageName", ""),
                            regions = regions,
                            previewImageUri = item.optString("previewImageUri", ""),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(profile: GameProfile) {
        val current = all().filterNot { it.id == profile.id }.toMutableList()
        current.add(profile.copy(regions = profile.regions.map { it.normalized() }.filter { it.isUsable }))
        write(current)
        preferences.edit().putString(KEY_SELECTED, profile.id).apply()
    }

    @Synchronized
    fun delete(profileId: String) {
        val remaining = all().filterNot { it.id == profileId }
        write(remaining)
        if (selectedId() == profileId) {
            preferences.edit().putString(KEY_SELECTED, remaining.firstOrNull()?.id.orEmpty()).apply()
        }
    }

    fun selectedId(): String = preferences.getString(KEY_SELECTED, "").orEmpty()

    fun selected(): GameProfile? {
        val list = all()
        return list.firstOrNull { it.id == selectedId() } ?: list.firstOrNull()
    }

    fun select(profileId: String) {
        if (all().any { it.id == profileId }) {
            preferences.edit().putString(KEY_SELECTED, profileId).apply()
        }
    }

    private fun write(profiles: List<GameProfile>) {
        val array = JSONArray()
        profiles.forEach { profile ->
            val regions = JSONArray()
            profile.regions.forEach { region ->
                regions.put(
                    JSONObject()
                        .put("left", region.left)
                        .put("top", region.top)
                        .put("right", region.right)
                        .put("bottom", region.bottom)
                        .put("style", region.style.name),
                )
            }
            array.put(
                JSONObject()
                    .put("id", profile.id)
                    .put("name", profile.name)
                    .put("packageName", profile.packageName)
                    .put("regions", regions)
                    .put("previewImageUri", profile.previewImageUri),
            )
        }
        preferences.edit().putString(KEY_PROFILES, array.toString()).apply()
    }

    private companion object {
        const val PREFERENCES = "cleanhud_profiles"
        const val KEY_PROFILES = "profiles_json"
        const val KEY_SELECTED = "selected_profile_id"
    }
}
