package moe.meorion.filebox

import org.junit.Assert.*
import org.junit.Test

class TabMotionTest {
    @Test fun capsuleFillsEachTabWithTwoDpInsets() {
        for (width in listOf(320f, 402f, 480f)) {
            val tab = (width - 131f) / 2
            for (index in 0..1) {
                val g = TabMotion(index).geometry(width, 124f)
                assertEquals(26 + tab * index + 2, g.ends[0] - g.radii[0], .001f)
                assertEquals(26 + tab * (index + 1) - 2, g.ends[2] + g.radii[1], .001f)
            }
        }
    }

    @Test fun dragResistsOverscrollAndSettles() {
        val motion = TabMotion()
        assertTrue(motion.drag(1.4))
        assertEquals(1.1, motion.head.target, 1e-10)
        repeat(6) { motion.advance(1.0 / 60) }
        assertTrue(motion.head.x > motion.tail.x)
        motion.release()
        repeat(240) { motion.advance(1.0 / 60) }
        assertFalse(motion.advance(.016))
        assertEquals(1.0, motion.page.x, .0001)
        assertEquals(0.0, motion.lift.x, .0001)
    }

    @Test fun sameSubstepsAt60And120Hz() {
        fun simulate(hz: Int) = TabMotion().apply {
            drag(1.0)
            repeat(hz / 4) { advance(1.0 / hz) }
        }
        val a = simulate(60)
        val b = simulate(120)
        assertEquals(a.head.x, b.head.x, 1e-10)
        assertEquals(a.tail.x, b.tail.x, 1e-10)
        assertEquals(a.bump.x, b.bump.x, 1e-10)
    }
}
