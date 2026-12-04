package com.projectconnect.emergency

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** Returns "Area, City" for the phone's current position (or coordinates if no name found), null if unavailable. */
@SuppressLint("MissingPermission")
suspend fun currentPlaceName(ctx: Context): String? {
    val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
    val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
    if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) return null

    val client = LocationServices.getFusedLocationProviderClient(ctx)
    val loc = withTimeoutOrNull(12_000) {
        try {
            client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, CancellationTokenSource().token).await()
                ?: client.lastLocation.await()
        } catch (_: Exception) {
            try { client.lastLocation.await() } catch (_: Exception) { null }
        }
    } ?: return null

    val coords = "%.5f, %.5f".format(loc.latitude, loc.longitude)
    return withContext(Dispatchers.IO) {
        try {
            if (!Geocoder.isPresent()) return@withContext coords
            val g = Geocoder(ctx, Locale.getDefault())
            val list: List<Address> = if (Build.VERSION.SDK_INT >= 33) {
                suspendCancellableCoroutine { cont ->
                    g.getFromLocation(loc.latitude, loc.longitude, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) { cont.resume(addresses) }
                        override fun onError(errorMessage: String?) { cont.resume(emptyList()) }
                    })
                }
            } else {
                @Suppress("DEPRECATION")
                g.getFromLocation(loc.latitude, loc.longitude, 1) ?: emptyList()
            }
            val a = list.firstOrNull() ?: return@withContext coords
            val area = a.subLocality ?: a.thoroughfare
            val city = a.locality ?: a.subAdminArea ?: a.adminArea
            val text = listOfNotNull(area, city).distinct().joinToString(", ")
            text.ifBlank { coords }
        } catch (_: Exception) {
            coords
        }
    }
}
