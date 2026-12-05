/* SPDX-License-Identifier: Apache-2.0 */
package org.lunaris.dolby.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.unit.dp
import org.lunaris.dolby.R
import org.lunaris.dolby.domain.models.SavedDeviceProfile
import org.lunaris.dolby.ui.viewmodel.DolbyViewModel

@Composable
fun DeviceProfileManager(viewModel: DolbyViewModel, onDismiss: () -> Unit) {
    val devices by viewModel.savedDevices.collectAsState()
    var confirmation by remember { mutableStateOf<Pair<SavedDeviceProfile, Boolean>?>(null) }
    LaunchedEffect(Unit) { viewModel.refreshSavedDevices() }
    val names = stringArrayResource(R.array.dolby_profile_entries)
    val ids = stringArrayResource(R.array.dolby_profile_values)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dolby_saved_devices)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { Text(stringResource(R.string.dolby_device_manager_hint)) }
                if (devices.isEmpty()) item { Text(stringResource(R.string.dolby_no_saved_devices)) }
                items(devices, key = { it.key }) { device ->
                    Surface(tonalElevation = 2.dp, shape = MaterialTheme.shapes.medium) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(when (device.name) {
                                "Phone Speaker" -> stringResource(R.string.dolby_device_speaker)
                                "Wired Headphones" -> stringResource(R.string.dolby_device_wired)
                                "USB Audio" -> stringResource(R.string.dolby_device_usb)
                                "Bluetooth Device" -> stringResource(R.string.dolby_device_bluetooth)
                                "Audio Device" -> stringResource(R.string.dolby_device_audio)
                                else -> device.name
                            }, style = MaterialTheme.typography.titleMedium)
                            val profile = names.getOrNull(ids.indexOf(device.profile.toString())) ?: device.profile.toString()
                            Text(stringResource(R.string.dolby_saved_profile, profile))
                            Text(stringResource(if (device.enabled) R.string.dolby_saved_on else R.string.dolby_saved_off))
                            if (device.gains.isNotEmpty()) {
                                Text(stringResource(R.string.dolby_saved_eq, device.gains.size,
                                    device.gains.min().div(10f), device.gains.max().div(10f)))
                            }
                            if (device.resetPending) Text(stringResource(R.string.dolby_device_reset_pending))
                            Row {
                                TextButton(onClick = { confirmation = device to false }, enabled = !device.resetPending) {
                                    Text(stringResource(R.string.dolby_device_reset))
                                }
                                TextButton(onClick = { confirmation = device to true }) {
                                    Text(stringResource(R.string.dolby_device_forget))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = {
            TextButton(onClick = { viewModel.refreshSavedDevices() }) { Text(stringResource(R.string.dolby_device_refresh)) }
        }
    )
    confirmation?.let { (device, forget) ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(when (device.name) {
                                "Phone Speaker" -> stringResource(R.string.dolby_device_speaker)
                                "Wired Headphones" -> stringResource(R.string.dolby_device_wired)
                                "USB Audio" -> stringResource(R.string.dolby_device_usb)
                                "Bluetooth Device" -> stringResource(R.string.dolby_device_bluetooth)
                                "Audio Device" -> stringResource(R.string.dolby_device_audio)
                                else -> device.name
                            }) },
            text = { Text(stringResource(if (forget) R.string.dolby_device_forget_hint else R.string.dolby_device_reset_hint)) },
            confirmButton = {
                TextButton(onClick = {
                    if (forget) viewModel.forgetDeviceProfile(device.key) else viewModel.resetDeviceProfile(device.key)
                    confirmation = null
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }
}
