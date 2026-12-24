package org.opendroneid.android.bluetooth

/**
 * What a Bluetooth device probably is, in the order the screen lists the counts.
 *
 * [Phone] also holds the Apple devices whose advertisements say only "an iPhone, iPad or Mac".
 */
enum class BleKind { Drone, Tracker, Phone, Computer, Earbuds, Wearable, Tv, Input, Beacon, Accessory, Unknown }

/** The more specific thing a rule recognised, shown in the row. */
enum class BleModel {
    RemoteId,
    AirPodsOrBeats,
    ApplePhoneTabletOrMac,
    AppleFindMy,
    AirPlayTarget,
    AppleHandoff,
    AppleAirDrop,
    IBeacon,
    WindowsDevice,
    SwiftPair,
    FastPair,
    ExposureNotification,
    Eddystone,
    GoogleFindMyDevice,
    SamsungSmartTag,
    Tile,
    HeartRateSensor,
    InputDevice,
}

/**
 * What the classifier made of one advertisement.
 *
 * @property subtype the byte that told the rule apart within a company's data (an Apple Continuity type, a Microsoft scenario), when there was one.
 */
data class BleClassification(
    val kind: BleKind,
    val model: BleModel?,
    val maker: String?,
    val companyId: Int?,
    val subtype: Int?,
)

/**
 * Guesses what a Bluetooth LE advertisement is from a small, hand-picked table. Every entry is an
 * ID that is in the Bluetooth SIG's registers or a published or well-documented protocol; what is not
 * sure is left out. Rules are tried in this order, the first match deciding the kind:
 *
 * 1. Remote ID (service data 0xFFFA): a drone.
 * 2. Tracker services: Tile (0xFEED, 0xFEEC), Samsung SmartTag (0xFD5A), Google Find My Device network (0xFEAA frames 0x40, 0x41).
 * 3. Apple Continuity (company 0x004C), by the type of its first known message.
 * 4. Microsoft (company 0x0006), by its scenario byte.
 * 5. Other services: Fast Pair, Exposure Notification, HID, Heart Rate, Eddystone.
 * 6. The appearance's category.
 *
 * Remote ID's Basic ID is read when the advertisement is parsed, not here.
 *
 * The maker comes from the company ID, or from a service only that maker uses. A device matching
 * no rule is [BleKind.Unknown], with a maker when there is one. The Battery service (0x180F) is not
 * a rule: nearly every accessory has it, so it says nothing about the kind.
 *
 * Company IDs are from the Bluetooth SIG's assigned numbers, only those I am sure of. Left out for now: Tile,
 * Suunto, Meta Platforms Technologies (0x058E), Qualcomm Technologies Inc. (0x00D7), MediaTek, Sonos.
 *
 * TODO: Fitbit (company ID and services not verified), AirPods model IDs, Apple Magic Switch (0x0B),
 * Nearby Action (0x0F) and tethering (0x0D, 0x0E) types.
 */
class BleClassifier {
    fun classify(advertisement: BleAdvertisement): BleClassification {
        val hit = remoteId(advertisement)
            ?: trackerService(advertisement)
            ?: apple(advertisement)
            ?: microsoft(advertisement)
            ?: otherService(advertisement)
            ?: appearance(advertisement)
        val companyId = advertisement.manufacturerData.keys.minOrNull()
        return BleClassification(
            kind = hit?.kind ?: BleKind.Unknown,
            model = hit?.model,
            maker = advertisement.manufacturerData.keys.firstNotNullOfOrNull(COMPANIES::get)
                ?: advertisement.services.sorted().firstNotNullOfOrNull(SERVICE_MAKERS::get),
            companyId = companyId,
            subtype = hit?.subtype,
        )
    }

    private fun remoteId(advertisement: BleAdvertisement): Hit? =
        Hit(BleKind.Drone, BleModel.RemoteId).takeIf { REMOTE_ID_SERVICE in advertisement.services }

    private fun trackerService(advertisement: BleAdvertisement): Hit? =
        advertisement.services.sorted().firstNotNullOfOrNull(TRACKER_SERVICES::get)
            ?: Hit(BleKind.Tracker, BleModel.GoogleFindMyDevice).takeIf { advertisement.serviceData[EDDYSTONE_SERVICE]?.firstOrNull()?.toInt()?.let { it in FIND_MY_DEVICE_FRAMES } == true }

    private fun apple(advertisement: BleAdvertisement): Hit? =
        advertisement.manufacturerData[APPLE]?.let(::continuityTypes)?.let { types ->
            APPLE_TYPES.firstNotNullOfOrNull { (type, hit) -> hit.copy(subtype = type).takeIf { type in types } }
        }

    private fun microsoft(advertisement: BleAdvertisement): Hit? =
        advertisement.manufacturerData[MICROSOFT]?.firstOrNull()?.toInt()?.let { scenario ->
            MICROSOFT_SCENARIOS[scenario]?.copy(subtype = scenario)
        }

    private fun otherService(advertisement: BleAdvertisement): Hit? =
        advertisement.services.sorted().firstNotNullOfOrNull(OTHER_SERVICES::get)
            ?: Hit(BleKind.Beacon, BleModel.Eddystone).takeIf { EDDYSTONE_SERVICE in advertisement.services }

    private fun appearance(advertisement: BleAdvertisement): Hit? =
        advertisement.appearance?.let { value -> APPEARANCE_CATEGORIES[value shr APPEARANCE_CATEGORY_SHIFT]?.let { Hit(it) } }

    /** The type of each message in Apple's manufacturer data: type, length, value; repeated. */
    private fun continuityTypes(data: ByteArray): Set<Int> {
        val types = LinkedHashSet<Int>()
        var start = 0
        while (start + 1 < data.size) {
            types += data[start].toInt() and BYTE_MASK
            start += (data[start + 1].toInt() and BYTE_MASK) + 2
        }
        return types
    }

    private data class Hit(val kind: BleKind, val model: BleModel? = null, val subtype: Int? = null)

    companion object {
        /** Open Drone ID's service UUID (ASTM F3411), 0xFFFA. */
        const val REMOTE_ID_SERVICE = 0xFFFA

        const val APPLE = 0x004C
        const val MICROSOFT = 0x0006
        const val SAMSUNG = 0x0075
        const val GOOGLE = 0x00E0
        const val GARMIN = 0x0087

        private const val EDDYSTONE_SERVICE = 0xFEAA
        private const val BYTE_MASK = 0xFF
        private const val APPEARANCE_CATEGORY_SHIFT = 6

        /** Company IDs from the Bluetooth SIG's assigned numbers. */
        private val COMPANIES = mapOf(
            APPLE to "Apple",
            MICROSOFT to "Microsoft",
            SAMSUNG to "Samsung",
            GOOGLE to "Google",
            GARMIN to "Garmin",
            0x0002 to "Intel",
            0x000A to "Qualcomm",
            0x000D to "Texas Instruments",
            0x000F to "Broadcom",
            0x0057 to "Harman (JBL)",
            0x0059 to "Nordic Semiconductor",
            0x005D to "Realtek",
            0x006B to "Polar",
            0x009E to "Bose",
            0x00C4 to "LG",
            0x012D to "Sony",
            0x0171 to "Amazon",
            0x01AB to "Meta",
            0x01DA to "Logitech",
            0x027D to "Huawei",
            0x038F to "Xiaomi",
        )

        private val SERVICE_MAKERS = mapOf(0xFEED to "Tile", 0xFEEC to "Tile", 0xFD5A to "Samsung")

        private val TRACKER_SERVICES = mapOf(
            0xFEED to Hit(BleKind.Tracker, BleModel.Tile),
            0xFEEC to Hit(BleKind.Tracker, BleModel.Tile),
            0xFD5A to Hit(BleKind.Tracker, BleModel.SamsungSmartTag),
        )

        /** Eddystone frame types 0x40 and 0x41 are Google's Find My Device network; 0x00, 0x10, 0x20 and 0x30 are Eddystone's own. */
        private val FIND_MY_DEVICE_FRAMES = setOf(0x40, 0x41)

        /** Apple Continuity message types, most telling first: Find My, then proximity pairing, and so on. */
        private val APPLE_TYPES = listOf(
            0x12 to Hit(BleKind.Tracker, BleModel.AppleFindMy),
            0x07 to Hit(BleKind.Earbuds, BleModel.AirPodsOrBeats),
            0x09 to Hit(BleKind.Tv, BleModel.AirPlayTarget),
            0x10 to Hit(BleKind.Phone, BleModel.ApplePhoneTabletOrMac),
            0x0C to Hit(BleKind.Phone, BleModel.AppleHandoff),
            0x05 to Hit(BleKind.Phone, BleModel.AppleAirDrop),
            0x02 to Hit(BleKind.Beacon, BleModel.IBeacon),
        )

        /** The first byte of Microsoft's manufacturer data: 0x01 is the Connected Devices Platform, 0x03 is Swift Pair. */
        private val MICROSOFT_SCENARIOS = mapOf(
            0x01 to Hit(BleKind.Computer, BleModel.WindowsDevice),
            0x03 to Hit(BleKind.Accessory, BleModel.SwiftPair),
        )

        private val OTHER_SERVICES = mapOf(
            0x180D to Hit(BleKind.Wearable, BleModel.HeartRateSensor),
            0x1812 to Hit(BleKind.Input, BleModel.InputDevice),
            0xFD6F to Hit(BleKind.Phone, BleModel.ExposureNotification),
            0xFE2C to Hit(BleKind.Accessory, BleModel.FastPair),
        )

        /** GAP appearance categories (the value shifted right by 6) from the Bluetooth SIG's assigned numbers. */
        private val APPEARANCE_CATEGORIES = mapOf(
            0x01 to BleKind.Phone,
            0x02 to BleKind.Computer,
            0x03 to BleKind.Wearable,
            0x05 to BleKind.Tv,
            0x08 to BleKind.Tracker,
            0x09 to BleKind.Tracker,
            0x0D to BleKind.Wearable,
            0x0F to BleKind.Input,
            0x24 to BleKind.Earbuds,
        )
    }
}
