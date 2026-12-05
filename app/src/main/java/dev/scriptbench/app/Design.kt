package dev.scriptbench.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

data class StudioColors(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val field: Color,
    val text: Color,
    val secondary: Color,
    val divider: Color,
    val blue: Color,
    val red: Color
)

val LocalStudioColors = staticCompositionLocalOf { studioColors(false) }
val LocalRussian = staticCompositionLocalOf { false }

@Composable fun tr(english: String, russian: String): String = if (LocalRussian.current) russian else english

fun studioColors(dark: Boolean) = if (dark) StudioColors(
    true, Color.Black, Color(0xff1c1c1e), Color(0xff2c2c2e), Color(0xfff6f7fc),
    Color(0xffa4a6b0), Color(0xff34343b), Color(0xff0a84ff), Color(0xffff6961)
) else StudioColors(
    false, Color(0xfff2f2f7), Color.White, Color(0xffe6e7ef), Color(0xff191b2a),
    Color(0xff5d6275), Color(0xffe3e5ee), Color(0xff007aff), Color(0xffc33243)
)

@Composable
fun StudioTheme(dark: Boolean, russian: Boolean, content: @Composable () -> Unit) {
    val colors = studioColors(dark)
    CompositionLocalProvider(LocalStudioColors provides colors, LocalRussian provides russian) {
        MaterialTheme(
            colorScheme = if (dark) darkColorScheme(primary = colors.blue, background = colors.background, surface = colors.surface)
                else lightColorScheme(primary = colors.blue, background = colors.background, surface = colors.surface),
            content = content
        )
    }
}

@Composable
fun Glyph(name: String, color: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    Canvas(modifier.size(24.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(vararg points: Float, close: Boolean = false) {
                val path = Path()
                path.moveTo(points[0], points[1])
                for (i in 2 until points.size step 2) path.lineTo(points[i], points[i + 1])
                if (close) path.close()
                if (filled && close) drawPath(path, color) else drawPath(path, color, style = stroke)
            }
            fun rect(x: Float, y: Float, width: Float, height: Float, radius: Float = 2f, fill: Boolean = false) {
                if (fill) drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(radius))
                else drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(radius), style = stroke)
            }
            fun circle(radius: Float, x: Float, y: Float, fill: Boolean = false) {
                if (fill) drawCircle(color, radius, Offset(x, y))
                else drawCircle(color, radius, Offset(x, y), style = stroke)
            }
            when (name) {
                "code", "terminal" -> {
                    line(8f, 6f, 3f, 12f, 8f, 18f)
                    line(16f, 6f, 21f, 12f, 16f, 18f)
                    line(14f, 4f, 10f, 20f)
                }
                "grid" -> {
                    rect(3f, 3f, 7f, 7f, fill = filled); rect(14f, 3f, 7f, 7f, fill = filled)
                    rect(3f, 14f, 7f, 7f, fill = filled); rect(14f, 14f, 7f, 7f, fill = filled)
                }
                "list" -> for (y in listOf(5f, 12f, 19f)) {
                    circle(1.1f, 4f, y, true); line(8f, y, 21f, y)
                }
                "plus" -> { line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f) }
                "close" -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
                "search" -> { circle(5.5f, 10f, 10f); line(14f, 14f, 20f, 20f) }
                "play" -> line(8f, 4.5f, 20f, 12f, 8f, 19.5f, close = true)
                "stop" -> rect(6f, 6f, 12f, 12f, fill = true)
                "chevron" -> line(9f, 5f, 16f, 12f, 9f, 19f)
                "back" -> line(15f, 5f, 8f, 12f, 15f, 19f)
                "down" -> line(6f, 9f, 12f, 15f, 18f, 9f)
                "more" -> for (x in listOf(5f, 12f, 19f)) circle(1.6f, x, 12f, true)
                "scale" -> {
                    line(5f, 20f, 5f, 5f, 20f, 5f); line(10f, 20f, 20f, 20f, 20f, 10f)
                    line(10f, 14f, 14f, 10f); line(11f, 10f, 14f, 10f, 14f, 13f)
                }
                "sort" -> { line(5f, 6f, 20f, 6f); line(8f, 12f, 17f, 12f); line(11f, 18f, 14f, 18f) }
                "star" -> line(12f, 2.8f, 14.8f, 8.6f, 21.2f, 9.5f, 16.6f, 14f, 17.7f, 20.5f,
                    12f, 17.5f, 6.3f, 20.5f, 7.4f, 14f, 2.8f, 9.5f, 9.2f, 8.6f, close = true)
                "bolt" -> line(13f, 2f, 5.5f, 13.5f, 11f, 13.5f, 10.5f, 22f,
                    18.5f, 10.5f, 13f, 10.5f, close = true)
                "folder" -> line(3f, 6f, 10f, 6f, 12f, 8f, 21f, 8f, 21f, 19f, 3f, 19f, close = true)
                "clock" -> { circle(8.5f, 12f, 12f); line(12f, 7f, 12f, 12f, 16f, 14f) }
                "globe" -> {
                    circle(8.5f, 12f, 12f)
                    line(4f, 12f, 20f, 12f); line(12f, 3.5f, 9f, 8f, 9f, 16f, 12f, 20.5f)
                    line(12f, 3.5f, 15f, 8f, 15f, 16f, 12f, 20.5f)
                }
                "gallery" -> {
                    rect(4f, 5f, 16f, 15f, 2.5f)
                    line(3f, 9f, 21f, 9f)
                    line(12f, 11f, 12f, 17f); line(9f, 14f, 15f, 14f)
                }
                "calendar" -> {
                    rect(3.5f, 5f, 17f, 15f)
                    line(4f, 10f, 20f, 10f); line(8f, 3f, 8f, 7f); line(16f, 3f, 16f, 7f)
                    for (x in listOf(8f, 12f, 16f)) circle(.8f, x, 14f, true)
                }
                "settings" -> {
                    circle(3.15f, 12f, 12f)
                    val points = FloatArray(64)
                    for (i in 0 until 32) {
                        val angle = (i - 1.5) * Math.PI / 16
                        val radius = if (i % 4 == 0 || i % 4 == 3) 9.3f else 7.7f
                        points[i * 2] = 12f + (kotlin.math.cos(angle) * radius).toFloat()
                        points[i * 2 + 1] = 12f + (kotlin.math.sin(angle) * radius).toFloat()
                    }
                    line(*points, close = true)
                }
                "import" -> {
                    line(12f, 3f, 12f, 15f); line(8f, 11f, 12f, 15f, 16f, 11f)
                    line(4f, 14f, 4f, 20f, 20f, 20f, 20f, 14f)
                }
                "export" -> {
                    line(12f, 16f, 12f, 3f); line(8f, 7f, 12f, 3f, 16f, 7f)
                    line(4f, 13f, 4f, 20f, 20f, 20f, 20f, 13f)
                }
                "check" -> line(5f, 12f, 10f, 17f, 19f, 7f)
                "undo" -> { line(8f, 5f, 3f, 10f, 8f, 15f); line(3f, 10f, 16f, 10f, 20f, 13f, 20f, 17f) }
                "redo" -> { line(16f, 5f, 21f, 10f, 16f, 15f); line(21f, 10f, 8f, 10f, 4f, 13f, 4f, 17f) }
                "shield" -> { line(12f, 3f, 20f, 6f, 19f, 14f, 16f, 18f, 12f, 21f, 8f, 18f, 5f, 14f, 4f, 6f, close = true); line(8f, 12f, 11f, 15f, 16f, 9f) }
                else -> { rect(4f, 4f, 16f, 16f, 4f); line(8f, 12f, 16f, 12f) }
            }
        }
    }
}

@Composable
fun IconControl(
    icon: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    tint: Color = LocalStudioColors.current.text, fill: Color = Color.Transparent, filled: Boolean = false
) {
    Box(modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(fill)
        .clickable(role = Role.Button, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.semanticsDescription(label)) { Glyph(icon, tint, filled = filled) }
    }
}

private fun Modifier.semanticsDescription(label: String): Modifier =
    semantics { contentDescription = label }

@Composable
fun Pill(label: String, selected: Boolean, onClick: () -> Unit, icon: String? = null) {
    val colors = LocalStudioColors.current
    Row(Modifier.height(37.dp).clip(RoundedCornerShape(11.dp))
        .background(if (selected) colors.blue.copy(alpha = if (colors.dark) .19f else .10f) else colors.surface)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val tint = if (selected) colors.blue else colors.secondary
        if (icon != null) Glyph(icon, tint, Modifier.size(15.dp), filled = selected && icon == "star")
        Text(label, color = tint, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun ActionButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = LocalStudioColors.current
    Box(modifier.heightIn(min = 45.dp).clip(RoundedCornerShape(13.dp))
        .background(if (enabled) colors.blue else colors.field)
        .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 11.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (enabled) Color.White else colors.secondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun StudioField(
    value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier,
    icon: String? = null, singleLine: Boolean = true, minLines: Int = 1
) {
    val colors = LocalStudioColors.current
    BasicTextField(
        value, onChange, modifier, singleLine = singleLine, minLines = minLines,
        textStyle = TextStyle(color = colors.text, fontSize = 16.sp, lineHeight = 22.sp),
        cursorBrush = SolidColor(colors.blue),
        decorationBox = { inner ->
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                .clip(RoundedCornerShape(13.dp)).background(colors.field).padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) Glyph(icon, colors.secondary, Modifier.size(18.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(hint, color = colors.secondary, fontSize = 15.sp)
                    inner()
                }
                if (icon == "search" && value.isNotEmpty()) {
                    Box(Modifier.size(24.dp).clickable(onClickLabel = tr("Clear search", "Очистить поиск")) { onChange("") }) {
                        Glyph("close", colors.secondary, Modifier.size(17.dp).align(Alignment.Center))
                    }
                }
            }
        })
}

@Composable
fun Sheet(title: String, dismiss: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    val colors = LocalStudioColors.current
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxSize().clickable(onClickLabel = tr("Dismiss", "Закрыть"), onClick = dismiss))
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().imePadding().navigationBarsPadding()
                .clip(RoundedCornerShape(topStart = 25.dp, topEnd = 25.dp))
                .background(colors.surface).padding(horizontal = 20.dp).padding(top = 9.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(34.dp, 4.dp)
                    .clip(RoundedCornerShape(3.dp)).background(colors.divider))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), color = colors.text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    IconControl("close", tr("Close", "Закрыть"), dismiss, tint = colors.secondary)
                }
                body()
            }
        }
    }
}

@Composable
fun SettingRow(
    title: String, detail: String? = null, glyph: String? = null, checked: Boolean? = null,
    tint: Color = LocalStudioColors.current.text, onClick: () -> Unit
) {
    val colors = LocalStudioColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 49.dp)
        .clickable(role = if (checked != null) Role.Switch else Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        if (glyph != null) Glyph(glyph, colors.blue, Modifier.size(19.dp))
        Text(title, Modifier.weight(1f), color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (detail != null) Text(detail, color = colors.secondary, fontSize = 13.sp, maxLines = 1)
        if (checked != null) {
            Box(Modifier.size(40.dp, 23.dp).clip(RoundedCornerShape(18.dp))
                .background(if (checked) colors.blue else colors.field), contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
                Box(Modifier.padding(2.dp).size(19.dp).clip(RoundedCornerShape(10.dp)).background(Color.White)
                    .border(.5.dp, colors.divider, RoundedCornerShape(10.dp)))
            }
        } else Glyph("chevron", colors.secondary.copy(alpha = .65f), Modifier.size(14.dp))
    }
}
