package dev.scriptbench.widget

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.icu.text.RelativeDateTimeFormatter
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class WidgetLink(val rectangle: RectF, val url: String)
data class RenderedWidget(val bitmap: Bitmap, val links: List<WidgetLink>)

class WidgetRenderer(private val dark: Boolean) {
    private val foreground = if (dark) 0xfff6f7fc.toInt() else 0xff181922.toInt()
    private val surface = if (dark) 0xff1c1c1e.toInt() else 0xffffffff.toInt()
    private val images = HashMap<String, Bitmap?>()
    private var availablePixels = 4_000_000

    fun render(widget: JSONObject, width: Int, height: Int, pixelScale: Float = 1f): RenderedWidget {
        require(width in 1..900 && height in 1..900 && pixelScale in 0.25f..2f)
        val bitmap = Bitmap.createBitmap(
            (width * pixelScale).roundToInt().coerceAtLeast(1),
            (height * pixelScale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        canvas.scale(pixelScale, pixelScale)
        val links = mutableListOf<WidgetLink>()
        val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat())
        drawNode(canvas, widget, bounds, links, 0)
        return RenderedWidget(bitmap, links)
    }

    fun imageBitmap(image: JSONObject): Bitmap? = bitmap(image, 0)

    private data class Extent(val width: Float, val height: Float)
    private data class Insets(val top: Float, val left: Float, val bottom: Float, val right: Float)

    private fun padding(node: JSONObject): Insets {
        val p = node.optJSONArray("padding") ?: JSONArray()
        return Insets(p.number(0), p.number(1), p.number(2), p.number(3))
    }

    private fun measure(node: JSONObject, maxWidth: Float, maxHeight: Float, depth: Int): Extent {
        if (depth > 20 || maxWidth <= 0f || maxHeight <= 0f) return Extent(0f, 0f)
        return when (node.optString("kind")) {
            "stack", "widget" -> {
                val vertical = node.optString("axis") == "vertical"
                val padding = padding(node)
                val width = (maxWidth - padding.left - padding.right).coerceAtLeast(0f)
                val height = (maxHeight - padding.top - padding.bottom).coerceAtLeast(0f)
                val children = node.children()
                var along = 0f
                var across = 0f
                for (child in children) {
                    val extent = measure(child, width, height, depth + 1)
                    along += if (vertical) extent.height else extent.width
                    across = max(across, if (vertical) extent.width else extent.height)
                }
                along += node.number("spacing") * (children.size - 1).coerceAtLeast(0)
                val explicit = node.optJSONObject("size")
                val fittedWidth = (if (vertical) across else along) + padding.left + padding.right
                val fittedHeight = (if (vertical) along else across) + padding.top + padding.bottom
                Extent(
                    (explicit?.number("width")?.takeIf { it > 0 } ?: fittedWidth).coerceIn(0f, maxWidth),
                    (explicit?.number("height")?.takeIf { it > 0 } ?: fittedHeight).coerceIn(0f, maxHeight)
                )
            }
            "spacer" -> Extent(node.number("length").coerceIn(0f, maxWidth), node.number("length").coerceIn(0f, maxHeight))
            "image" -> {
                val size = node.optJSONObject("imageSize") ?: node.optJSONObject("image")?.optJSONObject("size")
                val width = size?.number("width", 32f)?.coerceAtLeast(1f) ?: 32f
                val height = size?.number("height", 32f)?.coerceAtLeast(1f) ?: 32f
                val ratio = min(1f, min(maxWidth / width, maxHeight / height))
                Extent(width * ratio, height * ratio)
            }
            "text", "date" -> {
                val text = text(node)
                val paint = textPaint(node)
                val width = ceil(Layout.getDesiredWidth(text, paint)).coerceIn(1f, max(1f, maxWidth))
                val layout = textLayout(node, text, paint, width)
                Extent(width, layout.height.toFloat().coerceAtMost(maxHeight))
            }
            else -> Extent(0f, 0f)
        }
    }

    private fun drawNode(
        canvas: Canvas, node: JSONObject, bounds: RectF, links: MutableList<WidgetLink>, depth: Int
    ) {
        if (depth > 20 || bounds.isEmpty) return
        val kind = node.optString("kind")
        val radius = node.number("cornerRadius", if (kind == "widget") 20f else 0f).coerceAtLeast(0f)
        canvas.save()
        val clip = Path().apply { addRoundRect(bounds, radius, radius, Path.Direction.CW) }
        canvas.clipPath(clip)
        when (kind) {
            "widget", "stack" -> {
                if (node.optString("backgroundStyle") != "transparent") background(canvas, node, bounds, kind == "widget")
                drawChildren(canvas, node, bounds, links, depth)
            }
            "text", "date" -> drawLabel(canvas, node, bounds)
            "image" -> {
                node.optJSONObject("image")?.let { image ->
                    drawImage(canvas, image, bounds, node.optString("mode") == "fill",
                        node.number("imageOpacity", 1f), node.optJSONObject("tintColor")?.let { color(it) })
                }
            }
        }
        val url = node.optString("url", "").takeIf { it.isNotBlank() && it != "null" }
        if (url != null && kind != "widget") links += WidgetLink(RectF(bounds), url)
        val stroke = node.number("borderWidth").coerceAtLeast(0f)
        if (stroke > 0) {
            canvas.drawRoundRect(bounds, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke * 2f
                color = color(node.optJSONObject("borderColor"), foreground)
            })
        }
        canvas.restore()
    }

    private fun drawChildren(
        canvas: Canvas, node: JSONObject, bounds: RectF, links: MutableList<WidgetLink>, depth: Int
    ) {
        val pad = padding(node)
        val inner = RectF(bounds.left + pad.left, bounds.top + pad.top, bounds.right - pad.right, bounds.bottom - pad.bottom)
        if (inner.isEmpty) return
        val vertical = node.optString("axis") == "vertical"
        val children = node.children()
        val spacing = node.number("spacing").coerceAtLeast(0f)
        val extents = children.map { measure(it, inner.width(), inner.height(), depth + 1) }
        val flexible = children.map { it.optString("kind") == "spacer" && it.isNull("length") }
        val budget = if (vertical) inner.height() else inner.width()
        val fixed = extents.sumOf { (if (vertical) it.height else it.width).toDouble() }.toFloat()
        val gaps = (children.size - 1).coerceAtLeast(0) * spacing
        val flexCount = flexible.count { it }
        val flex = if (flexCount == 0) 0f else ((budget - fixed - gaps) / flexCount).coerceAtLeast(0f)
        var cursor = if (vertical) inner.top else inner.left
        val end = if (vertical) inner.bottom else inner.right
        for ((index, child) in children.withIndex()) {
            if (cursor >= end) break
            val extent = extents[index]
            val main = (if (flexible[index]) flex else if (vertical) extent.height else extent.width)
                .coerceIn(0f, end - cursor)
            val alignment = child.optString("alignment", "").ifEmpty { node.optString("layoutAlignment", "start") }
            val placement = if (vertical) {
                val across = extent.width
                val offset = when (alignment) {
                    "center" -> (inner.width() - across) / 2f
                    "right", "end" -> inner.width() - across
                    else -> 0f
                }
                RectF(inner.left + offset, cursor, inner.left + offset + across, cursor + main)
            } else {
                val across = extent.height
                val offset = when (node.optString("layoutAlignment")) {
                    "center" -> (inner.height() - across) / 2f
                    "end" -> inner.height() - across
                    else -> 0f
                }
                RectF(cursor, inner.top + offset, cursor + main, inner.top + offset + across)
            }
            drawNode(canvas, child, placement, links, depth + 1)
            cursor += main + spacing
        }
    }

    private fun background(canvas: Canvas, node: JSONObject, bounds: RectF, root: Boolean) {
        val fill = color(node.optJSONObject("backgroundColor"), if (root) surface else 0)
        canvas.drawRect(bounds, Paint().apply { color = fill })
        node.optJSONObject("backgroundGradient")?.let { gradient ->
            val colors = gradient.optJSONArray("colors") ?: JSONArray()
            if (colors.length() in 2..32) {
                val positions = gradient.optJSONArray("locations")
                val fractions = positions?.takeIf { it.length() == colors.length() }
                    ?.let { FloatArray(it.length()) { index -> it.number(index).coerceIn(0f, 1f) } }
                    ?.takeIf { values -> (1 until values.size).all { values[it - 1] <= values[it] } }
                val start = gradient.optJSONObject("startPoint") ?: JSONObject()
                val end = gradient.optJSONObject("endPoint") ?: JSONObject()
                val shader = android.graphics.LinearGradient(
                    bounds.left + start.number("x", .5f) * bounds.width(),
                    bounds.top + start.number("y") * bounds.height(),
                    bounds.left + end.number("x", .5f) * bounds.width(),
                    bounds.top + end.number("y", 1f) * bounds.height(),
                    IntArray(colors.length()) { color(colors.optJSONObject(it)) }, fractions, Shader.TileMode.CLAMP
                )
                canvas.drawRect(bounds, Paint().apply { this.shader = shader })
            }
        }
        node.optJSONObject("backgroundImage")?.let { drawImage(canvas, it, bounds, true, 1f, null) }
    }

    private fun text(node: JSONObject): String {
        if (node.optString("kind") != "date") return node.optString("text").take(4_000)
        val date = runCatching { Date.from(Instant.parse(node.optString("date"))) }.getOrNull() ?: return ""
        val delta = (date.time - System.currentTimeMillis()) / 1000
        return when (node.optString("style")) {
            "time" -> DateFormat.getTimeInstance(DateFormat.SHORT).format(date)
            "relative" -> RelativeDateTimeFormatter.getInstance().formatNumeric(
                (delta / 60).toDouble(), RelativeDateTimeFormatter.RelativeDateTimeUnit.MINUTE
            )
            "timer", "offset" -> {
                val absolute = abs(delta)
                val sign = if (delta < 0 && node.optString("style") == "offset") "−" else ""
                sign + "%d:%02d".format(absolute / 60, absolute % 60)
            }
            else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(date)
        }
    }

    private fun textPaint(node: JSONObject): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        applyFont(this, node.optJSONObject("font"))
        color = color(node.optJSONObject("textColor"), foreground)
        alpha = (alpha * node.number("textOpacity", 1f).coerceIn(0f, 1f)).roundToInt()
        val shadow = node.optJSONObject("shadowColor")
        if (shadow != null) {
            val offset = node.optJSONObject("shadowOffset") ?: JSONObject()
            setShadowLayer(node.number("shadowRadius").coerceAtLeast(0f), offset.number("x"), offset.number("y"), color(shadow))
        }
    }

    private fun textLayout(node: JSONObject, text: String, paint: TextPaint, width: Float): StaticLayout {
        val alignment = when (node.optString("alignment")) {
            "center" -> Layout.Alignment.ALIGN_CENTER
            "right" -> Layout.Alignment.ALIGN_OPPOSITE
            else -> Layout.Alignment.ALIGN_NORMAL
        }
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(alignment).setIncludePad(false)
            .setMaxLines(node.optInt("lineLimit").takeIf { it > 0 }?.coerceAtMost(40) ?: 40)
            .setEllipsize(TextUtils.TruncateAt.END).build()
    }

    private fun drawLabel(canvas: Canvas, node: JSONObject, bounds: RectF) {
        val content = text(node)
        val paint = textPaint(node)
        var layout = textLayout(node, content, paint, bounds.width())
        val minScale = node.number("minimumScaleFactor", 1f).coerceIn(.25f, 1f)
        if ((layout.height > bounds.height() || (layout.lineCount > 0 && layout.getEllipsisCount(layout.lineCount - 1) > 0)) && minScale < 1f) {
            paint.textSize *= minScale
            layout = textLayout(node, content, paint, bounds.width())
        }
        canvas.translate(bounds.left, bounds.top)
        layout.draw(canvas)
    }

    private fun drawImage(canvas: Canvas, image: JSONObject, bounds: RectF, fill: Boolean, opacity: Float, tint: Int?, depth: Int = 0) {
        val bitmap = bitmap(image, depth) ?: return
        val widthScale = bounds.width() / bitmap.width
        val heightScale = bounds.height() / bitmap.height
        val scale = if (fill) max(widthScale, heightScale) else min(widthScale, heightScale)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        val dst = RectF(bounds.centerX() - w / 2, bounds.centerY() - h / 2, bounds.centerX() + w / 2, bounds.centerY() + h / 2)
        canvas.drawBitmap(bitmap, null, dst, Paint(Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (255 * opacity.coerceIn(0f, 1f)).roundToInt()
            if (tint != null) colorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
        })
    }

    private fun bitmap(image: JSONObject, depth: Int): Bitmap? {
        if (depth > 7) return null
        val encoded = image.optString("base64")
        if (encoded.isNotEmpty()) return images.getOrPut(encoded) {
            if (images.size >= 24 || availablePixels < 1_000) return null
            decodeImage(encoded)?.also { availablePixels -= it.width * it.height }
        }
        val size = image.optJSONObject("size") ?: JSONObject()
        val width = size.number("width", 32f).roundToInt().coerceIn(1, 1200)
        val height = size.number("height", 32f).roundToInt().coerceIn(1, 1200)
        val glyph = image.optString("glyph")
        val drawing = image.optJSONArray("draw")
        if (glyph.isEmpty() && drawing == null) return null
        val cacheKey = image.toString()
        return images.getOrPut(cacheKey) {
            if (images.size >= 24 || width * height > availablePixels) return null
            availablePixels -= width * height
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            if (glyph.isNotEmpty()) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    applyFont(this, image.optJSONObject("font"))
                    color = foreground
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(glyph.take(12), width / 2f, height / 2f - (paint.ascent() + paint.descent()) / 2, paint)
            }
            if (drawing != null) {
                if (image.optBoolean("opaque")) canvas.drawColor(0xffffffff.toInt())
                val scale = image.number("scale", 1f).coerceIn(1f, 5f)
                canvas.scale(scale, scale)
                for (index in 0 until drawing.length().coerceAtMost(500)) {
                    drawCommand(canvas, drawing.optJSONArray(index) ?: continue, depth)
                }
            }
            bitmap
        }
    }

    private fun decodeImage(encoded: String): Bitmap? {
        if (encoded.length > 3_000_000) return null
        val data = runCatching { Base64.decode(encoded, Base64.DEFAULT) }.getOrNull() ?: return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)
        if (options.outWidth < 1 || options.outHeight < 1) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (max(options.outWidth, options.outHeight) / options.inSampleSize > 1200 ||
            (options.outWidth.toLong() / options.inSampleSize) * (options.outHeight.toLong() / options.inSampleSize) > availablePixels
        ) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(data, 0, data.size, options)
    }

    private fun drawCommand(canvas: Canvas, op: JSONArray, depth: Int) {
        val command = op.optString(0)
        val data = op.optJSONObject(1) ?: JSONObject()
        val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = if (command.startsWith("stroke")) Paint.Style.STROKE else Paint.Style.FILL
            strokeWidth = op.number(3, 1f)
            color = color(op.optJSONObject(2), 0xff000000.toInt())
        }
        when (command) {
            "fillRect", "strokeRect" -> canvas.drawRect(rect(data), brush)
            "fillEllipse", "strokeEllipse" -> canvas.drawOval(rect(data), brush)
            "fillPath", "strokePath" -> canvas.drawPath(path(op.optJSONArray(1) ?: return), brush)
            "image" -> {
                val bounds = rect(op.optJSONObject(2) ?: return)
                canvas.save()
                canvas.rotate(op.number(3), bounds.centerX(), bounds.centerY())
                drawImage(canvas, data, bounds, false, 1f, null, depth + 1)
                canvas.restore()
            }
            "text", "textRect" -> {
                val place = op.optJSONObject(2) ?: return
                applyFont(brush, op.optJSONObject(4))
                brush.color = color(op.optJSONObject(3), 0xff000000.toInt())
                brush.textAlign = when (op.optString(5)) {
                    "center" -> Paint.Align.CENTER
                    "right" -> Paint.Align.RIGHT
                    else -> Paint.Align.LEFT
                }
                val x = place.number("x") + when (brush.textAlign) {
                    Paint.Align.RIGHT -> place.number("width")
                    Paint.Align.CENTER -> place.number("width") / 2f
                    else -> 0f
                }
                canvas.drawText(op.optString(1).take(4_000), x, place.number("y") - brush.ascent(), brush)
            }
        }
    }

    private fun path(commands: JSONArray): Path = Path().apply {
        for (index in 0 until commands.length().coerceAtMost(1_000)) {
            val cmd = commands.optJSONArray(index) ?: continue
            val p = cmd.optJSONObject(1) ?: JSONObject()
            val one = cmd.optJSONObject(2) ?: JSONObject()
            val two = cmd.optJSONObject(3) ?: JSONObject()
            val x = p.number("x")
            val y = p.number("y")
            when (cmd.optString(0)) {
                "move" -> moveTo(x, y)
                "line" -> lineTo(x, y)
                "quad" -> quadTo(one.number("x"), one.number("y"), x, y)
                "curve" -> cubicTo(one.number("x"), one.number("y"), two.number("x"), two.number("y"), x, y)
                "rect" -> addRect(rect(p), Path.Direction.CW)
                "round" -> addRoundRect(rect(p), cmd.number(2), cmd.number(3), Path.Direction.CW)
                "ellipse" -> addOval(rect(p), Path.Direction.CW)
                "close" -> close()
            }
        }
    }

    private fun rect(value: JSONObject): RectF {
        val x = value.number("x")
        val y = value.number("y")
        return RectF(x, y, x + value.number("width"), y + value.number("height"))
    }

    private fun applyFont(paint: Paint, font: JSONObject?) {
        paint.textSize = (font?.number("size", 16f) ?: 16f).coerceIn(1f, 180f)
        val family = font?.optString("name", "sans-serif") ?: "sans-serif"
        paint.typeface = Typeface.create(Typeface.create(family, Typeface.NORMAL),
            (font?.optInt("weight", 400) ?: 400).coerceIn(1, 1000), font?.optBoolean("italic") == true)
    }

    private fun color(value: JSONObject?, fallback: Int = 0): Int {
        if (value == null) return fallback
        val rgb = value.optString("hex").toIntOrNull(16) ?: return fallback
        return ((value.number("alpha", 1f).coerceIn(0f, 1f) * 255).roundToInt() shl 24) or rgb
    }

    private fun JSONObject.children(): List<JSONObject> {
        val nodes = optJSONArray("children") ?: return emptyList()
        return (0 until nodes.length().coerceAtMost(100)).mapNotNull(nodes::optJSONObject)
    }

    private fun JSONObject.number(name: String, fallback: Float = 0f): Float =
        optDouble(name, fallback.toDouble()).toFloat().takeIf(Float::isFinite)?.coerceIn(-100_000f, 100_000f) ?: fallback

    private fun JSONArray.number(index: Int, fallback: Float = 0f): Float =
        optDouble(index, fallback.toDouble()).toFloat().takeIf(Float::isFinite)?.coerceIn(-100_000f, 100_000f) ?: fallback
}
