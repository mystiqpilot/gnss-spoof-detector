package tools.apachi.gnssspoofdetector

import android.location.Location
import android.location.LocationListener
import android.os.Build
import android.os.Bundle

/**
 * True when Android marks this fix as coming from a mock provider: `isMock` (API 31) replaced
 * `isFromMockProvider`, which is all the older versions have.
 */
val Location.isMockFix: Boolean
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) isMock else @Suppress("DEPRECATION") isFromMockProvider

/**
 * A [LocationListener] that only wants the fixes. Up to Android 10 the interface has three more abstract methods
 * (they became default methods in Android 11), and a Kotlin lambda dies with AbstractMethodError the first time
 * an old Android calls one. Always make listeners with this.
 */
fun locationListener(onFix: (Location) -> Unit): LocationListener = object : LocationListener {
    override fun onLocationChanged(location: Location) = onFix(location)

    @Deprecated("Android 10 still calls it; never called from Android 11.")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onProviderEnabled(provider: String) = Unit

    override fun onProviderDisabled(provider: String) = Unit
}
