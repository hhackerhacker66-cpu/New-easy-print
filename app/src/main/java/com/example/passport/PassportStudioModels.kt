package com.example.passport

import com.example.data.model.PaperSize
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Supported paper sheets for Passport Photo Studio.
 */
enum class PassportPaperPreset(
    val label: String,
    val widthMm: Float,
    val heightMm: Float,
    val mappedPrintPaperSize: PaperSize
) {
    A4("A4 (210×297 mm)", 210f, 297f, PaperSize.A4),
    A5("A5 (148×210 mm)", 148f, 210f, PaperSize.A5),
    A3("A3 (297×420 mm)", 297f, 420f, PaperSize.A4),
    LETTER("Letter (216×279 mm)", 215.9f, 279.4f, PaperSize.LETTER),
    CUSTOM("Custom", 210f, 297f, PaperSize.A4)
}

/**
 * Standard international & Indian passport / visa / stamp photo dimensions.
 */
enum class PassportPhotoPreset(
    val label: String,
    val shortLabel: String,
    val widthMm: Float,
    val heightMm: Float
) {
    INDIA_EU_35X45("Standard / India / UK / EU (35×45 mm)", "35×45 mm", 35f, 45f),
    US_VISA_51X51("US / India Visa 2×2 in (51×51 mm)", "51×51 mm", 51f, 51f),
    PAN_STAMP_25X35("PAN / Stamp Size (25×35 mm)", "25×35 mm", 25f, 35f),
    CHINA_JAPAN_33X48("China / Japan Visa (33×48 mm)", "33×48 mm", 33f, 48f),
    CANADA_50X70("Canada Passport (50×70 mm)", "50×70 mm", 50f, 70f),
    CUSTOM("Custom Dimensions", "Custom", 35f, 45f)
}

/**
 * Background replacement options for passport photos.
 */
enum class PassportBackgroundMode(
    val label: String,
    val colorArgb: Int?
) {
    ORIGINAL("Original", null),
    WHITE("Pure White", 0xFFFFFFFF.toInt()),
    OFF_WHITE("Studio White", 0xFFF7F8FA.toInt()),
    LIGHT_BLUE("Light Blue", 0xFFD9ECFF.toInt()),
    ROYAL_BLUE("Passport Blue", 0xFF2B7DE9.toInt()),
    LIGHT_GRAY("Light Gray", 0xFFEAECEF.toInt()),
    RED("Visa Red", 0xFFD62828.toInt())
}

/**
 * All 18 toolbar tools in Passport Photo Studio.
 */
enum class PassportTool(val label: String) {
    ADD_PHOTO("Add Photo"),
    PAPER_SIZE("Paper Size"),
    PHOTO_SIZE("Photo Size"),
    QUANTITY("Quantity"),
    CROP("Crop"),
    EDIT("Edit"),
    ROTATE("Rotate"),
    RESIZE("Resize"),
    BACKGROUND("Background"),
    AUTO_ARRANGE("Auto Arrange"),
    MANUAL_ARRANGE("Manual Arrange"),
    SPACING("Spacing"),
    DUPLICATE("Duplicate"),
    DELETE("Delete"),
    PASSWORD_PIN("PIN Lock"),
    UNDO("Undo"),
    REDO("Redo"),
    LIVE_PREVIEW("Live Preview"),
    SAVE_PDF("Save PDF"),
    DIRECT_PRINT("Direct Print")
}

/**
 * Normalized crop window inside the rotated source photo (0..1 range).
 */
data class PassportCropSpec(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
    val showFaceGuide: Boolean = true
) {
    fun normalized(): PassportCropSpec {
        val l = left.coerceIn(0f, 0.85f)
        val t = top.coerceIn(0f, 0.85f)
        val r = right.coerceIn(l + 0.15f, 1f)
        val b = bottom.coerceIn(t + 0.15f, 1f)
        return copy(left = l, top = t, right = r, bottom = b)
    }
}

/**
 * Image adjustments applied live to the passport photo.
 */
data class PassportEditSpec(
    val brightness: Float = 0f,        // -80f .. +80f
    val contrast: Float = 1f,          // 0.5f .. 1.8f
    val saturation: Float = 1f,        // 0.0f .. 1.8f
    val autoEnhance: Boolean = false,
    val grayscale: Boolean = false,
    val showCutBorder: Boolean = true,
    val showCutMarks: Boolean = true
)

/**
 * Individual placed passport photo copy on the sheet (in millimeters).
 */
data class PassportSlot(
    val id: Int,
    val pageIndex: Int = 0,
    val xMm: Float,
    val yMm: Float,
    val widthMm: Float,
    val heightMm: Float
)

/**
 * Complete immutable state snapshot for Undo / Redo and live rendering.
 */
data class PassportStudioState(
    val sourceImagePath: String? = null,
    val paperPreset: PassportPaperPreset = PassportPaperPreset.A4,
    val customPaperWidthMm: Float = 210f,
    val customPaperHeightMm: Float = 297f,
    val landscapePaper: Boolean = false,
    val photoPreset: PassportPhotoPreset = PassportPhotoPreset.INDIA_EU_35X45,
    val photoWidthMm: Float = 35f,
    val photoHeightMm: Float = 45f,
    val lockAspectRatio: Boolean = true,
    val quantity: Int = 8, // Enforced >= MIN_PASSPORT_QUANTITY (5)
    val crop: PassportCropSpec = PassportCropSpec(),
    val edit: PassportEditSpec = PassportEditSpec(),
    val rotationDegrees: Int = 0,      // 0, 90, 180, 270
    val fineTiltDegrees: Float = 0f,   // -15f .. +15f
    val backgroundMode: PassportBackgroundMode = PassportBackgroundMode.ORIGINAL,
    val backgroundTolerance: Float = 42f, // 10f .. 95f
    val backgroundSoftness: Float = 14f,  // 0f .. 40f
    val marginHorizontalMm: Float = 10f,
    val marginVerticalMm: Float = 12f,
    val gapHorizontalMm: Float = 4f,
    val gapVerticalMm: Float = 5f,
    val isManualArrange: Boolean = false,
    val slots: List<PassportSlot> = emptyList(),
    val selectedSlotId: Int? = null,
    val currentPageIndex: Int = 0,
    val projectName: String = "Untitled Passport Sheet",
    val projectHasPin: Boolean = false
) {
    val activePaperWidthMm: Float
        get() {
            val baseW = if (paperPreset == PassportPaperPreset.CUSTOM) customPaperWidthMm.coerceIn(50f, 500f) else paperPreset.widthMm
            val baseH = if (paperPreset == PassportPaperPreset.CUSTOM) customPaperHeightMm.coerceIn(50f, 500f) else paperPreset.heightMm
            return if (landscapePaper) max(baseW, baseH) else min(baseW, baseH)
        }

    val activePaperHeightMm: Float
        get() {
            val baseW = if (paperPreset == PassportPaperPreset.CUSTOM) customPaperWidthMm.coerceIn(50f, 500f) else paperPreset.widthMm
            val baseH = if (paperPreset == PassportPaperPreset.CUSTOM) customPaperHeightMm.coerceIn(50f, 500f) else paperPreset.heightMm
            return if (landscapePaper) min(baseW, baseH) else max(baseW, baseH)
        }

    val totalPages: Int
        get() = max(1, (slots.maxOfOrNull { it.pageIndex } ?: 0) + 1)

    companion object {
        const val MIN_PASSPORT_QUANTITY = 5
        const val MAX_PASSPORT_QUANTITY = 60
    }
}

/**
 * Pure deterministic layout, auto-arrangement, manual-nudge, resize, and undo/redo engine.
 * Fully unit-testable on the JVM without Android framework dependencies.
 */
object PassportLayoutEngine {

    /**
     * Automatically places [quantity] passport copies onto the active paper dimensions,
     * respecting margins and gaps, centering each page cleanly, and flowing onto additional
     * pages if quantity exceeds one sheet's capacity.
     */
    fun autoArrangeSlots(state: PassportStudioState): List<PassportSlot> {
        val paperW = state.activePaperWidthMm
        val paperH = state.activePaperHeightMm
        val photoW = state.photoWidthMm.coerceIn(15f, paperW - 4f)
        val photoH = state.photoHeightMm.coerceIn(15f, paperH - 4f)
        val marginX = state.marginHorizontalMm.coerceIn(0f, (paperW - photoW) / 2f)
        val marginY = state.marginVerticalMm.coerceIn(0f, (paperH - photoH) / 2f)
        val gapX = state.gapHorizontalMm.coerceIn(0f, 40f)
        val gapY = state.gapVerticalMm.coerceIn(0f, 40f)

        val usableW = max(photoW, paperW - 2f * marginX)
        val usableH = max(photoH, paperH - 2f * marginY)

        val cols = max(1, floor(((usableW + gapX) / (photoW + gapX)).toDouble()).toInt())
        val rows = max(1, floor(((usableH + gapY) / (photoH + gapY)).toDouble()).toInt())
        val perPage = max(1, cols * rows)

        val count = state.quantity.coerceIn(
            PassportStudioState.MIN_PASSPORT_QUANTITY,
            PassportStudioState.MAX_PASSPORT_QUANTITY
        )

        val gridTotalW = cols * photoW + (cols - 1) * gapX
        val startX = max(marginX, (paperW - gridTotalW) / 2f)
        val startY = marginY

        val result = ArrayList<PassportSlot>(count)
        for (i in 0 until count) {
            val page = i / perPage
            val indexInPage = i % perPage
            val row = indexInPage / cols
            val col = indexInPage % cols
            val x = (startX + col * (photoW + gapX)).coerceIn(0f, max(0f, paperW - photoW))
            val y = (startY + row * (photoH + gapY)).coerceIn(0f, max(0f, paperH - photoH))
            result.add(
                PassportSlot(
                    id = i + 1,
                    pageIndex = page,
                    xMm = roundTenths(x),
                    yMm = roundTenths(y),
                    widthMm = roundTenths(photoW),
                    heightMm = roundTenths(photoH)
                )
            )
        }
        return result
    }

    /**
     * Applies a new quantity (enforcing minimum 5 copies) and refreshes layout cleanly.
     */
    fun withQuantity(state: PassportStudioState, desiredQuantity: Int): PassportStudioState {
        val clamped = desiredQuantity.coerceIn(
            PassportStudioState.MIN_PASSPORT_QUANTITY,
            PassportStudioState.MAX_PASSPORT_QUANTITY
        )
        val updated = state.copy(quantity = clamped, isManualArrange = false)
        val arranged = autoArrangeSlots(updated)
        return updated.copy(
            slots = arranged,
            selectedSlotId = arranged.firstOrNull()?.id,
            currentPageIndex = state.currentPageIndex.coerceIn(0, max(0, (arranged.maxOfOrNull { it.pageIndex } ?: 0)))
        )
    }

    /**
     * Resizes the passport photo dimensions (optionally locking aspect ratio) and updates slots.
     */
    fun withResizedPhoto(
        state: PassportStudioState,
        newWidthMm: Float,
        newHeightMm: Float,
        changedWidth: Boolean
    ): PassportStudioState {
        val aspect = if (state.photoHeightMm > 0.1f) state.photoWidthMm / state.photoHeightMm else (35f / 45f)
        val w: Float
        val h: Float
        if (state.lockAspectRatio) {
            if (changedWidth) {
                w = newWidthMm.coerceIn(15f, 150f)
                h = (w / aspect).coerceIn(15f, 150f)
            } else {
                h = newHeightMm.coerceIn(15f, 150f)
                w = (h * aspect).coerceIn(15f, 150f)
            }
        } else {
            w = newWidthMm.coerceIn(15f, 150f)
            h = newHeightMm.coerceIn(15f, 150f)
        }

        val updated = state.copy(
            photoPreset = PassportPhotoPreset.CUSTOM,
            photoWidthMm = roundTenths(w),
            photoHeightMm = roundTenths(h)
        )
        return if (updated.isManualArrange && updated.slots.isNotEmpty()) {
            val paperW = updated.activePaperWidthMm
            val paperH = updated.activePaperHeightMm
            val resizedSlots = updated.slots.map { slot ->
                slot.copy(
                    widthMm = updated.photoWidthMm,
                    heightMm = updated.photoHeightMm,
                    xMm = roundTenths(slot.xMm.coerceIn(0f, max(0f, paperW - updated.photoWidthMm))),
                    yMm = roundTenths(slot.yMm.coerceIn(0f, max(0f, paperH - updated.photoHeightMm)))
                )
            }
            updated.copy(slots = resizedSlots)
        } else {
            val arranged = autoArrangeSlots(updated)
            updated.copy(slots = arranged, selectedSlotId = updated.selectedSlotId ?: arranged.firstOrNull()?.id)
        }
    }

    /**
     * Moves either the selected photo slot (or all slots on the current page if [moveAllOnPage] is true)
     * by [dxMm], [dyMm], clamping strictly inside paper boundaries.
     */
    fun nudgeSlot(
        state: PassportStudioState,
        dxMm: Float,
        dyMm: Float,
        moveAllOnPage: Boolean = false
    ): PassportStudioState {
        if (state.slots.isEmpty()) return state
        val paperW = state.activePaperWidthMm
        val paperH = state.activePaperHeightMm
        val targetId = state.selectedSlotId ?: state.slots.firstOrNull { it.pageIndex == state.currentPageIndex }?.id

        val updatedSlots = state.slots.map { slot ->
            val shouldMove = if (moveAllOnPage) {
                slot.pageIndex == state.currentPageIndex
            } else {
                slot.id == targetId
            }
            if (!shouldMove) {
                slot
            } else {
                slot.copy(
                    xMm = roundTenths((slot.xMm + dxMm).coerceIn(0f, max(0f, paperW - slot.widthMm))),
                    yMm = roundTenths((slot.yMm + dyMm).coerceIn(0f, max(0f, paperH - slot.heightMm)))
                )
            }
        }
        return state.copy(
            isManualArrange = true,
            slots = updatedSlots,
            selectedSlotId = targetId
        )
    }

    /**
     * Duplicates the selected photo copy (or appends a new arranged copy) up to MAX_PASSPORT_QUANTITY.
     */
    fun duplicateSelectedSlot(state: PassportStudioState): PassportStudioState {
        if (state.slots.size >= PassportStudioState.MAX_PASSPORT_QUANTITY) return state
        if (!state.isManualArrange) {
            return withQuantity(state, max(PassportStudioState.MIN_PASSPORT_QUANTITY, state.slots.size + 1))
        }
        val nextId = (state.slots.maxOfOrNull { it.id } ?: 0) + 1
        val ref = state.slots.firstOrNull { it.id == state.selectedSlotId }
            ?: state.slots.lastOrNull()
        val paperW = state.activePaperWidthMm
        val paperH = state.activePaperHeightMm
        val w = ref?.widthMm ?: state.photoWidthMm
        val h = ref?.heightMm ?: state.photoHeightMm
        val offsetX = ((ref?.xMm ?: state.marginHorizontalMm) + w + state.gapHorizontalMm)
        val newSlot = if (offsetX + w <= paperW) {
            PassportSlot(
                id = nextId,
                pageIndex = ref?.pageIndex ?: state.currentPageIndex,
                xMm = roundTenths(offsetX),
                yMm = ref?.yMm ?: state.marginVerticalMm,
                widthMm = w,
                heightMm = h
            )
        } else {
            val nextY = (ref?.yMm ?: state.marginVerticalMm) + h + state.gapVerticalMm
            if (nextY + h <= paperH) {
                PassportSlot(
                    id = nextId,
                    pageIndex = ref?.pageIndex ?: state.currentPageIndex,
                    xMm = roundTenths(state.marginHorizontalMm.coerceIn(0f, max(0f, paperW - w))),
                    yMm = roundTenths(nextY),
                    widthMm = w,
                    heightMm = h
                )
            } else {
                PassportSlot(
                    id = nextId,
                    pageIndex = (ref?.pageIndex ?: state.currentPageIndex) + 1,
                    xMm = roundTenths(state.marginHorizontalMm.coerceIn(0f, max(0f, paperW - w))),
                    yMm = roundTenths(state.marginVerticalMm.coerceIn(0f, max(0f, paperH - h))),
                    widthMm = w,
                    heightMm = h
                )
            }
        }
        val nextList = state.slots + newSlot
        return state.copy(
            slots = nextList,
            quantity = max(PassportStudioState.MIN_PASSPORT_QUANTITY, nextList.size),
            selectedSlotId = newSlot.id,
            currentPageIndex = newSlot.pageIndex
        )
    }

    /**
     * Deletes the currently selected copy from the sheet.
     * Prevents removing below 1 copy so the sheet stays valid; shows real remaining count.
     */
    fun deleteSelectedSlot(state: PassportStudioState): PassportStudioState {
        if (state.slots.size <= 1) return state
        val targetId = state.selectedSlotId ?: state.slots.last().id
        val remaining = state.slots.filterNot { it.id == targetId }
        val maxPage = remaining.maxOfOrNull { it.pageIndex } ?: 0
        return state.copy(
            slots = remaining,
            quantity = max(PassportStudioState.MIN_PASSPORT_QUANTITY, remaining.size),
            selectedSlotId = remaining.lastOrNull()?.id,
            currentPageIndex = state.currentPageIndex.coerceIn(0, maxPage)
        )
    }

    /**
     * Computes an aspect-matched centered crop rect for a given source photo & passport aspect ratio.
     */
    fun centeredAspectCrop(
        srcWidth: Int,
        srcHeight: Int,
        targetWidthMm: Float,
        targetHeightMm: Float
    ): PassportCropSpec {
        if (srcWidth <= 0 || srcHeight <= 0 || targetWidthMm <= 0f || targetHeightMm <= 0f) {
            return PassportCropSpec()
        }
        val srcAspect = srcWidth.toFloat() / srcHeight.toFloat()
        val targetAspect = targetWidthMm / targetHeightMm
        return if (srcAspect > targetAspect) {
            // Source is wider than target -> crop horizontally
            val cropW = (targetAspect / srcAspect).coerceIn(0.2f, 1f)
            val margin = (1f - cropW) / 2f
            PassportCropSpec(left = margin, top = 0f, right = 1f - margin, bottom = 1f)
        } else {
            // Source is taller than target -> crop vertically, favoring upper-center for head/face
            val cropH = (srcAspect / targetAspect).coerceIn(0.2f, 1f)
            val top = ((1f - cropH) * 0.35f).coerceIn(0f, 1f - cropH)
            PassportCropSpec(left = 0f, top = top, right = 1f, bottom = top + cropH)
        }
    }

    private fun roundTenths(v: Float): Float = (v * 10f).roundToInt() / 10f
}

/**
 * Clean immutable Undo / Redo history manager for Passport Photo Studio.
 */
class PassportUndoRedoStack<T>(
    initial: T,
    private val maxHistory: Int = 40
) {
    private val undoStack = ArrayDeque<T>()
    private val redoStack = ArrayDeque<T>()
    var current: T = initial
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun commit(next: T): T {
        if (next == current) return current
        undoStack.addLast(current)
        while (undoStack.size > maxHistory) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        current = next
        return current
    }

    fun replaceWithoutHistory(next: T): T {
        current = next
        return current
    }

    fun undo(): T? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(current)
        current = undoStack.removeLast()
        return current
    }

    fun redo(): T? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(current)
        current = redoStack.removeLast()
        return current
    }

    fun clearHistory(newCurrent: T): T {
        undoStack.clear()
        redoStack.clear()
        current = newCurrent
        return current
    }
}
