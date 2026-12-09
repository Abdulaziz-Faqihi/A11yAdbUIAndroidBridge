package net.tecwindow.a11yadbui.bridge.icons.provider

import net.tecwindow.a11yadbui.bridge.icons.model.IconData

interface IconProvider {
    fun loadIcon(packageName: String, requestedSize: Int, format: String, iconId: String): IconData?
}
