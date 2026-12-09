package net.tecwindow.a11yadbui.bridge

import net.tecwindow.a11yadbui.bridge.apps.model.AppFilter
import net.tecwindow.a11yadbui.bridge.apps.model.AppItem
import net.tecwindow.a11yadbui.bridge.apps.model.applySorting
import net.tecwindow.a11yadbui.bridge.handler.requirePackageName
import net.tecwindow.a11yadbui.bridge.protocol.BridgeFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.InvalidArgumentException
import net.tecwindow.a11yadbui.bridge.protocol.InvalidRequestException
import net.tecwindow.a11yadbui.bridge.protocol.JsonProtocolCodec
import net.tecwindow.a11yadbui.bridge.protocol.ProtocolConstants
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class RequestValidationTest {

    private fun filter(json: String) = AppFilter.fromJsonObject(JSONObject(json))

    private fun decode(json: String): BridgeRequest = JsonProtocolCodec.decodeRequest(
        BridgeFrame(ProtocolConstants.FRAME_JSON, json.toByteArray(Charsets.UTF_8))
    )

    private fun requestWithId(id: String) =
        JSONObject().put("version", 1).put("request_id", id).put("type", "request").put("action", "ping").toString()

    @Test
    fun testSystemScopeAliasesExcludeUserApps() {
        for (json in listOf("""{"system_only":true}""", """{"filter":"system"}""", """{"scope":"SYSTEM_ONLY"}""")) {
            assertTrue(json, filter(json).includeSystem)
            assertFalse(json, filter(json).includeUser)
        }
    }

    @Test
    fun testUserScopeAliasesExcludeSystemApps() {
        for (json in listOf(
            """{"include_system":false}""", """{"user_only":true}""", """{"filter":"user"}""", """{"scope":"USER_ONLY"}"""
        )) {
            assertFalse(json, filter(json).includeSystem)
            assertTrue(json, filter(json).includeUser)
        }
    }

    @Test
    fun testContradictoryOrInvalidScopesAreRejected() {
        for (json in listOf(
            """{"include_system":false,"system_only":true}""",
            """{"include_system":true,"user_only":true}""",
            """{"scope":"everything"}""",
            """{"system_only":"yes"}"""
        )) {
            assertThrows(json, InvalidArgumentException::class.java) { filter(json) }
        }
    }

    @Test
    fun testRequestIdMustFitABinaryFrame() {
        for (id in listOf("\u0637\u0644\u0628", "x".repeat(256), "line\nbreak")) {
            assertThrows(InvalidRequestException::class.java) { decode(requestWithId(id)) }
        }
        assertEquals(255, decode(requestWithId("x".repeat(255))).requestId.length)
    }

    @Test
    fun testPayloadMustBeAnObject() {
        assertThrows(InvalidRequestException::class.java) {
            decode("""{"version":1,"request_id":"1","type":"request","action":"ping","payload":[]}""")
        }
    }

    @Test
    fun testPackageNameMustBeAString() {
        val request = BridgeRequest(1, "1", "request", "get_app", JSONObject().put("package_name", 5))
        assertThrows(InvalidArgumentException::class.java) { request.requirePackageName() }
    }

    @Test
    fun testLabelsFollowLocaleOrder() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val apps = listOf("Zebra", "\u00c4pfel", "birne").map { AppItem("p.$it", it, "1", 1, false, true, "i") }
            assertEquals(listOf("\u00c4pfel", "birne", "Zebra"), apps.applySorting(AppFilter()).map { it.label })
        } finally {
            Locale.setDefault(previous)
        }
    }
}
