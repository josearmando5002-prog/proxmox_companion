package com.example.proxmox_companion

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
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
import com.example.proxmox_companion.ui.theme.Proxmox_companionTheme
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
            Proxmox_companionTheme {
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
        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
            when (currentDestination) {
                AppDestinations.DASHBOARD -> DashboardScreen(
                    serverAddress = fullBaseUrl,
                    nodes = nodes,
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
fun DashboardScreen(
    serverAddress: String,
    nodes: List<ProxmoxNodeMetric>,
    isLoading: Boolean,
    errorMessage: String,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Dashboard Geral",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            Button(onClick = onRefresh, enabled = !isLoading) {
                Text("Atualizar", maxLines = 1, softWrap = false)
            }
        }

        Text(
            text = if (serverAddress.isBlank()) {
                "Servidor não configurado — vai a Definições"
            } else {
                "Servidor: $serverAddress"
            },
            style = MaterialTheme.typography.bodyMedium
        )

        if (isLoading) {
            CircularProgressIndicator()
        }

        if (errorMessage.isNotBlank()) {
            Text(
                text = errorMessage,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(nodes, key = { it.name }) { node ->
                val memRatio = if (node.memMaxGb > 0.0) {
                    (node.memUsedGb / node.memMaxGb).toFloat().coerceIn(0f, 1f)
                } else {
                    0f
                }
                val cpuRatio = (node.cpuPercent / 100f).coerceIn(0f, 1f)
                val diskRatio = (node.diskPercent / 100f).coerceIn(0f, 1f)

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Node: ${node.name}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = node.status.uppercase(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (node.status.equals("online", ignoreCase = true)) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }

                        Text(
                            text = "CPU: ${node.cpuPercent}%",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        LinearProgressIndicator(
                            progress = { cpuRatio },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = "RAM: ${formatOneDecimal(node.memUsedGb)} / ${formatOneDecimal(node.memMaxGb)} GB",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        LinearProgressIndicator(
                            progress = { memRatio },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text(
                            text = "Disco: ${node.diskPercent}% • Uptime: ${formatUptime(node.uptimeSeconds)}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        LinearProgressIndicator(
                            progress = { diskRatio },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun InstancesScreen(
    instances: List<ProxmoxInstanceMetric>,
    isLoading: Boolean,
    errorMessage: String,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    var filterType by rememberSaveable { mutableStateOf("ALL") } // "ALL", "qemu", "lxc"
    var selectedInstance by remember { mutableStateOf<ProxmoxInstanceMetric?>(null) }

    val filtered = remember(instances, filterType) {
        when (filterType) {
            "qemu" -> instances.filter { it.type == "qemu" }
            "lxc" -> instances.filter { it.type == "lxc" }
            else -> instances
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "VMs e Contentores",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            Button(onClick = onRefresh, enabled = !isLoading) {
                Text("Atualizar", maxLines = 1, softWrap = false)
            }
        }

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
            CircularProgressIndicator()
        }

        if (errorMessage.isNotBlank()) {
            Text(
                text = errorMessage,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filtered, key = { it.id }) { inst ->
                val isRunning = inst.status.equals("running", ignoreCase = true)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { selectedInstance = inst }
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${inst.type.uppercase()} ${inst.vmid} — ${inst.label}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )
                            Text(
                                text = inst.status,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isRunning) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Text(
                            text = "Node: ${inst.node} • CPU: ${inst.cpuPercent}% • RAM: ${inst.memUsedMb} / ${inst.memMaxMb} MB",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Toque para ver detalhes",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                Text(text = "${current.type.uppercase()} ${current.vmid} — ${current.label}")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = "Estado: ${current.status}")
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Definições do Servidor",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        OutlinedTextField(
            value = baseUrl,
            onValueChange = onBaseUrlChange,
            label = { Text("URL HTTPS (ex.: https://pve.joseafmendonca.pt)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = serverPort,
            onValueChange = onServerPortChange,
            label = { Text("Porta (vazio ou 443 para HTTPS padrão)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = username,
            onValueChange = onUsernameChange,
            label = { Text("Utilizador Proxmox (ex.: root@pam)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = apiToken,
            onValueChange = onApiTokenChange,
            label = { Text("API Token (user@realm!tokenid=secret)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )

        HorizontalDivider()

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Checkbox(
                checked = autoRefresh,
                onCheckedChange = onAutoRefreshChange
            )
            Text(text = "Atualização automática a cada 15 segundos")
        }

        Button(
            onClick = {
                onSave()
                statusMessage = "Definições guardadas no dispositivo"
            }
        ) {
            Text("Guardar Definições")
        }

        if (statusMessage.isNotBlank()) {
            Text(text = statusMessage, style = MaterialTheme.typography.bodySmall)
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Preview(showBackground = true)
@Composable
fun AppPreview() {
    Proxmox_companionTheme {
        Proxmox_companionApp()
    }
}
