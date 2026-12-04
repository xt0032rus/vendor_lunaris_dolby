/* SPDX-License-Identifier: Apache-2.0 */
package org.lunaris.dolby.domain.models

data class SavedDeviceProfile(
    val key: String,
    val name: String,
    val profile: Int,
    val enabled: Boolean,
    val gains: List<Int>,
    val resetPending: Boolean
)
