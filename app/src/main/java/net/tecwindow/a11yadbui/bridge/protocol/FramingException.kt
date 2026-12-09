package net.tecwindow.a11yadbui.bridge.protocol

import java.io.IOException

class FramingException(
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)
