package com.example

import com.example.engine.A4PaperLayoutEngine
import com.example.engine.A4PaperLayoutEngine.A4PlacementMm
import com.example.engine.A4PaperLayoutEngine.ResizeCorner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class A4PaperLayoutUnitTest {

    @Test
    fun centeredFitOnA4_preservesAspectAndCentersPortraitAndLandscape() {
        val landscape = A4PaperLayoutEngine.centeredFitOnA4(
            contentWidth = 1600,
            contentHeight = 900,
            marginMm = 15f,
            scaleFactor = 1f
        )
        assertEquals(180f, landscape.widthMm, 0.05f)
        assertEquals(180f / (16f / 9f), landscape.heightMm, 0.05f)
        assertEquals((A4PaperLayoutEngine.A4_WIDTH_MM - landscape.widthMm) / 2f, landscape.xMm, 0.05f)
        assertEquals((A4PaperLayoutEngine.A4_HEIGHT_MM - landscape.heightMm) / 2f, landscape.yMm, 0.05f)

        val portrait = A4PaperLayoutEngine.centeredFitOnA4(
            contentWidth = 1000,
            contentHeight = 2000,
            marginMm = 15f,
            scaleFactor = 0.5f
        )
        assertEquals(267f * 0.5f, portrait.heightMm, 0.05f)
        assertEquals(portrait.heightMm * 0.5f, portrait.widthMm, 0.05f)
        assertEquals((A4PaperLayoutEngine.A4_WIDTH_MM - portrait.widthMm) / 2f, portrait.xMm, 0.05f)
        assertEquals((A4PaperLayoutEngine.A4_HEIGHT_MM - portrait.heightMm) / 2f, portrait.yMm, 0.05f)
    }

    @Test
    fun dragBy_clampsStrictlyWithinA4PaperBounds() {
        val initial = A4PlacementMm(xMm = 30f, yMm = 40f, widthMm = 100f, heightMm = 120f)

        val moved = initial.dragBy(25f, -10f)
        assertEquals(55f, moved.xMm, 0.01f)
        assertEquals(30f, moved.yMm, 0.01f)
        assertEquals(100f, moved.widthMm, 0.01f)
        assertEquals(120f, moved.heightMm, 0.01f)

        val clampedMin = initial.dragBy(-500f, -500f)
        assertEquals(0f, clampedMin.xMm, 0.01f)
        assertEquals(0f, clampedMin.yMm, 0.01f)

        val clampedMax = initial.dragBy(500f, 500f)
        assertEquals(A4PaperLayoutEngine.A4_WIDTH_MM - 100f, clampedMax.xMm, 0.01f)
        assertEquals(A4PaperLayoutEngine.A4_HEIGHT_MM - 120f, clampedMax.yMm, 0.01f)
    }

    @Test
    fun resizeFromAllFourCorners_freeModeRespectsMinSizeAndOppositeAnchor() {
        val base = A4PlacementMm(xMm = 40f, yMm = 50f, widthMm = 100f, heightMm = 100f)

        val br = base.resizeFromCorner(ResizeCorner.BOTTOM_RIGHT, dxMm = 30f, dyMm = 20f, lockAspectRatio = false, aspectRatio = 1f)
        assertEquals(40f, br.xMm, 0.01f)
        assertEquals(50f, br.yMm, 0.01f)
        assertEquals(130f, br.widthMm, 0.01f)
        assertEquals(120f, br.heightMm, 0.01f)

        val tl = base.resizeFromCorner(ResizeCorner.TOP_LEFT, dxMm = 20f, dyMm = 15f, lockAspectRatio = false, aspectRatio = 1f)
        assertEquals(60f, tl.xMm, 0.01f)
        assertEquals(65f, tl.yMm, 0.01f)
        assertEquals(80f, tl.widthMm, 0.01f)
        assertEquals(85f, tl.heightMm, 0.01f)
        assertEquals(140f, tl.xMm + tl.widthMm, 0.01f)
        assertEquals(150f, tl.yMm + tl.heightMm, 0.01f)

        val tr = base.resizeFromCorner(ResizeCorner.TOP_RIGHT, dxMm = -10f, dyMm = -20f, lockAspectRatio = false, aspectRatio = 1f)
        assertEquals(40f, tr.xMm, 0.01f)
        assertEquals(30f, tr.yMm, 0.01f)
        assertEquals(90f, tr.widthMm, 0.01f)
        assertEquals(120f, tr.heightMm, 0.01f)

        val bl = base.resizeFromCorner(ResizeCorner.BOTTOM_LEFT, dxMm = -20f, dyMm = 30f, lockAspectRatio = false, aspectRatio = 1f)
        assertEquals(20f, bl.xMm, 0.01f)
        assertEquals(50f, bl.yMm, 0.01f)
        assertEquals(120f, bl.widthMm, 0.01f)
        assertEquals(130f, bl.heightMm, 0.01f)

        // Shrinking beyond MIN_ITEM_MM clamps safely
        val minClamped = base.resizeFromCorner(ResizeCorner.BOTTOM_RIGHT, dxMm = -500f, dyMm = -500f, lockAspectRatio = false, aspectRatio = 1f)
        assertEquals(A4PaperLayoutEngine.MIN_ITEM_MM, minClamped.widthMm, 0.01f)
        assertEquals(A4PaperLayoutEngine.MIN_ITEM_MM, minClamped.heightMm, 0.01f)
    }

    @Test
    fun resizeFromCorner_lockedAspectRatioPreservesProportionAndBounds() {
        val aspect = 4f / 3f
        val base = A4PlacementMm(xMm = 40f, yMm = 60f, widthMm = 120f, heightMm = 90f)

        val br = base.resizeFromCorner(ResizeCorner.BOTTOM_RIGHT, dxMm = 40f, dyMm = 15f, lockAspectRatio = true, aspectRatio = aspect)
        assertEquals(aspect, br.widthMm / br.heightMm, 0.02f)
        assertEquals(40f, br.xMm, 0.01f)
        assertEquals(60f, br.yMm, 0.01f)
        assertTrue(br.xMm + br.widthMm <= A4PaperLayoutEngine.A4_WIDTH_MM + 0.01f)
        assertTrue(br.yMm + br.heightMm <= A4PaperLayoutEngine.A4_HEIGHT_MM + 0.01f)

        val tl = base.resizeFromCorner(ResizeCorner.TOP_LEFT, dxMm = -20f, dyMm = -15f, lockAspectRatio = true, aspectRatio = aspect)
        assertEquals(aspect, tl.widthMm / tl.heightMm, 0.02f)
        assertEquals(160f, tl.xMm + tl.widthMm, 0.05f)
        assertEquals(150f, tl.yMm + tl.heightMm, 0.05f)
    }

    @Test
    fun withWidthAndHeightMm_adjustsMeasurementsAndPreservesCenter() {
        val base = A4PlacementMm(xMm = 55f, yMm = 98.5f, widthMm = 100f, heightMm = 100f)
        val aspect = 2f

        val resizedW = base.withWidthMm(140f, lockAspectRatio = true, aspectRatio = aspect)
        assertEquals(140f, resizedW.widthMm, 0.01f)
        assertEquals(70f, resizedW.heightMm, 0.01f)
        assertEquals(105f, resizedW.xMm + resizedW.widthMm / 2f, 0.05f)

        val resizedH = base.withHeightMm(160f, lockAspectRatio = false, aspectRatio = aspect)
        assertEquals(100f, resizedH.widthMm, 0.01f)
        assertEquals(160f, resizedH.heightMm, 0.01f)
        assertEquals(148.5f, resizedH.yMm + resizedH.heightMm / 2f, 0.05f)
    }

    @Test
    fun toPdfBoundsPoints_mapsFullAndPartialA4MillimetersAccurately() {
        val fullSheet = A4PlacementMm(
            xMm = 0f,
            yMm = 0f,
            widthMm = A4PaperLayoutEngine.A4_WIDTH_MM,
            heightMm = A4PaperLayoutEngine.A4_HEIGHT_MM
        ).toPdfBoundsPoints()
        assertEquals(0f, fullSheet[0], 0.01f)
        assertEquals(0f, fullSheet[1], 0.01f)
        assertEquals(A4PaperLayoutEngine.A4_WIDTH_PT.toFloat(), fullSheet[2], 0.01f)
        assertEquals(A4PaperLayoutEngine.A4_HEIGHT_PT.toFloat(), fullSheet[3], 0.01f)

        val halfCenter = A4PlacementMm(
            xMm = 52.5f,
            yMm = 74.25f,
            widthMm = 105f,
            heightMm = 148.5f
        ).toPdfBoundsPoints()
        assertEquals(A4PaperLayoutEngine.A4_WIDTH_PT * 0.25f, halfCenter[0], 0.05f)
        assertEquals(A4PaperLayoutEngine.A4_HEIGHT_PT * 0.25f, halfCenter[1], 0.05f)
        assertEquals(A4PaperLayoutEngine.A4_WIDTH_PT * 0.75f, halfCenter[2], 0.05f)
        assertEquals(A4PaperLayoutEngine.A4_HEIGHT_PT * 0.75f, halfCenter[3], 0.05f)
    }
}
