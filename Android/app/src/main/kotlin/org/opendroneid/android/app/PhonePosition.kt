package org.opendroneid.android.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.opendroneid.android.protocol.LatLon
import java.util.concurrent.Executor

private val logger = KotlinLogging.logger {}

/** The phone's own position, for the distance to each drone. */
interface PositionSource {
    /** Positions while collected; completes at once when it can't run. */
    fun updates(): Flow<LatLon>
}

/**
 * [PositionSource] from the fused location provider, every 5 to 10 s. Updates are delivered on
 * [executor], by default on the binder thread they arrive on, never the main thread.
 */
class PhonePosition(
    context: Context,
    private val client: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context.applicationContext),
    private val executor: Executor = Executor(Runnable::run),
) : PositionSource {
    private val context = context.applicationContext

    @SuppressLint("MissingPermission") // hasLocationPermission() is checked first.
    override fun updates(): Flow<LatLon> = callbackFlow {
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.lastOrNull()?.let { trySend(it.toLatLon()) }
            }
        }
        if (hasLocationPermission()) {
            client.requestLocationUpdates(request(), executor, callback)
        } else {
            logger.warn { "PhonePosition.updates: hasLocationPermission:false" }
            close()
        }
        awaitClose { client.removeLocationUpdates(callback) }
    }

    private fun hasLocationPermission(): Boolean =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    private fun request(): LocationRequest =
        LocationRequest.Builder(INTERVAL_MILLIS)
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setMinUpdateIntervalMillis(MIN_INTERVAL_MILLIS)
            .build()

    private fun Location.toLatLon() = LatLon(latitude, longitude)

    private companion object {
        const val INTERVAL_MILLIS = 10_000L
        const val MIN_INTERVAL_MILLIS = 5_000L
    }
}
