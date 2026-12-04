/* SPDX-License-Identifier: Apache-2.0 */
package org.lunaris.dolby.data

import kotlin.math.roundToInt

/** GEQ attenuation, not a master limiter. Preserve requested gains separately. */
object EqHeadroom {
    fun protect(requested: IntArray): IntArray {
        val gains = requested.map { it.coerceIn(-150, 150) }.toIntArray()
        val peak = gains.maxOrNull() ?: return gains
        if (peak <= 0) return gains
        val span = peak - gains.min()
        // Fit the whole curve into the available cut range, without hard clipping its valleys.
        val scale = if (span > 150) 150.0 / span else 1.0
        return gains.map { ((it - peak) * scale).roundToInt().coerceIn(-150, 0) }.toIntArray()
    }
}
