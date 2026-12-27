package dev.drnux

/** IDs stay stable when Android reorders pointers. Coordinates are surface pixels. */
class TouchRouter(private val send: (Int, Int, Float, Float, Long) -> Unit) {
    private val active = mutableSetOf<Int>()
    fun down(id: Int, x: Float, y: Float, time: Long) {
        if (active.add(id)) send(id, 0, x, y, time)
    }
    fun move(id: Int, x: Float, y: Float, time: Long) {
        if (id in active) send(id, 2, x, y, time)
    }
    fun up(id: Int, x: Float, y: Float, time: Long) {
        if (active.remove(id)) {
            send(id, 2, x, y, time)
            send(id, 1, x, y, time)
        }
    }
    fun cancel(time: Long) {
        active.forEach { send(it, 3, 0f, 0f, time) }
        active.clear()
    }
}
