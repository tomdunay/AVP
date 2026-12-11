package com.avp.tv.data.model

import com.avp.tv.i18n.str
import com.avp.tv.R
import androidx.compose.runtime.Immutable
import java.net.URLEncoder
import java.util.Locale

enum class NetworkProtocol(val scheme: String, val defaultPort: Int, @androidx.annotation.StringRes val labelRes: Int) {
    SMB("smb", 445, R.string.protocol_smb),
    FTP("ftp", 21, R.string.protocol_ftp),
    SFTP("sftp", 22, R.string.protocol_sftp),
    WEBDAV("http", 80, R.string.protocol_webdav),
    HTTP("http", 80, R.string.protocol_http),
    UPNP("upnp", 0, R.string.protocol_upnp);

    val label: String get() = str(labelRes)


    companion object {
        fun fromName(name: String): NetworkProtocol =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: SMB
    }
}

enum class SortOrder(@androidx.annotation.StringRes val labelRes: Int) {
    NAME_ASC(R.string.sort_name_asc),
    NAME_DESC(R.string.sort_name_desc),
    DATE_DESC(R.string.sort_date_desc),
    DATE_ASC(R.string.sort_date_asc),
    SIZE_DESC(R.string.sort_size_desc),
    SIZE_ASC(R.string.sort_size_asc);

    val label: String get() = str(labelRes)

    /** One-word label for the compact sort chip in the file browser header. */
    val shortLabel: String
        get() = str(
            when (this) {
                NAME_ASC, NAME_DESC -> R.string.sort_short_name
                DATE_DESC -> R.string.sort_short_newest
                DATE_ASC -> R.string.sort_short_oldest
                SIZE_DESC -> R.string.sort_short_largest
                SIZE_ASC -> R.string.sort_short_smallest
            }
        )


    companion object {
        fun fromName(name: String): SortOrder =
            entries.firstOrNull { it.name == name } ?: NAME_ASC
    }
}

enum class ViewMode(@androidx.annotation.StringRes val labelRes: Int) {
    LIST(R.string.view_mode_list),
    GRID(R.string.view_mode_grid);

    val label: String get() = str(labelRes)


    companion object {
        fun fromName(name: String): ViewMode =
            entries.firstOrNull { it.name == name } ?: LIST
    }
}

enum class HwDecodingMode(@androidx.annotation.StringRes val labelRes: Int) {
    AUTO(R.string.hw_decoding_auto),
    FULL(R.string.hw_decoding_full),
    DECODING_ONLY(R.string.hw_decoding_decoding_only),
    DISABLED(R.string.hw_decoding_disabled);

    val label: String get() = str(labelRes)


    companion object {
        fun fromName(name: String): HwDecodingMode =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class ResumeMode(@androidx.annotation.StringRes val labelRes: Int) {
    AUTO(R.string.resume_mode_auto),
    ASK(R.string.resume_mode_ask),
    OFF(R.string.resume_mode_off);

    val label: String get() = str(labelRes)


    companion object {
        fun fromName(name: String): ResumeMode =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class SharpeningLevel(@androidx.annotation.StringRes val labelRes: Int, val strength: Float) {
    OFF(R.string.sharpening_off, 0f),
    SUBTLE(R.string.sharpening_subtle, 0.35f),
    MEDIUM(R.string.sharpening_medium, 0.65f),
    STRONG(R.string.sharpening_strong, 1.0f);

    val label: String get() = str(labelRes)


    companion object {
        fun fromName(name: String): SharpeningLevel =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}

enum class ColorPreset(
    @androidx.annotation.StringRes val labelRes: Int,
    val contrast: Float,
    val saturation: Float,
    val brightness: Float,
    val gamma: Float,
    val warmth: Float
) {
    STANDARD(R.string.color_preset_standard, 1.0f, 1.0f, 0.0f, 1.0f, 0.0f),
    CINEMA(R.string.color_preset_cinema, 1.06f, 1.05f, -0.01f, 1.04f, 0.04f),
    VIVID(R.string.color_preset_vivid, 1.11f, 1.24f, 0.01f, 0.96f, 0.0f),
    NIGHT(R.string.color_preset_night, 0.94f, 0.92f, 0.03f, 0.88f, 0.08f);

    val label: String get() = str(labelRes)


    companion object {
        fun fromName(name: String): ColorPreset =
            entries.firstOrNull { it.name == name } ?: STANDARD
    }
}

enum class DeinterlaceMode(@androidx.annotation.StringRes val labelRes: Int, val vlcValue: Int) {
    AUTO(R.string.deinterlace_auto, -1),
    ON(R.string.deinterlace_on, 1),
    OFF(R.string.deinterlace_off, 0);

    val label: String get() = str(labelRes)


    companion object {
        fun fromName(name: String): DeinterlaceMode =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

@Immutable
data class NetworkServer(
    val id: Long = 0,
    val name: String,
    val protocol: NetworkProtocol,
    val host: String,
    val port: Int = protocol.defaultPort,
    val shareName: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = ""
)

@Immutable
data class NetworkFileItem(
    val id: String,
    val name: String,
    val path: String,
    val fullUri: String,
    val isDirectory: Boolean,
    val isVideo: Boolean = !isDirectory && FileFormatUtils.isVideoFile(name),
    val isSubtitle: Boolean = !isDirectory && FileFormatUtils.isSubtitleFile(name),
    val sizeBytes: Long = 0L,
    val lastModifiedMs: Long = 0L,
    val protocol: NetworkProtocol = NetworkProtocol.SMB,
    val serverId: Long = 0L
) {
    val firstLetter: Char
        get() {
            val ch = name.trimStart().firstOrNull()?.uppercaseChar() ?: '#'
            return if (ch in 'A'..'Z') ch else '#'
        }

    val qualityBadges: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (isDirectory) emptyList() else FileFormatUtils.extractQualityBadges(name)
    }
    val formattedSize: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        FileFormatUtils.formatFileSize(sizeBytes)
    }
    val extensionLabel: String get() = if (isDirectory) str(R.string.badge_folder) else FileFormatUtils.extensionOf(name).uppercase(Locale.US)
}

@Immutable
data class DiscoveredDevice(
    val name: String,
    val host: String,
    val port: Int,
    val protocol: NetworkProtocol,
    val uri: String
)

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

    fun buildVlcUri(
        server: NetworkServer,
        relativePath: String
    ): String {
        if (relativePath.startsWith("http://") ||
            relativePath.startsWith("https://") ||
            relativePath.startsWith("smb://") ||
            relativePath.startsWith("ftp://") ||
            relativePath.startsWith("sftp://") ||
            relativePath.startsWith("upnp://")
        ) {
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

        val segments = mutableListOf<String>()
        if (server.shareName.isNotBlank()) {
            server.shareName.split('/', '\\').filter { it.isNotBlank() }.forEach {
                segments.add(encodePathSegment(it))
            }
        }
        relativePath.split('/', '\\').filter { it.isNotBlank() }.forEach {
            segments.add(encodePathSegment(it))
        }

        val joinedPath = if (segments.isEmpty()) "" else "/" + segments.joinToString("/")
        return "$scheme://$userInfo$cleanHost$portPart$joinedPath"
    }
}
