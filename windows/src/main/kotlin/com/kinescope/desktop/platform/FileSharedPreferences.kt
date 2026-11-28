package com.kinescope.desktop.platform

import android.content.SharedPreferences
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * A [SharedPreferences] stored as one JSON file, written atomically (temp file + replace) on every `apply()`/`commit()`.
 * Values keep their type (a Long stays a Long) through a `{"t": type, "v": value}` wrapper, because the shared stores read the same
 * key with `getLong`/`getInt`/`getBoolean` and Android keeps those types apart too.
 *
 * Thread-safe: every read and write holds the instance lock. A damaged file is set aside as `*.corrupt` and the store starts empty
 * (the shared stores all treat a missing key as "not set").
 */
internal class FileSharedPreferences(private val file: File) : SharedPreferences {
    private val lock = Any()
    private val values = LinkedHashMap<String, Any?>()

    init {
        load()
    }

    override val all: Map<String, Any?> get() = synchronized(lock) { LinkedHashMap(values) }
    override fun contains(key: String): Boolean = synchronized(lock) { values.containsKey(key) }
    override fun getString(key: String, defValue: String?): String? = synchronized(lock) { values[key] as? String ?: defValue }

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
        synchronized(lock) { (values[key] as? Set<String>)?.toSet() ?: defValues }

    override fun getInt(key: String, defValue: Int): Int = synchronized(lock) { (values[key] as? Number)?.toInt() ?: defValue }
    override fun getLong(key: String, defValue: Long): Long = synchronized(lock) { (values[key] as? Number)?.toLong() ?: defValue }
    override fun getFloat(key: String, defValue: Float): Float = synchronized(lock) { (values[key] as? Number)?.toFloat() ?: defValue }
    override fun getBoolean(key: String, defValue: Boolean): Boolean = synchronized(lock) { values[key] as? Boolean ?: defValue }

    override fun edit(): SharedPreferences.Editor = EditorImpl()

    private inner class EditorImpl : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private val removed = LinkedHashSet<String>()
        private var clearAll = false

        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, values: Set<String>?) = put(key, values?.toSet())
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)

        private fun put(key: String, value: Any?): SharedPreferences.Editor {
            // Android treats a null put as a remove.
            if (value == null) return remove(key)
            pending[key] = value
            removed.remove(key)
            return this
        }

        override fun remove(key: String): SharedPreferences.Editor {
            pending.remove(key)
            removed += key
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            clearAll = true
            return this
        }

        override fun commit(): Boolean = synchronized(lock) {
            if (clearAll) values.clear()
            removed.forEach { values.remove(it) }
            values.putAll(pending)
            save()
        }

        override fun apply() {
            commit()
        }
    }

    private fun load() {
        if (!file.exists()) return
        try {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next() as String
                val entry = root.getJSONObject(key)
                values[key] = when (entry.getString("t")) {
                    "s" -> entry.getString("v")
                    "i" -> entry.getInt("v")
                    "l" -> entry.getLong("v")
                    "f" -> entry.getDouble("v").toFloat()
                    "b" -> entry.getBoolean("v")
                    "set" -> {
                        val array = entry.getJSONArray("v")
                        (0 until array.length()).mapTo(LinkedHashSet()) { array.getString(it) }
                    }
                    else -> null
                }
            }
        } catch (_: Exception) {
            runCatching { file.renameTo(File(file.path + ".corrupt")) }
            values.clear()
        }
    }

    /** Writes the whole store; false when the disk refused (the in-memory values stay valid for this run). */
    private fun save(): Boolean {
        return try {
            val root = JSONObject()
            for ((key, value) in values) {
                val entry = JSONObject()
                when (value) {
                    is String -> entry.put("t", "s").put("v", value)
                    is Int -> entry.put("t", "i").put("v", value)
                    is Long -> entry.put("t", "l").put("v", value)
                    is Float -> entry.put("t", "f").put("v", value.toDouble())
                    is Boolean -> entry.put("t", "b").put("v", value)
                    is Set<*> -> entry.put("t", "set").put("v", JSONArray(value.map { it.toString() }))
                    else -> continue
                }
                root.put(key, entry)
            }
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
