package org.rescuemesh.sdk

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

object NearbyPermissions {
    fun missing(context: Context): List<String> {
        val required = buildList {
            if (Build.VERSION.SDK_INT <= 32) {
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
        }
        return required.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    }
}
