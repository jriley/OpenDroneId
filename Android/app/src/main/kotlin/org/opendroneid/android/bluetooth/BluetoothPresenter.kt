package org.opendroneid.android.bluetooth

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import org.opendroneid.android.R
import org.opendroneid.android.app.screen.ScreenText
import org.opendroneid.android.scan.BluetoothAvailability
import org.opendroneid.android.ui.bluetooth.BluetoothRowState
import org.opendroneid.android.ui.bluetooth.BluetoothScreenState

/**
 * Turns the Bluetooth devices into what the screen shows, with every value formatted, so the screen
 * only lays it out. It keeps no state, so the view model runs it on a background thread.
 */
class BluetoothPresenter(private val strings: ScreenText) {
    fun screen(availability: BluetoothAvailability, devices: List<BleDevice>): BluetoothScreenState = when (availability) {
        BluetoothAvailability.NeedsPermission -> BluetoothScreenState.NeedsPermission
        BluetoothAvailability.BluetoothOff -> BluetoothScreenState.BluetoothOff
        BluetoothAvailability.Unsupported -> BluetoothScreenState.Unsupported
        BluetoothAvailability.Ready -> devices.takeIf { it.isNotEmpty() }?.let(::showing) ?: BluetoothScreenState.Searching
    }

    private fun showing(devices: List<BleDevice>): BluetoothScreenState.Showing {
        val (unknown, recognised) = devices.partition { it.classification.kind == BleKind.Unknown }
        val rows = recognised.sortedWith(ORDER).map(::row)
        return BluetoothScreenState.Showing(
            summary = summary(devices),
            rows = rows,
            unknownTitle = unknown.takeIf { it.isNotEmpty() }?.let { strings.plural(R.plurals.ble_count_unknown, it.size, it.size) }.orEmpty(),
            unknownRows = unknown.sortedWith(ORDER).map(::row),
            leadingDroneId = rows.firstOrNull()?.takeIf { it.isDrone }?.id.orEmpty(),
        )
    }

    /** The count of each kind present, in the order of [BleKind]. */
    private fun summary(devices: List<BleDevice>): String =
        devices.groupingBy { it.classification.kind }.eachCount().toSortedMap()
            .map { (kind, count) -> strings.plural(countLabel(kind), count, count) }
            .joinToString(SEPARATOR)

    private fun row(device: BleDevice): BluetoothRowState {
        val classification = device.classification
        val kindLabel = strings.get(kindLabel(classification.kind))
        val title = device.uasId ?: device.name ?: classification.model?.let { strings.get(modelLabel(it)) } ?: kindLabel
        return BluetoothRowState(
            id = device.id,
            title = title,
            kindLine = listOfNotNull(kindLabel.takeIf { it != title }, maker(classification)).joinToString(SEPARATOR),
            address = address(device),
            signal = signal(device),
            note = strings.get(R.string.ble_note_remote_id).takeIf { classification.kind == BleKind.Drone }.orEmpty(),
            isDrone = classification.kind == BleKind.Drone,
            isTracker = classification.kind == BleKind.Tracker,
        )
    }

    /** The maker when the company ID is in the table, else the ID itself so it can be looked up. */
    private fun maker(classification: BleClassification): String? =
        classification.maker ?: classification.companyId?.let { strings.get(R.string.ble_company_id, it) }

    private fun address(device: BleDevice): String =
        device.address.uppercase().let { address ->
            if (device.addressCount > 1) strings.get(R.string.ble_address_changing, address, strings.plural(R.plurals.ble_addresses_seen, device.addressCount, device.addressCount)) else strings.get(R.string.ble_address, address)
        }

    private fun signal(device: BleDevice): String =
        listOfNotNull(strings.get(R.string.nearby_signal, device.rssiDbm), strings.get(R.string.ble_connectable).takeIf { device.isConnectable }).joinToString(SEPARATOR)

    @StringRes
    private fun kindLabel(kind: BleKind): Int = when (kind) {
        BleKind.Drone -> R.string.ble_kind_drone
        BleKind.Tracker -> R.string.ble_kind_tracker
        BleKind.Phone -> R.string.ble_kind_phone
        BleKind.Computer -> R.string.ble_kind_computer
        BleKind.Earbuds -> R.string.ble_kind_earbuds
        BleKind.Wearable -> R.string.ble_kind_wearable
        BleKind.Tv -> R.string.ble_kind_tv
        BleKind.Input -> R.string.ble_kind_input
        BleKind.Beacon -> R.string.ble_kind_beacon
        BleKind.Accessory -> R.string.ble_kind_accessory
        BleKind.Unknown -> R.string.ble_kind_unknown
    }

    @PluralsRes
    private fun countLabel(kind: BleKind): Int = when (kind) {
        BleKind.Drone -> R.plurals.drone_count
        BleKind.Tracker -> R.plurals.ble_count_tracker
        BleKind.Phone -> R.plurals.ble_count_phone
        BleKind.Computer -> R.plurals.ble_count_computer
        BleKind.Earbuds -> R.plurals.ble_count_earbuds
        BleKind.Wearable -> R.plurals.ble_count_wearable
        BleKind.Tv -> R.plurals.ble_count_tv
        BleKind.Input -> R.plurals.ble_count_input
        BleKind.Beacon -> R.plurals.ble_count_beacon
        BleKind.Accessory -> R.plurals.ble_count_accessory
        BleKind.Unknown -> R.plurals.ble_count_unknown
    }

    @StringRes
    private fun modelLabel(model: BleModel): Int = when (model) {
        BleModel.RemoteId -> R.string.ble_model_remote_id
        BleModel.AirPodsOrBeats -> R.string.ble_model_airpods
        BleModel.ApplePhoneTabletOrMac -> R.string.ble_model_apple_device
        BleModel.AppleFindMy -> R.string.ble_model_find_my
        BleModel.AirPlayTarget -> R.string.ble_model_airplay
        BleModel.AppleHandoff -> R.string.ble_model_handoff
        BleModel.AppleAirDrop -> R.string.ble_model_airdrop
        BleModel.IBeacon -> R.string.ble_model_ibeacon
        BleModel.WindowsDevice -> R.string.ble_model_windows
        BleModel.SwiftPair -> R.string.ble_model_swift_pair
        BleModel.FastPair -> R.string.ble_model_fast_pair
        BleModel.ExposureNotification -> R.string.ble_model_exposure
        BleModel.Eddystone -> R.string.ble_model_eddystone
        BleModel.GoogleFindMyDevice -> R.string.ble_model_google_find_my
        BleModel.SamsungSmartTag -> R.string.ble_model_smarttag
        BleModel.Tile -> R.string.ble_model_tile
        BleModel.HeartRateSensor -> R.string.ble_model_heart_rate
        BleModel.InputDevice -> R.string.ble_model_input
    }

    private companion object {
        const val SEPARATOR = " · "

        /** Drones first, then trackers, then the rest, the strongest signal first in each. */
        val ORDER = compareBy<BleDevice> { rank(it.classification.kind) }.thenByDescending { it.rssiDbm }.thenBy { it.id }

        private fun rank(kind: BleKind): Int = when (kind) {
            BleKind.Drone -> 0
            BleKind.Tracker -> 1
            else -> 2
        }
    }
}
