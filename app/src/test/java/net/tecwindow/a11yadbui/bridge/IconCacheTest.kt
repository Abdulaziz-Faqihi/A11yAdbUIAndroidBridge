package net.tecwindow.a11yadbui.bridge

import net.tecwindow.a11yadbui.bridge.icons.cache.MemoryLruIconCache
import net.tecwindow.a11yadbui.bridge.icons.model.IconCacheKey
import net.tecwindow.a11yadbui.bridge.icons.model.IconData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class IconCacheTest {

    @Test
    fun testCachePutAndGet() {
        val cache = MemoryLruIconCache(maxEntries = 10)
        val key = IconCacheKey("icon-1", 96, "webp")
        val data = IconData(
            mimeType = "image/webp",
            width = 96,
            height = 96,
            iconId = "icon-1",
            imageBytes = byteArrayOf(1, 2, 3)
        )

        assertNull(cache.get(key))
        cache.put(key, data)

        val retrieved = cache.get(key)
        assertNotNull(retrieved)
        assertEquals("image/webp", retrieved!!.mimeType)
        assertEquals(96, retrieved.width)
        assertEquals(96, retrieved.height)
        assertEquals("icon-1", retrieved.iconId)
        assertArrayEquals(byteArrayOf(1, 2, 3), retrieved.imageBytes)
    }

    @Test
    fun testCacheDifferentiatesSizesAndFormats() {
        val cache = MemoryLruIconCache(maxEntries = 10)
        val key96Webp = IconCacheKey("icon-1", 96, "webp")
        val key128Webp = IconCacheKey("icon-1", 128, "webp")
        val key96Png = IconCacheKey("icon-1", 96, "png")

        val data96Webp = IconData("image/webp", 96, 96, "icon-1", byteArrayOf(1))
        val data128Webp = IconData("image/webp", 128, 128, "icon-1", byteArrayOf(2))
        val data96Png = IconData("image/png", 96, 96, "icon-1", byteArrayOf(3))

        cache.put(key96Webp, data96Webp)
        cache.put(key128Webp, data128Webp)
        cache.put(key96Png, data96Png)

        assertEquals(3, cache.size())
        assertArrayEquals(byteArrayOf(1), cache.get(key96Webp)?.imageBytes)
        assertArrayEquals(byteArrayOf(2), cache.get(key128Webp)?.imageBytes)
        assertArrayEquals(byteArrayOf(3), cache.get(key96Png)?.imageBytes)
    }

    @Test
    fun testLruEvictionWhenCapacityExceeded() {
        val cache = MemoryLruIconCache(maxEntries = 2)

        val key1 = IconCacheKey("icon-1", 96, "webp")
        val key2 = IconCacheKey("icon-2", 96, "webp")
        val key3 = IconCacheKey("icon-3", 96, "webp")

        cache.put(key1, IconData("image/webp", 96, 96, "icon-1", byteArrayOf(1)))
        cache.put(key2, IconData("image/webp", 96, 96, "icon-2", byteArrayOf(2)))

        // Access key1 so key2 becomes eldest
        cache.get(key1)

        // Insert key3 -> key2 should be evicted
        cache.put(key3, IconData("image/webp", 96, 96, "icon-3", byteArrayOf(3)))

        assertEquals(2, cache.size())
        assertNotNull(cache.get(key1))
        assertNull(cache.get(key2))
        assertNotNull(cache.get(key3))
    }

    @Test
    fun testRemoveByIconId() {
        val cache = MemoryLruIconCache(maxEntries = 10)
        val key96 = IconCacheKey("icon-1", 96, "webp")
        val key128 = IconCacheKey("icon-1", 128, "png")
        val otherKey = IconCacheKey("icon-2", 96, "webp")

        cache.put(key96, IconData("image/webp", 96, 96, "icon-1", byteArrayOf(1)))
        cache.put(key128, IconData("image/png", 128, 128, "icon-1", byteArrayOf(2)))
        cache.put(otherKey, IconData("image/webp", 96, 96, "icon-2", byteArrayOf(3)))

        assertEquals(3, cache.size())

        cache.remove("icon-1")

        assertEquals(1, cache.size())
        assertNull(cache.get(key96))
        assertNull(cache.get(key128))
        assertNotNull(cache.get(otherKey))
    }

    @Test
    fun testClear() {
        val cache = MemoryLruIconCache(maxEntries = 10)
        cache.put(IconCacheKey("icon-1", 96, "webp"), IconData("image/webp", 96, 96, "icon-1", byteArrayOf(1)))
        assertEquals(1, cache.size())

        cache.clear()
        assertEquals(0, cache.size())
    }
}
