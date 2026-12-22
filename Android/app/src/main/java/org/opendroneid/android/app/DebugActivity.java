/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.app;

import android.Manifest;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.RequiresApi;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.fragment.app.FragmentTransaction;
import androidx.appcompat.app.AppCompatActivity;

import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.snackbar.Snackbar;

import org.opendroneid.android.BuildConfig;
import org.opendroneid.android.Constants;
import org.opendroneid.android.PermissionUtils;
import org.opendroneid.android.R;
import org.opendroneid.android.data.AircraftObject;

import java.util.Locale;
import java.util.Set;

public class DebugActivity extends AppCompatActivity {
    private ScanViewModel scan;

    private AircraftViewModel mModel;

    private static final String TAG = DebugActivity.class.getSimpleName();

    public static final String SHARED_PREF_NAME = "DebugActivity";
    public static final String SHARED_PREF_ENABLE_LOG = "EnableLog";
    private MenuItem mMenuLogItem;

    private AircraftMapView mMapView;

    private ActivityResultLauncher<Intent> bluetoothEnableLauncher;
    private ActivityResultLauncher<Intent> wifiEnableLauncher;

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.main_menu, menu);
        mMenuLogItem = menu.findItem(R.id.menu_log);
        mMenuLogItem.setChecked(getLogEnabled());
        menu.findItem(R.id.scan_bluetooth).setChecked(scan.getBluetoothEnabled().getValue());
        menu.findItem(R.id.scan_wifi_aware).setChecked(scan.getWifiAwareEnabled().getValue());
        MenuItem mapTypeItem = menu.findItem(R.id.maptype);
        if (mapTypeItem != null) {
            mapTypeItem.setVisible(BuildConfig.USE_GOOGLE_MAPS);
        }
        if (BuildConfig.USE_GOOGLE_MAPS) {
            MenuItem hybridItem = menu.findItem(R.id.maptypeHYBRID);
            if (hybridItem != null) {
                hybridItem.setChecked(true);
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            checkBluetoothSupport(menu);
            checkNaNSupport(menu);
        }
        checkWiFiSupport(menu);
        return true;
    }

    /** Null when the phone has no Bluetooth. */
    @Nullable
    private BluetoothAdapter bluetoothAdapter() {
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        return manager != null ? manager.getAdapter() : null;
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private void checkBluetoothSupport(Menu menu) {
        Object object = getSystemService(BLUETOOTH_SERVICE);
        if (object == null)
            return;
        BluetoothAdapter bluetoothAdapter = ((android.bluetooth.BluetoothManager) object).getAdapter();

        if (bluetoothAdapter.isLeCodedPhySupported()) {
            menu.findItem(R.id.coded_phy).setTitle(getString(R.string.coded_phy_supported));
        }
        if (bluetoothAdapter.isLeExtendedAdvertisingSupported()) {
            menu.findItem(R.id.extended_advertising).setTitle(getString(R.string.ea_supported));
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private void checkNaNSupport(Menu menu) {
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE)) {
            menu.findItem(R.id.wifi_nan).setTitle(getString(R.string.nan_supported));
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private void checkWiFiSupport(Menu menu) {
        menu.findItem(R.id.wifi_beacon_scan).setTitle(getString(R.string.wifi_beacon_scan_supported));
    }

    private void showHelpMenu() {
        HelpMenu helpMenu = HelpMenu.newInstance();
        FragmentTransaction transaction = getSupportFragmentManager().beginTransaction();
        helpMenu.show(transaction, getString(R.string.Help));
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == R.id.clear) {
            scan.clear();
            return true;
        } else if (id == R.id.scan_bluetooth || id == R.id.scan_wifi_aware) {
            boolean enabled = !item.isChecked();
            item.setChecked(enabled);
            if (id == R.id.scan_bluetooth)
                scan.setBluetoothEnabled(enabled);
            else
                scan.setWifiAwareEnabled(enabled);
            return true;
        } else if (id == R.id.help) {
            showHelpMenu();
            return true;
        } else if (id == R.id.menu_log) {
            boolean enabled = !getLogEnabled();
            setLogEnabled(enabled);
            mMenuLogItem.setChecked(enabled);
            if (enabled) {
                createNewLogfile();
            } else {
                scan.stopCsvLog();
            }
            return true;
        } else if (id == R.id.log_location) {
            ScanViewModel.CsvLogState csvLog = scan.getCsvLog().getValue();
            String message;
            if (csvLog instanceof ScanViewModel.CsvLogState.Writing)
                message = getString(R.string.Logging_to) + ((ScanViewModel.CsvLogState.Writing) csvLog).getFile();
            else
                message = getString(R.string.Logging_not_activated);
            showToast(message);
            return true;
        }

        if (BuildConfig.USE_GOOGLE_MAPS && mMapView != null) {
            return mMapView.changeMapType(item);
        }
        return super.onOptionsItemSelected(item);
    }

    boolean getLogEnabled() {
        SharedPreferences pref = getSharedPreferences(SHARED_PREF_NAME, 0);
        return pref.getBoolean(SHARED_PREF_ENABLE_LOG, true);
    }

    void setLogEnabled(boolean enabled) {
        SharedPreferences pref = getSharedPreferences(SHARED_PREF_NAME, 0);
        pref.edit().putBoolean(SHARED_PREF_ENABLE_LOG, enabled).apply();
    }

    private void createNewLogfile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED ||
                    ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                Log.e(TAG, "createNewLogfile:  Did not get BLUETOOTH_SCAN or BLUETOOTH_CONNECT");
                showToast(getString(R.string.nearby_not_granted));
                forceStopApp();
                return;
            }
        }
        BluetoothAdapter adapter = bluetoothAdapter();
        scan.startCsvLog(adapter != null ? adapter.getName() : "no-bluetooth");
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        bluetoothEnableLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK) {
                        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
                                ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                            Log.d(TAG, "bluetoothEnableLauncher: call request permission");
                            requestLocationPermission(Constants.FINE_LOCATION_PERMISSION_REQUEST_CODE);
                        } else {
                            initialize();
                        }
                    } else {
                        Log.e(TAG, "bluetoothEnableLauncher: User declined to enable Bluetooth, exit the app.");
                        showToast(getString(R.string.bt_not_enabled_leaving));
                        forceStopApp();
                    }
                }
        );

        wifiEnableLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    WifiManager wifiManager = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                    if (!wifiManager.isWifiEnabled()) {
                        Log.e(TAG, "wifiEnableLauncher: User declined to enable WiFi, exit the app.");
                        showToast(getString(R.string.wifi_not_enabled_leaving));
                        forceStopApp();
                    }
                }
        );

        setContentView(R.layout.activity_debug);
        mModel = new ViewModelProvider(this).get(AircraftViewModel.class);
        scan = new ViewModelProvider(this, ScanViewModel.Factory).get(ScanViewModel.class);
        LifecycleFlows.collectWhileStarted(this, scan.getAircraftSet(), aircraft -> mModel.setAllAircraft(aircraft));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Log.d(TAG, "onCreate: TIRAMISU");
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                Log.d(TAG, "onCreate: Requesting NEARBY_WIFI_DEVICES");
                ActivityCompat.requestPermissions(this, new String[] { Manifest.permission.NEARBY_WIFI_DEVICES }, Constants.REQUEST_NEARBY_WIFI_DEVICES_PERMISSION);
                return;
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Log.d(TAG, "onCreate: S version");
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                Log.d(TAG, "onCreate: Requesting BLUETOOTH_SCAN");
                ActivityCompat.requestPermissions(this, new String[] { Manifest.permission.BLUETOOTH_SCAN }, Constants.REQUEST_BLUETOOTH_PERMISSION_SCAN);
                return;
            }
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                Log.d(TAG, "onCreate: Requesting BLUETOOTH_CONNECT");
                ActivityCompat.requestPermissions(this, new String[] { Manifest.permission.BLUETOOTH_CONNECT }, Constants.REQUEST_BLUETOOTH_PERMISSION_CONNECT);
                return;
            }
        }

        finalizeOnCreate();
    }

    @SuppressWarnings("deprecation")
    private void finalizeOnCreate() {
        Log.d(TAG, "finalizeOnCreate");
        if (getLogEnabled() && !(scan.getCsvLog().getValue() instanceof ScanViewModel.CsvLogState.Writing))
            createNewLogfile();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE)) {
            WifiManager wifiManager = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (!wifiManager.isWifiEnabled()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent panelIntent = new Intent(Settings.Panel.ACTION_WIFI);
                    wifiEnableLauncher.launch(panelIntent);
                } else {
                    wifiManager.setWifiEnabled(true);
                }
            }
        }

        BluetoothAdapter bluetoothAdapter = bluetoothAdapter();
        if (bluetoothAdapter != null) {
            // Is Bluetooth turned on?
            if (!bluetoothAdapter.isEnabled()) {
                // Prompt user to turn on Bluetooth (logic continues in result launcher).
                Intent enableBtIntent = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
                bluetoothEnableLauncher.launch(enableBtIntent);
            } else {
                // Check permission
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
                        ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    Log.d(TAG, "finalizeOnCreate: Requesting FINE_LOCATION_PERMISSION_REQUEST_CODE permission");
                    requestLocationPermission(Constants.FINE_LOCATION_PERMISSION_REQUEST_CODE);
                } else {
                    initialize();
                }
            }
        } else {
            Log.e(TAG, "finalizeOnCreate: Bluetooth is not supported");
            showToast(getString(R.string.bt_not_supported));
            forceStopApp();
        }
    }

    private void initialize() {
        scan.onReadyToScan();

        final Observer<Set<AircraftObject>> listObserver = airCrafts -> {
            if (airCrafts == null)
                return;
            setTitle(String.format(Locale.US, "%d drones", airCrafts.size()));
        };

        mModel.getAllAircraft().observe(this, listObserver);

        addDeviceList();

        FragmentTransaction ft = getSupportFragmentManager().beginTransaction();
        if (BuildConfig.USE_GOOGLE_MAPS) {
            ft.replace(R.id.mapView, new AircraftMapView());
        } else {
            ft.replace(R.id.mapView, new AircraftOsMapView());
        }
        ft.commitNow();

        if (BuildConfig.USE_GOOGLE_MAPS) {
            findViewById(R.id.attribution).setVisibility(View.GONE);
            mMapView = (AircraftMapView) getSupportFragmentManager().findFragmentById(R.id.mapView);
            if (mMapView != null)
                mMapView.setMapSettings();
        } else {
            AircraftOsMapView mOsMapView = (AircraftOsMapView) getSupportFragmentManager().findFragmentById(R.id.mapView);
            if (mOsMapView != null)
                mOsMapView.setMapSettings();
        }
    }

    public void addDeviceList() {
        FragmentTransaction transaction = getSupportFragmentManager().beginTransaction();
        transaction.replace(R.id.holder, new DeviceList()).commitAllowingStateLoss();
    }

    @Override
    protected void onResume() {
        Log.d(TAG, "onResume");

        // Each scanner checks its own permissions and radio, so it is safe to start before they are granted;
        // initialize() restarts them once everything is granted.
        scan.onScreenVisible();

        super.onResume();
    }

    @Override
    protected void onPause() {
        Log.d(TAG, "onPause");

        scan.onScreenHidden();
        super.onPause();
    }

    public void requestLocationPermission(int requestCode) {
        Log.d(TAG, "requestLocationPermission: request permission");

        // Location permission has not been granted yet, request it.
        PermissionUtils.requestPermission(this, requestCode,
                Manifest.permission.ACCESS_FINE_LOCATION, false);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == Constants.FINE_LOCATION_PERMISSION_REQUEST_CODE) {
            Log.d(TAG, "onRequestPermissionsResult: back from request FINE_LOCATION");
            if (PermissionUtils.isPermissionGranted(permissions, grantResults,
                    Manifest.permission.ACCESS_FINE_LOCATION)) {
                initialize();
            } else {
                Log.e(TAG, "onRequestPermissionsResult: Did not get ACCESS_FINE_LOCATION");
                showToast(getString(R.string.permission_required_toast));
                forceStopApp();
                return;
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Log.d(TAG, "onRequestPermissionsResult: TIRAMISU");
            if (requestCode == Constants.REQUEST_NEARBY_WIFI_DEVICES_PERMISSION) {
                Log.d(TAG, "onRequestPermissionsResult: REQUEST_NEARBY_WIFI_DEVICES_PERMISSION");
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                    Log.e(TAG, "onRequestPermissionsResult: Did not get NEARBY_WIFI_DEVICES");
                    showToast(getString(R.string.nearby_not_granted));
                    forceStopApp();
                    return;
                }
                else
                {
                    if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) {
                        finalizeOnCreate();
                    } else {
                        Log.d(TAG, "onRequestPermissionsResult: Requesting BLUETOOTH_SCAN");
                        ActivityCompat.requestPermissions(this, new String[] { Manifest.permission.BLUETOOTH_SCAN }, Constants.REQUEST_BLUETOOTH_PERMISSION_SCAN);
                        return;
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Log.d(TAG, "onRequestPermissionsResult: S version");
            if (requestCode == Constants.REQUEST_BLUETOOTH_PERMISSION_SCAN) {
                Log.d(TAG, "onRequestPermissionsResult: REQUEST_BLUETOOTH_PERMISSION_SCAN");
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                    Log.e(TAG, "onRequestPermissionsResult: Did not get BLUETOOTH_SCAN");
                    showToast(getString(R.string.nearby_not_granted));
                    forceStopApp();
                    return;
                }
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
                    finalizeOnCreate();
                } else {
                    Log.d(TAG, "onRequestPermissionsResult: Requesting BLUETOOTH_CONNECT");
                    ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.BLUETOOTH_CONNECT}, Constants.REQUEST_BLUETOOTH_PERMISSION_CONNECT);
                }
            }
            if (requestCode == Constants.REQUEST_BLUETOOTH_PERMISSION_CONNECT) {
                Log.d(TAG, "onRequestPermissionsResult: REQUEST_BLUETOOTH_PERMISSION_CONNECT");
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                    Log.e(TAG, "onRequestPermissionsResult: Did not get BLUETOOTH_CONNECT");
                    showToast(getString(R.string.nearby_not_granted));
                    forceStopApp();
                    return;
                }
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) {
                    finalizeOnCreate();
                } else {
                    Log.d(TAG, "onRequestPermissionsResult: Requesting BLUETOOTH_SCAN");
                    ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.BLUETOOTH_SCAN}, Constants.REQUEST_BLUETOOTH_PERMISSION_SCAN);
                }
            }
        }
    }

    void showToast(String message) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.R)
            Toast.makeText(getBaseContext(), message, Toast.LENGTH_LONG).show();
        else {
            Snackbar snackbar = Snackbar.make(findViewById(android.R.id.content).getRootView(), message, Snackbar.LENGTH_LONG);
            View snackView = snackbar.getView();
            TextView snackTextView = snackView.findViewById(com.google.android.material.R.id.snackbar_text);
            snackTextView.setMaxLines(5);
            snackbar.show();
        }
    }

    void forceStopApp() {
        new Handler(Looper.getMainLooper()).postDelayed(this::finish, 3000);
    }
}
