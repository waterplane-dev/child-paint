package com.childpaint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How far a picked photo is shrunk while decoding. Too little and a huge or very
 * long picture runs the app out of memory; too much and the photo on the paper
 * goes soft.
 */
class PhotoPaperTest {

    private val canvasW = 1080
    private val canvasH = 2000

    /** Width and height the photo occupies once letterboxed onto the canvas. */
    private fun fitted(w: Int, h: Int): Pair<Float, Float> {
        val scale = minOf(canvasW / w.toFloat(), canvasH / h.toFloat())
        return w * scale to h * scale
    }

    private fun assertSharpAndBounded(w: Int, h: Int) {
        val sample = PhotoPaper.sampleSize(w, h, canvasW, canvasH)
        val (fw, fh) = fitted(w, h)
        val dw = w / sample
        val dh = h / sample
        assertTrue("$w x $h decoded at $dw x $dh is softer than $fw x $fh", dw >= fw.toInt() && dh >= fh.toInt())
        assertTrue("$w x $h decoded at $dw x $dh is over twice the canvas", dw <= 2 * canvasW && dh <= 2 * canvasH)
    }

    @Test
    fun aLongPanoramaIsShrunkInsteadOfDecodedWhole() {
        assertSharpAndBounded(50_000, 2_000)
        assertSharpAndBounded(2_000, 50_000)
    }

    @Test
    fun anOrdinaryCameraPhotoStaysSharp() {
        assertSharpAndBounded(4_000, 3_000)
        assertSharpAndBounded(3_000, 4_000)
        assertSharpAndBounded(12_000, 9_000)
    }

    @Test
    fun aPhotoSmallerThanTheCanvasIsNotShrunk() {
        assertEquals(1, PhotoPaper.sampleSize(640, 480, canvasW, canvasH))
    }
}
