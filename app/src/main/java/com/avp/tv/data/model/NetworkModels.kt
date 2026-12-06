package com.avp.tv.data.model

import androidx.compose.runtime.Immutable
import java.net.URLEncoder
import java.util.Locale

enum class NetworkProtocol(val scheme: String, val defaultPort: Int, val label: String) {
    SMB("smb", 445, "SMB / Windows / NAS"),
    FTP("ftp", 21, "FTP"),
    SFTP("sftp", 22, "SFTP"),
    WEBDAV("http", 80, "WebDAV / HTTP"),
    HTTP("http", 80, "HTTP Stream / Index"),
    UPNP("upnp", 0, "UPnP / DLNA");

    companion object {
        fun fromName(name: String): NetworkProtocol =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: SMB
    }
}

enum class SortOrder(val label: String) {
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    DATE_DESC("Newest First"),
    DATE_ASC("Oldest First"),
    SIZE_DESC("Largest First"),
    SIZE_ASC("Smallest First");

    companion object {
        fun fromName(name: String): SortOrder =
            entries.firstOrNull { it.name == name } ?: NAME_ASC
    }
}

enum class ViewMode(val label: String) {
    LIST("Compact List"),
    GRID("Grid View");

    companion object {
        fun fromName(name: String): ViewMode =
            entries.firstOrNull { it.name == name } ?: LIST
    }
}

enum class HwDecodingMode(val label: String) {
    AUTO("Automatic (Recommended)"),
    FULL("Full Hardware Acceleration"),
    DECODING_ONLY("Decoding Acceleration Only"),
    DISABLED("Software Decoding");

    companion object {
        fun fromName(name: String): HwDecodingMode =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class ResumeMode(val label: String) {
    AUTO("Auto-Resume"),
    ASK("Ask Before Resuming"),
    OFF("Always Start From Beginning");

    companion object {
        fun fromName(name: String): ResumeMode =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class SharpeningLevel(val label: String, val strength: Float) {
    OFF("Off", 0f),
    SUBTLE("Subtle", 0.35f),
    MEDIUM("Medium", 0.65f),
    STRONG("Strong", 1.0f);

    companion object {
        fun fromName(name: String): SharpeningLevel =
            entries.firstOrNull { it.name == name } ?: OFF
    }
}

enum class ColorPreset(
    val label: String,
    val contrast: Float,
    val saturation: Float,
    val brightness: Float,
    val gamma: Float,
    val warmth: Float
) {
    STANDARD("Standard", 1.0f, 1.0f, 0.0f, 1.0f, 0.0f),
    CINEMA("Cinema", 1.06f, 1.05f, -0.01f, 1.04f, 0.04f),
    VIVID("Vivid", 1.11f, 1.24f, 0.01f, 0.96f, 0.0f),
    NIGHT("Night", 0.94f, 0.92f, 0.03f, 0.88f, 0.08f);

    companion object {
        fun fromName(name: String): ColorPreset =
            entries.firstOrNull { it.name == name } ?: STANDARD
    }
}

enum class DeinterlaceMode(val label: String, val vlcValue: Int) {
    AUTO("Auto", -1),
    ON("On", 1),
    OFF("Off", 0);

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

    val qualityBadges: List<String> = if (isDirectory) emptyList() else FileFormatUtils.extractQualityBadges(name)
    val formattedSize: String = FileFormatUtils.formatFileSize(sizeBytes)
    val extensionLabel: String = if (isDirectory) "FOLDER" else FileFormatUtils.extensionOf(name).uppercase(Locale.US)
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

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unitIdx = 0
        while (value >= 1024.0 && unitIdx < units.lastIndex) {
            value /= 1024.0
            unitIdx++
        }
        return if (unitIdx == 0) "${bytes} B" else String.format(Locale.US, "%.1f %s", value, units[unitIdx])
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
     * Natural alphanumeric comparator so "Episode 2" sorts before "Episode 10".
     */
    fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        val lenA = a.length
        val lenB = b.length
        while (i < lenA && j < lenB) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val startA = i
                while (i < lenA && a[i].isDigit()) i++
                val startB = j
                while (j < lenB && b[j].isDigit()) j++

                val numA = a.substring(startA, i).trimStart('0')
                val numB = b.substring(startB, j).trimStart('0')
                if (numA.length != numB.length) {
                    return numA.length.compareTo(numB.length)
                }
                val cmp = numA.compareTo(numB)
                if (cmp != 0) return cmp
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

        val scheme = server.protocol.scheme
        val cleanHost = server.host.trim().removePrefix("smb://").removePrefix("ftp://")
            .removePrefix("sftp://").removePrefix("http://").removePrefix("https://")
            .trimEnd('/')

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

        val portPart = if (server.port > 0 && server.port != server.protocol.defaultPort) {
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
