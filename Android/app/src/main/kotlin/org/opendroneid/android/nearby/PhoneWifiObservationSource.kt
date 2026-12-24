package org.opendroneid.android.nearby

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import org.opendroneid.android.scan.ScannedNetwork
import org.opendroneid.android.scan.WifiAvailability
import org.opendroneid.android.scan.WifiScanSource

private val logger = KotlinLogging.logger {}

/** The phone's Wi-Fi scan, shared with the Remote ID beacon scanner, as networks. */
class PhoneWifiObservationSource(private val scans: WifiScanSource) : WifiObservationSource {
    override fun observations(): Flow<List<WifiNetwork>> =
        scans.batches()
            .filter { it.networks.isNotEmpty() }
            .map { batch -> batch.networks.mapNotNull(::toWifiNetwork) }

    override fun availability(): Flow<WifiAvailability> = scans.batches().map { it.availability }.distinctUntilChanged()

    private fun toWifiNetwork(scanned: ScannedNetwork): WifiNetwork? =
        Bssid.parse(scanned.bssid)?.let { bssid ->
            WifiNetwork(
                bssid = bssid,
                ssid = Ssid.of(scanned.ssid),
                frequencyMhz = scanned.frequencyMhz,
                rssiDbm = scanned.rssiDbm,
                security = WifiSecurity.parse(scanned.capabilities),
                vendorElements = scanned.vendorElements.mapNotNull(::vendorElement),
                wps = WpsParser.parse(scanned.vendorElements),
            )
        } ?: run {
            logger.trace { "PhoneWifiObservationSource.toWifiNetwork: bssid:${scanned.bssid}, isParsed:false" }
            null
        }

    private fun vendorElement(body: ByteArray): VendorElement? =
        body.takeIf { it.size >= VENDOR_HEADER_SIZE }?.let {
            VendorElement(Oui(((it[0].toInt() and 0xFF) shl 16) or ((it[1].toInt() and 0xFF) shl 8) or (it[2].toInt() and 0xFF)), it[3].toInt() and 0xFF)
        }

    private companion object {
        const val VENDOR_HEADER_SIZE = 4
    }
}
