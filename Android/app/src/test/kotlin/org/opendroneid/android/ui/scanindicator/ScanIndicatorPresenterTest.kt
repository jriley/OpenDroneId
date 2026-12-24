package org.opendroneid.android.ui.scanindicator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opendroneid.android.R
import org.opendroneid.android.app.screen.FakeScreenText
import org.opendroneid.android.scan.LocalRadioState

class ScanIndicatorPresenterTest {
    private val presenter = ScanIndicatorPresenter(FakeScreenText())

    @Test
    fun `nothing scanning is hidden`() {
        assertFalse(presenter.indicator(LocalRadioState()).isVisible)
    }

    @Test
    fun `bluetooth alone`() {
        val state = presenter.indicator(LocalRadioState(isBluetoothScanning = true))

        assertTrue(state.isVisible)
        assertEquals("${R.string.scan_indicator_ble}", state.label)
        assertEquals("${R.string.scan_indicator_description_ble}", state.description)
    }

    @Test
    fun `wifi alone`() {
        val state = presenter.indicator(LocalRadioState(isWifiScanning = true))

        assertEquals("${R.string.scan_indicator_wifi}", state.label)
        assertEquals("${R.string.scan_indicator_description_wifi}", state.description)
    }

    @Test
    fun `both are joined, bluetooth first`() {
        val state = presenter.indicator(LocalRadioState(isBluetoothScanning = true, isWifiScanning = true))

        assertEquals("${R.string.scan_indicator_ble} · ${R.string.scan_indicator_wifi}", state.label)
        assertEquals("${R.string.scan_indicator_description_both}", state.description)
    }
}
