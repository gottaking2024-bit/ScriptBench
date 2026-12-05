package dev.scriptbench.runtime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickEngineTest {
    private val engine = QuickEngine(InstrumentationRegistry.getInstrumentation().targetContext)
    private val noHost = object : ScriptHost {
        override fun call(operation: String, parameters: JSONArray): Nothing = error(operation)
    }

    @Test fun modulesAndUnicode(): Unit = runBlocking {
        val modules = mapOf("math.js" to "export const double = n => n * 2;", "common.js" to "module.exports = 'Привет 🌙';")
        val result = engine.run(ScriptInput(
            "Module", """
            import { double } from "./math.js";
            const text = importModule("common");
            const n = await Promise.resolve(double(21));
            Script.setShortcutOutput(text + " " + n);
            """.trimIndent(),
            modules
        ), noHost)
        assertEquals("Привет 🌙 42", result.output)
        val isolated = engine.run(ScriptInput("Isolated", "return typeof double;"), noHost)
        assertEquals("undefined", isolated.returned)
    }

    @Test fun timerAndAsyncCalls(): Unit = runBlocking {
        val host = object : ScriptHost {
            override fun call(operation: String, parameters: JSONArray): Nothing = error(operation)
            override suspend fun callAsync(operation: String, parameters: JSONArray): Any {
                assertEquals("http", operation)
                delay(20)
                return org.json.JSONObject().put("body", "NDI=").put("response", org.json.JSONObject().put("statusCode", 202))
            }
        }
        val script = """
            const request = new Request("https://example.test");
            const data = await request.load();
            await new Promise(resolve => Timer.schedule(5, false, resolve));
            console.warn("request complete", request.response.statusCode);
            return data.toBase64String();
        """.trimIndent()
        val messages = mutableListOf<String>()
        val result = engine.run(ScriptInput("Async", script), host) { level, text -> messages += "$level $text" }
        assertEquals("NDI=", result.returned)
        assertEquals(listOf("warn request complete 202"), messages)
    }

    @Test fun reportsLineAndStopsInfiniteScripts(): Unit = runBlocking {
        val failed = runCatching { engine.run(ScriptInput("Error", "\n\nthrow new Error('test');"), noHost) }.exceptionOrNull()
        assertTrue(failed?.message.orEmpty().contains("script.js:3"))
        val timed = runCatching { engine.run(ScriptInput("Loop", "while (true) {}", seconds = 1), noHost) }.exceptionOrNull()
        assertTrue(timed?.message.orEmpty().contains("timed out"))
        val memory = runCatching {
            engine.run(ScriptInput("Memory", "return new ArrayBuffer(16 * 1024 * 1024);", memoryMiB = 8), noHost)
        }.exceptionOrNull()
        assertTrue(memory?.message.orEmpty().contains("memory", ignoreCase = true))
    }

    @Test fun cancellationReachesAsyncHost(): Unit = runBlocking {
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val canceled = kotlinx.coroutines.CompletableDeferred<Unit>()
        val host = object : ScriptHost {
            override fun call(operation: String, parameters: JSONArray): Nothing = error(operation)
            override suspend fun callAsync(operation: String, parameters: JSONArray): Any =
                suspendCancellableCoroutine { continuation ->
                    started.complete(Unit)
                    continuation.invokeOnCancellation { canceled.complete(Unit) }
                }
        }
        val execution = async { engine.run(ScriptInput("Async", """await new Request("https://example.test").load();"""), host) }
        kotlinx.coroutines.withTimeout(4_000) {
            started.await()
            execution.cancel()
            canceled.await()
        }
        assertTrue(execution.isCancelled)
    }
}
