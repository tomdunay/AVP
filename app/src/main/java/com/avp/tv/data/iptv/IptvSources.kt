package com.avp.tv.data.iptv

import java.util.Locale

/**
 * One playlist of an IPTV source.
 *
 * @param region shown as the group (tile) name when the source groups by region; also used as the
 *               group for a playlist whose channels carry no usable genre.
 * @param fixedGroup when set, every channel of this playlist goes into this one group.
 */
data class IptvPlaylist(
    val url: String,
    val region: String? = null,
    val fixedGroup: String? = null
)

enum class IptvGrouping {
    /** One tile per playlist region (e.g. LG Channels · Germany); genres become the category filter. */
    REGION,
    /** One tile per genre (the playlist's group-title, or a genre guessed from the channel name). */
    GENRE
}

/**
 * The entries under IPTV in the left menu. [COUNTRIES] is the original iptv-org / Free-TV view; the
 * others are free ad-supported (FAST) services whose public playlists are maintained by apsattv.com,
 * BuddyChewChew/app-m3u-generator (Pluto TV, Plex, Roku, Samsung TV+ Global/US), and, for Australia /
 * New Zealand free-to-air, i.mjh.nz.
 */
enum class IptvSource(
    val label: String,
    val grouping: IptvGrouping,
    val playlists: List<IptvPlaylist>
) {
    COUNTRIES("", IptvGrouping.REGION, emptyList()),
    PLUTO("Pluto TV", IptvGrouping.GENRE, buddy("plutotv_all")),
    PLEX("Plex Live TV", IptvGrouping.GENRE, buddy("plex_all")),
    ROKU("Roku Channel", IptvGrouping.GENRE, buddy("roku_all")),
    XUMO("Xumo Play", IptvGrouping.GENRE, aps("xumo")),
    LG("LG Channels", IptvGrouping.REGION, regional(
        listOf("us", "ca", "gb", "ie", "fr", "de", "at", "ch", "it", "es", "pt", "nl", "be", "lu", "dk", "se", "no",
            "fi", "pl", "au", "nz", "in", "jp", "kr", "sg", "ae", "br", "mx", "ar", "cl", "co", "pe")
    ) { "${it}lg" }),
    SAMSUNG("Samsung TV+", IptvGrouping.REGION, listOf(
        IptvPlaylist(buddyUrl("samsungtvplus_all"), region = "Global")
    ) + listOf(
        "ssungaus" to "au", "ssungnz" to "nz", "ssungbra" to "br", "ssungph" to "ph", "ssungsg" to "sg",
        "ssungth" to "th", "ssungneth" to "nl", "ssungswe" to "se"
    ).map { (file, cc) -> IptvPlaylist(apsUrl(file), region = countryName(cc)) }),
    RAKUTEN("Rakuten TV", IptvGrouping.REGION, regional(
        listOf("uk", "ie", "fr", "de", "at", "ch", "it", "es", "pt", "nl", "be", "dk", "se", "no", "fi", "pl",
            "cz", "sk", "ro", "bg", "gr", "hr", "rs", "al", "ee", "lt")
    ) { "rakuten_$it" }),
    VIZIO("Vizio", IptvGrouping.GENRE, aps("vizio")),
    LOCAL_NOW("Local Now", IptvGrouping.GENRE, aps("localnow")),
    FIRE_TV("Fire TV", IptvGrouping.GENRE, aps("firetv")),
    TCL("TCL+", IptvGrouping.GENRE, aps("tclplus")),
    TABLO("Tablo", IptvGrouping.GENRE, aps("tablo")),
    METAX("MetaX", IptvGrouping.GENRE, aps("metax")),
    ORKA("Orka", IptvGrouping.GENRE, aps("orka")),
    WHALE("Whale TV+", IptvGrouping.GENRE, aps("whaletvplus_all")),
    VIDAA("VIDAA", IptvGrouping.GENRE, aps("vidaa")),
    FREE_LIVE_SPORTS("Live Sports", IptvGrouping.GENRE, aps("freelivesports")),
    AUSTRALIA("Australia", IptvGrouping.GENRE, listOf(
        IptvPlaylist("https://i.mjh.nz/au/all/raw-tv.m3u8"),
        IptvPlaylist(apsUrl("9fast"), fixedGroup = "9Now FAST"),
        IptvPlaylist(apsUrl("10fast"), fixedGroup = "10 FAST")
    )),
    NEW_ZEALAND("New Zealand", IptvGrouping.GENRE, listOf(
        IptvPlaylist("https://i.mjh.nz/nz/raw-tv.m3u8")
    ));

    val keyPrefix: String = if (label.isEmpty()) "" else "$label · "

    /** Group keys are "<label> · <name>" so pins, favorites and saved positions never collide across sources. */
    fun groupKey(name: String): String = if (this == COUNTRIES) name else "$keyPrefix$name"

    companion object {
        /** The source a group key belongs to (COUNTRIES for plain country names). */
        fun forGroupKey(key: String): IptvSource =
            entries.firstOrNull { it != COUNTRIES && key.startsWith(it.keyPrefix) } ?: COUNTRIES

        /** What to show on screen for a group key: the part after the source label. */
        fun displayName(key: String): String {
            val src = forGroupKey(key)
            return if (src == COUNTRIES) key else key.removePrefix(src.keyPrefix)
        }
    }
}

private fun apsUrl(file: String) = "https://www.apsattv.com/$file.m3u"

private fun aps(file: String) = listOf(IptvPlaylist(apsUrl(file)))

private fun buddyUrl(file: String) =
    "https://raw.githubusercontent.com/BuddyChewChew/app-m3u-generator/refs/heads/main/playlists/$file.m3u"

private fun buddy(file: String) = listOf(IptvPlaylist(buddyUrl(file)))

private fun regional(codes: List<String>, file: (String) -> String): List<IptvPlaylist> =
    codes.map { IptvPlaylist(apsUrl(file(it)), region = countryName(if (it == "uk") "gb" else it)) }

private fun countryName(code: String): String =
    Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.ENGLISH).ifBlank { code.uppercase(Locale.ROOT) }
