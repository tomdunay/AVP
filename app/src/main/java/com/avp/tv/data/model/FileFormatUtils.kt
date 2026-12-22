package com.avp.tv.data.model

import java.net.URLEncoder
import java.util.Locale

object FileFormatUtils {
    private val VIDEO_EXTENSIONS = setOf(
        "mkv", "mp4", "m4v", "avi", "mov", "wmv", "flv", "webm",
        "ts", "m2ts", "mts", "mpg", "mpeg", "vob", "ogv", "3gp",
        "rmvb", "asf", "divx", "iso"
    )

    private val SUBTITLE_EXTENSIONS = setOf(
        "srt", "ass", "ssa", "vtt", "sub", "idx", "sup", "smi"
    )

    fun extensionOf(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot == fileName.lastIndex) return ""
        return fileName.substring(dot + 1).lowercase(Locale.US)
    }

    fun baseNameOf(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) fileName.substring(0, dot) else fileName
    }

    fun isVideoFile(fileName: String): Boolean = extensionOf(fileName) in VIDEO_EXTENSIONS

    fun isSubtitleFile(fileName: String): Boolean = extensionOf(fileName) in SUBTITLE_EXTENSIONS

    fun isHiddenFile(fileName: String): Boolean =
        fileName.startsWith(".") || fileName.startsWith("~$") || fileName.equals("Thumbs.db", ignoreCase = true)

    private val BADGE_4K = Regex("""(?i)(^|[\s._\-\[\(])(2160p|4k|uhd)([\s._\-\]\)]|$)""")
    private val BADGE_1080 = Regex("""(?i)(^|[\s._\-\[\(])1080p([\s._\-\]\)]|$)""")
    private val BADGE_720 = Regex("""(?i)(^|[\s._\-\[\(])720p([\s._\-\]\)]|$)""")
    private val BADGE_HDR = Regex("""(?i)(^|[\s._\-\[\(])(hdr10\+?|hdr|dv|dovi|dolby\.?vision)([\s._\-\]\)]|$)""")
    private val BADGE_HEVC = Regex("""(?i)(^|[\s._\-\[\(])(hevc|x265|h\.?265)([\s._\-\]\)]|$)""")
    private val BADGE_ATMOS = Regex("""(?i)(^|[\s._\-\[\(])(atmos|truehd|dts-hd|dts)([\s._\-\]\)]|$)""")

    fun extractQualityBadges(fileName: String): List<String> {
        val badges = ArrayList<String>(3)
        when {
            BADGE_4K.containsMatchIn(fileName) -> badges.add("4K")
            BADGE_1080.containsMatchIn(fileName) -> badges.add("1080p")
            BADGE_720.containsMatchIn(fileName) -> badges.add("720p")
        }
        if (BADGE_HDR.containsMatchIn(fileName)) badges.add("HDR")
        if (BADGE_HEVC.containsMatchIn(fileName)) badges.add("HEVC")
        else if (BADGE_ATMOS.containsMatchIn(fileName)) badges.add("DTS/HD")
        return badges
    }

    private val SIZE_UNITS = arrayOf("B", "KB", "MB", "GB", "TB")
    private val SCHEME_PREFIX_REGEX = Regex("^(smb|ftp|sftp|http|https|upnp)://", RegexOption.IGNORE_CASE)

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        var value = bytes.toDouble()
        var unitIdx = 0
        while (value >= 1024.0 && unitIdx < SIZE_UNITS.lastIndex) {
            value /= 1024.0
            unitIdx++
        }
        return if (unitIdx == 0) "$bytes B" else String.format(Locale.US, "%.1f %s", value, SIZE_UNITS[unitIdx])
    }

    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "0:00"
        val totalSeconds = ms / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    /**
     * Zero-allocation natural alphanumeric comparator so "Episode 2" sorts before "Episode 10".
     */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        val lenA = a.length
        val lenB = b.length
        while (i < lenA && j < lenB) {
            val ca = a[i]
            val cb = b[j]
            if (ca in '0'..'9' && cb in '0'..'9') {
                var nzA = i
                while (i < lenA && a[i] in '0'..'9') i++
                while (nzA < i && a[nzA] == '0') nzA++

                var nzB = j
                while (j < lenB && b[j] in '0'..'9') j++
                while (nzB < j && b[nzB] == '0') nzB++

                val sigLenA = i - nzA
                val sigLenB = j - nzB
                if (sigLenA != sigLenB) {
                    return sigLenA.compareTo(sigLenB)
                }
                for (k in 0 until sigLenA) {
                    val cmp = a[nzA + k].compareTo(b[nzB + k])
                    if (cmp != 0) return cmp
                }
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                i++
                j++
            }
        }
        return (lenA - i).compareTo(lenB - j)
    }

    fun encodePathSegment(segment: String): String =
        URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private val STREAM_SCHEME_REGEX = Regex("^(https?|rtsp|rtmp)://", RegexOption.IGNORE_CASE)

    fun isStreamUri(uri: String): Boolean = STREAM_SCHEME_REGEX.containsMatchIn(uri)

    fun buildVlcUri(
        server: NetworkServer,
        relativePath: String
    ): String {
        if (SCHEME_PREFIX_REGEX.containsMatchIn(relativePath)) {
            return relativePath
        }

        val rawHost = server.host.trim()
        val isHttps = (server.protocol == NetworkProtocol.HTTP || server.protocol == NetworkProtocol.WEBDAV) &&
            (rawHost.startsWith("https://", ignoreCase = true) || server.port == 443)
        val scheme = if (isHttps) "https" else server.protocol.scheme
        val strippedHost = rawHost
            .replace(SCHEME_PREFIX_REGEX, "")
            .trimEnd('/')
        val cleanHost = if (strippedHost.count { it == ':' } > 1 && !strippedHost.startsWith("[")) {
            "[$strippedHost]"
        } else {
            strippedHost
        }

        val userInfo = if (server.username.isNotBlank()) {
            val userPart = if (server.domain.isNotBlank() && server.protocol == NetworkProtocol.SMB) {
                "${encodePathSegment(server.domain)};${encodePathSegment(server.username)}"
            } else {
                encodePathSegment(server.username)
            }
            if (server.password.isNotBlank()) {
                "$userPart:${encodePathSegment(server.password)}@"
            } else {
                "$userPart@"
            }
        } else {
            ""
        }

        val defaultPort = if (isHttps) 443 else server.protocol.defaultPort
        val portPart = if (server.port > 0 && server.port != defaultPort) {
            ":${server.port}"
        } else {
            ""
        }

        val segments = listOf(server.shareName, relativePath)
            .flatMap { it.split('/', '\\') }
            .filter { it.isNotBlank() }
            .map(::encodePathSegment)

        val joinedPath = if (segments.isEmpty()) "" else "/" + segments.joinToString("/")
        return "$scheme://$userInfo$cleanHost$portPart$joinedPath"
    }
}
