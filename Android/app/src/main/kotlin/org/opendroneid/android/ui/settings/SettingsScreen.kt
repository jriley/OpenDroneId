package org.opendroneid.android.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import org.opendroneid.android.BuildConfig
import org.opendroneid.android.R
import org.opendroneid.android.scan.ScanKind
import org.opendroneid.android.scan.ScanSwitchState
import org.opendroneid.android.ui.map.GoogleMapType

/**
 * What the settings screen shows and changes.
 *
 * @property scans which of the phone's scans are switched on.
 * @property csvLogText where the CSV log is being written, or why it isn't.
 */
@Immutable
data class SettingsState(
    val scans: ScanSwitchState = ScanSwitchState(),
    val isCsvLogOn: Boolean = false,
    val csvLogText: String = "",
    val googleMapType: GoogleMapType = GoogleMapType.HYBRID,
    val support: PhoneSupport = PhoneSupport(),
)

/** The user's changes on the settings screen. */
interface SettingsActions {
    fun setScan(kind: ScanKind, on: Boolean)
    fun setCsvLog(on: Boolean)
    fun setGoogleMapType(type: GoogleMapType)
}

/** The old overflow menu's items: what to scan, the CSV log, the map type, what the phone supports, help, and the version. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(state: SettingsState, actions: SettingsActions, modifier: Modifier = Modifier) {
    val support = state.support
    Scaffold(modifier = modifier, topBar = { TopAppBar(title = { Text(stringResource(R.string.settings)) }) }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            Heading(R.string.settings_scanning)
            ScanKind.entries.forEach { kind ->
                SwitchRow(kind.label, state.scans.isOn(kind), { actions.setScan(kind, it) })
            }

            Heading(R.string.settings_csv_log)
            SwitchRow(R.string.Log_enabled, state.isCsvLogOn, actions::setCsvLog, state.csvLogText)

            if (BuildConfig.USE_GOOGLE_MAPS) {
                Heading(R.string.Map_Type)
                GoogleMapType.entries.forEach { type ->
                    ListItem(
                        modifier = Modifier.selectable(state.googleMapType == type, role = Role.RadioButton) { actions.setGoogleMapType(type) },
                        headlineContent = { Text(stringResource(type.label)) },
                        leadingContent = { RadioButton(selected = state.googleMapType == type, onClick = null) },
                    )
                }
            }

            Heading(R.string.settings_phone_support)
            SupportRow(support.isCodedPhySupported, R.string.coded_phy_supported, R.string.coded_phy_not_supported)
            SupportRow(support.isExtendedAdvertisingSupported, R.string.ea_supported, R.string.ea_not_supported)
            SupportRow(support.isWifiAwareSupported, R.string.nan_supported, R.string.nan_not_supported)
            SupportRow(true, R.string.wifi_beacon_scan_supported, R.string.wifi_beacon_scan_not_supported)

            Heading(R.string.Help)
            HelpRow(R.string.bluetooth_help_heading, R.string.bluetoothHelp)
            HelpRow(R.string.beacon_help_heading, R.string.beaconHelp)
            HelpRow(R.string.nan_help_heading, R.string.nanHelp)

            HorizontalDivider()
            ListItem(headlineContent = { Text(stringResource(R.string.settings_version)) }, supportingContent = { Text(stringResource(R.string.app_version)) })
        }
    }
}

@Composable
private fun Heading(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: Int, isOn: Boolean, onChange: (Boolean) -> Unit, detail: String? = null) {
    ListItem(
        modifier = Modifier.selectable(isOn, role = Role.Switch) { onChange(isOn.not()) },
        headlineContent = { Text(stringResource(title)) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { Switch(checked = isOn, onCheckedChange = null) },
    )
}

@Composable
private fun SupportRow(isSupported: Boolean, supported: Int, notSupported: Int) {
    ListItem(headlineContent = { Text(stringResource(if (isSupported) supported else notSupported)) })
}

/** A help topic that opens in place. Its text is HTML, with working links. */
@Composable
private fun HelpRow(heading: Int, body: Int) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val html = stringResource(body)
    Column {
        ListItem(
            modifier = Modifier.clickable { isOpen = isOpen.not() },
            headlineContent = { Text(stringResource(heading)) },
            trailingContent = { Icon(if (isOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null) },
        )
        AnimatedVisibility(isOpen) {
            Text(
                remember(html) { AnnotatedString.fromHtml(html) },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
        }
    }
}

private val ScanKind.label: Int
    get() = when (this) {
        ScanKind.BluetoothRemoteId -> R.string.scan_bluetooth
        ScanKind.WifiRemoteId -> R.string.scan_wifi_beacon
        ScanKind.WifiAwareRemoteId -> R.string.scan_wifi_aware
        ScanKind.WifiDevices -> R.string.scan_wifi_devices
        ScanKind.BluetoothDevices -> R.string.scan_bluetooth_devices
    }

private val GoogleMapType.label: Int
    get() = when (this) {
        GoogleMapType.NORMAL -> R.string.Map_Type_Normal
        GoogleMapType.SATELLITE -> R.string.Map_Type_Satellite
        GoogleMapType.TERRAIN -> R.string.Map_Type_Terrain
        GoogleMapType.HYBRID -> R.string.Map_Type_Hybrid
        GoogleMapType.NONE -> R.string.Map_Type_None
    }
