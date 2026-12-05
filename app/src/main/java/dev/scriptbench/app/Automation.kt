package dev.scriptbench.app

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import dev.scriptbench.runtime.QuickEngine
import dev.scriptbench.runtime.ScriptInput
import dev.scriptbench.runtime.ScriptResult
import dev.scriptbench.widget.WidgetRenderer
import dev.scriptbench.widget.WidgetLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.time.Instant
import java.util.concurrent.TimeUnit

data class WidgetConfig(val script: String, val parameter: String) {
    val scriptParameter: String?
        get() = parameter.takeUnless(String::isBlank)
}

class Preferences(context: Context) {
    private val store = context.getSharedPreferences("preferences", Context.MODE_PRIVATE)
    fun string(key: String, fallback: String) = store.getString(key, fallback) ?: fallback
    fun number(key: String, fallback: Int) = store.getInt(key, fallback)
    fun flag(key: String, fallback: Boolean = false) = store.getBoolean(key, fallback)
    fun text(key: String, value: String) { store.edit().putString(key, value).apply() }
    fun int(key: String, value: Int) { store.edit().putInt(key, value).apply() }
    fun bool(key: String, value: Boolean) { store.edit().putBoolean(key, value).apply() }
    fun widget(id: Int): WidgetConfig? = store.getString("widget.$id.script", null)
        ?.let { WidgetConfig(it, string("widget.$id.parameter", "")) }

    fun saveWidget(id: Int, config: WidgetConfig) {
        store.edit().putString("widget.$id.script", config.script)
            .putString("widget.$id.parameter", config.parameter)
            .putString("widget.$id.token", java.util.UUID.randomUUID().toString()).remove("widget.$id.after").apply()
    }

    fun deleteWidget(id: Int) {
        store.edit().remove("widget.$id.script").remove("widget.$id.parameter")
            .remove("widget.$id.after").remove("widget.$id.url").remove("widget.$id.token").remove("widget.$id.links").apply()
    }

    fun widgetAfter(id: Int) = store.getLong("widget.$id.after", 0L)
    fun writeWidgetResult(id: Int, after: Long, url: String?, links: JSONArray) {
        store.edit().putLong("widget.$id.after", after).putString("widget.$id.url", url)
            .putString("widget.$id.links", links.toString()).apply()
    }

    fun dark(context: Context): Boolean = when (string("theme", "system")) {
        "dark" -> true
        "light" -> false
        else -> context.resources.configuration.uiMode and 0x30 == 0x20
    }
}

object Runner {
    suspend fun run(
        context: Context, script: ScriptEntry, args: JSONObject = JSONObject(), widgetFamily: String? = null,
        ui: ScriptUi? = null, log: (String, String) -> Unit = { _, _ -> }
    ): ScriptResult {
        check(script.reviewed) { "Review this script before running it" }
        val preferences = Preferences(context)
        val library = Library.get(context)
        val modules = withContext(Dispatchers.IO) {
            val result = linkedMapOf<String, String>()
            var bytes = 0
            library.readAll().filter { it.reviewed && it.id != script.id }.forEach { candidate ->
                val size = candidate.source.toByteArray().size
                if (size + bytes <= 2_000_000) {
                    val name = candidate.title.removeSuffix(".js")
                    result.putIfAbsent(if (candidate.folder.isBlank()) "$name.js" else "${candidate.folder}/$name.js", candidate.source)
                    bytes += size
                }
            }
            result
        }
        val dark = preferences.dark(context)
        return QuickEngine(context).run(
            ScriptInput(script.title, script.source, modules, args, widgetFamily, widgetFamily != null,
                ui != null, dark, preferences.number("runtime.seconds", 15), preferences.number("runtime.memory", 32), script.folder),
            AndroidHost(context.applicationContext, script, dark, ui), log
        )
    }
}

object Automation {
    const val RUN_ACTION = "dev.scriptbench.app.RUN_SCRIPT"

    fun link(script: ScriptEntry, parameter: String? = null): Uri =
        Uri.Builder().scheme("scriptbench").authority("run").appendQueryParameter("id", script.id).apply {
            if (parameter != null) appendQueryParameter("parameter", parameter)
        }.build()

    fun pin(context: Context, script: ScriptEntry): Boolean {
        val manager = context.getSystemService(ShortcutManager::class.java)
        if (!manager.isRequestPinShortcutSupported) return false
        val shortcut = ShortcutInfo.Builder(context, script.id)
            .setShortLabel(script.title.take(24))
            .setIcon(Icon.createWithResource(context, R.drawable.ic_launcher))
            .setIntent(Intent(Intent.ACTION_VIEW, link(script), context, MainActivity::class.java))
            .build()
        return manager.requestPinShortcut(shortcut, null)
    }

    suspend fun schedule(context: Context, script: ScriptEntry, minutes: Int, charging: Boolean, parameter: String) {
        require(minutes in 15..10080)
        check(script.reviewed && script.permits(Capability.Automation)) { "Enable automation permission first" }
        val work = PeriodicWorkRequestBuilder<ScheduledScript>(minutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiresCharging(charging).build())
            .setInputData(workDataOf("script" to script.id, "parameter" to parameter.take(1000))).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("script.${script.id}", ExistingPeriodicWorkPolicy.UPDATE, work).await()
        Preferences(context).apply {
            int("schedule.${script.id}", minutes)
            text("schedule.${script.id}.parameter", parameter.take(1000))
            bool("schedule.${script.id}.charging", charging)
        }
    }

    suspend fun cancel(context: Context, id: String) {
        WorkManager.getInstance(context).cancelUniqueWork("script.$id").await()
        Preferences(context).int("schedule.$id", 0)
    }
}

class ScheduledScript(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString("script") ?: return@withContext Result.failure()
        val entry = Library.get(applicationContext).find(id) ?: return@withContext Result.success()
        if (!entry.reviewed || !entry.permits(Capability.Automation)) return@withContext Result.success()
        val output = StringBuilder()
        val status = try {
            Runner.run(applicationContext, entry,
                JSONObject().put("shortcutParameter", inputData.getString("parameter"))) { level, text ->
                if (output.length < 6_000) output.append(level).append("  ").appendLine(text)
            }
            "OK"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.message ?: "Execution failed"
        }
        Preferences(applicationContext).text("automation.last.$id", "${Instant.now()}\n$status\n$output")
        Result.success()
    }
}

class ScriptWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val manager = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, ScriptWidgetProvider::class.java)
        val preferences = Preferences(context)
        for (id in manager.getAppWidgetIds(provider)) {
            val config = preferences.widget(id) ?: continue
            if (config.scriptParameter == null && !WidgetWork.image(context, id).isFile) {
                WidgetWork.enqueue(context, id, true)
            }
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            if (Preferences(context).widget(id) == null) WidgetWork.show(context, id, context.getString(R.string.configure_widget))
            else WidgetWork.enqueue(context, id, false)
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        if (Preferences(context).widget(id) != null) WidgetWork.enqueue(context, id, true)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        for (id in ids) {
            Preferences(context).deleteWidget(id)
            WorkManager.getInstance(context).cancelUniqueWork("widget.$id")
            WorkManager.getInstance(context).cancelUniqueWork("widget.periodic.$id")
            WidgetWork.image(context, id).delete()
        }
    }
}

object WidgetWork {
    fun image(context: Context, id: Int) = File(context.cacheDir, "widgets/$id.png")

    fun enqueue(context: Context, id: Int, force: Boolean, discardCache: Boolean = false) {
        val manager = WorkManager.getInstance(context)
        val request = OneTimeWorkRequestBuilder<RefreshWidget>()
            .setInputData(workDataOf("id" to id, "force" to force, "discardCache" to discardCache)).build()
        manager.enqueueUniqueWork("widget.$id", if (force) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
        val minutes = Preferences(context).number("widget.minutes", 30).coerceIn(15, 720)
        val periodic = PeriodicWorkRequestBuilder<RefreshWidget>(minutes.toLong(), TimeUnit.MINUTES)
            .setInitialDelay(minutes.toLong(), TimeUnit.MINUTES).setInputData(workDataOf("id" to id)).build()
        manager.enqueueUniquePeriodicWork("widget.periodic.$id", ExistingPeriodicWorkPolicy.KEEP, periodic)
    }

    fun refreshScript(context: Context, scriptId: String, discardCache: Boolean = false) {
        val manager = AppWidgetManager.getInstance(context)
        val preferences = Preferences(context)
        val provider = ComponentName(context, ScriptWidgetProvider::class.java)
        for (id in manager.getAppWidgetIds(provider)) {
            if (preferences.widget(id)?.script == scriptId) enqueue(context, id, true, discardCache)
        }
    }

    fun reschedule(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val work = WorkManager.getInstance(context)
        val minutes = Preferences(context).number("widget.minutes", 30).coerceIn(15, 720)
        for (id in manager.getAppWidgetIds(ComponentName(context, ScriptWidgetProvider::class.java))) {
            if (Preferences(context).widget(id) == null) continue
            val periodic = PeriodicWorkRequestBuilder<RefreshWidget>(minutes.toLong(), TimeUnit.MINUTES)
                .setInputData(workDataOf("id" to id)).build()
            work.enqueueUniquePeriodicWork("widget.periodic.$id", ExistingPeriodicWorkPolicy.UPDATE, periodic)
        }
    }

    fun show(context: Context, id: Int, message: String, entry: ScriptEntry? = null, url: String? = null) {
        val manager = AppWidgetManager.getInstance(context)
        val views = RemoteViews(context.packageName, R.layout.home_widget)
        val bitmap = if (entry == null) null else BitmapFactory.decodeFile(image(context, id).path)
        if (bitmap == null) {
            views.setViewVisibility(R.id.widget_bitmap, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_message, android.view.View.VISIBLE)
            views.setTextViewText(R.id.widget_message, message.take(180))
        } else {
            views.setViewVisibility(R.id.widget_message, android.view.View.GONE)
            views.setViewVisibility(R.id.widget_bitmap, android.view.View.VISIBLE)
            views.setImageViewBitmap(R.id.widget_bitmap, bitmap)
            views.setContentDescription(R.id.widget_bitmap, entry?.title.orEmpty())
        }
        val intent = when {
            entry == null -> Intent(context, WidgetSetupActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            url != null && entry.permits(Capability.External) -> {
                val safe = safeExternalUri(url)
                if (safe == null) scriptIntent(context, entry, id)
                else linkIntent(context, id, safe)
            }
            else -> scriptIntent(context, entry, id)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(
            context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        ))
        if (bitmap != null && entry?.permits(Capability.External) == true) {
            val links = runCatching { JSONArray(Preferences(context).string("widget.$id.links", "[]")) }.getOrNull()
            if (links != null && links.length() == GRID * GRID &&
                (0 until links.length()).any { !links.isNull(it) }
            ) {
                for (y in 0 until GRID) {
                    val row = RemoteViews(context.packageName, R.layout.widget_link_row)
                    for (x in 0 until GRID) {
                        val index = y * GRID + x
                        val cell = RemoteViews(context.packageName, R.layout.widget_link_cell)
                        val link = if (links.isNull(index)) null else safeExternalUri(links.getString(index))
                        if (link != null) {
                            cell.setOnClickPendingIntent(R.id.widget_link_cell, PendingIntent.getActivity(
                                context, id * 100 + index + 1, linkIntent(context, id, link),
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            ))
                            cell.setContentDescription(R.id.widget_link_cell, link.host ?: link.scheme.orEmpty())
                        }
                        row.addView(R.id.widget_link_row, cell)
                    }
                    views.addView(R.id.widget_links, row)
                }
            }
        }
        manager.updateAppWidget(id, views)
    }

    fun hitGrid(width: Int, height: Int, links: List<WidgetLink>): JSONArray = JSONArray().apply {
        if (links.isEmpty()) return@apply
        val destinations = links.mapNotNull { link -> safeExternalUri(link.url)?.let { link.rectangle to it } }
        val w = width.toFloat() / GRID
        val h = height.toFloat() / GRID
        for (row in 0 until GRID) for (col in 0 until GRID) {
            val cell = RectF(col * w, row * h, (col + 1) * w, (row + 1) * h)
            var biggest = 0f
            var selected: Pair<RectF, Uri>? = null
            for (destination in destinations) {
                val bounds = destination.first
                val intersection = RectF(bounds)
                if (!intersection.intersect(cell)) continue
                val area = intersection.width() * intersection.height()
                val current = selected?.first
                val insideCurrent = current != null && current != bounds && current.contains(bounds)
                val containsCurrent = current != null && current != bounds && bounds.contains(current)
                if (insideCurrent || (!containsCurrent && area > biggest)) {
                    biggest = area
                    selected = destination
                }
            }
            put(selected?.second?.toString() ?: JSONObject.NULL)
        }
    }

    private const val GRID = 6

    private fun linkIntent(context: Context, id: Int, uri: Uri): Intent =
        Intent(Intent.ACTION_VIEW, uri, context, WidgetLinkActivity::class.java).putExtra("widget_id", id)
            .putExtra("widget_token", Preferences(context).string("widget.$id.token", "").ifBlank { null })

    private fun scriptIntent(context: Context, entry: ScriptEntry, id: Int): Intent =
        Intent(Intent.ACTION_VIEW, Automation.link(entry), context, MainActivity::class.java)
            .putExtra("widget_id", id).putExtra("widget_token", Preferences(context).string("widget.$id.token", "").ifBlank { null })
}

class RefreshWidget(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getInt("id", AppWidgetManager.INVALID_APPWIDGET_ID)
        refreshLocks[Math.floorMod(id, refreshLocks.size)].withLock { refresh(id) }
    }

    private suspend fun refresh(id: Int): Result {
        val prefs = Preferences(applicationContext)
        val config = prefs.widget(id) ?: return Result.success()
        val library = Library.get(applicationContext)
        val entry = library.find(config.script)
        val cached = WidgetWork.image(applicationContext, id)
        if (inputData.getBoolean("discardCache", false)) cached.delete()
        if (entry == null || !entry.reviewed) {
            if (entry == null) {
                prefs.deleteWidget(id)
                cached.delete()
                WorkManager.getInstance(applicationContext).cancelUniqueWork("widget.periodic.$id")
            }
            WidgetWork.show(applicationContext, id, applicationContext.getString(R.string.configure_widget))
            return Result.success()
        }
        if (!inputData.getBoolean("force", false) && cached.exists() && prefs.widgetAfter(id) > System.currentTimeMillis()) {
            WidgetWork.show(applicationContext, id, "", entry, prefs.string("widget.$id.url", "").ifBlank { null })
            return Result.success()
        }
        val options = AppWidgetManager.getInstance(applicationContext).getAppWidgetOptions(id)
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 160).coerceIn(90, 448)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 160).coerceIn(90, 390)
        val family = when {
            width >= 390 && height >= 260 -> "extraLarge"
            width >= 230 && height >= 230 -> "large"
            width >= 230 -> "medium"
            else -> "small"
        }
        try {
            val result = Runner.run(applicationContext, entry, JSONObject().put("widgetParameter", config.scriptParameter ?: JSONObject.NULL), family)
            val widget = result.widget ?: error("Call Script.setWidget() to publish a widget")
            val rendering = WidgetRenderer(prefs.dark(applicationContext)).render(widget, width, height)
            currentCoroutineContext().ensureActive()
            val current = library.find(entry.id)
            if (prefs.widget(id) != config || current == null || !current.reviewed ||
                current.source != entry.source || current.permissions != entry.permissions ||
                current.title != entry.title || current.folder != entry.folder
            ) return Result.success()
            cached.parentFile?.mkdirs()
            val atomic = android.util.AtomicFile(cached)
            val stream = atomic.startWrite()
            try {
                check(rendering.bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream))
                atomic.finishWrite(stream)
            } catch (e: Exception) {
                atomic.failWrite(stream)
                throw e
            }
            val after = runCatching { Instant.parse(widget.optString("refreshAfterDate")).toEpochMilli() }.getOrDefault(0)
            val url = widget.optString("url").takeIf { it.isNotBlank() && it != "null" }
            if (prefs.widget(id) != config) {
                return Result.success()
            }
            prefs.writeWidgetResult(id, after, url, WidgetWork.hitGrid(width, height, rendering.links))
            WidgetWork.show(applicationContext, id, "", entry, url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = e.message?.lineSequence()?.firstOrNull()?.removePrefix("Error: ")
                ?.takeIf(String::isNotBlank)?.take(140) ?: applicationContext.getString(R.string.widget_failed)
            WidgetWork.show(applicationContext, id, message, entry, prefs.string("widget.$id.url", "").ifBlank { null })
        }
        return Result.success()
    }

    companion object {
        private val refreshLocks = Array(16) { Mutex() }
    }
}

fun safeExternalUri(url: String): Uri? {
    if (url.length > 4_000) return null
    val uri = Uri.parse(url)
    return when (uri.scheme?.lowercase()) {
        "https", "http" -> uri.takeIf { !it.host.isNullOrBlank() && it.userInfo == null }
        "mailto", "tel" -> uri
        "scriptbench" -> uri.takeIf { it.authority == "run" }
        "scriptable" -> if (uri.host == "run" || uri.path == "/run") {
            Uri.Builder().scheme("scriptbench").authority("run").encodedQuery(uri.encodedQuery).build()
        } else null
        else -> null
    }
}

class WidgetLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra("widget_id", AppWidgetManager.INVALID_APPWIDGET_ID)
        val token = intent.getStringExtra("widget_token")
        val prefs = Preferences(this)
        val uri = intent.dataString?.let(::safeExternalUri)
        val script = prefs.widget(id)?.script?.let { Library.get(this).find(it) }
        if (uri != null && token != null && token == prefs.string("widget.$id.token", "") &&
            script?.let { it.reviewed && it.permits(Capability.External) } == true
        ) {
            val target = if (uri.scheme == "scriptbench") Intent(Intent.ACTION_VIEW, uri, this, MainActivity::class.java)
                else Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
            try { startActivity(target) }
            catch (_: android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(this, R.string.no_link_handler, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }
}
