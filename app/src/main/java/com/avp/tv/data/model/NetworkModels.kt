package com.avp.tv.data.model

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.avp.tv.R
import com.avp.tv.i18n.str
import java.util.Locale

/** The entry called [name], or [default] for an unknown or missing name. */
inline fun <reified T : Enum<T>> enumByName(name: String?, default: T, ignoreCase: Boolean = false): T =
    enumValues<T>().firstOrNull { it.name.equals(name, ignoreCase) } ?: default

enum class NetworkProtocol(val scheme: String, val defaultPort: Int, @param:StringRes val labelRes: Int) {
    SMB("smb", 445, R.string.protocol_smb),
    FTP("ftp", 21, R.string.protocol_ftp),
    SFTP("sftp", 22, R.string.protocol_sftp),
    WEBDAV("http", 80, R.string.protocol_webdav),
    HTTP("http", 80, R.string.protocol_http),
    UPNP("upnp", 0, R.string.protocol_upnp);

    val label: String get() = str(labelRes)

    companion object {
        fun fromName(name: String): NetworkProtocol = enumByName(name, SMB, ignoreCase = true)
    }
}

enum class SortOrder(@param:StringRes val labelRes: Int) {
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
}

enum class ViewMode(@param:StringRes val labelRes: Int) {
    LIST(R.string.view_mode_list),
    GRID(R.string.view_mode_grid);

    val label: String get() = str(labelRes)
}

enum class HwDecodingMode(@param:StringRes val labelRes: Int) {
    AUTO(R.string.hw_decoding_auto),
    FULL(R.string.hw_decoding_full),
    DECODING_ONLY(R.string.hw_decoding_decoding_only),
    DISABLED(R.string.hw_decoding_disabled);

    val label: String get() = str(labelRes)
}

enum class ResumeMode(@param:StringRes val labelRes: Int) {
    AUTO(R.string.resume_mode_auto),
    ASK(R.string.resume_mode_ask),
    OFF(R.string.resume_mode_off);

    val label: String get() = str(labelRes)
}

enum class SharpeningLevel(@param:StringRes val labelRes: Int) {
    OFF(R.string.sharpening_off),
    SUBTLE(R.string.sharpening_subtle),
    MEDIUM(R.string.sharpening_medium),
    STRONG(R.string.sharpening_strong);

    val label: String get() = str(labelRes)
}

enum class ColorPreset(
    @param:StringRes val labelRes: Int,
    val contrast: Float,
    val saturation: Float,
    val brightness: Float,
    val gamma: Float
) {
    STANDARD(R.string.color_preset_standard, 1.0f, 1.0f, 0.0f, 1.0f),
    CINEMA(R.string.color_preset_cinema, 1.06f, 1.05f, -0.01f, 1.04f),
    VIVID(R.string.color_preset_vivid, 1.11f, 1.24f, 0.01f, 0.96f),
    NIGHT(R.string.color_preset_night, 0.94f, 0.92f, 0.03f, 0.88f);

    val label: String get() = str(labelRes)
}

enum class DeinterlaceMode(@param:StringRes val labelRes: Int, val vlcValue: Int) {
    AUTO(R.string.deinterlace_auto, -1),
    ON(R.string.deinterlace_on, 1),
    OFF(R.string.deinterlace_off, 0);

    val label: String get() = str(labelRes)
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
    val serverId: Long = 0L,
    val channelLogoUrl: String = ""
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

    companion object {
        /** A playable video or stream that was not listed from a folder (history, favorites, IPTV, URLs). */
        fun video(uri: String, name: String, path: String, protocol: NetworkProtocol, serverId: Long = 0L,
                  channelLogoUrl: String = "") =
            NetworkFileItem(uri, name, path, uri, isDirectory = false, isVideo = true, protocol = protocol,
                serverId = serverId, channelLogoUrl = channelLogoUrl)
    }
}

@Immutable
data class DiscoveredDevice(
    val name: String,
    val host: String,
    val port: Int,
    val protocol: NetworkProtocol,
    val uri: String
)
