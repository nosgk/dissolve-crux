package com.dissolvecrux.app

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.dissolvecrux.app.data.StudioOrientationMode
import com.dissolvecrux.app.service.PlaybackService
import com.dissolvecrux.app.service.PlaybackServiceState
import com.dissolvecrux.app.service.SleepTimerState
import com.dissolvecrux.app.ui.DissolveMixerScreen
import com.dissolvecrux.app.ui.DissolveTheme
import com.dissolvecrux.app.ui.LocalAppContext
import com.dissolvecrux.app.ui.createLocalizedContext
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val serviceFlow = MutableStateFlow<PlaybackService?>(null)
    private var isBound = false
    private var pendingImportFolderId: String? = null

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val pickAudioDocuments =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            val svc = serviceFlow.value
            val folderId = pendingImportFolderId
            pendingImportFolderId = null
            if (svc != null && uris.isNotEmpty()) {
                svc.importLocalAudioMaterials(uris, folderId) { importedCount ->
                    if (importedCount > 0) {
                        Toast.makeText(
                            this,
                            getString(R.string.folder_import_success, importedCount),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? PlaybackService.LocalBinder
            serviceFlow.value = binder?.getService()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceFlow.value = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        requestNotificationPermissionIfNeeded()

        startService(Intent(this, PlaybackService::class.java))

        setContent {
            val boundService by serviceFlow.collectAsState()
            val playbackState by (boundService?.runtimeState ?: MutableStateFlow(PlaybackServiceState()))
                .collectAsState()
            val sleepState by (boundService?.sleepTimerState ?: MutableStateFlow(SleepTimerState()))
                .collectAsState()

            val baseContext = LocalContext.current
            val liveConfig = LocalConfiguration.current
            val localizedContext = remember(baseContext, liveConfig, playbackState.language) {
                createLocalizedContext(baseContext, playbackState.language)
            }

            val soundPack = remember(boundService, playbackState.libraryRevision) {
                boundService?.getSoundPack()
            }
            val allMaterials = remember(boundService, playbackState.libraryRevision) {
                boundService?.getAllMaterialsPool().orEmpty()
            }

            LaunchedEffect(playbackState.orientationMode) {
                val targetOrientation = when (playbackState.orientationMode) {
                    StudioOrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    StudioOrientationMode.LANDSCAPE_CONSOLE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    StudioOrientationMode.PORTRAIT_DECK -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                if (requestedOrientation != targetOrientation) {
                    requestedOrientation = targetOrientation
                }
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalAppContext provides localizedContext,
            ) {
                DissolveTheme(oledPureBlack = playbackState.oledPureBlack) {
                    DissolveMixerScreen(
                        serviceConnected = boundService != null,
                        state = playbackState,
                        sleepState = sleepState,
                        soundPack = soundPack,
                        allMaterialsPool = allMaterials,
                        onTogglePlay = { boundService?.togglePlayPause() },
                        onSelectPreset = { idx -> boundService?.selectPreset(idx) },
                        onMasterVolumeChange = { vol -> boundService?.setMasterVolume(vol) },
                        onUpdateSceneTopology = { scene -> boundService?.updateSceneTopology(scene) },
                        onUpdateSceneParameters = { scene -> boundService?.updateSceneParameters(scene) },
                        onSaveNewPreset = { name -> boundService?.saveAsNewPreset(name) },
                        onOverwritePreset = { boundService?.updateActiveUserPreset() },
                        onDiscardUnsavedPresetChanges = { boundService?.discardActivePresetChanges() },
                        onRenamePreset = { id, name -> boundService?.renamePreset(id, name) },
                        onDeletePreset = { id -> boundService?.deletePreset(id) },
                        onImportPresetText = { raw, callback ->
                            val svc = boundService
                            if (svc != null) {
                                callback(
                                    svc.importPresetFromText(
                                        raw,
                                        localizedContext.getString(R.string.presets_custom_tag),
                                    ),
                                )
                            }
                        },
                        onStartSleepTimer = { mins, rememberCustom ->
                            boundService?.startSleepTimerMinutes(mins, rememberCustom)
                        },
                        onCancelSleepTimer = { boundService?.cancelSleepTimer() },
                        onToggleOledBlack = { enabled -> boundService?.setOledPureBlack(enabled) },
                        onToggleLightweightMode = { enabled -> boundService?.setLightweightMode(enabled) },
                        onSetTelemetryEnabled = { enabled -> boundService?.setTelemetryEnabled(enabled) },
                        onSelectLanguage = { lang -> boundService?.setAppLanguage(lang) },
                        onToggleFavorite = { id -> boundService?.toggleFavoriteSoundSet(id) },
                        onBatchSetFavorites = { ids, fav -> boundService?.setFavoritesBatch(ids, fav) },
                        onSetStereoBalance = { locked, lDb, rDb ->
                            boundService?.setStereoBalance(locked, lDb, rDb)
                        },
                        onSetOrientationMode = { mode -> boundService?.setOrientationMode(mode) },
                        onSetRandomAlgorithm = { mode -> boundService?.setRandomAlgorithm(mode) },
                        onToggleNativePitch = { enabled -> boundService?.setNativePitchEnabled(enabled) },
                        onSelectEndoscopyViewMode = { mode -> boundService?.setEndoscopyViewMode(mode) },
                        onRefreshDecodeCacheStats = { boundService?.refreshDecodeCacheStats() },
                        onStartDecodePrecache = { onDone -> boundService?.startDecodePrecache(onDone) },
                        onCancelDecodePrecache = { boundService?.cancelDecodePrecache() },
                        onClearDecodeCache = { onCleared -> boundService?.clearDecodeCache(onCleared) },
                        onPreviewClip = { clip -> boundService?.previewClip(clip) },
                        onStopPreview = { boundService?.stopPreview() },
                        onCreateFolder = { name, cat, type ->
                            boundService?.createSoundFolder(name, cat, type).orEmpty()
                        },
                        onRenameFolder = { id, name -> boundService?.renameSoundFolder(id, name) },
                        onChangeFolderCategory = { id, cat -> boundService?.setSoundFolderCategory(id, cat) },
                        onDeleteCustomFolder = { id -> boundService?.deleteCustomSoundFolder(id) },
                        onRenameMaterial = { key, name -> boundService?.renameMaterial(key, name) },
                        onLinkMaterialsToFolder = { folderId, keys ->
                            boundService?.linkMaterialsToFolder(folderId, keys)
                        },
                        onUnlinkMaterialFromFolder = { folderId, key ->
                            boundService?.unlinkMaterialFromFolder(folderId, key)
                        },
                        onRequestImportAudio = { targetFolderId ->
                            pendingImportFolderId = targetFolderId
                            pickAudioDocuments.launch(arrayOf("audio/*"))
                        },
                        onUpdateRandomizerConfig = { cfg -> boundService?.updateRandomizerConfig(cfg) },
                        onRandomizeActiveSoundscape = { cfg -> boundService?.randomizeActiveSoundscape(cfg) },
                        onRandomizePreset = { cfg, save ->
                            boundService?.randomizePreset(cfg, save)
                        },
                        onStartGenerateAsmrAudio = { presetName, targetScene, durationSec, format, customFileName ->
                            boundService?.startGenerateAsmrAudio(
                                presetName = presetName,
                                targetScene = targetScene,
                                durationSec = durationSec,
                                format = format,
                                customFileName = customFileName,
                            )
                        },
                        onCancelGenerateAsmrAudio = { boundService?.cancelGenerateAsmrAudio() },
                        onResetAudioGenerationStatus = { boundService?.resetAudioGenerationStatus() },
                        onExitApp = { finish() },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val intent = Intent(this, PlaybackService::class.java)
        isBound = bindService(intent, serviceConnection, BIND_AUTO_CREATE)
    }

    override fun onStop() {
        // Immediately stop native per-sample audio telemetry math while UI is backgrounded / screen-off.
        serviceFlow.value?.setTelemetryEnabled(false)
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
        }
        serviceFlow.value = null
        super.onStop()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
