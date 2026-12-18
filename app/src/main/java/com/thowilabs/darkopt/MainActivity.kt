package com.thowilabs.darkopt

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ---------- Tema Dark OPT ----------
private val Bg = Color(0xFF0A0507)
private val Surface = Color(0xFF1A0D10)
private val Surface2 = Color(0xFF2A1418)
private val Accent = Color(0xFFFF2B3A)
private val Accent2 = Color(0xFF8F0F1D)
private val TextMain = Color(0xFFF6E9EA)
private val TextDim = Color(0xFFB08A8F)
private val Warn = Color(0xFFFBBF24)
private val Danger = Color(0xFFF87171)

private val DarkColors = darkColorScheme(
    primary = Accent, onPrimary = Color.White,
    secondary = Accent2, onSecondary = Color.White,
    error = Danger, onError = Color.White,
    background = Bg,
    surface = Surface, surfaceVariant = Surface2,
    onBackground = TextMain, onSurface = TextMain, onSurfaceVariant = TextDim
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = DarkColors) {
                Surface(Modifier.fillMaxSize(), color = Bg) { DarkOptApp() }
            }
        }
    }
}

// ---------- Datos ----------
data class Stats(
    val ramUsedGb: Double, val ramTotalGb: Double,
    val storageUsedGb: Double, val storageTotalGb: Double,
    val battery: Int, val tempC: Double, val uptimeDays: Double,
    val packages: Int, val disabled: Int,
    val cpuPercent: Int, val cores: List<Int>
)

data class AppEntry(val name: String, val pkg: String, val system: Boolean, val enabled: Boolean)

private var prevCpu: List<LongArray>? = null

/** Uso de CPU total y por núcleo desde el texto de /proc/stat.
 *  Android bloquea /proc/stat a las apps, así que el texto llega vía Shizuku. */
private fun readCpu(statText: String?): Pair<Int, List<Int>> {
    if (statText == null) return -1 to emptyList()
    return try {
        val lines = statText.lines()
            .filter { it.startsWith("cpu") }
        val current = lines.map { line ->
            line.split(Regex("\\s+")).drop(1).map { it.toLong() }.toLongArray()
        }
        val prev = prevCpu
        prevCpu = current
        if (prev == null || prev.size != current.size) return 0 to List(current.size - 1) { 0 }
        fun percent(now: LongArray, before: LongArray): Int {
            val idleNow = now[3] + now.getOrElse(4) { 0 }
            val idleBefore = before[3] + before.getOrElse(4) { 0 }
            val totalDelta = now.sum() - before.sum()
            if (totalDelta <= 0) return 0
            return ((totalDelta - (idleNow - idleBefore)) * 100 / totalDelta)
                .toInt().coerceIn(0, 100)
        }
        percent(current[0], prev[0]) to
            current.drop(1).mapIndexed { i, c -> percent(c, prev[i + 1]) }
    } catch (_: Exception) {
        -1 to emptyList()
    }
}

private fun readStats(context: Context, cpuStat: String? = null): Stats {
    val am = context.getSystemService(ActivityManager::class.java)
    val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val stat = StatFs(Environment.getDataDirectory().path)
    val totalStorage = stat.totalBytes / 1e9
    val freeStorage = stat.availableBytes / 1e9
    val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val temp = (batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
    val pkgs = context.packageManager.getInstalledPackages(0)
    val (cpu, cores) = readCpu(cpuStat)
    return Stats(
        ramUsedGb = (mem.totalMem - mem.availMem) / 1e9,
        ramTotalGb = mem.totalMem / 1e9,
        storageUsedGb = totalStorage - freeStorage,
        storageTotalGb = totalStorage,
        battery = level, tempC = temp,
        uptimeDays = SystemClock.elapsedRealtime() / 86_400_000.0,
        packages = pkgs.size,
        disabled = pkgs.count { !it.applicationInfo!!.enabled },
        cpuPercent = cpu, cores = cores
    )
}

private fun readApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    return pm.getInstalledPackages(0).mapNotNull { p ->
        val info = p.applicationInfo ?: return@mapNotNull null
        AppEntry(
            name = pm.getApplicationLabel(info).toString(),
            pkg = p.packageName,
            system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
            enabled = info.enabled
        )
    }.sortedBy { it.name.lowercase() }
}

// ---------- UI ----------
private enum class Tab(val label: String, val icon: ImageVector) {
    PANEL("Panel", Icons.Filled.Dashboard),
    OPTIMIZAR("Optimizar", Icons.Filled.Bolt),
    LIMPIEZA("Limpieza", Icons.Filled.CleaningServices),
    APPS("Apps", Icons.Filled.Apps),
    SISTEMA("Sistema", Icons.Filled.Settings)
}

@Composable
private fun DarkOptApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(Tab.PANEL) }
    var stats by remember { mutableStateOf<Stats?>(null) }
    var shizuku by remember { mutableStateOf(ShizukuManager.state(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var cleanerBusy by remember { mutableStateOf(false) }
    var onboardingDone by remember {
        mutableStateOf(
            context.getSharedPreferences("darkopt", Context.MODE_PRIVATE)
                .getBoolean("onboarding_done", false)
        )
    }
    if (!onboardingDone) {
        OnboardingScreen {
            context.getSharedPreferences("darkopt", Context.MODE_PRIVATE)
                .edit().putBoolean("onboarding_done", true).apply()
            onboardingDone = true
        }
        return
    }

    LaunchedEffect(Unit) {
        // Al abrir: si Shizuku corre y falta permiso, pedirlo de una vez
        if (ShizukuManager.state(context) == ShizukuState.NO_PERMISSION) {
            ShizukuManager.requestPermission()
        }
        while (true) {
            shizuku = ShizukuManager.state(context)
            val cpuStat = if (shizuku == ShizukuState.READY) {
                withContext(Dispatchers.IO) { ShizukuManager.exec("cat /proc/stat") }
            } else null
            stats = withContext(Dispatchers.IO) { readStats(context, cpuStat) }
            delay(3000)
        }
    }

    fun runAction(label: String, command: String) {
        scope.launch {
            busy = true
            val result = if (shizuku == ShizukuState.READY) {
                withContext(Dispatchers.IO) { ShizukuManager.exec(command) }
            } else null
            message = when {
                result == null -> "$label: necesita Shizuku activo y con permiso"
                result.startsWith("Error") -> "$label: $result"
                else -> "$label: hecho"
            }
            stats = withContext(Dispatchers.IO) { readStats(context) }
            busy = false
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp // tablet / horizontal
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                NavigationRail(containerColor = Surface,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
                    Spacer(Modifier.height(16.dp))
                    Text("OPT", color = Accent, fontWeight = FontWeight.Black, fontSize = 20.sp)
                    Spacer(Modifier.height(24.dp))
                    Tab.entries.forEach { t ->
                        NavigationRailItem(
                            selected = tab == t,
                            enabled = !cleanerBusy || tab == t,
                            onClick = { if (!cleanerBusy) tab = t },
                            icon = { Icon(t.icon, t.label) }, label = { Text(t.label) }
                        )
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Header(shizuku)
                Box(Modifier.weight(1f)
                    .then(if (wide) Modifier.windowInsetsPadding(
                        WindowInsets.navigationBars.union(WindowInsets.displayCutout))
                    else Modifier)) {
                    when (tab) {
                        Tab.PANEL -> PanelScreen(stats, shizuku, wide) { ShizukuManager.requestPermission() }
                        Tab.OPTIMIZAR -> OptimizeScreen(shizuku, busy, ::runAction)
                        Tab.LIMPIEZA -> CleanerScreen(shizuku) { cleanerBusy = it }
                        Tab.APPS -> AppsScreen(shizuku, busy, ::runAction)
                        Tab.SISTEMA -> SystemScreen(stats, shizuku)
                    }
                }
                if (!wide) {
                    NavigationBar(containerColor = Surface) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                enabled = !cleanerBusy || tab == t,
                                onClick = { if (!cleanerBusy) tab = t },
                                icon = { Icon(t.icon, t.label) }, label = { Text(t.label) }
                            )
                        }
                    }
                }
            }
        }
    }

    message?.let {
        AlertDialog(
            containerColor = Surface,
            onDismissRequest = { message = null },
            confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } },
            title = { Text("Dark OPT") }, text = { Text(it) }
        )
    }
}


@Composable
private fun OnboardingScreen(onFinish: () -> Unit) {
    val context = LocalContext.current
    var page by remember { mutableStateOf(0) }
    val pages = listOf(
        Triple(Icons.Filled.Bolt, "Dark OPT",
            "Optimiza, limpia y acelera tu Android. Con Shizuku, sin root."),
        Triple(Icons.Filled.CleaningServices, "Limpieza profunda",
            "Restos de apps, basura, duplicados y archivos grandes con miniaturas."),
        Triple(Icons.Filled.PhotoLibrary, "Fotos sin peso",
            "Comprime fotos pesadas sin pérdida visible y compara mitad y mitad."),
        Triple(Icons.Filled.Shield, "Permisos",
            "Para trabajar completo necesita Shizuku y acceso a fotos y video.")
    )
    val requestMedia = rememberMediaPermission { }
    val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }

    Column(
        Modifier.fillMaxSize().padding(28.dp)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(1f))
        androidx.compose.animation.AnimatedContent(
            targetState = page,
            transitionSpec = {
                (androidx.compose.animation.slideInHorizontally { it } +
                    androidx.compose.animation.fadeIn()) togetherWith
                (androidx.compose.animation.slideOutHorizontally { -it } +
                    androidx.compose.animation.fadeOut())
            },
            label = "onboarding"
        ) { current ->
            val (icon, title, body) = pages[current]
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val pulse = androidx.compose.animation.core.rememberInfiniteTransition(
                    label = "pulse")
                val scale by pulse.animateFloat(
                    initialValue = 1f, targetValue = 1.12f,
                    animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                        animation = tween(900),
                        repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                    ),
                    label = "pulseScale"
                )
                Box(
                    Modifier.size(130.dp)
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Surface),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, null, tint = Accent, modifier = Modifier.size(62.dp))
                }
                Spacer(Modifier.height(28.dp))
                Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                    color = TextMain,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(body, color = TextDim, fontSize = 16.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                if (current == pages.lastIndex) {
                    Spacer(Modifier.height(22.dp))
                    Button(
                        onClick = { ShizukuManager.requestPermission() },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("Dar permiso a Shizuku", fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            requestMedia()
                            if (android.os.Build.VERSION.SDK_INT >= 33) {
                                notifLauncher.launch(
                                    android.Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("Permitir fotos, video y avisos") }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pages.indices.forEach { i ->
                val width by animateFloatAsState(
                    if (i == page) 28f else 10f, tween(300), label = "dot")
                Box(
                    Modifier.height(10.dp).width(width.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (i == page) Accent else Surface2)
                )
            }
        }
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = {
                if (page < pages.lastIndex) page++ else onFinish()
            },
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(
                if (page < pages.lastIndex) "Siguiente" else "Empezar",
                fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        if (page < pages.lastIndex) {
            TextButton(onClick = onFinish) {
                Text("Saltar", color = TextDim)
            }
        }
    }
}

@Composable
private fun Header(shizuku: ShizukuState) {
    Row(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(R.drawable.ic_header),
            contentDescription = "Dark OPT",
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Dark OPT", fontSize = 24.sp, fontWeight = FontWeight.Black, color = TextMain)
            Text("Optimizer", color = TextDim, fontSize = 13.sp)
        }
        val (label, color) = when (shizuku) {
            ShizukuState.READY -> "Shizuku activo" to Accent
            ShizukuState.NO_PERMISSION -> "Shizuku sin permiso" to Warn
            ShizukuState.NOT_RUNNING -> "Shizuku detenido" to Warn
            ShizukuState.NOT_INSTALLED -> "Sin Shizuku" to Danger
        }
        AssistChip(onClick = {}, label = { Text(label, color = color) },
            leadingIcon = { Icon(Icons.Filled.Shield, null, tint = color, modifier = Modifier.size(16.dp)) })
    }
}

@Composable
private fun StatCard(title: String, value: String, detail: String, fraction: Float, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Surface),
        shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(18.dp)) {
            Text(title, color = TextDim, fontSize = 13.sp)
            Text(value, color = TextMain, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                color = if (fraction > 0.85f) Danger else if (fraction > 0.7f) Warn else Accent,
                trackColor = Surface2, modifier = Modifier.fillMaxWidth().height(8.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(detail, color = TextDim, fontSize = 12.sp)
        }
    }
}

/** Velocímetro tipo tablero: arco de 240°, marcas y aguja animada por el valor. */
@Composable
private fun Gauge(title: String, percent: Int, detail: String, modifier: Modifier = Modifier) {
    // Barrido de encendido: 0 -> 100 -> 0 en bucle mientras llegan datos,
    // como el tablero de un auto al arrancar.
    var sweep by remember { mutableStateOf(0f) }
    var sweeping by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < 2200) {
            val t = (System.currentTimeMillis() - start) / 2200f
            sweep = if (t < 0.5f) t * 2 else 2 - t * 2
            delay(16)
        }
        sweeping = false
    }
    val fraction = if (sweeping) sweep
        else (percent / 100f).coerceIn(0f, 1f)
    val color = if (fraction > 0.85f) Danger else if (fraction > 0.7f) Warn else Accent
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Surface),
        shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = TextDim, fontSize = 13.sp)
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(150.dp)) {
                    val stroke = 14.dp.toPx()
                    val inset = stroke / 2 + 6.dp.toPx()
                    val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
                    val topLeft = Offset(inset, inset)
                    drawArc(Surface2, 150f, 240f, false, topLeft, arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round))
                    drawArc(color, 150f, 240f * fraction, false, topLeft, arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round))
                    // Marcas cada 10%
                    val center = Offset(size.width / 2, size.height / 2)
                    val radius = size.minDimension / 2 - inset
                    for (i in 0..10) {
                        val angle = Math.toRadians(150.0 + 24.0 * i)
                        val inner = radius - stroke - 4.dp.toPx()
                        val outer = inner + if (i % 5 == 0) 10.dp.toPx() else 6.dp.toPx()
                        drawLine(
                            TextDim,
                            Offset(center.x + inner * cos(angle).toFloat(),
                                center.y + inner * sin(angle).toFloat()),
                            Offset(center.x + outer * cos(angle).toFloat(),
                                center.y + outer * sin(angle).toFloat()),
                            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round
                        )
                    }
                    // Aguja
                    val needleAngle = Math.toRadians(150.0 + 240.0 * fraction)
                    val needleLen = radius - stroke - 16.dp.toPx()
                    drawLine(
                        TextMain, center,
                        Offset(center.x + needleLen * cos(needleAngle).toFloat(),
                            center.y + needleLen * sin(needleAngle).toFloat()),
                        strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round
                    )
                    drawCircle(color, 8.dp.toPx(), center)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(38.dp))
                    Text("${(fraction * 100).toInt()}%", color = TextMain, fontSize = 28.sp,
                        fontWeight = FontWeight.Black)
                }
            }
            Text(detail, color = TextDim, fontSize = 12.sp)
        }
    }
}

@Composable
private fun PanelScreen(stats: Stats?, shizuku: ShizukuState, wide: Boolean, onRequest: () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            if (stats == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Gauge("RAM",
                            (stats.ramUsedGb / stats.ramTotalGb * 100).toInt(),
                            "%.1f de %.1f GB".format(stats.ramUsedGb, stats.ramTotalGb),
                            Modifier.weight(1f))
                        Gauge("CPU", stats.cpuPercent.coerceAtLeast(0),
                            if (stats.cpuPercent < 0) "Activa Shizuku para ver CPU"
                            else "${stats.cores.size} núcleos", Modifier.weight(1f))
                    }
                    if (stats.cores.isNotEmpty()) {
                        Card(colors = CardDefaults.cardColors(containerColor = Surface),
                            shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.padding(16.dp)) {
                                Text("Núcleos", color = TextDim, fontSize = 13.sp)
                                Spacer(Modifier.height(8.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    stats.cores.indices.chunked(4).forEach { rowIdx ->
                                        Row(Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            rowIdx.forEach { i ->
                                                Column(Modifier.weight(1f)) {
                                                    Row(Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween) {
                                                        Text("C$i", color = TextDim, fontSize = 11.sp)
                                                        Text("${stats.cores[i]}%", color = TextMain,
                                                            fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                    LinearProgressIndicator(
                                                        progress = { stats.cores[i] / 100f },
                                                        color = Accent, trackColor = Surface2,
                                                        modifier = Modifier.fillMaxWidth().height(5.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        StatCard("Almacenamiento", "%.0f GB".format(stats.storageUsedGb),
                            "de %.0f GB · quedan %.0f".format(stats.storageTotalGb,
                                stats.storageTotalGb - stats.storageUsedGb),
                            (stats.storageUsedGb / stats.storageTotalGb).toFloat(),
                            Modifier.weight(1f))
                        StatCard("Batería", "${stats.battery}%",
                            "%.1f °C · %.1f días sin reiniciar".format(
                                stats.tempC, stats.uptimeDays),
                            stats.battery / 100f, Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Surface),
                shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(18.dp)) {
                    Text("Modo de trabajo", fontWeight = FontWeight.Bold, color = TextMain)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        when (shizuku) {
                            ShizukuState.READY -> "Con Shizuku: optimización completa sin root."
                            ShizukuState.NO_PERMISSION -> "Shizuku corre pero falta tu permiso."
                            ShizukuState.NOT_RUNNING -> "Shizuku está instalado pero detenido. Ábrelo y arráncalo; mientras tanto Dark OPT trabaja en modo lectura."
                            ShizukuState.NOT_INSTALLED -> "Sin Shizuku: modo lectura y ajustes manuales. Instálalo para la optimización completa."
                        },
                        color = TextDim
                    )
                    if (shizuku == ShizukuState.NO_PERMISSION) {
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onRequest) { Text("Dar permiso a Dark OPT") }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, detail: String, enabled: Boolean,
                      button: String = "Aplicar", onClick: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Surface),
        shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Accent)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = TextMain, fontWeight = FontWeight.SemiBold)
                Text(detail, color = TextDim, fontSize = 13.sp)
            }
            Button(onClick = onClick, enabled = enabled) { Text(button) }
        }
    }
}

@Composable
private fun OptimizeScreen(shizuku: ShizukuState, busy: Boolean, run: (String, String) -> Unit) {
    val ready = shizuku == ShizukuState.READY && !busy
    var profile by remember { mutableStateOf<String?>(null) }
    var showPhotos by remember { mutableStateOf(false) }
    if (showPhotos) {
        PhotoCompressScreen { showPhotos = false }
        return
    }
    val context = LocalContext.current
    // Leer el estado real del sistema para marcar lo correcto.
    var anim by remember {
        mutableStateOf(
            if (android.provider.Settings.Global.getFloat(
                    context.contentResolver,
                    android.provider.Settings.Global.WINDOW_ANIMATION_SCALE, 1f
                ) <= 0.5f) 0 else 1
        )
    }
    var refresh by remember {
        mutableStateOf(
            when (android.provider.Settings.System.getFloat(
                context.contentResolver, "peak_refresh_rate", 120f
            ).toInt()) {
                60 -> 0
                90 -> 1
                else -> 2
            }
        )
    }

    fun applyProfile(name: String, animScale: String, hz: Int) {
        profile = name
        run("Perfil $name",
            "settings put global window_animation_scale $animScale; " +
            "settings put global transition_animation_scale $animScale; " +
            "settings put global animator_duration_scale $animScale; " +
            "settings put system peak_refresh_rate $hz; " +
            "settings put system min_refresh_rate $hz")
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Text("Optimización", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                color = TextMain)
            if (!ready) {
                Text("Necesita Shizuku activo y con permiso.", color = TextDim,
                    fontSize = 13.sp)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(
                    Triple("Equilibrado", Icons.Filled.Balance, "1.0" to 90),
                    Triple("Rendimiento", Icons.Filled.Bolt, "0.5" to 120),
                    Triple("Ahorro", Icons.Filled.BatterySaver, "1.0" to 60)
                ).forEach { (name, icon, cfg) ->
                    val selected = profile == name
                    Card(
                        onClick = { if (ready) applyProfile(name, cfg.first, cfg.second) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (selected) Accent else Surface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, null,
                                tint = if (selected) Color.White else Accent)
                            Spacer(Modifier.height(6.dp))
                            Text(name, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                color = if (selected) Color.White else TextMain,
                                maxLines = 1, softWrap = false,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Surface),
                shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Animation, null, tint = TextDim)
                        Spacer(Modifier.width(12.dp))
                        Text("Animaciones", color = TextMain,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf("0,5x" to "0.5", "1x" to "1.0").forEachIndexed { i, (label, value) ->
                            SegmentedButton(
                                selected = anim == i,
                                enabled = ready,
                                onClick = {
                                    anim = i
                                    run("Animaciones $label",
                                        "settings put global window_animation_scale $value; " +
                                        "settings put global transition_animation_scale $value; " +
                                        "settings put global animator_duration_scale $value")
                                },
                                shape = SegmentedButtonDefaults.itemShape(i, 2)
                            ) { Text(label) }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Speed, null, tint = TextDim)
                        Spacer(Modifier.width(12.dp))
                        Text("Refresco", color = TextMain,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(60, 90, 120).forEachIndexed { i, hz ->
                            SegmentedButton(
                                selected = refresh == i,
                                enabled = ready,
                                onClick = {
                                    refresh = i
                                    run("$hz Hz",
                                        "settings put system peak_refresh_rate $hz; " +
                                        "settings put system min_refresh_rate $hz")
                                },
                                shape = SegmentedButtonDefaults.itemShape(i, 3)
                            ) { Text("$hz Hz") }
                        }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Surface),
                shape = RoundedCornerShape(16.dp)) {
                Column {
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { showPhotos = true }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, null, tint = TextDim)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Comprimir fotos", color = TextMain,
                                fontWeight = FontWeight.SemiBold)
                            Text("Sin pérdida visible · marca las ya optimizadas",
                                color = TextDim, fontSize = 12.sp)
                        }
                        Icon(Icons.Filled.ChevronRight, null, tint = TextDim)
                    }
                    HorizontalDivider(color = Surface2)
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = ready) {
                                run("Limpieza de caché", "pm trim-caches 999999999999")
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.CleaningServices, null, tint = TextDim)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Limpiar caché", color = TextMain,
                                fontWeight = FontWeight.SemiBold)
                            Text("Todas las apps, sin borrar datos",
                                color = TextDim, fontSize = 12.sp)
                        }
                        Icon(Icons.Filled.ChevronRight, null, tint = TextDim)
                    }
                    HorizontalDivider(color = Surface2)
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = ready) {
                                run("Cerrar segundo plano", "am kill-all")
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Memory, null, tint = TextDim)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Cerrar segundo plano", color = TextMain,
                                fontWeight = FontWeight.SemiBold)
                            Text("Procesos cacheados", color = TextDim, fontSize = 12.sp)
                        }
                        Icon(Icons.Filled.ChevronRight, null, tint = TextDim)
                    }
                }
            }
        }
    }
}


/** Pide permisos de fotos/video dentro de la app si faltan. */
@Composable
private fun rememberMediaPermission(onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { result -> if (result.values.any { it }) onGranted() }
    return {
        val needed = arrayOf(
            android.Manifest.permission.READ_MEDIA_IMAGES,
            android.Manifest.permission.READ_MEDIA_VIDEO
        ).filter {
            androidx.core.content.ContextCompat.checkSelfPermission(context, it) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (needed.isEmpty()) onGranted() else launcher.launch(needed.toTypedArray())
    }
}


/** Placeholder de carga con brillo animado. */
@Composable
private fun SkeletonBox(modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 16.dp) {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = tween(700),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )
    Box(
        modifier.height(height)
            .clip(RoundedCornerShape(10.dp))
            .background(Surface2.copy(alpha = alpha))
    )
}

@Composable
private fun SkeletonCard() {
    Card(colors = CardDefaults.cardColors(containerColor = Surface),
        shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            SkeletonBox(Modifier.size(44.dp), 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                SkeletonBox(Modifier.fillMaxWidth(0.65f), 14.dp)
                Spacer(Modifier.height(8.dp))
                SkeletonBox(Modifier.fillMaxWidth(0.4f), 11.dp)
            }
        }
    }
}

@Composable
private fun RadarSweep(active: Boolean) {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            while (true) {
                angle.animateTo(angle.value + 360f,
                    tween(1800, easing = androidx.compose.animation.core.LinearEasing))
            }
        }
    }
    Canvas(Modifier.size(150.dp)) {
        val center = Offset(size.width / 2, size.height / 2)
        val radius = size.minDimension / 2
        for (i in 1..3) {
            drawCircle(
                color = Accent.copy(alpha = 0.25f),
                radius = radius * i / 3,
                center = center,
                style = Stroke(width = 2f)
            )
        }
        drawLine(Accent.copy(alpha = 0.3f),
            Offset(center.x - radius, center.y), Offset(center.x + radius, center.y), 2f)
        drawLine(Accent.copy(alpha = 0.3f),
            Offset(center.x, center.y - radius), Offset(center.x, center.y + radius), 2f)
        if (active) {
            val rad = Math.toRadians(angle.value.toDouble())
            drawLine(
                Accent, center,
                Offset(
                    center.x + (radius * kotlin.math.cos(rad)).toFloat(),
                    center.y + (radius * kotlin.math.sin(rad)).toFloat()
                ), 4f
            )
            drawArc(
                brush = Brush.sweepGradient(
                    listOf(Color.Transparent, Accent.copy(alpha = 0.35f))
                ),
                startAngle = angle.value - 70f,
                sweepAngle = 70f,
                useCenter = true,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2)
            )
        }
        drawCircle(Accent, radius = 6f, center = center)
    }
}

@Composable
private fun CompressProgress(done: Int, total: Int, current: String) {
    val fraction = if (total == 0) 0f else done.toFloat() / total
    val animated by animateFloatAsState(fraction, tween(400), label = "compress")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                progress = { animated },
                modifier = Modifier.size(150.dp),
                color = Accent,
                trackColor = Surface2,
                strokeWidth = 12.dp
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(animated * 100).toInt()}%", fontSize = 30.sp,
                    fontWeight = FontWeight.Bold, color = TextMain)
                Text("$done de $total", color = TextDim, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(current, color = TextDim, fontSize = 13.sp,
            maxLines = 1, softWrap = false)
    }
}

@Composable
private fun PhotoCompressScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var photos by remember { mutableStateOf<List<PhotoItem>>(emptyList()) }
    var scanning by remember { mutableStateOf(true) }
    var compressing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<CompressResult>>(emptyList()) }
    var compare by remember { mutableStateOf<CompressResult?>(null) }
    var confirmReplace by remember { mutableStateOf(false) }
    var progressDone by remember { mutableStateOf(0) }
    var progressTotal by remember { mutableStateOf(0) }
    var currentName by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var deleteDone by remember { mutableStateOf(0) }
    var deleteTotal by remember { mutableStateOf(0) }
    var deleteCurrent by remember { mutableStateOf("") }

    val requestMedia = rememberMediaPermission {
        scope.launch {
            scanning = true
            photos = withContext(Dispatchers.IO) { heavyPhotos(context) }
            scanning = false
        }
    }
    LaunchedEffect(Unit) { requestMedia() }
    val pending = photos.filter { !it.alreadyOptimized }
    val doneCount = photos.count { it.alreadyOptimized }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, enabled = !compressing) {
                Icon(Icons.Filled.ArrowBack, "Volver", tint = TextMain)
            }
            Text("Comprimir fotos", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                color = TextMain)
        }
        Spacer(Modifier.height(8.dp))

        // Radar solo para analizar; al comprimir, anillo de progreso.
        androidx.compose.animation.AnimatedVisibility(
            visible = scanning,
            enter = androidx.compose.animation.expandVertically() +
                androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.shrinkVertically(tween(600)) +
                androidx.compose.animation.fadeOut(tween(600))
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                RadarSweep(true)
            }
        }
        if (compressing) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CompressProgress(progressDone, progressTotal, currentName)
            }
        }
        if (deleting) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CompressProgress(deleteDone, deleteTotal,
                    "Eliminando original: $deleteCurrent")
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            when {
                scanning -> "Analizando fotos pesadas…"
                compressing -> "Comprimiendo sin pérdida visible…"
                deleting -> "Eliminando originales, dejando las optimizadas…"
                results.isNotEmpty() ->
                    "${results.size} comprimidas · ahorrados " +
                    Cleaner.formatKb(results.sumOf { it.savedKb })
                else -> "${pending.size} por optimizar · $doneCount ya optimizadas"
            },
            color = TextDim, fontSize = 13.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
        message?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = Accent, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))

        if (results.isNotEmpty() && !compressing) {
            LazyColumn(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results, key = { it.original.id }) { result ->
                    Card(colors = CardDefaults.cardColors(containerColor = Surface),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                            .clickable { compare = result }) {
                        Row(Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val thumb = remember(result.compressedUri) {
                                try {
                                    context.contentResolver.loadThumbnail(
                                        result.compressedUri,
                                        android.util.Size(160, 160), null
                                    ).asImageBitmap()
                                } catch (_: Exception) { null }
                            }
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))
                                .background(Surface2),
                                contentAlignment = Alignment.Center) {
                                if (thumb != null) Image(thumb, null, Modifier.fillMaxSize())
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(result.original.name, color = TextMain,
                                    fontSize = 13.sp, maxLines = 1, softWrap = false)
                                Text(
                                    "${Cleaner.formatKb(result.original.sizeKb)} → " +
                                    Cleaner.formatKb(result.compressedKb),
                                    color = Accent, fontSize = 12.sp)
                            }
                            Icon(Icons.Filled.Compare, "Comparar", tint = TextDim)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { confirmReplace = true },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Danger)
            ) {
                Text("Eliminar originales y quedarme con comprimidas",
                    fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { results = emptyList() },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Conservar ambas") }
        } else {
            if (scanning) {
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(5) { SkeletonCard() }
                }
            }
            LazyColumn(Modifier.weight(if (scanning) 0.01f else 1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(pending, key = { it.id }) { photo ->
                    Card(colors = CardDefaults.cardColors(containerColor = Surface),
                        shape = RoundedCornerShape(14.dp)) {
                        Row(Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val thumb = remember(photo.id) {
                                try {
                                    context.contentResolver.loadThumbnail(
                                        photo.uri, android.util.Size(160, 160), null
                                    ).asImageBitmap()
                                } catch (_: Exception) { null }
                            }
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))
                                .background(Surface2),
                                contentAlignment = Alignment.Center) {
                                if (thumb != null) Image(thumb, null, Modifier.fillMaxSize())
                                else Icon(Icons.Filled.Image, null, tint = TextDim)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(photo.name, color = TextMain, fontSize = 13.sp,
                                maxLines = 1, softWrap = false,
                                modifier = Modifier.weight(1f))
                            Text(Cleaner.formatKb(photo.sizeKb),
                                color = TextDim, fontSize = 12.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    if (compressing) {
                        job?.cancel()
                        return@Button
                    }
                    compressing = true
                    progressDone = 0
                    progressTotal = pending.size
                    job = scope.launch {
                        val collected = mutableListOf<CompressResult>()
                        try {
                            for (photo in pending) {
                                currentName = photo.name
                                val result = withContext(Dispatchers.IO) {
                                    compressPhoto(context, photo)
                                }
                                if (result != null) collected += result
                                progressDone++
                            }
                            message = "Compresión terminada"
                        } catch (_: kotlinx.coroutines.CancellationException) {
                            message = "Proceso detenido. Se conservaron " +
                                "${collected.size} comprimidas."
                        }
                        results = collected
                        photos = withContext(Dispatchers.IO) { heavyPhotos(context) }
                        compressing = false
                    }
                },
                enabled = !scanning && pending.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (compressing) Danger else Accent)
            ) {
                Icon(
                    if (compressing) Icons.Filled.Stop else Icons.Filled.PhotoLibrary,
                    null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (compressing) "Detener compresión"
                    else "Comprimir (${pending.size})",
                    fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    compare?.let { result ->
        CompareViewer(result) { compare = null }
    }

    if (confirmReplace) {
        AlertDialog(
            containerColor = Surface,
            onDismissRequest = { confirmReplace = false },
            icon = { Icon(Icons.Filled.Warning, null, tint = Danger) },
            title = { Text("¿Eliminar ${results.size} originales?") },
            text = {
                Text("Las optimizadas ocuparán el lugar y el nombre exacto " +
                    "de las originales. Esto no se puede deshacer.")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmReplace = false
                    scope.launch {
                        deleting = true
                        deleteDone = 0
                        deleteTotal = results.size
                        var deleted = 0
                        for (result in results) {
                            deleteCurrent = result.original.name
                            val ok = withContext(Dispatchers.IO) {
                                val originalPath =
                                    photoPath(context, result.original.uri)
                                val compressedPath =
                                    photoPath(context, result.compressedUri)
                                if (originalPath != null && compressedPath != null) {
                                    // La optimizada toma el lugar y el nombre
                                    // exacto de la original.
                                    val out = ShizukuManager.exec(
                                        "mv -f '$compressedPath' '$originalPath'; " +
                                        "am broadcast -a " +
                                        "android.intent.action.MEDIA_SCANNER_SCAN_FILE " +
                                        "-d 'file://$originalPath' >/dev/null 2>&1; echo OK"
                                    ) ?: ""
                                    out.contains("OK")
                                } else false
                            }
                            if (ok) deleted++
                            deleteDone++
                        }
                        deleting = false
                        message = "Reemplazadas $deleted de ${results.size}: " +
                            "las optimizadas quedaron donde estaban las originales, " +
                            "con su mismo nombre."
                        results = emptyList()
                        scanning = true
                        photos = withContext(Dispatchers.IO) { heavyPhotos(context) }
                        scanning = false
                    }
                }) { Text("Eliminar originales", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReplace = false }) {
                    Text("Cancelar")
                }
            }
        )
    }
}


/** Visor tipo galería: mitad original, mitad comprimida, con zoom. */
@Composable
private fun CompareViewer(result: CompressResult, onClose: () -> Unit) {
    val context = LocalContext.current
    var split by remember { mutableStateOf(0.5f) }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    fun loadBitmap(uri: android.net.Uri) = try {
        context.contentResolver.openInputStream(uri)?.use {
            android.graphics.BitmapFactory.decodeStream(it)?.asImageBitmap()
        }
    } catch (_: Exception) { null }
    val original = remember(result.original.uri) { loadBitmap(result.original.uri) }
    val compressed = remember(result.compressedUri) { loadBitmap(result.compressedUri) }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            BoxWithConstraints(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 6f)
                            offset = if (scale > 1f) offset + pan else Offset.Zero
                        }
                    }
            ) {
                val widthPx = constraints.maxWidth.toFloat()
                // Original completa debajo
                if (original != null) {
                    Image(
                        original, "Original",
                        Modifier.fillMaxSize()
                            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                        contentScale = ContentScale.Fit
                    )
                }
                // Comprimida recortada a la derecha del divisor
                if (compressed != null) {
                    Box(
                        Modifier.fillMaxSize()
                            .clipRectRight(split)
                    ) {
                        Image(
                            compressed, "Comprimida",
                            Modifier.fillMaxSize()
                                .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                            contentScale = ContentScale.Fit
                        )
                    }
                }
                // Divisor arrastrable
                Box(
                    Modifier.fillMaxHeight()
                        .width(44.dp)
                        .androidx_compose_ui_layout_offset(split, widthPx)
                        .pointerInput(widthPx) { detectHorizontalDragGestures { _, delta ->
                            split = (split + delta / widthPx).coerceIn(0.05f, 0.95f)
                        } },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.fillMaxHeight().width(3.dp).background(Accent))
                    Box(
                        Modifier.size(40.dp).clip(
                            androidx.compose.foundation.shape.CircleShape)
                            .background(Accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Compare, "Arrastrar", tint = Color.White)
                    }
                }
                // Etiquetas
                Text(
                    "Original · ${Cleaner.formatKb(result.original.sizeKb)}",
                    color = Color.White, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart)
                        .padding(16.dp)
                        .background(Color.Black.copy(alpha = 0.55f),
                            RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
                Text(
                    "Comprimida · ${Cleaner.formatKb(result.compressedKb)}",
                    color = Color.White, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(16.dp)
                        .background(Accent.copy(alpha = 0.8f),
                            RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp)
                    .background(Color.White.copy(alpha = 0.15f),
                        androidx.compose.foundation.shape.CircleShape)
            ) {
                Icon(Icons.Filled.Close, "Cerrar", tint = Color.White)
            }
            Text(
                "Arrastra el divisor · Pellizca para zoom",
                color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 84.dp)
            )
        }
    }
}

private fun Modifier.androidx_compose_ui_layout_offset(
    split: Float, widthPx: Float
): Modifier = this.then(
    offset {
        androidx.compose.ui.unit.IntOffset((widthPx * split - 66).toInt(), 0)
    }
)

private fun Modifier.clipRectRight(split: Float): Modifier = this.then(
    clip(
        object : androidx.compose.ui.graphics.Shape {
            override fun createOutline(
                size: androidx.compose.ui.geometry.Size,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                density: androidx.compose.ui.unit.Density
            ) = androidx.compose.ui.graphics.Outline.Rectangle(
                androidx.compose.ui.geometry.Rect(
                    left = size.width * split,
                    top = 0f,
                    right = size.width,
                    bottom = size.height
                )
            )
        }
    )
)

@Composable
private fun AppsScreen(shizuku: ShizukuState, busy: Boolean, run: (String, String) -> Unit) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var onlySystem by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var confirmDisable by remember { mutableStateOf<AppEntry?>(null) }
    var warning by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { readApps(context) } }

    // Apps que nunca se deben deshabilitar: romperían el teléfono.
    fun isProtected(pkg: String): Boolean {
        val critical = listOf(
            "com.android.systemui", "com.android.settings", "com.android.phone",
            "com.android.server.telecom", "com.google.android.dialer",
            "com.android.launcher", "com.motorola.launcher",
            "com.google.android.apps.nexuslauncher", "com.android.packageinstaller",
            "com.google.android.packageinstaller", "com.android.permissioncontroller",
            "com.google.android.permissioncontroller", "com.android.providers.settings",
            "com.android.providers.media", "com.google.android.providers.media.module",
            "com.android.bluetooth", "com.android.nfc", "com.android.wifi",
            "com.google.android.gms", "com.google.android.gsf",
            "com.android.vending", "com.thowilabs.darkopt",
            "moe.shizuku.privileged.api"
        )
        return critical.any { pkg == it || pkg.startsWith("$it.") } ||
            pkg.contains("inputmethod") || pkg.contains("keyboard") ||
            pkg.endsWith(".launcher") || pkg.contains("systemui")
    }
    val filtered = apps.filter {
        (!onlySystem || it.system) && (query.isBlank() ||
            it.name.contains(query, true) || it.pkg.contains(query, true))
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text("Apps", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text("Deshabilitar bloatware es reversible y requiere Shizuku.", color = TextDim)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
            label = { Text("Buscar") }, singleLine = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(onlySystem, { onlySystem = it })
            Spacer(Modifier.width(8.dp))
            Text("Solo apps del sistema", color = TextMain)
        }
        if (apps.isEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(6) { SkeletonCard() }
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filtered, key = { it.pkg }) { app ->
                Card(colors = CardDefaults.cardColors(containerColor = Surface),
                    shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        val icon = remember(app.pkg) {
                            try {
                                context.packageManager.getApplicationIcon(app.pkg)
                                    .toBitmap(96, 96).asImageBitmap()
                            } catch (_: Exception) { null }
                        }
                        if (icon != null) {
                            Image(icon, null, Modifier.size(40.dp)
                                .clip(RoundedCornerShape(10.dp)))
                            Spacer(Modifier.width(12.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(app.name, color = TextMain, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, softWrap = false)
                            Text(app.pkg, color = TextDim, fontSize = 12.sp,
                                maxLines = 1, softWrap = false)
                        }

                        if (isProtected(app.pkg)) {
                            Icon(Icons.Filled.Lock, "Protegida", tint = TextDim)
                        } else {
                            Switch(
                                checked = app.enabled,
                                enabled = shizuku == ShizukuState.READY && !busy,
                                onCheckedChange = { enable ->
                                    if (enable) {
                                        run("Habilitar ${app.name}", "pm enable ${app.pkg}")
                                    } else {
                                        confirmDisable = app
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
    confirmDisable?.let { app ->
        AlertDialog(
            containerColor = Surface,
            onDismissRequest = { confirmDisable = null },
            icon = { Icon(Icons.Filled.Warning, null, tint = Danger) },
            title = { Text("¿Deshabilitar ${app.name}?") },
            text = {
                Text("Dejará de funcionar y desaparecerá del lanzador. " +
                    "Es reversible desde aquí mismo. " +
                    "Si algo falla, vuelve a habilitarla.")
            },
            confirmButton = {
                TextButton(onClick = {
                    run("Deshabilitar ${app.name}",
                        "pm disable-user --user 0 ${app.pkg}")
                    confirmDisable = null
                }) { Text("Deshabilitar", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisable = null }) { Text("Cancelar") }
            }
        )
    }
    warning?.let {
        AlertDialog(
            containerColor = Surface,
            onDismissRequest = { warning = null },
            title = { Text("App protegida") },
            text = { Text(it) },
            confirmButton = {
                TextButton(onClick = { warning = null }) { Text("Entendido") }
            }
        )
    }
}

private data class ToolState(
    val id: String, val title: String, val icon: ImageVector,
    var status: String = "Sin escanear",
    var items: List<Cleaner.Item> = emptyList(),
    var scanned: Boolean = false
)

@Composable
private fun CleanerScreen(shizuku: ShizukuState, onBusyChange: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ready = shizuku == ShizukuState.READY
    var tools by remember {
        mutableStateOf(listOf(
            ToolState("corpse", "Restos de apps", Icons.Filled.DeleteSweep),
            ToolState("system", "Basura del sistema", Icons.Filled.CleaningServices),
            ToolState("cache", "Cachés de apps", Icons.Filled.Apps),
            ToolState("dup", "Duplicados", Icons.Filled.ContentCopy),
            ToolState("swiper", "Archivos grandes", Icons.Filled.Swipe),
            ToolState("photos", "Fotos pesadas", Icons.Filled.PhotoLibrary),
            ToolState("analyzer", "Analizador", Icons.Filled.PieChart),
            ToolState("extended", "Basura extendida", Icons.Filled.FilterAlt),
            ToolState("empty", "Carpetas vacías", Icons.Filled.FolderOff)
        ))
    }
    var busyTool by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(busyTool) { onBusyChange(busyTool != null) }
    DisposableEffect(Unit) { onDispose { onBusyChange(false) } }
    var progressText by remember { mutableStateOf("") }
    var progressFraction by remember { mutableStateOf(0f) }
    var detailTool by remember { mutableStateOf<ToolState?>(null) }
    var confirmTool by remember { mutableStateOf<ToolState?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var extended by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var scanJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun update(id: String, block: (ToolState) -> ToolState) {
        tools = tools.map { if (it.id == id) block(it) else it }
    }

    suspend fun scanOne(tool: ToolState, step: Int, total: Int) {
        while (paused) {
            progressText = "Pausado. Toca play para continuar."
            delay(300)
        }
        busyTool = tool.id
        progressFraction = step.toFloat() / total
        val steps: List<Pair<String, suspend () -> List<Cleaner.Item>>> = when (tool.id) {
            "corpse" -> listOf(
                "Listando carpetas en Android/data y obb…" to { Cleaner.corpseFinder(context) })
            "system" -> listOf(
                "Buscando logs, temporales y miniaturas…" to { Cleaner.systemCleaner() })
            "cache" -> listOf(
                "Midiendo caché de cada app…" to { Cleaner.appCaches() })
            "dup" -> listOf(
                "Calculando MD5 en Download y DCIM…" to { Cleaner.deduplicator() })
            "swiper" -> listOf(
                "Buscando archivos de más de 5 MB…" to { Cleaner.largeFiles() })
            "photos" -> listOf(
                "Buscando fotos de más de 1 MB…" to { Cleaner.images() })
            else -> listOf(
                "Midiendo carpetas principales…" to { Cleaner.analyzer() })
        }
        for ((text, block) in steps) {
            progressText = "${tool.title}: $text"
            update(tool.id) { it.copy(status = text) }
            val found = block()
            val kb = found.sumOf { it.sizeKb }
            update(tool.id) {
                it.copy(items = found, scanned = true,
                    status = if (found.isEmpty()) "Nada encontrado"
                    else "${found.size} · ${Cleaner.formatKb(kb)}")
            }
            progressText = "${tool.title}: ${found.size} elementos, " +
                "${Cleaner.formatKb(kb)}"
        }
        progressFraction = (step + 1).toFloat() / total
        busyTool = null
    }

    val totalKb = tools.filter { it.id != "analyzer" }.sumOf { t -> t.items.sumOf { it.sizeKb } }
    val totalItems = tools.filter { it.id != "analyzer" }.sumOf { it.items.size }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Limpieza", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    color = TextMain, modifier = Modifier.weight(1f))
                Text(
                    if (totalItems > 0)
                        "${Cleaner.formatKb(totalKb)} liberables"
                    else if (ready) "Sin escanear"
                    else "Shizuku no activo",
                    color = if (totalItems > 0) Accent else TextDim,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Análisis extendido", color = TextDim, fontSize = 13.sp,
                    modifier = Modifier.weight(1f))
                Switch(extended, { extended = it }, enabled = busyTool == null)
            }
            Spacer(Modifier.height(4.dp))
            if (busyTool != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp),
                        color = Accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(progressText, color = TextDim, fontSize = 13.sp,
                        maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progressFraction },
                    color = Accent, trackColor = Surface2,
                    modifier = Modifier.fillMaxWidth().height(4.dp))

                Spacer(Modifier.height(12.dp))
            }
            result?.let {
                Text(it, color = Accent, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                items(tools.filter {
                    extended || (it.id != "extended" && it.id != "empty")
                }, key = { it.id }) { tool ->
                    Card(colors = CardDefaults.cardColors(containerColor = Surface),
                        shape = RoundedCornerShape(16.dp)) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(tool.icon, null, tint = TextDim,
                                modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tool.title, color = TextMain,
                                    fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                                    maxLines = 1, softWrap = false)
                                Text(tool.status, color = TextDim, fontSize = 12.sp,
                                    maxLines = 1, softWrap = false)
                            }
                            if (busyTool == tool.id) {
                                CircularProgressIndicator(Modifier.size(20.dp),
                                    color = Accent, strokeWidth = 2.dp)
                            } else {
                                if (tool.scanned && tool.items.isNotEmpty()) {
                                    IconButton(onClick = { detailTool = tool }) {
                                        Icon(Icons.Filled.Visibility, "Ver",
                                            tint = TextDim)
                                    }
                                    if (tool.id != "analyzer") {
                                        IconButton(
                                            onClick = { confirmTool = tool },
                                            enabled = ready
                                        ) {
                                            Icon(Icons.Filled.Delete, "Borrar",
                                                tint = Danger)
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { scope.launch { scanOne(tool, 0, 1) } },
                                    enabled = ready && busyTool == null
                                ) {
                                    Icon(Icons.Filled.Search, "Escanear",
                                        tint = if (ready) Accent else TextDim)
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                if (busyTool != null) {
                    paused = !paused
                } else if (ready) {
                    paused = false
                    scanJob = scope.launch {
                        val targets = tools.filter {
                            it.id != "analyzer" &&
                            (extended || (it.id != "extended" && it.id != "empty"))
                        }
                        targets.forEachIndexed { i, tool ->
                            scanOne(tool, i, targets.size)
                        }
                        progressText = ""
                        result = "Escaneo completo terminado"
                    }
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 20.dp),
            containerColor = if (ready) Accent else Surface2,
            contentColor = Color.White,
            shape = RoundedCornerShape(28.dp)
        ) {
            Icon(
                when {
                    busyTool == null -> Icons.Filled.Bolt
                    paused -> Icons.Filled.PlayArrow
                    else -> Icons.Filled.Pause
                },
                when {
                    busyTool == null -> "Lanzar todo"
                    paused -> "Continuar"
                    else -> "Pausar"
                }
            )
        }
    }

    detailTool?.let { tool ->
        if (tool.id == "swiper" || tool.id == "photos") {
            MediaDetailDialog(tool.title) { detailTool = null }
        } else AlertDialog(
            onDismissRequest = { detailTool = null },
            title = { Text(tool.title) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(tool.items, key = { it.path }) { item ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(item.label, color = TextMain, fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold)
                                Text(item.path, color = TextDim, fontSize = 11.sp)
                            }
                            Text(Cleaner.formatKb(item.sizeKb), color = Accent,
                                fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailTool = null }) { Text("Cerrar") }
            }
        )
    }

    confirmTool?.let { tool ->
        AlertDialog(
            containerColor = Surface,
            onDismissRequest = { confirmTool = null },
            title = { Text("Borrar ${tool.title}") },
            text = { Text("Se borrarán ${tool.items.size} elementos " +
                "(${Cleaner.formatKb(tool.items.sumOf { it.sizeKb })}). " +
                "Esto no se puede deshacer.") },
            confirmButton = {
                TextButton(onClick = {
                    val target = tool
                    confirmTool = null
                    scope.launch {
                        busyTool = target.id
                        progressText = "Borrando ${target.title}…"
                        result = Cleaner.delete(target.items)
                        update(target.id) {
                            it.copy(items = emptyList(), status = "Limpio")
                        }
                        busyTool = null
                        progressText = ""
                    }
                }) { Text("Borrar", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmTool = null }) { Text("Cancelar") }
            }
        )
    }
}


@Composable
private fun MediaDetailDialog(title: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var media by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var message by remember { mutableStateOf<String?>(null) }
    val requestMedia = rememberMediaPermission {
        scope.launch {
            media = withContext(Dispatchers.IO) { largeMedia(context) }
        }
    }
    LaunchedEffect(Unit) { requestMedia() }
    AlertDialog(
        containerColor = Surface,
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column {
                if (media.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(3) { SkeletonCard() }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Sin archivos grandes o falta permiso de fotos/video.",
                        color = TextDim)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { requestMedia() }) {
                        Text("Dar permiso de fotos y video")
                    }
                    Spacer(Modifier.height(8.dp))
                }
                message?.let { Text(it, color = Accent) }
                LazyColumn(Modifier.heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(media, key = { it.id }) { item ->
                        val thumb = remember(item.id) {
                            try {
                                context.contentResolver.loadThumbnail(
                                    item.uri, android.util.Size(160, 160), null
                                ).asImageBitmap()
                            } catch (_: Exception) { null }
                        }
                        Card(colors = CardDefaults.cardColors(containerColor = Surface),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                                        .background(Surface2),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (thumb != null) {
                                        Image(thumb, null, Modifier.fillMaxSize())
                                    }
                                    if (item.isVideo) {
                                        Icon(Icons.Filled.PlayCircle, null,
                                            tint = Color.White)
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(item.name, color = TextMain, fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1, softWrap = false)
                                    Text(Cleaner.formatKb(item.sizeKb) +
                                        if (item.isVideo) " · video" else " · imagen",
                                        color = TextDim, fontSize = 12.sp)
                                }
                                IconButton(onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(item.uri,
                                            if (item.isVideo) "video/*" else "image/*")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(intent)
                                }) {
                                    Icon(Icons.Filled.OpenInNew, "Abrir", tint = Accent)
                                }
                                Checkbox(
                                    checked = item.id in selected,
                                    onCheckedChange = { checked ->
                                        selected = if (checked) selected + item.id
                                        else selected - item.id
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty(),
                onClick = {
                    scope.launch {
                        val toDelete = media.filter { it.id in selected }
                        var deleted = 0
                        withContext(Dispatchers.IO) {
                            toDelete.forEach { item ->
                                try {
                                    if (context.contentResolver.delete(
                                            item.uri, null, null) > 0) deleted++
                                } catch (_: Exception) { }
                            }
                        }
                        media = media.filter { it.id !in selected }
                        selected = emptySet()
                        message = "Borrados $deleted archivos"
                    }
                }
            ) { Text("Borrar marcados (${selected.size})", color = Danger) }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text("Cerrar") }
        }
    )
}

@Composable
private fun SystemScreen(stats: Stats?, shizuku: ShizukuState) {
    val context = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Sistema", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Spacer(Modifier.height(8.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Surface),
                shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoRow("Dispositivo", "${Build.MANUFACTURER} ${Build.MODEL}")
                    InfoRow("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                    InfoRow("Shizuku", shizuku.name)
                    stats?.let {
                        InfoRow("Paquetes", "${it.packages} (${it.disabled} deshabilitados)")
                        InfoRow("RAM", "%.1f / %.1f GB".format(it.ramUsedGb, it.ramTotalGb))
                        InfoRow("Almacenamiento", "%.0f / %.0f GB".format(it.storageUsedGb, it.storageTotalGb))
                    }
                }
            }
        }
        item { ActionRow(Icons.Filled.Settings, "Ajustes de Android",
            "Abrir los ajustes del sistema", true, button = "Abrir") {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        } }
        item { ActionRow(Icons.Filled.Storage, "Almacenamiento",
            "Revisar qué ocupa espacio", true, button = "Abrir") {
            context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
        } }
        item { ActionRow(Icons.Filled.Shield, "Abrir Shizuku",
            "Arrancar o revisar el servicio", true, button = "Abrir") {
            val intent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (intent != null) context.startActivity(intent)
            else context.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse("https://shizuku.rikka.app/")))
        } }
        item {
            val prefs = remember {
                context.getSharedPreferences("darkopt", Context.MODE_PRIVATE)
            }
            var scheduled by remember {
                mutableStateOf(prefs.getBoolean("scheduler", false))
            }
            Card(colors = CardDefaults.cardColors(containerColor = Surface),
                shape = RoundedCornerShape(18.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Schedule, null, tint = Accent)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Limpieza programada", color = TextMain,
                            fontWeight = FontWeight.SemiBold)
                        Text("Caché y segundo plano cada 24 h vía Shizuku",
                            color = TextDim, fontSize = 13.sp)
                    }
                    Switch(scheduled, { on ->
                        scheduled = on
                        prefs.edit().putBoolean("scheduler", on).apply()
                        val wm = androidx.work.WorkManager.getInstance(context)
                        if (on) {
                            wm.enqueueUniquePeriodicWork(
                                "darkopt-clean",
                                androidx.work.ExistingPeriodicWorkPolicy.UPDATE,
                                androidx.work.PeriodicWorkRequestBuilder<CleanWorker>(
                                    24, java.util.concurrent.TimeUnit.HOURS
                                ).build()
                            )
                        } else {
                            wm.cancelUniqueWork("darkopt-clean")
                        }
                    })
                }
            }
        }
        item {
            Text("Dark OPT trabaja con o sin Shizuku: sin él lee el estado y abre ajustes; " +
                "con él aplica la optimización completa sin root.",
                color = TextDim, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, color = TextDim, modifier = Modifier.weight(1f))
        Text(value, color = TextMain, fontWeight = FontWeight.SemiBold)
    }
}
