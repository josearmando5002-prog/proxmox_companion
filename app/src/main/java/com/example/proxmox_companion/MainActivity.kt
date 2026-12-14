package com.example.proxmox_companion

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

// Paleta inspirada no Proxmox VE (laranja técnico + tons ardósia)
private val ProxmoxOrange = Color(0xFFE57000)
private val ProxmoxOrangeLight = Color(0xFFFFB784)
private val StatusGreen = Color(0xFF1E8E3E)
private val StatusGreenBg = Color(0x1F1E8E3E)
private val StatusRed = Color(0xFFD93025)
private val StatusRedBg = Color(0x1FD93025)
private val StatusAmber = Color(0xFFE37400)

private val AppDarkColors = darkColorScheme(
    primary = ProxmoxOrangeLight,
    onPrimary = Color(0xFF4D2600),
    primaryContainer = Color(0xFF6E3900),
    onPrimaryContainer = Color(0xFFFFDCC5),
    background = Color(0xFF101318),
    surface = Color(0xFF161B22),
    surfaceContainerLow = Color(0xFF1C222B),
    surfaceContainer = Color(0xFF212832)
)

private val AppLightColors = lightColorScheme(
    primary = ProxmoxOrange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDCC5),
    onPrimaryContainer = Color(0xFF301400),
    background = Color(0xFFF6F7F9),
    surface = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F2F5),
    surfaceContainer = Color(0xFFE9ECF0)
)

@Composable
private fun AppModernTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) AppDarkColors else AppLightColors,
        content = content
    )
}

data class ProxmoxNodeMetric(
    val name: String,
    val status: String,
    val cpuPercent: Int,
    val memUsedGb: Double,
    val memMaxGb: Double,
    val diskPercent: Int,
    val uptimeSeconds: Long
)

data class ProxmoxInstanceMetric(
    val id: String,
    val vmid: String,
    val label: String,
    val type: String, // "qemu" ou "lxc"
    val node: String,
    val status: String,
    val cpuPercent: Int,
    val memUsedMb: Long,
    val memMaxMb: Long
)

private const val PREFS_NAME = "proxmox_companion_prefs"
private const val KEY_BASE_URL = "base_url"
private const val KEY_PORT = "server_port"
private const val KEY_USERNAME = "username"
private const val KEY_API_TOKEN = "api_token"
private const val KEY_AUTO_REFRESH = "auto_refresh"

private data class SavedServerSettings(
    val baseUrl: String,
    val port: String,
    val username: String,
    val apiToken: String,
    val autoRefresh: Boolean
)

private fun saveServerConfig(
    context: Context,
    settings: SavedServerSettings
) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
        putString(KEY_BASE_URL, settings.baseUrl.trim())
        putString(KEY_PORT, settings.port.trim())
        putString(KEY_USERNAME, settings.username.trim())
        putString(KEY_API_TOKEN, settings.apiToken.trim())
        putBoolean(KEY_AUTO_REFRESH, settings.autoRefresh)
    }
}

private fun loadServerConfig(context: Context): SavedServerSettings {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return SavedServerSettings(
        baseUrl = prefs.getString(KEY_BASE_URL, "https://pve.joseafmendonca.pt")
            ?: "https://pve.joseafmendonca.pt",
        port = prefs.getString(KEY_PORT, "") ?: "",
        username = prefs.getString(KEY_USERNAME, "") ?: "",
        apiToken = prefs.getString(KEY_API_TOKEN, "") ?: "",
        autoRefresh = prefs.getBoolean(KEY_AUTO_REFRESH, false)
    )
}

private fun buildProxmoxBaseUrl(baseUrl: String, port: String): String {
    val trimmedUrl = baseUrl.trim().removeSuffix("/")
    val trimmedPort = port.trim()
    if (trimmedUrl.isBlank()) return ""
    if (trimmedPort.isBlank() || trimmedPort == "443") return trimmedUrl
    return "$trimmedUrl:$trimmedPort"
}

private fun formatOneDecimal(value: Double): String {
    val tenths = (value * 10.0).roundToInt()
    val whole = tenths / 10
    val frac = kotlin.math.abs(tenths % 10)
    return "$whole.$frac"
}

private fun formatUptime(seconds: Long): String {
    if (seconds <= 0L) return "--"
    val days = seconds / 86_400
    val hours = (seconds % 86_400) / 3_600
    val mins = (seconds % 3_600) / 60
    return "${days}d ${hours}h ${mins}m"
}

private fun httpGetJson(urlString: String, apiToken: String): JSONObject {
    val endpoint = URL(urlString)
    val connection = (endpoint.openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("Accept", "application/json")
        if (apiToken.isNotBlank()) {
            setRequestProperty("Authorization", "PVEAPIToken=$apiToken")
        }
    }

    val code = connection.responseCode
    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
    val responseText = stream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } } ?: ""
    connection.disconnect()

    if (code !in 200..299) {
        throw Exception("HTTP $code em $urlString: $responseText")
    }
    return JSONObject(responseText)
}

private suspend fun fetchProxmoxClusterData(
    fullBaseUrl: String,
    apiToken: String
): Result<Pair<List<ProxmoxNodeMetric>, List<ProxmoxInstanceMetric>>> =
    withContext(Dispatchers.IO) {
        try {
            val cleanBase = fullBaseUrl.trim().removeSuffix("/")
            val resourcesRoot = httpGetJson("$cleanBase/api2/json/cluster/resources", apiToken)
            val dataArray: JSONArray = resourcesRoot.optJSONArray("data") ?: JSONArray()

            val nodes = mutableListOf<ProxmoxNodeMetric>()
            val instances = mutableListOf<ProxmoxInstanceMetric>()

            for (i in 0 until dataArray.length()) {
                val item = dataArray.getJSONObject(i)
                when (item.optString("type")) {
                    "node" -> {
                        val nodeName = item.optString("node", "node")
                        val fallbackStatus = item.optString("status", "unknown")
                        val fallbackCpu = (item.optDouble("cpu", 0.0) * 100).toInt()
                        val fallbackMemUsed = item.optLong("mem", 0L) / (1024.0 * 1024.0 * 1024.0)
                        val fallbackMemMax = item.optLong("maxmem", 0L) / (1024.0 * 1024.0 * 1024.0)
                        val fallbackDiskMax = item.optLong("maxdisk", 0L)
                        val fallbackDiskUsed = item.optLong("disk", 0L)
                        val fallbackDiskPct =
                            if (fallbackDiskMax > 0L) ((fallbackDiskUsed * 100) / fallbackDiskMax).toInt() else 0
                        val fallbackUptime = item.optLong("uptime", 0L)

                        var addedFromStatus = false
                        try {
                            val statusRoot = httpGetJson(
                                "$cleanBase/api2/json/nodes/$nodeName/status",
                                apiToken
                            )
                            val st = statusRoot.optJSONObject("data")
                            if (st != null) {
                                val cpuPct = (st.optDouble("cpu", 0.0) * 100).toInt()
                                val memObj = st.optJSONObject("memory")
                                val memUsed = (memObj?.optLong("used", 0L) ?: 0L) / (1024.0 * 1024.0 * 1024.0)
                                val memMax = (memObj?.optLong("total", 0L) ?: 0L) / (1024.0 * 1024.0 * 1024.0)

                                val rootfsObj = st.optJSONObject("rootfs")
                                val diskUsed = rootfsObj?.optLong("used", 0L) ?: 0L
                                val diskTotal = rootfsObj?.optLong("total", 0L) ?: 0L
                                val diskPct =
                                    if (diskTotal > 0L) ((diskUsed * 100) / diskTotal).toInt() else fallbackDiskPct

                                val uptime = st.optLong("uptime", fallbackUptime)
                                val statusText = if (uptime > 0L) "online" else fallbackStatus

                                nodes.add(
                                    ProxmoxNodeMetric(
                                        name = nodeName,
                                        status = statusText,
                                        cpuPercent = cpuPct,
                                        memUsedGb = memUsed,
                                        memMaxGb = memMax,
                                        diskPercent = diskPct,
                                        uptimeSeconds = uptime
                                    )
                                )
                                addedFromStatus = true
                            }
                        } catch (_: Exception) {
                            // Mantém valores base se /status não responder
                        }

                        if (!addedFromStatus) {
                            nodes.add(
                                ProxmoxNodeMetric(
                                    name = nodeName,
                                    status = fallbackStatus,
                                    cpuPercent = fallbackCpu,
                                    memUsedGb = fallbackMemUsed,
                                    memMaxGb = fallbackMemMax,
                                    diskPercent = fallbackDiskPct,
                                    uptimeSeconds = fallbackUptime
                                )
                            )
                        }
                    }

                    "qemu", "lxc" -> {
                        val instType = item.optString("type")
                        val vmid = item.optString("vmid", "")
                        val labelName = item.optString("name", "ID $vmid")
                        val cpu = (item.optDouble("cpu", 0.0) * 100).toInt()
                        val memUsedMb = item.optLong("mem", 0L) / (1024L * 1024L)
                        val memMaxMb = item.optLong("maxmem", 0L) / (1024L * 1024L)

                        instances.add(
                            ProxmoxInstanceMetric(
                                id = item.optString("id", "$instType/$vmid"),
                                vmid = vmid,
                                label = labelName,
                                type = instType,
                                node = item.optString("node", "-"),
                                status = item.optString("status", "unknown"),
                                cpuPercent = cpu,
                                memUsedMb = memUsedMb,
                                memMaxMb = memMaxMb
                            )
                        )
                    }
                }
            }

            Result.success(Pair(nodes, instances))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppModernTheme {
                Proxmox_companionApp()
            }
        }
    }
}

@PreviewScreenSizes
@Composable
fun Proxmox_companionApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val initial = remember { loadServerConfig(context) }
    var currentDestination by rememberSaveable { mutableStateOf(AppDestinations.DASHBOARD) }
    var baseUrl by rememberSaveable { mutableStateOf(initial.baseUrl) }
    var serverPort by rememberSaveable { mutableStateOf(initial.port) }
    var username by rememberSaveable { mutableStateOf(initial.username) }
    var apiToken by rememberSaveable { mutableStateOf(initial.apiToken) }
    var autoRefresh by rememberSaveable { mutableStateOf(initial.autoRefresh) }

    var isLoading by rememberSaveable { mutableStateOf(false) }
    var errorMessage by rememberSaveable { mutableStateOf("") }
    val nodes = remember { mutableStateListOf<ProxmoxNodeMetric>() }
    val instances = remember { mutableStateListOf<ProxmoxInstanceMetric>() }

    val fullBaseUrl = buildProxmoxBaseUrl(baseUrl, serverPort)

    fun refreshMetrics() {
        if (fullBaseUrl.isBlank()) {
            errorMessage = "Configura o endereço do servidor em Definições."
            return
        }
        scope.launch {
            isLoading = true
            errorMessage = ""
            val result = fetchProxmoxClusterData(fullBaseUrl = fullBaseUrl, apiToken = apiToken)
            isLoading = false
            result.onSuccess { (fetchedNodes, fetchedInstances) ->
                nodes.clear()
                nodes.addAll(fetchedNodes)
                instances.clear()
                instances.addAll(fetchedInstances)
            }.onFailure { err ->
                errorMessage = err.message ?: "Erro ao comunicar com a API do Proxmox"
            }
        }
    }

    LaunchedEffect(fullBaseUrl, apiToken) {
        if (fullBaseUrl.isNotBlank()) {
            refreshMetrics()
        }
    }

    LaunchedEffect(autoRefresh, fullBaseUrl, apiToken) {
        while (autoRefresh && fullBaseUrl.isNotBlank()) {
            delay(15_000L)
            refreshMetrics()
        }
    }

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            AppDestinations.entries.forEach { destination ->
                item(
                    icon = {
                        Icon(
                            painterResource(destination.icon),
                            contentDescription = destination.label
                        )
                    },
                    label = { Text(destination.label) },
                    selected = destination == currentDestination,
                    onClick = { currentDestination = destination }
                )
            }
        }
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            when (currentDestination) {
                AppDestinations.DASHBOARD -> DashboardScreen(
                    serverAddress = fullBaseUrl,
                    nodes = nodes,
                    instances = instances,
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onRefresh = { refreshMetrics() },
                    modifier = Modifier.padding(innerPadding)
                )

                AppDestinations.INSTANCES -> InstancesScreen(
                    instances = instances,
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onRefresh = { refreshMetrics() },
                    modifier = Modifier.padding(innerPadding)
                )

                AppDestinations.SETTINGS -> SettingsScreen(
                    baseUrl = baseUrl,
                    onBaseUrlChange = { baseUrl = it },
                    serverPort = serverPort,
                    onServerPortChange = { serverPort = it },
                    username = username,
                    onUsernameChange = { username = it },
                    apiToken = apiToken,
                    onApiTokenChange = { apiToken = it },
                    autoRefresh = autoRefresh,
                    onAutoRefreshChange = { autoRefresh = it },
                    onSave = {
                        saveServerConfig(
                            context,
                            SavedServerSettings(
                                baseUrl = baseUrl,
                                port = serverPort,
                                username = username,
                                apiToken = apiToken,
                                autoRefresh = autoRefresh
                            )
                        )
                        refreshMetrics()
                    },
                    modifier = Modifier.padding(innerPadding)
                )
            }
        }
    }
}

enum class AppDestinations(
    val label: String,
    val icon: Int,
) {
    DASHBOARD("Dashboard", R.drawable.ic_home),
    INSTANCES("VMs / CTs", R.drawable.ic_favorite),
    SETTINGS("Definições", R.drawable.ic_account_box),
}

@Composable
private fun StatusPill(status: String) {
    val isActive = status.equals("online", ignoreCase = true) ||
            status.equals("running", ignoreCase = true)
    val fg = if (isActive) StatusGreen else StatusRed
    val bg = if (isActive) StatusGreenBg else StatusRedBg

    Surface(
        shape = RoundedCornerShape(50),
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(fg)
            )
            Text(
                text = status.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = fg
            )
        }
    }
}

@Composable
private fun UsageProgressBar(
    label: String,
    valueText: String,
    progress: Float
) {
    val clamped = progress.coerceIn(0f, 1f)
    val barColor = when {
        clamped >= 0.85f -> StatusRed
        clamped >= 0.65f -> StatusAmber
        else -> MaterialTheme.colorScheme.primary
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        LinearProgressIndicator(
            progress = { clamped },
            color = barColor,
            trackColor = barColor.copy(alpha = 0.16f),
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50))
        )
    }
}

@Composable
private fun ErrorBanner(message: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = StatusRedBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            color = StatusRed,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    serverAddress: String,
    nodes: List<ProxmoxNodeMetric>,
    instances: List<ProxmoxInstanceMetric>,
    isLoading: Boolean,
    errorMessage: String,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val runningCount = instances.count { it.status.equals("running", ignoreCase = true) }
    val stoppedCount = instances.size - runningCount

    Column(
        modifier = modifier.fillMaxSize()
    ) {
        CenterAlignedTopAppBar(
            title = {
                Text(
                    text = "Proxmox VE",
                    fontWeight = FontWeight.Bold
                )
            },
            actions = {
                FilledTonalButton(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier.padding(end = 12.dp)
                ) {
                    Text("Atualizar", maxLines = 1, softWrap = false)
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Cartão resumo do cluster
            item {
                ElevatedCard(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Estado do Servidor",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                        Text(
                            text = if (serverAddress.isBlank()) {
                                "Servidor não configurado"
                            } else {
                                serverAddress.removePrefix("https://").removePrefix("http://")
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = "Nodes: ${nodes.size}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Ativas: $runningCount",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Paradas: $stoppedCount",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            if (isLoading) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            if (errorMessage.isNotBlank()) {
                item {
                    ErrorBanner(errorMessage)
                }
            }

            items(nodes, key = { it.name }) { node ->
                val memRatio = if (node.memMaxGb > 0.0) {
                    (node.memUsedGb / node.memMaxGb).toFloat()
                } else {
                    0f
                }

                ElevatedCard(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Node ${node.name}",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Uptime: ${formatUptime(node.uptimeSeconds)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill(status = node.status)
                        }

                        HorizontalDivider()

                        UsageProgressBar(
                            label = "Processador (CPU)",
                            valueText = "${node.cpuPercent}%",
                            progress = node.cpuPercent / 100f
                        )

                        UsageProgressBar(
                            label = "Memória RAM",
                            valueText = "${formatOneDecimal(node.memUsedGb)} / ${formatOneDecimal(node.memMaxGb)} GB",
                            progress = memRatio
                        )

                        UsageProgressBar(
                            label = "Armazenamento (RootFS)",
                            valueText = "${node.diskPercent}%",
                            progress = node.diskPercent / 100f
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstancesScreen(
    instances: List<ProxmoxInstanceMetric>,
    isLoading: Boolean,
    errorMessage: String,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    var filterType by rememberSaveable { mutableStateOf("ALL") }
    var selectedInstance by remember { mutableStateOf<ProxmoxInstanceMetric?>(null) }

    val filtered = remember(instances, filterType) {
        when (filterType) {
            "qemu" -> instances.filter { it.type == "qemu" }
            "lxc" -> instances.filter { it.type == "lxc" }
            else -> instances
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        CenterAlignedTopAppBar(
            title = {
                Text(
                    text = "VMs e Contentores",
                    fontWeight = FontWeight.Bold
                )
            },
            actions = {
                FilledTonalButton(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier.padding(end = 12.dp)
                ) {
                    Text("Atualizar", maxLines = 1, softWrap = false)
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = filterType == "ALL",
                    onClick = { filterType = "ALL" },
                    label = { Text("Todos (${instances.size})") }
                )
                FilterChip(
                    selected = filterType == "qemu",
                    onClick = { filterType = "qemu" },
                    label = { Text("VMs (${instances.count { it.type == "qemu" }})") }
                )
                FilterChip(
                    selected = filterType == "lxc",
                    onClick = { filterType = "lxc" },
                    label = { Text("LXC (${instances.count { it.type == "lxc" }})") }
                )
            }

            if (isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            if (errorMessage.isNotBlank()) {
                ErrorBanner(errorMessage)
            }

            LazyColumn(
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { inst ->
                    val ramRatio = if (inst.memMaxMb > 0L) {
                        inst.memUsedMb.toFloat() / inst.memMaxMb.toFloat()
                    } else {
                        0f
                    }
                    val badgeBg = if (inst.type == "qemu") {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    }
                    val badgeFg = if (inst.type == "qemu") {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    }

                    OutlinedCard(
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedInstance = inst }
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = badgeBg
                                    ) {
                                        Text(
                                            text = "${inst.type.uppercase()} ${inst.vmid}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeFg,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = inst.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusPill(status = inst.status)
                            }

                            Text(
                                text = "Node: ${inst.node} • CPU: ${inst.cpuPercent}% • RAM: ${inst.memUsedMb} / ${inst.memMaxMb} MB",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            LinearProgressIndicator(
                                progress = { ramRatio.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(50))
                            )
                        }
                    }
                }
            }
        }
    }

    val current = selectedInstance
    if (current != null) {
        val ramPct = if (current.memMaxMb > 0L) {
            ((current.memUsedMb * 100) / current.memMaxMb).toInt()
        } else {
            0
        }
        AlertDialog(
            onDismissRequest = { selectedInstance = null },
            title = {
                Text(
                    text = "${current.type.uppercase()} ${current.vmid} — ${current.label}",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(status = current.status)
                    HorizontalDivider()
                    Text(text = "Tipo: ${if (current.type == "qemu") "Máquina Virtual (KVM/QEMU)" else "Contentor (LXC/CT)"}")
                    Text(text = "Node: ${current.node}")
                    Text(text = "Consumo CPU: ${current.cpuPercent}%")
                    Text(text = "Memória RAM: ${current.memUsedMb} / ${current.memMaxMb} MB ($ramPct%)")
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedInstance = null }) {
                    Text("Fechar")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    serverPort: String,
    onServerPortChange: (String) -> Unit,
    username: String,
    onUsernameChange: (String) -> Unit,
    apiToken: String,
    onApiTokenChange: (String) -> Unit,
    autoRefresh: Boolean,
    onAutoRefreshChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    var statusMessage by rememberSaveable { mutableStateOf("") }

    Column(modifier = modifier.fillMaxSize()) {
        CenterAlignedTopAppBar(
            title = {
                Text(
                    text = "Definições do Servidor",
                    fontWeight = FontWeight.Bold
                )
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Ligação & Autenticação",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = onBaseUrlChange,
                        label = { Text("URL HTTPS") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = serverPort,
                        onValueChange = onServerPortChange,
                        label = { Text("Porta (vazio ou 443)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = onUsernameChange,
                        label = { Text("Utilizador (ex.: root@pam)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiToken,
                        onValueChange = onApiTokenChange,
                        label = { Text("API Token (user@realm!tokenid=secret)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "Atualização Automática",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Atualiza métricas a cada 15 segundos",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoRefresh,
                        onCheckedChange = onAutoRefreshChange
                    )
                }
            }

            Button(
                onClick = {
                    onSave()
                    statusMessage = "Definições guardadas com sucesso"
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text("Guardar Definições", fontWeight = FontWeight.Bold)
            }

            if (statusMessage.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StatusGreenBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = statusMessage,
                        color = StatusGreen,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun AppPreview() {
    AppModernTheme {
        Proxmox_companionApp()
    }
}