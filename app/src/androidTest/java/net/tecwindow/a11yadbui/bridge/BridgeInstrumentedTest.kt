package net.tecwindow.a11yadbui.bridge

import android.graphics.BitmapFactory
import android.net.LocalSocket
import android.net.LocalSocketAddress
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.tecwindow.a11yadbui.bridge.apps.model.AppFilter
import net.tecwindow.a11yadbui.bridge.apps.repository.AndroidApplicationRepository
import net.tecwindow.a11yadbui.bridge.device.AndroidDeviceInfoProvider
import net.tecwindow.a11yadbui.bridge.handler.ActionDispatcher
import net.tecwindow.a11yadbui.bridge.handler.PingActionHandler
import net.tecwindow.a11yadbui.bridge.icons.provider.AndroidIconProvider
import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.FrameReader
import net.tecwindow.a11yadbui.bridge.protocol.FrameWriter
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import net.tecwindow.a11yadbui.bridge.transport.LocalSocketServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class BridgeInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repository = AndroidApplicationRepository(context)

    @Test
    fun repositoryListsAndDescribesApps() = runBlocking {
        val packages = repository.getInstalledApps(AppFilter()).map { it.packageName }
        assertTrue(context.packageName in packages)
        assertTrue("com.android.settings" in packages)
        assertTrue(repository.getInstalledApps(AppFilter(includeUser = false)).all { it.isSystemApp })

        assertEquals(context.packageName, repository.getAppDetails(context.packageName)?.packageName)
        assertNull(repository.getAppDetails("net.tecwindow.not.installed"))

        val visibility = repository.getAppPermissions(context.packageName)!!.requestedPermissions
            .single { it.permission == "android.permission.QUERY_ALL_PACKAGES" }
        assertTrue(visibility.granted)
    }

    @Test
    fun iconsAreRenderedInBothFormats() {
        for (format in listOf("png", "webp")) {
            val icon = AndroidIconProvider(context).loadIcon(context.packageName, 64, format, "id")
            assertNotNull(icon)
            assertEquals("image/$format", icon!!.mimeType)
            val bitmap = BitmapFactory.decodeByteArray(icon.imageBytes, 0, icon.imageBytes.size)
            assertEquals(64, bitmap.width)
            assertEquals(64, bitmap.height)
        }
    }

    @Test
    fun serverAnswersOnARealLocalSocketAndReleasesItsName() {
        val name = "a11yadbui_bridge_test"
        val dispatcher = ActionDispatcher(PingActionHandler(AndroidDeviceInfoProvider(context)))

        // The second round fails to bind if stop() leaves the first socket open.
        repeat(2) {
            val server = LocalSocketServer(dispatcher, name)
            server.start()
            LocalSocket().use { client ->
                client.connect(LocalSocketAddress(name))
                client.soTimeout = 5_000
                val ping = """{"version":1,"request_id":"p","type":"request","action":"ping","payload":{}}"""
                FrameWriter(client.outputStream)
                    .writeFrame(BridgeFrame(ProtocolConstants.FRAME_JSON, ping.toByteArray()))
                val reader = FrameReader(client.inputStream)
                assertTrue("pong" in String(reader.readFrame()!!.payload))

                server.stop()
                // The server side must be closed, not left blocked in a read.
                assertNull(try { reader.readFrame() } catch (_: IOException) { null })
            }
            waitUntilRefused(name)
        }
    }

    private fun waitUntilRefused(name: String) {
        val deadline = System.nanoTime() + 5_000_000_000
        while (System.nanoTime() < deadline) {
            try {
                LocalSocket().use { it.connect(LocalSocketAddress(name)) }
            } catch (_: IOException) {
                return
            }
            Thread.sleep(20)
        }
        throw AssertionError("The socket still accepts connections after stop()")
    }
}
