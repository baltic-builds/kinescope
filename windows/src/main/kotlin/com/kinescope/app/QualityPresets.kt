package com.kinescope.app

/** Stable preset identity survives display-order changes and persisted settings (same ids as the phone app). */
enum class QualityId(val persistedValue: String) {
    VIDEO_1080("VIDEO_1080"),
    VIDEO_720("VIDEO_720"),
    VIDEO_480("VIDEO_480"),
    AUDIO_MP3("AUDIO_MP3");

    companion object {
        fun fromPersisted(value: String?): QualityId? = entries.firstOrNull { it.persistedValue == value }
    }
}

/**
 * Windows build of a quality preset: the yt-dlp options as a plain list (the phone app builds a youtubedl-android request) and the
 * name of its label string. The format selectors are the same ones the phone app uses, H.264 + AAC first so every player works.
 */
data class QualityPreset(val id: QualityId, val labelKey: String, val args: List<String>)

private fun videoPreset(id: QualityId, height: Int, label: String) = QualityPreset(
    id,
    label,
    listOf(
        "-f", "bv*[vcodec^=avc][height<=$height]+ba[acodec^=mp4a]/bv*[height<=$height]+ba/b[height<=$height]",
        "--merge-output-format", "mp4"
    )
)

val qualityPresets = listOf(
    videoPreset(QualityId.VIDEO_1080, 1080, "quality_1080p"),
    videoPreset(QualityId.VIDEO_720, 720, "quality_720p"),
    videoPreset(QualityId.VIDEO_480, 480, "quality_480p"),
    QualityPreset(QualityId.AUDIO_MP3, "quality_audio_mp3", listOf("-x", "--audio-format", "mp3"))
)

fun qualityPreset(id: QualityId): QualityPreset = qualityPresets.firstOrNull { it.id == id } ?: qualityPresets.first()

/** Instagram has no quality ladder: the video presets only cap the height (see [InstagramFormats]), audio still extracts MP3. */
fun instagramArgs(id: QualityId): List<String> {
    val cap = when (id) {
        QualityId.VIDEO_1080 -> 1080
        QualityId.VIDEO_720 -> 720
        QualityId.VIDEO_480 -> 480
        QualityId.AUDIO_MP3 -> null
    }
    return if (cap == null) listOf("-x", "--audio-format", "mp3")
    else listOf("-f", InstagramFormats.selector(cap), "--merge-output-format", "mp4")
}
