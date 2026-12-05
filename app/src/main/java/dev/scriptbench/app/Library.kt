package dev.scriptbench.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.UUID
import java.io.Reader
import java.io.StringReader
import java.io.Writer

enum class Capability(val bit: Int, val title: String, val russian: String, val api: Regex) {
    Network(1, "Network (HTTPS)", "Сеть (HTTPS)", Regex("\\b(Request|WebView)\\b")),
    Files(2, "Private script files", "Личные файлы скрипта", Regex("\\b(FileManager|DocumentPicker)\\b")),
    Secrets(4, "Private secrets", "Защищённые секреты", Regex("\\bKeychain\\b")),
    Clipboard(8, "Clipboard", "Буфер обмена", Regex("\\bPasteboard\\b")),
    External(16, "Open links and share", "Открытие ссылок и отправка", Regex("\\b(Safari|ShareSheet|CallbackURL)\\b|\\.url\\s*=")),
    Automation(32, "Scheduled and external runs", "Запуск по расписанию и извне", Regex("(?!)")),
    Notifications(64, "Notifications", "Уведомления", Regex("\\bNotification\\b"));

    val denialMessage: String
        get() = "Permission required: $title. Enable it in the script’s permissions."

    companion object {
        fun fromDenial(message: String): Capability? {
            val firstLine = message.lineSequence().first().removePrefix("Error: ")
            return entries.firstOrNull { it.denialMessage == firstLine }
        }
    }
}

val cardColors = listOf(0xff3458d4, 0xff236b87, 0xff7546a9, 0xff207650, 0xffa64b37, 0xff4c5870)
val cardIcons = listOf("code", "bolt", "star", "clock", "globe", "folder", "calendar", "grid")

data class ScriptEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val source: String = "",
    val folder: String = "",
    val color: Int = 0,
    val icon: String = "code",
    val favorite: Boolean = false,
    val reviewed: Boolean = true,
    val permissions: Int = 0,
    val updated: Long = System.currentTimeMillis(),
    val position: Long = 0
) {
    fun permits(capability: Capability) = permissions and capability.bit != 0

    fun json() = JSONObject()
        .put("id", id).put("title", title).put("source", source).put("folder", folder)
        .put("color", color).put("icon", icon).put("favorite", favorite).put("reviewed", reviewed)
        .put("permissions", permissions).put("updated", updated).put("position", position)

    companion object {
        fun read(value: JSONObject, restoring: Boolean): ScriptEntry {
            val id = value.optString("id").takeIf { runCatching { UUID.fromString(it) }.isSuccess }
            val source = value.getString("source")
            require(source.toByteArray().size <= 512_000) { "Script exceeds 512 KB" }
            return ScriptEntry(
                id = id ?: UUID.randomUUID().toString(), title = value.optString("title").trim().take(100).ifBlank { "Untitled" },
                source = source, folder = value.optString("folder").trim().take(60),
                color = value.optInt("color").coerceIn(cardColors.indices),
                icon = value.optString("icon").takeIf(cardIcons::contains) ?: "code",
                favorite = value.optBoolean("favorite"), reviewed = !restoring && value.optBoolean("reviewed"),
                permissions = if (restoring) 0 else value.optInt("permissions"),
                updated = value.optLong("updated"), position = value.optLong("position")
            )
        }
    }
}

class Library private constructor(context: Context) : SQLiteOpenHelper(context, "library.db", null, 1) {
    private val state = MutableStateFlow<List<ScriptEntry>>(emptyList())
    val entries = state.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE scripts (id TEXT PRIMARY KEY NOT NULL, item TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized fun refresh() { state.value = readAll() }

    @Synchronized fun find(id: String): ScriptEntry? = readableDatabase.query(
        "scripts", arrayOf("item"), "id = ?", arrayOf(id), null, null, null
    ).use { cursor -> if (cursor.moveToFirst()) ScriptEntry.read(JSONObject(cursor.getString(0)), false) else null }

    @Synchronized fun readAll(): List<ScriptEntry> = readableDatabase.query(
        "scripts", arrayOf("item"), null, null, null, null, null
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(ScriptEntry.read(JSONObject(cursor.getString(0)), false))
        }
    }.sortedWith(compareBy<ScriptEntry> { it.position }.thenByDescending { it.updated })

    @Synchronized fun add(entry: ScriptEntry): ScriptEntry {
        val added = entry.copy(position = (readAll().maxOfOrNull { it.position } ?: 0) + 1)
        write(added)
        refresh()
        return added
    }

    @Synchronized fun update(id: String, transform: (ScriptEntry) -> ScriptEntry): ScriptEntry? {
        val entry = find(id)?.let(transform) ?: return null
        require(entry.source.toByteArray().size <= 512_000) { "Script exceeds 512 KB" }
        write(entry)
        refresh()
        return entry
    }

    @Synchronized fun saveSource(snapshot: ScriptEntry) {
        val stored = find(snapshot.id) ?: return
        if (stored.updated >= snapshot.updated) return
        require(snapshot.source.toByteArray().size <= 512_000) { "Script exceeds 512 KB" }
        write(stored.copy(source = snapshot.source, updated = snapshot.updated))
        refresh()
    }

    @Synchronized fun remove(id: String) {
        writableDatabase.delete("scripts", "id = ?", arrayOf(id))
        refresh()
    }

    @Synchronized fun reorder(id: String, beforeId: String) {
        if (id == beforeId) return
        val entries = readAll().toMutableList()
        val entry = entries.firstOrNull { it.id == id } ?: return
        entries.remove(entry)
        val index = entries.indexOfFirst { it.id == beforeId }
        if (index < 0) return
        entries.add(index, entry)
        transaction { entries.forEachIndexed { order, value -> write(value.copy(position = order.toLong())) } }
        refresh()
    }

    @Synchronized fun backup(writer: Writer) {
        writer.write("{\"format\":\"scriptbench-library\",\"version\":1,\"scripts\":[")
        for ((index, entry) in readAll().withIndex()) {
            if (index > 0) writer.write(",")
            val item = entry.json()
            item.remove("reviewed")
            item.remove("permissions")
            writer.write(item.toString())
        }
        writer.write("]}")
    }

    fun restore(raw: String): Int = StringReader(raw).use(::restore)

    @Synchronized fun restore(source: Reader): Int {
        var position = readAll().maxOfOrNull { it.position } ?: 0
        var count = 0
        var format = ""
        var version = 0
        var scripts = false
        JsonReader(source).use { reader ->
            transaction {
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "format" -> format = reader.nextString()
                        "version" -> version = reader.nextInt()
                        "scripts" -> {
                            require(!scripts) { "Backup has more than one script list" }
                            scripts = true
                            reader.beginArray()
                            while (reader.hasNext()) {
                                val item = ScriptEntry.read(readBackupEntry(reader), true)
                                write(item.copy(id = UUID.randomUUID().toString(), position = ++position))
                                count++
                            }
                            reader.endArray()
                        }
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                require(format == "scriptbench-library" && version == 1 && scripts && reader.peek() == JsonToken.END_DOCUMENT) {
                    "This file is not a ScriptBench library (version 1)"
                }
            }
        }
        refresh()
        return count
    }

    private fun readBackupEntry(reader: JsonReader): JSONObject = JSONObject().apply {
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            when (name) {
                "source", "title", "folder", "icon" -> put(name, reader.nextString())
                "color" -> put(name, reader.nextInt())
                "updated", "position" -> put(name, reader.nextLong())
                "favorite" -> put(name, reader.nextBoolean())
                else -> reader.skipValue()
            }
        }
        reader.endObject()
    }

    private fun write(entry: ScriptEntry) {
        val row = ContentValues().apply { put("id", entry.id); put("item", entry.json().toString()) }
        check(writableDatabase.insertWithOnConflict("scripts", null, row, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
    }

    private inline fun transaction(block: () -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        @Volatile private var instance: Library? = null
        fun get(context: Context): Library = instance ?: synchronized(this) {
            instance ?: Library(context.applicationContext).also { instance = it }
        }
    }
}
