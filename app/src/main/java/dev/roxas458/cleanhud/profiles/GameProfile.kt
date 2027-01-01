package dev.roxas458.cleanhud.profiles

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class MaskStyle { BLUR, SOLID, EDGE_RESTORE, TEMPORAL }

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

data class ProfileVariant(
    val width: Int,
    val height: Int,
    val orientation: Int,
    val regions: List<MaskRegion>,
)

data class GameProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val packageName: String = "",
    val regions: List<MaskRegion> = emptyList(),
    val previewImageUri: String = "",
    val variants: List<ProfileVariant> = emptyList(),
) {
    fun resolveRegions(width: Int, height: Int, orientation: Int): List<MaskRegion> {
        if (variants.isEmpty()) return regions
        val targetRatio = width.toFloat() / max(1, height)
        val chosen = variants.minByOrNull { variant ->
            val orientationPenalty = if (variant.orientation == orientation) 0f else 10_000f
            val variantRatio = variant.width.toFloat() / max(1, variant.height)
            val ratioPenalty = abs(variantRatio - targetRatio) * 1_000f
            val targetPixels = (width.toLong() * height).coerceAtLeast(1L).toFloat()
            val variantPixels = (variant.width.toLong() * variant.height).coerceAtLeast(1L).toFloat()
            val sizePenalty = abs(kotlin.math.ln(variantPixels / targetPixels)) * 10f
            orientationPenalty + ratioPenalty + sizePenalty
        }
        return chosen?.regions ?: regions
    }

    fun withCurrentLayout(width: Int, height: Int, orientation: Int): GameProfile {
        val safeRegions = regions.map { it.normalized() }.filter { it.isUsable }.take(MAX_REGIONS)
        val targetRatio = width.toFloat() / max(1, height)
        val targetPixels = (width.toLong() * height).coerceAtLeast(1L).toFloat()
        val retained = variants.filterNot { variant ->
            val sameOrientation = variant.orientation == orientation
            val sameRatio = abs(variant.width.toFloat() / max(1, variant.height) - targetRatio) < SAME_LAYOUT_RATIO_TOLERANCE
            val variantPixels = (variant.width.toLong() * variant.height).coerceAtLeast(1L).toFloat()
            val sameResolution = abs(kotlin.math.ln(variantPixels / targetPixels)) < SAME_RESOLUTION_LOG_TOLERANCE
            sameOrientation && sameRatio && sameResolution
        }
        return copy(
            regions = safeRegions,
            variants = (retained + ProfileVariant(width, height, orientation, safeRegions)).takeLast(MAX_VARIANTS),
        )
    }

    private companion object {
        const val MAX_REGIONS = 8
        const val MAX_VARIANTS = 8
        const val SAME_LAYOUT_RATIO_TOLERANCE = 0.035f
        const val SAME_RESOLUTION_LOG_TOLERANCE = 0.08f
    }
}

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
                    val regions = readRegions(item.optJSONArray("regions"))
                    add(
                        GameProfile(
                            id = item.optString("id", UUID.randomUUID().toString()),
                            name = item.optString("name", "Game profile"),
                            packageName = item.optString("packageName", ""),
                            regions = regions,
                            previewImageUri = item.optString("previewImageUri", ""),
                            variants = readVariants(item.optJSONArray("variants")),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(profile: GameProfile) {
        val current = all().filterNot { it.id == profile.id }.toMutableList()
        current.add(
            profile.copy(
                regions = profile.regions.map { it.normalized() }.filter { it.isUsable }.take(MAX_REGIONS),
                variants = profile.variants.takeLast(MAX_VARIANTS),
            ),
        )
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

    private fun readRegions(array: JSONArray?): List<MaskRegion> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val rect = array.optJSONObject(index) ?: continue
                add(parseRegion(rect))
            }
        }.take(MAX_REGIONS)
    }

    private fun parseRegion(rect: JSONObject): MaskRegion {
        val style = runCatching {
            MaskStyle.valueOf(rect.optString("style", MaskStyle.BLUR.name))
        }.getOrDefault(MaskStyle.BLUR)
        return MaskRegion(
            rect.optDouble("left", 0.0).toFloat(),
            rect.optDouble("top", 0.0).toFloat(),
            rect.optDouble("right", 0.0).toFloat(),
            rect.optDouble("bottom", 0.0).toFloat(),
            style,
        ).normalized()
    }

    private fun readVariants(array: JSONArray?): List<ProfileVariant> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val width = item.optInt("width", 0)
                val height = item.optInt("height", 0)
                if (width <= 0 || height <= 0) continue
                add(
                    ProfileVariant(
                        width = width,
                        height = height,
                        orientation = item.optInt("orientation", 0),
                        regions = readRegions(item.optJSONArray("regions")),
                    ),
                )
            }
        }.take(MAX_VARIANTS)
    }

    private fun write(profiles: List<GameProfile>) {
        val array = JSONArray()
        profiles.forEach { profile ->
            val regions = writeRegions(profile.regions)
            val variants = JSONArray()
            profile.variants.takeLast(MAX_VARIANTS).forEach { variant ->
                variants.put(
                    JSONObject()
                        .put("width", variant.width)
                        .put("height", variant.height)
                        .put("orientation", variant.orientation)
                        .put("regions", writeRegions(variant.regions)),
                )
            }
            array.put(
                JSONObject()
                    .put("id", profile.id)
                    .put("name", profile.name)
                    .put("packageName", profile.packageName)
                    .put("regions", regions)
                    .put("previewImageUri", profile.previewImageUri)
                    .put("variants", variants),
            )
        }
        preferences.edit().putString(KEY_PROFILES, array.toString()).apply()
    }

    private fun writeRegions(regions: List<MaskRegion>): JSONArray {
        val array = JSONArray()
        regions.take(MAX_REGIONS).forEach { region ->
            array.put(
                JSONObject()
                    .put("left", region.left)
                    .put("top", region.top)
                    .put("right", region.right)
                    .put("bottom", region.bottom)
                    .put("style", region.style.name),
            )
        }
        return array
    }

    private companion object {
        const val PREFERENCES = "cleanhud_profiles"
        const val KEY_PROFILES = "profiles_json"
        const val KEY_SELECTED = "selected_profile_id"
        const val MAX_REGIONS = 8
        const val MAX_VARIANTS = 8
    }
}
