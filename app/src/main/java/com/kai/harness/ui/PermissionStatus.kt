package com.kai.harness.ui

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.kai.harness.service.KaiAccessibilityService
import com.kai.harness.service.KaiDeviceAdminReceiver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PermissionSnapshot(
    val accessibility: Boolean = false,
    val notificationAccess: Boolean = false,
    val deviceAdmin: Boolean = false,
    val overlay: Boolean = false,
    val battery: Boolean = false,
    val notifications: Boolean = false
) {
    val coreReady: Boolean get() = accessibility && notificationAccess
}

object PermissionStatus {

    private val _state = MutableStateFlow(PermissionSnapshot())
    val state: StateFlow<PermissionSnapshot> = _state.asStateFlow()

    fun refresh(context: Context) {
        _state.value = PermissionSnapshot(
            accessibility = accessibilityEnabled(context),
            notificationAccess = NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.packageName),
            deviceAdmin = isDeviceAdmin(context),
            overlay = Settings.canDrawOverlays(context),
            battery = isBatteryExempt(context),
            notifications = notificationsEnabled(context)
        )
    }

    fun accessibilityEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val component = ComponentName(context, KaiAccessibilityService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == component }
    }

    fun isDeviceAdmin(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(DevicePolicyManager::class.java)
        manager.isAdminActive(adminComponent(context))
    }.getOrDefault(false)

    fun isBatteryExempt(context: Context): Boolean = runCatching {
        val power = context.getSystemService(PowerManager::class.java)
        power.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    fun notificationsEnabled(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun adminComponent(context: Context) =
        ComponentName(context, KaiDeviceAdminReceiver::class.java)

    fun needsRuntimeNotificationPermission(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
}
