package app.duxludi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkTest {
    private val line = Mark(2, Mark.Shape.PEN, 0xFFFF3B30.toInt(), listOf(Spot(0.1f, 0.1f), Spot(0.5f, 0.1f)))

    @Test fun survivesSaving() {
        val label = Mark(0, Mark.Shape.LABEL, -1, listOf(Spot(0.25f, 0.75f)), "Key \"A\" & chest")
        assertEquals(listOf(line, label), Mark.read(Mark.write(listOf(line, label))))
        assertEquals(emptyList<Mark>(), Mark.read(Mark.write(emptyList())))
    }

    @Test fun eraserHitsNearALineButNotFarFromIt() {
        assertTrue(line.hit(Spot(0.3f, 0.11f), 1000f, 1000f, 20f))
        assertFalse(line.hit(Spot(0.3f, 0.2f), 1000f, 1000f, 20f))
        assertFalse(line.hit(Spot(0.6f, 0.1f), 1000f, 1000f, 20f))
    }

    @Test fun eraserWorksOnShapesDrawnBackwards() {
        val box = Mark(0, Mark.Shape.BOX, 0, listOf(Spot(0.8f, 0.8f), Spot(0.6f, 0.6f)))
        assertTrue(box.hit(Spot(0.7f, 0.7f), 500f, 500f, 5f))
        assertFalse(box.hit(Spot(0.4f, 0.7f), 500f, 500f, 5f))
    }

    @Test fun thinningKeepsBothEnds() {
        val dense = List(1000) { Spot(it / 10000f, 0f) }
        val thin = Mark.thin(dense)
        assertTrue(thin.size < 100)
        assertEquals(dense.first(), thin.first())
        assertEquals(dense.last(), thin.last())
    }
}
