package com.naivety.zhicolor.ui.components.background

import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchMeshSubdivisionTest {
    @Test
    fun uniformIdentityGridRemainsExactIdentityAfterTwoCatmullClarkLevels() {
        val divisions = 5
        val stride = divisions + 1
        val grid = FloatArray(stride * stride * 2)
        for (y in 0..divisions) for (x in 0..divisions) {
            val idx = (y * stride + x) * 2
            grid[idx] = x.toFloat() / divisions
            grid[idx + 1] = y.toFloat() / divisions
        }

        val subdivided = ArtworkGlRenderer.subdividePinchGrid(grid, divisions, levels = 2)
        val steps = divisions * 4
        val outStride = steps + 1
        assertEquals(outStride * outStride * 2, subdivided.size)
        for (y in 0..steps) for (x in 0..steps) {
            val idx = (y * outStride + x) * 2
            assertEquals(x.toFloat() / steps, subdivided[idx], 1e-5f)
            assertEquals(y.toFloat() / steps, subdivided[idx + 1], 1e-5f)
        }
    }

    @Test
    fun assetPinchMeshesPreserveBoundaryHullAndSmoothInteriorFolds() {
        val candidatePaths = listOf(
            File("src/main/assets/background/PinchMeshes.json"),
            File("app/src/main/assets/background/PinchMeshes.json"),
        )
        val assetFile = candidatePaths.first { it.isFile }
        val root = JSONObject(assetFile.readText())

        for ((mode, divisions) in listOf("compact" to 5, "wide" to 8)) {
            val pairs = root.getJSONArray(mode)
            val stride = divisions + 1
            val steps = divisions * 4
            val outStride = steps + 1
            for (index in 0 until pairs.length()) {
                val pair = pairs.getJSONObject(index)
                for (key in listOf("from", "to")) {
                    val points = pair.getJSONArray(key)
                    val grid = FloatArray(stride * stride * 2)
                    var biLeft = Float.NEGATIVE_INFINITY
                    var biRight = Float.POSITIVE_INFINITY
                    var biTop = Float.NEGATIVE_INFINITY
                    var biBottom = Float.POSITIVE_INFINITY
                    for (y in 0..divisions) for (x in 0..divisions) {
                        val pt = points.getJSONArray(y * stride + x)
                        val px = pt.getDouble(0).toFloat()
                        val py = pt.getDouble(1).toFloat()
                        val idx = (y * stride + x) * 2
                        grid[idx] = px
                        grid[idx + 1] = py
                        if (x == 0) biLeft = max(biLeft, px)
                        if (x == divisions) biRight = min(biRight, px)
                        if (y == 0) biTop = max(biTop, py)
                        if (y == divisions) biBottom = min(biBottom, py)
                    }

                    val subdivided = ArtworkGlRenderer.subdividePinchGrid(grid, divisions, levels = 2)
                    // Corners stay pinned to exact control points.
                    for ((cx, cy) in listOf(0 to 0, divisions to 0, 0 to divisions, divisions to divisions)) {
                        val srcIdx = (cy * stride + cx) * 2
                        val dstIdx = ((cy * 4) * outStride + (cx * 4)) * 2
                        assertEquals(grid[srcIdx], subdivided[dstIdx], 1e-6f)
                        assertEquals(grid[srcIdx + 1], subdivided[dstIdx + 1], 1e-6f)
                    }
                    // Boundary edges remain strictly inside the original convex hull (no black borders).
                    var ccLeft = Float.NEGATIVE_INFINITY
                    var ccRight = Float.POSITIVE_INFINITY
                    var ccTop = Float.NEGATIVE_INFINITY
                    var ccBottom = Float.POSITIVE_INFINITY
                    for (t in 0..steps) {
                        ccLeft = max(ccLeft, subdivided[(t * outStride) * 2])
                        ccRight = min(ccRight, subdivided[(t * outStride + steps) * 2])
                        ccTop = max(ccTop, subdivided[t * 2 + 1])
                        ccBottom = min(ccBottom, subdivided[(steps * outStride + t) * 2 + 1])
                    }
                    assertTrue("$mode[$index].$key left hull overshoot", ccLeft <= biLeft + 1e-5f)
                    assertTrue("$mode[$index].$key right hull overshoot", ccRight >= biRight - 1e-5f)
                    assertTrue("$mode[$index].$key top hull overshoot", ccTop <= biTop + 1e-5f)
                    assertTrue("$mode[$index].$key bottom hull overshoot", ccBottom >= biBottom - 1e-5f)

                    // Compare interior horizontal crease sharpness (second difference at cell boundaries).
                    var bilinearMaxCrease = 0f
                    var catmullMaxCrease = 0f
                    for (y in 4 until steps step 4) for (x in 4 until steps step 4) {
                        val cx = x / 4
                        val cy = y / 4
                        for (a in 0..1) {
                            val pPrev = grid[(cy * stride + (cx - 1)) * 2 + a]
                            val pCur = grid[(cy * stride + cx) * 2 + a]
                            val pNext = grid[(cy * stride + (cx + 1)) * 2 + a]
                            val biSecondDiff = abs((pNext - pCur) * 0.25f - (pCur - pPrev) * 0.25f)
                            bilinearMaxCrease = max(bilinearMaxCrease, biSecondDiff)

                            val cPrev = subdivided[(y * outStride + (x - 1)) * 2 + a]
                            val cCur = subdivided[(y * outStride + x) * 2 + a]
                            val cNext = subdivided[(y * outStride + (x + 1)) * 2 + a]
                            catmullMaxCrease = max(catmullMaxCrease, abs((cNext - cCur) - (cCur - cPrev)))
                        }
                    }
                    if (bilinearMaxCrease > 0.01f) {
                        assertTrue(
                            "$mode[$index].$key Catmull-Clark crease ($catmullMaxCrease) should be smoother than bilinear ($bilinearMaxCrease)",
                            catmullMaxCrease < bilinearMaxCrease * 0.65f,
                        )
                    }
                }
            }
        }
    }
}
