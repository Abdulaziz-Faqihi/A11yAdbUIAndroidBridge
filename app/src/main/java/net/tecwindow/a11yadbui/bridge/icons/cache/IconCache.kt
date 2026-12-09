package net.tecwindow.a11yadbui.bridge.icons.cache

import net.tecwindow.a11yadbui.bridge.icons.model.IconCacheKey
import net.tecwindow.a11yadbui.bridge.icons.model.IconData

interface IconCache {
    fun get(key: IconCacheKey): IconData?
    fun put(key: IconCacheKey, iconData: IconData)
    fun remove(iconId: String)
    fun clear()
    fun size(): Int
}

class MemoryLruIconCache(
    private val maxEntries: Int = 200
) : IconCache {

    private val lock = Any()
    private val lruMap = object : LinkedHashMap<IconCacheKey, IconData>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<IconCacheKey, IconData>?): Boolean {
            return size > maxEntries
        }
    }

    override fun get(key: IconCacheKey): IconData? {
        synchronized(lock) {
            return lruMap[key]
        }
    }

    override fun put(key: IconCacheKey, iconData: IconData) {
        synchronized(lock) {
            lruMap[key] = iconData
        }
    }

    override fun remove(iconId: String) {
        synchronized(lock) {
            val iterator = lruMap.keys.iterator()
            while (iterator.hasNext()) {
                val key = iterator.next()
                if (key.iconId == iconId) {
                    iterator.remove()
                }
            }
        }
    }

    override fun clear() {
        synchronized(lock) {
            lruMap.clear()
        }
    }

    override fun size(): Int {
        synchronized(lock) {
            return lruMap.size
        }
    }
}
