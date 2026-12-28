package com.mobilebot.app.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

/**
 * Windows Task Manager–style 30-second real-time RAM / CPU / GPU monitor.
 * Uses only real Android APIs; honestly reports N/A when Android SELinux restricts GPU sysfs.
 */
@Composable
fun LiveResourceMonitorCard() {
    val ctx = LocalContext.current
    var monitoring by remember { mutableStateOf(true) }
    var ramHistory by remember { mutableStateOf(List(30) { 0f }) }
    var cpuHistory by remember { mutableStateOf(List(30) { 0f }) }
    var ramLabel by remember { mutableStateOf("—") }
    var appHeapMb by remember { mutableStateOf(0) }
    var gpuLabel by remember { mutableStateOf("N/A") }
    var cpuPeak by remember { mutableStateOf(0f) }
    var ramPeak by remember { mutableStateOf(0f) }

    LaunchedEffect(monitoring) {
        if (!monitoring) return@LaunchedEffect
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        var prevProcCpu = Process.getElapsedCpuTime()
        var prevWallMs = SystemClock.elapsedRealtime()

        while (monitoring) {
            am.getMemoryInfo(mi)
            val totalMb = (mi.totalMem / (1024L * 1024L)).coerceAtLeast(1L)
            val usedMb = ((mi.totalMem - mi.availMem) / (1024L * 1024L)).coerceAtLeast(0L)
            val ramPct = ((usedMb.toFloat() / totalMb.toFloat()) * 100f).coerceIn(0f, 100f)
            val nativeMb = (Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)).toInt()

            val nowProcCpu = Process.getElapsedCpuTime()
            val nowWallMs = SystemClock.elapsedRealtime()
            val dWall = (nowWallMs - prevWallMs).coerceAtLeast(1L)
            val dCpu = (nowProcCpu - prevProcCpu).coerceAtLeast(0L)
            val cpuPct = ((dCpu.toFloat() / (dWall.toFloat() * cores)) * 100f).coerceIn(0f, 100f)
            prevProcCpu = nowProcCpu
            prevWallMs = nowWallMs

            val gpuRaw = readGpuBusyPercent()
            gpuLabel = if (gpuRaw != null) "${gpuRaw.roundToInt()}%" else "Restringido por Android"

            ramHistory = (ramHistory.drop(1) + ramPct)
            cpuHistory = (cpuHistory.drop(1) + cpuPct)
            ramLabel = "$usedMb / $totalMb MB (${ramPct.roundToInt()}%)"
            appHeapMb = nativeMb
            ramPeak = maxOf(ramPeak, ramPct)
            cpuPeak = maxOf(cpuPeak, cpuPct)
            delay(1000L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MbColors.Surface)
            .border(0.75.dp, MbColors.Border, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Monitor en vivo (30 s)", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextPrimary)
                Text("RAM, CPU de la app y GPU en tiempo real", fontSize = 11.5.sp, color = MbColors.TextMuted)
            }
            MbPillChip(
                text = if (monitoring) "Pausar" else "Reanudar",
                selected = monitoring,
                onClick = { monitoring = !monitoring },
            )
        }

        TaskManagerSparkline(
            title = "CPU (HandPilot)",
            currentText = "${cpuHistory.last().roundToInt()}% · pico ${cpuPeak.roundToInt()}%",
            values = cpuHistory,
            accent = MbColors.Success,
        )

        TaskManagerSparkline(
            title = "RAM del sistema",
            currentText = "$ramLabel · app ${appHeapMb} MB",
            values = ramHistory,
            accent = Color(0xFF38BDF8),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MbColors.SurfaceSoft)
                .border(0.5.dp, MbColors.BorderSubtle, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("GPU", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = MbColors.TextSecondary)
            Text(gpuLabel, fontSize = 11.5.sp, color = MbColors.TextMuted)
        }
    }
}

@Composable
private fun TaskManagerSparkline(
    title: String,
    currentText: String,
    values: List<Float>,
    accent: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(title, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = MbColors.TextSecondary)
            Text(currentText, fontSize = 11.sp, color = accent)
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0A0A0E))
                .border(0.5.dp, MbColors.BorderSubtle, RoundedCornerShape(10.dp)),
        ) {
            val w = size.width
            val h = size.height
            // Subtle Task Manager grid
            for (i in 1..3) {
                val y = h * (i / 4f)
                drawLine(Color(0xFF1E2028), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
            }
            for (i in 1..5) {
                val x = w * (i / 6f)
                drawLine(Color(0xFF1E2028), Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
            }
            if (values.size < 2) return@Canvas
            val stepX = w / (values.size - 1).coerceAtLeast(1)
            val line = Path()
            val fill = Path()
            values.forEachIndexed { idx, v ->
                val x = idx * stepX
                val y = h - ((v.coerceIn(0f, 100f) / 100f) * (h - 6f)) - 3f
                if (idx == 0) {
                    line.moveTo(x, y)
                    fill.moveTo(x, h)
                    fill.lineTo(x, y)
                } else {
                    line.lineTo(x, y)
                    fill.lineTo(x, y)
                }
            }
            fill.lineTo(w, h)
            fill.close()
            drawPath(fill, color = accent.copy(alpha = 0.22f))
            drawPath(line, color = accent, style = Stroke(width = 2.4f))
        }
    }
}

private fun readGpuBusyPercent(): Float? {
    val candidates = listOf(
        "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
        "/sys/class/kgsl/kgsl-3d0/gpubusy",
    )
    for (path in candidates) {
        val txt = runCatching { File(path).readText().trim() }.getOrNull() ?: continue
        val num = Regex("""(\d+(?:\.\d+)?)""").find(txt)?.groupValues?.getOrNull(1)?.toFloatOrNull()
        if (num != null && num in 0f..100f) return num
    }
    return null
}
