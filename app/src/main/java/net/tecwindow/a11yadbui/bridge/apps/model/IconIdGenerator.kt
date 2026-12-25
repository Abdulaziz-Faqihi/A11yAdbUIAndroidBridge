package net.tecwindow.a11yadbui.bridge.apps.model

import java.security.MessageDigest

object IconIdGenerator {
    /**
     * Generates a deterministic icon cache hash:
     * icon_id = "sha256:" + SHA256(packageName + "|" + versionCode + "|" + lastUpdateTime)
     */
    fun generate(packageName: String, versionCode: Long, lastUpdateTimeMs: Long): String {
        val input = "$packageName|$versionCode|$lastUpdateTimeMs"
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        val hexString = hashBytes.joinToString("") { "%02x".format(it) }
        return "sha256:$hexString"
    }
}
