package app.justread.ui.media

private val audioExtensions = setOf("mp3", "wav", "flac", "m4a", "m4b", "aac", "ogg", "oga", "opus", "amr", "webm", "mka")
private val audioTypes = setOf(
    "audio/mpeg", "audio/mp3", "audio/x-mp3", "audio/mp4", "audio/m4a", "audio/m4b", "audio/x-m4a", "audio/x-m4b",
    "audio/aac", "audio/x-aac", "audio/aacp", "audio/mp4a-latm",
    "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave", "audio/flac", "audio/x-flac", "audio/ogg",
    "application/ogg", "audio/opus", "audio/amr", "audio/amr-wb", "audio/webm", "audio/x-matroska",
)

/** 只接收系统文档。播放列表也可能声明为音频，不能单凭 MIME 前缀放行。 */
internal fun acceptsAudioDocument(scheme: String?, mime: String?, title: String): Boolean {
    if (scheme != "content") return false
    val extension = title.substringAfterLast('.', "").trim().lowercase()
    if (extension in setOf("m3u", "m3u8", "pls", "asx", "wpl", "xspf", "mpd", "smil")) return false
    val type = mime.orEmpty().substringBefore(';').trim().lowercase()
    return if (type.isEmpty() || type == "application/octet-stream") extension in audioExtensions else type in audioTypes
}

/** 用文档片段起点的字节再排除改名的文本列表，实际音轨和时长由系统解码器确认。 */
internal fun isAudioHeader(bytes: ByteArray): Boolean {
    val header = bytes.toString(Charsets.ISO_8859_1)
    return header.startsWith("ID3") || header.startsWith("fLaC") || header.startsWith("OggS") ||
        header.startsWith("#!AMR") || header.startsWith("\u001a\u0045\u00df\u00a3") || // Matroska / WebM
        header.startsWith("ftyp", 4) || (header.startsWith("RIFF") && header.startsWith("WAVE", 8)) ||
        (bytes.size >= 4 && bytes[0].toInt() == -1 && (bytes[1].toInt() and 0xe0) == 0xe0) // MPEG / ADTS
}
