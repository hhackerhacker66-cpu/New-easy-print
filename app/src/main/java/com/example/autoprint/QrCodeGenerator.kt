package com.example.autoprint

import android.graphics.Bitmap
import android.graphics.Color
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin ISO/IEC 18004 QR Code Generator (Byte Mode, Error Correction Level M, Versions 1..8).
 * Produces crisp, camera-scannable QR bitmaps for local HTTP server URLs with zero external dependencies.
 */
object QrCodeGenerator {

    private data class VersionSpec(
        val version: Int,
        val totalCodewords: Int,
        val ecCodewordsPerBlock: Int,
        val numBlocksG1: Int,
        val dataCodewordsG1: Int,
        val numBlocksG2: Int = 0,
        val dataCodewordsG2: Int = 0,
        val alignmentCenters: IntArray = intArrayOf()
    ) {
        val totalDataCodewords: Int get() = numBlocksG1 * dataCodewordsG1 + numBlocksG2 * dataCodewordsG2
        val size: Int get() = 17 + 4 * version
    }

    // Standard ISO/IEC 18004 Version 1..8 Error Correction Level M tables
    private val VERSION_SPECS_M = listOf(
        VersionSpec(1, 26, 10, 1, 16, alignmentCenters = intArrayOf()),
        VersionSpec(2, 44, 16, 1, 28, alignmentCenters = intArrayOf(6, 18)),
        VersionSpec(3, 70, 26, 1, 44, alignmentCenters = intArrayOf(6, 22)),
        VersionSpec(4, 100, 18, 2, 32, alignmentCenters = intArrayOf(6, 26)),
        VersionSpec(5, 134, 24, 2, 43, alignmentCenters = intArrayOf(6, 30)),
        VersionSpec(6, 172, 16, 4, 27, alignmentCenters = intArrayOf(6, 34)),
        VersionSpec(7, 196, 18, 4, 31, alignmentCenters = intArrayOf(6, 22, 38)),
        VersionSpec(8, 242, 22, 2, 38, numBlocksG2 = 2, dataCodewordsG2 = 39, alignmentCenters = intArrayOf(6, 24, 42))
    )

    // Precomputed 15-bit format info for EC Level M (00) and Mask 0..7 (BCH(15,5) ^ 0x5412)
    private val FORMAT_INFO_M = intArrayOf(
        0x5412, 0x5125, 0x5E7C, 0x5B4B, 0x45F9, 0x40CE, 0x4F97, 0x4AA0
    )

    // Precomputed 18-bit version info for Versions 7 & 8 (BCH(18,6))
    private val VERSION_INFO = mapOf(
        7 to 0x07C94,
        8 to 0x085BC
    )

    fun encodeToMatrix(content: String): Array<BooleanArray> {
        val dataBytes = content.toByteArray(StandardCharsets.UTF_8)
        // Byte mode header = 4-bit mode (0100) + 8-bit length + data + 4-bit terminator
        val spec = VERSION_SPECS_M.firstOrNull { dataBytes.size + 2 <= it.totalDataCodewords }
            ?: error("QR content too long (${dataBytes.size} bytes, max 152 bytes)")

        val dataCodewords = buildDataCodewords(dataBytes, spec.totalDataCodewords)
        val interleaved = interleaveWithEc(dataCodewords, spec)
        return buildBestMaskedMatrix(interleaved, spec)
    }

    fun generateBitmap(
        content: String,
        sizePx: Int = 640,
        darkColor: Int = Color.parseColor("#0F172A"),
        lightColor: Int = Color.WHITE
    ): Bitmap {
        val matrix = encodeToMatrix(content)
        val moduleCount = matrix.size
        val quietZone = 4
        val totalModules = moduleCount + quietZone * 2
        val scale = (sizePx / totalModules).coerceAtLeast(4)
        val bitmapSize = totalModules * scale
        val pixels = IntArray(bitmapSize * bitmapSize) { lightColor }

        for (y in 0 until moduleCount) {
            for (x in 0 until moduleCount) {
                if (matrix[y][x]) {
                    val startX = (x + quietZone) * scale
                    val startY = (y + quietZone) * scale
                    for (dy in 0 until scale) {
                        val rowOffset = (startY + dy) * bitmapSize + startX
                        for (dx in 0 until scale) {
                            pixels[rowOffset + dx] = darkColor
                        }
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, bitmapSize, bitmapSize, Bitmap.Config.ARGB_8888)
    }

    private fun buildDataCodewords(data: ByteArray, capacityBytes: Int): IntArray {
        val bits = ArrayList<Int>(capacityBytes * 8)
        fun appendBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add((value ushr i) and 1)
        }
        // Mode indicator: Byte mode = 0100
        appendBits(0b0100, 4)
        // Character count indicator (8 bits for versions 1..9)
        appendBits(data.size, 8)
        for (b in data) appendBits(b.toInt() and 0xFF, 8)

        val capacityBits = capacityBytes * 8
        // Terminator up to 4 zero bits
        val termLen = minOf(4, capacityBits - bits.size)
        repeat(termLen) { bits.add(0) }
        // Pad to byte boundary
        while (bits.size % 8 != 0) bits.add(0)

        val out = IntArray(capacityBytes)
        var byteIdx = 0
        var bitIdx = 0
        while (bitIdx < bits.size && byteIdx < capacityBytes) {
            var v = 0
            for (k in 0 until 8) {
                v = (v shl 1) or bits[bitIdx++]
            }
            out[byteIdx++] = v
        }
        // Pad codewords alternating 0xEC and 0x11
        val pad = intArrayOf(0xEC, 0x11)
        var p = 0
        while (byteIdx < capacityBytes) {
            out[byteIdx++] = pad[p++ and 1]
        }
        return out
    }

    private fun interleaveWithEc(data: IntArray, spec: VersionSpec): IntArray {
        val dataBlocks = mutableListOf<IntArray>()
        val ecBlocks = mutableListOf<IntArray>()
        val generator = rsGeneratorPoly(spec.ecCodewordsPerBlock)
        var offset = 0

        repeat(spec.numBlocksG1) {
            val block = data.copyOfRange(offset, offset + spec.dataCodewordsG1)
            offset += spec.dataCodewordsG1
            dataBlocks.add(block)
            ecBlocks.add(rsRemainder(block, generator))
        }
        repeat(spec.numBlocksG2) {
            val block = data.copyOfRange(offset, offset + spec.dataCodewordsG2)
            offset += spec.dataCodewordsG2
            dataBlocks.add(block)
            ecBlocks.add(rsRemainder(block, generator))
        }

        val result = IntArray(spec.totalCodewords)
        var idx = 0
        val maxDataLen = maxOf(spec.dataCodewordsG1, spec.dataCodewordsG2)
        for (i in 0 until maxDataLen) {
            for (blk in dataBlocks) {
                if (i < blk.size) result[idx++] = blk[i]
            }
        }
        for (i in 0 until spec.ecCodewordsPerBlock) {
            for (ec in ecBlocks) {
                result[idx++] = ec[i]
            }
        }
        return result
    }

    private fun buildBestMaskedMatrix(codewords: IntArray, spec: VersionSpec): Array<BooleanArray> {
        val size = spec.size
        val isFunction = Array(size) { BooleanArray(size) }
        val base = Array(size) { BooleanArray(size) }

        drawFunctionPatterns(base, isFunction, spec)
        placeDataBits(base, isFunction, codewords)

        var bestPenalty = Int.MAX_VALUE
        var bestMatrix = base

        for (mask in 0 until 8) {
            val candidate = Array(size) { r -> base[r].clone() }
            for (r in 0 until size) {
                for (c in 0 until size) {
                    if (!isFunction[r][c] && shouldInvert(mask, r, c)) {
                        candidate[r][c] = !candidate[r][c]
                    }
                }
            }
            drawFormatBits(candidate, FORMAT_INFO_M[mask])
            VERSION_INFO[spec.version]?.let { drawVersionBits(candidate, it) }
            val penalty = evaluatePenalty(candidate)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMatrix = candidate
            }
        }
        return bestMatrix
    }

    private fun drawFunctionPatterns(
        matrix: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        spec: VersionSpec
    ) {
        val size = spec.size

        fun setFunc(r: Int, c: Int, dark: Boolean) {
            if (r in 0 until size && c in 0 until size) {
                matrix[r][c] = dark
                isFunction[r][c] = true
            }
        }

        // Finder patterns + 1-module white separators
        fun drawFinder(top: Int, left: Int) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val r = top + dr
                    val c = left + dc
                    if (r in 0 until size && c in 0 until size) {
                        val inOuter = dr in 0..6 && dc in 0..6
                        val isBorder = dr == 0 || dr == 6 || dc == 0 || dc == 6
                        val isCenter = dr in 2..4 && dc in 2..4
                        setFunc(r, c, inOuter && (isBorder || isCenter))
                    }
                }
            }
        }
        drawFinder(0, 0)
        drawFinder(0, size - 7)
        drawFinder(size - 7, 0)

        // Alignment patterns
        val centers = spec.alignmentCenters
        for (cy in centers) {
            for (cx in centers) {
                if (isFunction[cy][cx]) continue // overlaps finder
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        val dark = kotlin.math.max(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1
                        setFunc(cy + dr, cx + dc, dark)
                    }
                }
            }
        }

        // Timing patterns
        for (i in 8 until size - 8) {
            val dark = (i % 2 == 0)
            setFunc(6, i, dark)
            setFunc(i, 6, dark)
        }

        // Reserve Format Info areas
        for (i in 0..8) {
            if (!isFunction[8][i]) setFunc(8, i, false)
            if (!isFunction[i][8]) setFunc(i, 8, false)
        }
        for (i in size - 8 until size) {
            if (!isFunction[8][i]) setFunc(8, i, false)
            if (!isFunction[i][8]) setFunc(i, 8, false)
        }
        // Dark module (always dark at [4*v + 9, 8])
        setFunc(size - 8, 8, true)

        // Reserve Version Info areas for v >= 7
        if (spec.version >= 7) {
            for (i in 0 until 6) {
                for (j in 0 until 3) {
                    setFunc(i, size - 11 + j, false)
                    setFunc(size - 11 + j, i, false)
                }
            }
        }
    }

    private fun placeDataBits(
        matrix: Array<BooleanArray>,
        isFunction: Array<BooleanArray>,
        codewords: IntArray
    ) {
        val size = matrix.size
        var bitIndex = 0
        val totalBits = codewords.size * 8
        var upward = true
        var col = size - 1

        while (col >= 1) {
            if (col == 6) col-- // Skip vertical timing column
            for (step in 0 until size) {
                val row = if (upward) size - 1 - step else step
                for (dx in 0..1) {
                    val c = col - dx
                    if (!isFunction[row][c]) {
                        val bit = if (bitIndex < totalBits) {
                            ((codewords[bitIndex ushr 3] ushr (7 - (bitIndex and 7))) and 1) != 0
                        } else false
                        matrix[row][c] = bit
                        bitIndex++
                    }
                }
            }
            upward = !upward
            col -= 2
        }
    }

    private fun drawFormatBits(matrix: Array<BooleanArray>, bits: Int) {
        val size = matrix.size
        // Primary copy around top-left finder
        for (i in 0..5) matrix[8][i] = ((bits ushr (14 - i)) and 1) != 0
        matrix[8][7] = ((bits ushr 8) and 1) != 0
        matrix[8][8] = ((bits ushr 7) and 1) != 0
        matrix[7][8] = ((bits ushr 6) and 1) != 0
        for (i in 9..14) matrix[14 - i][8] = ((bits ushr (14 - i)) and 1) != 0

        // Secondary copy along bottom-left & top-right
        for (i in 0..7) matrix[8][size - 1 - i] = ((bits ushr i) and 1) != 0
        for (i in 8..14) matrix[size - 15 + i][8] = ((bits ushr i) and 1) != 0
        matrix[size - 8][8] = true
    }

    private fun drawVersionBits(matrix: Array<BooleanArray>, versionBits: Int) {
        val size = matrix.size
        for (i in 0 until 18) {
            val dark = ((versionBits ushr i) and 1) != 0
            val a = size - 11 + (i % 3)
            val b = i / 3
            matrix[a][b] = dark
            matrix[b][a] = dark
        }
    }

    private fun shouldInvert(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> ((r / 2) + (c / 3)) % 2 == 0
        5 -> ((r * c) % 2 + (r * c) % 3) == 0
        6 -> (((r * c) % 2 + (r * c) % 3) % 2) == 0
        else -> (((r + c) % 2 + (r * c) % 3) % 2) == 0
    }

    private fun evaluatePenalty(m: Array<BooleanArray>): Int {
        val n = m.size
        var penalty = 0
        // Rule 1: adjacent modules in row/col
        for (r in 0 until n) {
            var run = 1
            for (c in 1 until n) {
                if (m[r][c] == m[r][c - 1]) {
                    run++
                    if (run == 5) penalty += 3 else if (run > 5) penalty += 1
                } else run = 1
            }
        }
        for (c in 0 until n) {
            var run = 1
            for (r in 1 until n) {
                if (m[r][c] == m[r - 1][c]) {
                    run++
                    if (run == 5) penalty += 3 else if (run > 5) penalty += 1
                } else run = 1
            }
        }
        // Rule 2: 2x2 blocks
        for (r in 0 until n - 1) {
            for (c in 0 until n - 1) {
                val v = m[r][c]
                if (v == m[r][c + 1] && v == m[r + 1][c] && v == m[r + 1][c + 1]) penalty += 3
            }
        }
        return penalty
    }

    // GF(256) arithmetic with primitive polynomial 0x11D
    private fun gfMultiply(a: Int, b: Int): Int {
        var res = 0
        var aa = a
        var bb = b
        while (bb > 0) {
            if ((bb and 1) != 0) res = res xor aa
            aa = aa shl 1
            if ((aa and 0x100) != 0) aa = aa xor 0x11D
            bb = bb ushr 1
        }
        return res
    }

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = IntArray(degree)
        poly[degree - 1] = 1
        var root = 1
        repeat(degree) {
            val next = IntArray(degree)
            for (j in 0 until degree) {
                next[j] = gfMultiply(poly[j], root)
                if (j + 1 < degree) next[j] = next[j] xor poly[j + 1]
            }
            poly = next
            root = gfMultiply(root, 2)
        }
        return poly
    }

    private fun rsRemainder(data: IntArray, generator: IntArray): IntArray {
        val rem = IntArray(generator.size)
        for (b in data) {
            val factor = b xor rem[0]
            System.arraycopy(rem, 1, rem, 0, rem.size - 1)
            rem[rem.size - 1] = 0
            for (i in generator.indices) {
                rem[i] = rem[i] xor gfMultiply(generator[i], factor)
            }
        }
        return rem
    }
}
