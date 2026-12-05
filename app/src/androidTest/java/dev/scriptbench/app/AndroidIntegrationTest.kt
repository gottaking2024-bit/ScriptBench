package dev.scriptbench.app

import android.graphics.Color
import android.graphics.RectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.scriptbench.widget.WidgetRenderer
import dev.scriptbench.widget.WidgetLink
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class AndroidIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = Library.get(context)

    @Test fun privateFilesPermissionAndKeychain(): Unit = runBlocking {
        val allowed = library.add(ScriptEntry(title = "Storage integration",
            permissions = Capability.Files.bit or Capability.Secrets.bit))
        val denied = library.add(ScriptEntry(title = "No access"))
        try {
            val source = """
                const fm = FileManager.local();
                const path = fm.joinPath(fm.documentsDirectory(), "hello.txt");
                fm.writeString(path, "Привет");
                const copy = fm.joinPath(fm.documentsDirectory(), "copy.txt");
                fm.copy(path, copy);
                Keychain.set("token", "private-value");
                const key = Keychain.get("token");
                Keychain.remove("token");
                return [fm.readString(copy), fm.fileSize(path), fm.fileExists(copy), key, Keychain.contains("token")];
            """.trimIndent()
            val result = Runner.run(context, allowed.copy(source = source)).returned as org.json.JSONArray
            assertEquals("Привет", result.getString(0))
            assertEquals(12, result.getInt(1))
            assertTrue(result.getBoolean(2))
            assertEquals("private-value", result.getString(3))
            assertFalse(result.getBoolean(4))

            val unprivileged = runCatching { Runner.run(context, denied.copy(source = source)) }.exceptionOrNull()
            assertTrue(unprivileged?.message.orEmpty().contains("Permission required"))

            val traversal = runCatching {
                Runner.run(context, allowed.copy(source = """FileManager.local().readString("/documents/../secrets");"""))
            }.exceptionOrNull()
            assertTrue(traversal?.message.orEmpty().contains("outside the script sandbox"))

            library.update(allowed.id) { it.copy(permissions = 0) }
            val revoked = runCatching { Runner.run(context, allowed.copy(source = source)) }.exceptionOrNull()
            assertTrue(revoked?.message.orEmpty().contains("Permission required"))
        } finally {
            library.remove(allowed.id)
            library.remove(denied.id)
            AndroidHost.clearScriptData(context, allowed.id)
        }
    }

    @Test fun networkDenialIdentifiesPermissionAndAllowsExplicitRetry(): Unit = runBlocking {
        val entry = library.add(ScriptEntry(title = "Network permissions"))
        try {
            val source = """await new Request("http://localhost/").load();"""
            val ungranted = runCatching { Runner.run(context, entry.copy(source = source)) }.exceptionOrNull()
            assertEquals(Capability.Network, Capability.fromDenial(ungranted?.message.orEmpty()))
            library.update(entry.id) { it.copy(permissions = Capability.Network.bit) }
            val granted = runCatching { Runner.run(context, entry.copy(source = source)) }.exceptionOrNull()
            assertNull(Capability.fromDenial(granted?.message.orEmpty()))
            assertTrue(granted?.message.orEmpty().contains("Only HTTPS"))
        } finally {
            library.remove(entry.id)
        }
    }

    @Test fun localHttpsRequestWithTlsAndResponseMetadata(): Unit = runBlocking {
        val cert = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager).build()
        MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory(), false)
            server.start()
            server.enqueue(MockResponse().setResponseCode(201).setHeader("Content-Type", "application/json")
                .setBody("""{"ok":true}"""))
            val result = AndroidHost.request(JSONObject().put("url", server.url("/status").toString())
                .put("method", "POST").put("body", "data").put("headers", JSONObject().put("Accept", "application/json")), client)
            assertEquals(201, result.getJSONObject("response").getInt("statusCode"))
            assertTrue(JSONObject(AndroidHost.decode(result.getString("body")).decodeToString()).getBoolean("ok"))
            val recorded = server.takeRequest()
            assertEquals("data", recorded.body.readUtf8())
            assertEquals("application/json", recorded.getHeader("Accept"))
        }

        val failed = runCatching { AndroidHost.request(JSONObject().put("url", "http://localhost:3000/")) }.exceptionOrNull()
        assertTrue(failed?.message.orEmpty().contains("Only HTTPS"))
    }

    @Test fun renderWidgetFromQuickJsAndRetainClickableBounds(): Unit = runBlocking {
        val entry = library.add(ScriptEntry(title = "Widget integration"))
        try {
            val source = """
                const widget = new ListWidget();
                widget.backgroundColor = new Color("ff0000");
                widget.setPadding(10,10,10,10);
                const row = widget.addStack();
                row.layoutHorizontally();
                const title = row.addText(args.widgetParameter);
                title.url = "https://example.com/watch";
                const canvas = new DrawContext();
                canvas.size = new Size(8, 8);
                canvas.setFillColor(Color.blue());
                canvas.fillRect(new Rect(0,0,8,8));
                row.addImage(canvas.getImage());
                widget.refreshAfterDate = new Date("2031-04-03T02:01:00Z");
                Script.setWidget(widget);
                if (!config.runsInWidget || config.widgetFamily !== "medium") throw new Error("context");
            """.trimIndent()
            val result = Runner.run(context, entry.copy(source = source), JSONObject().put("widgetParameter", "Title"), "medium")
            val widget = requireNotNull(result.widget)
            assertEquals(Instant.parse("2031-04-03T02:01:00Z"), Instant.parse(widget.getString("refreshAfterDate")))
            val rendered = WidgetRenderer(false).render(widget, 300, 160)
            assertEquals(300, rendered.bitmap.width)
            assertEquals(Color.RED, rendered.bitmap.getPixel(180, 90))
            assertEquals(1, rendered.links.size)
            assertEquals("https://example.com/watch", rendered.links[0].url)
            assertTrue(rendered.links[0].rectangle.width() > 5)
        } finally {
            library.remove(entry.id)
        }
    }

    @Test fun notificationUsesAndroidQueueAndRespectsPermission(): Unit = runBlocking {
        org.junit.Assume.assumeTrue(ScriptNotifications.androidPermission(context))
        val denied = library.add(ScriptEntry(title = "Notifications denied"))
        val allowed = library.add(ScriptEntry(title = "Notifications integration", permissions = Capability.Notifications.bit))
        try {
            val source = """
                const notice = new Notification();
                notice.identifier = "integration";
                notice.title = "Verification";
                notice.setTriggerDate(new Date(Date.now() + 60 * 60 * 1000));
                await notice.schedule();
                const entries = await Notification.allPending();
                await Notification.removePending(["integration"]);
                return [entries[0].title, (await Notification.allPending()).length];
            """.trimIndent()
            val unauthorized = runCatching { Runner.run(context, denied.copy(source = source)) }.exceptionOrNull()
            assertTrue(unauthorized?.message.orEmpty().contains("Permission required"))
            val result = Runner.run(context, allowed.copy(source = source)).returned as org.json.JSONArray
            assertEquals("Verification", result.getString(0))
            assertEquals(0, result.getInt(1))
        } finally {
            library.remove(denied.id)
            library.remove(allowed.id)
            ScriptNotifications.removeForDeletedScript(context, allowed.id)
        }
    }

    @Test fun autosaveKeepsNewerSourceAndCurrentPermissions() {
        val script = library.add(ScriptEntry(title = "Autosave", source = "old", updated = 100))
        try {
            library.update(script.id) { it.copy(permissions = Capability.Network.bit, title = "Renamed") }
            library.saveSource(script.copy(source = "newest", updated = 102))
            library.saveSource(script.copy(source = "stale", updated = 101))
            val saved = requireNotNull(library.find(script.id))
            assertEquals("newest", saved.source)
            assertEquals("Renamed", saved.title)
            assertTrue(saved.permits(Capability.Network))
        } finally {
            library.remove(script.id)
        }
    }

    @Test fun nestedWidgetLinkTakesPriorityOverItsParent() {
        val parent = WidgetLink(RectF(0f, 0f, 120f, 120f), "https://example.com/parent")
        val child = WidgetLink(RectF(4f, 4f, 16f, 16f), "https://example.com/child")
        for (links in listOf(listOf(parent, child), listOf(child, parent))) {
            val grid = WidgetWork.hitGrid(120, 120, links)
            assertEquals(child.url, grid.getString(0))
            assertEquals(parent.url, grid.getString(1))
        }
    }

    @Test fun importKeepsPlainJavaScriptAndValidatesScriptableFields() {
        val script = "{source: 'ordinary JavaScript'}"
        assertEquals("Plain" to script, parseScriptImport(script, "Plain.JS"))
        assertEquals("Package" to "return 42;",
            parseScriptImport("""{"name":null,"script":"return 42;"}""", "Package.SCRIPTABLE"))
        assertTrue(runCatching { parseScriptImport("""{"script":42}""", "Bad.scriptable") }.isFailure)
        assertTrue(runCatching { parseScriptImport("<!DOCTYPE html><html>", "Page.js") }.isFailure)
    }

    @Test fun malformedBackupRollsBackPartialRestore() {
        val idsBefore = library.readAll().map(ScriptEntry::id)
        val invalid = """{"format":"scriptbench-library","version":1,"scripts":[{"title":"Partial","source":"return 1;"},{"title":"Invalid"}]}"""
        assertTrue(runCatching { library.restore(invalid) }.isFailure)
        assertEquals(idsBefore, library.readAll().map(ScriptEntry::id))
    }

    @Test fun backupRestoresSourcesButRequiresReview(): Unit {
        val before = library.readAll()
        val original = library.add(ScriptEntry(title = "Example backup", source = "return 42;",
            permissions = Capability.Network.bit, favorite = true))
        try {
            val encoded = JSONObject().put("format", "scriptbench-library").put("version", 1)
                .put("scripts", org.json.JSONArray().put(original.json()))
            assertEquals(1, library.restore(encoded.toString()))
            val copy = library.readAll().single { it.id != original.id && it.id !in before.map(ScriptEntry::id) }
            try {
                assertEquals("return 42;", copy.source)
                assertFalse(copy.reviewed)
                assertEquals(0, copy.permissions)
                assertTrue(copy.favorite)
            } finally { library.remove(copy.id) }
        } finally { library.remove(original.id) }
    }
}
