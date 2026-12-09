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
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap
    }
}
