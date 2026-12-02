package com.kai.harness.service

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Drafts waiting for the user's approval. Kept in memory only. */
object PendingReplies {

    data class Item(
        val id: Int,
        val notificationKey: String,
        val appPackage: String,
        val appLabel: String,
        val sender: String,
        val incoming: String,
        val reply: String
    )

    private val items = ConcurrentHashMap<Int, Item>()
    private val counter = AtomicInteger(5000)

    fun add(item: Item) {
        items[item.id] = item
    }

    fun nextId(): Int = 10000 + counter.incrementAndGet()

    fun get(id: Int): Item? = items[id]

    fun remove(id: Int): Item? = items.remove(id)

    fun clear() = items.clear()
}
