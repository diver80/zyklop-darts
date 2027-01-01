package dartkamera.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import androidx.camera.core.ImageProxy
import dartkamera.*

/** How a picture was cut out of the upright camera picture of [fullW] x [fullH]; [region] is null for the whole view. */
class Crop(val region: Rect?, val scale: Double, val fullW: Int, val fullH: Int) {
    private fun toFull(p: Pt) = Pt(p.x / scale + (region?.left ?: 0), p.y / scale + (region?.top ?: 0))
    private fun fromFull(p: Pt) = Pt((p.x - (region?.left ?: 0)) * scale, (p.y - (region?.top ?: 0)) * scale)

    private fun box(cal: Calibration, mm: Double): Rect {
        val p = (0 until 36).map { toFull(cal.toImage.map(Board.polar(mm, it * 10.0))) }
        return Rect(p.minOf { it.x }.toInt(), p.minOf { it.y }.toInt(), p.maxOf { it.x }.toInt(), p.maxOf { it.y }.toInt())
    }

    /** The part around the board, or null when it would not show more detail than this picture. */
    fun closer(cal: Calibration): Crop? {
        val r = box(cal, 270.0)
        if (!r.intersect(0, 0, fullW, fullH) || r.width() < 200 || r.height() < 200) return null
        val s = minOf(1.0, LARGEST / maxOf(r.width(), r.height()))
        return if (s > scale * 1.15) Crop(r, s, fullW, fullH) else null
    }

    /** Middle of the board in the whole upright picture, each from 0 to 1. */
    fun middle(cal: Calibration) = toFull(cal.toImage.map(0.0, 0.0)).let { Pt(it.x / fullW, it.y / fullH) }

    /** False when the board has moved towards the edge of the cut-out. */
    fun holds(cal: Calibration) = region?.contains(box(cal, 200.0)) ?: true

    /** The same board position seen in another cut-out. */
    fun move(cal: Calibration, to: Crop) = Calibration.fromHandles(cal.handles.map { to.fromFull(toFull(it)) })

    companion object { const val LARGEST = 1500.0; const val OVERVIEW = 1920.0 }
}

/** Cuts pictures out of the large camera picture without keeping more than one copy of it. Camera thread only. */
class Cutter {
    private var full: Bitmap? = null

    fun cut(p: ImageProxy, wanted: Rect?): Pair<Bitmap, Crop> {
        val plane = p.planes[0]; val w = plane.rowStride / 4
        val f = full?.takeIf { it.width == w && it.height == p.height } ?: Bitmap.createBitmap(w, p.height, Bitmap.Config.ARGB_8888).also { full = it }
        plane.buffer.rewind(); f.copyPixelsFromBuffer(plane.buffer)
        val deg = p.imageInfo.rotationDegrees; val side = deg % 180 != 0
        val fw = if (side) p.height else p.width; val fh = if (side) p.width else p.height
        val region = wanted?.takeIf { it.right <= fw && it.bottom <= fh }; val r = region ?: Rect(0, 0, fw, fh)
        val s = minOf(1.0, (if (region == null) Crop.OVERVIEW else Crop.LARGEST) / maxOf(r.width(), r.height()))
        val q = when (deg) { // the same part in the picture as the sensor delivers it
            90 -> Rect(r.top, fw - r.right, r.bottom, fw - r.left)
            180 -> Rect(fw - r.right, fh - r.bottom, fw - r.left, fh - r.top)
            270 -> Rect(fh - r.bottom, r.left, fh - r.top, r.right)
            else -> r
        }
        val m = Matrix().apply { postScale(s.toFloat(), s.toFloat()); postRotate(deg.toFloat()) }
        val b = Bitmap.createBitmap(f, q.left, q.top, q.width(), q.height(), m, true).let { if (it === f) f.copy(Bitmap.Config.ARGB_8888, false) else it }
        return b to Crop(region, s, fw, fh)
    }
}
