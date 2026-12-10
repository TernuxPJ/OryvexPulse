package com.oryvex.oryvexpulse

import java.util.concurrent.CopyOnWriteArrayList

object LogBus {
    private val lines = ArrayDeque<String>()
    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()

    @Synchronized
    fun post(msg: String) {
        lines.addLast(msg)
        while (lines.size > 200) lines.removeFirst()
        for (l in listeners) l(msg)
    }

    @Synchronized
    fun clear() {
        lines.clear()
    }

    @Synchronized
    fun snapshot(): String = lines.joinToString("\n")

    fun addListener(cb: (String) -> Unit) { listeners.add(cb) }
    fun removeListener(cb: (String) -> Unit) { listeners.remove(cb) }
}
