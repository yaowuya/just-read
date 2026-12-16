package app.justread.data

import java.net.URI

/** Local WebDAV draft. The address is stored on this device and never contacted. */
object WebDavOptions {
    fun validateEndpoint(value: String): String? {
        val text = value.trim()
        if (text.isEmpty()) return null
        val uri = try {
            URI(text)
        } catch (_: Exception) {
            null
        }
        if (text.length > 512 ||
            uri == null ||
            uri.scheme != "https" ||
            uri.host.isNullOrEmpty() ||
            uri.userInfo != null ||
            uri.rawQuery != null ||
            uri.rawFragment != null ||
            text.contains('\\') ||
            text.any { it.code <= 32 || it.code == 127 }
        ) {
            error("请输入 HTTPS 服务器地址，不要包含账号、密码、查询参数或片段。")
        }
        return uri.toString()
    }
}
