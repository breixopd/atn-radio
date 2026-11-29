package space.breixopd.atn.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

@Serializable
data class LocalArea(
    val latitude: Double,
    val longitude: Double,
    val locality: String?,
    val capturedAt: Long,
) {
    fun isFresh(now: Long): Boolean = now - capturedAt in 0..86_400_000L

    companion object {
        internal fun from(latitude: Double, longitude: Double, locality: String?, capturedAt: Long) =
            LocalArea(
                (latitude * 100).roundToInt() / 100.0,
                (longitude * 100).roundToInt() / 100.0,
                locality,
                capturedAt,
            )
    }
}

private fun Context.hasLocationPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

internal fun deviceLocationAvailable(context: Context): Boolean =
    (context.hasLocationPermission(Manifest.permission.ACCESS_FINE_LOCATION) ||
        context.hasLocationPermission(Manifest.permission.ACCESS_COARSE_LOCATION)) &&
        context.getSystemService(LocationManager::class.java)
            ?.let(LocationManagerCompat::isLocationEnabled) == true

/** A bounded foreground fix. Only the rounded area is retained for scheduled shows. */
@SuppressLint("MissingPermission") // Both permission paths are checked before requesting a fix.
internal suspend fun currentLocalArea(context: Context): LocalArea? {
    if (!deviceLocationAvailable(context)) return null
    val fine = context.hasLocationPermission(Manifest.permission.ACCESS_FINE_LOCATION)
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val provider = listOfNotNull("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER.takeIf { fine })
        .firstOrNull { manager.isProviderEnabled(it) } ?: return null
    val location = withTimeoutOrNull(6_000) {
        suspendCancellableCoroutine<android.location.Location?> { result ->
            val signal = CancellationSignal()
            result.invokeOnCancellation { signal.cancel() }
            try {
                LocationManagerCompat.getCurrentLocation(
                    manager, provider, signal, ContextCompat.getMainExecutor(context),
                ) { location ->
                    result.resume(location)
                }
            } catch (_: SecurityException) {
                result.resume(null)
            } catch (_: IllegalArgumentException) {
                result.resume(null)
            }
        }
    } ?: return null
    val area = LocalArea.from(location.latitude, location.longitude, null, System.currentTimeMillis())
    return area.copy(locality = reverseLocality(context, area))
}

@Suppress("DEPRECATION") // API 26–32 exposes the blocking version only.
private suspend fun reverseLocality(context: Context, area: LocalArea): String? {
    if (!Geocoder.isPresent()) return null
    val geocoder = Geocoder(context, Locale.getDefault())
    val address = try {
        if (Build.VERSION.SDK_INT >= 33) {
            withTimeoutOrNull(3_000) {
                suspendCancellableCoroutine<Address?> { result ->
                    geocoder.getFromLocation(area.latitude, area.longitude, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            result.resume(addresses.firstOrNull())
                        }

                        override fun onError(errorMessage: String?) {
                            result.resume(null)
                        }
                    })
                }
            }
        } else {
            withTimeoutOrNull(3_000) {
                runInterruptible(Dispatchers.IO) {
                    geocoder.getFromLocation(area.latitude, area.longitude, 1)?.firstOrNull()
                }
            }
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
    val resolved = address ?: return null
    val city = (resolved.locality ?: resolved.subAdminArea)?.takeIf(String::isNotBlank) ?: return null
    return listOfNotNull(city, resolved.adminArea?.takeIf { it.isNotBlank() && !it.equals(city, true) })
        .joinToString(", ")
}
