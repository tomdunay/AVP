package com.avp.tv.ui.modern

import androidx.compose.ui.graphics.Color
import com.avp.tv.data.iptv.IptvSource

/** One color per Live TV source. With this many some are close, so the name of the source is always shown too. */
internal object SourceColors {
    val Works = Color(0xFF3DDC97)
    val Slow = Color(0xFFFFB347)

    /** Country names and "<source> · <group>" both tell which source they belong to. */
    fun of(groupKey: String) = of(IptvSource.forGroupKey(groupKey))

    fun of(source: IptvSource) = Color(when (source) {
        IptvSource.COUNTRIES -> 0xFF5B93FF
        IptvSource.PLUTO -> 0xFFF0D24A
        IptvSource.PLEX -> 0xFFF58B5E
        IptvSource.ROKU -> 0xFFB38BFF
        IptvSource.XUMO -> 0xFF3EC8C0
        IptvSource.LG -> 0xFFE8567F
        IptvSource.SAMSUNG -> 0xFF4FB6F5
        IptvSource.RAKUTEN -> 0xFFD94A4A
        IptvSource.VIZIO -> 0xFFFFA62B
        IptvSource.LOCAL_NOW -> 0xFF8BD450
        IptvSource.FIRE_TV -> 0xFFFF7A3D
        IptvSource.TCL -> 0xFFF08CC8
        IptvSource.TABLO -> 0xFF7FD6B4
        IptvSource.METAX -> 0xFF7C7CF0
        IptvSource.ORKA -> 0xFF2FA7B8
        IptvSource.WHALE -> 0xFF9CC4F0
        IptvSource.VIDAA -> 0xFFC9A26B
        IptvSource.FREE_LIVE_SPORTS -> 0xFF4FBF5F
        IptvSource.AUSTRALIA -> 0xFFD9D06A
        IptvSource.NEW_ZEALAND -> 0xFFC46BE0
    })
}
