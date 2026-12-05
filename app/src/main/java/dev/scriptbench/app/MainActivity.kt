package dev.scriptbench.app

import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume

class MainActivity : ComponentActivity(), ScriptUi {
    private val model by viewModels<StudioModel>()
    private val incoming = MutableStateFlow<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) incoming.value = intent
        setContent { StudioApp(model, this, incoming) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incoming.value = intent
    }

    override fun onStop() {
        model.flush()
        super.onStop()
    }

    override fun onDestroy() {
        model.stop()
        super.onDestroy()
    }

    override fun open(url: String) {
        val uri = safeExternalUri(url) ?: error("Unsupported URL scheme")
        val intent = if (uri.scheme == "scriptbench") Intent(Intent.ACTION_VIEW, uri, this, MainActivity::class.java)
            else Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        startActivity(intent)
    }

    override fun share(items: JSONArray) {
        val text = (0 until items.length()).joinToString("\n") { items.getString(it) }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    override fun clipboardGet(): String? = getSystemService(ClipboardManager::class.java)
        .primaryClip?.let { if (it.itemCount > 0) it.getItemAt(0).text?.toString() else null }

    override fun clipboardPut(value: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ScriptBench", value))
    }

    override suspend fun alert(spec: JSONObject): JSONObject = suspendCancellableCoroutine { continuation ->
        val fields = spec.optJSONArray("fields") ?: JSONArray()
        val actions = spec.optJSONArray("actions") ?: JSONArray()
        val container = LinearLayout(this).also {
            it.orientation = LinearLayout.VERTICAL
            val space = (20 * resources.displayMetrics.density).toInt()
            it.setPadding(space, 0, space, space / 2)
        }
        val editors = List(fields.length().coerceAtMost(12)) { index ->
            val field = fields.getJSONObject(index)
            EditText(this).apply {
                hint = field.optString("placeholder")
                inputType = if (field.optBoolean("isSecure")) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                } else when (field.optString("keyboard")) {
                    "decimal" -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
                    "digits" -> InputType.TYPE_CLASS_NUMBER
                    "email" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                    "phone" -> InputType.TYPE_CLASS_PHONE
                    "uri" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                    else -> InputType.TYPE_CLASS_TEXT
                }
                gravity = when (field.optString("alignment")) {
                    "center" -> android.view.Gravity.CENTER_HORIZONTAL
                    "right" -> android.view.Gravity.END
                    else -> android.view.Gravity.START
                }
                field.optJSONObject("font")?.let { font ->
                    textSize = font.optDouble("size", 16.0).toFloat().coerceIn(8f, 64f)
                    typeface = android.graphics.Typeface.create(
                        android.graphics.Typeface.create(font.optString("name", "sans-serif"), android.graphics.Typeface.NORMAL),
                        font.optInt("weight", 400).coerceIn(1, 1000), font.optBoolean("italic"))
                }
                field.optJSONObject("textColor")?.let { color ->
                    val rgb = color.optString("hex").toIntOrNull(16)
                    val alpha = (255 * color.optDouble("alpha", 1.0).coerceIn(0.0, 1.0)).toInt()
                    if (rgb != null) setTextColor((alpha shl 24) or rgb)
                }
                setText(field.optString("text"))
                container.addView(this)
            }
        }
        var index = -1
        val builder = AlertDialog.Builder(this).setTitle(spec.optString("title")).setMessage(spec.optString("message")).setView(container)
        if (!spec.isNull("cancel")) builder.setNegativeButton(spec.optString("cancel")) { _, _ -> }
        if (actions.length() == 0 && spec.isNull("cancel")) builder.setPositiveButton(android.R.string.ok) { _, _ -> }
        val dialog = builder.create()
        for (i in 0 until actions.length().coerceAtMost(20)) {
            val action = actions.getJSONObject(i)
            container.addView(Button(this).apply {
                text = action.optString("title")
                isAllCaps = false
                if (action.optBoolean("destructive")) setTextColor(0xffc83244.toInt())
                setOnClickListener { index = i; dialog.dismiss() }
            })
        }
        dialog.setOnDismissListener {
            if (continuation.isActive) {
                val values = JSONArray().apply { editors.forEach { put(it.text.toString()) } }
                continuation.resume(JSONObject().put("index", index).put("fields", values))
            }
        }
        continuation.invokeOnCancellation { runOnUiThread { dialog.dismiss() } }
        dialog.show()
        if (spec.optBoolean("sheet")) {
            dialog.window?.setGravity(android.view.Gravity.BOTTOM)
            dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    override suspend fun browser(url: String): Unit = suspendCancellableCoroutine { continuation ->
        val uri = safeExternalUri(url)?.takeIf { it.scheme == "https" } ?: error("In-app browser requires HTTPS")
        val web = WebView(this)
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
        web.settings.javaScriptEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.url.scheme != "https"
        }
        val dialog = AlertDialog.Builder(this).setTitle(uri.host).setView(web)
            .setPositiveButton(android.R.string.ok) { _, _ -> }.create()
        dialog.setOnDismissListener {
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
            if (continuation.isActive) continuation.resume(Unit)
        }
        continuation.invokeOnCancellation { runOnUiThread { dialog.dismiss() } }
        dialog.show()
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * .85).toInt())
        web.loadUrl(uri.toString())
    }
}

private data class ExternalRun(val script: ScriptEntry, val arguments: JSONObject)

@Composable
private fun StudioApp(model: StudioModel, activity: MainActivity, incoming: MutableStateFlow<Intent?>) {
    val opened by model.opened.collectAsState()
    val entries by model.entries.collectAsState()
    val notice by model.notice.collectAsState()
    val signal by incoming.collectAsState()
    val osDark = androidx.compose.foundation.isSystemInDarkTheme()
    var theme by remember { mutableStateOf(model.prefs.string("theme", "system")) }
    var language by remember { mutableStateOf(model.prefs.string("language", "system")) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var external by remember { mutableStateOf<ExternalRun?>(null) }
    var sharedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var exportingId by rememberSaveable { mutableStateOf<String?>(null) }
    val dark = theme == "dark" || theme == "system" && osDark
    val russian = language == "ru" || language == "system" && Locale.getDefault().language == "ru"

    SideEffect {
        val status = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        activity.enableEdgeToEdge(statusBarStyle = status, navigationBarStyle = status)
    }

    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::importDocument) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::restore) }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) model.export(uri, null)
    }
    val exportScript = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/javascript")) { uri ->
        model.finishScriptExport(uri, exportingId)
        exportingId = null
    }
    val export: (ScriptEntry) -> Unit = {
        model.prepareScriptExport(it)
        exportingId = it.id
        exportScript.launch(it.title.removeSuffix(".js").replace('/', '_') + ".js")
    }

    LaunchedEffect(signal) {
        val intent = signal ?: return@LaunchedEffect
        if (intent.action == Intent.ACTION_SEND) {
            @Suppress("DEPRECATION")
            val stream = runCatching { intent.getParcelableExtra<android.os.Parcelable>(Intent.EXTRA_STREAM) as? Uri }.getOrNull()
            val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            if (stream?.scheme == "content") model.importDocument(stream)
            else if (!text.isNullOrBlank()) {
                if (text.startsWith("https://") && text.none(Char::isWhitespace)) {
                    sharedUrl = text.take(4_000)
                } else model.importText(text, "Shared.js")
            }
        } else if (intent.action == Intent.ACTION_VIEW || intent.action == Automation.RUN_ACTION) {
            val uri = intent.data?.takeIf { it.scheme == "scriptbench" && it.host == "run" }
            val id = uri?.getQueryParameter("id") ?: intent.getStringExtra("scriptId")
            val name = uri?.getQueryParameter("scriptName") ?: intent.getStringExtra("scriptName")
            if (id != null || name != null) {
                val script = withContext(Dispatchers.IO) {
                    if (id != null) model.library.find(id) else model.library.readAll().singleOrNull { it.title == name }
                }
                if (script == null) model.notice.value = if (russian) "Скрипт не найден" else "Script not found"
                else if (uri?.getQueryParameter("view") in listOf("editor", "settings")) {
                    model.open(script)
                    if (uri?.getQueryParameter("view") == "settings") model.editorPanel.value = "details"
                } else if (!script.reviewed) model.open(script)
                else {
                    val params = JSONObject()
                    uri?.queryParameterNames?.filter { it !in listOf("id", "scriptName", "view") }?.take(24)?.forEach { key ->
                        params.put(key.take(80), uri.getQueryParameter(key)?.take(1000))
                    }
                    val parameter = (uri?.getQueryParameter("parameter") ?: intent.getStringExtra("parameter"))?.take(1000)
                    val widgetId = intent.getIntExtra("widget_id", AppWidgetManager.INVALID_APPWIDGET_ID)
                    val widgetConfig = model.prefs.widget(widgetId)?.takeIf { it.script == script.id }
                    val suppliedToken = intent.getStringExtra("widget_token")
                    val widgetAccess = widgetConfig != null && suppliedToken != null &&
                        suppliedToken == model.prefs.string("widget.$widgetId.token", "")
                    val widgetParameter = widgetConfig?.scriptParameter?.takeIf { widgetAccess }
                    val args = JSONObject().put("queryParameters", params).put("shortcutParameter", parameter ?: JSONObject.NULL)
                        .put("widgetParameter", widgetParameter ?: JSONObject.NULL)
                    if (widgetAccess) model.run(script, activity, args)
                    else external = ExternalRun(script, args)
                }
            }
        }
        incoming.compareAndSet(intent, null)
    }

    BackHandler(enabled = opened != null) { model.close() }

    StudioTheme(dark, russian) {
        val colors = LocalStudioColors.current
        Box(Modifier.fillMaxSize().background(colors.background)) {
            AnimatedContent(targetState = opened != null, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "editor") { editor ->
                if (editor) {
                    opened?.let { entry ->
                        EditorScreen(model, entry, activity, export)
                    }
                } else {
                    Column(Modifier.fillMaxSize().statusBarsPadding()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            AnimatedContent(targetState = tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "section") { current ->
                                when (current) {
                                    0 -> LibraryScreen(model, entries, activity, { importFile.launch(arrayOf("*/*")) }, export)
                                    1 -> GalleryScreen(model)
                                    else -> SettingsScreen(model, theme, language, { theme = it; model.prefs.text("theme", it) },
                                        { language = it; model.prefs.text("language", it) }, { backup.launch("scriptbench-library.json") },
                                        { restore.launch(arrayOf("application/json", "*/*")) }, activity)
                                }
                            }
                        }
                        TabBar(tab) { tab = it }
                    }
                }
            }
            notice?.let { value ->
                val dismiss = { model.notice.value = null }
                LaunchedEffect(value) { kotlinx.coroutines.delay(4200); dismiss() }
                Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 78.dp, start = 20.dp, end = 20.dp)
                    .clip(RoundedCornerShape(15.dp)).background(colors.text).clickable(onClick = dismiss).padding(horizontal = 16.dp, vertical = 13.dp)) {
                    Text(value, color = colors.background, fontSize = 14.sp)
                }
            }
        }

        sharedUrl?.let { url ->
            Sheet(tr("Import shared link?", "Импортировать ссылку?"), { sharedUrl = null }) {
                Text(url, color = colors.secondary, fontSize = 14.sp)
                ActionButton(tr("Download for review", "Загрузить для проверки"), Modifier.fillMaxWidth()) {
                    sharedUrl = null
                    model.importUrl(url)
                }
            }
        }

        external?.let { request ->
            Sheet(tr("Run script?", "Запустить скрипт?"), { external = null }) {
                Text(request.script.title, color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                val permitted = request.script.permits(Capability.Automation)
                Text(
                    if (permitted) tr("This request came from another app or shortcut.", "Запрос получен из другого приложения или ярлыка.")
                    else tr("External runs require the Automation permission in this script’s settings.", "Для запусков извне разрешите автоматизацию в настройках скрипта."),
                    color = colors.secondary
                )
                ActionButton(if (permitted) tr("Run", "Запустить") else tr("Open script", "Открыть скрипт"), Modifier.fillMaxWidth()) {
                    external = null
                    if (permitted) model.run(request.script, activity, request.arguments)
                    else model.open(request.script)
                }
            }
        }
    }
}

@Composable
private fun TabBar(current: Int, select: (Int) -> Unit) {
    val colors = LocalStudioColors.current
    val tabs = listOf(tr("Scripts", "Скрипты") to "grid", tr("Gallery", "Галерея") to "gallery", tr("Settings", "Настройки") to "settings")
    Column(Modifier.fillMaxWidth().background(colors.surface.copy(alpha = .94f)).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.Center) {
            for ((index, tab) in tabs.withIndex()) {
                val active = current == index
                val tint = if (active) colors.blue else colors.secondary
                Column(
                    Modifier.widthIn(max = 164.dp).weight(1f).height(57.dp).semantics { selected = active }
                        .clickable(role = Role.Tab) { select(index) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Box(Modifier.size(42.dp, 28.dp).clip(RoundedCornerShape(9.dp))
                        .background(if (active) colors.blue.copy(alpha = .09f) else Color.Transparent),
                        contentAlignment = Alignment.Center) {
                        Glyph(tab.second, tint, Modifier.size(21.dp), active && index == 0)
                    }
                    Text(tab.first, color = tint, fontSize = 11.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

class WidgetSetupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        val manager = AppWidgetManager.getInstance(this)
        val info = if (id != AppWidgetManager.INVALID_APPWIDGET_ID) manager.getAppWidgetInfo(id) else null
        if (info?.provider?.packageName != packageName || info.provider.className != ScriptWidgetProvider::class.java.name) {
            finish()
            return
        }
        enableEdgeToEdge()
        val prefs = Preferences(this)
        val library = Library.get(this)
        setContent {
            val entries by library.entries.collectAsState()
            LaunchedEffect(Unit) { withContext(Dispatchers.IO) { library.refresh() } }
            var choice by remember { mutableStateOf(prefs.widget(id)?.script) }
            var parameter by remember { mutableStateOf(prefs.widget(id)?.parameter.orEmpty()) }
            val language = prefs.string("language", "system")
            val russian = language == "ru" || language == "system" && Locale.getDefault().language == "ru"
            StudioTheme(prefs.dark(this), russian) {
                val colors = LocalStudioColors.current
                Column(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding()
                    .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(tr("Configure widget", "Настроить виджет"), color = colors.text, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    val scripts = entries.filter(ScriptEntry::reviewed)
                    if (scripts.isEmpty()) Text(tr("Create or approve a script in the library first.", "Сначала создайте или одобрите скрипт в библиотеке."), color = colors.secondary)
                    Column(Modifier.clip(RoundedCornerShape(16.dp)).background(colors.surface)) {
                        scripts.forEach { script -> SettingRow(script.title, checked = script.id == choice) { choice = script.id } }
                    }
                    StudioField(parameter, { parameter = it.take(1000) }, tr("Widget parameter", "Параметр виджета"))
                    ActionButton(tr("Save widget", "Сохранить виджет"), Modifier.fillMaxWidth(), scripts.any { it.id == choice }) {
                        val script = choice ?: return@ActionButton
                        prefs.saveWidget(id, WidgetConfig(script, parameter))
                        WidgetWork.image(this@WidgetSetupActivity, id).delete()
                        WidgetWork.enqueue(this@WidgetSetupActivity, id, true)
                        setResult(RESULT_OK, result)
                        finish()
                    }
                }
            }
        }
    }
}
