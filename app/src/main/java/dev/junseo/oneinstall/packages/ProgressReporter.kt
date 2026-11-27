package dev.junseo.oneinstall.packages

/** Keep file I/O callbacks from recomposing the UI for every 64 KiB write. */
internal class ProgressReporter(private val callback: (Float) -> Unit) {
    private var lastTime = 0L
    private var lastValue = -1f
    fun report(value: Float) {
        val progress = value.coerceIn(0f, 1f)
        val now = System.nanoTime()
        if (lastValue < 0 || progress >= 1f || now - lastTime >= 80_000_000L) {
            lastTime = now
            lastValue = progress
            callback(progress)
        }
    }
}
