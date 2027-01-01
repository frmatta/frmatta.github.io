package com.frmatta.library

import android.content.Context
import android.text.Html
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The Google Drive folder the books come from.
 * The bundled index already knows the files of the original folder. When another folder is
 * chosen in the settings, its files are matched to the index by sub-folder and file name.
 */
object DriveSource {
    const val DEFAULT_FOLDER = "1kih37fd7ZUA7I9BLhrrskgdq6N4jzx-c"
    private const val EXTRA_ID = 1_000_000

    private val FOLDER_NAMES = mapOf(
        "books" to listOf("fr matta", "frmatta", "books"),
        "markos" to listOf("markos", "morcos"),
        "about" to listOf("fr matta - about", "frmatta - about", "about")
    )

    private class Item(val id: String, val title: String, val folder: Boolean)

    @Volatile private var files: Map<String, String>? = null   // "books/04.pdf" -> Drive id

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("drive", Context.MODE_PRIVATE)

    fun folder(ctx: Context): String = prefs(ctx).getString("folder", null) ?: DEFAULT_FOLDER

    fun isDefault(ctx: Context): Boolean = folder(ctx) == DEFAULT_FOLDER

    /** Only the beginning of the link is ever shown. */
    fun masked(ctx: Context): String = "drive.google.com/…/" + folder(ctx).take(4) + "••••••••"

    fun parse(link: String): String? {
        val s = link.trim()
        Regex("/folders/([A-Za-z0-9_-]{15,})").find(s)?.let { return it.groupValues[1] }
        Regex("[?&]id=([A-Za-z0-9_-]{15,})").find(s)?.let { return it.groupValues[1] }
        return if (Regex("[A-Za-z0-9_-]{20,}").matches(s)) s else null
    }

    private fun key(cat: String, file: String) = cat + "/" + file.trim().lowercase()

    private fun map(ctx: Context): Map<String, String> = files ?: synchronized(this) {
        files ?: HashMap<String, String>().also { m ->
            try {
                val o = JSONObject(prefs(ctx).getString("files", null) ?: "{}")
                for (k in o.keys()) m[k] = o.getString(k)
            } catch (_: Exception) {}
            files = m
        }
    }

    /** Drive id of the book in the chosen folder (the original file if the folder doesn't have it). */
    fun idFor(ctx: Context, doc: Doc): String = map(ctx)[key(doc.cat, doc.file)] ?: doc.driveId

    /** Files of the chosen folder that the index doesn't know: they open, but are not searchable. */
    fun extras(ctx: Context, db: LibraryDb, cat: String): List<Doc> {
        val m = map(ctx)
        if (m.isEmpty()) return emptyList()
        val known = db.docs(cat).mapTo(HashSet()) { key(cat, it.file) }
        return m.keys.filter { it.startsWith("$cat/") && it !in known }.sorted().mapIndexed { i, k ->
            val file = k.substringAfter('/')
            val name = file.removeSuffix(".pdf")
            Doc(EXTRA_ID + i, cat, if (cat == "markos") "مجلة مرقس $name" else name,
                m.getValue(k), 0L, 0, name.toIntOrNull() ?: 0, file)
        }
    }

    private fun list(id: String): List<Item> {
        val conn = URL("https://drive.google.com/embeddedfolderview?id=$id").openConnection() as HttpURLConnection
        conn.connectTimeout = 30000
        conn.readTimeout = 60000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0")
        try {
            if (conn.responseCode != 200) return emptyList()
            val html = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            return html.split("<div class=\"flip-entry\" id=\"entry-").drop(1).mapNotNull { part ->
                val fid = part.substringBefore('"')
                val rest = part.substringAfter("<div class=\"flip-entry-title\">", "")
                if (rest.isEmpty()) return@mapNotNull null
                @Suppress("DEPRECATION")
                val title = Html.fromHtml(rest.substringBefore("</div>")).toString().trim()
                Item(fid, title, part.substringBefore("flip-entry-title").contains("/folders/"))
            }
        } finally {
            conn.disconnect()
        }
    }

    /** Reads the folder and saves it. Returns the number of PDF files; 0 means nothing was changed. */
    fun change(ctx: Context, id: String): Int {
        val root = list(id)
        val found = HashMap<String, String>()
        fun add(cat: String, items: List<Item>) {
            for (i in items) if (!i.folder && i.title.lowercase().endsWith(".pdf")) found[key(cat, i.title)] = i.id
        }
        for ((cat, names) in FOLDER_NAMES) {
            val f = root.firstOrNull { it.folder && it.title.lowercase() in names } ?: continue
            add(cat, list(f.id))
        }
        if (found.isEmpty()) add("books", root)   // a simple folder with PDF files only
        if (found.isEmpty()) return 0
        prefs(ctx).edit().putString("folder", id)
            .putString("files", JSONObject(found as Map<*, *>).toString()).apply()
        files = found
        return found.size
    }

    fun reset(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        files = emptyMap()
    }
}
