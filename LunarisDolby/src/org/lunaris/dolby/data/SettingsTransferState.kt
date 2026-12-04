/* SPDX-License-Identifier: Apache-2.0 */
package org.lunaris.dolby.data

import kotlinx.coroutines.flow.MutableStateFlow

object SettingsTransferState {
    internal val lock = Any()
    @Volatile var restoring = false
        internal set
    val revision = MutableStateFlow(0L)
}
