package dev.scriptbench.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

private data class GalleryItem(
    val file: String, val category: String, val categoryRu: String, val title: String, val titleRu: String,
    val detail: String, val detailRu: String, val color: Int, val icon: String
)

private val galleryItems = listOf(
    GalleryItem("widgets", "Custom Widgets", "Свои виджеты", "Daily focus", "Фокус дня",
        "A gradient widget with your own message.", "Градиентный виджет с вашим текстом.", 2, "star"),
    GalleryItem("battery", "Battery", "Батарея", "Battery level", "Уровень заряда",
        "Battery percentage and charging status.", "Процент заряда и состояние зарядки.", 3, "bolt"),
    GalleryItem("weather", "Weather", "Погода", "Current weather", "Текущая погода",
        "Temperature and wind from Open-Meteo.", "Температура и ветер из Open-Meteo.", 1, "globe"),
    GalleryItem("calendar", "Calendar", "Календарь", "Day card", "День календаря",
        "Today’s day and month on your home screen.", "Текущие день и месяц на главном экране.", 4, "calendar"),
    GalleryItem("finance", "Finance", "Финансы", "Exchange rates", "Курсы валют",
        "Daily reference exchange rates from Frankfurter.", "Дневные справочные курсы из Frankfurter.", 3, "globe"),
    GalleryItem("system", "System", "Система", "Device snapshot", "Сведения об устройстве",
        "Inspect your Android model, display, and power settings.", "Модель Android, дисплей и режим энергосбережения.", 0, "settings"),
    GalleryItem("productivity", "Productivity", "Продуктивность", "Quick note", "Быстрая заметка",
        "Append a timestamped note to a private file.", "Добавьте заметку с отметкой времени в личный файл.", 2, "folder"),
    GalleryItem("network", "Network", "Сеть", "HTTPS status", "Статус HTTPS",
        "Check the response headers and timing of an HTTPS URL.", "Проверьте заголовки ответа и время запроса HTTPS.", 1, "globe"),
    GalleryItem("utilities", "Utilities", "Утилиты", "Base64 encoder", "Кодировщик Base64",
        "Encode Unicode text as Base64.", "Преобразуйте текст Unicode в Base64.", 5, "code")
)

@Composable
fun GalleryScreen(model: StudioModel) {
    val context = LocalContext.current
    val colors = LocalStudioColors.current
    val russian = LocalRussian.current
    var category by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<GalleryItem?>(null) }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 920.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 21.dp, end = 21.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PageTitle(tr("Gallery", "Галерея"), tr("Scripts for your Android device", "Скрипты для вашего Android-устройства"))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(tr("All", "Все"), category.isEmpty(), { category = "" })
                for (item in galleryItems) Pill(if (russian) item.categoryRu else item.category, category == item.file, { category = item.file })
            }
            if (category.isEmpty()) {
                val featured = galleryItems.first()
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(Brush.linearGradient(listOf(Color(0xff292349), Color(0xff353673), Color(0xff255a85))))
                    .clickable(role = Role.Button) { selected = featured }.padding(17.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(58.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = .14f)),
                        contentAlignment = Alignment.Center) {
                        Glyph("star", Color(0xffd9c8ff), Modifier.size(31.dp), true)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (russian) featured.titleRu else featured.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 23.sp)
                        Text(if (russian) featured.detailRu else featured.detail, color = Color(0xffdfdff5), fontSize = 13.sp)
                    }
                    Glyph("chevron", Color.White.copy(alpha = .8f), Modifier.size(18.dp))
                }
            }
            val items = if (category.isEmpty()) galleryItems.drop(1) else galleryItems.filter { it.file == category }
            for (item in items) {
                val entry = ScriptEntry(title = item.title, icon = item.icon, color = item.color)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(colors.surface)
                    .border(1.dp, colors.divider, RoundedCornerShape(17.dp)).clickable(role = Role.Button) { selected = item }
                    .padding(11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CardIcon(entry)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (russian) item.titleRu else item.title, color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (russian) item.detailRu else item.detail, color = colors.secondary, fontSize = 13.sp)
                    }
                    Glyph("chevron", colors.secondary, Modifier.size(15.dp))
                }
            }
        }
    }
    selected?.let { item ->
        val title = if (russian) item.titleRu else item.title
        Sheet(title, { selected = null }) {
            Text(if (russian) item.detailRu else item.detail, color = colors.secondary)
            ActionButton(tr("Add and review script", "Добавить и проверить скрипт"), Modifier.fillMaxWidth()) {
                selected = null
                model.action {
                    val source = withContext(Dispatchers.IO) {
                        context.assets.open("gallery/${item.file}.js").bufferedReader().use { it.readText() }
                    }
                    model.importText(source, "$title.js")
                }
            }
        }
    }
}

@Composable
private fun PageTitle(title: String, subtitle: String? = null) {
    val colors = LocalStudioColors.current
    Column(Modifier.fillMaxWidth().padding(top = 25.dp, bottom = 6.dp)) {
        Text(title, color = colors.text, fontSize = 39.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.6).sp)
        if (subtitle != null) Text(subtitle, Modifier.padding(top = 4.dp), color = colors.secondary, fontSize = 14.sp)
    }
}

@Composable
fun SettingsScreen(
    model: StudioModel, theme: String, language: String, setTheme: (String) -> Unit, setLanguage: (String) -> Unit,
    backup: () -> Unit, restore: () -> Unit, ui: ScriptUi
) {
    val context = LocalContext.current
    val colors = LocalStudioColors.current
    val scripts by model.entries.collectAsState()
    var sheet by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<String?>(null) }
    var font by remember { mutableIntStateOf(model.prefs.number("editor.font", 14)) }
    var pairs by remember { mutableStateOf(model.prefs.flag("editor.pair", true)) }
    var indent by remember { mutableStateOf(model.prefs.flag("editor.indent", true)) }
    var complete by remember { mutableStateOf(model.prefs.flag("editor.complete", true)) }
    var seconds by remember { mutableIntStateOf(model.prefs.number("runtime.seconds", 15)) }
    var memory by remember { mutableIntStateOf(model.prefs.number("runtime.memory", 32)) }
    var interval by remember { mutableIntStateOf(model.prefs.number("widget.minutes", 30)) }
    val darkLabel = tr("Dark", "Тёмная")
    val lightLabel = tr("Light", "Светлая")
    val systemLabel = tr("System", "Системная")
    val themeOptions = listOf("system" to systemLabel, "light" to lightLabel, "dark" to darkLabel)
    val languageOptions = listOf("system" to systemLabel, "en" to "English", "ru" to "Русский")
    val dismiss = { sheet = "" }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 730.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 21.dp, end = 21.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PageTitle(tr("Settings", "Настройки"))
            SettingsGroup(tr("Appearance", "Внешний вид")) {
                SettingRow(tr("Theme", "Тема"), themeOptions.firstOrNull { it.first == theme }?.second, "settings") { sheet = "theme" }
                Divider()
                SettingRow(tr("Language", "Язык"), languageOptions.firstOrNull { it.first == language }?.second, "globe") { sheet = "language" }
            }
            SettingsGroup(tr("Editor", "Редактор")) {
                SettingRow(tr("Font size", "Размер шрифта"), "$font sp", "code") { sheet = "font" }
                Divider()
                SettingRow(tr("Auto pairs", "Парные скобки и кавычки"), checked = pairs) { pairs = !pairs; model.prefs.bool("editor.pair", pairs) }
                Divider()
                SettingRow(tr("Automatic indentation", "Автоматические отступы"), checked = indent) { indent = !indent; model.prefs.bool("editor.indent", indent) }
                Divider()
                SettingRow(tr("Autocomplete", "Автодополнение"), checked = complete) { complete = !complete; model.prefs.bool("editor.complete", complete) }
            }
            SettingsGroup(tr("Widgets", "Виджеты")) {
                SettingRow(tr("Refresh interval", "Интервал обновления"), "$interval " + tr("min", "мин"), "clock") { sheet = "interval" }
                Divider()
                SettingRow(tr("Home screen setup", "Добавление на главный экран"), glyph = "grid") { sheet = "widgetHelp" }
            }
            SettingsGroup(tr("JavaScript Runtime", "Среда JavaScript")) {
                SettingRow(tr("Execution timeout", "Время выполнения"), "$seconds " + tr("sec", "сек"), "clock") { sheet = "timeout" }
                Divider()
                SettingRow(tr("QuickJS memory limit", "Память QuickJS"), "$memory MiB", "code") { sheet = "memory" }
            }
            SettingsGroup(tr("Permissions and automation", "Разрешения и автоматизация")) {
                SettingRow(tr("Script permissions", "Разрешения скриптов"), glyph = "shield") { sheet = "permissionList" }
                Divider()
                SettingRow(tr("Schedules and shortcuts", "Расписание и ярлыки"), glyph = "clock") { sheet = "automationList" }
            }
            SettingsGroup(tr("Storage and backup", "Хранилище и резервные копии")) {
                val bytes = remember(scripts) { scripts.sumOf { it.source.toByteArray().size } }
                SettingRow(tr("Library storage", "Хранилище библиотеки"), "${(bytes + 1023) / 1024} KiB", "folder") { sheet = "storage" }
                Divider()
                SettingRow(tr("Export entire library", "Экспорт всей библиотеки"), glyph = "export", onClick = backup)
                Divider()
                SettingRow(tr("Restore library", "Восстановить библиотеку"), glyph = "import", onClick = restore)
            }
            SettingsGroup(tr("Developer settings", "Настройки разработчика")) {
                SettingRow(tr("Intent and Tasker integration", "Интеграция Intent и Tasker"), glyph = "bolt") { sheet = "intent" }
                Divider()
                SettingRow(tr("Documentation", "Документация"), glyph = "gallery") { sheet = "docs" }
                Divider()
                SettingRow(tr("About ScriptBench", "О ScriptBench"), "0.1.1", "code") { sheet = "about" }
            }
        }
    }

    when (sheet) {
        "theme", "language" -> {
            val current = if (sheet == "theme") theme else language
            val options = if (sheet == "theme") themeOptions else languageOptions
            Sheet(if (sheet == "theme") tr("Theme", "Тема") else tr("Language", "Язык"), dismiss) {
                options.forEach { (key, label) ->
                    SettingRow(label, checked = current == key) {
                        if (sheet == "theme") setTheme(key) else setLanguage(key)
                        dismiss()
                    }
                }
            }
        }
        "font" -> NumberSheet(tr("Editor font", "Шрифт редактора"), font, 10..29, "sp", dismiss) { font = it; model.prefs.int("editor.font", it) }
        "timeout" -> NumberSheet(tr("Execution timeout", "Время выполнения"), seconds, 1..120, tr("sec", "сек"), dismiss) {
            seconds = it; model.prefs.int("runtime.seconds", it)
        }
        "memory" -> NumberSheet(tr("QuickJS memory limit", "Память QuickJS"), memory, 8..96, "MiB", dismiss) {
            memory = it; model.prefs.int("runtime.memory", it)
        }
        "interval" -> NumberSheet(tr("Refresh interval", "Интервал обновления"), interval, 15..720, tr("min", "мин"), dismiss) {
            interval = it; model.prefs.int("widget.minutes", it); WidgetWork.reschedule(context)
        }
        "widgetHelp" -> Sheet(tr("Home screen widgets", "Виджеты главного экрана"), dismiss) {
            Text(tr("Open your launcher’s widget picker, add ScriptBench, and choose an approved script. Use Script.setWidget() to publish its content. Each instance has its own widget parameter.",
                "Откройте виджеты лаунчера, добавьте ScriptBench и выберите одобренный скрипт. Публикуйте содержимое через Script.setWidget(). У каждого экземпляра свой параметр."),
                color = colors.text)
        }
        "permissionList", "automationList" -> Sheet(if (sheet == "permissionList") tr("Permissions", "Разрешения") else tr("Automation", "Автоматизация"), dismiss) {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                if (scripts.isEmpty()) Text(tr("The library is empty.", "Библиотека пуста."), color = colors.secondary)
                for (script in scripts) SettingRow(script.title, glyph = script.icon) {
                    selected = script.id
                    sheet = if (sheet == "permissionList") "permissionDetails" else "automationDetails"
                }
            }
        }
        "permissionDetails" -> scripts.firstOrNull { it.id == selected }?.let { PermissionsSheet(model, it, dismiss) }
        "automationDetails" -> scripts.firstOrNull { it.id == selected }?.let { AutomationSheet(model, it, dismiss) }
        "storage" -> Sheet(tr("Library storage", "Хранилище библиотеки"), dismiss) {
            Text(tr("Scripts", "Скрипты") + " · " + scripts.size, color = colors.text)
            Text(tr("Backups contain source files and appearance metadata. Restored scripts require review.", "Резервная копия содержит исходники и оформление. Восстановленные скрипты требуют проверки."), color = colors.secondary)
        }
        "intent" -> Sheet(tr("Intent and Tasker", "Intent и Tasker"), dismiss) {
            Text(tr("Send an activity Intent with the package below. Set scriptName or scriptId, and optionally parameter. The app asks before running an external request.",
                "Отправьте Intent для Activity в указанном пакете. Укажите scriptName или scriptId и при необходимости parameter. Внешний запуск требует подтверждения."),
                color = colors.secondary)
            Text(Automation.RUN_ACTION + "\nPackage: dev.scriptbench.app\nscriptbench://run?scriptName=…", color = colors.text)
        }
        "docs" -> DocsSheet(ui, dismiss)
        "about" -> Sheet("ScriptBench", dismiss) {
            Text("0.1.1 · Android 10+", color = colors.text)
            Text(tr("An independent Android JavaScript studio. JavaScript runs on QuickJS. Code formatting uses Prettier.",
                "Независимая среда JavaScript для Android. Движок QuickJS, форматирование кода Prettier."), color = colors.secondary)
            SettingRow("QuickJS · MIT", glyph = "globe") { model.action { ui.open("https://bellard.org/quickjs/") } }
            SettingRow("Prettier · MIT", glyph = "globe") { model.action { ui.open("https://prettier.io/") } }
        }
    }
}

@Composable
private fun SettingsGroup(label: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalStudioColors.current
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, Modifier.padding(start = 11.dp), color = colors.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surface), content = content)
    }
}

@Composable
private fun Divider() {
    val colors = LocalStudioColors.current
    Box(Modifier.fillMaxWidth().padding(start = 12.dp).height(1.dp).background(colors.divider))
}

@Composable
fun NumberSheet(title: String, current: Int, range: IntRange, unit: String, dismiss: () -> Unit, set: (Int) -> Unit) {
    val colors = LocalStudioColors.current
    var value by remember(current) { mutableStateOf(current.toString()) }
    val parsed = value.toIntOrNull()
    Sheet(title, dismiss) {
        StudioField(value, { value = it.filter(Char::isDigit).take(4) }, "${range.first}–${range.last} $unit")
        Text("${range.first}–${range.last} $unit", color = colors.secondary, fontSize = 13.sp)
        ActionButton(tr("Save", "Сохранить"), Modifier.fillMaxWidth(), parsed != null && parsed in range) {
            parsed?.let(set)
            dismiss()
        }
    }
}

private data class ApiMember(val name: String, val anchor: String)

private data class ApiReference(
    val name: String, val url: String, val status: String, val note: String, val members: List<ApiMember>
)

@Composable
fun DocsSheet(ui: ScriptUi, dismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalStudioColors.current
    val russian = LocalRussian.current
    var filter by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<ApiReference?>(null) }
    val references by produceState<List<ApiReference>?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val json = JSONArray(context.assets.open("api-reference.json").bufferedReader().use { it.readText() })
                List(json.length()) { index ->
                    val entry = json.getJSONObject(index)
                    val members = entry.getJSONArray("members")
                    ApiReference(entry.getString("name"), entry.getString("url"), entry.getString("status"),
                        entry.getString("note"), List(members.length()) { row ->
                            val member = members.getJSONObject(row)
                            ApiMember(member.getString("name"), member.getString("anchor"))
                        })
                }
            }.getOrElse { emptyList() }
        }
    }
    val failed = tr("No browser can open the reference.", "Нет браузера для открытия справки.")
    fun open(address: String) {
        try { ui.open(address) }
        catch (_: Exception) { android.widget.Toast.makeText(context, failed, android.widget.Toast.LENGTH_SHORT).show() }
    }
    fun status(label: String): String = if (!russian) label else when (label) {
        "Fully Supported" -> "Поддерживается"
        "Partially Supported" -> "Частично"
        "Android Alternative" -> "Аналог Android"
        "Not Supported" -> "Недоступно"
        else -> "Не реализовано"
    }

    val entry = selected
    Sheet(entry?.name ?: tr("API reference", "Справочник API"), { if (entry == null) dismiss() else selected = null }) {
        if (entry == null) {
            StudioField(filter, { filter = it }, tr("Find a class or member", "Найти класс или метод"), icon = "search")
            val all = references
            val matching = remember(all, filter) { all.orEmpty().filter {
                it.name.contains(filter, true) || it.members.any { member -> member.name.contains(filter, true) }
            } }
            if (all != null && matching.isEmpty()) Text(tr("No matches", "Нет совпадений"), color = colors.secondary)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 410.dp)) {
                items(matching, key = ApiReference::name) { item ->
                    SettingRow(item.name, status(item.status)) { selected = item }
                }
            }
            SettingRow(tr("Official Scriptable reference", "Официальный справочник Scriptable"), glyph = "globe") {
                open("https://scriptable.app/docs/")
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconControl("back", tr("API reference", "Справочник API"), { selected = null }, tint = colors.blue)
                Text(status(entry.status), color = colors.secondary, fontSize = 14.sp)
            }
            if (russian) Text(entry.note, color = colors.secondary, fontSize = 14.sp)
            val members = entry.members.filter { it.name.contains(filter, true) }.ifEmpty { entry.members }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                items(members, key = ApiMember::anchor) { member ->
                    Row(Modifier.fillMaxWidth().clickable { open(entry.url + "#" + member.anchor) }
                        .padding(vertical = 8.dp, horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(member.name, Modifier.weight(1f), color = colors.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                        Glyph("chevron", colors.secondary, Modifier.size(14.dp))
                    }
                }
            }
            SettingRow(tr("Official class reference", "Официальная справка по классу"), glyph = "globe") { open(entry.url) }
        }
    }
}
