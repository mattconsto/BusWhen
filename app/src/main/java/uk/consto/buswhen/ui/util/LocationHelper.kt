package uk.consto.buswhen.ui.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Position plus compass heading from platform sensors only. */
data class UserLocation(
    val latitude: Double,
    val longitude: Double,
    val heading: Float,
)

/** Permission and last-fix helpers, separate from the live tracker. */
object LocationHelper {
    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** Returns the most recent fix from any enabled provider without requesting a new one. */
    fun lastKnown(context: Context): Location? {
        val manager =
            if (hasPermission(context)) {
                context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            } else {
                null
            }
        return manager?.run {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            providers.firstNotNullOfOrNull { provider ->
                if (isProviderEnabled(provider)) getLastKnownLocation(provider) else null
            }
        }
    }
}

/** Live position + compass heading from the platform location and sensor services (no Play Services). */
class LocationTracker(private val context: Context) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val _location = MutableStateFlow<UserLocation?>(null)
    val location: StateFlow<UserLocation?> = _location.asStateFlow()

    private var latitude = 0.0
    private var longitude = 0.0
    private var heading = 0f
    private var accelerometer: FloatArray? = null
    private var magnetometer: FloatArray? = null

    private val rotationVector = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometerSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometerSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val locationListener =
        object : LocationListener {
            override fun onLocationChanged(location: Location) {
                latitude = location.latitude
                longitude = location.longitude
                publish()
            }

            @Suppress("EmptyFunctionBlock")
            @Deprecated("Deprecated by the platform")
            override fun onStatusChanged(
                provider: String?,
                status: Int,
                extras: Bundle?,
            ) {}

            @Suppress("EmptyFunctionBlock")
            override fun onProviderEnabled(provider: String) {}

            @Suppress("EmptyFunctionBlock")
            override fun onProviderDisabled(provider: String) {}
        }

    private val sensorListener =
        object : SensorEventListener {
            private val rotationMatrix = FloatArray(9)
            private val orientation = FloatArray(3)

            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                        updateHeading(orientationFrom(rotationMatrix))
                    }
                    Sensor.TYPE_ACCELEROMETER -> accelerometer = event.values.clone()
                    Sensor.TYPE_MAGNETIC_FIELD -> magnetometer = event.values.clone()
                }
                if (rotationVector == null) {
                    val accel = accelerometer
                    val mag = magnetometer
                    if (accel != null && mag != null &&
                        SensorManager.getRotationMatrix(rotationMatrix, null, accel, mag)
                    ) {
                        updateHeading(orientationFrom(rotationMatrix))
                    }
                }
            }

            private fun orientationFrom(matrix: FloatArray): Float {
                SensorManager.getOrientation(matrix, orientation)
                return Math.toDegrees(orientation[0].toDouble()).toFloat()
            }

            @Suppress("EmptyFunctionBlock")
            override fun onAccuracyChanged(
                sensor: Sensor?,
                accuracy: Int,
            ) {}
        }

    private fun updateHeading(degrees: Float) {
        heading = (degrees + 360f) % 360f
        publish()
    }

    private fun publish() {
        if (latitude != 0.0 || longitude != 0.0) {
            _location.value = UserLocation(latitude, longitude, heading)
        }
    }

    private var started = false

    @SuppressLint("MissingPermission")
    fun start() {
        if (started || !LocationHelper.hasPermission(context)) return
        started = true
        LocationHelper.lastKnown(context)?.let {
            latitude = it.latitude
            longitude = it.longitude
            publish()
        }
        locationManager?.let { manager ->
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).forEach { provider ->
                try {
                    manager.requestLocationUpdates(provider, 1_000L, 1f, locationListener)
                } catch (_: SecurityException) {
                    // Permission revoked between check and request; ignore.
                }
            }
        }
        sensorManager?.let { manager ->
            if (rotationVector != null) {
                manager.registerListener(sensorListener, rotationVector, SensorManager.SENSOR_DELAY_UI)
            } else {
                accelerometerSensor?.let { manager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI) }
                magnetometerSensor?.let { manager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI) }
            }
        }
    }

    fun stop() {
        locationManager?.removeUpdates(locationListener)
        sensorManager?.unregisterListener(sensorListener)
        started = false
    }
}
