/* SPDX-License-Identifier: Apache-2.0 */
package org.lunaris.dolby.domain.models

import org.lunaris.dolby.DolbyConstants.DsParam
import org.lunaris.dolby.R

// Parameter IDs/ranges cross-checked with HelloDolby commit 189412946aa1c7d3820ad0f6d4adfc100b2609ba.
// https://github.com/xiaomi17-pudding-dev/hardware_hellodolby
enum class AdvancedParameter(
    val param: DsParam, val label: Int, val maximum: Int, val speakerOnly: Boolean = false
) {
    IEQ_AMOUNT(DsParam.IEQ_AMOUNT, R.string.dolby_ieq_amount, 16),
    DIALOGUE_DUCKING(DsParam.DIALOGUE_DUCKING, R.string.dolby_dialogue_ducking, 16),
    VIRTUAL_BASS(DsParam.VIRTUAL_BASS_ENABLE, R.string.dolby_virtual_bass, 1, true),
    REVERB_ENABLE(DsParam.REVERB_SUPPRESSION_ENABLE, R.string.dolby_reverb_enable, 1),
    REVERB_AMOUNT(DsParam.REVERB_SUPPRESSION_AMOUNT, R.string.dolby_reverb_amount, 9),
    LEVELER_AMOUNT(DsParam.VOLUME_LEVELER_AMOUNT, R.string.dolby_leveler_amount, 10);

    val preferenceKey: String get() = "advanced_${param.id}"
}
