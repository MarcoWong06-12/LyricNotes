package com.linernotes.app.presentation.nowplaying.components

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.linernotes.app.core.i18n.LocalStrings
import com.linernotes.app.core.playback.QueueTrackItem
import com.linernotes.app.core.playback.TrackPlaybackState
import com.linernotes.app.core.util.ChineseConverter
import com.linernotes.app.core.util.SpotifyLauncher
import com.linernotes.app.data.remote.MetadataService
import com.linernotes.app.presentation.common.*
import com.linernotes.app.presentation.common.bouncyIconClickable
import com.linernotes.app.presentation.common.bouncyItemClickable
import kotlinx.coroutines.launch

private val QUEUE_KANA_REGEX = Regex("""[\u3040-\u30ff]""")
private val QUEUE_HANGUL_REGEX = Regex("""[\uac00-\ud7af]""")

internal fun containsJapaneseOrKoreanScript(text: String): Boolean =
    QUEUE_KANA_REGEX.containsMatchIn(text) || QUEUE_HANGUL_REGEX.containsMatchIn(text)

internal fun formatQueueDisplayText(
    text: String,
    isTraditional: Boolean,
    skipConversion: Boolean = false
): String {
    if (!isTraditional || skipConversion || text.isBlank() || containsJapaneseOrKoreanScript(text)) {
        return text
    }
    return ChineseConverter.toTraditional(text)
}

internal fun filterUpcomingQueueItems(
    queueItems: List<QueueTrackItem>,
    currentTitle: String,
    currentArtist: String,
    currentTrackId: String? = null
): List<QueueTrackItem> {
    if (queueItems.isEmpty()) return queueItems
    val first = queueItems.first()
    val normCurrentTitle = currentTitle.trim().lowercase()
    val normCurrentArtist = currentArtist.trim().lowercase()
    val matchesId = !currentTrackId.isNullOrBlank() &&
        ((!first.mediaId.isNullOrBlank() && first.mediaId == currentTrackId) ||
            (first.id != -1L && first.id.toString() == currentTrackId))
    val matchesTitle = normCurrentTitle.isNotEmpty() && first.title.trim().lowercase() == normCurrentTitle
    val matchesArtist = normCurrentArtist.isEmpty() ||
        first.artist.isBlank() ||
        first.artist.trim().lowercase() == normCurrentArtist
    return if (matchesId || (matchesTitle && matchesArtist)) {
        queueItems.drop(1)
    } else {
        queueItems
    }
}

/**
 * 待播队列 (Queue) 底部抽屉
 * 1. 贴底弹出（竖屏约 70% 屏高，横屏约 84% 屏高），顶部露出当前播放背景与圆角拖动手柄
 * 2. 标头：Queue + Playing {Artist} + Done 药丸按钮
 * 3. 正在播放：带动态均衡器声波与播放/暂停按钮
 * 4. 待播队列：自动剔除队首与当前曲目重复项，支持点击切歌、边缘柔和渐隐与异步高清封面回填
 * 5. 底栏：3 键控制坞（Shuffle、Repeat、Sleep Timer）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingQueueSheet(
    trackState: TrackPlaybackState,
    isAmoledMode: Boolean = false,
    isTraditional: Boolean = false,
    sleepTimerMinutesLeft: Int = 0,
    onSetSleepTimer: (Int) -> Unit = {},
    onCancelSleepTimer: () -> Unit = {},
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onPlayPause: () -> Unit,
    onSkipToQueueItem: (QueueTrackItem) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val strings = LocalStrings.current
    val dismissWithAnimation: () -> Unit = {
        coroutineScope.launch { sheetState.hide() }.invokeOnCompletion {
            if (!sheetState.isVisible) onDismiss()
        }
    }

    // 定时睡眠关闭状态管理
    var showTimerDialog by remember { mutableStateOf(false) }
    val isTimerActive = sleepTimerMinutesLeft > 0
    var selectedTimerPresetMinutes by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(isTimerActive) {
        if (!isTimerActive) selectedTimerPresetMinutes = 0
    }
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp
    val maxAvailableHeight = (configuration.screenHeightDp - 48).dp.coerceAtLeast(240.dp)
    val sheetHeight = (configuration.screenHeightDp * if (isLandscape) 0.84f else 0.70f).dp
        .coerceIn(240.dp, maxAvailableHeight)
    val bottomFadeHeightPx = with(density) { 28.dp.toPx() }
    val bottomFadeBrush = remember(bottomFadeHeightPx) {
        Brush.verticalGradient(
            0f to Color.White,
            1f to Color.Transparent,
            startY = 0f,
            endY = bottomFadeHeightPx
        )
    }

    val upcomingQueue = remember(trackState.queueItems, trackState.title, trackState.artist, trackState.trackId) {
        filterUpcomingQueueItems(
            queueItems = trackState.queueItems,
            currentTitle = trackState.title,
            currentArtist = trackState.artist,
            currentTrackId = trackState.trackId
        )
    }
    val isCurrentTrackJapaneseOrKorean = remember(trackState.title, trackState.artist, trackState.album) {
        containsJapaneseOrKoreanScript(trackState.title) ||
            containsJapaneseOrKoreanScript(trackState.artist) ||
            containsJapaneseOrKoreanScript(trackState.album)
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val isPureAmoled = isDark && isAmoledMode
    val sheetBg = when {
        isPureAmoled -> Color(0xFF0C0C0E)
        isDark -> Color(0xFF121212)
        else -> MaterialTheme.colorScheme.surface
    }
    val cardBg = when {
        isPureAmoled -> Color(0xFF141416)
        isDark -> Color(0xFF1E1E1E)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    }
    val buttonBg = when {
        isPureAmoled -> Color(0xFF1C1C1F)
        isDark -> Color(0xFF242424)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
    }
    val borderSubtle = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f)
    val dividerColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.07f)
    val handleColor = if (isDark) Color.White.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.20f)
    val textPrimary = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
    val textSecondary = if (isDark) Color.White.copy(alpha = 0.60f) else MaterialTheme.colorScheme.onSurfaceVariant
    val spotifyGreen = if (isDark) Color(0xFF1ED760) else Color(0xFF149E48)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBg,
        contentColor = textPrimary,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Surface(
                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
                color = handleColor,
                shape = CircleShape
            ) {
                Box(modifier = Modifier.size(width = 38.dp, height = 4.dp))
            }
        }
    ) {
        LockWindowRefreshRateEffect()

        // 将高度约束放在内部 Column 上，确保 ModalBottomSheet 正确贴底弹出并露出顶部背景
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(sheetHeight)
                .navigationBarsPadding()
        ) {
            // 1. 顶部标题栏 (队列名 / 歌手 / 完成)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.queueHeaderTitle,
                        color = textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = (-0.3).sp
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (trackState.artist.isNotBlank()) {
                            String.format(
                                strings.queuePlayingArtist,
                                formatQueueDisplayText(trackState.artist, isTraditional, isCurrentTrackJapaneseOrKorean)
                            )
                        } else {
                            strings.queueTitle
                        },
                        color = textSecondary,
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.SansSerif,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    color = if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.055f),
                    shape = CircleShape,
                    border = BorderStroke(0.5.dp, if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.08f)),
                    modifier = Modifier.bouncyClickable(
                        pressedScale = 0.92f,
                        onClick = dismissWithAnimation
                    )
                ) {
                    Text(
                        text = strings.doneBtn,
                        color = textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.SansSerif,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 2. 正在播放 标题
            Text(
                text = strings.nowPlayingPrefix,
                color = textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )

            // 正在播放单行
            NowPlayingTrackRow(
                trackState = trackState,
                isDark = isDark,
                isTraditional = isTraditional,
                skipConversion = isCurrentTrackJapaneseOrKorean,
                spotifyGreen = spotifyGreen,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                onPlayPause = onPlayPause
            )

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(
                thickness = 0.5.dp,
                color = dividerColor,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))

            // 3. 接下来播放 标题（含待播曲目数）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.nextInQueue,
                    color = textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.SansSerif
                )
                if (upcomingQueue.isNotEmpty()) {
                    Text(
                        text = upcomingQueue.size.toString(),
                        color = textSecondary.copy(alpha = 0.72f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.SansSerif
                    )
                }
            }

            // 4. 队列列表 (权重 1f 弹性填充 + 底部边缘柔和 alpha 渐隐)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (upcomingQueue.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                            }
                            .drawWithContent {
                                drawContent()
                                if (size.height > bottomFadeHeightPx) {
                                    translate(top = size.height - bottomFadeHeightPx) {
                                        drawRect(
                                            brush = bottomFadeBrush,
                                            size = Size(size.width, bottomFadeHeightPx),
                                            blendMode = BlendMode.DstIn
                                        )
                                    }
                                }
                            },
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(
                            items = upcomingQueue,
                            key = { idx, item -> "${idx}_${item.id}_${item.title}_${item.artist}" }
                        ) { _, item ->
                            SpotifyQueueItemRow(
                                item = item,
                                isDark = isDark,
                                isTraditional = isTraditional,
                                sameArtistAsCurrentJaKo = isCurrentTrackJapaneseOrKorean &&
                                    trackState.artist.isNotBlank() &&
                                    item.artist.equals(trackState.artist, ignoreCase = true),
                                textPrimary = textPrimary,
                                textSecondary = textSecondary,
                                onClick = { onSkipToQueueItem(item) }
                            )
                        }
                    }
                } else {
                    // 当系统 MediaSession 未拿到完整队列时，展示沉浸说明卡片
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            color = cardBg,
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(0.5.dp, borderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = spotifyGreen,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = strings.queueReadyTitle,
                                        color = textPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Text(
                                    text = strings.queueReadyDesc,
                                    color = textSecondary,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )

                                Surface(
                                    color = spotifyGreen,
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(40.dp)
                                        .bouncyClickable(
                                            pressedScale = 0.96f,
                                            onClick = { SpotifyLauncher.launchSpotify(context) }
                                        )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = strings.managePlaylistAction,
                                            color = Color.Black,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = dividerColor)

            // 5. 底部 3 键播控坞
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SpotifyDockButton(
                    icon = Icons.Default.Shuffle,
                    label = if (trackState.isShuffleActive) strings.shuffleOnDesc else strings.shuffleOffDesc,
                    isActive = trackState.isShuffleActive,
                    isDark = isDark,
                    spotifyGreen = spotifyGreen,
                    buttonBg = buttonBg,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleShuffle
                )

                val repeatIcon = if (trackState.repeatMode == 2) Icons.Default.RepeatOne else Icons.Default.Repeat
                val repeatLabel = when (trackState.repeatMode) {
                    1 -> strings.repeatAllDesc
                    2 -> strings.repeatOneDesc
                    else -> strings.repeatOffDesc
                }
                SpotifyDockButton(
                    icon = repeatIcon,
                    label = repeatLabel,
                    isActive = trackState.repeatMode != 0,
                    isDark = isDark,
                    spotifyGreen = spotifyGreen,
                    buttonBg = buttonBg,
                    modifier = Modifier.weight(1f),
                    onClick = onCycleRepeat
                )

                val timerLabel = if (isTimerActive) "${sleepTimerMinutesLeft}m" else strings.sleepTimerTitle
                SpotifyDockButton(
                    icon = Icons.Default.Timer,
                    label = timerLabel,
                    isActive = isTimerActive,
                    isDark = isDark,
                    spotifyGreen = spotifyGreen,
                    buttonBg = buttonBg,
                    modifier = Modifier.weight(1f),
                    onClick = { showTimerDialog = true }
                )
            }
        }
    }

    // 定时关闭弹窗（完整继承明暗与 AMOLED 主题及 120Hz 刷新率锁）
    if (showTimerDialog) {
        val dialogBg = if (isDark) (if (isPureAmoled) Color(0xFF0C0C0E) else Color(0xFF1E1E1E)) else MaterialTheme.colorScheme.surface
        val optionBg = if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f)
        val optionBorder = if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)

        AlertDialog(
            onDismissRequest = { showTimerDialog = false },
            containerColor = dialogBg,
            shape = RoundedCornerShape(24.dp),
            titleContentColor = textPrimary,
            textContentColor = textSecondary,
            title = {
                LockWindowRefreshRateEffect()
                Text(
                    text = strings.sleepTimerTitle,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val minutesOptions = listOf(15, 30, 45, 60)
                    minutesOptions.forEach { min ->
                        val isSelected = isTimerActive && (
                            selectedTimerPresetMinutes == min ||
                                (selectedTimerPresetMinutes == 0 && sleepTimerMinutesLeft == min)
                            )
                        Surface(
                            color = if (isSelected) spotifyGreen.copy(alpha = 0.18f) else optionBg,
                            shape = CircleShape,
                            border = BorderStroke(0.5.dp, if (isSelected) spotifyGreen.copy(alpha = 0.45f) else optionBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .bouncyClickable(pressedScale = 0.96f) {
                                    selectedTimerPresetMinutes = min
                                    onSetSleepTimer(min)
                                    showTimerDialog = false
                                }
                        ) {
                            Text(
                                text = String.format(strings.minutesLater, min),
                                color = if (isSelected) spotifyGreen else textPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                            )
                        }
                    }

                    if (isTimerActive) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            color = Color(0xFFFF5252).copy(alpha = 0.15f),
                            shape = CircleShape,
                            border = BorderStroke(0.5.dp, Color(0xFFFF5252).copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .bouncyClickable(pressedScale = 0.96f) {
                                    selectedTimerPresetMinutes = 0
                                    onCancelSleepTimer()
                                    showTimerDialog = false
                                }
                        ) {
                            Text(
                                text = strings.sleepTimerOff,
                                color = Color(0xFFFF5252),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTimerDialog = false }) {
                    Text(strings.cancel, color = textSecondary)
                }
            }
        )
    }
}

/**
 * 正在播放单曲行
 */
@Composable
private fun NowPlayingTrackRow(
    trackState: TrackPlaybackState,
    isDark: Boolean,
    isTraditional: Boolean = false,
    skipConversion: Boolean = false,
    spotifyGreen: Color,
    textPrimary: Color,
    textSecondary: Color,
    onPlayPause: () -> Unit
) {
    val strings = LocalStrings.current
    val borderTint = if (isDark) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.10f)
    val displayTitle = if (trackState.hasValidTrack) {
        formatQueueDisplayText(trackState.title, isTraditional, skipConversion)
    } else {
        strings.appName
    }
    val displayArtist = if (trackState.hasValidTrack) {
        formatQueueDisplayText(trackState.artist, isTraditional, skipConversion)
    } else {
        strings.waitingForPlaybackShort
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!trackState.coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = trackState.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(0.5.dp, borderTint, RoundedCornerShape(8.dp))
            )
        } else {
            Surface(
                color = if (isDark) Color.White.copy(alpha = 0.1f) else Color.Black.copy(alpha = 0.06f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(0.5.dp, borderTint),
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (trackState.isPlaying) {
                    PlayingEqualizerWave(color = spotifyGreen)
                }
                Text(
                    text = displayTitle,
                    color = spotifyGreen,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.SansSerif,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = displayArtist,
                    color = textSecondary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.SansSerif,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Surface(
            color = if (isDark) Color.White else Color(0xFF19191C),
            shape = CircleShape,
            modifier = Modifier
                .size(38.dp)
                .bouncyIconClickable(
                    pressedScale = 0.88f,
                    onClick = onPlayPause
                )
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (trackState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (trackState.isPlaying) strings.cdCompanionPause else strings.cdCompanionPlay,
                    tint = if (isDark) Color.Black else Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * 待播项行（自动回填 iTunes 高清封面替换低清系统缩略图）
 */
@Composable
private fun SpotifyQueueItemRow(
    item: QueueTrackItem,
    isDark: Boolean,
    isTraditional: Boolean = false,
    sameArtistAsCurrentJaKo: Boolean = false,
    textPrimary: Color,
    textSecondary: Color,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val borderTint = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
    val needsHdCover = remember(item.coverUri) {
        item.coverUri.isNullOrBlank() || item.coverUri.startsWith("/")
    }
    var hdCoverUrl by remember(item.title, item.artist) {
        mutableStateOf(
            if (needsHdCover) MetadataService.getCachedTrackCover(item.title, item.artist) else null
        )
    }
    LaunchedEffect(item.title, item.artist, needsHdCover) {
        if (needsHdCover && hdCoverUrl.isNullOrBlank() && item.title.isNotBlank()) {
            hdCoverUrl = MetadataService.fetchQueueTrackCover(item.title, item.artist)
        }
    }
    val effectiveCoverUri = if (needsHdCover) {
        hdCoverUrl?.takeIf { it.isNotBlank() } ?: item.coverUri
    } else {
        item.coverUri
    }

    val skipItemConversion = remember(item.title, item.artist, item.album, sameArtistAsCurrentJaKo) {
        sameArtistAsCurrentJaKo ||
            containsJapaneseOrKoreanScript(item.title) ||
            containsJapaneseOrKoreanScript(item.artist) ||
            containsJapaneseOrKoreanScript(item.album)
    }
    val displayTitle = if (item.title.isNotBlank()) {
        formatQueueDisplayText(item.title, isTraditional, skipItemConversion)
    } else if (item.album.isNotBlank() && item.album != item.artist) {
        formatQueueDisplayText(item.album, isTraditional, skipItemConversion)
    } else {
        strings.unknownTrack
    }
    val displayArtist = if (item.artist.isNotBlank()) {
        formatQueueDisplayText(item.artist, isTraditional, skipItemConversion)
    } else {
        formatQueueDisplayText(item.album, isTraditional, skipItemConversion).ifBlank { strings.unknownArtist }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .bouncyItemClickable(
                pressedScale = 0.98f,
                onClick = onClick
            )
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!effectiveCoverUri.isNullOrBlank()) {
            val imageRequest = remember(context, effectiveCoverUri) {
                ImageRequest.Builder(context)
                    .data(effectiveCoverUri)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(0.5.dp, borderTint, RoundedCornerShape(8.dp))
            )
        } else {
            Surface(
                color = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(0.5.dp, borderTint),
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = displayTitle,
                color = textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.SansSerif,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = displayArtist,
                color = textSecondary,
                fontSize = 12.sp,
                fontFamily = FontFamily.SansSerif,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 动态跳动均衡器声波（纯 GPU scaleY 缩放绘制，120Hz 零 Measure/Layout 分配）
 */
@Composable
private fun PlayingEqualizerWave(
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF1ED760)
) {
    val infiniteTransition = rememberInfiniteTransition(label = "eqWave")
    val bar1 = infiniteTransition.animateFloat(
        initialValue = 0.35f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b1"
    )
    val bar2 = infiniteTransition.animateFloat(
        initialValue = 0.90f, targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(360, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b2"
    )
    val bar3 = infiniteTransition.animateFloat(
        initialValue = 0.40f, targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(480, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b3"
    )

    Row(
        modifier = modifier.height(13.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Box(
            modifier = Modifier
                .width(2.2.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleY = bar1.value
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .clip(RoundedCornerShape(1.dp))
                .background(color)
        )
        Box(
            modifier = Modifier
                .width(2.2.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleY = bar2.value
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .clip(RoundedCornerShape(1.dp))
                .background(color)
        )
        Box(
            modifier = Modifier
                .width(2.2.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleY = bar3.value
                    transformOrigin = TransformOrigin(0.5f, 1f)
                }
                .clip(RoundedCornerShape(1.dp))
                .background(color)
        )
    }
}

/**
 * 底部控制坞胶囊按钮
 */
@Composable
private fun SpotifyDockButton(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    isDark: Boolean = true,
    spotifyGreen: Color,
    buttonBg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val contentColor by animateColorAsState(
        targetValue = if (isActive) spotifyGreen else if (isDark) Color.White.copy(alpha = 0.72f) else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = spring(stiffness = 500f),
        label = "dockBtnContent"
    )
    val containerBg by animateColorAsState(
        targetValue = if (isActive) spotifyGreen.copy(alpha = if (isDark) 0.16f else 0.12f) else buttonBg,
        animationSpec = spring(stiffness = 500f),
        label = "dockBtnBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isActive) {
            spotifyGreen.copy(alpha = if (isDark) 0.42f else 0.28f)
        } else if (isDark) {
            Color.White.copy(alpha = 0.10f)
        } else {
            Color.Black.copy(alpha = 0.06f)
        },
        animationSpec = spring(stiffness = 500f),
        label = "dockBtnBorder"
    )

    Surface(
        color = containerBg,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.5.dp, borderColor),
        modifier = modifier
            .height(44.dp)
            .bouncyClickable(pressedScale = 0.94f, onClick = onClick)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                color = contentColor,
                fontSize = 10.5.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                fontFamily = FontFamily.SansSerif,
                maxLines = 1
            )
        }
    }
}
