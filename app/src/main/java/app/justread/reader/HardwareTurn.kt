package app.justread.reader

import app.justread.domain.ReaderSettings

/** 返回纸页方向，null 让系统继续处理按键。音量反向设置不改变手柄方向。 */
internal fun ReaderSettings.hardwareTurn(isVolume: Boolean, down: Boolean): Int? {
    if (!(if (isVolume) volumePageTurn else verticalPageTurn)) return null
    return if (down xor (isVolume && reverseVolume)) 1 else -1
}
