package net.tecwindow.a11yadbui.bridge.icons.provider

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Build
import net.tecwindow.a11yadbui.bridge.icons.model.IconData
import net.tecwindow.a11yadbui.bridge.logging.BridgeLogger
import java.io.ByteArrayOutputStream

class AndroidIconProvider(
    private val context: Context
) : IconProvider {

    override fun loadIcon(packageName: String, requestedSize: Int, format: String, iconId: String): IconData? {
        return try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            val drawable: Drawable = appInfo.loadIcon(pm)

            val bitmap = renderToSquareBitmap(drawable, requestedSize)
            val outputStream = ByteArrayOutputStream()

            val mimeType: String
            try {
                if (format.equals("png", ignoreCase = true)) {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                    mimeType = "image/png"
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, outputStream)
                    } else {
                        @Suppress("DEPRECATION")
                        bitmap.compress(Bitmap.CompressFormat.WEBP, 90, outputStream)
                    }
                    mimeType = "image/webp"
                }
            } finally {
                bitmap.recycle()
            }

            val imageBytes = outputStream.toByteArray()
            IconData(
                mimeType = mimeType,
                width = requestedSize,
                height = requestedSize,
                iconId = iconId,
                imageBytes = imageBytes
            )
        } catch (e: PackageManager.NameNotFoundException) {
            BridgeLogger.w("Package not found for icon loading: $packageName")
            null
        } catch (e: Throwable) {
            BridgeLogger.w("Error loading icon for $packageName: ${e.message}", e)
            null
        }
    }

    private fun renderToSquareBitmap(drawable: Drawable, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val intrinsicW = drawable.intrinsicWidth
        val intrinsicH = drawable.intrinsicHeight
        if (intrinsicW > 0 && intrinsicH > 0 && intrinsicW != intrinsicH) {
            val scale = size.toFloat() / maxOf(intrinsicW, intrinsicH).toFloat()
            val drawW = (intrinsicW * scale).toInt().coerceAtLeast(1)
            val drawH = (intrinsicH * scale).toInt().coerceAtLeast(1)
            val left = (size - drawW) / 2
            val top = (size - drawH) / 2
            drawable.setBounds(left, top, left + drawW, top + drawH)
        } else {
            drawable.setBounds(0, 0, size, size)
        }
        drawable.draw(canvas)
        return bitmap
    }
}
