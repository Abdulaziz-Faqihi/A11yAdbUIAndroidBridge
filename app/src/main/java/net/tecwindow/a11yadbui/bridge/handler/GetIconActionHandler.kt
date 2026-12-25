package net.tecwindow.a11yadbui.bridge.handler

import net.tecwindow.a11yadbui.bridge.apps.repository.ApplicationRepository
import net.tecwindow.a11yadbui.bridge.icons.cache.IconCache
import net.tecwindow.a11yadbui.bridge.icons.model.IconCacheKey
import net.tecwindow.a11yadbui.bridge.icons.provider.IconProvider
import net.tecwindow.a11yadbui.bridge.protocol.ActionName
import net.tecwindow.a11yadbui.bridge.protocol.BinaryIconFrame
import net.tecwindow.a11yadbui.bridge.protocol.BridgeException
import net.tecwindow.a11yadbui.bridge.protocol.BridgeRequest
import net.tecwindow.a11yadbui.bridge.protocol.BridgeResponse
import net.tecwindow.a11yadbui.bridge.protocol.ErrorCode
import net.tecwindow.a11yadbui.bridge.protocol.InvalidArgumentException
import org.json.JSONObject

class GetIconActionHandler(
    private val repository: ApplicationRepository,
    private val iconProvider: IconProvider,
    private val iconCache: IconCache
) : ActionHandler {

    override val actionName: String = ActionName.GET_ICON

    override suspend fun handle(request: BridgeRequest): ActionExecutionResult {
        val packageName = request.requirePackageName()

        var requestedSize = 96
        if (request.payload.has("requested_size")) {
            val sizeObj = request.payload.get("requested_size")
            if (sizeObj !is Number || sizeObj.toDouble() != sizeObj.toInt().toDouble()) {
                throw InvalidArgumentException(
                    message = "Field 'requested_size' must be an integer between 16 and 512.",
                    requestId = request.requestId,
                    action = actionName
                )
            }
            requestedSize = sizeObj.toInt()
            if (requestedSize < 16 || requestedSize > 512) {
                throw InvalidArgumentException(
                    message = "Field 'requested_size' must be an integer between 16 and 512 (got $requestedSize).",
                    requestId = request.requestId,
                    action = actionName
                )
            }
        }

        var preferredFormat = "webp"
        if (request.payload.has("preferred_format")) {
            val formatObj = request.payload.get("preferred_format")
            if (formatObj !is String) {
                throw InvalidArgumentException(
                    message = "Field 'preferred_format' must be a string ('webp' or 'png').",
                    requestId = request.requestId,
                    action = actionName
                )
            }
            preferredFormat = formatObj.lowercase()
            if (preferredFormat != "webp" && preferredFormat != "png") {
                throw InvalidArgumentException(
                    message = "Field 'preferred_format' must be either 'webp' or 'png' (got '$formatObj').",
                    requestId = request.requestId,
                    action = actionName
                )
            }
        }

        // icon_id identifies the app version's icon, not a size or format. Clients must cache per
        // (icon_id, size, format) and only send if_none_match for a variant they already hold.
        val ifNoneMatch = if (request.payload.has("if_none_match") && !request.payload.isNull("if_none_match")) {
            val matchObj = request.payload.get("if_none_match")
            if (matchObj !is String) {
                throw InvalidArgumentException(
                    message = "Field 'if_none_match' must be a string or null.",
                    requestId = request.requestId,
                    action = actionName
                )
            }
            matchObj.trim().ifEmpty { null }
        } else {
            null
        }

        val appDetails = repository.getAppDetails(packageName)
            ?: throw BridgeException(
                code = ErrorCode.APP_NOT_FOUND,
                message = "Application '$packageName' is not installed on device.",
                details = JSONObject().apply {
                    put("package_name", packageName)
                },
                requestId = request.requestId,
                action = actionName
            )

        val iconId = appDetails.iconId

        if (ifNoneMatch != null && ifNoneMatch == iconId) {
            val payload = JSONObject().apply {
                put("not_modified", true)
                put("icon_id", iconId)
            }
            return ActionExecutionResult.Json(
                BridgeResponse.success(
                    requestId = request.requestId,
                    action = actionName,
                    payload = payload
                )
            )
        }

        val cacheKey = IconCacheKey(iconId = iconId, size = requestedSize, format = preferredFormat)
        val cached = iconCache.get(cacheKey)

        val iconData = if (cached != null) {
            cached
        } else {
            val loaded = iconProvider.loadIcon(
                packageName = packageName,
                requestedSize = requestedSize,
                format = preferredFormat,
                iconId = iconId
            ) ?: throw BridgeException(
                code = ErrorCode.ICON_NOT_FOUND,
                message = "Could not load icon for package '$packageName'.",
                details = JSONObject().apply {
                    put("package_name", packageName)
                },
                requestId = request.requestId,
                action = actionName
            )
            iconCache.put(cacheKey, loaded)
            loaded
        }

        val binaryIconFrame = BinaryIconFrame(
            requestId = request.requestId,
            mimeType = iconData.mimeType,
            width = iconData.width,
            height = iconData.height,
            iconId = iconData.iconId,
            imageBytes = iconData.imageBytes
        )

        return ActionExecutionResult.Binary(binaryIconFrame.toBridgeFrame())
    }
}
