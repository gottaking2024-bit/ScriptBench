package dev.scriptbench.runtime

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.TimeSource

data class ScriptInput(
    val name: String,
    val source: String,
    val modules: Map<String, String> = emptyMap(),
    val arguments: JSONObject = JSONObject(),
    val family: String? = null,
    val inWidget: Boolean = false,
    val inApp: Boolean = true,
    val dark: Boolean = false,
    val seconds: Int = 15,
    val memoryMiB: Int = 32,
    val moduleDirectory: String = ""
)

data class ScriptResult(
    val widget: JSONObject?,
    val previewFamily: String?,
    val output: Any?,
    val returned: Any? = null
)

class ScriptFailure(message: String) : Exception(message)

interface ScriptHost {
    fun call(operation: String, parameters: JSONArray): Any?
    suspend fun callAsync(operation: String, parameters: JSONArray): Any? = call(operation, parameters)
}

class QuickEngine(context: Context) {
    private val app = context.applicationContext

    suspend fun run(
        input: ScriptInput,
        host: ScriptHost,
        log: (String, String) -> Unit = { _, _ -> }
    ): ScriptResult = withContext(Dispatchers.IO) {
        coroutineScope<ScriptResult> {
            require(input.source.toByteArray().size <= 512_000) { "Script exceeds 512 KB" }
            val scope = this
            val job = currentCoroutineContext()[Job]!!
            val timer = TimeSource.Monotonic.markNow()
            val timeout = input.seconds.coerceIn(1, 120)
            val replies = ConcurrentLinkedQueue<JSONArray>()
            val inflight = AtomicInteger()
            val total = AtomicInteger()
            val modules = input.modules
            val scriptPath = cleanModulePath(input.moduleDirectory + "/script.js") ?: "script.js"
            val source = input.source.replace(Regex("^#![^\\n]*"), "")
            val nativeHost = object : NativeCallbacks {
                override fun isStopped(): Boolean =
                    !job.isActive || timer.elapsedNow().inWholeMilliseconds >= timeout * 1000L

                override fun invokeNative(operation: ByteArray, payload: ByteArray): ByteArray {
                    if (isStopped()) return error("Execution interrupted").toByteArray()
                    val op = operation.decodeToString()
                    val raw = payload.decodeToString()
                    return try {
                        if (op == "module.es") {
                            val source = moduleSource(modules, raw)
                            return (if (source == null) "1" else "0$source").toByteArray()
                        }
                        val args = JSONArray(raw)
                        val response = when (op) {
                            "module.legacy" -> {
                                val name = args.getString(0)
                                JSONArray().put(moduleKey(modules, name)).put(
                                    moduleSource(modules, name) ?: throw ScriptFailure("Module unavailable or not approved: $name")
                                )
                            }
                            "console" -> {
                                if (total.incrementAndGet() <= 2_000) log(args.getString(0), args.getString(1).take(4_000))
                                null
                            }
                            "async" -> {
                                val id = args.getInt(0)
                                val method = args.getString(1)
                                require(total.incrementAndGet() <= 2_000) { "Native operation limit exceeded" }
                                if (inflight.incrementAndGet() > 8) {
                                    inflight.decrementAndGet()
                                    throw ScriptFailure("Too many concurrent operations")
                                }
                                scope.launch {
                                    try {
                                        val value = host.callAsync(method, args.getJSONArray(2))
                                        replies.add(JSONArray().put(id).put(true).put(value ?: JSONObject.NULL))
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        replies.add(JSONArray().put(id).put(false).put(e.message ?: "Native operation failed"))
                                    } finally {
                                        inflight.decrementAndGet()
                                    }
                                }
                                null
                            }
                            else -> {
                                require(total.incrementAndGet() <= 2_000) { "Native operation limit exceeded" }
                                host.call(op, args)
                            }
                        }
                        JSONObject().put("value", response ?: JSONObject.NULL).toString().toByteArray()
                    } catch (e: Exception) {
                        error(e.message ?: "Native operation failed").toByteArray()
                    }
                }
            }
            val handle = create(nativeHost, input.memoryMiB.coerceIn(8, 96) * 1024L * 1024L)
            check(handle != 0L) { "QuickJS could not allocate a context" }
            fun evaluate(code: String, file: String, module: Boolean = false): String {
                val result = eval(handle, code.toByteArray(), file, module).decodeToString()
                if (nativeHost.isStopped()) {
                    if (!job.isActive) throw CancellationException("Script stopped")
                    throw ScriptFailure("Execution timed out after $timeout seconds")
                }
                if (!result.startsWith("0")) throw ScriptFailure(result.drop(1))
                return result.drop(1)
            }
            try {
                val options = JSONObject()
                    .put("name", input.name)
                    .put("filename", scriptPath)
                    .put("arguments", input.arguments)
                    .put("family", input.family ?: JSONObject.NULL)
                    .put("inWidget", input.inWidget)
                    .put("inApp", input.inApp)
                    .put("dark", input.dark)
                val assets = listOf("bootstrap.js", "values.js", "widgets.js", "host-api.js")
                for (file in assets) {
                    evaluate(app.assets.open("scriptable/$file").bufferedReader().use { it.readText() }, file)
                }
                evaluate("__bench.configure($options)", "bridge")
                try {
                    evaluate("__bench.watch((async () => {$source\n})())", scriptPath)
                } catch (original: ScriptFailure) {
                    if (!original.message.orEmpty().startsWith("SyntaxError:")) throw original
                    try {
                        evaluate(source, scriptPath, true)
                    } catch (moduleError: ScriptFailure) {
                        if (moduleError.message.orEmpty().startsWith("SyntaxError:")) throw original
                        throw moduleError
                    }
                    evaluate("__bench.watch(__modulePromise)", "bridge")
                }
                while (true) {
                    val batch = JSONArray()
                    while (batch.length() < 8) batch.put(replies.poll() ?: break)
                    val state = evaluate("__bench.pump($batch)", "bridge")
                    if (state.isNotEmpty()) {
                        val result = JSONObject(state)
                        if (result.has("error")) throw ScriptFailure(result.getString("error"))
                        return@coroutineScope ScriptResult(
                            result.optJSONObject("widget"),
                            result.optString("preview").takeIf { it.isNotEmpty() },
                            result.opt("output").takeUnless { it == JSONObject.NULL },
                            result.opt("returned").takeUnless { it == JSONObject.NULL }
                        )
                    }
                    Thread.sleep(12)
                }
                @Suppress("UNREACHABLE_CODE")
                kotlin.error("Unreachable")
            } finally {
                close(handle)
                scope.coroutineContext[Job]?.children?.forEach { it.cancel() }
            }
        }
    }

    private fun error(message: String) = JSONObject().put("error", message).toString()

    private fun cleanModulePath(name: String): String? {
        if (name.isBlank() || name.length > 200 || ':' in name || '\\' in name ||
            name.any { it.isISOControl() }
        ) return null
        val parts = ArrayDeque<String>()
        for (part in name.split('/')) {
            when {
                part.isEmpty() || part == "." -> Unit
                part == ".." -> if (parts.isEmpty()) return null else parts.removeLast()
                else -> parts.addLast(part)
            }
        }
        return parts.joinToString("/").takeIf(String::isNotEmpty)
    }

    private fun moduleKey(modules: Map<String, String>, name: String): String? {
        val safe = cleanModulePath(name) ?: return null
        return listOf(safe, "$safe.js", "$safe/index.js").firstOrNull(modules::containsKey)
    }

    private fun moduleSource(modules: Map<String, String>, name: String): String? =
        moduleKey(modules, name)?.let(modules::get)

    private external fun create(host: NativeCallbacks, memory: Long): Long
    private external fun eval(handle: Long, code: ByteArray, name: String, detectModule: Boolean): ByteArray
    private external fun close(handle: Long)

    private interface NativeCallbacks {
        fun isStopped(): Boolean
        fun invokeNative(operation: ByteArray, payload: ByteArray): ByteArray
    }

    companion object {
        init { System.loadLibrary("scriptbench") }
    }
}
