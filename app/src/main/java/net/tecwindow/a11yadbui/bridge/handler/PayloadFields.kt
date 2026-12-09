package net.tecwindow.a11yadbui.bridge.handler

import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.InvalidArgumentException

/** Returns the trimmed `package_name`, or throws if it is missing, blank or not a string. */
internal fun BridgeRequest.requirePackageName(): String {
    val packageName = (payload.opt("package_name") as? String)?.trim()
    if (packageName.isNullOrEmpty()) {
        throw InvalidArgumentException(
            message = "Field 'package_name' is required and must be a non-empty string.",
            requestId = requestId,
            action = action
        )
    }
    return packageName
}
