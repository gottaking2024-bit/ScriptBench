package dev.scriptbench.app

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.concurrent.TimeUnit

object ScriptNotifications {
    private const val AUDIBLE = "scripts.notifications"
    private const val SILENT = "scripts.notifications.silent"
    private val lock = Any()

    fun androidPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun prefs(context: Context, script: String) = context.getSharedPreferences("notifications.$script", Context.MODE_PRIVATE)

    private fun tag(script: String, id: String) = "script.$script.notification.$id"

    fun call(context: Context, entry: ScriptEntry, operation: String, args: JSONArray): Any? = synchronized(lock) {
        val store = prefs(context, entry.id)
        val work = WorkManager.getInstance(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        when (operation) {
            "notification.schedule" -> {
                check(androidPermission(context) && manager.areNotificationsEnabled()) { "Enable ScriptBench notifications in Android Settings" }
                val properties = args.getJSONObject(0)
                val id = properties.getString("identifier").also { require(it.length in 1..160) }
                val instant = if (properties.isNull("nextTriggerDate")) Instant.now()
                    else Instant.parse(properties.getString("nextTriggerDate"))
                val delay = (instant.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(0)
                require(delay <= TimeUnit.DAYS.toMillis(365)) { "Notice must be scheduled within one year" }
                require(store.contains(id) || store.all.size < 30) { "Remove older notifications before scheduling more" }
                val channel = if (properties.optString("sound") in listOf("default", "null", "")) {
                    if (properties.optString("sound") == "default") AUDIBLE else SILENT
                } else error("Only the Android default notification sound is available")
                manager.createNotificationChannel(NotificationChannel(
                    AUDIBLE, context.getString(R.string.script_notifications), NotificationManager.IMPORTANCE_DEFAULT))
                manager.createNotificationChannel(NotificationChannel(
                    SILENT, context.getString(R.string.script_notifications_silent), NotificationManager.IMPORTANCE_LOW))
                check(manager.getNotificationChannel(channel).importance != NotificationManager.IMPORTANCE_NONE) {
                    "This Android notification channel is blocked"
                }
                val stored = JSONObject()
                    .put("identifier", id).put("channel", channel).put("state", "pending")
                    .put("title", properties.optString("title").take(200))
                    .put("subtitle", properties.optString("subtitle").take(200))
                    .put("body", properties.optString("body").take(2000))
                    .put("nextTriggerDate", instant.toString()).put("scriptName", entry.title)
                    .put("sound", properties.opt("sound") ?: JSONObject.NULL)
                    .put("userinfo", properties.optJSONObject("userinfo") ?: JSONObject())
                val url = properties.optString("openURL").takeIf { it.isNotBlank() && it != "null" }
                if (url != null) {
                    require(entry.permits(Capability.External) && safeExternalUri(url) != null) {
                        "Notification.openURL requires external-link permission and a supported URL"
                    }
                    stored.put("openURL", url)
                }
                require(stored.toString().length <= 9_000) { "Notification metadata exceeds 9,000 characters" }
                val request = OneTimeWorkRequestBuilder<ShowScriptNotification>()
                    .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                    .setInputData(workDataOf("script" to entry.id, "notification" to id))
                    .addTag("notification.${entry.id}").build()
                val previous = store.getString(id, null)
                check(store.edit().putString(id, stored.toString()).commit()) { "Could not save notification" }
                try {
                    work.enqueueUniqueWork(tag(entry.id, id), ExistingWorkPolicy.REPLACE, request).result.get()
                } catch (e: Exception) {
                    store.edit().putString(id, previous).commit()
                    throw e
                }
                id
            }
            "notification.pending", "notification.delivered" -> {
                val state = operation.substringAfter('.')
                JSONArray().apply {
                    for ((key, value) in store.all) {
                        val item = runCatching { JSONObject(value as String) }.getOrNull() ?: continue
                        if (item.optString("state") != state) continue
                        if (state == "delivered" && manager.activeNotifications.none { it.tag == tag(entry.id, key) }) {
                            store.edit().remove(key).apply()
                            continue
                        }
                        item.remove("state")
                        item.remove("channel")
                        put(item)
                    }
                }
            }
            "notification.remove" -> {
                val status = args.optString(0)
                val ids = args.optJSONArray(1)
                val selected = if (ids == null) null else (0 until ids.length()).map(ids::getString).toSet()
                for ((key, value) in store.all) {
                    if (selected != null && key !in selected) continue
                    val item = JSONObject(value as String)
                    if (status != "any" && status != item.optString("state")) continue
                    work.cancelUniqueWork(tag(entry.id, key))
                    manager.cancel(tag(entry.id, key), 0)
                    store.edit().remove(key).apply()
                }
                null
            }
            else -> error("Unsupported notification operation: $operation")
        }
    }

    fun deliver(context: Context, scriptId: String, id: String) = synchronized(lock) {
        val entry = Library.get(context).find(scriptId)
        val store = prefs(context, scriptId)
        val raw = store.getString(id, null) ?: return@synchronized
        if (entry == null || !entry.reviewed || !entry.permits(Capability.Notifications) || !androidPermission(context)) {
            store.edit().remove(id).apply()
            return@synchronized
        }
        val record = JSONObject(raw)
        if (record.optString("state") != "pending") return@synchronized
        if (Instant.parse(record.getString("nextTriggerDate")).toEpochMilli() > System.currentTimeMillis() + 200) return@synchronized
        val tap = Intent(context, ScriptNotificationActivity::class.java)
            .setData(Uri.Builder().scheme("scriptbench-notification").authority(scriptId).appendPath(id).build())
        val pending = PendingIntent.getActivity(context, 0, tap, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val manager = context.getSystemService(NotificationManager::class.java)
        val notice = Notification.Builder(context, record.getString("channel"))
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(record.getString("title").ifBlank { entry.title })
            .setSubText(record.getString("subtitle").ifBlank { null })
            .setContentText(record.getString("body"))
            .setStyle(Notification.BigTextStyle().bigText(record.getString("body")))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        manager.notify(tag(scriptId, id), 0, notice)
        store.edit().putString(id, record.put("state", "delivered").put("deliveryDate", Instant.now().toString()).toString()).apply()
    }

    fun open(context: Context, scriptId: String, notificationId: String): Intent? = synchronized(lock) {
        val entry = Library.get(context).find(scriptId)?.takeIf { it.reviewed && it.permits(Capability.Notifications) }
            ?: return@synchronized null
        val stored = prefs(context, scriptId).getString(notificationId, null)?.let(::JSONObject) ?: return@synchronized null
        val link = stored.optString("openURL").takeIf { entry.permits(Capability.External) }?.let(::safeExternalUri)
        when {
            link == null -> Intent(Intent.ACTION_VIEW, Automation.link(entry).buildUpon().appendQueryParameter("view", "editor").build(),
                context, MainActivity::class.java)
            link.scheme == "scriptbench" -> Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java)
            else -> Intent(Intent.ACTION_VIEW, link).addCategory(Intent.CATEGORY_BROWSABLE)
        }
    }

    fun removeForDeletedScript(context: Context, id: String) = synchronized(lock) {
        val manager = context.getSystemService(NotificationManager::class.java)
        for (notice in prefs(context, id).all.keys) manager.cancel(tag(id, notice), 0)
        WorkManager.getInstance(context).cancelAllWorkByTag("notification.$id")
        context.deleteSharedPreferences("notifications.$id")
    }
}

class ShowScriptNotification(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val script = inputData.getString("script") ?: return@withContext Result.failure()
        val id = inputData.getString("notification") ?: return@withContext Result.failure()
        ScriptNotifications.deliver(applicationContext, script, id)
        Result.success()
    }
}

class ScriptNotificationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val script = intent.data?.authority
        val id = intent.data?.lastPathSegment
        if (script != null && id != null) ScriptNotifications.open(this, script, id)?.let { target ->
            try { startActivity(target) }
            catch (_: android.content.ActivityNotFoundException) {
                android.widget.Toast.makeText(this, R.string.no_link_handler, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }
}
