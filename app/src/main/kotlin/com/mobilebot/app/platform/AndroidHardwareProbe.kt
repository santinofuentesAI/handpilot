package com.mobilebot.app.platform

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.mobilebot.runtime.CpuCapabilities
import com.mobilebot.runtime.DeviceProfiler
import com.mobilebot.runtime.HardwareProbe
import com.mobilebot.runtime.MemorySnapshot
import com.mobilebot.runtime.ThermalStatus
import java.io.File

/**
 * Android hardware telemetry probe reading `/proc/meminfo`, `/proc/cpuinfo`,
 * Vulkan feature flags, PowerManager thermal state, and BatteryManager status.
 */
class AndroidHardwareProbe(private val context: Context) : HardwareProbe {

    override fun readMemorySnapshot(): MemorySnapshot {
        val procText = runCatching { File("/proc/meminfo").readText() }.getOrNull()
        if (!procText.isNullOrBlank()) {
            return DeviceProfiler.parseProcMemInfo(procText)
        }
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return MemorySnapshot(
            totalRamMb = info.totalMem / (1024L * 1024L),
            availableRamMb = info.availMem / (1024L * 1024L),
            lowMemoryThresholdMb = info.threshold / (1024L * 1024L),
        )
    }

    override fun readCpuCapabilities(): CpuCapabilities {
        val hasVulkan = context.packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)
        val cpuText = runCatching { File("/proc/cpuinfo").readText() }.getOrNull()
        return if (!cpuText.isNullOrBlank()) {
            DeviceProfiler.parseProcCpuInfo(cpuText, hasVulkan)
        } else {
            CpuCapabilities(
                coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
                hasArmDotProd = false,
                hasArmI8mm = false,
                hasFp16 = true,
                hasVulkan = hasVulkan,
            )
        }
    }

    override fun readThermalStatus(): ThermalStatus {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return ThermalStatus.NONE
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> ThermalStatus.NONE
            PowerManager.THERMAL_STATUS_LIGHT -> ThermalStatus.LIGHT
            PowerManager.THERMAL_STATUS_MODERATE -> ThermalStatus.MODERATE
            PowerManager.THERMAL_STATUS_SEVERE -> ThermalStatus.SEVERE
            PowerManager.THERMAL_STATUS_CRITICAL,
            PowerManager.THERMAL_STATUS_EMERGENCY,
            PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalStatus.CRITICAL
            else -> ThermalStatus.NONE
        }
    }

    override fun readBatteryPercent(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return if (pct in 0..100) pct else 100
    }

    override fun isCharging(): Boolean {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }
}
