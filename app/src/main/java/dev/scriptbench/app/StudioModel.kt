package dev.scriptbench.app

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.scriptbench.runtime.ScriptResult
import dev.scriptbench.runtime.QuickEngine
import dev.scriptbench.runtime.ScriptInput
import dev.scriptbench.runtime.ScriptHost
import org.json.JSONArray
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID

data class ConsoleLine(val level: String, val text: String, val deniedPermission: Capability? = null)

class StudioModel(application: Application) : AndroidViewModel(application) {
    private val context = application.applicationContext
    val library = Library.get(context)
    val entries = library.entries
    val prefs = Preferences(context)
    val opened = MutableStateFlow<ScriptEntry?>(null)
    val editorPanel = MutableStateFlow<String?>(null)
    val console = MutableStateFlow<List<ConsoleLine>>(emptyList())
    val running = MutableStateFlow(false)
    val result = MutableStateFlow<ScriptResult?>(null)
    val notice = MutableStateFlow<String?>(null)
    private var saveJob: Job? = null
    private var runJob: Job? = null
    private var activeRun: Any? = null
    private var needsWidgetRefresh = false
    private val drafts = mutableMapOf<String, ScriptEntry>()
    private var exportSnapshot: ScriptEntry? = null

    init { viewModelScope.launch(Dispatchers.IO) { library.refresh() } }

    fun open(script: ScriptEntry) {
        if (opened.value?.id == script.id) return
        close()
        val draft = drafts[script.id]?.takeIf { it.updated > script.updated }
        opened.value = if (draft == null) script else script.copy(source = draft.source, updated = draft.updated)
    }

    fun create(title: String, folder: String) = action {
        val script = withContext(Dispatchers.IO) {
            library.add(ScriptEntry(title = title, folder = folder, color = entries.value.size % cardColors.size))
        }
        open(script)
    }

    fun edit(source: String) {
        val entry = opened.value ?: return
        if (entry.source == source) return
        if (source.length > 512_000 || source.toByteArray().size > 512_000) {
            notice.value = "Script exceeds 512 KB"
            return
        }
        val updated = entry.copy(source = source, updated = maxOf(System.currentTimeMillis(), entry.updated + 1))
        opened.value = updated
        drafts[entry.id] = updated
        needsWidgetRefresh = true
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(400)
            persist(updated)
        }
    }

    private suspend fun persist(entry: ScriptEntry, refreshWidgets: Boolean = false) {
        withContext(Dispatchers.IO) {
            library.saveSource(entry)
            if (refreshWidgets) WidgetWork.refreshScript(context, entry.id)
        }
        if (drafts[entry.id]?.updated == entry.updated) drafts.remove(entry.id)
    }

    fun flush() {
        val entry = opened.value ?: return
        val refresh = needsWidgetRefresh
        needsWidgetRefresh = false
        saveJob?.cancel()
        action { persist(entry, refresh) }
    }

    fun close() {
        flush()
        activeRun = null
        stop()
        running.value = false
        result.value = null
        console.value = emptyList()
        opened.value = null
        editorPanel.value = null
    }

    fun change(id: String, transform: (ScriptEntry) -> ScriptEntry) = action {
        val changed = withContext(Dispatchers.IO) {
            var refresh = false
            var revoked = false
            val result = library.update(id) { previous ->
                val updated = transform(previous)
                revoked = previous.permissions and updated.permissions.inv() != 0
                refresh = previous.permissions != updated.permissions || previous.title != updated.title ||
                    previous.folder != updated.folder || previous.reviewed != updated.reviewed
                updated
            }
            if (refresh) WidgetWork.refreshScript(context, id, discardCache = revoked)
            result
        } ?: return@action
        val current = opened.value
        if (current?.id == id) opened.value = changed.copy(source = current.source, updated = current.updated)
    }

    fun reorder(id: String, target: String) = action {
        withContext(Dispatchers.IO) { library.reorder(id, target) }
    }

    fun duplicate(script: ScriptEntry) = action {
        withContext(Dispatchers.IO) {
            library.add(script.copy(id = UUID.randomUUID().toString(), title = "${script.title} copy",
                permissions = 0, updated = System.currentTimeMillis()))
        }
        notice.value = "${script.title} ✓"
    }

    fun delete(script: ScriptEntry) = action {
        if (opened.value?.id == script.id) {
            close()
        }
        drafts.remove(script.id)
        withContext(Dispatchers.IO) {
            Automation.cancel(context, script.id)
            library.remove(script.id)
            AndroidHost.clearScriptData(context, script.id)
            ScriptNotifications.removeForDeletedScript(context, script.id)
            WidgetWork.refreshScript(context, script.id, discardCache = true)
        }
    }

    fun importText(raw: String, name: String, openEditor: Boolean = true) = action {
        addImported(raw, name, openEditor)
    }

    fun importDocument(uri: Uri) = action {
        val imported = withContext(Dispatchers.IO) {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: "Imported.js"
            read(uri, 800_000) to name
        }
        addImported(imported.first, imported.second, true)
    }

    fun importUrl(url: String) = action {
        val download = url.trim()
        val github = Regex("^https://github\\.com/([^/]+)/([^/]+)/blob/(.+)$").matchEntire(download)
        val resolved = if (github == null) download else
            "https://raw.githubusercontent.com/${github.groupValues[1]}/${github.groupValues[2]}/${github.groupValues[3]}"
        val result = AndroidHost.request(JSONObject().put("url", resolved))
        val status = result.getJSONObject("response").getInt("statusCode")
        require(status in 200..299) { "Download returned HTTP $status" }
        val source = AndroidHost.decode(result.getString("body")).decodeToString(throwOnInvalidSequence = true)
        addImported(source, Uri.parse(resolved).lastPathSegment ?: "Imported.js", true)
    }

    private suspend fun addImported(raw: String, name: String, openEditor: Boolean) {
        val (safeName, source) = parseScriptImport(raw, name)
        val entry = withContext(Dispatchers.IO) {
            library.add(ScriptEntry(title = safeName, source = source,
                color = entries.value.size % cardColors.size, reviewed = false))
        }
        if (openEditor) open(entry)
    }

    fun restore(uri: Uri) = action {
        val count = withContext(Dispatchers.IO) {
            val source = context.contentResolver.openInputStream(uri) ?: error("Could not read the backup")
            source.bufferedReader().use { library.restore(it) }
        }
        notice.value = "$count ✓"
    }

    fun prepareScriptExport(entry: ScriptEntry) {
        exportSnapshot = entry
    }

    fun finishScriptExport(uri: Uri?, id: String?) {
        val snapshot = exportSnapshot?.takeIf { it.id == id }
        exportSnapshot = null
        if (uri == null || id == null) return
        action {
            val script = snapshot ?: withContext(Dispatchers.IO) { library.find(id) } ?: error("Script not found")
            writeExport(uri, script)
        }
    }

    fun export(uri: Uri, script: ScriptEntry?) = action { writeExport(uri, script) }

    private suspend fun writeExport(uri: Uri, script: ScriptEntry?) {
        withContext(Dispatchers.IO) {
            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Could not open the selected file")
            stream.bufferedWriter().use { writer ->
                if (script == null) library.backup(writer) else writer.write(script.source)
            }
        }
        notice.value = "✓"
    }

    private fun read(uri: Uri, limit: Int): String {
        val output = ByteArrayOutputStream()
        context.contentResolver.openInputStream(uri).use { stream ->
            requireNotNull(stream) { "Could not read the selected file" }
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                require(output.size() + count <= limit) { "Selected file exceeds the import limit" }
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray().decodeToString(throwOnInvalidSequence = true)
    }

    fun run(script: ScriptEntry, ui: ScriptUi, args: JSONObject = JSONObject()) {
        if (running.value || !script.reviewed) return
        if (opened.value?.id != script.id) open(script)
        flush()
        console.value = emptyList()
        result.value = null
        running.value = true
        val run = Any()
        activeRun = run
        runJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val completed = Runner.run(context, script, args, ui = ui, log = { level, text ->
                    viewModelScope.launch {
                        if (activeRun === run) append(level, text)
                    }
                })
                if (activeRun === run) {
                    result.value = completed
                    completed.output?.let { append("output", it.toString()) }
                    completed.returned?.let { append("result", it.toString()) }
                }
            } catch (e: CancellationException) {
                if (activeRun === run) append("stop", "Execution stopped")
                throw e
            } catch (e: Exception) {
                val message = e.message ?: "Execution failed"
                if (activeRun === run) append("error", message, Capability.fromDenial(message))
            } finally {
                if (activeRun === run) running.value = false
            }
        }
    }

    fun format(entry: ScriptEntry, apply: (String) -> Unit) = action {
        val formatted = withContext(Dispatchers.IO) {
            val modules = listOf("standalone.js", "babel.js", "estree.js").associateWith { file ->
                context.assets.open("format/$file").bufferedReader().use { it.readText() }
            }
            QuickEngine(context).run(
                ScriptInput(
                    name = "Format JavaScript",
                    source = """
                        const formatter = importModule("standalone");
                        return await formatter.format(args.shortcutParameter, {
                          parser: "babel", plugins: [importModule("babel"), importModule("estree")]
                        });
                    """.trimIndent(),
                    modules = modules, arguments = JSONObject().put("shortcutParameter", entry.source),
                    seconds = 12, memoryMiB = 64
                ),
                object : ScriptHost {
                    override fun call(operation: String, parameters: JSONArray): Nothing =
                        error("Formatter cannot call device APIs")
                }
            ).returned as? String ?: error("Formatter returned no result")
        }
        if (opened.value?.id == entry.id && opened.value?.source == entry.source) apply(formatted)
    }

    fun stop() { runJob?.cancel() }

    private fun append(level: String, text: String, deniedPermission: Capability? = null) {
        console.update { (it + ConsoleLine(level, text, deniedPermission)).takeLast(160) }
    }

    fun action(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice.value = e.message ?: "Operation failed" }
        }
    }
}


internal fun parseScriptImport(raw: String, name: String): Pair<String, String> {
    val clean = raw.removePrefix("\uFEFF")
    val filename = name.substringAfterLast('/')
    val extension = filename.substringAfterLast('.', "")
    val isPackage = extension.equals("scriptable", ignoreCase = true)
    val fallbackName = if (isPackage || extension.equals("js", ignoreCase = true))
        filename.substringBeforeLast('.') else filename
    val bundle = if (isPackage) {
        runCatching { JSONObject(clean) }.getOrNull() ?: error("Invalid .scriptable package")
    } else null

    val source = if (bundle == null) clean else
        (bundle.opt("script") as? String)?.takeIf(String::isNotBlank)
            ?: (bundle.opt("source") as? String)
            ?: error("The .scriptable package contains no JavaScript")

    require(source.isNotBlank() && source.toByteArray().size <= 512_000) { "Script is empty or exceeds 512 KB" }
    val start = source.trimStart()
    require(!start.startsWith("<!doctype html", ignoreCase = true) && !start.startsWith("<html", ignoreCase = true)) {
        "This file is an HTML page. Use the direct URL of a JavaScript file."
    }
    val title = ((bundle?.opt("name") as? String)?.trim()?.takeIf(String::isNotEmpty) ?: fallbackName.trim())
        .take(100).ifBlank { "Imported" }
    return title to source
}
