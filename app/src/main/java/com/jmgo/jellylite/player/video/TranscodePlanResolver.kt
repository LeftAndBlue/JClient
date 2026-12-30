package com.jmgo.jellylite.player.video

import com.jmgo.jellylite.core.network.dto.BaseItemDto
import com.jmgo.jellylite.core.network.dto.MediaSourceInfo
import com.jmgo.jellylite.core.network.dto.MediaStream
import com.jmgo.jellylite.core.settings.ServerTranscodeMode
import com.jmgo.jellylite.core.settings.SubtitleLanguagePreference
import com.jmgo.jellylite.core.settings.SubtitleTrackPreference
import com.jmgo.jellylite.core.settings.VideoBitrateOption
import com.jmgo.jellylite.player.capability.DolbyAudioFormat
import com.jmgo.jellylite.player.engine.EngineKind
import com.jmgo.jellylite.player.engine.EngineTrack
import com.jmgo.jellylite.player.engine.StreamStrategy
import com.jmgo.jellylite.player.subtitle.SubtitleTrackMatcher

/**
 * 统一规划单次播放的推流方式、服务端转码目标规格与字幕投递策略：
 * 将 4K 降分辨率、10-bit/HDR 色调映射、重型音轨重编码、文本字幕 UTF-8 WebVTT 提取及图形字幕烧录收敛到单一纯函数模型。
 */
data class TranscodePlan(
    val useTranscode: Boolean,
    val effectiveBitrateOption: VideoBitrateOption,
    val targetBitrateBps: Int?,
    val maxWidth: Int?,
    val maxHeight: Int?,
    val allowVideoStreamCopy: Boolean,
    val audioStreamIndex: Int?,
    val burnInSubtitleStreamIndex: Int?,
    val hudBadgeLabel: String
)

object TranscodePlanResolver {

    const val TRANS_AUDIO_ID_BASE: Int = 100_000
    const val BURN_IN_SUB_ID_BASE: Int = 200_000
    private const val AUTO_SERVER_1080P_BITRATE_BPS: Int = 12_000_000
    private const val LIGHT_DIRECT_MAX_BITRATE_BPS: Int = 18_000_000

    private val LIGHT_8BIT_VIDEO_CODECS = setOf("h264", "avc", "avc1")
    private val STANDARD_LOSSY_AUDIO_CODECS = setOf("aac", "mp3", "opus", "vorbis", "mp2", "pcm_s16le", "ac3", "eac3")
    private val HEAVY_LOSSLESS_AUDIO_CODECS = setOf("truehd", "mlp", "dts", "dca", "flac", "pcm_s24le", "alac")

    private val TEXT_SUBTITLE_CODECS = setOf(
        "srt", "subrip", "ass", "ssa", "vtt", "webvtt",
        "mov_text", "tx3g", "ttml", "dfxp", "smi", "sami", "microdvd", "sub", "text"
    )

    private val GRAPHICAL_SUBTITLE_CODECS = setOf(
        "pgssub", "hdmv_pgs_subtitle", "pgs",
        "dvdsub", "dvd_subtitle", "vobsub",
        "dvbsub", "dvb_subtitle", "xsub"
    )

    fun isDeliverableTextSubtitle(codec: String?): Boolean {
        val norm = codec?.trim()?.lowercase() ?: return false
        return norm in TEXT_SUBTITLE_CODECS
    }

    fun isGraphicalBurnInSubtitle(codec: String?): Boolean {
        val norm = codec?.trim()?.lowercase() ?: return false
        return norm in GRAPHICAL_SUBTITLE_CODECS
    }

    /**
     * 为外挂或服务端提取的文本字幕决定请求扩展名：
     * - ExoPlayer 路径统一请求 Jellyfin `Stream.vtt`，由服务端完成内封提取、GBK/Big5 编码转 UTF-8 及重型 ASS 矢量清洗；
     * - libmpv 直放路径对 ASS/SSA 保留原格式以呈现原生特效，其余特殊内封格式交由服务端转为 srt/vtt。
     */
    fun preferredSubtitleExtension(codec: String?, engineKind: EngineKind): String {
        val norm = codec?.trim()?.lowercase().orEmpty()
        if (engineKind == EngineKind.EXO) {
            return "vtt"
        }
        return when (norm) {
            "ass", "ssa" -> norm
            "vtt", "webvtt" -> "vtt"
            "srt", "subrip", "" -> "srt"
            else -> "srt"
        }
    }

    fun isBurnInSubtitleTrackId(trackId: Int): Boolean =
        trackId >= BURN_IN_SUB_ID_BASE && trackId < BURN_IN_SUB_ID_BASE + 10_000

    fun toJellyfinStreamIndexFromBurnInTrackId(trackId: Int): Int =
        trackId - BURN_IN_SUB_ID_BASE

    fun isTranscodeAudioTrackId(trackId: Int): Boolean =
        trackId >= TRANS_AUDIO_ID_BASE && trackId < BURN_IN_SUB_ID_BASE

    fun toJellyfinStreamIndexFromAudioTrackId(trackId: Int): Int =
        trackId - TRANS_AUDIO_ID_BASE

    fun buildTranscodeAudioTracks(
        source: MediaSourceInfo?,
        activeAudioStreamIndex: Int?
    ): List<EngineTrack> {
        val streams = source?.mediaStreams.orEmpty()
            .filter { it.type.equals("Audio", ignoreCase = true) && it.index != null }
        if (streams.isEmpty()) return emptyList()
        val effectiveSelected = activeAudioStreamIndex
            ?: source?.defaultAudioStreamIndex
            ?: streams.firstOrNull { it.isDefault == true }?.index
            ?: streams.first().index
        return streams.mapNotNull { stream ->
            val idx = stream.index ?: return@mapNotNull null
            EngineTrack(
                id = TRANS_AUDIO_ID_BASE + idx,
                type = "audio",
                title = stream.displayTitle?.takeIf { it.isNotBlank() } ?: stream.title ?: stream.codec?.uppercase(),
                lang = stream.language,
                external = false,
                selected = idx == effectiveSelected
            )
        }
    }

    fun buildGraphicalBurnInTracks(
        source: MediaSourceInfo?,
        activeBurnInSubtitleIndex: Int?
    ): List<EngineTrack> {
        return source?.mediaStreams.orEmpty()
            .filter {
                it.type.equals("Subtitle", ignoreCase = true) &&
                    isGraphicalBurnInSubtitle(it.codec) &&
                    it.index != null
            }
            .mapNotNull { stream ->
                val idx = stream.index ?: return@mapNotNull null
                val baseTitle = stream.displayTitle?.takeIf { it.isNotBlank() }
                    ?: stream.title?.takeIf { it.isNotBlank() }
                    ?: stream.codec?.uppercase()
                    ?: "图形字幕 #$idx"
                EngineTrack(
                    id = BURN_IN_SUB_ID_BASE + idx,
                    type = "sub",
                    title = "$baseTitle [服务端烧录]",
                    lang = stream.language,
                    external = false,
                    selected = idx == activeBurnInSubtitleIndex
                )
            }
    }

    /**
     * 起播时若走服务端转码且片源无匹配文本字幕、但存在匹配偏好的图形字幕（如 4K 原盘 PGS 中字），
     * 直接在首轮 HLS URL 中命中烧录轨道，避免二次重载。
     */
    fun resolveInitialBurnInSubtitleIndex(
        source: MediaSourceInfo,
        savedPreference: SubtitleTrackPreference?,
        languagePreference: SubtitleLanguagePreference
    ): Int? {
        if (savedPreference?.disabled == true) return null
        if (savedPreference == null && languagePreference == SubtitleLanguagePreference.OFF) return null

        val subtitleStreams = source.mediaStreams.orEmpty()
            .filter { it.type.equals("Subtitle", ignoreCase = true) && it.index != null }
        val graphicalTracks = buildGraphicalBurnInTracks(source, activeBurnInSubtitleIndex = null)
        if (graphicalTracks.isEmpty()) return null

        val textPseudoTracks = subtitleStreams
            .filter { it.isExternal == true || isDeliverableTextSubtitle(it.codec) }
            .mapNotNull { s ->
                val idx = s.index ?: return@mapNotNull null
                EngineTrack(
                    id = idx,
                    type = "sub",
                    title = s.displayTitle?.takeIf { it.isNotBlank() } ?: s.title,
                    lang = s.language,
                    external = true,
                    selected = false
                )
            }
        val combined = textPseudoTracks + graphicalTracks
        val bestId = SubtitleTrackMatcher.selectBestTrack(
            tracks = combined,
            savedPreference = savedPreference,
            languagePreference = languagePreference,
            mediaStreams = subtitleStreams,
            mediaDefaultStreamIndex = source.defaultSubtitleStreamIndex,
            awaitingExternalSubtitles = false
        ) ?: return null

        return if (isBurnInSubtitleTrackId(bestId)) {
            toJellyfinStreamIndexFromBurnInTrackId(bestId)
        } else {
            null
        }
    }

    fun resolve(
        item: BaseItemDto,
        source: MediaSourceInfo,
        serverTranscodeMode: ServerTranscodeMode,
        storedBitrate: VideoBitrateOption,
        bitrateOverride: VideoBitrateOption?,
        engineStrategy: StreamStrategy,
        engineAutoMaxBitrateBps: Int?,
        passthroughFormats: Set<DolbyAudioFormat>,
        requestedAudioStreamIndex: Int?,
        burnInSubtitleStreamIndex: Int?
    ): TranscodePlan {
        val streams = source.mediaStreams ?: item.mediaStreams.orEmpty()
        val videoStream = streams.firstOrNull { it.type.equals("Video", ignoreCase = true) }
        val width = videoStream?.width ?: item.width ?: 0
        val height = videoStream?.height ?: item.height ?: 0
        val srcBitrate = source.bitrate ?: 0
        val codecNorm = videoStream?.codec?.trim()?.lowercase().orEmpty()
        val bitDepth = videoStream?.bitDepth ?: 8
        val rangeType = videoStream?.videoRangeType?.trim()?.uppercase().orEmpty()

        val resolvedAudioIndex = requestedAudioStreamIndex
            ?: source.defaultAudioStreamIndex
            ?: streams.firstOrNull { it.type.equals("Audio", ignoreCase = true) && it.isDefault == true }?.index
            ?: streams.firstOrNull { it.type.equals("Audio", ignoreCase = true) }?.index
        val audioStream = streams.firstOrNull {
            it.type.equals("Audio", ignoreCase = true) && it.index == resolvedAudioIndex
        } ?: streams.firstOrNull { it.type.equals("Audio", ignoreCase = true) }

        val isAbove1080p = width > 1920 || height > 1080
        val isHighBitrate = srcBitrate > LIGHT_DIRECT_MAX_BITRATE_BPS
        val isHdrOrDv = rangeType.isNotEmpty() && rangeType != "SDR"
        // 若 EngineSelector 已确认设备硬解直放（DIRECT_PLAY），1080P SDR HEVC/VP9/AV1 无需强行服务端转码，大幅提升起播速度；
        // 仅在 4K/超高码率/HDR/杜比视界 或重型无损多声道音轨场景触发服务端减负。
        val isHeavyVideo = isHdrOrDv || (
            codecNorm.isNotEmpty() &&
                codecNorm !in LIGHT_8BIT_VIDEO_CODECS &&
                (isAbove1080p || engineStrategy != StreamStrategy.DIRECT_PLAY)
            )
        val isHeavyAudio = isAudioHeavyForClient(audioStream, passthroughFormats)
        val canStreamCopyVideo = !isAbove1080p &&
            !isHeavyVideo &&
            !isHighBitrate &&
            codecNorm in LIGHT_8BIT_VIDEO_CODECS &&
            bitDepth <= 8 &&
            burnInSubtitleStreamIndex == null &&
            engineStrategy == StreamStrategy.DIRECT_PLAY

        // 1. 图形字幕烧录必须走服务端视频重编码
        if (burnInSubtitleStreamIndex != null) {
            val baseOption = when {
                bitrateOverride != null && !bitrateOverride.isDirectPlay -> bitrateOverride
                !storedBitrate.isDirectPlay -> storedBitrate
                else -> VideoBitrateOption.MBPS_12
            }
            val targetBps = baseOption.maxBitrateBps ?: AUTO_SERVER_1080P_BITRATE_BPS
            val maxW = baseOption.maxWidth ?: 1920
            val maxH = baseOption.maxHeight ?: 1080
            return TranscodePlan(
                useTranscode = true,
                effectiveBitrateOption = baseOption,
                targetBitrateBps = targetBps,
                maxWidth = maxW,
                maxHeight = maxH,
                allowVideoStreamCopy = false,
                audioStreamIndex = resolvedAudioIndex,
                burnInSubtitleStreamIndex = burnInSubtitleStreamIndex,
                hudBadgeLabel = "服务端编码 · ${formatResolutionTag(maxH)} · 字幕烧录"
            )
        }

        // 2. 用户在播放页显式手动指定了画质档位
        if (bitrateOverride != null) {
            if (bitrateOverride.isDirectPlay) {
                return if (engineStrategy == StreamStrategy.TRANSCODE_HLS) {
                    val targetBps = engineAutoMaxBitrateBps ?: AUTO_SERVER_1080P_BITRATE_BPS
                    TranscodePlan(
                        useTranscode = true,
                        effectiveBitrateOption = VideoBitrateOption.MBPS_12,
                        targetBitrateBps = targetBps,
                        maxWidth = 1920,
                        maxHeight = 1080,
                        allowVideoStreamCopy = false,
                        audioStreamIndex = resolvedAudioIndex,
                        burnInSubtitleStreamIndex = null,
                        hudBadgeLabel = "服务端编码 · 1080P"
                    )
                } else {
                    TranscodePlan(
                        useTranscode = false,
                        effectiveBitrateOption = VideoBitrateOption.ORIGINAL,
                        targetBitrateBps = null,
                        maxWidth = null,
                        maxHeight = null,
                        allowVideoStreamCopy = false,
                        audioStreamIndex = resolvedAudioIndex,
                        burnInSubtitleStreamIndex = null,
                        hudBadgeLabel = "原画直放"
                    )
                }
            }
            val capBps = bitrateOverride.maxBitrateBps ?: AUTO_SERVER_1080P_BITRATE_BPS
            val downscales = (bitrateOverride.maxWidth != null && width > bitrateOverride.maxWidth) ||
                (bitrateOverride.maxHeight != null && height > bitrateOverride.maxHeight)
            val redundantTranscode = !downscales &&
                !isHeavyVideo &&
                !isHeavyAudio &&
                srcBitrate in 1..capBps &&
                serverTranscodeMode != ServerTranscodeMode.ALWAYS_SERVER
            if (redundantTranscode && engineStrategy == StreamStrategy.DIRECT_PLAY) {
                return TranscodePlan(
                    useTranscode = false,
                    effectiveBitrateOption = VideoBitrateOption.ORIGINAL,
                    targetBitrateBps = null,
                    maxWidth = null,
                    maxHeight = null,
                    allowVideoStreamCopy = false,
                    audioStreamIndex = resolvedAudioIndex,
                    burnInSubtitleStreamIndex = null,
                    hudBadgeLabel = "原画直放"
                )
            }
            val copyOk = canStreamCopyVideo && !downscales && (srcBitrate in 1..capBps)
            return TranscodePlan(
                useTranscode = true,
                effectiveBitrateOption = bitrateOverride,
                targetBitrateBps = capBps,
                maxWidth = bitrateOverride.maxWidth,
                maxHeight = bitrateOverride.maxHeight,
                allowVideoStreamCopy = copyOk,
                audioStreamIndex = resolvedAudioIndex,
                burnInSubtitleStreamIndex = null,
                hudBadgeLabel = buildServerHudBadge(bitrateOverride.maxHeight, copyOk)
            )
        }

        // 3. 持久化固定限码率档位（用户曾选定 8M / 12M / 4M 等）
        if (!storedBitrate.isDirectPlay) {
            val capBps = storedBitrate.maxBitrateBps ?: AUTO_SERVER_1080P_BITRATE_BPS
            val downscales = (storedBitrate.maxWidth != null && width > storedBitrate.maxWidth) ||
                (storedBitrate.maxHeight != null && height > storedBitrate.maxHeight)
            val shouldKeepTranscode = downscales ||
                isHeavyVideo ||
                isHeavyAudio ||
                srcBitrate <= 0 ||
                srcBitrate > capBps ||
                serverTranscodeMode == ServerTranscodeMode.ALWAYS_SERVER ||
                engineStrategy == StreamStrategy.TRANSCODE_HLS
            if (shouldKeepTranscode) {
                val copyOk = canStreamCopyVideo && !downscales && (srcBitrate in 1..capBps)
                return TranscodePlan(
                    useTranscode = true,
                    effectiveBitrateOption = storedBitrate,
                    targetBitrateBps = capBps,
                    maxWidth = storedBitrate.maxWidth,
                    maxHeight = storedBitrate.maxHeight,
                    allowVideoStreamCopy = copyOk,
                    audioStreamIndex = resolvedAudioIndex,
                    burnInSubtitleStreamIndex = null,
                    hudBadgeLabel = buildServerHudBadge(storedBitrate.maxHeight, copyOk)
                )
            }
        }

        // 4. 默认按 ServerTranscodeMode 自动规划
        val needServerOffload = when (serverTranscodeMode) {
            ServerTranscodeMode.ALWAYS_SERVER -> true
            ServerTranscodeMode.SMART_SERVER ->
                engineStrategy == StreamStrategy.TRANSCODE_HLS ||
                    isAbove1080p ||
                    isHighBitrate ||
                    isHeavyVideo ||
                    isHeavyAudio
            ServerTranscodeMode.DIRECT_FIRST ->
                engineStrategy == StreamStrategy.TRANSCODE_HLS
        }

        if (!needServerOffload) {
            return TranscodePlan(
                useTranscode = false,
                effectiveBitrateOption = VideoBitrateOption.ORIGINAL,
                targetBitrateBps = null,
                maxWidth = null,
                maxHeight = null,
                allowVideoStreamCopy = false,
                audioStreamIndex = resolvedAudioIndex,
                burnInSubtitleStreamIndex = null,
                hudBadgeLabel = "原画直放"
            )
        }

        val autoOption = VideoBitrateOption.MBPS_12
        val targetBps = autoOption.maxBitrateBps ?: AUTO_SERVER_1080P_BITRATE_BPS
        val copyOk = canStreamCopyVideo
        return TranscodePlan(
            useTranscode = true,
            effectiveBitrateOption = autoOption,
            targetBitrateBps = targetBps,
            maxWidth = autoOption.maxWidth,
            maxHeight = autoOption.maxHeight,
            allowVideoStreamCopy = copyOk,
            audioStreamIndex = resolvedAudioIndex,
            burnInSubtitleStreamIndex = null,
            hudBadgeLabel = buildServerHudBadge(autoOption.maxHeight, copyOk)
        )
    }

    private fun isAudioHeavyForClient(
        audioStream: MediaStream?,
        passthroughFormats: Set<DolbyAudioFormat>
    ): Boolean {
        val codec = audioStream?.codec?.trim()?.lowercase() ?: return false
        if (codec in STANDARD_LOSSY_AUDIO_CODECS) return false
        if (codec == "truehd" && DolbyAudioFormat.TRUEHD in passthroughFormats) return false
        return codec in HEAVY_LOSSLESS_AUDIO_CODECS
    }

    private fun buildServerHudBadge(maxHeight: Int?, allowVideoStreamCopy: Boolean): String {
        val res = formatResolutionTag(maxHeight)
        return if (allowVideoStreamCopy) {
            "服务端混流 · $res"
        } else {
            "服务端编码 · $res"
        }
    }

    private fun formatResolutionTag(maxHeight: Int?): String = when {
        maxHeight == null -> "自适应"
        maxHeight >= 2000 -> "4K"
        maxHeight >= 1000 -> "1080P"
        maxHeight >= 700 -> "720P"
        else -> "480P"
    }
}
