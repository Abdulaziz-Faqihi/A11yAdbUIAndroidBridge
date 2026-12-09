package net.tecwindow.a11yadbui.bridge.protocol

class BridgeFrame(
    val type: Byte,
    val payload: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as BridgeFrame

        if (type != other.type) return false
        if (!payload.contentEquals(other.payload)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = type.toInt()
        result = 31 * result + payload.contentHashCode()
        return result
    }

    override fun toString(): String {
        return "BridgeFrame(type=$type, length=${payload.size})"
    }
}
