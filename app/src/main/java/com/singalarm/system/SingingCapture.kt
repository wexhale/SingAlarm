package com.singalarm.system

/** Main-thread ownership of one recording attempt, including its pending callbacks. */
internal class SingingCapture<T : Any>(private val release: (T) -> Unit) {
    private var owner: T? = null
    val started get() = owner != null
    var active = false
        private set

    fun begin(attempt: T, promote: () -> Unit) {
        if (started) return
        promote()
        owner = attempt
    }

    fun owns(attempt: T) = owner === attempt

    fun onAudio(attempt: T, unlocked: Boolean, publish: () -> Unit, finish: () -> Unit) {
        if (!owns(attempt)) return
        active = true
        publish()
        if (unlocked) finish()
    }

    fun stop() {
        val previous = owner
        owner = null
        active = false
        previous?.let(release)
    }
}
