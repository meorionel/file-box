package moe.meorion.filebox

import kotlin.math.*

// Port of stringers.io/motion/code/expo/liquid-glass-floating-tabbar.tsx.
// Distances are in tab units for head/tail/page and dp for bar impulses.
internal class TabMotion(initial: Int = 0, count: Int = 2) {
    class Spring(var x: Double, private val w: Double, private val z: Double) {
        var v = 0.0
        var target = x
        fun step(dt: Double) {
            v += (w * w * (target - x) - 2 * z * w * v) * dt
            x += v * dt
        }
        fun settled() = abs(v) < .001 && abs(target - x) < .0001
    }

    val head = Spring(initial.toDouble(), 17.0, .66)
    val tail = Spring(initial.toDouble(), 13.0, .7)
    val lift = Spring(0.0, 15.0, .52)
    val page = Spring(initial.toDouble(), 7.2, .94)
    val bump = Spring(0.0, 14.0, .38)
    val sag = Spring(0.0, 16.0, .42)
    val button = Spring(0.0, 22.0, .45)
    val icons = List(count) { Spring(if (it == initial) 1.0 else 0.0, 20.0, .42) }
    private val springs = listOf(head, tail, lift, page, bump, sag, button) + icons
    var selected = initial
    var touching = false
    var idle = 99.0
    var glide = -1.0
    fun press() { lift.target = 1.0; sag.v += 26 }
    fun release() {
        touching = false
        glide = -1.0
        head.target = selected.toDouble()
        lift.target = 0.0
        sag.v += 34
    }

    fun drag(u: Double): Boolean {
        if (!touching) { touching = true; glide = -1.0; press() }
        val end = icons.lastIndex
        head.target = when {
            u < 0 -> u * .25
            u > end -> end + (u - end) * .25
            else -> u
        }
        val nearest = head.target.roundToInt().coerceIn(0, end)
        val changed = nearest != selected
        selected = nearest
        return changed
    }

    fun advance(elapsed: Double): Boolean {
        val dt = elapsed.coerceIn(0.0, .05)
        val n = max(1, ceil(dt * 480).toInt())
        repeat(n) { simulate(dt / n) }
        return touching || springs.any { !it.settled() }
    }

    private fun simulate(dt: Double) {
        if (glide >= 0) {
            glide = min(1.0, glide + dt / .98)
            val e = glide
            head.target = 1 + 2 * e * e * e * (e * (e * 6 - 15) + 10)
        }
        val previous = head.v
        head.step(dt)
        tail.target = head.x
        tail.step(dt)
        page.target = head.x.coerceIn(-.12, icons.lastIndex + .12)
        page.step(dt)
        lift.step(dt)
        sag.step(dt)
        button.step(dt)
        bump.v += (previous - head.v) * 5.5
        bump.step(dt)
        icons.forEachIndexed { i, icon ->
            icon.target = max(0.0, 1 - abs(head.x - i) * 1.35)
            icon.step(dt)
        }
    }

    fun geometry(width: Float, height: Float): TabGeometry {
        val barWidth = width - 119f
        val tabWidth = (barWidth - 12) / icons.size
        val shift = bump.x.toFloat()
        val grow = lift.x.toFloat()
        val cy = height - 64 + sag.x.toFloat() * .6f
        val x0 = 26 + tabWidth * .5f + shift
        val hx = x0 + tabWidth * head.x.toFloat()
        val lx = x0 + tabWidth * tail.x.toFloat()
        val span = abs(hx - lx)
        // Leave 2 dp per side at rest. Keep the leading end ahead in either direction.
        val halfSpine = max(5 * (1 - .4f * grow), tabWidth / 2 - 28 - 2 - 6 * grow)
        val rest = if (hx < lx) -halfSpine else halfSpine
        val base = 28 + 11 * grow
        val thin = 1 / sqrt(1 + span / 95)
        return TabGeometry(
            floatArrayOf(20 + barWidth / 2 + shift, cy, barWidth / 2 + 1.2f * grow, 34 + 1.2f * grow),
            floatArrayOf(width - 54 + shift * .55f, cy, 34 + button.x.toFloat() * 3, (page.x.toFloat() - 2).coerceIn(0f, 1f)),
            floatArrayOf(lx - rest, cy - 3.5f * grow, hx + rest, cy - 3.5f * grow),
            floatArrayOf(base * thin * (1 - min(.38f, span / 260)), base * (.5f + .5f * thin), grow.coerceIn(0f, 1.2f), 0f)
        )
    }
}

internal class TabGeometry(val bar: FloatArray, val button: FloatArray, val ends: FloatArray, val radii: FloatArray)
