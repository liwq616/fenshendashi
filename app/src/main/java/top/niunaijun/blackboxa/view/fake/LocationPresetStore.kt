package top.niunaijun.blackboxa.view.fake

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Local storage for favorite / preset virtual locations (all persisted in WGS-84).
 */
object LocationPresetStore {

    private const val PREF_NAME = "fake_location_presets"
    private const val KEY_PRESETS = "presets_json"

    data class LocationPreset(
        val id: String,
        val name: String,
        val wgsLat: Double,
        val wgsLng: Double,
        val isBuiltIn: Boolean = false
    )

    private val builtInPresets = listOf(
        LocationPreset("builtin_bj", "北京 · 天安门广场", 39.904690, 116.391275, true),
        LocationPreset("builtin_sh", "上海 · 东方明珠", 31.241590, 121.495140, true),
        LocationPreset("builtin_sz", "深圳 · 市民中心", 22.546110, 114.054560, true),
        LocationPreset("builtin_hz", "杭州 · 西湖断桥", 30.258910, 120.146950, true),
        LocationPreset("builtin_gz", "广州 · 广州塔", 23.109030, 113.319100, true),
        LocationPreset("builtin_cd", "成都 · 春熙路", 30.659630, 104.078500, true)
    )

    fun getAllPresets(context: Context): List<LocationPreset> {
        val list = mutableListOf<LocationPreset>()
        list.addAll(getUserPresets(context))
        list.addAll(builtInPresets)
        return list
    }

    fun getUserPresets(context: Context): MutableList<LocationPreset> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PRESETS, null) ?: return mutableListOf()
        val result = mutableListOf<LocationPreset>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                result.add(
                    LocationPreset(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        name = obj.optString("name", "未命名地点"),
                        wgsLat = obj.optDouble("lat", 0.0),
                        wgsLng = obj.optDouble("lng", 0.0),
                        isBuiltIn = false
                    )
                )
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun addUserPreset(context: Context, name: String, wgsLat: Double, wgsLng: Double): LocationPreset {
        val list = getUserPresets(context)
        val preset = LocationPreset(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifEmpty { "收藏地点" },
            wgsLat = wgsLat,
            wgsLng = wgsLng,
            isBuiltIn = false
        )
        list.add(0, preset)
        saveUserPresets(context, list)
        return preset
    }

    fun removeUserPreset(context: Context, id: String) {
        val list = getUserPresets(context)
        list.removeAll { it.id == id }
        saveUserPresets(context, list)
    }

    private fun saveUserPresets(context: Context, list: List<LocationPreset>) {
        val array = JSONArray()
        list.forEach { item ->
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("name", item.name)
            obj.put("lat", item.wgsLat)
            obj.put("lng", item.wgsLng)
            array.put(obj)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PRESETS, array.toString())
            .apply()
    }
}
