package org.opendroneid.android.nearby

enum class MakerCategory { CameraModule, Router, Extender, Gateway }

data class Maker(val name: String, val category: MakerCategory)

/** Says who made the hardware behind an OUI, when it knows. */
interface OuiDirectory {
    fun maker(oui: Oui): Maker?
}

/**
 * A small, hand-picked list, not the IEEE registry: only what has been captured so far. It is a
 * starting set. Where a maker sells several kinds of device, the entry has the most likely one.
 */
class CuratedOuiDirectory : OuiDirectory {
    override fun maker(oui: Oui): Maker? = makers[oui]

    private companion object {
        val makers: Map<Oui, Maker> = mapOf(
            Oui(0x507B91) to Maker("Sigmastar Technology", MakerCategory.CameraModule), // seen on a toy drone
            Oui(0xC0C1C0) to Maker("Cisco-Linksys", MakerCategory.Router),
            Oui(0xA0687E) to Maker("CommScope", MakerCategory.Gateway),
            Oui(0x28255F) to Maker("HUMAX", MakerCategory.Gateway), // AT&T gateways
            Oui(0x80691A) to Maker("Belkin", MakerCategory.Router), // also sells extenders
            Oui(0x50D4F7) to Maker("TP-Link", MakerCategory.Router), // also sells extenders
        )
    }
}

/** What the directory says about a device's makers. */
sealed interface MakerLookup {
    data class Known(val maker: Maker) : MakerLookup

    /** Every address is a universal one and none is in the directory. */
    data object Unlisted : MakerLookup

    /** Not in the directory, and every address was derived by a router: the miss says nothing. */
    data object Derived : MakerLookup

    companion object {
        /**
         * The first address of [bssids] the [directory] knows, looked up as-is, derived or not:
         * routers set local bits to make extra addresses, so a derived one can still match.
         */
        fun of(bssids: List<Bssid>, directory: OuiDirectory): MakerLookup =
            bssids.firstNotNullOfOrNull { directory.maker(it.oui) }?.let(::Known)
                ?: if (bssids.any { it.isLocallyAdministered.not() }) Unlisted else Derived
    }
}
