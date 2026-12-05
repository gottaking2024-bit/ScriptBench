package dev.scriptbench.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.icu.text.RelativeDateTimeFormatter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import android.util.Xml
import dev.scriptbench.runtime.ScriptHost
import dev.scriptbench.widget.WidgetRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.security.KeyStore
import java.text.DateFormat
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

interface ScriptUi {
    fun open(url: String)
    fun share(items: JSONArray)
    fun clipboardGet(): String?
    fun clipboardPut(value: String)
    suspend fun alert(spec: JSONObject): JSONObject
    suspend fun browser(url: String)
}

class AndroidHost(
    private val context: Context,
    private val script: ScriptEntry,
    private val dark: Boolean,
    private val ui: ScriptUi? = null
) : ScriptHost {
    private fun requireCapability(capability: Capability) {
        check(Library.get(context).find(script.id)?.permits(capability) == true) {
            capability.denialMessage
        }
    }

    private fun foreground(): ScriptUi = ui ?: error("This API requires a foreground run")

    override suspend fun callAsync(operation: String, parameters: JSONArray): Any? = when (operation) {
        "http" -> {
            requireCapability(Capability.Network)
            request(parameters.getJSONObject(0))
        }
        "notification.schedule", "notification.pending", "notification.delivered", "notification.remove" -> {
            requireCapability(Capability.Notifications)
            val latest = Library.get(context).find(script.id) ?: error("Script removed")
            ScriptNotifications.call(context, latest, operation, parameters)
        }
        "ui.alert" -> withContext(Dispatchers.Main) { foreground().alert(parameters.getJSONObject(0)) }
        "ui.browser" -> {
            requireCapability(Capability.External)
            withContext(Dispatchers.Main) { foreground().browser(parameters.getString(0)) }
        }
        "ui.share" -> {
            requireCapability(Capability.External)
            withContext(Dispatchers.Main) { foreground().share(parameters.getJSONArray(0)) }
        }
        else -> error("Unsupported asynchronous API: $operation")
    }

    override fun call(operation: String, parameters: JSONArray): Any? = when {
        operation.startsWith("files.") -> { requireCapability(Capability.Files); files(operation, parameters) }
        operation.startsWith("secrets.") -> { requireCapability(Capability.Secrets); secrets(operation, parameters) }
        operation.startsWith("date.") -> dates(operation, parameters)
        operation == "device" -> device(parameters.getString(0))
        operation == "uuid" -> UUID.randomUUID().toString()
        operation == "data.encode" -> encode(parameters.getString(0).toByteArray())
        operation == "data.decode" -> runCatching {
            val encoding = parameters.optString(1, "UTF-8")
            java.nio.charset.Charset.forName(encoding).newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(decode(parameters.getString(0)))).toString()
        }.getOrNull()
        operation == "data.validate" -> runCatching { encode(decode(parameters.getString(0))) }.getOrNull()
        operation == "data.fromBytes" -> {
            val array = parameters.getJSONArray(0)
            require(array.length() <= 500_000) { "Byte array too large" }
            encode(ByteArray(array.length()) { array.getInt(it).also { b -> require(b in 0..255) }.toByte() })
        }
        operation == "data.bytes" -> {
            val data = decode(parameters.getString(0))
            require(data.size <= 500_000) { "Byte array too large" }
            JSONArray().apply { data.forEach { put(it.toInt() and 255) } }
        }
        operation == "image.size" -> {
            val bytes = decode(parameters.getString(0))
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth < 1 || options.outHeight < 1) null
            else JSONObject().put("width", options.outWidth).put("height", options.outHeight)
        }
        operation == "image.encode" -> {
            val bitmap = WidgetRenderer(dark).imageBitmap(parameters.getJSONObject(0)) ?: error("Invalid image")
            val output = ByteArrayOutputStream()
            val format = if (parameters.optString(1) == "jpeg") Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
            check(bitmap.compress(format, 100, output)) { "Android could not compress the image" }
            encode(output.toByteArray().also { require(it.size <= MAX_BYTES) { "Image exceeds storage limit" } })
        }
        operation == "xml" -> xml(parameters.getString(0))
        operation == "clipboard.read" -> {
            requireCapability(Capability.Clipboard)
            foreground().clipboardGet()
        }
        operation == "clipboard.write" -> {
            requireCapability(Capability.Clipboard)
            foreground().clipboardPut(parameters.getString(0).take(100_000))
        }
        operation == "ui.open" -> {
            requireCapability(Capability.External)
            foreground().open(parameters.getString(0))
        }
        else -> error("Unsupported native API: $operation")
    }

    private fun files(operation: String, args: JSONArray): Any? = synchronized(fileLock) {
        val home = File(context.filesDir, "script-files/${script.id}")
        val disk = File(home, "disk")
        val cache = File(context.cacheDir, "script-files/${script.id}")
        val roots = mapOf("documents" to File(disk, "documents"), "library" to File(disk, "library"),
            "cache" to File(cache, "cache"), "tmp" to File(cache, "tmp"))
        fun resolve(path: String): File {
            require(path.length <= 1_024 && path.startsWith('/')) { "Expected a script-local absolute path" }
            val parts = path.split('/').filter(String::isNotEmpty)
            val root = roots[parts.firstOrNull()] ?: error("Path is outside the script sandbox")
            require(parts.drop(1).none { it == ".." || it == "." || '\\' in it || '\u0000' in it }) {
                "Path is outside the script sandbox"
            }
            root.mkdirs()
            val resolved = parts.drop(1).fold(root) { parent, segment -> File(parent, segment) }.canonicalFile
            require(resolved == root.canonicalFile || resolved.path.startsWith(root.canonicalPath + "/")) {
                "Path is outside the script sandbox"
            }
            return resolved
        }
        fun checkQuota(extra: Long) {
            val size = listOf(disk, cache).sumOf { tree ->
                tree.walkTopDown().filter(File::isFile).sumOf(File::length)
            }
            require(size + extra <= 16_000_000) { "Script storage exceeds 16 MB" }
        }
        fun writable(file: File) {
            require(file !in roots.values.map(File::getCanonicalFile)) { "Cannot modify a sandbox root" }
        }
        val item = resolve(args.getString(0))
        when (operation) {
            "files.exists" -> item.exists()
            "files.directory" -> item.isDirectory
            "files.list" -> JSONArray(item.list()?.sorted() ?: error("Directory does not exist"))
            "files.size" -> if (item.isFile) item.length() else null
            "files.modified" -> if (item.exists()) item.lastModified() else null
            "files.created" -> if (item.exists()) Files.readAttributes(item.toPath(), BasicFileAttributes::class.java).creationTime().toMillis() else null
            "files.read" -> if (item.isFile) { require(item.length() <= MAX_BYTES); encode(item.readBytes()) } else null
            "files.write" -> {
                writable(item)
                require(item.parentFile?.isDirectory == true) { "Parent directory does not exist" }
                val bytes = decode(args.getString(1))
                checkQuota(bytes.size - item.length())
                val atomic = AtomicFile(item)
                val stream = atomic.startWrite()
                try { stream.write(bytes); atomic.finishWrite(stream) } catch (e: Exception) { atomic.failWrite(stream); throw e }
                null
            }
            "files.mkdir" -> {
                if (!item.isDirectory) {
                    check(if (args.optBoolean(1)) item.mkdirs() else item.mkdir()) { "Could not create directory" }
                }
                null
            }
            "files.remove" -> { writable(item); check(item.exists() && item.deleteRecursively()) { "Could not remove path" }; null }
            "files.copy", "files.move" -> {
                val destination = resolve(args.getString(1))
                writable(item); writable(destination)
                require(item.exists() && !destination.exists() && destination.parentFile?.isDirectory == true) { "Invalid source or destination" }
                require(!destination.path.startsWith(item.path + "/")) { "Destination is inside source" }
                if (operation == "files.move") {
                    Files.move(item.toPath(), destination.toPath())
                } else {
                    checkQuota(item.walkTopDown().filter(File::isFile).sumOf(File::length))
                    try {
                        check(item.copyRecursively(destination)) { "Copy failed" }
                    } catch (e: Exception) {
                        destination.deleteRecursively()
                        throw e
                    }
                }
                null
            }
            else -> error("Unsupported file operation: $operation")
        }
    }

    private fun secrets(operation: String, args: JSONArray): Any? = synchronized(fileLock) {
        val prefs = context.getSharedPreferences("private-secrets", Context.MODE_PRIVATE)
        val key = "${script.id}:${args.getString(0).also { require(it.length in 1..160) }}"
        when (operation) {
            "secrets.contains" -> prefs.contains(key)
            "secrets.get" -> {
                val value = decode(prefs.getString(key, null) ?: error("Secret not found"))
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, value, 0, 12))
                cipher.updateAAD(key.toByteArray())
                cipher.doFinal(value, 12, value.size - 12).decodeToString()
            }
            "secrets.set" -> {
                val value = args.getString(1).toByteArray()
                require(value.size <= 32_000) { "Secret exceeds 32 KB" }
                require(prefs.contains(key) || prefs.all.keys.count { it.startsWith("${script.id}:") } < 64) { "Too many secrets" }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secretKey())
                cipher.updateAAD(key.toByteArray())
                check(prefs.edit().putString(key, encode(cipher.iv + cipher.doFinal(value))).commit())
                null
            }
            "secrets.remove" -> { check(prefs.edit().remove(key).commit()); null }
            else -> error("Unsupported Keychain operation: $operation")
        }
    }

    private fun secretKey(): SecretKey {
        val alias = "scriptbench.master"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    private fun device(field: String): Any = when (field) {
        "name" -> Settings.Global.getString(context.contentResolver, "device_name") ?: Build.MODEL
        "model" -> Build.MODEL
        "version" -> Build.VERSION.RELEASE
        "languages" -> JSONArray().apply {
            val locales = context.resources.configuration.locales
            for (index in 0 until locales.size()) put(locales[index].toLanguageTag())
        }
        "tablet" -> context.resources.configuration.smallestScreenWidthDp >= 600
        "portrait" -> context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        "scale" -> context.resources.displayMetrics.density
        "pixels" -> context.resources.displayMetrics.let { JSONArray().put(it.widthPixels).put(it.heightPixels) }
        "lowPower" -> context.getSystemService(PowerManager::class.java).isPowerSaveMode
        "volume" -> context.getSystemService(android.media.AudioManager::class.java).let { audio ->
            val stream = android.media.AudioManager.STREAM_MUSIC
            audio.getStreamVolume(stream).toDouble() / audio.getStreamMaxVolume(stream).coerceAtLeast(1)
        }
        "brightness" -> Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255.0
        "battery" -> context.getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).let { if (it in 0..100) it / 100.0 else -1 }
        "charging", "charged", "discharging" -> {
            val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            status == when (field) {
                "charging" -> BatteryManager.BATTERY_STATUS_CHARGING
                "charged" -> BatteryManager.BATTERY_STATUS_FULL
                else -> BatteryManager.BATTERY_STATUS_DISCHARGING
            }
        }
        else -> error("Unsupported device property: $field")
    }

    private fun dates(operation: String, args: JSONArray): Any? {
        if (operation == "date.relative") {
            val seconds = args.getDouble(0)
            val style = when (args.optString(2)) {
                "short" -> RelativeDateTimeFormatter.Style.SHORT
                "narrow" -> RelativeDateTimeFormatter.Style.NARROW
                else -> RelativeDateTimeFormatter.Style.LONG
            }
            val formatter = RelativeDateTimeFormatter.getInstance(android.icu.util.ULocale.forLocale(locale(args.optString(1))), null, style,
                android.icu.text.DisplayContext.CAPITALIZATION_NONE)
            val (divisor, unit) = when {
                abs(seconds) >= 86400 * 365 -> 86400 * 365 to RelativeDateTimeFormatter.RelativeDateTimeUnit.YEAR
                abs(seconds) >= 86400 * 30 -> 86400 * 30 to RelativeDateTimeFormatter.RelativeDateTimeUnit.MONTH
                abs(seconds) >= 86400 -> 86400 to RelativeDateTimeFormatter.RelativeDateTimeUnit.DAY
                abs(seconds) >= 3600 -> 3600 to RelativeDateTimeFormatter.RelativeDateTimeUnit.HOUR
                abs(seconds) >= 60 -> 60 to RelativeDateTimeFormatter.RelativeDateTimeUnit.MINUTE
                else -> 1 to RelativeDateTimeFormatter.RelativeDateTimeUnit.SECOND
            }
            val count = (seconds / divisor).toLong().toDouble()
            return if (args.optBoolean(3)) formatter.format(count, unit) else formatter.formatNumeric(count, unit)
        }
        val options = args.getJSONObject(0)
        val locale = locale(options.optString("locale"))
        val date = options.optString("date")
        val time = options.optString("time")
        val pattern = options.optString("pattern")
        val formatter = when {
            pattern.isNotEmpty() -> SimpleDateFormat(pattern, locale)
            date.isNotEmpty() && time.isNotEmpty() -> DateFormat.getDateTimeInstance(style(date), style(time), locale)
            date.isNotEmpty() -> DateFormat.getDateInstance(style(date), locale)
            time.isNotEmpty() -> DateFormat.getTimeInstance(style(time), locale)
            else -> return if (operation == "date.format") "" else null
        }
        val zone = options.optString("zone")
        if (zone.isNotEmpty()) formatter.timeZone = TimeZone.getTimeZone(zone)
        formatter.isLenient = false
        if (operation == "date.format") return formatter.format(Date(args.getLong(1)))
        val text = args.getString(1)
        val position = ParsePosition(0)
        return formatter.parse(text, position)?.time?.takeIf { position.index == text.length }
    }

    private fun xml(source: String): JSONArray {
        require(source.length <= 500_000 && !source.contains("<!DOCTYPE", ignoreCase = true)) { "XML is too large or contains a DTD" }
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(source))
        return JSONArray().apply {
            put(JSONArray().put("didStartDocument"))
            var event = parser.next()
            while (event != XmlPullParser.END_DOCUMENT) {
                require(length() < 12_000) { "XML event limit exceeded" }
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val attrs = JSONObject()
                        for (index in 0 until parser.attributeCount) attrs.put(parser.getAttributeName(index), parser.getAttributeValue(index))
                        put(JSONArray().put("didStartElement").put(parser.name).put(attrs))
                    }
                    XmlPullParser.END_TAG -> put(JSONArray().put("didEndElement").put(parser.name))
                    XmlPullParser.TEXT -> put(JSONArray().put("foundCharacters").put(parser.text))
                }
                event = parser.next()
            }
            put(JSONArray().put("didEndDocument"))
        }
    }

    companion object {
        private const val MAX_BYTES = 2_000_000
        private val fileLock = Any()
        private val client = OkHttpClient.Builder().followSslRedirects(false).followRedirects(false).build()

        fun clearScriptData(context: Context, id: String) = synchronized(fileLock) {
            File(context.filesDir, "script-files/$id").deleteRecursively()
            File(context.cacheDir, "script-files/$id").deleteRecursively()
            val secrets = context.getSharedPreferences("private-secrets", Context.MODE_PRIVATE)
            val edit = secrets.edit()
            secrets.all.keys.filter { it.startsWith("$id:") }.forEach { edit.remove(it) }
            edit.apply()
        }

        internal suspend fun request(spec: JSONObject, baseClient: OkHttpClient = client): JSONObject {
            val url = spec.getString("url").toHttpUrlOrNull() ?: error("Expected an HTTPS URL")
            require(url.isHttps && url.username.isEmpty() && url.password.isEmpty()) { "Only HTTPS URLs without embedded credentials are allowed" }
            val builder = Request.Builder().url(url)
            val headers = spec.optJSONObject("headers") ?: JSONObject()
            require(headers.length() <= 60) { "Too many HTTP headers" }
            for (key in headers.keys()) {
                require(!key.equals("Host", true) && !key.equals("Content-Length", true)) { "Restricted HTTP header: $key" }
                builder.header(key, headers.getString(key).also { require(it.length <= 8_192) })
            }
            val method = spec.optString("method", "GET").uppercase(Locale.ROOT)
            val body = when (val input = spec.opt("body")) {
                null, JSONObject.NULL -> if (method in listOf("POST", "PUT", "PATCH", "PROPPATCH", "REPORT")) ByteArray(0) else null
                is JSONObject -> decode(input.getString("base64"))
                is String -> input.toByteArray().also { require(it.size <= MAX_BYTES) }
                else -> error("Expected a text or Data body")
            }
            builder.method(method, body?.toRequestBody(headers.optString("Content-Type").toMediaTypeOrNull()))
            val timeout = spec.optDouble("timeout", 30.0).coerceIn(1.0, 60.0)
            val requestClient = baseClient.newBuilder().followRedirects(false).followSslRedirects(false).callTimeout((timeout * 1000).toLong(), TimeUnit.MILLISECONDS).build()
            return suspendCancellableCoroutine { continuation ->
                val call = requestClient.newCall(builder.build())
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        continuation.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        try {
                            response.use {
                                val bodyStream = response.body
                                require((bodyStream?.contentLength() ?: 0) <= MAX_BYTES) { "HTTP response exceeds 2 MB" }
                                val stream = bodyStream?.byteStream()
                                val output = ByteArrayOutputStream()
                                if (stream != null) {
                                    val buffer = ByteArray(8192)
                                    while (true) {
                                        val count = stream.read(buffer)
                                        if (count < 0) break
                                        require(output.size() + count <= MAX_BYTES) { "HTTP response exceeds 2 MB" }
                                        output.write(buffer, 0, count)
                                    }
                                }
                                val responseHeaders = JSONObject()
                                response.headers.names().forEach { name -> responseHeaders.put(name.lowercase(Locale.ROOT), response.headers.values(name).joinToString(", ")) }
                                val info = JSONObject().put("url", response.request.url.toString())
                                    .put("statusCode", response.code).put("headers", responseHeaders)
                                    .put("mimeType", bodyStream?.contentType()?.let { type -> "${type.type}/${type.subtype}" })
                                    .put("textEncodingName", bodyStream?.contentType()?.charset()?.name())
                                continuation.resume(JSONObject().put("response", info).put("body", encode(output.toByteArray())))
                            }
                        } catch (e: Exception) {
                            continuation.resumeWithException(e)
                        }
                    }
                })
            }
        }

        fun encode(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
        fun decode(base64: String): ByteArray {
            require(base64.length <= 2_700_000) { "Data exceeds 2 MB" }
            return Base64.decode(base64, Base64.DEFAULT).also { require(it.size <= MAX_BYTES) }
        }
        private fun locale(tag: String): Locale = if (tag.isBlank()) Locale.getDefault() else Locale.forLanguageTag(tag.replace('_', '-'))
        private fun style(name: String): Int = when (name) {
            "short" -> DateFormat.SHORT
            "long" -> DateFormat.LONG
            "full" -> DateFormat.FULL
            else -> DateFormat.MEDIUM
        }
    }
}
