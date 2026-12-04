package app.coverrelay.core

import java.util.concurrent.atomic.AtomicInteger

/** How far one slow step has got. [check] throws once nobody wants the result, which stops the reading. */
class Progress(val label: String = "", private val check: () -> Unit = {}) {
    private val count = AtomicInteger()
    private val finished = AtomicInteger()
    /** How many folders (or games) this step has to get through. */
    @Volatile var total = 0
    @Volatile var done = false

    fun read(n: Int) { check(); count.addAndGet(n) }
    fun finishedOne() { finished.incrementAndGet() }
    fun now() = Step(label, count.get(), if (done) 1f else if (total == 0) 0f else finished.get() / total.toFloat())
}

data class Step(val label: String, val count: Int, val fraction: Float) {
    val done get() = fraction >= 1f
}
