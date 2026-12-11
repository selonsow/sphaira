package com.sphaira.browser.filger

data class StreamVariant(
    val id: String,
    val label: String,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Double = 0.0,
    val bitrateBps: Long = 0L,
    val codec: String = "",
    val audioCodec: String = "",
    val sizeBytes: Long = 0L,
    val url: String = "",
)

data class CapturedMediaItem(
    val id: String,
    val key: String,
    val url: String,
    val category: String, // "stream" | "video" | "audio" | "subtitle"
    val format: String,   // "HLS" | "DASH" | "MP4" | "ASS" | "VTT" | ...
    val ext: String,
    val mime: String = "",
    val size: Long = 0L,
    val filename: String = "",
    val suggestedName: String = "",
    val lang: String = "",
    val quality: String = "",
    val engine: String = "auto",
    val width: Int = 0,
    val height: Int = 0,
    val fps: Double = 0.0,
    val bitrateBps: Long = 0L,
    val videoCodec: String = "",
    val audioCodec: String = "",
    val durationSec: Int = 0,
    val estSizeBytes: Long = 0L,
    val variants: List<StreamVariant> = emptyList(),
    val manifestParsed: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val source: String = "network",
    val capturedAt: Long = System.currentTimeMillis(),
)

data class SubtitleTarget(
    val lang: String,
    val url: String,
    val ext: String,
)

data class FilgerMount(
    val id: String,
    val name: String,
    val readOnly: Boolean = false,
    val canWrite: Boolean = true,
)

data class FilgerDirNode(
    val name: String,
    val path: String,
)

data class FilgerServerStatus(
    val ytdlpReady: Boolean = false,
    val ytdlpVersion: String = "",
    val ffmpegReady: Boolean = false,
    val concurrentFragments: Int = 8,
)

data class FilgerConnectionInfo(
    val username: String,
    val mounts: List<FilgerMount>,
    val status: FilgerServerStatus,
)

data class FilgerDownloadTask(
    val id: String,
    val url: String,
    val filename: String,
    val status: String,
    val progress: Double,
    val speedBps: Long,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val resumable: Boolean,
    val error: String = "",
)

data class FilgerProbeSubtitle(
    val lang: String,
    val auto: Boolean = false,
)

data class FilgerProbeResult(
    val title: String,
    val filename: String,
    val engine: String,
    val extractor: String,
    val width: Int,
    val height: Int,
    val fps: Double,
    val videoCodec: String,
    val audioCodec: String,
    val durationSec: Int,
    val totalBytes: Long,
    val qualities: List<StreamVariant>,
    val subtitles: List<FilgerProbeSubtitle>,
)

data class FilgerSendDownloadRequest(
    val mount: String,
    val targetDir: String,
    val url: String,
    val engine: String = "auto",
    val filename: String = "",
    val quality: String = "",
    val audioOnly: Boolean = false,
    val subtitleLangs: String = "",
    val subtitleAuto: Boolean = false,
    val subtitleTargets: List<SubtitleTarget> = emptyList(),
    val headers: Map<String, String> = emptyMap(),
)

data class FilgerQuickConnectConfig(
    val url: String,
    val token: String,
    val mount: String = "",
    val dir: String = "/",
)
