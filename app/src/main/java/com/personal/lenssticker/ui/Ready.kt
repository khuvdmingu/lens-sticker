package com.personal.lenssticker.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.personal.lenssticker.place.GatePlace

/** 준비 점검: 권한, 배터리, 위치 켜짐 */
data class Ready(
    val media: Boolean,
    val fine: Boolean,
    val background: Boolean,
    val notify: Boolean,
    val battery: Boolean,
    val locationOn: Boolean,
) {
    val all: Boolean get() = media && fine && background && notify && battery && locationOn

    companion object {
        fun check(ctx: Context): Ready {
            fun ok(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
            val pm = ctx.getSystemService(PowerManager::class.java)
            return Ready(
                media = ok(Manifest.permission.READ_MEDIA_IMAGES) && ok(Manifest.permission.READ_MEDIA_VIDEO),
                fine = ok(Manifest.permission.ACCESS_FINE_LOCATION),
                background = ok(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                notify = ok(Manifest.permission.POST_NOTIFICATIONS) && NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
                battery = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true,
                locationOn = GatePlace.locationOn(ctx),
            )
        }

        fun openBattery(ctx: Context) {
            val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
            val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            if (runCatching { ctx.startActivity(ask) }.isFailure) runCatching { ctx.startActivity(list) }
        }

        fun openAppSettings(ctx: Context) {
            runCatching {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
            }
        }

        fun openLocationSettings(ctx: Context) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
        }
    }
}
