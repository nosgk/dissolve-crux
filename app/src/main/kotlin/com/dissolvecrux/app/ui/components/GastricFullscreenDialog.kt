package com.dissolvecrux.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.DoubleArrow
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.RiceBowl
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dissolvecrux.app.R
import com.dissolvecrux.app.data.EndoscopyVisualizerMode
import com.dissolvecrux.app.ui.gastric3d.GastricDigestionEngine
import com.dissolvecrux.app.ui.gastric3d.GastricDigestionPhase
import com.dissolvecrux.app.ui.gastric3d.GastricDigestionSnapshot
import com.dissolvecrux.app.ui.gastric3d.GastricIngestAction
import com.dissolvecrux.app.ui.gastric3d.GastricRenderState
import com.dissolvecrux.app.ui.tabularNums
import com.dissolvecrux.app.ui.tr
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val FREE_LOOK_STEP_YAW_RAD: Float = 0.18f
private const val FREE_LOOK_STEP_PITCH_RAD: Float = 0.14f
private const val FREE_TRAVEL_STEP_M: Float = 0.013f

/**
 * Edge-to-edge Full-Screen Living Gastroscopy & Interactive Digestion Console.
 *
 * Shares the exact live [GastricRenderState] and [LivingGastricPhysicsEngine] (backed by
 * [GastricDigestionEngine]) with the inline rack view while ensuring only ONE Filament surface
 * is mounted at any time and zero 90 FPS Compose recomposition occurs (`osdTickState` is read
 * exclusively inside the OSD `Canvas` draw phase, telemetry refreshes at ~6 Hz).
 */
@Composable
internal fun GastricFullscreenDialog(
    renderState: GastricRenderState,
    physics: LivingGastricPhysicsEngine,
    digestionSnapshot: GastricDigestionSnapshot,
    hudBarSnapshot: ClinicalHudBarSnapshot,
    osdStrings: LivingGastroOsdStrings,
    osdTickState: LongState,
    isPreview: Boolean,
    isLandscape: Boolean,
    selectedViewMode: EndoscopyVisualizerMode,
    activeStationIdx: Int,
    bodyZone: GastricBodyZone,
    bodyWall: GastricBodyWall,
    duodenumView: GastricDuodenumView,
    autoTour: Boolean,
    dragYawOffset: Float,
    dragPitchOffset: Float,
    freeCamForwardOffsetM: Float,
    motionIntensity: Float,
    stationNames: List<String>,
    zoneLabels: List<String>,
    wallLabels: List<String>,
    duodenumLabels: List<String>,
    stationSubLabels: List<String>,
    activeBarrierCue: String,
    onSelectStation: (EndoscopyVisualizerMode) -> Unit,
    onToggleAutoTour: () -> Unit,
    onSelectBodyZone: (GastricBodyZone) -> Unit,
    onSelectBodyWall: (GastricBodyWall) -> Unit,
    onSelectDuodenumView: (GastricDuodenumView) -> Unit,
    onUpdateDragOffset: (Float, Float) -> Unit,
    onNudgeFreeLook: (Float, Float) -> Unit,
    onNudgeFreeForward: (Float) -> Unit,
    onResetFreeCamera: () -> Unit,
    onChangeMotionIntensity: (Float) -> Unit,
    onTriggerDigestionAction: (GastricIngestAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val activeProfile = GastricClinicalPhysiology.profileForStation(activeStationIdx)
    var recentBannerAction by remember { mutableStateOf<GastricIngestAction?>(null) }
    var bannerNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(bannerNonce) {
        if (recentBannerAction != null) {
            delay(3000L)
            recentBannerAction = null
        }
    }
    val onActionWithBanner: (GastricIngestAction) -> Unit = { action ->
        recentBannerAction = action
        bannerNonce += 1
        onTriggerDigestionAction(action)
    }
    val actionBanner = resolveRecentActionToast(
        action = recentBannerAction ?: digestionSnapshot.lastAction,
        elapsedSec = if (recentBannerAction != null) 0f else digestionSnapshot.lastActionElapsedSec,
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(ScopeBezelHeader, ScopeBezelVoid, Color(0xFF040304)),
                    ),
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            if (isLandscape) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    // Left pane: Station controls + Large 1:1 Square GL Endoscopy Monitor
                    Column(
                        modifier = Modifier
                            .weight(1.05f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        FullscreenStationControlBars(
                            selectedViewMode = selectedViewMode,
                            activeStationIdx = activeStationIdx,
                            bodyZone = bodyZone,
                            bodyWall = bodyWall,
                            duodenumView = duodenumView,
                            autoTour = autoTour,
                            stationNames = stationNames,
                            zoneLabels = zoneLabels,
                            wallLabels = wallLabels,
                            duodenumLabels = duodenumLabels,
                            onSelectStation = onSelectStation,
                            onToggleAutoTour = onToggleAutoTour,
                            onSelectBodyZone = onSelectBodyZone,
                            onSelectBodyWall = onSelectBodyWall,
                            onSelectDuodenumView = onSelectDuodenumView,
                        )

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            GastricViewportCanvasSurface(
                                renderState = renderState,
                                physics = physics,
                                osdStrings = osdStrings,
                                osdTickState = osdTickState,
                                dragYawOffset = dragYawOffset,
                                dragPitchOffset = dragPitchOffset,
                                freeCamForwardOffsetM = freeCamForwardOffsetM,
                                onUpdateDragOffset = onUpdateDragOffset,
                                onResetDragOffset = onResetFreeCamera,
                                resetViewHintLabel = tr(R.string.endo_reset_view_hint),
                                mountGlSurface = !isPreview,
                                isPreview = isPreview,
                                isFullscreen = true,
                                actionBannerText = actionBanner,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .aspectRatio(GastricClinicalPhysiology.VIEWPORT_ASPECT_RATIO),
                            )
                        }
                    }

                    // Right pane: Exit Header + Interactive Feeding Buttons + Free Camera & Motion + Telemetry
                    Column(
                        modifier = Modifier
                            .weight(1.0f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FullscreenTopHeaderBar(
                            phase = digestionSnapshot.phase,
                            activeProfile = activeProfile,
                            landmarkSubLabel = stationSubLabels[activeStationIdx],
                            tempTenths = hudBarSnapshot.tempTenths,
                            hrBpm = digestionSnapshot.heartRateBpm,
                            onDismiss = onDismiss,
                        )

                        InteractiveDigestionActionDeck(
                            lastAction = recentBannerAction ?: digestionSnapshot.lastAction,
                            lastActionElapsedSec = if (recentBannerAction != null) 0f else digestionSnapshot.lastActionElapsedSec,
                            onTriggerAction = onActionWithBanner,
                        )

                        FreeCameraAndMotionDeck(
                            motionIntensity = motionIntensity,
                            dragYawOffset = dragYawOffset,
                            dragPitchOffset = dragPitchOffset,
                            freeCamForwardM = freeCamForwardOffsetM,
                            onChangeMotionIntensity = onChangeMotionIntensity,
                            onNudgeFreeLook = onNudgeFreeLook,
                            onNudgeFreeForward = onNudgeFreeForward,
                            onResetFreeCamera = onResetFreeCamera,
                        )

                        ExpandedDigestionTelemetryDashboard(
                            snapshot = digestionSnapshot,
                            stationIndex = activeStationIdx,
                            dynamicPh = physics.dynamicPh,
                            activeBarrierCue = activeBarrierCue,
                        )
                    }
                }
            } else {
                // Portrait edge-to-edge layout: Top header + Stations + Large 1:1 Square Monitor + Scrollable Console
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    FullscreenTopHeaderBar(
                        phase = digestionSnapshot.phase,
                        activeProfile = activeProfile,
                        landmarkSubLabel = stationSubLabels[activeStationIdx],
                        tempTenths = hudBarSnapshot.tempTenths,
                        hrBpm = digestionSnapshot.heartRateBpm,
                        onDismiss = onDismiss,
                    )

                    FullscreenStationControlBars(
                        selectedViewMode = selectedViewMode,
                        activeStationIdx = activeStationIdx,
                        bodyZone = bodyZone,
                        bodyWall = bodyWall,
                        duodenumView = duodenumView,
                        autoTour = autoTour,
                        stationNames = stationNames,
                        zoneLabels = zoneLabels,
                        wallLabels = wallLabels,
                        duodenumLabels = duodenumLabels,
                        onSelectStation = onSelectStation,
                        onToggleAutoTour = onToggleAutoTour,
                        onSelectBodyZone = onSelectBodyZone,
                        onSelectBodyWall = onSelectBodyWall,
                        onSelectDuodenumView = onSelectDuodenumView,
                    )

                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        GastricViewportCanvasSurface(
                            renderState = renderState,
                            physics = physics,
                            osdStrings = osdStrings,
                            osdTickState = osdTickState,
                            dragYawOffset = dragYawOffset,
                            dragPitchOffset = dragPitchOffset,
                            freeCamForwardOffsetM = freeCamForwardOffsetM,
                            onUpdateDragOffset = onUpdateDragOffset,
                            onResetDragOffset = onResetFreeCamera,
                            resetViewHintLabel = tr(R.string.endo_reset_view_hint),
                            mountGlSurface = !isPreview,
                            isPreview = isPreview,
                            isFullscreen = true,
                            actionBannerText = actionBanner,
                            modifier = Modifier
                                .widthIn(max = 460.dp)
                                .fillMaxWidth()
                                .aspectRatio(GastricClinicalPhysiology.VIEWPORT_ASPECT_RATIO),
                        )
                    }

                    InteractiveDigestionActionDeck(
                        lastAction = recentBannerAction ?: digestionSnapshot.lastAction,
                        lastActionElapsedSec = if (recentBannerAction != null) 0f else digestionSnapshot.lastActionElapsedSec,
                        onTriggerAction = onActionWithBanner,
                    )

                    FreeCameraAndMotionDeck(
                        motionIntensity = motionIntensity,
                        dragYawOffset = dragYawOffset,
                        dragPitchOffset = dragPitchOffset,
                        freeCamForwardM = freeCamForwardOffsetM,
                        onChangeMotionIntensity = onChangeMotionIntensity,
                        onNudgeFreeLook = onNudgeFreeLook,
                        onNudgeFreeForward = onNudgeFreeForward,
                        onResetFreeCamera = onResetFreeCamera,
                    )

                    ExpandedDigestionTelemetryDashboard(
                        snapshot = digestionSnapshot,
                        stationIndex = activeStationIdx,
                        dynamicPh = physics.dynamicPh,
                        activeBarrierCue = activeBarrierCue,
                    )
                }
            }
        }
    }
}

@Composable
private fun FullscreenTopHeaderBar(
    phase: GastricDigestionPhase,
    activeProfile: GastricStationClinicalProfile,
    landmarkSubLabel: String,
    tempTenths: Int,
    hrBpm: Int,
    onDismiss: () -> Unit,
) {
    val phaseColor = when (phase) {
        GastricDigestionPhase.FASTING_REST -> OsdClinicalMuted
        GastricDigestionPhase.SWALLOWING_ENTRY, GastricDigestionPhase.RECEPTIVE_RELAXATION -> OsdClinicalCyan
        GastricDigestionPhase.ACID_SECRETION -> ColaAmberAccent
        GastricDigestionPhase.ANTRAL_GRINDING, GastricDigestionPhase.PYLORIC_EMPTYING -> MucosaSalmonAccent
    }
    val isRetro = activeProfile.scopeMode == EndoscopyScopeMode.RETROFLEXION

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = tr(R.string.endo_monitor_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = OsdClinicalPearl,
                    maxLines = 1,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(phaseColor.copy(alpha = 0.18f))
                        .border(0.6.dp, phaseColor.copy(alpha = 0.55f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 1.5.dp),
                ) {
                    Text(
                        text = digestionPhaseLabel(phase),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.2.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = phaseColor,
                        maxLines = 1,
                    )
                }
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = tr(R.string.endo_patient_position),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.2.sp,
                    color = OsdClinicalMuted,
                    maxLines = 1,
                )
                Text(
                    text = if (isRetro) tr(R.string.endo_scope_retroflex) else tr(R.string.endo_scope_forward),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.2.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isRetro) RetroflexPearlAccent else MucusClearCyan,
                    maxLines = 1,
                )
                Text(
                    text = "· $landmarkSubLabel",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.2.sp,
                    color = OsdClinicalPearl.copy(alpha = 0.84f),
                    maxLines = 1,
                )
                Text(
                    text = String.format(Locale.US, "· %.1f°C · ", tempTenths / 10f) +
                        String.format(Locale.getDefault(), tr(R.string.endo_osd_hr_fmt), hrBpm),
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    fontSize = 9.0.sp,
                    color = MucosaSalmonAccent.copy(alpha = 0.90f),
                    maxLines = 1,
                )
            }
        }

        // High-contrast Exit Fullscreen Button (退出全屏)
        Row(
            modifier = Modifier
                .heightIn(min = 38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MucosaSalmonSoft.copy(alpha = 0.72f))
                .border(1.dp, MucosaSalmonAccent.copy(alpha = 0.80f), RoundedCornerShape(8.dp))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.FullscreenExit,
                contentDescription = tr(R.string.endo_fullscreen_exit),
                tint = OsdClinicalPearl,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = tr(R.string.endo_fullscreen_exit),
                style = MaterialTheme.typography.labelMedium,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = OsdClinicalPearl,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FullscreenStationControlBars(
    selectedViewMode: EndoscopyVisualizerMode,
    activeStationIdx: Int,
    bodyZone: GastricBodyZone,
    bodyWall: GastricBodyWall,
    duodenumView: GastricDuodenumView,
    autoTour: Boolean,
    stationNames: List<String>,
    zoneLabels: List<String>,
    wallLabels: List<String>,
    duodenumLabels: List<String>,
    onSelectStation: (EndoscopyVisualizerMode) -> Unit,
    onToggleAutoTour: () -> Unit,
    onSelectBodyZone: (GastricBodyZone) -> Unit,
    onSelectBodyWall: (GastricBodyWall) -> Unit,
    onSelectDuodenumView: (GastricDuodenumView) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EndoscopyVisualizerMode.entries.forEachIndexed { idx, station ->
                    val selected = if (autoTour) activeStationIdx == idx else selectedViewMode == station
                    val isFundus = station == EndoscopyVisualizerMode.FUNDUS
                    AnatomicalStationPill(
                        label = stationNames[idx],
                        selected = selected,
                        accent = if (isFundus) MucusClearCyan else MucosaSalmonAccent,
                        container = if (isFundus) MucusClearSoft.copy(alpha = 0.80f) else MucosaSalmonSoft.copy(alpha = 0.65f),
                        largeTouchTarget = true,
                        onClick = { onSelectStation(station) },
                    )
                    if (idx < EndoscopyVisualizerMode.entries.lastIndex) {
                        Text(
                            text = "›",
                            fontSize = 10.sp,
                            color = OsdClinicalMuted.copy(alpha = 0.35f),
                        )
                    }
                }
            }
            AnatomicalStationPill(
                label = tr(R.string.endo_auto_tour),
                selected = autoTour,
                accent = MucusClearCyan,
                container = MucusClearSoft.copy(alpha = 0.82f),
                showLiveDot = autoTour,
                largeTouchTarget = true,
                onClick = onToggleAutoTour,
            )
        }

        if (selectedViewMode == EndoscopyVisualizerMode.BODY && !autoTour) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GastricBodyZone.entries.forEachIndexed { idx, zone ->
                    SubPerspectiveChip(
                        label = zoneLabels[idx],
                        selected = bodyZone == zone,
                        accent = MucosaSalmonAccent,
                        largeTouchTarget = true,
                        onClick = { onSelectBodyZone(zone) },
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(horizontal = 2.dp)
                        .size(width = 1.dp, height = 12.dp)
                        .background(ScopeBezelHairline),
                )
                GastricBodyWall.entries.forEachIndexed { idx, wall ->
                    SubPerspectiveChip(
                        label = wallLabels[idx],
                        selected = bodyWall == wall,
                        accent = MucusClearCyan,
                        largeTouchTarget = true,
                        onClick = { onSelectBodyWall(wall) },
                    )
                }
            }
        }

        if (selectedViewMode == EndoscopyVisualizerMode.DUODENUM && !autoTour) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GastricDuodenumView.entries.forEachIndexed { idx, preset ->
                    SubPerspectiveChip(
                        label = duodenumLabels[idx],
                        selected = duodenumView == preset,
                        accent = ColaAmberAccent,
                        largeTouchTarget = true,
                        onClick = { onSelectDuodenumView(preset) },
                    )
                }
            }
        }
    }
}

@Composable
private fun InteractiveDigestionActionDeck(
    lastAction: GastricIngestAction?,
    lastActionElapsedSec: Float,
    onTriggerAction: (GastricIngestAction) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ScopeBezelSurface)
            .border(0.8.dp, ScopeBezelHairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = tr(R.string.endo_dash_section_actions),
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = OsdClinicalMuted,
        )

        // Row 1: Ingestion Controls (喝水 / 喝可乐 / 吃米饭 / 吃食物)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DigestionActionButton(
                label = tr(R.string.endo_action_drink_water),
                icon = Icons.Rounded.WaterDrop,
                accent = MucusClearCyan,
                container = MucusClearSoft,
                highlighted = lastAction == GastricIngestAction.DRINK_WATER && lastActionElapsedSec < 2.2f,
                onClick = { onTriggerAction(GastricIngestAction.DRINK_WATER) },
                modifier = Modifier.weight(1f),
            )
            DigestionActionButton(
                label = tr(R.string.endo_action_drink_cola),
                icon = Icons.Rounded.BubbleChart,
                accent = ColaAmberAccent,
                container = ColaAmberSoft,
                highlighted = lastAction == GastricIngestAction.DRINK_COLA && lastActionElapsedSec < 2.2f,
                onClick = { onTriggerAction(GastricIngestAction.DRINK_COLA) },
                modifier = Modifier.weight(1f),
            )
            DigestionActionButton(
                label = tr(R.string.endo_action_eat_rice),
                icon = Icons.Rounded.RiceBowl,
                accent = RiceCreamAccent,
                container = RiceCreamSoft,
                highlighted = lastAction == GastricIngestAction.EAT_RICE && lastActionElapsedSec < 2.2f,
                onClick = { onTriggerAction(GastricIngestAction.EAT_RICE) },
                modifier = Modifier.weight(1f),
            )
            DigestionActionButton(
                label = tr(R.string.endo_action_eat_meal),
                icon = Icons.Rounded.Restaurant,
                accent = MucosaSalmonAccent,
                container = MucosaSalmonSoft,
                highlighted = lastAction == GastricIngestAction.EAT_MEAL && lastActionElapsedSec < 2.2f,
                onClick = { onTriggerAction(GastricIngestAction.EAT_MEAL) },
                modifier = Modifier.weight(1f),
            )
        }

        // Row 2: Physiological Secretion, Antral-Pyloric Emptying & Fasting Reset
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DigestionActionButton(
                label = tr(R.string.endo_action_secrete_acid),
                icon = Icons.Rounded.Science,
                accent = OsdClinicalCyan,
                container = MucusClearSoft.copy(alpha = 0.85f),
                highlighted = lastAction == GastricIngestAction.SECRETE_ACID && lastActionElapsedSec < 2.2f,
                onClick = { onTriggerAction(GastricIngestAction.SECRETE_ACID) },
                modifier = Modifier.weight(1f),
            )
            DigestionActionButton(
                label = tr(R.string.endo_action_trigger_emptying),
                icon = Icons.Rounded.DoubleArrow,
                accent = MucosaSalmonAccent,
                container = MucosaSalmonSoft.copy(alpha = 0.88f),
                highlighted = lastAction == GastricIngestAction.TRIGGER_EMPTYING && lastActionElapsedSec < 2.2f,
                onClick = { onTriggerAction(GastricIngestAction.TRIGGER_EMPTYING) },
                modifier = Modifier.weight(1f),
            )
            DigestionActionButton(
                label = tr(R.string.endo_action_reset_fasting),
                icon = Icons.Rounded.RestartAlt,
                accent = OsdClinicalMuted,
                container = ScopeBezelVoid,
                highlighted = false,
                onClick = { onTriggerAction(GastricIngestAction.RESET_FASTING) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun DigestionActionButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    container: Color,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (highlighted) accent.copy(alpha = 0.28f) else container.copy(alpha = 0.78f))
            .border(
                width = if (highlighted) 1.3.dp else 0.85.dp,
                color = if (highlighted) accent else accent.copy(alpha = 0.52f),
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontSize = 10.6.sp,
            fontWeight = FontWeight.SemiBold,
            color = OsdClinicalPearl,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FreeCameraAndMotionDeck(
    motionIntensity: Float,
    dragYawOffset: Float,
    dragPitchOffset: Float,
    freeCamForwardM: Float,
    onChangeMotionIntensity: (Float) -> Unit,
    onNudgeFreeLook: (Float, Float) -> Unit,
    onNudgeFreeForward: (Float) -> Unit,
    onResetFreeCamera: () -> Unit,
) {
    val intensityPct = (motionIntensity.coerceIn(
        LivingGastricPhysicsEngine.MIN_MOTION_INTENSITY,
        LivingGastricPhysicsEngine.MAX_MOTION_INTENSITY,
    ) * 100f).roundToInt()
    val sliderAccent = when {
        intensityPct <= 2 -> OsdClinicalMuted
        intensityPct >= 180 -> MucosaSalmonAccent
        intensityPct > 130 -> ColaAmberAccent
        else -> MucusClearCyan
    }
    val hasOffset = abs(dragYawOffset) > 0.02f ||
        abs(dragPitchOffset) > 0.02f ||
        abs(freeCamForwardM) > 0.002f
    val depthCm = freeCamForwardM * 100f
    val depthFrac = ((freeCamForwardM / LivingGastricPhysicsEngine.MAX_FREE_CAM_FORWARD_M) * 0.5f + 0.5f)
        .coerceIn(0.04f, 0.96f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ScopeBezelSurface)
            .border(0.8.dp, ScopeBezelHairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Section header + live ±cm offset readout
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tr(R.string.endo_dash_section_camera_motion),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = OsdClinicalMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(ScopeBezelVoid.copy(alpha = 0.80f))
                    .border(
                        width = 0.6.dp,
                        color = if (abs(freeCamForwardM) > 0.002f) MucusClearCyan.copy(alpha = 0.60f) else ScopeBezelHairline,
                        shape = RoundedCornerShape(5.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
            ) {
                Text(
                    text = String.format(Locale.US, tr(R.string.endo_cam_offset_fmt), depthCm),
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    fontSize = 8.8.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (abs(freeCamForwardM) > 0.002f) OsdClinicalCyan else OsdClinicalMuted,
                    maxLines = 1,
                )
            }
        }

        // 1. Audio / Motility Intensity Slider (0%..250%, default 140% deep immersion)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(7.dp))
                .background(ScopeBezelVoid.copy(alpha = 0.65f))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = tr(R.string.endo_ctrl_audio_motility),
                        tint = sliderAccent,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = tr(R.string.endo_ctrl_audio_motility),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.4.sp,
                        fontWeight = FontWeight.Medium,
                        color = OsdClinicalPearl,
                        maxLines = 1,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(sliderAccent.copy(alpha = 0.18f))
                        .border(0.6.dp, sliderAccent.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = "$intensityPct%",
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 9.4.sp,
                        fontWeight = FontWeight.Bold,
                        color = sliderAccent,
                        maxLines = 1,
                    )
                }
            }
            Slider(
                value = motionIntensity.coerceIn(
                    LivingGastricPhysicsEngine.MIN_MOTION_INTENSITY,
                    LivingGastricPhysicsEngine.MAX_MOTION_INTENSITY,
                ),
                onValueChange = onChangeMotionIntensity,
                valueRange = LivingGastricPhysicsEngine.MIN_MOTION_INTENSITY..LivingGastricPhysicsEngine.MAX_MOTION_INTENSITY,
                colors = SliderDefaults.colors(
                    thumbColor = sliderAccent,
                    activeTrackColor = sliderAccent,
                    inactiveTrackColor = ScopeBezelHairline,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp),
            )
        }

        // 2. Free Camera Controls: Directional Look Pad (上仰/下俯/左转/右转/复位) + Wall-Safe Depth (前进/后退)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // Left: Directional Look D-Pad + Center Reset
            Column(
                modifier = Modifier.weight(1.62f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = tr(R.string.endo_cam_look_label),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 8.6.sp,
                    color = OsdClinicalMuted.copy(alpha = 0.82f),
                    maxLines = 1,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Spacer(modifier = Modifier.weight(0.65f))
                    FreeCameraControlButton(
                        label = tr(R.string.endo_cam_tilt_up),
                        icon = Icons.Rounded.KeyboardArrowUp,
                        accent = MucosaSalmonAccent,
                        container = MucosaSalmonSoft,
                        highlighted = dragPitchOffset > 0.04f,
                        onClick = { onNudgeFreeLook(0f, FREE_LOOK_STEP_PITCH_RAD) },
                        modifier = Modifier.weight(1.7f),
                    )
                    Spacer(modifier = Modifier.weight(0.65f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FreeCameraControlButton(
                        label = tr(R.string.endo_cam_pan_left),
                        icon = Icons.Rounded.KeyboardArrowLeft,
                        accent = MucosaSalmonAccent,
                        container = MucosaSalmonSoft,
                        highlighted = dragYawOffset < -0.04f,
                        onClick = { onNudgeFreeLook(-FREE_LOOK_STEP_YAW_RAD, 0f) },
                        modifier = Modifier.weight(1f),
                    )
                    FreeCameraControlButton(
                        label = tr(R.string.endo_cam_reset),
                        icon = Icons.Rounded.CenterFocusStrong,
                        accent = if (hasOffset) MucusClearCyan else OsdClinicalMuted,
                        container = if (hasOffset) MucusClearSoft else ScopeBezelVoid,
                        highlighted = hasOffset,
                        onClick = onResetFreeCamera,
                        modifier = Modifier.weight(1f),
                    )
                    FreeCameraControlButton(
                        label = tr(R.string.endo_cam_pan_right),
                        icon = Icons.Rounded.KeyboardArrowRight,
                        accent = MucosaSalmonAccent,
                        container = MucosaSalmonSoft,
                        highlighted = dragYawOffset > 0.04f,
                        onClick = { onNudgeFreeLook(FREE_LOOK_STEP_YAW_RAD, 0f) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Spacer(modifier = Modifier.weight(0.65f))
                    FreeCameraControlButton(
                        label = tr(R.string.endo_cam_tilt_down),
                        icon = Icons.Rounded.KeyboardArrowDown,
                        accent = MucosaSalmonAccent,
                        container = MucosaSalmonSoft,
                        highlighted = dragPitchOffset < -0.04f,
                        onClick = { onNudgeFreeLook(0f, -FREE_LOOK_STEP_PITCH_RAD) },
                        modifier = Modifier.weight(1.7f),
                    )
                    Spacer(modifier = Modifier.weight(0.65f))
                }
            }

            // Right: Wall-Safe Centerline Advance / Live ±cm Indicator / Retreat
            Column(
                modifier = Modifier.weight(0.95f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = tr(R.string.endo_cam_travel_label),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 8.6.sp,
                    color = OsdClinicalMuted.copy(alpha = 0.82f),
                    maxLines = 1,
                )
                FreeCameraControlButton(
                    label = tr(R.string.endo_cam_advance),
                    icon = Icons.Rounded.ArrowUpward,
                    accent = MucusClearCyan,
                    container = MucusClearSoft,
                    highlighted = freeCamForwardM > 0.004f,
                    onClick = { onNudgeFreeForward(FREE_TRAVEL_STEP_M) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(ScopeBezelVoid.copy(alpha = 0.78f))
                        .border(0.65.dp, ScopeBezelHairline, RoundedCornerShape(7.dp))
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = String.format(Locale.US, "%+.1f cm", depthCm),
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        fontSize = 9.4.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (abs(freeCamForwardM) > 0.002f) OsdClinicalCyan else OsdClinicalPearl.copy(alpha = 0.78f),
                        maxLines = 1,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(ScopeBezelHairline),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(depthFrac)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(Brush.horizontalGradient(listOf(MucosaSalmonAccent, MucusClearCyan))),
                        )
                    }
                }
                FreeCameraControlButton(
                    label = tr(R.string.endo_cam_retreat),
                    icon = Icons.Rounded.ArrowDownward,
                    accent = MucusClearCyan,
                    container = MucusClearSoft,
                    highlighted = freeCamForwardM < -0.004f,
                    onClick = { onNudgeFreeForward(-FREE_TRAVEL_STEP_M) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun FreeCameraControlButton(
    label: String,
    icon: ImageVector,
    accent: Color,
    container: Color,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (highlighted) accent.copy(alpha = 0.24f) else container.copy(alpha = 0.62f))
            .border(
                width = if (highlighted) 1.1.dp else 0.7.dp,
                color = if (highlighted) accent else accent.copy(alpha = 0.45f),
                shape = RoundedCornerShape(7.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.4.sp,
            fontWeight = FontWeight.SemiBold,
            color = OsdClinicalPearl,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ExpandedDigestionTelemetryDashboard(
    snapshot: GastricDigestionSnapshot,
    stationIndex: Int,
    dynamicPh: Float,
    activeBarrierCue: String,
) {
    val totalVolInt = snapshot.totalVolumeMl.roundToInt().coerceAtLeast(0)
    val maxCapInt = GastricDigestionEngine.MAX_CAPACITY_ML.roundToInt()
    val emptiedInt = snapshot.emptiedVolumeMl.roundToInt().coerceAtLeast(0)
    val gasInt = snapshot.intragastricGasMl.roundToInt().coerceAtLeast(0)
    val pressInt = snapshot.intraluminalPressureMmHg.roundToInt().coerceIn(4, 180)
    val contentsSummary = buildLocalizedContentsSummary(snapshot)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ScopeBezelSurface)
            .border(0.8.dp, ScopeBezelHairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = tr(R.string.endo_dash_section_telemetry),
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = OsdClinicalMuted,
        )

        // 1. Capacity / Fullness Gauge Bar (饱腹度 / 容积 mL & %)
        TelemetryProgressGauge(
            label = tr(R.string.endo_dash_fullness_label),
            valueText = String.format(
                Locale.getDefault(),
                tr(R.string.endo_dash_fullness_fmt),
                totalVolInt,
                maxCapInt,
                snapshot.capacityPercent,
            ),
            fraction = (snapshot.capacityPercent / 100f).coerceIn(0.02f, 1f),
            gradientColors = listOf(MucusClearCyan, ColaAmberAccent, MucosaSalmonAccent),
        )

        // 2. Chyme Emulsification / Digestion Progress Gauge (食糜糜化度 %)
        TelemetryProgressGauge(
            label = tr(R.string.endo_dash_chyme_progress_label),
            valueText = "${snapshot.digestionProgressPercent}% · ${digestionPhaseLabel(snapshot.phase)}",
            fraction = (snapshot.digestionProgressPercent / 100f).coerceIn(0.02f, 1f),
            gradientColors = listOf(RiceCreamAccent, MucosaSalmonAccent),
        )

        // 3. Active Stomach Contents Summary
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(ScopeBezelVoid.copy(alpha = 0.72f))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (snapshot.colaFizzPercent > 15) ColaAmberAccent else MucusClearCyan),
            )
            Text(
                text = "${tr(R.string.endo_dash_contents_prefix)}: $contentsSummary",
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 9.4.sp,
                color = OsdClinicalPearl.copy(alpha = 0.90f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 4. Clinical 2x4 Metric Readout Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TelemetryMetricTile(
                label = tr(R.string.endo_dash_acid_rate_label),
                value = String.format(Locale.US, tr(R.string.endo_dash_rate_fmt), snapshot.acidSecretionMlPerMin),
                sub = String.format(Locale.getDefault(), tr(R.string.endo_dash_contents_acid_fmt), snapshot.secretedAcidMl.roundToInt()),
                accent = OsdClinicalCyan,
                modifier = Modifier.weight(1f),
            )
            TelemetryMetricTile(
                label = tr(R.string.endo_dash_emptying_label),
                value = String.format(Locale.US, tr(R.string.endo_dash_rate_fmt), snapshot.emptyingRateMlPerMin),
                sub = String.format(Locale.getDefault(), tr(R.string.endo_dash_emptied_total_fmt), emptiedInt),
                accent = MucosaSalmonAccent,
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val fizzSub = if (snapshot.colaFizzPercent > 0) {
                String.format(Locale.getDefault(), tr(R.string.endo_dash_fizz_fmt), snapshot.colaFizzPercent)
            } else {
                tr(R.string.endo_patient_position)
            }
            TelemetryMetricTile(
                label = tr(R.string.endo_dash_gas_pressure_label),
                value = String.format(Locale.getDefault(), tr(R.string.endo_dash_gas_fmt), pressInt, gasInt),
                sub = fizzSub,
                accent = if (snapshot.colaFizzPercent > 20) ColaAmberAccent else OsdClinicalPearl,
                modifier = Modifier.weight(1f),
            )
            TelemetryMetricTile(
                label = tr(R.string.endo_dash_audio_sync_label),
                value = "${snapshot.audioSyncPercent}%",
                sub = String.format(Locale.US, tr(R.string.endo_osd_slow_wave_fmt), snapshot.slowWaveCpm),
                accent = MucusClearCyan,
                modifier = Modifier.weight(1f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TelemetryMetricTile(
                label = tr(R.string.endo_dash_ph_barrier_label),
                value = GastricClinicalPhysiology.formatLuminalPh(stationIndex, dynamicPh),
                sub = activeBarrierCue,
                accent = OsdClinicalCyan,
                modifier = Modifier.weight(1f),
            )
            TelemetryMetricTile(
                label = tr(R.string.endo_dash_vitals_label),
                value = String.format(Locale.US, "%.1f°C", snapshot.coreTempC),
                sub = String.format(Locale.getDefault(), tr(R.string.endo_osd_hr_fmt), snapshot.heartRateBpm),
                accent = MucosaSalmonAccent,
                modifier = Modifier.weight(1f),
            )
        }

        // Active 3D Bolus / Chyme / CO2 Particle Count Strip
        TelemetryMetricTile(
            label = tr(R.string.endo_dash_particles_label),
            value = String.format(
                Locale.getDefault(),
                tr(R.string.endo_dash_particles_fmt),
                snapshot.bolusCount,
                snapshot.chymeCount,
                snapshot.co2BubbleCount,
            ),
            sub = "${tr(R.string.endo_dash_slow_wave_label)}: ${
                String.format(Locale.US, "%.1f cpm", snapshot.slowWaveCpm)
            }",
            accent = RiceCreamAccent,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TelemetryProgressGauge(
    label: String,
    valueText: String,
    fraction: Float,
    gradientColors: List<Color>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.4.sp,
                color = OsdClinicalMuted,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.tabularNums(),
                fontSize = 9.6.sp,
                fontWeight = FontWeight.SemiBold,
                color = OsdClinicalPearl,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(ScopeBezelVoid),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0.02f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(Brush.horizontalGradient(gradientColors)),
            )
        }
    }
}

@Composable
private fun TelemetryMetricTile(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(ScopeBezelVoid.copy(alpha = 0.72f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 8.6.sp,
            color = OsdClinicalMuted.copy(alpha = 0.80f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.tabularNums(),
            fontSize = 11.2.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = sub,
            style = MaterialTheme.typography.labelSmall.tabularNums(),
            fontSize = 8.5.sp,
            color = OsdClinicalPearl.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun resolveRecentActionToast(
    action: GastricIngestAction?,
    elapsedSec: Float,
): String? {
    if (action == null || elapsedSec > 3.2f) return null
    return when (action) {
        GastricIngestAction.DRINK_WATER -> tr(R.string.endo_toast_drink_water)
        GastricIngestAction.DRINK_COLA -> tr(R.string.endo_toast_drink_cola)
        GastricIngestAction.EAT_RICE -> tr(R.string.endo_toast_eat_rice)
        GastricIngestAction.EAT_MEAL -> tr(R.string.endo_toast_eat_meal)
        GastricIngestAction.SECRETE_ACID -> tr(R.string.endo_toast_secrete_acid)
        GastricIngestAction.TRIGGER_EMPTYING -> tr(R.string.endo_toast_trigger_emptying)
        GastricIngestAction.RESET_FASTING -> tr(R.string.endo_toast_reset_fasting)
    }
}

@Composable
private fun buildLocalizedContentsSummary(snapshot: GastricDigestionSnapshot): String {
    val parts = ArrayList<String>(5)
    if (snapshot.waterMl >= 5f) {
        parts.add(String.format(Locale.getDefault(), tr(R.string.endo_dash_contents_water_fmt), snapshot.waterMl.roundToInt()))
    }
    if (snapshot.colaMl >= 5f) {
        parts.add(String.format(Locale.getDefault(), tr(R.string.endo_dash_contents_cola_fmt), snapshot.colaMl.roundToInt()))
    }
    if (snapshot.riceGrams >= 3f) {
        parts.add(String.format(Locale.getDefault(), tr(R.string.endo_dash_contents_rice_fmt), snapshot.riceGrams.roundToInt()))
    }
    if (snapshot.mealGrams >= 3f) {
        parts.add(String.format(Locale.getDefault(), tr(R.string.endo_dash_contents_meal_fmt), snapshot.mealGrams.roundToInt()))
    }
    if (snapshot.secretedAcidMl >= 8f) {
        parts.add(String.format(Locale.getDefault(), tr(R.string.endo_dash_contents_acid_fmt), snapshot.secretedAcidMl.roundToInt()))
    }
    return if (parts.isEmpty()) {
        tr(R.string.endo_dash_contents_fasting)
    } else {
        parts.joinToString(" · ")
    }
}
