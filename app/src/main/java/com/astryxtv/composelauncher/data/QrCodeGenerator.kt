package com.astryxtv.composelauncher.data

import kotlin.math.abs

/**
 * Pure-Kotlin QR Code encoder (Model 2, ECC Level L, Byte mode, Versions 1..6 up to 134 bytes)
 * for local LAN Phone Companion URLs and Donate URLs without external dependencies.
 */
object QrCodeGenerator {

    data class QrMatrix(val size: Int, val modules: BooleanArray) {
        fun get(x: Int, y: Int): Boolean = modules[y * size + x]
    }

    // Version specs for ECC Level L: totalCodewords, dataCodewords, ecPerBlock, blocks
    private data class VersionSpec(val ver: Int, val size: Int, val dataCw: Int, val ecCw: Int)

    private val SPECS = arrayOf(
        VersionSpec(1, 21, 19, 7),
        VersionSpec(2, 25, 34, 10),
        VersionSpec(3, 29, 55, 15),
        VersionSpec(4, 33, 80, 20),
        VersionSpec(5, 37, 108, 26),
        VersionSpec(6, 41, 136, 18), // 2 blocks of (68 data + 18 ec) in v6-L
    )

    private val ALIGN_POS = arrayOf(
        intArrayOf(),
        intArrayOf(),
        intArrayOf(6, 18),
        intArrayOf(6, 22),
        intArrayOf(6, 26),
        intArrayOf(6, 30),
        intArrayOf(6, 34),
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_EXP[i + 255] = x
            GF_LOG[x] = i
            x = x shl 1
            if (x >= 256) x = x xor 0x11D
        }
    }

    private fun gfMul(a: Int, b: Int): Int =
        if (a == 0 || b == 0) 0 else GF_EXP[GF_LOG[a] + GF_LOG[b]]

    private fun rsGeneratorPoly(degree: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until degree) {
            val next = IntArray(poly.size + 1)
            val factor = GF_EXP[i]
            for (j in poly.indices) {
                next[j] = next[j] xor poly[j]
                next[j + 1] = next[j + 1] xor gfMul(poly[j], factor)
            }
            poly = next
        }
        return poly
    }

    private fun rsComputeEcc(data: ByteArray, ecLen: Int): ByteArray {
        val gen = rsGeneratorPoly(ecLen)
        val res = IntArray(ecLen)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor res[0]
            System.arraycopy(res, 1, res, 0, ecLen - 1)
            res[ecLen - 1] = 0
            for (j in 0 until ecLen) {
                res[j] = res[j] xor gfMul(gen[j + 1], factor)
            }
        }
        return ByteArray(ecLen) { res[it].toByte() }
    }

    fun encode(text: String): QrMatrix {
        val raw = text.toByteArray(Charsets.UTF_8)
        // Pick smallest version 1..6 (for >134 bytes, truncate cleanly so QR always renders)
        val spec = SPECS.firstOrNull { raw.size + 2 <= it.dataCw } ?: SPECS.last()
        val payload = if (raw.size + 2 > spec.dataCw) raw.copyOf(spec.dataCw - 2) else raw

        val bits = ArrayList<Int>(spec.dataCw * 8)
        fun pushBits(value: Int, count: Int) {
            for (b in count - 1 downTo 0) bits.add((value ushr b) and 1)
        }

        // Byte mode (0100) + 8-bit character count (versions 1..9)
        pushBits(0b0100, 4)
        pushBits(payload.size, 8)
        for (b in payload) pushBits(b.toInt() and 0xFF, 8)

        val capBits = spec.dataCw * 8
        pushBits(0, minOf(4, capBits - bits.size))
        while (bits.size % 8 != 0) bits.add(0)

        val dataBytes = ByteArray(spec.dataCw)
        val byteCount = bits.size / 8
        for (i in 0 until byteCount) {
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[i * 8 + b]
            dataBytes[i] = v.toByte()
        }
        var padIdx = 0
        for (i in byteCount until spec.dataCw) {
            dataBytes[i] = if (padIdx % 2 == 0) 0xEC.toByte() else 0x11.toByte()
            padIdx++
        }

        val finalBytes: ByteArray = if (spec.ver == 6) {
            // Version 6-L uses 2 blocks of 68 data + 18 ECC, interleaved
            val b1 = dataBytes.copyOfRange(0, 68)
            val b2 = dataBytes.copyOfRange(68, 136)
            val e1 = rsComputeEcc(b1, 18)
            val e2 = rsComputeEcc(b2, 18)
            ByteArray(136 + 36).apply {
                var p = 0
                for (i in 0 until 68) {
                    this[p++] = b1[i]
                    this[p++] = b2[i]
                }
                for (i in 0 until 18) {
                    this[p++] = e1[i]
                    this[p++] = e2[i]
                }
            }
        } else {
            val ecc = rsComputeEcc(dataBytes, spec.ecCw)
            dataBytes + ecc
        }

        val sz = spec.size
        var bestMatrix: QrMatrix? = null
        var bestPenalty = Int.MAX_VALUE

        for (mask in 0..7) {
            val modules = BooleanArray(sz * sz)
            val reserved = BooleanArray(sz * sz)

            fun setFunc(x: Int, y: Int, black: Boolean) {
                modules[y * sz + x] = black
                reserved[y * sz + x] = true
            }

            fun drawFinder(ox: Int, oy: Int) {
                for (dy in -1..7) {
                    for (dx in -1..7) {
                        val x = ox + dx
                        val y = oy + dy
                        if (x in 0 until sz && y in 0 until sz) {
                            val dist = maxOf(abs(dx - 3), abs(dy - 3))
                            setFunc(x, y, dist != 2 && dist != 4)
                        }
                    }
                }
            }

            drawFinder(0, 0)
            drawFinder(sz - 7, 0)
            drawFinder(0, sz - 7)

            for (i in 8 until sz - 8) {
                setFunc(i, 6, i % 2 == 0)
                setFunc(6, i, i % 2 == 0)
            }
            setFunc(8, sz - 8, true) // Dark module

            val align = ALIGN_POS[spec.ver]
            for (ay in align) {
                for (ax in align) {
                    if ((ax == 6 && ay == 6) || (ax == 6 && ay == sz - 7) || (ax == sz - 7 && ay == 6)) continue
                    for (dy in -2..2) {
                        for (dx in -2..2) {
                            setFunc(ax + dx, ay + dy, maxOf(abs(dx), abs(dy)) != 1)
                        }
                    }
                }
            }

            // Reserve format info bits around finders
            for (i in 0..8) {
                if (i != 6) {
                    reserved[8 * sz + i] = true
                    reserved[i * sz + 8] = true
                }
            }
            for (i in 0..7) {
                reserved[8 * sz + (sz - 1 - i)] = true
                if (i < 7) reserved[(sz - 1 - i) * sz + 8] = true
            }

            // Zigzag data placement
            var bitIdx = 0
            val totalBits = finalBytes.size * 8
            var right = sz - 1
            while (right >= 1) {
                if (right == 6) right--
                for (vert in 0 until sz) {
                    for (j in 0..1) {
                        val x = right - j
                        val upward = ((right + 1) and 2) == 0
                        val y = if (upward) sz - 1 - vert else vert
                        if (!reserved[y * sz + x]) {
                            val bit = if (bitIdx < totalBits) {
                                ((finalBytes[bitIdx ushr 3].toInt() ushr (7 - (bitIdx and 7))) and 1) != 0
                            } else {
                                false
                            }
                            val inv = when (mask) {
                                0 -> (x + y) % 2 == 0
                                1 -> y % 2 == 0
                                2 -> x % 3 == 0
                                3 -> (x + y) % 3 == 0
                                4 -> (x / 3 + y / 2) % 2 == 0
                                5 -> (x * y) % 2 + (x * y) % 3 == 0
                                6 -> ((x * y) % 2 + (x * y) % 3) % 2 == 0
                                else -> ((x + y) % 2 + (x * y) % 3) % 2 == 0
                            }
                            modules[y * sz + x] = bit xor inv
                            if (bitIdx < totalBits) bitIdx++
                        }
                    }
                }
                right -= 2
            }

            // Write 15-bit format info (ECC L = 01, mask 0..7)
            val fmtData = (0b01 shl 3) or mask
            var rem = fmtData shl 10
            for (b in 4 downTo 0) {
                if ((rem ushr (b + 10)) and 1 != 0) rem = rem xor (0x537 shl b)
            }
            val fmtBits = ((fmtData shl 10) or rem) xor 0x5412
            // ISO/IEC 18004 Copy 1 (around top-left finder: bit 0 at (8,0) .. bit 14 at (0,8))
            for (i in 0..5) modules[i * sz + 8] = ((fmtBits ushr i) and 1) != 0
            modules[7 * sz + 8] = ((fmtBits ushr 6) and 1) != 0
            modules[8 * sz + 8] = ((fmtBits ushr 7) and 1) != 0
            modules[8 * sz + 7] = ((fmtBits ushr 8) and 1) != 0
            for (i in 9..14) modules[8 * sz + (14 - i)] = ((fmtBits ushr i) and 1) != 0
            // ISO/IEC 18004 Copy 2 (top-right horizontal & bottom-left vertical)
            for (i in 0..7) modules[8 * sz + (sz - 1 - i)] = ((fmtBits ushr i) and 1) != 0
            for (i in 8..14) modules[(sz - 15 + i) * sz + 8] = ((fmtBits ushr i) and 1) != 0

            val penalty = scoreMask(modules, sz)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMatrix = QrMatrix(sz, modules)
            }
        }
        return bestMatrix!!
    }

    private fun scoreMask(m: BooleanArray, sz: Int): Int {
        var score = 0
        for (y in 0 until sz) {
            var runCol = false
            var runLen = 0
            for (x in 0 until sz) {
                val c = m[y * sz + x]
                if (x == 0 || c != runCol) {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runCol = c
                    runLen = 1
                } else {
                    runLen++
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (x in 0 until sz) {
            var runCol = false
            var runLen = 0
            for (y in 0 until sz) {
                val c = m[y * sz + x]
                if (y == 0 || c != runCol) {
                    if (runLen >= 5) score += 3 + (runLen - 5)
                    runCol = c
                    runLen = 1
                } else {
                    runLen++
                }
            }
            if (runLen >= 5) score += 3 + (runLen - 5)
        }
        for (y in 0 until sz - 1) {
            for (x in 0 until sz - 1) {
                val c = m[y * sz + x]
                if (c == m[y * sz + x + 1] && c == m[(y + 1) * sz + x] && c == m[(y + 1) * sz + x + 1]) {
                    score += 3
                }
            }
        }
        return score
    }
}
