package org.opendroneid.android.nearby

/** Builds networks for the tests. SSIDs are made up, never real neighbours'. */
fun network(
    bssid: String,
    ssid: String = "TestNet",
    frequencyMhz: Int = 2412,
    rssiDbm: Int = -60,
    capabilities: String = "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]",
    vendorElements: List<ByteArray> = emptyList(),
): WifiNetwork = WifiNetwork(
    bssid = checkNotNull(Bssid.parse(bssid)),
    ssid = Ssid.of(ssid),
    frequencyMhz = frequencyMhz,
    rssiDbm = rssiDbm,
    security = WifiSecurity.parse(capabilities),
    vendorElements = vendorElements.map { VendorElement(Oui(((it[0].toInt() and 0xFF) shl 16) or ((it[1].toInt() and 0xFF) shl 8) or (it[2].toInt() and 0xFF)), it[3].toInt()) },
    wps = WpsParser.parse(vendorElements),
)

fun device(vararg networks: WifiNetwork, directory: OuiDirectory = CuratedOuiDirectory()): WifiDevice =
    WifiDevice(networks.toList(), MakerLookup.of(networks.map { it.bssid }, directory))

/** A vendor element body for the WPS OUI and type, with [attributes] after it. */
fun wpsElement(vararg attributes: ByteArray): ByteArray =
    attributes.fold(byteArrayOf(0x00, 0x50, 0xF2.toByte(), 0x04)) { acc, attribute -> acc + attribute }

/** One WPS attribute: 2-byte type, 2-byte length, value, all big-endian. */
fun wpsAttribute(type: Int, value: ByteArray): ByteArray =
    byteArrayOf((type shr 8).toByte(), type.toByte(), (value.size shr 8).toByte(), value.size.toByte()) + value

fun wpsText(type: Int, text: String): ByteArray = wpsAttribute(type, text.toByteArray(Charsets.UTF_8))

/** A Primary Device Type: category, OUI 00:50:F2:04 (Wi-Fi Alliance), subcategory. */
fun primaryDeviceType(category: Int, subCategory: Int): ByteArray =
    wpsAttribute(0x1054, byteArrayOf((category shr 8).toByte(), category.toByte(), 0x00, 0x50, 0xF2.toByte(), 0x04, (subCategory shr 8).toByte(), subCategory.toByte()))

/** The captured toy drone: open, 5 GHz, and only a WMM vendor element (00:50:F2 type 2). */
val toyDrone = network(
    bssid = "50:7b:91:b1:d7:0e",
    ssid = "HK66DRONE-B1D70E",
    frequencyMhz = 5180,
    rssiDbm = -20,
    capabilities = "[ESS]",
    vendorElements = listOf(byteArrayOf(0x00, 0x50, 0xF2.toByte(), 0x02, 0x01, 0x01, 0x00, 0x00)),
)
