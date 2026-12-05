package dev.scriptbench.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.scriptbench.widget.RenderedWidget
import dev.scriptbench.widget.WidgetRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val keywords = setOf("let", "const", "var", "new", "async", "await", "function", "class", "return",
    "if", "else", "try", "catch", "for", "while", "of", "in", "import", "export", "from", "switch",
    "throw", "break", "continue", "undefined", "null", "true", "false", "this", "static", "extends", "default")
private val javaScriptTokens = Regex("""(?s)/\*.*?(?:\*/|\z)|//[^\n]*|"(?:\\.|[^"\\])*"?|'(?:\\.|[^'\\])*'?|`(?:\\.|[^`\\])*`?|\b\d+(?:\.\d+)?\b|[A-Za-z_$][\w$]*""")
private val apiCompletions = mapOf(
    "ListWidget" to "Widget container", "WidgetStack" to "Nested widget layout",
    "Script" to "Publish widgets and outputs", "Request" to "HTTPS requests",
    "Device" to "Battery and device information", "FileManager" to "Private files", "Data" to "Binary data",
    "Color" to "Hex and adaptive colors", "Font" to "Widget typography", "SFSymbol" to "Symbol alternatives",
    "DrawContext" to "Canvas drawing", "DateFormatter" to "Date formatting", "Keychain" to "Encrypted secrets",
    "LinearGradient" to "Gradient fill", "Alert" to "Native dialog", "Timer" to "Asynchronous timer",
    "importModule" to "Load approved library script", "console" to "Execution console",
    "args" to "Invocation parameters", "config" to "Execution context", "Image" to "Bitmap image"
)
private val memberCompletions = mapOf(
    "Script" to listOf("name", "setWidget", "setShortcutOutput", "complete"),
    "Device" to listOf("batteryLevel", "isCharging", "model", "systemName", "isUsingDarkAppearance", "screenSize"),
    "Color" to listOf("black", "white", "gray", "red", "blue", "clear", "dynamic"),
    "Font" to listOf("systemFont", "boldSystemFont", "mediumSystemFont", "semiboldRoundedSystemFont"),
    "console" to listOf("log", "warn", "error", "info"),
    "args" to listOf("widgetParameter", "shortcutParameter", "queryParameters"),
    "config" to listOf("runsInWidget", "widgetFamily", "runsInApp"),
    "FileManager" to listOf("local"), "Keychain" to listOf("get", "set", "remove", "contains")
)

private class CodeVisual(private val colors: StudioColors, private val fold: IntRange?) : VisualTransformation {
    private val marker = "  …"
    private val hidden = fold?.let { it.last + 1 - it.first } ?: 0
    val offsets = object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int {
            val range = fold ?: return offset
            return when {
                offset <= range.first -> offset
                offset <= range.last + 1 -> range.first + marker.length
                else -> offset - hidden + marker.length
            }
        }
        override fun transformedToOriginal(offset: Int): Int {
            val range = fold ?: return offset
            return when {
                offset <= range.first -> offset
                offset < range.first + marker.length -> range.first
                else -> offset + hidden - marker.length
            }
        }
    }

    override fun filter(text: AnnotatedString): TransformedText {
        val safe = fold?.takeIf { it.first >= 0 && it.last < text.length && hidden > marker.length }
        val value = if (safe == null) text.text else text.text.replaceRange(safe, marker)
        val highlight = buildAnnotatedString {
            append(value)
            for (token in javaScriptTokens.findAll(value)) {
                val word = token.value
                val color = when {
                    word.startsWith("//") || word.startsWith("/*") -> if (colors.dark) Color(0xff9a9daf) else Color(0xff637181)
                    word.first() in listOf('"', '\'', '`') -> if (colors.dark) Color(0xffa6db95) else Color(0xff2e6a45)
                    word.first().isDigit() -> if (colors.dark) Color(0xfff0b788) else Color(0xffa84c2a)
                    word in keywords -> if (colors.dark) Color(0xffd5a5ff) else Color(0xff7845af)
                    word in apiCompletions -> if (colors.dark) Color(0xff83c1ff) else Color(0xff145fbd)
                    else -> continue
                }
                addStyle(SpanStyle(color), token.range.first, token.range.last + 1)
            }
        }
        return TransformedText(highlight, if (safe == null) OffsetMapping.Identity else offsets)
    }
}

@Composable
fun EditorScreen(model: StudioModel, script: ScriptEntry, ui: ScriptUi, export: (ScriptEntry) -> Unit) {
    val colors = LocalStudioColors.current
    val running by model.running.collectAsState()
    val console by model.console.collectAsState()
    val output by model.result.collectAsState()
    val requestedPanel by model.editorPanel.collectAsState()
    var value by remember(script.id) { mutableStateOf(TextFieldValue(script.source)) }
    val undo = remember(script.id) { ArrayDeque<TextFieldValue>() }
    val redo = remember(script.id) { ArrayDeque<TextFieldValue>() }
    var control by remember(script.id) { mutableStateOf("") }
    var requestedPermission by remember(script.id) { mutableStateOf<Capability?>(null) }
    var consoleVisible by remember(script.id) { mutableStateOf(false) }
    var preview by remember(script.id) { mutableStateOf<String?>(null) }
    var folded by remember(script.id) { mutableStateOf<IntRange?>(null) }
    var font by remember { mutableIntStateOf(model.prefs.number("editor.font", 14)) }
    val pair = model.prefs.flag("editor.pair", true)
    val indent = model.prefs.flag("editor.indent", true)
    val complete = model.prefs.flag("editor.complete", true)
    val focus = remember { FocusRequester() }
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val visual = remember(colors, folded) { CodeVisual(colors, folded) }
    val cursor = value.selection.end.coerceIn(0, value.text.length)
    val currentLine = 1 + value.text.take(cursor).count { it == '\n' }
    val column = cursor - value.text.lastIndexOf('\n', cursor - 1)
    val apiHint = remember(value.text, cursor, complete) {
        if (!complete) emptyList() else suggest(value.text, cursor)
    }
    val dismiss = { control = "" }
    val showPreview = output?.widget
    val targetPreview = output?.previewFamily
    LaunchedEffect(requestedPanel) { requestedPanel?.let { control = it; model.editorPanel.value = null } }
    LaunchedEffect(console.size) { if (console.isNotEmpty()) consoleVisible = true }
    LaunchedEffect(targetPreview) { if (targetPreview != null) preview = targetPreview }

    fun set(next: TextFieldValue, history: Boolean = true) {
        if (next.text != value.text) {
            if (next.text.length > 512_000 || next.text.toByteArray().size > 512_000) return
            if (history) {
                undo.addLast(value)
                if (undo.size > 70) undo.removeFirst()
                redo.clear()
            }
            folded = null
            model.edit(next.text)
        }
        value = next
    }

    fun insert(text: String, start: Int = value.selection.min, end: Int = value.selection.max) {
        set(TextFieldValue(value.text.replaceRange(start, end, text), TextRange(start + text.length)))
    }

    val latestError = console.lastOrNull { it.level == "error" }
    val missingPermission = latestError?.deniedPermission?.takeUnless(script::permits)
    val latestErrorLine = latestError?.text?.let {
        Regex("script\\.js:(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull()
    }

    Column(Modifier.fillMaxSize().background(colors.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            IconControl("back", tr("Scripts", "Скрипты"), model::close, tint = colors.blue)
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(script.title, color = colors.text, fontSize = 21.sp, maxLines = 1, fontWeight = FontWeight.Bold)
                Text(if (running) tr("Running…", "Выполняется…") else "JavaScript",
                    color = colors.secondary, fontSize = 12.sp)
            }
            IconControl("more", tr("Editor actions", "Действия редактора"), { control = "actions" }, tint = colors.secondary)
            IconControl(if (running) "stop" else "play",
                if (running) tr("Stop", "Остановить") else tr("Run", "Запустить"),
                {
                    if (running) model.stop() else if (script.reviewed) {
                        consoleVisible = true
                        model.run(script.copy(source = value.text), ui)
                    } else control = "review"
                }, tint = Color.White, fill = if (running) colors.red else colors.blue, filled = !running)
        }
        if (!script.reviewed) {
            Row(Modifier.fillMaxWidth().background(colors.blue.copy(alpha = .09f)).padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Glyph("shield", colors.blue, Modifier.size(19.dp))
                Text(tr("Review this imported code before running.", "Проверьте импортированный код перед запуском."),
                    Modifier.weight(1f).padding(horizontal = 8.dp), color = colors.text, fontSize = 13.sp)
                Pill(tr("Review", "Проверка"), true, { control = "review" })
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(colors.surface)) {
            Row(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 12.dp, bottom = 22.dp)) {
                val lineStarts = remember(value.text) {
                    buildList {
                        add(0)
                        value.text.forEachIndexed { index, char -> if (char == '\n') add(index + 1) }
                    }
                }
                val density = LocalDensity.current
                val rowLine = with(density) { (font + 7).sp.toDp() }
                Box(Modifier.width(47.dp)) {
                    val textLayout = layout
                    if (textLayout != null) {
                        val count = textLayout.lineCount
                        for (number in lineStarts.indices) {
                            val original = lineStarts[number]
                            if (folded?.contains(original) == true) continue
                            val transformed = visual.offsets.originalToTransformed(original).coerceIn(0, textLayout.layoutInput.text.length)
                            val line = textLayout.getLineForOffset(transformed).coerceIn(0, count - 1)
                            val top = with(density) { textLayout.getLineTop(line).toDp() }
                            Text((number + 1).toString(),
                                Modifier.align(Alignment.TopEnd).offset(y = top).height(rowLine).padding(end = 11.dp)
                                    .clickable {
                                        folded = if (folded != null) null else foldable(value.text, original)
                                    },
                                color = if (latestErrorLine == number + 1) colors.red else if (currentLine == number + 1) colors.blue else colors.secondary,
                                fontFamily = FontFamily.Monospace, fontSize = (font - 2).sp, lineHeight = (font + 7).sp)
                        }
                    }
                }
                val editorLabel = tr("JavaScript source", "Исходный код JavaScript")
                BasicTextField(
                    value = value, onValueChange = { next ->
                        val candidate = smartInput(value, next, pair, indent)
                        set(candidate)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 260.dp).padding(end = 14.dp).focusRequester(focus)
                        .semantics { contentDescription = editorLabel },
                    textStyle = TextStyle(color = colors.text, fontFamily = FontFamily.Monospace,
                        fontSize = font.sp, lineHeight = (font + 7).sp),
                    cursorBrush = SolidColor(colors.blue), visualTransformation = visual,
                    onTextLayout = { layout = it }
                )
            }
        }
        if (apiHint.isNotEmpty() && !running && script.reviewed) {
            Row(Modifier.fillMaxWidth().background(colors.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 9.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((start, token) in apiHint) Pill(token, false, { insert(token, start, cursor); focus.requestFocus() })
            }
        }
        if (consoleVisible) {
            Column(Modifier.fillMaxWidth().heightIn(max = 180.dp).background(colors.field)) {
                Row(Modifier.fillMaxWidth().padding(start = 13.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Console", "Консоль"), Modifier.weight(1f), color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    if (missingPermission != null) {
                        Pill(tr("Permissions", "Разрешения"), true, {
                            requestedPermission = missingPermission
                            control = "permissions"
                        }, icon = "shield")
                    }
                    if (showPreview != null) IconControl("scale", tr("Widget preview", "Предпросмотр виджета"),
                        { preview = targetPreview ?: "medium" }, tint = colors.blue)
                    IconControl("close", tr("Hide console", "Скрыть консоль"), { consoleVisible = false }, tint = colors.secondary)
                }
                val logs = rememberScrollState()
                LaunchedEffect(console.size) { logs.scrollTo(logs.maxValue) }
                Column(Modifier.fillMaxWidth().heightIn(min = 32.dp).verticalScroll(logs).padding(horizontal = 13.dp, vertical = 4.dp)) {
                    if (console.isEmpty()) Text(if (running) tr("Waiting for output…", "Ожидание вывода…") else
                        tr("No output", "Нет вывода"), color = colors.secondary, fontSize = 13.sp)
                    for (line in console) {
                        val permission = line.deniedPermission
                        val message = if (permission == null) line.text else tr(
                            "Permission required: ${permission.title}.",
                            "Требуется разрешение «${permission.russian}»."
                        )
                        Text(message, Modifier.fillMaxWidth().clickable(enabled = line.level == "error") {
                            if (permission != null) {
                                requestedPermission = permission
                                control = "permissions"
                                return@clickable
                            }
                            val target = Regex("script\\.js:(\\d+)").find(line.text)?.groupValues?.get(1)?.toIntOrNull()
                            if (target != null) {
                                val offset = offsetForLine(value.text, target)
                                folded = null
                                value = value.copy(selection = TextRange(offset))
                                focus.requestFocus()
                            }
                        }.padding(vertical = 2.dp),
                            color = when (line.level) {
                                "error" -> colors.red
                                "warn" -> if (colors.dark) Color(0xffffb85f) else Color(0xff835500)
                                else -> colors.text
                            }, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(43.dp).background(colors.background).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ln $currentLine  Col $column", Modifier.weight(1f), color = colors.secondary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            IconControl("undo", tr("Undo", "Отменить"), {
                if (undo.isNotEmpty()) { redo.addLast(value); set(undo.removeLast(), false) }
            }, tint = if (undo.isNotEmpty()) colors.blue else colors.secondary)
            IconControl("redo", tr("Redo", "Повторить"), {
                if (redo.isNotEmpty()) { undo.addLast(value); set(redo.removeLast(), false) }
            }, tint = if (redo.isNotEmpty()) colors.blue else colors.secondary)
            IconControl("search", tr("Find and replace", "Поиск и замена"), { control = "find" }, tint = colors.blue)
            IconControl("terminal", tr("Toggle console", "Открыть или закрыть консоль"),
                { consoleVisible = !consoleVisible }, tint = if (consoleVisible) colors.blue else colors.secondary)
        }
        Row(Modifier.fillMaxWidth().height(40.dp).background(colors.field).horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (symbol in listOf("⇥", "{", "}", "(", ")", "[", "]", ";", ".", "=", "'", "\"", "`", "=>", "_")) {
                Box(Modifier.widthIn(min = 32.dp).height(32.dp).clip(RoundedCornerShape(6.dp)).background(colors.surface)
                    .clickable {
                        if (script.reviewed) {
                            insert(if (symbol == "⇥") "  " else symbol)
                            focus.requestFocus()
                        }
                    }.padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                    Text(symbol, color = colors.text, fontFamily = FontFamily.Monospace, fontSize = 14.sp)
                }
            }
        }
    }

    when (control) {
        "actions" -> Sheet(tr("Editor", "Редактор"), dismiss) {
            SettingRow(tr("Script details", "Свойства скрипта"), glyph = "folder") { control = "details" }
            SettingRow(tr("Permissions", "Разрешения"), glyph = "shield") { requestedPermission = null; control = "permissions" }
            SettingRow(tr("Automation", "Автоматизация"), glyph = "clock") { control = "automation" }
            SettingRow(tr("Format JavaScript", "Форматировать JavaScript"), glyph = "code") {
                dismiss()
                model.format(script.copy(source = value.text)) { formatted ->
                    set(TextFieldValue(formatted, TextRange(cursor.coerceAtMost(formatted.length))))
                }
            }
            SettingRow(tr("Font size", "Размер шрифта"), "$font sp") { control = "font" }
            SettingRow(tr("API reference", "Справочник API"), glyph = "gallery") { control = "docs" }
            SettingRow(tr("Export .js", "Экспорт .js"), glyph = "export") { dismiss(); export(script.copy(source = value.text)) }
            if (showPreview != null) SettingRow(tr("Widget preview", "Предпросмотр виджета"), glyph = "scale") {
                dismiss(); preview = targetPreview ?: "medium"
            }
        }
        "details" -> DetailsSheet(model, script, dismiss)
        "permissions" -> PermissionsSheet(model, script, dismiss, requestedPermission)
        "reviewPermissions" -> PermissionsSheet(model, script, { control = "review" })
        "automation" -> AutomationSheet(model, script, dismiss)
        "docs" -> DocsSheet(ui, dismiss)
        "font" -> NumberSheet(tr("Editor font", "Шрифт редактора"), font, 10..29, "sp", dismiss) {
            font = it
            model.prefs.int("editor.font", it)
        }
        "review" -> {
            Sheet(tr("Review imported script", "Проверка импортированного скрипта"), dismiss) {
                Text(tr("Read the JavaScript in the editor. It can use the capabilities you grant below.",
                    "Прочитайте JavaScript в редакторе. Скрипту доступны выданные ниже разрешения."), color = colors.secondary, fontSize = 14.sp)
                val detected = Capability.entries.filter { it.api.containsMatchIn(value.text) }
                if (detected.isEmpty()) {
                    Text(tr("The scan found no permission-related API names.", "При проверке не найдено имён API, требующих разрешений."),
                        color = colors.text, fontSize = 13.sp)
                } else {
                    Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        ScriptPermissionRows(model, script, detected)
                    }
                }
                SettingRow(tr("All permissions", "Все разрешения"), glyph = "shield") { control = "reviewPermissions" }
                ActionButton(tr("Approve script", "Одобрить скрипт"), Modifier.fillMaxWidth()) {
                    model.change(script.id) { it.copy(reviewed = true) }
                    dismiss()
                }
            }
        }
        "find" -> {
            var needle by remember { mutableStateOf("") }
            var replacement by remember { mutableStateOf("") }
            val hit = needle.takeIf(String::isNotEmpty)?.let { term ->
                value.text.indexOf(term, cursor, ignoreCase = true).takeIf { it >= 0 } ?: value.text.indexOf(term, ignoreCase = true)
            } ?: -1
            Sheet(tr("Find and replace", "Поиск и замена"), dismiss) {
                StudioField(needle, { needle = it }, tr("Find text", "Найти"))
                StudioField(replacement, { replacement = it }, tr("Replace with", "Заменить на"))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(tr("Find next", "Найти далее"), enabled = hit >= 0) {
                        folded = null
                        value = value.copy(selection = TextRange(hit, hit + needle.length))
                        dismiss()
                        focus.requestFocus()
                    }
                    ActionButton(tr("Replace", "Заменить"), enabled = hit >= 0) { insert(replacement, hit, hit + needle.length) }
                    ActionButton(tr("Replace all", "Заменить всё"), enabled = hit >= 0) {
                        val replaced = value.text.replace(needle, replacement, ignoreCase = true)
                        set(TextFieldValue(replaced, TextRange(0)))
                    }
                }
            }
        }
    }

    if (preview != null && showPreview != null) {
        val selected = preview ?: "medium"
        val (width, height) = when (selected) {
            "small" -> 158 to 158
            "medium" -> 338 to 158
            "large" -> 338 to 338
            "extraLargePortrait" -> 340 to 420
            else -> 440 to 280
        }
        val render by produceState<RenderedWidget?>(null, showPreview, selected, colors.dark) {
            this.value = withContext(Dispatchers.Default) { runCatching { WidgetRenderer(colors.dark).render(showPreview, width, height, 1.5f) }.getOrNull() }
        }
        Sheet(tr("Widget preview", "Предпросмотр виджета"), { preview = null }) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for ((size, label) in listOf("small" to "S", "medium" to "M", "large" to "L", "extraLarge" to "XL", "extraLargePortrait" to "XL ↕")) {
                    Pill(label, selected == size, { preview = size })
                }
            }
            render?.let { widget ->
                val desc = tr("Rendered widget", "Отрисованный виджет")
                val root = showPreview.optString("url").takeIf { it.isNotBlank() && it != "null" }
                BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val displayWidth = minOf(maxWidth, width.dp)
                    Image(widget.bitmap.asImageBitmap(), desc, Modifier.width(displayWidth).aspectRatio(width.toFloat() / height)
                        .clip(RoundedCornerShape(20.dp)).pointerInput(widget, script.permissions) {
                            detectTapGestures { point ->
                                if (script.permits(Capability.External)) {
                                    val x = point.x * width / size.width
                                    val y = point.y * height / size.height
                                    val target = widget.links.firstOrNull { it.rectangle.contains(x, y) }?.url ?: root
                                    if (target != null) model.action { ui.open(target) }
                                }
                            }
                        })
                }
            }
        }
    }
}

private fun suggest(text: String, cursor: Int): List<Pair<Int, String>> {
    val context = text.substring((cursor - 100).coerceAtLeast(0), cursor)
    val match = Regex("([A-Za-z_$][\\w$]*)?\\.([A-Za-z_$][\\w$]*)?$").find(context)
    if (match != null) {
        val prefix = match.groupValues[2]
        return memberCompletions[match.groupValues[1]].orEmpty().filter { it.startsWith(prefix, true) && it != prefix }
            .take(7).map { cursor - prefix.length to it }
    }
    val prefix = Regex("[A-Za-z_$][\\w$]*$").find(context)?.value ?: return emptyList()
    if (prefix.length < 2) return emptyList()
    return (apiCompletions.keys + keywords).filter { it.startsWith(prefix, true) && it != prefix }
        .take(7).map { cursor - prefix.length to it }
}

private fun smartInput(old: TextFieldValue, next: TextFieldValue, pairs: Boolean, indent: Boolean): TextFieldValue {
    if (next.composition != null || !old.selection.collapsed || !next.selection.collapsed ||
        next.text.length != old.text.length + 1 || next.selection.end != old.selection.end + 1) return next
    val position = next.selection.end
    val character = next.text[position - 1]
    if (pairs) {
        if (character in listOf(')', ']', '}', '"', '\'', '`') && old.text.getOrNull(position - 1) == character) {
            return next.copy(text = old.text)
        }
        val closing = mapOf('(' to ')', '[' to ']', '{' to '}', '"' to '"', '\'' to '\'', '`' to '`')[character]
        val after = next.text.getOrNull(position)
        if (closing != null && (after == null || after.isWhitespace() || after in ")]},;")) {
            return next.copy(text = next.text.replaceRange(position, position, closing.toString()))
        }
    }
    if (indent && character == '\n') {
        val previous = next.text.substring(0, position - 1).substringAfterLast('\n')
        val base = previous.takeWhile { it == ' ' || it == '\t' }
        val opener = previous.trimEnd().lastOrNull()
        val extra = if (opener != null && opener in "{([") "  " else ""
        val closes = mapOf('{' to '}', '(' to ')', '[' to ']')[opener]
        val after = if (closes != null && next.text.getOrNull(position) == closes) "\n$base" else ""
        return next.copy(text = next.text.replaceRange(position, position, base + extra + after),
            selection = TextRange(position + base.length + extra.length))
    }
    return next
}

private fun foldable(source: String, lineStart: Int): IntRange? {
    val lineEnd = source.indexOf('\n', lineStart).takeIf { it >= 0 } ?: return null
    val masked = source.toCharArray()
    for (token in javaScriptTokens.findAll(source)) {
        if (token.value.firstOrNull() in listOf('\'', '"', '`', '/')) {
            for (index in token.range) if (masked[index] != '\n') masked[index] = ' '
        }
    }
    val start = (lineStart until lineEnd).firstOrNull { masked[it] == '{' } ?: return null
    var depth = 1
    for (index in start + 1 until masked.size) {
        when (masked[index]) {
            '{' -> depth++
            '}' -> {
                depth--
                if (depth == 0) return (start + 1 until index).takeIf { index > lineEnd && it.count() > 3 }
            }
        }
    }
    return null
}

private fun offsetForLine(source: String, target: Int): Int {
    if (target <= 1) return 0
    var line = 1
    source.forEachIndexed { index, char -> if (char == '\n' && ++line == target) return index + 1 }
    return source.length
}
