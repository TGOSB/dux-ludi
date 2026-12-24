package app.duxludi

import androidx.compose.ui.unit.Constraints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PagesTest {
    @Test fun tallMapsStayWithinWhatComposeCanLayOut() {
        for (width in listOf(1080f, 1240f, 1920f)) for (shape in listOf(0.01f, 0.05f, 0.2f, 0.7f, 5f)) {
            val zoom = mostZoom(width, listOf(shape, 1f))
            Constraints.fixed((width * zoom).toInt(), (width * zoom / shape).toInt())
        }
        assertEquals(8f, mostZoom(1240f, listOf(0.7f)))
        // What used to happen at full zoom on a tall map.
        assertThrows(IllegalArgumentException::class.java) { Constraints.fixed(1240 * 8, 1240 * 8 * 20) }
    }
}
