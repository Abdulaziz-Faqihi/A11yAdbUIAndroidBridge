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

/**
 * In-memory LRU cache bounded by total image bytes as well as by entry count.
 *
 * A count alone is not a memory bound: `requested_size` may be up to 512 px, so 200 entries
 * can approach 50 MB inside the bridge process, which a low-memory device will not forgive.
 * Both limits apply; whichever is reached first evicts the least recently used entries.
 */
class MemoryLruIconCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES
) : IconCache {

    private val lock = Any()
    private val lruMap = LinkedHashMap<IconCacheKey, IconData>(16, 0.75f, true)
    private var currentBytes: Long = 0

    /** Total image bytes currently held. */
    val byteSize: Long
        get() = synchronized(lock) { currentBytes }

    override fun get(key: IconCacheKey): IconData? {
        synchronized(lock) {
            return lruMap[key]
        }
    }

    override fun put(key: IconCacheKey, iconData: IconData) {
        synchronized(lock) {
            lruMap.put(key, iconData)?.let { currentBytes -= it.imageBytes.size }
            currentBytes += iconData.imageBytes.size
            evictWhileOverBudget()
        }
    }

    override fun remove(iconId: String) {
        synchronized(lock) {
            val iterator = lruMap.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key.iconId == iconId) {
                    currentBytes -= entry.value.imageBytes.size
                    iterator.remove()
                }
            }
        }
    }

    override fun clear() {
        synchronized(lock) {
            lruMap.clear()
            currentBytes = 0
        }
    }

    override fun size(): Int {
        synchronized(lock) {
            return lruMap.size
        }
    }

    /**
     * Drops least recently used entries until both limits are met.
     *
     * The entry just inserted is always kept, even on its own larger than the budget: the
     * caller is about to send it, and an empty cache that never answers would be worse than
     * briefly exceeding the bound.
     */
    private fun evictWhileOverBudget() {
        while (lruMap.size > 1 && (lruMap.size > maxEntries || currentBytes > maxBytes)) {
            val iterator = lruMap.entries.iterator()
            if (!iterator.hasNext()) return
            val eldest = iterator.next()
            currentBytes -= eldest.value.imageBytes.size
            iterator.remove()
        }
    }

    private companion object {
        const val DEFAULT_MAX_ENTRIES = 200

        /** 8 MB: comfortably more than one screen of icons, far below a low-memory ceiling. */
        const val DEFAULT_MAX_BYTES = 8L * 1024 * 1024
    }
}
