package app.justread.data

import app.justread.domain.LibraryFile
import java.security.MessageDigest
import java.util.Base64

/** 用媒体类型和系统文档标识区分不同进度，不将原地址或文件名写入索引。 */
internal fun mediaPositionKey(kind: String, uri: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest("$kind:$uri".toByteArray())
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}

/** 漫画用页下标，有声书用毫秒。回到开头删除记录，只记最近 64 份媒体。 */
internal fun LibraryFile.withMediaPosition(key: String, position: Int): LibraryFile {
    // Map 的相等性不比较键的顺序，同页重访也要让仓库能看见顺序变化。
    val other = mediaPositions.filterNot { it.key == key }
    val saved = if (position > 0) listOf(app.justread.domain.MediaPosition(key, position)) + other else other
    return copy(mediaPositions = saved.take(64))
}
