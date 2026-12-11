package com.example.passport

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Local storage manager for Passport Photo Studio projects with optional salted SHA-256 PIN/Password lock.
 * Stores all projects strictly offline inside the app's local workspace (no cloud, no login).
 */
class PassportProjectStorage(private val workspaceRoot: File) {

    data class SavedPassportProjectMeta(
        val id: String,
        val name: String,
        val savedAtMs: Long,
        val paperLabel: String,
        val photoSizeLabel: String,
        val copyCount: Int,
        val isPinProtected: Boolean,
        val filePath: String
    )

    private val projectsDir: File
        get() = File(workspaceRoot, "PassportStudio").apply { if (!exists()) mkdirs() }

    suspend fun listProjects(): List<SavedPassportProjectMeta> = withContext(Dispatchers.IO) {
        projectsDir.listFiles { f -> f.isFile && f.extension.equals("json", ignoreCase = true) }
            ?.mapNotNull { file ->
                runCatching {
                    val obj = JSONObject(file.readText())
                    SavedPassportProjectMeta(
                        id = obj.optString("id", file.nameWithoutExtension),
                        name = obj.optString("name", file.nameWithoutExtension),
                        savedAtMs = obj.optLong("savedAtMs", file.lastModified()),
                        paperLabel = obj.optString("paperLabel", "A4"),
                        photoSizeLabel = obj.optString("photoSizeLabel", "35×45 mm"),
                        copyCount = obj.optInt("copyCount", 8),
                        isPinProtected = obj.optString("pinHash", "").isNotBlank(),
                        filePath = file.absolutePath
                    )
                }.getOrNull()
            }
            ?.sortedByDescending { it.savedAtMs }
            ?: emptyList()
    }

    suspend fun saveProject(
        state: PassportStudioState,
        projectName: String,
        optionalPin: String?
    ): Result<SavedPassportProjectMeta> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = projectName.trim().ifBlank { "Passport_Project" }
            val safeId = cleanName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(40) + "_" + (System.currentTimeMillis() % 100000)

            // Copy source photo into projectsDir so project remains valid even if temp file changes
            val storedPhotoPath = state.sourceImagePath?.let { path ->
                val src = File(path)
                if (src.exists()) {
                    val ext = src.extension.ifBlank { "jpg" }
                    val dst = File(projectsDir, "${safeId}_source.$ext")
                    if (src.absolutePath != dst.absolutePath) {
                        src.copyTo(dst, overwrite = true)
                    }
                    dst.absolutePath
                } else null
            } ?: ""

            val pinClean = optionalPin?.trim().orEmpty()
            val pinSalt: String
            val pinHash: String
            if (pinClean.isNotEmpty()) {
                pinSalt = generateSaltBase64()
                pinHash = hashPin(pinClean, pinSalt)
            } else {
                pinSalt = ""
                pinHash = ""
            }

            val slotsArr = JSONArray()
            state.slots.forEach { slot ->
                slotsArr.put(
                    JSONObject().apply {
                        put("id", slot.id)
                        put("pageIndex", slot.pageIndex)
                        put("xMm", slot.xMm.toDouble())
                        put("yMm", slot.yMm.toDouble())
                        put("widthMm", slot.widthMm.toDouble())
                        put("heightMm", slot.heightMm.toDouble())
                    }
                )
            }

            val now = System.currentTimeMillis()
            val root = JSONObject().apply {
                put("id", safeId)
                put("name", cleanName)
                put("savedAtMs", now)
                put("paperLabel", state.paperPreset.label)
                put("photoSizeLabel", "${state.photoWidthMm.toInt()}×${state.photoHeightMm.toInt()} mm")
                put("copyCount", state.slots.size.coerceAtLeast(state.quantity))
                put("pinSalt", pinSalt)
                put("pinHash", pinHash)
                put("sourceImagePath", storedPhotoPath)
                put("paperPreset", state.paperPreset.name)
                put("customPaperWidthMm", state.customPaperWidthMm.toDouble())
                put("customPaperHeightMm", state.customPaperHeightMm.toDouble())
                put("landscapePaper", state.landscapePaper)
                put("photoPreset", state.photoPreset.name)
                put("photoWidthMm", state.photoWidthMm.toDouble())
                put("photoHeightMm", state.photoHeightMm.toDouble())
                put("lockAspectRatio", state.lockAspectRatio)
                put("quantity", state.quantity)
                put("cropLeft", state.crop.left.toDouble())
                put("cropTop", state.crop.top.toDouble())
                put("cropRight", state.crop.right.toDouble())
                put("cropBottom", state.crop.bottom.toDouble())
                put("showFaceGuide", state.crop.showFaceGuide)
                put("brightness", state.edit.brightness.toDouble())
                put("contrast", state.edit.contrast.toDouble())
                put("saturation", state.edit.saturation.toDouble())
                put("autoEnhance", state.edit.autoEnhance)
                put("grayscale", state.edit.grayscale)
                put("showCutBorder", state.edit.showCutBorder)
                put("showCutMarks", state.edit.showCutMarks)
                put("rotationDegrees", state.rotationDegrees)
                put("fineTiltDegrees", state.fineTiltDegrees.toDouble())
                put("backgroundMode", state.backgroundMode.name)
                put("backgroundTolerance", state.backgroundTolerance.toDouble())
                put("backgroundSoftness", state.backgroundSoftness.toDouble())
                put("marginHorizontalMm", state.marginHorizontalMm.toDouble())
                put("marginVerticalMm", state.marginVerticalMm.toDouble())
                put("gapHorizontalMm", state.gapHorizontalMm.toDouble())
                put("gapVerticalMm", state.gapVerticalMm.toDouble())
                put("isManualArrange", state.isManualArrange)
                put("slots", slotsArr)
            }

            val outFile = File(projectsDir, "$safeId.json")
            outFile.writeText(root.toString(2))

            SavedPassportProjectMeta(
                id = safeId,
                name = cleanName,
                savedAtMs = now,
                paperLabel = state.paperPreset.label,
                photoSizeLabel = "${state.photoWidthMm.toInt()}×${state.photoHeightMm.toInt()} mm",
                copyCount = state.slots.size.coerceAtLeast(state.quantity),
                isPinProtected = pinHash.isNotBlank(),
                filePath = outFile.absolutePath
            )
        }
    }

    suspend fun loadProject(filePath: String, enteredPin: String? = null): Result<PassportStudioState> =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(filePath)
                if (!file.exists()) error("Saved project file not found.")
                val obj = JSONObject(file.readText())
                val storedHash = obj.optString("pinHash", "")
                val storedSalt = obj.optString("pinSalt", "")
                if (storedHash.isNotBlank()) {
                    val candidate = enteredPin?.trim().orEmpty()
                    if (candidate.isBlank() || !verifyPin(candidate, storedSalt, storedHash)) {
                        error("Incorrect Password/PIN for this protected project.")
                    }
                }

                val slots = mutableListOf<PassportSlot>()
                val arr = obj.optJSONArray("slots")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val s = arr.getJSONObject(i)
                        slots.add(
                            PassportSlot(
                                id = s.optInt("id", i + 1),
                                pageIndex = s.optInt("pageIndex", 0),
                                xMm = s.optDouble("xMm", 10.0).toFloat(),
                                yMm = s.optDouble("yMm", 12.0).toFloat(),
                                widthMm = s.optDouble("widthMm", 35.0).toFloat(),
                                heightMm = s.optDouble("heightMm", 45.0).toFloat()
                            )
                        )
                    }
                }

                val srcPath = obj.optString("sourceImagePath", "").takeIf { it.isNotBlank() && File(it).exists() }
                PassportStudioState(
                    sourceImagePath = srcPath,
                    paperPreset = runCatching { PassportPaperPreset.valueOf(obj.optString("paperPreset")) }.getOrDefault(PassportPaperPreset.A4),
                    customPaperWidthMm = obj.optDouble("customPaperWidthMm", 210.0).toFloat(),
                    customPaperHeightMm = obj.optDouble("customPaperHeightMm", 297.0).toFloat(),
                    landscapePaper = obj.optBoolean("landscapePaper", false),
                    photoPreset = runCatching { PassportPhotoPreset.valueOf(obj.optString("photoPreset")) }.getOrDefault(PassportPhotoPreset.INDIA_EU_35X45),
                    photoWidthMm = obj.optDouble("photoWidthMm", 35.0).toFloat(),
                    photoHeightMm = obj.optDouble("photoHeightMm", 45.0).toFloat(),
                    lockAspectRatio = obj.optBoolean("lockAspectRatio", true),
                    quantity = obj.optInt("quantity", 8).coerceAtLeast(PassportStudioState.MIN_PASSPORT_QUANTITY),
                    crop = PassportCropSpec(
                        left = obj.optDouble("cropLeft", 0.0).toFloat(),
                        top = obj.optDouble("cropTop", 0.0).toFloat(),
                        right = obj.optDouble("cropRight", 1.0).toFloat(),
                        bottom = obj.optDouble("cropBottom", 1.0).toFloat(),
                        showFaceGuide = obj.optBoolean("showFaceGuide", true)
                    ),
                    edit = PassportEditSpec(
                        brightness = obj.optDouble("brightness", 0.0).toFloat(),
                        contrast = obj.optDouble("contrast", 1.0).toFloat(),
                        saturation = obj.optDouble("saturation", 1.0).toFloat(),
                        autoEnhance = obj.optBoolean("autoEnhance", false),
                        grayscale = obj.optBoolean("grayscale", false),
                        showCutBorder = obj.optBoolean("showCutBorder", true),
                        showCutMarks = obj.optBoolean("showCutMarks", true)
                    ),
                    rotationDegrees = obj.optInt("rotationDegrees", 0),
                    fineTiltDegrees = obj.optDouble("fineTiltDegrees", 0.0).toFloat(),
                    backgroundMode = runCatching { PassportBackgroundMode.valueOf(obj.optString("backgroundMode")) }.getOrDefault(PassportBackgroundMode.ORIGINAL),
                    backgroundTolerance = obj.optDouble("backgroundTolerance", 42.0).toFloat(),
                    backgroundSoftness = obj.optDouble("backgroundSoftness", 14.0).toFloat(),
                    marginHorizontalMm = obj.optDouble("marginHorizontalMm", 10.0).toFloat(),
                    marginVerticalMm = obj.optDouble("marginVerticalMm", 12.0).toFloat(),
                    gapHorizontalMm = obj.optDouble("gapHorizontalMm", 4.0).toFloat(),
                    gapVerticalMm = obj.optDouble("gapVerticalMm", 5.0).toFloat(),
                    isManualArrange = obj.optBoolean("isManualArrange", false),
                    slots = slots,
                    selectedSlotId = slots.firstOrNull()?.id,
                    projectName = obj.optString("name", "Saved Passport Sheet"),
                    projectHasPin = storedHash.isNotBlank()
                )
            }
        }

    suspend fun deleteProject(filePath: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val f = File(filePath)
            val obj = runCatching { JSONObject(f.readText()) }.getOrNull()
            val photoPath = obj?.optString("sourceImagePath", "")
            if (!photoPath.isNullOrBlank()) {
                val pf = File(photoPath)
                if (pf.parentFile?.absolutePath == projectsDir.absolutePath) pf.delete()
            }
            f.delete()
        }.getOrDefault(false)
    }

    companion object {
        fun generateSaltBase64(): String {
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            return bytes.toHexString()
        }

        fun hashPin(pin: String, saltHex: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            // Key-stretching iterations for local PIN verification
            var acc = "$saltHex:$pin".toByteArray(Charsets.UTF_8)
            repeat(1000) {
                digest.reset()
                acc = digest.digest(acc)
            }
            return acc.toHexString()
        }

        fun verifyPin(pin: String, saltHex: String, expectedHash: String): Boolean {
            if (pin.isBlank() || saltHex.isBlank() || expectedHash.isBlank()) return false
            val computed = hashPin(pin, saltHex)
            return MessageDigest.isEqual(computed.toByteArray(Charsets.UTF_8), expectedHash.toByteArray(Charsets.UTF_8))
        }

        private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }
    }
}
