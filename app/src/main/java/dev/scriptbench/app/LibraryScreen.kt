package dev.scriptbench.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LibraryScreen(
    model: StudioModel, entries: List<ScriptEntry>, ui: ScriptUi,
    pickDocument: () -> Unit, export: (ScriptEntry) -> Unit
) {
    val colors = LocalStudioColors.current
    val haptic = LocalHapticFeedback.current
    var query by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var favorites by remember { mutableStateOf(false) }
    var grid by remember { mutableStateOf(model.prefs.flag("library.grid", true)) }
    var sort by remember { mutableStateOf(model.prefs.string("library.sort", "updated")) }
    var reorder by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<String?>(null) }
    val bounds = remember { mutableMapOf<String, Rect>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragTarget by remember { mutableStateOf<String?>(null) }
    val folders = entries.map { it.folder }.filter(String::isNotBlank).distinct().sorted()
    val shown = entries.filter {
        (!favorites || it.favorite) && (folder.isBlank() || it.folder == folder) &&
            (query.isBlank() || it.title.contains(query, true) || it.source.contains(query, true))
    }.let { matching ->
        when (sort) {
            "name" -> matching.sortedBy { it.title.lowercase() }
            "updated" -> matching.sortedByDescending(ScriptEntry::updated)
            "favorite" -> matching.sortedWith(compareByDescending<ScriptEntry> { it.favorite }.thenBy { it.title.lowercase() })
            else -> matching
        }
    }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 920.dp).fillMaxWidth().padding(horizontal = 21.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(colors.blue), contentAlignment = Alignment.Center) {
                        Glyph("code", Color.White, Modifier.size(15.dp))
                    }
                    Text("ScriptBench", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                IconControl("import", tr("Import", "Импорт"), { sheet = "import" }, tint = colors.blue)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Scripts", "Скрипты"), Modifier.weight(1f), color = colors.text, fontWeight = FontWeight.Bold,
                    fontSize = 39.sp, letterSpacing = (-1.6).sp, lineHeight = 46.sp)
                IconControl("plus", tr("New script", "Создать скрипт"), {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    sheet = "new"
                }, tint = Color.White, fill = colors.blue)
            }
            Spacer(Modifier.height(15.dp))
            StudioField(query, { query = it }, tr("Search scripts", "Поиск по скриптам"), Modifier.fillMaxWidth(), "search")
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(tr("All", "Все"), folder.isBlank() && !favorites, { folder = ""; favorites = false })
                    Pill(tr("Favorites", "Избранное"), favorites, { favorites = !favorites; folder = "" }, "star")
                    folders.forEach { value -> Pill(value, folder == value, { folder = value; favorites = false }, "folder") }
                }
                IconControl("sort", tr("Sort", "Сортировка"), { sheet = "sort" }, Modifier.padding(start = 4.dp), tint = colors.secondary)
                IconControl(if (grid) "grid" else "list", tr("Change view", "Изменить вид"), {
                    grid = !grid
                    model.prefs.bool("library.grid", grid)
                }, tint = colors.blue)
            }
            if (reorder) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Hold and drag to rearrange", "Зажмите карточку и перетащите"), Modifier.weight(1f), color = colors.secondary, fontSize = 13.sp)
                    Pill(tr("Done", "Готово"), true, { reorder = false })
                }
            } else if (shown.isNotEmpty()) {
                Text(
                    if (query.isNotBlank()) tr("Search results", "Результаты поиска") else tr("Library", "Библиотека"),
                    Modifier.padding(top = 15.dp, bottom = 8.dp), color = colors.secondary,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (shown.isEmpty()) {
            val empty = entries.isEmpty()
            Column(Modifier.weight(1f).widthIn(max = 540.dp).fillMaxWidth().padding(24.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(76.dp).clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(colors.blue.copy(alpha = .16f), colors.blue.copy(alpha = .05f))))
                    .border(1.dp, colors.blue.copy(alpha = .13f), RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center) {
                    Glyph(if (empty) "code" else "search", colors.blue, Modifier.size(37.dp))
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    if (empty) tr("Your scripts live here", "Здесь будут ваши скрипты") else tr("No scripts found", "Скрипты не найдены"),
                    color = colors.text, fontSize = 23.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    if (empty) tr("Create a JavaScript file or import one to get started.", "Создайте файл JavaScript или импортируйте готовый.")
                    else tr("Try another search or filter.", "Измените запрос или фильтр."),
                    Modifier.padding(top = 7.dp, bottom = 17.dp), color = colors.secondary, fontSize = 14.sp
                )
                if (empty) ActionButton(tr("Create script", "Создать скрипт")) { sheet = "new" }
            }
        } else {
            BoxWithConstraints(Modifier.widthIn(max = 920.dp).fillMaxWidth().weight(1f)) {
                val columns = if (!grid) 1 else if (maxWidth < 610.dp) 2 else if (maxWidth < 810.dp) 3 else 4
                LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 21.dp, end = 21.dp, top = 4.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(11.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    items(shown, key = ScriptEntry::id) { script ->
                        DisposableEffect(script.id) { onDispose { bounds.remove(script.id) } }
                        val reorderModifier = if (reorder) Modifier.pointerInput(script.id, shown.map(ScriptEntry::id)) {
                            var point = Offset.Zero
                            detectDragGesturesAfterLongPress(
                                onDragStart = { start ->
                                    val rect = bounds[script.id]
                                    if (rect != null) {
                                        point = rect.topLeft + start
                                        dragging = script.id
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                },
                                onDrag = { change, delta ->
                                    if (dragging == script.id) {
                                        change.consume()
                                        point += delta
                                        dragTarget = bounds.entries.firstOrNull { it.key != script.id && it.value.contains(point) }?.key
                                    }
                                },
                                onDragEnd = {
                                    dragTarget?.let { model.reorder(script.id, it) }
                                    dragTarget = null
                                    dragging = null
                                },
                                onDragCancel = { dragTarget = null; dragging = null }
                            )
                        } else Modifier
                        ScriptCard(script, grid, reorder, dragging == script.id || dragTarget == script.id,
                            Modifier.onGloballyPositioned { bounds[script.id] = it.boundsInWindow() }.then(reorderModifier),
                            open = { if (!reorder) model.open(script) },
                            run = { if (script.reviewed) model.run(script, ui) else model.open(script) },
                            menu = {
                                selected = script.id
                                sheet = "actions"
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            })
                    }
                }
            }
        }
    }

    val entry = entries.firstOrNull { it.id == selected }
    val dismiss = { sheet = "" }
    when (sheet) {
        "new" -> {
            var name by remember { mutableStateOf("") }
            var directory by remember { mutableStateOf(folder) }
            Sheet(tr("New script", "Новый скрипт"), dismiss) {
                StudioField(name, { name = it.take(100) }, tr("Script name", "Название скрипта"))
                StudioField(directory, { directory = it.take(60) }, tr("Folder (optional)", "Папка (необязательно)"), icon = "folder")
                val defaultName = tr("Untitled", "Без названия")
                ActionButton(tr("Create", "Создать"), Modifier.fillMaxWidth()) {
                    model.create(name.trim().ifBlank { defaultName }, directory.trim())
                    dismiss()
                }
            }
        }
        "import" -> Sheet(tr("Import", "Импорт"), dismiss) {
            SettingRow(tr("JavaScript or .scriptable file", "Файл JavaScript или .scriptable"), glyph = "import") { dismiss(); pickDocument() }
            SettingRow(tr("URL or GitHub", "URL или GitHub"), glyph = "globe") { sheet = "url" }
            val empty = tr("Clipboard is empty", "Буфер обмена пуст")
            SettingRow(tr("Clipboard", "Буфер обмена"), glyph = "code") {
                val source = ui.clipboardGet()
                if (source.isNullOrBlank()) model.notice.value = empty else model.importText(source, "Clipboard.js")
                dismiss()
            }
        }
        "url" -> {
            var url by remember { mutableStateOf("") }
            Sheet(tr("Import from URL", "Импорт по URL"), dismiss) {
                StudioField(url, { url = it.take(4_000) }, "https://", icon = "globe")
                ActionButton(tr("Download for review", "Загрузить для проверки"), Modifier.fillMaxWidth(), url.trim().startsWith("https://")) {
                    model.importUrl(url)
                    dismiss()
                }
            }
        }
        "sort" -> Sheet(tr("Sort scripts", "Сортировка скриптов"), dismiss) {
            val options = listOf("updated" to tr("Recently edited", "Недавно изменённые"), "name" to tr("Name", "По названию"),
                "favorite" to tr("Favorites first", "Сначала избранное"), "manual" to tr("Manual order", "Ручной порядок"))
            for ((key, label) in options) SettingRow(label, checked = sort == key) {
                sort = key
                reorder = key == "manual"
                model.prefs.text("library.sort", key)
                dismiss()
            }
        }
        "actions" -> if (entry != null) Sheet(entry.title, dismiss) {
            Column(Modifier.heightIn(max = 490.dp).verticalScroll(rememberScrollState())) {
                SettingRow(tr("Run", "Запустить"), glyph = "play") { dismiss(); if (entry.reviewed) model.run(entry, ui) else model.open(entry) }
                SettingRow(tr("Details", "Свойства"), glyph = "folder") { sheet = "details" }
                SettingRow(tr("Favorite", "В избранном"), glyph = "star", checked = entry.favorite) {
                    model.change(entry.id) { it.copy(favorite = !it.favorite) }
                }
                SettingRow(tr("Permissions", "Разрешения"), glyph = "shield") { sheet = "permissions" }
                SettingRow(tr("Automation", "Автоматизация"), glyph = "clock") { sheet = "automation" }
                SettingRow(tr("Duplicate", "Дублировать"), glyph = "code") { dismiss(); model.duplicate(entry) }
                SettingRow(tr("Export .js", "Экспорт .js"), glyph = "export") { dismiss(); export(entry) }
                SettingRow(tr("Delete", "Удалить"), tint = colors.red) { sheet = "delete" }
            }
        }
        "details" -> if (entry != null) DetailsSheet(model, entry, dismiss)
        "permissions" -> if (entry != null) PermissionsSheet(model, entry, dismiss)
        "automation" -> if (entry != null) AutomationSheet(model, entry, dismiss)
        "delete" -> if (entry != null) Sheet(tr("Delete script?", "Удалить скрипт?"), dismiss) {
            Text(entry.title, color = colors.text)
            Text(tr("Its private files and secrets will be removed.", "Личные файлы и секреты скрипта будут удалены."), color = colors.secondary)
            SettingRow(tr("Delete", "Удалить"), tint = colors.red) { model.delete(entry); dismiss() }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScriptCard(
    script: ScriptEntry, grid: Boolean, reorder: Boolean, active: Boolean, modifier: Modifier,
    open: () -> Unit, run: () -> Unit, menu: () -> Unit
) {
    val colors = LocalStudioColors.current
    val tint = Color(cardColors[script.color])
    val shape = RoundedCornerShape(18.dp)
    val noClick = if (reorder) Modifier else Modifier.combinedClickable(role = Role.Button, onClick = open, onLongClick = menu)
    val card = modifier.fillMaxWidth().clip(shape).background(colors.surface)
        .border(if (active) 2.dp else 1.dp, if (active) colors.blue else colors.divider.copy(alpha = .78f), shape)
        .then(noClick)
    if (grid) {
        Column(card.height(138.dp).padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CardIcon(script, tint)
                Spacer(Modifier.weight(1f))
                if (script.favorite) Glyph("star", Color(0xffe49a17), Modifier.size(17.dp), filled = true)
                if (!reorder) IconControl("more", tr("Script actions", "Действия со скриптом"), menu, tint = colors.secondary)
            }
            Spacer(Modifier.weight(1f))
            Text(script.title, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                CardSubtitle(script, Modifier.weight(1f))
                if (!reorder) IconControl("play", tr("Run script", "Запустить скрипт"), run, tint = tint, filled = true)
            }
        }
    } else {
        Row(card.height(72.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            CardIcon(script, tint)
            Column(Modifier.weight(1f)) {
                Text(script.title, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                CardSubtitle(script)
            }
            if (script.favorite) Glyph("star", Color(0xffe49a17), Modifier.size(17.dp), filled = true)
            if (!reorder) {
                IconControl("play", tr("Run script", "Запустить скрипт"), run, tint = tint, filled = true)
                IconControl("more", tr("Script actions", "Действия со скриптом"), menu, tint = colors.secondary)
            }
        }
    }
}

@Composable
private fun CardSubtitle(script: ScriptEntry, modifier: Modifier = Modifier) {
    val colors = LocalStudioColors.current
    val text = when {
        !script.reviewed -> tr("Review required", "Нужна проверка")
        script.folder.isNotBlank() -> script.folder
        else -> "JavaScript"
    }
    Text(text, modifier, color = if (script.reviewed) colors.secondary else colors.red, fontSize = 12.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun CardIcon(script: ScriptEntry, tint: Color = Color(cardColors[script.color])) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp))
        .background(Brush.linearGradient(listOf(tint, tint.copy(alpha = .79f)))), contentAlignment = Alignment.Center) {
        Glyph(script.icon, Color.White, Modifier.size(24.dp), filled = script.icon == "star")
    }
}

@Composable
fun DetailsSheet(model: StudioModel, script: ScriptEntry, dismiss: () -> Unit) {
    var name by remember(script.id) { mutableStateOf(script.title) }
    var folder by remember(script.id) { mutableStateOf(script.folder) }
    var color by remember(script.id) { mutableIntStateOf(script.color) }
    var icon by remember(script.id) { mutableStateOf(script.icon) }
    val colors = LocalStudioColors.current
    Sheet(tr("Script details", "Свойства скрипта"), dismiss) {
        StudioField(name, { name = it.take(100) }, tr("Title", "Название"))
        StudioField(folder, { folder = it.take(60) }, tr("Folder (optional)", "Папка (необязательно)"), icon = "folder")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            cardColors.forEachIndexed { index, value ->
                IconControl(if (index == color) "check" else icon, tr("Choose color", "Выбрать цвет") + " ${index + 1}",
                    { color = index }, tint = Color.White, fill = Color(value))
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            cardIcons.forEach { value ->
                IconControl(value, value, { icon = value }, tint = if (icon == value) colors.blue else colors.secondary,
                    fill = if (icon == value) colors.field else Color.Transparent)
            }
        }
        ActionButton(tr("Save", "Сохранить"), Modifier.fillMaxWidth(), name.isNotBlank()) {
            model.change(script.id) { it.copy(title = name.trim(), folder = folder.trim(), icon = icon, color = color) }
            dismiss()
        }
    }
}

@Composable
fun PermissionsSheet(
    model: StudioModel, script: ScriptEntry, dismiss: () -> Unit, required: Capability? = null
) {
    val colors = LocalStudioColors.current
    Sheet(tr("Script permissions", "Разрешения скрипта"), dismiss) {
        Text(
            if (required == null) tr("Permissions apply only to this script. Code scanning may miss dynamically accessed APIs.",
                "Разрешения действуют только для этого скрипта. Проверка кода может пропустить динамические обращения к API.")
            else tr("Enable the required permission, then run the script again.",
                "Включите нужное разрешение, затем запустите скрипт снова."),
            color = colors.secondary, fontSize = 14.sp
        )
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            val permissions = listOfNotNull(required) + Capability.entries.filter { it != required }
            ScriptPermissionRows(model, script, permissions, required)
        }
    }
}

@Composable
fun ScriptPermissionRows(
    model: StudioModel, script: ScriptEntry, permissions: List<Capability>, required: Capability? = null
) {
    val russian = LocalRussian.current
    val context = LocalContext.current
    val permissionDenied = tr("Android notification permission was denied", "Android не разрешил уведомления")
    val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.change(script.id) { it.copy(permissions = it.permissions or Capability.Notifications.bit) }
        else model.notice.value = permissionDenied
    }
    for (permission in permissions) {
        val granted = script.permits(permission)
        SettingRow(
            if (russian) permission.russian else permission.title,
            detail = when {
                permission == required && !granted -> tr("Required", "Требуется")
                permission.api.containsMatchIn(script.source) -> tr("Detected", "Найдено")
                else -> null
            },
            checked = granted
        ) {
            if (permission == Capability.Notifications && !granted && !ScriptNotifications.androidPermission(context)) {
                requestNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                model.change(script.id) {
                    it.copy(permissions = if (granted) it.permissions and permission.bit.inv() else it.permissions or permission.bit)
                }
            }
        }
    }
}

@Composable
fun AutomationSheet(model: StudioModel, script: ScriptEntry, dismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalStudioColors.current
    var minutes by remember(script.id) { mutableStateOf(model.prefs.number("schedule.${script.id}", 0).takeIf { it > 0 }?.toString() ?: "30") }
    var parameter by remember(script.id) { mutableStateOf(model.prefs.string("schedule.${script.id}.parameter", "")) }
    var charging by remember(script.id) { mutableStateOf(model.prefs.flag("schedule.${script.id}.charging")) }
    val available = script.reviewed && script.permits(Capability.Automation)
    val last = model.prefs.string("automation.last.${script.id}", "")
    val min = minutes.toIntOrNull()
    val pinned = tr("Shortcut request sent to launcher", "Запрос на ярлык передан лаунчеру")
    val unsupported = tr("This launcher does not accept pinned shortcuts", "Лаунчер не поддерживает закрепление ярлыков")
    val scheduleSaved = tr("Schedule saved", "Расписание сохранено")
    Sheet(tr("Automation", "Автоматизация"), dismiss) {
        Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(if (available) tr("Android chooses when background runs start.", "Время фонового запуска определяет Android.")
                else tr("Approve the script and grant Automation permission to use this feature.",
                    "Одобрите скрипт и разрешите автоматизацию."), color = colors.secondary, fontSize = 14.sp)
            StudioField(minutes, { minutes = it.filter(Char::isDigit).take(5) }, tr("Minutes (15–10080)", "Минуты (15–10080)"))
            StudioField(parameter, { parameter = it.take(1000) }, tr("Shortcut parameter", "Параметр запуска"))
            SettingRow(tr("Only while charging", "Только во время зарядки"), checked = charging) { charging = !charging }
            ActionButton(tr("Save schedule", "Сохранить расписание"), Modifier.fillMaxWidth(), available && min != null && min in 15..10080) {
                model.action {
                    Automation.schedule(context, script, min ?: return@action, charging, parameter)
                    model.notice.value = scheduleSaved
                    dismiss()
                }
            }
            if (model.prefs.number("schedule.${script.id}", 0) > 0) SettingRow(tr("Cancel schedule", "Отменить расписание")) {
                model.action {
                    Automation.cancel(context, script.id)
                    dismiss()
                }
            }
            if (available) SettingRow(tr("Pin Android shortcut", "Закрепить ярлык Android"), glyph = "export") {
                model.notice.value = if (Automation.pin(context, script)) pinned else unsupported
            }
            if (last.isNotBlank()) Text(last, color = colors.secondary, fontSize = 12.sp)
        }
    }
}
