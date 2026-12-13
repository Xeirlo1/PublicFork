package pro.cslauncher.app.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.LruCache
import pro.cslauncher.core.controls.ControlElement
import com.caverock.androidsvg.SVG
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/**
 * Asynchronous image renderer for CS Plus control assets.
 *
 * Supports the Plus JSON fields customIcon (data URI), iconType=1 (external image file),
 * and iconType=2 (sprite from a Minecraft GUI atlas). Images are decoded off the game UI
 * thread, bounded before allocation, and cached by source and target-independent identity.
 */
internal class ControlIconCache(
    context: Context,
    private val versionsDir: File,
) {
    private val appContext = context.applicationContext
    private val atlasDir = File(appContext.cacheDir, "cs-control-atlas").apply { mkdirs() }
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "cs-control-icons").apply { isDaemon = true }
    }
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val cache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()

    fun draw(canvas: Canvas, element: ControlElement, bounds: RectF, alpha: Int, invalidate: () -> Unit): Boolean {
        val key = key(element) ?: return false
        val bitmap = cache.get(key)
        if (bitmap == null) {
            request(key, element, invalidate)
            return false
        }
        val insetX = bounds.width() * 0.14f
        val insetY = bounds.height() * 0.14f
        val maxW = (bounds.width() - insetX * 2).coerceAtLeast(1f)
        val maxH = (bounds.height() - insetY * 2).coerceAtLeast(1f)
        val scale = minOf(maxW / bitmap.width, maxH / bitmap.height)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        dst.set(bounds.centerX() - w / 2f, bounds.centerY() - h / 2f,
            bounds.centerX() + w / 2f, bounds.centerY() + h / 2f)
        paint.alpha = alpha.coerceIn(0, 255)
        val tint = element.iconTint?.toInt() ?: 0
        paint.colorFilter = if (tint == 0) null else PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(bitmap, null, dst, paint)
        paint.colorFilter = null
        return true
    }

    private fun key(e: ControlElement): String? {
        // Snapshot cross-module public properties into locals so Kotlin can smart-cast them.
        val customIcon = e.customIcon
        val atlasRect = e.atlasRect
        return when {
            customIcon?.startsWith("data:image/") == true -> "data:${customIcon.hashCode()}:${customIcon.length}"
            e.iconType == 1 && !e.iconPath.isNullOrBlank() -> {
                val f = File(e.iconPath)
                "file:${e.iconPath}:${if (f.isFile) f.lastModified() else 0L}:${f.length()}"
            }
            e.iconType == 2 && e.atlasSource != null && atlasRect?.size == 4 ->
                "atlas:${e.atlasSource}:${atlasRect.joinToString(",")}"
            else -> null
        }
    }

    private fun request(key: String, element: ControlElement, invalidate: () -> Unit) {
        if (!pending.add(key)) return
        worker.execute {
            val decoded = runCatching { decode(element) }.getOrNull()
            if (decoded != null && !decoded.isRecycled) cache.put(key, decoded)
            pending.remove(key)
            if (decoded != null) main.post(invalidate)
        }
    }

    private fun decode(e: ControlElement): Bitmap? {
        e.customIcon?.takeIf { it.startsWith("data:image/") }?.let { data ->
            val comma = data.indexOf(',')
            if (comma < 0 || data.length > 6 * 1024 * 1024) return null
            val bytes = Base64.decode(data.substring(comma + 1), Base64.DEFAULT)
            if (bytes.size > 4 * 1024 * 1024) return null
            val mime = data.substringAfter("data:").substringBefore(';').lowercase()
            return when (mime) {
                "image/svg+xml" -> decodeSvg(bytes)
                "image/gif" -> decodeGifFirstFrame(bytes)
                else -> decodeBytes(bytes)
            }
        }
        return when (e.iconType) {
            1 -> {
                val file = e.iconPath?.let(::File) ?: return null
                if (!file.isFile || file.length() !in 1..(12L * 1024 * 1024)) return null
                val bytes = FileInputStream(file).use { readBounded(it, 12 * 1024 * 1024) }
                when (file.extension.lowercase()) {
                    "svg" -> decodeSvg(bytes)
                    "gif" -> decodeGifFirstFrame(bytes)
                    else -> decodeBytes(bytes)
                }
            }
            2 -> decodeAtlas(e)
            else -> null
        }
    }

    private fun decodeAtlas(e: ControlElement): Bitmap? {
        val source = e.atlasSource ?: return null
        if (!Regex("^[A-Za-z0-9_.-]{1,64}$").matches(source)) return null
        val r = e.atlasRect ?: return null
        if (r.size != 4 || r[0] < 0 || r[1] < 0 || r[2] <= 0 || r[3] <= 0) return null
        val file = File(atlasDir, source)
        if (!file.isFile || file.length() == 0L) {
            var copied = false
            versionsDir.listFiles()?.filter { it.isDirectory }?.forEach { versionDir ->
                if (copied) return@forEach
                val jar = File(versionDir, "${versionDir.name}.jar")
                if (!jar.isFile) return@forEach
                runCatching {
                    ZipFile(jar).use { zip ->
                        val entry = zip.getEntry("assets/minecraft/textures/gui/$source") ?: return@use
                        zip.getInputStream(entry).use { input ->
                            val imageBytes = readBounded(input, 16 * 1024 * 1024)
                            file.writeBytes(imageBytes)
                        }
                        copied = file.isFile && file.length() > 0
                    }
                }
            }
        }
        if (!file.isFile || file.length() !in 1..(16L * 1024 * 1024)) return null
        val bytes = FileInputStream(file).use { readBounded(it, 16 * 1024 * 1024) }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 4096 || bounds.outHeight > 4096 ||
            bounds.outWidth.toLong() * bounds.outHeight.toLong() > 16_000_000L) return null
        val atlas = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val x = r[0].coerceIn(0, atlas.width - 1)
        val y = r[1].coerceIn(0, atlas.height - 1)
        val w = r[2].coerceIn(1, atlas.width - x)
        val h = r[3].coerceIn(1, atlas.height - y)
        val sprite = Bitmap.createBitmap(atlas, x, y, w, h)
        if (sprite !== atlas && !atlas.isRecycled) atlas.recycle()
        return sprite
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= limit) { "Control image is too large" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun decodeGifFirstFrame(bytes: ByteArray): Bitmap? = runCatching {
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val width = movie.width().coerceAtLeast(1)
        val height = movie.height().coerceAtLeast(1)
        val scale = minOf(512f / width, 512f / height, 1f)
        val outW = (width * scale).toInt().coerceAtLeast(1)
        val outH = (height * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        movie.setTime(0)
        movie.draw(canvas, 0f, 0f)
        bitmap
    }.getOrNull()

    private fun decodeSvg(bytes: ByteArray): Bitmap? = runCatching {
        val svg = SVG.getFromInputStream(ByteArrayInputStream(bytes))
        var width = svg.documentWidth
        var height = svg.documentHeight
        if (width <= 0f || height <= 0f) {
            val viewBox = svg.documentViewBox
            if (viewBox != null && viewBox.width() > 0f && viewBox.height() > 0f) {
                width = viewBox.width(); height = viewBox.height()
            } else {
                width = 256f; height = 256f
            }
        }
        val scale = minOf(512f / width, 512f / height, 1f)
        val outW = (width * scale).toInt().coerceIn(1, 512)
        val outH = (height * scale).toInt().coerceIn(1, 512)
        val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        svg.documentWidth = outW.toFloat()
        svg.documentHeight = outH.toFloat()
        svg.renderToCanvas(canvas)
        bitmap
    }.getOrNull()

    private fun decodeBytes(bytes: ByteArray, maxDimension: Int = 512): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 8192 || bounds.outHeight > 8192) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDimension) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
