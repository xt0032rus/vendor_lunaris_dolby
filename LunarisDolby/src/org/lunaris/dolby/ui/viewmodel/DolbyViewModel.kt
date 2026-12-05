/*
 * Copyright (C) 2024-2025 Lunaris AOSP
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lunaris.dolby.ui.viewmodel

import org.lunaris.dolby.R

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import org.lunaris.dolby.DolbyConstants
import org.lunaris.dolby.data.DspCommandQueue
import org.lunaris.dolby.data.DolbyRepository
import org.lunaris.dolby.domain.models.*
import org.lunaris.dolby.service.DolbyEffectService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelChildren

class DolbyViewModel(application: Application) : AndroidViewModel(application) {

    private val commands = DspCommandQueue { DolbyConstants.dlog(TAG, "DSP command failed: ${it.message}") }
    private val _advanced = MutableStateFlow<Map<AdvancedParameter, Int>>(emptyMap())
    val advanced: StateFlow<Map<AdvancedParameter, Int>> = _advanced.asStateFlow()
    private val _diagnostics = MutableStateFlow("")
    val diagnostics: StateFlow<String> = _diagnostics.asStateFlow()

    private val deviceProfiles = org.lunaris.dolby.data.DeviceStateManager(application)
    private val _savedDevices = MutableStateFlow<List<SavedDeviceProfile>>(emptyList())
    val savedDevices: StateFlow<List<SavedDeviceProfile>> = _savedDevices.asStateFlow()

    private val backups = org.lunaris.dolby.data.SettingsBackupManager(application)
    private val _transferStatus = MutableStateFlow("")
    val transferStatus: StateFlow<String> = _transferStatus.asStateFlow()
    private val _headroom = MutableStateFlow(false)
    val headroom: StateFlow<Boolean> = _headroom.asStateFlow()

    private val repository = DolbyRepository(application)

    private val _uiState = MutableStateFlow<DolbyUiState>(DolbyUiState.Loading)
    val uiState: StateFlow<DolbyUiState> = _uiState.asStateFlow()
    val currentProfile: StateFlow<Int> = repository.currentProfile
    
    private var speakerStateJob: Job? = null
    private var profileChangeJob: Job? = null
    @Volatile private var isCleared = false

    init {
        DolbyConstants.dlog(TAG, "ViewModel initialized")
        loadSettings()
        observeSpeakerState()
        observeProfileChanges()
    }
    
    private fun observeSpeakerState() {
        speakerStateJob?.cancel()
        speakerStateJob = viewModelScope.launch {
            repository.isOnSpeaker.collect { 
                if (!isCleared) {
                    DolbyConstants.dlog(TAG, "Speaker state changed: $it")
                    loadSettings()
                }
            }
        }
    }
    
    private fun observeProfileChanges() {
        profileChangeJob?.cancel()
        profileChangeJob = viewModelScope.launch {
            repository.currentProfile.collect {
                if (!isCleared) {
                    DolbyConstants.dlog(TAG, "Profile changed to: $it")
                    loadSettings()
                }
            }
        }
    }

    fun loadSettings() {
        if (isCleared) {
            DolbyConstants.dlog(TAG, "ViewModel cleared, skipping loadSettings")
            return
        }
        
        commands.submit("loadSettings") {
            try {
                _headroom.value = repository.headroomEnabled()
                val enabled = repository.getDolbyEnabled()
                val profile = repository.getCurrentProfile()
                val bandMode = repository.getBandMode()
                
                val settings = DolbySettings(
                    enabled = enabled,
                    currentProfile = profile,
                    bassEnhancerEnabled = repository.getBassEnhancerEnabled(profile),
                    volumeLevelerEnabled = repository.getVolumeLevelerEnabled(profile),
                    bandMode = bandMode
                )
                
                _advanced.value = repository.getAdvancedSettings(profile)
                val profileSettings = ProfileSettings(
                    profile = profile,
                    ieqPreset = repository.getIeqPreset(profile),
                    headphoneVirtualizerEnabled = repository.getHeadphoneVirtualizerEnabled(profile),
                    speakerVirtualizerEnabled = repository.getSpeakerVirtualizerEnabled(profile),
                    stereoWideningAmount = repository.getStereoWideningAmount(profile),
                    dialogueEnhancerEnabled = repository.getDialogueEnhancerEnabled(profile),
                    dialogueEnhancerAmount = repository.getDialogueEnhancerAmount(profile),
                    bassLevel = repository.getBassLevel(profile),
                    midLevel = repository.getMidLevel(profile),
                    trebleLevel = repository.getTrebleLevel(profile),
                    bassCurve = repository.getBassCurve(profile)
                )
                
                if (!isCleared) {
                    _uiState.value = DolbyUiState.Success(
                        settings = settings,
                        profileSettings = profileSettings,
                        currentPresetName = repository.getPresetName(profile),
                        isOnSpeaker = repository.isOnSpeaker.value
                    )
                }
            } catch (e: Exception) {
                if (!isCleared) {
                    DolbyConstants.dlog(TAG, "Error loading settings: ${e.message}")
                    _uiState.value = DolbyUiState.Error(getApplication<Application>().getString(R.string.dolby_unknown_error))
                }
            }
        }
    }

    fun setDolbyEnabled(enabled: Boolean) {
        commands.submit {
            try {
                repository.setDolbyEnabled(enabled)
                if (enabled) {
                    DolbyEffectService.start(getApplication())
                } else {
                    DolbyEffectService.stop(getApplication())
                }
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting Dolby enabled: ${e.message}")
            }
        }
    }

    fun setProfile(profile: Int) {
        commands.submit {
            try {
                repository.setCurrentProfile(profile)
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting profile: ${e.message}")
            }
        }
    }

    fun setBassEnhancer(enabled: Boolean) {
        commands.submit {
            try {
                val profile = repository.getCurrentProfile()
                repository.setBassEnhancerEnabled(profile, enabled)
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting bass enhancer: ${e.message}")
            }
        }
    }

    fun setBassLevel(level: Int) {
        commands.submit("setBassLevel") {
            try {
                val profile = repository.getCurrentProfile()
                repository.setBassLevel(profile, level)
                loadSettings()
            } catch (e: IllegalArgumentException) {
                DolbyConstants.dlog(TAG, getApplication<Application>().getString(R.string.dolby_bass_error))
                _uiState.value = DolbyUiState.Error(getApplication<Application>().getString(R.string.dolby_bass_error))
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting bass level: ${e.message}")
                _uiState.value = DolbyUiState.Error(getApplication<Application>().getString(R.string.dolby_bass_error))
            }
        }
    }

    fun setBassCurve(curve: Int) {
        commands.submit {
            try {
                val profile = repository.getCurrentProfile()
                repository.setBassCurve(profile, curve)
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting bass curve: ${e.message}")
            }
        }
    }

    fun setMidLevel(level: Int) {
        commands.submit("setMidLevel") {
            try {
                val profile = repository.getCurrentProfile()
                repository.setMidLevel(profile, level)
                loadSettings()
            } catch (e: IllegalArgumentException) {
                DolbyConstants.dlog(TAG, getApplication<Application>().getString(R.string.dolby_mid_error))
                _uiState.value = DolbyUiState.Error(getApplication<Application>().getString(R.string.dolby_mid_error))
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting mid level: ${e.message}")
                _uiState.value = DolbyUiState.Error(getApplication<Application>().getString(R.string.dolby_mid_error))
            }
        }
    }

    fun setTrebleLevel(level: Int) {
        commands.submit("setTrebleLevel") {
            try {
                val profile = repository.getCurrentProfile()
                repository.setTrebleLevel(profile, level)
                loadSettings()
            } catch (e: IllegalArgumentException) {
                DolbyConstants.dlog(TAG, getApplication<Application>().getString(R.string.dolby_treble_error))
                _uiState.value = DolbyUiState.Error(getApplication<Application>().getString(R.string.dolby_treble_error))
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting treble level: ${e.message}")
                _uiState.value = DolbyUiState.Error(getApplication<Application>().getString(R.string.dolby_treble_error))
            }
        }
    }

    fun setVolumeLeveler(enabled: Boolean) {
        commands.submit {
            try {
                val profile = repository.getCurrentProfile()
                repository.setVolumeLevelerEnabled(profile, enabled)
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting volume leveler: ${e.message}")
            }
        }
    }

    fun setIeqPreset(preset: Int) {
        commands.submit {
            try {
                val profile = repository.getCurrentProfile()
                repository.setIeqPreset(profile, preset)
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting IEQ preset: ${e.message}")
            }
        }
    }

    fun setHeadphoneVirtualizer(enabled: Boolean) {
        commands.submit {
            try {
                val profile = repository.getCurrentProfile()
                repository.setHeadphoneVirtualizerEnabled(profile, enabled)
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting headphone virtualizer: ${e.message}")
            }
        }
    }

    fun setSpeakerVirtualizer(enabled: Boolean) {
        commands.submit {
            try {
                val profile = repository.getCurrentProfile()
                repository.setSpeakerVirtualizerEnabled(profile, enabled)
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting speaker virtualizer: ${e.message}")
            }
        }
    }

    fun setStereoWidening(amount: Int) {
        commands.submit("setStereoWidening") {
            try {
                val profile = repository.getCurrentProfile()
                repository.setStereoWideningAmount(profile, amount)
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting stereo widening: ${e.message}")
            }
        }
    }

    fun setDialogueEnhancer(enabled: Boolean) {
        commands.submit {
            try {
                val profile = repository.getCurrentProfile()
                repository.setDialogueEnhancerEnabled(profile, enabled)
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting dialogue enhancer: ${e.message}")
            }
        }
    }

    fun setDialogueEnhancerAmount(amount: Int) {
        commands.submit("setDialogueEnhancerAmount") {
            try {
                val profile = repository.getCurrentProfile()
                repository.setDialogueEnhancerAmount(profile, amount)
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error setting dialogue enhancer amount: ${e.message}")
            }
        }
    }

    fun resetAllProfiles() {
        commands.submit {
            try {
                repository.resetAllProfiles()
                loadSettings()
            } catch (e: Exception) {
                DolbyConstants.dlog(TAG, "Error resetting profiles: ${e.message}")
            }
        }
    }

    fun updateSpeakerState() {
        if (!isCleared) {
            commands.submit {
                repository.updateSpeakerState()
            }
        }
    }
    
    fun setAdvancedSetting(setting: AdvancedParameter, value: Int) {
        commands.submit("advanced:${setting.name}") {
            try {
                repository.setAdvancedSetting(repository.getCurrentProfile(), setting, value)
                loadSettings()
            } catch (e: Exception) {
                _diagnostics.value = "${setting.name}: ${e.javaClass.simpleName}: ${e.message}"
                _advanced.value = _advanced.value - setting
            }
        }
    }

    fun setHeadroom(enabled: Boolean) {
        commands.submit {
            try {
                repository.setHeadroomEnabled(enabled)
                loadSettings()
            } catch (e: Exception) { _transferStatus.value = "${e.message}" }
        }
    }

    fun transferSettings(uri: android.net.Uri, restore: Boolean) {
        commands.submit {
            val app = getApplication<Application>()
            try {
                val audio = app.getSystemService(android.media.AudioManager::class.java)
                check(!restore || audio.mode == android.media.AudioManager.MODE_NORMAL) { app.getString(org.lunaris.dolby.R.string.dolby_backup_call) }
                if (restore) {
                    backups.restore(uri)
                    repository.invalidateSettingsCaches()
                    app.startService(android.content.Intent(app, DolbyEffectService::class.java)
                        .setAction(DolbyEffectService.ACTION_RELOAD_SETTINGS))
                    app.startService(android.content.Intent(app, org.lunaris.dolby.service.AppProfileMonitorService::class.java)
                        .setAction(org.lunaris.dolby.service.AppProfileMonitorService.ACTION_RELOAD_SETTINGS))
                    loadSettings()
                    refreshSavedDevices()
                } else backups.export(uri)
                _transferStatus.value = app.getString(if (restore) org.lunaris.dolby.R.string.dolby_backup_restored
                    else org.lunaris.dolby.R.string.dolby_backup_exported)
            } catch (e: Exception) {
                val detail = if (e.message == app.getString(R.string.dolby_backup_call)) {
                    app.getString(R.string.dolby_backup_call)
                } else {
                    app.getString(R.string.dolby_backup_invalid)
                }
                _transferStatus.value = app.getString(R.string.dolby_backup_error, detail)
            }
        }
    }

    fun refreshSavedDevices() {
        commands.submit("saved-devices") { _savedDevices.value = deviceProfiles.savedProfiles() }
    }

    fun forgetDeviceProfile(key: String) {
        commands.submit {
            deviceProfiles.forgetSnapshot(key)
            refreshSavedDevices()
        }
    }

    fun resetDeviceProfile(key: String) {
        commands.submit {
            deviceProfiles.resetOnNextConnection(key)
            refreshSavedDevices()
        }
    }

    fun refreshDiagnostics() {
        commands.submit("diagnostics") { _diagnostics.value = repository.diagnosticReport() }
    }

    fun exportDiagnostics(uri: android.net.Uri) {
        commands.submit {
            try {
                val report = repository.diagnosticReport()
                getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                    ?.bufferedWriter()?.use { it.write(report) }
                    ?: error("Cannot open diagnostic document")
                _diagnostics.value = report
            } catch (e: Exception) {
                _diagnostics.value = getApplication<Application>().getString(R.string.dolby_export_error)
            }
        }
    }

    override fun onCleared() {
        DolbyConstants.dlog(TAG, "ViewModel onCleared")
        isCleared = true
        viewModelScope.coroutineContext.cancelChildren()
        speakerStateJob?.cancel()
        speakerStateJob = null
        profileChangeJob?.cancel()
        profileChangeJob = null
        commands.close { repository.close() }
        super.onCleared()
    }
    
    companion object {
        private const val TAG = "DolbyViewModel"
    }
}
