package com.yaoahos.myfilebox.android.data

import android.content.SharedPreferences
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 配置恢复时「类型必须原样还原」的回归（用户 2026-12-18：「主题色调节要加进同步备份」）。
 *
 * 背景：主题色饱和度 / 亮度是偏好里第一批 Float 键。新设备（或清数据后）恢复备份时
 * 本机还没有这个键，`copyKeys` 会落到 else 分支；旧实现把所有 JSON 小数都当整数
 * `putLong` 写回，结果滑块数值被截断，且下次 `getFloat` 读同一个键会抛 ClassCastException。
 * 这里用内存 SharedPreferences 锁定 Float 键必须写回 Float，其余整数键仍写整数。
 */
class ConfigBackupApplyTest {

    private class MemPrefs : SharedPreferences {
        val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(data)
        override fun getString(key: String, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            data[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            data[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removed = mutableSetOf<String>()
            private var cleared = false

            private fun put(key: String, value: Any?): SharedPreferences.Editor {
                pending[key] = value
                removed.remove(key)
                return this
            }

            override fun putString(key: String, value: String?): SharedPreferences.Editor = put(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = put(key, values)
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = put(key, value)
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = put(key, value)
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = put(key, value)
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = put(key, value)
            override fun remove(key: String): SharedPreferences.Editor {
                pending.remove(key)
                removed += key
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                pending.clear()
                cleared = true
                return this
            }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (cleared) data.clear()
                removed.forEach { data.remove(it) }
                data.putAll(pending)
            }
        }
    }

    @Test
    fun `fresh device restore keeps float keys as Float`() {
        // 模拟 JSON 反序列化后的载荷：小数在 org.json 里都是 Double。
        val theme = JSONObject(
            """{"theme_mode":"DARK","theme_accent":20835327,"theme_dynamic":false,
               "theme_accent_adjust":true,"theme_accent_saturation":1.2,"theme_accent_brightness":0.9}"""
        )
        val data = JSONObject().put("theme", theme)
        val prefs = MemPrefs()

        val applied = ConfigBackup.apply(prefs, data)

        assertTrue(applied.sections.contains(BackupSection.THEME))
        // 关键断言：新设备上原本没有这些键，也必须落成 Float，不能变 Long。
        val saturation = prefs.data["theme_accent_saturation"]
        val brightness = prefs.data["theme_accent_brightness"]
        assertTrue("饱和度应为 Float，实际 ${saturation?.javaClass?.simpleName}", saturation is Float)
        assertTrue("亮度应为 Float，实际 ${brightness?.javaClass?.simpleName}", brightness is Float)
        assertEquals(1.2f, saturation as Float, 0.0001f)
        assertEquals(0.9f, brightness as Float, 0.0001f)
        assertEquals(true, prefs.data["theme_accent_adjust"])
        // 防止读到旧类型就崩：按 Float 读能读出原值。
        assertEquals(1.2f, prefs.getFloat("theme_accent_saturation", 1f), 0.0001f)
    }

    @Test
    fun `existing local float value is overwritten as Float`() {
        val prefs = MemPrefs()
        prefs.data["theme_accent_saturation"] = 1.0f
        val theme = JSONObject("""{"theme_accent_saturation":0.75}""")
        ConfigBackup.apply(prefs, JSONObject().put("theme", theme))
        assertEquals(0.75f, prefs.data["theme_accent_saturation"] as Float, 0.0001f)
    }
}

/**
 * 备份键清单与主题调节键的回归：确认三个新键一直留在「主题」分区。
 * （与 ConfigBackupPayloadTest 互补：那边测导出结构，这里直接断言常量清单。）
 */
class ConfigBackupThemeKeysTest {
    @Test
    fun `accent adjust keys are backed up`() {
        val map = mapOf<String, Any>(
            "theme_mode" to "SYSTEM",
            "theme_accent" to 0xFF1F6BFF,
            "theme_dynamic" to false,
            "theme_accent_adjust" to true,
            "theme_accent_saturation" to 1.3f,
            "theme_accent_brightness" to 0.8f
        )
        val theme = JSONObject(ConfigBackup.buildPayload(map, "1.1.9", 0L))
            .getJSONObject("data").getJSONObject("theme")
        assertTrue(theme.has("theme_accent_adjust"))
        assertTrue(theme.has("theme_accent_saturation"))
        assertTrue(theme.has("theme_accent_brightness"))
        assertEquals(1.3, theme.getDouble("theme_accent_saturation"), 0.0001)
        assertEquals(0.8, theme.getDouble("theme_accent_brightness"), 0.0001)
    }
}
