package com.example

import com.example.passport.PassportLayoutEngine
import com.example.passport.PassportPaperPreset
import com.example.passport.PassportPhotoPreset
import com.example.passport.PassportProjectStorage
import com.example.passport.PassportStudioState
import com.example.passport.PassportUndoRedoStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassportStudioUnitTest {

    @Test
    fun quantity_alwaysEnforcesMinimumFiveCopies() {
        val base = PassportStudioState(quantity = 8)
        val belowMin = PassportLayoutEngine.withQuantity(base, 2)
        assertEquals(PassportStudioState.MIN_PASSPORT_QUANTITY, belowMin.quantity)
        assertEquals(5, belowMin.slots.size)

        val twenty = PassportLayoutEngine.withQuantity(base, 20)
        assertEquals(20, twenty.quantity)
        assertEquals(20, twenty.slots.size)
    }

    @Test
    fun autoArrange_placesAllCopiesWithinPaperBoundsWithoutOverlap() {
        for (paper in listOf(
            PassportPaperPreset.A4,
            PassportPaperPreset.A5,
            PassportPaperPreset.A3,
            PassportPaperPreset.LETTER
        )) {
            val state = PassportStudioState(
                paperPreset = paper,
                photoPreset = PassportPhotoPreset.INDIA_EU_35X45,
                photoWidthMm = 35f,
                photoHeightMm = 45f,
                quantity = 8,
                marginHorizontalMm = 10f,
                marginVerticalMm = 10f,
                gapHorizontalMm = 4f,
                gapVerticalMm = 5f
            )
            val slots = PassportLayoutEngine.autoArrangeSlots(state)
            assertEquals(8, slots.size)

            // Every slot stays strictly inside the paper sheet
            slots.forEach { s ->
                assertTrue(s.xMm >= 0f)
                assertTrue(s.yMm >= 0f)
                assertTrue(s.xMm + s.widthMm <= state.activePaperWidthMm + 0.1f)
                assertTrue(s.yMm + s.heightMm <= state.activePaperHeightMm + 0.1f)
            }

            // No two slots on the same page overlap
            val byPage = slots.groupBy { it.pageIndex }
            byPage.values.forEach { pageSlots ->
                for (i in pageSlots.indices) {
                    for (j in i + 1 until pageSlots.size) {
                        val a = pageSlots[i]
                        val b = pageSlots[j]
                        val overlapsX = a.xMm < b.xMm + b.widthMm - 0.1f && a.xMm + a.widthMm > b.xMm + 0.1f
                        val overlapsY = a.yMm < b.yMm + b.heightMm - 0.1f && a.yMm + a.heightMm > b.yMm + 0.1f
                        assertFalse("Overlap detected on ${paper.name}: $a vs $b", overlapsX && overlapsY)
                    }
                }
            }
        }
    }

    @Test
    fun manualNudge_movesSelectedSlotAndClampsInsidePaper() {
        val base = PassportLayoutEngine.withQuantity(PassportStudioState(), 5)
        val first = base.slots.first()

        val movedRightDown = PassportLayoutEngine.nudgeSlot(base, dxMm = 5f, dyMm = 4f, moveAllOnPage = false)
        val afterFirst = movedRightDown.slots.first { it.id == first.id }
        assertTrue(movedRightDown.isManualArrange)
        assertEquals(first.xMm + 5f, afterFirst.xMm, 0.2f)
        assertEquals(first.yMm + 4f, afterFirst.yMm, 0.2f)

        // Extreme negative nudge clamps to 0f
        val clampedLeft = PassportLayoutEngine.nudgeSlot(movedRightDown, dxMm = -500f, dyMm = -500f)
        val clampedSlot = clampedLeft.slots.first { it.id == first.id }
        assertEquals(0f, clampedSlot.xMm, 0.01f)
        assertEquals(0f, clampedSlot.yMm, 0.01f)
    }

    @Test
    fun resizeWithAspectLock_preservesAspectRatio() {
        val base = PassportLayoutEngine.withQuantity(
            PassportStudioState(photoWidthMm = 35f, photoHeightMm = 45f, lockAspectRatio = true),
            6
        )
        val resized = PassportLayoutEngine.withResizedPhoto(base, newWidthMm = 70f, newHeightMm = 45f, changedWidth = true)
        assertEquals(70f, resized.photoWidthMm, 0.1f)
        assertEquals(90f, resized.photoHeightMm, 0.2f)
    }

    @Test
    fun duplicateAndDelete_adjustSlotCountSafely() {
        val base = PassportLayoutEngine.withQuantity(PassportStudioState(), 5)
        val dup = PassportLayoutEngine.duplicateSelectedSlot(base)
        assertEquals(6, dup.slots.size)

        val del = PassportLayoutEngine.deleteSelectedSlot(dup)
        assertEquals(5, del.slots.size)
    }

    @Test
    fun undoRedoStack_navigatesHistoryCleanly() {
        val s0 = PassportStudioState(quantity = 5)
        val s1 = s0.copy(quantity = 8)
        val s2 = s1.copy(rotationDegrees = 90)

        val stack = PassportUndoRedoStack(s0)
        assertFalse(stack.canUndo)
        assertFalse(stack.canRedo)

        stack.commit(s1)
        stack.commit(s2)
        assertTrue(stack.canUndo)
        assertEquals(90, stack.current.rotationDegrees)

        val back1 = stack.undo()
        assertNotNull(back1)
        assertEquals(8, back1!!.quantity)
        assertEquals(0, back1.rotationDegrees)
        assertTrue(stack.canRedo)

        val fwd = stack.redo()
        assertNotNull(fwd)
        assertEquals(90, fwd!!.rotationDegrees)
    }

    @Test
    fun projectPinProtection_verifiesCorrectPinAndRejectsWrongPin() {
        val salt = PassportProjectStorage.generateSaltBase64()
        val hash = PassportProjectStorage.hashPin("4829", salt)
        assertTrue(PassportProjectStorage.verifyPin("4829", salt, hash))
        assertFalse(PassportProjectStorage.verifyPin("0000", salt, hash))
        assertFalse(PassportProjectStorage.verifyPin("", salt, hash))
    }
}
