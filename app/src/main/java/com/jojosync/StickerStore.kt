package com.jojosync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Base64
import java.io.File
import java.io.FileOutputStream

// Cikartmalari uygulamanin kendi klasorunde saklar (256 px webp)
object StickerStore {

    private fun dir(ctx: Context): File = File(ctx.filesDir, "stickers").apply { mkdirs() }

    fun list(ctx: Context): List<File> =
        dir(ctx).listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun add(ctx: Context, uri: Uri): Boolean {
        return try {
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: return false
            val f = File(dir(ctx), "s_${System.currentTimeMillis()}_${(0..99999).random()}.webp")
            FileOutputStream(f).use { out -> scale(bmp, 256).compress(webp(), 85, out) }
            true
        } catch (e: Exception) {
            false
        }
    }

    // Gelen cikartmayi da koleksiyona ekle (ayni olani tekrar kaydetme)
    fun saveReceived(ctx: Context, dataUrl: String): File? {
        return try {
            val bytes = Base64.decode(dataUrl.substringAfter(","), Base64.DEFAULT)
            val f = File(dir(ctx), "r_${bytes.contentHashCode()}.webp")
            if (!f.exists()) f.writeBytes(bytes)
            f
        } catch (e: Exception) {
            null
        }
    }

    fun delete(f: File) {
        f.delete()
    }

    fun load(f: File): Bitmap? = BitmapFactory.decodeFile(f.path)

    fun toDataUrl(f: File): String =
        "data:image/webp;base64," + Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)

    private fun scale(b: Bitmap, max: Int): Bitmap {
        val s = max.toFloat() / maxOf(b.width, b.height)
        if (s >= 1f) return b
        return Bitmap.createScaledBitmap(
            b, (b.width * s).toInt().coerceAtLeast(1), (b.height * s).toInt().coerceAtLeast(1), true
        )
    }

    @Suppress("DEPRECATION")
    private fun webp(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
}
