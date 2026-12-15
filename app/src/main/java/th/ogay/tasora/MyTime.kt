package th.ogay.tasora

import android.content.Context
import org.json.JSONArray

/** Things the person likes to do for themselves. They cost no coins and do not have to be earned. */
object MyTime {
    const val MAX = 20

    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(c: Context): List<String> {
        val raw = prefs(c).getString("myTime", "") ?: ""
        val arr = try { JSONArray(raw) } catch (_: Exception) { return emptyList() }
        return (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
    }

    fun save(c: Context, items: List<String>) {
        prefs(c).edit().putString("myTime", JSONArray(items.map { it.trim() }.filter { it.isNotBlank() }.take(MAX)).toString()).apply()
    }

    /** Adds (no index) or renames (index given) one item. Blank text changes nothing. */
    fun edit(items: List<String>, index: Int?, text: String): List<String> {
        val t = text.trim()
        if (t.isBlank()) return items
        val list = items.toMutableList()
        if (index == null) list.add(t)
        else if (index in list.indices) list[index] = t
        return list.take(MAX)
    }

    /** Removes the item at [index]. An index that does not exist changes nothing. */
    fun remove(items: List<String>, index: Int): List<String> =
        if (index in items.indices) items.filterIndexed { i, _ -> i != index } else items
}
