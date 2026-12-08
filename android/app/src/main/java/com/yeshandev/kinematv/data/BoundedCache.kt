package com.yeshandev.kinematv.data

/**
 * An in-memory cache that keeps the [max] entries used last, so a long session
 * of browsing doesn't hold every title it passed over. Safe to share between threads.
 */
class BoundedCache<K : Any, V : Any>(private val max: Int) {
    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>) = size > max
    }

    @Synchronized operator fun get(key: K): V? = map[key]

    @Synchronized operator fun set(key: K, value: V) {
        map[key] = value
    }

    @Synchronized fun containsKey(key: K): Boolean = map.containsKey(key)

    /** The cached value, else [make]'s, kept. [make] runs while the cache is locked, so keep it short. */
    @Synchronized fun getOrPut(key: K, make: () -> V): V = map.getOrPut(key, make)

    val size: Int @Synchronized get() = map.size
}
