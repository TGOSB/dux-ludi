package app.duxludi

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class Spot(val x: Float, val y: Float)

/**
 * Something drawn on a page. Points are fractions of the page's width and height, so marks stay put at any zoom.
 * A box or circle has two points, its corners. A label has one.
 */
data class Mark(val page: Int, val shape: Shape, val color: Int, val points: List<Spot>, val text: String = "") {
    enum class Shape { PEN, BOX, CIRCLE, LABEL }

    /** Whether a touch at [at] hits the mark. Sizes are in pixels, and [reach] is how near counts. */
    fun hit(at: Spot, width: Float, height: Float, reach: Float): Boolean {
        val x = at.x * width
        val y = at.y * height
        val p = points.map { Spot(it.x * width, it.y * height) }
        return when (shape) {
            Shape.PEN -> p.size == 1 && hypot(p[0].x - x, p[0].y - y) <= reach || p.zipWithNext().any { (a, b) -> distance(x, y, a, b) <= reach }
            // The label's text runs to the right of its dot.
            Shape.LABEL -> x >= p[0].x - reach && x <= p[0].x + reach * (1 + text.length * 0.45f) && y >= p[0].y - reach && y <= p[0].y + reach
            Shape.BOX, Shape.CIRCLE -> {
                val inX = x in min(p[0].x, p[1].x) - reach..max(p[0].x, p[1].x) + reach
                val inY = y in min(p[0].y, p[1].y) - reach..max(p[0].y, p[1].y) + reach
                inX && inY
            }
        }
    }

    companion object {
        private fun distance(x: Float, y: Float, a: Spot, b: Spot): Float {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val length = dx * dx + dy * dy
            val t = if (length == 0f) 0f else (((x - a.x) * dx + (y - a.y) * dy) / length).coerceIn(0f, 1f)
            return hypot(x - (a.x + t * dx), y - (a.y + t * dy))
        }

        /** Drops points that are too close together to see, so long strokes stay small on disk. */
        fun thin(points: List<Spot>, gap: Float = 0.0015f): List<Spot> {
            if (points.size < 3) return points
            val out = mutableListOf(points.first())
            for (p in points.subList(1, points.size - 1)) if (hypot(p.x - out.last().x, p.y - out.last().y) >= gap) out += p
            return out + points.last()
        }

        fun write(marks: List<Mark>): String = JSONArray(marks.map { m ->
            JSONObject().put("page", m.page).put("shape", m.shape.name).put("color", m.color).put("text", m.text)
                .put("points", JSONArray(m.points.flatMap { listOf(it.x.toDouble(), it.y.toDouble()) }))
        }).toString()

        private fun shapeOf(name: String) = Shape.entries.firstOrNull { it.name == name } ?: throw JSONException("Unknown mark: $name")

        fun read(text: String): List<Mark> {
            val all = JSONArray(text)
            return List(all.length()) { i ->
                val o = all.getJSONObject(i)
                val p = o.getJSONArray("points")
                Mark(
                    o.getInt("page"), shapeOf(o.getString("shape")), o.getInt("color"),
                    List(p.length() / 2) { Spot(p.getDouble(it * 2).toFloat(), p.getDouble(it * 2 + 1).toFloat()) }, o.optString("text"),
                )
            }
        }
    }
}

/** The marks of each open guide. Kept beside the guide's file, so backups include them, and shared by both screens. */
object MarkStore {
    private val open = mutableMapOf<String, SnapshotStateList<Mark>>()
    private fun file(guideId: String) = File(Library.guideDir(guideId), "marks.json")

    fun of(guideId: String): SnapshotStateList<Mark> = open.getOrPut(guideId) {
        val f = file(guideId)
        val saved = try {
            if (f.exists()) Mark.read(f.readText()) else emptyList()
        } catch (e: JSONException) {
            // Keep the unreadable file instead of saving over it.
            f.renameTo(File(f.path + ".damaged"))
            emptyList()
        }
        mutableStateListOf<Mark>().also { it += saved }
    }

    fun save(guideId: String) {
        val text = Mark.write(of(guideId))
        Library.inBackground {
            if (Library.guideDirExists(guideId)) {
                try {
                    SafeFile.write(file(guideId), text)
                } catch (e: IOException) {
                    // Usually a full disk. The marks saved before are untouched.
                }
            }
        }
    }

    /** After a restore, the files on disk are different ones. */
    fun forgetAll() = open.clear()
}
