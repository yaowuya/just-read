package app.justread.source

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Literal-address checks shared by imports and runtime requests.
 *
 * A source may only reach public destinations: loopback, private, link-local, multicast,
 * documentation and reserved ranges are refused, as are ambiguous numeric host spellings and
 * host names that resolve to any of those addresses.
 */
object NetworkAddressPolicy {
    fun isForbiddenHost(rawHost: String): Boolean {
        var host = rawHost.trim().lowercase()
        if (host == "localhost" || host.endsWith(".localhost")) return true
        if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length - 1)
        if (host.contains('%')) return true
        val bytes = literalBytes(host) ?: return looksLikeNumericAddress(host)
        return isForbiddenAddress(bytes)
    }

    fun isForbiddenAddress(address: InetAddress): Boolean = isForbiddenAddress(address.address)

    fun isForbiddenAddress(bytes: ByteArray): Boolean {
        if (bytes.size == 4) return isForbiddenIpv4(bytes)
        if (bytes.size != 16) return true
        if (bytes.all { it.toInt() == 0 }) return true
        if (bytes.take(15).all { it.toInt() == 0 } && bytes[15].toInt() == 1) return true

        val mappedIpv4 = bytes.take(10).all { it.toInt() == 0 } &&
            bytes[10].toInt() and 0xff == 0xff &&
            bytes[11].toInt() and 0xff == 0xff
        val compatibleIpv4 = bytes.take(12).all { it.toInt() == 0 }
        val nat64Ipv4 = bytes[0].toInt() == 0x00 && bytes[1].toInt() == 0x64 &&
            bytes[2].toInt() and 0xff == 0xff && bytes[3].toInt() and 0xff == 0x9b &&
            bytes.slice(4..11).all { it.toInt() == 0 }
        if (mappedIpv4 || compatibleIpv4 || nat64Ipv4) return isForbiddenIpv4(bytes.copyOfRange(12, 16))

        val first = bytes[0].toInt() and 0xff
        val second = bytes[1].toInt() and 0xff
        if (first and 0xfe == 0xfc) return true
        if (first == 0xfe && (second and 0xc0 == 0x80 || second and 0xc0 == 0xc0)) return true
        if (first == 0xff) return true
        if (first == 0x20 && second == 0x01 && bytes[2].toInt() and 0xff == 0x0d && bytes[3].toInt() and 0xff == 0xb8) {
            return true
        }
        return false
    }

    /** True when [host] is a public destination: not a forbidden literal and not resolving to one. */
    fun isPublicHost(host: String): Boolean {
        val cleaned = host.trim().removeSurrounding("[", "]")
        if (cleaned.isEmpty()) return false
        if (literalBytes(cleaned) != null || looksLikeNumericAddress(cleaned) || cleaned.equals("localhost", true) ||
            cleaned.endsWith(".localhost", true)
        ) {
            return !isForbiddenHost(cleaned)
        }
        return try {
            val addresses = InetAddress.getAllByName(cleaned)
            addresses.isNotEmpty() && addresses.none { isForbiddenAddress(it) }
        } catch (_: Exception) {
            false
        }
    }

    fun literalBytes(host: String): ByteArray? = when {
        host.contains(':') -> parseIpv6(host)
        host.contains('.') -> parseIpv4(host)
        else -> null
    }

    private fun isForbiddenIpv4(value: ByteArray): Boolean {
        val a = value[0].toInt() and 0xff
        val b = value[1].toInt() and 0xff
        val c = value[2].toInt() and 0xff
        return a == 0 ||
            a == 10 ||
            a == 127 ||
            a >= 224 ||
            (a == 100 && b in 64..127) ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 192 && b == 0 && c == 0) ||
            (a == 192 && b == 0 && c == 2) ||
            (a == 198 && (b == 18 || b == 19)) ||
            (a == 198 && b == 51 && c == 100) ||
            (a == 203 && b == 0 && c == 113)
    }

    private fun parseIpv4(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        parts.forEachIndexed { index, part ->
            if (part.isEmpty() || (part.length > 1 && part.startsWith('0')) || !part.all { it.isDigit() }) return null
            val value = part.toIntOrNull() ?: return null
            if (value > 255) return null
            bytes[index] = value.toByte()
        }
        return bytes
    }

    private fun parseIpv6(rawHost: String): ByteArray? {
        var host = rawHost
        if (host.contains('.')) {
            val separator = host.lastIndexOf(':')
            if (separator < 0) return null
            val ipv4 = parseIpv4(host.substring(separator + 1)) ?: return null
            val high = ((ipv4[0].toInt() and 0xff) shl 8) or (ipv4[1].toInt() and 0xff)
            val low = ((ipv4[2].toInt() and 0xff) shl 8) or (ipv4[3].toInt() and 0xff)
            host = host.substring(0, separator) + ":" + high.toString(16) + ":" + low.toString(16)
        }
        if (Regex("::").findAll(host).count() > 1) return null
        val compressed = host.contains("::")
        val halves = host.split("::")
        val left = if (halves.first().isEmpty()) emptyList() else halves.first().split(':')
        val right = if (compressed && halves.size == 2 && halves.last().isNotEmpty()) halves.last().split(':') else emptyList()
        val missing = 8 - left.size - right.size
        if ((!compressed && missing != 0) || (compressed && missing < 1)) return null
        val groups = mutableListOf<Int>()
        for (part in left) groups += hexGroup(part) ?: return null
        if (compressed) repeat(missing) { groups += 0 }
        for (part in right) groups += hexGroup(part) ?: return null
        if (groups.size != 8) return null
        return ByteArray(16) { index ->
            val group = groups[index / 2]
            (if (index % 2 == 0) group shr 8 else group and 0xff).toByte()
        }
    }

    private fun hexGroup(value: String): Int? {
        if (value.isEmpty() || value.length > 4 || !value.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) {
            return null
        }
        return value.toIntOrNull(16)
    }

    private fun looksLikeNumericAddress(host: String): Boolean {
        if (host.contains(':')) return true
        if (Regex("^(?:0x[0-9a-f]+|\\d+)$").containsMatchIn(host)) return true
        if (!host.contains('.')) return false
        return host.split('.').all { Regex("^(?:0x[0-9a-f]+|\\d+)$").containsMatchIn(it) }
    }

    /** The address family of a resolved literal, used only for diagnostics. */
    fun describe(address: InetAddress): String = when (address) {
        is Inet4Address -> "IPv4"
        is Inet6Address -> "IPv6"
        else -> "unknown"
    }
}
