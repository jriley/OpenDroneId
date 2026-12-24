package org.opendroneid.android.scan

/** Keeps the switches in memory and remembers each save. */
class FakeScanSwitchPreference(var state: ScanSwitchState = ScanSwitchState()) : ScanSwitchPreference {
    val saves = mutableListOf<Pair<ScanKind, Boolean>>()

    override fun load(): ScanSwitchState = state

    override fun save(kind: ScanKind, on: Boolean) {
        saves += kind to on
        state = state.with(kind, on)
    }
}
