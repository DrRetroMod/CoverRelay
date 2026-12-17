package app.coverrelay.core

import org.json.JSONArray

/** A release on GitHub with an APK. */
data class Release(val version: String, val apk: String)

object Releases {
    /** The newest release in GitHub's list that's newer than [current], or null. Only a test version is offered pre-releases. */
    fun newest(json: String, current: String): Release? {
        val list = JSONArray(json)
        return (0 until list.length()).map(list::getJSONObject).mapNotNull { r ->
            if (r.optBoolean("draft") || (r.optBoolean("prerelease") && '-' !in current)) return@mapNotNull null
            val assets = r.getJSONArray("assets")
            val apk = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name").endsWith(".apk") } ?: return@mapNotNull null
            Release(r.getString("tag_name").removePrefix("v"), apk.getString("browser_download_url"))
        }.filter { newer(it.version, current) }.reduceOrNull { best, r -> if (newer(r.version, best.version)) r else best }
    }

    /** The numbers decide. With the same numbers, a finished version is newer than its beta. */
    fun newer(a: String, b: String): Boolean {
        fun numbers(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val (x, y) = numbers(a) to numbers(b)
        for (i in 0 until maxOf(x.size, y.size)) (x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }).let { if (it != 0) return it > 0 }
        return '-' in b && '-' !in a
    }
}
