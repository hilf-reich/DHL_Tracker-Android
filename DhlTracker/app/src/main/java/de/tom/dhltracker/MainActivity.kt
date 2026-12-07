package de.tom.dhltracker

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.activity.result.contract.ActivityResultContracts
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= 33) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val request = PeriodicWorkRequestBuilder<TrackWorker>(1, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .build()
        WorkManager.getInstance(this)
            .enqueueUniquePeriodicWork("track", ExistingPeriodicWorkPolicy.KEEP, request)

        setContent { App(Store(this)) }
    }
}

sealed interface UiState {
    data object Loading : UiState
    data class Ok(val r: TrackResult) : UiState
    data class Err(val msg: String) : UiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(store: Store) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors) {
        val scope = rememberCoroutineScope()
        val items = remember { mutableStateListOf<Shipment>().apply { addAll(store.loadShipments()) } }
        val states = remember { mutableStateMapOf<String, UiState>() }
        var apiKey by remember { mutableStateOf(store.loadKey()) }
        var showKey by remember { mutableStateOf(apiKey.isBlank()) }
        var name by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }

        fun refresh(s: Shipment) {
            if (apiKey.isBlank()) {
                states[s.code] = UiState.Err("Bitte zuerst den API-Key eintragen")
                return
            }
            states[s.code] = UiState.Loading
            scope.launch {
                val r = withContext(Dispatchers.IO) { DhlApi.track(s.code, apiKey) }
                r.onSuccess {
                    store.saveStatus(s.code, it.status)
                    if (it.delivered) store.markDone(s.code)
                }
                states[s.code] = r.fold(
                    { UiState.Ok(it) },
                    { UiState.Err(it.message ?: "Unbekannter Fehler") }
                )
            }
        }

        fun refreshAll() = items.forEach { refresh(it) }

        LaunchedEffect(Unit) { if (apiKey.isNotBlank()) refreshAll() }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Paket-Tracker") },
                    actions = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(Icons.Default.Settings, contentDescription = "API-Key")
                        }
                        IconButton(onClick = { refreshAll() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Alle aktualisieren")
                        }
                    }
                )
            }
        ) { pad ->
            LazyColumn(
                modifier = Modifier.padding(pad).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                if (showKey) item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("DHL API-Key", fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = apiKey,
                                onValueChange = { apiKey = it.trim() },
                                label = { Text("API-Key (developer.dhl.com)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = {
                                store.saveKey(apiKey)
                                showKey = false
                                refreshAll()
                            }) { Text("Speichern") }
                        }
                    }
                }

                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it },
                                label = { Text("Bezeichnung (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = code,
                                onValueChange = { code = it.filter { c -> !c.isWhitespace() } },
                                label = { Text("Sendungsnummer") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                enabled = code.isNotBlank(),
                                onClick = {
                                    val s = Shipment(name.trim(), code)
                                    if (items.none { it.code == s.code }) {
                                        items.add(0, s)
                                        store.saveShipments(items)
                                        refresh(s)
                                    }
                                    name = ""
                                    code = ""
                                }
                            ) { Text("Hinzufügen") }
                        }
                    }
                }

                if (items.isEmpty()) item {
                    Text(
                        "Noch keine Sendungen.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp)
                    )
                }

                items(items, key = { it.code }) { s ->
                    ShipmentCard(
                        s = s,
                        state = states[s.code],
                        onRefresh = { refresh(s) },
                        onDelete = {
                            items.remove(s)
                            states.remove(s.code)
                            store.saveShipments(items)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun ShipmentCard(s: Shipment, state: UiState?, onRefresh: () -> Unit, onDelete: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(s.name.ifBlank { "Paket" }, fontWeight = FontWeight.Bold)
                    Text(s.code, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "Aktualisieren")
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Löschen")
                }
            }
            when (state) {
                null -> Text("Noch nicht abgefragt")
                UiState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                is UiState.Err -> Text(state.msg, color = MaterialTheme.colorScheme.error)
                is UiState.Ok -> {
                    Text(state.r.status, style = MaterialTheme.typography.titleMedium)
                    if (state.r.description.isNotBlank()) Text(state.r.description)
                    if (state.r.time.isNotBlank()) {
                        Text(state.r.time, style = MaterialTheme.typography.bodySmall)
                    }
                    if (state.r.events.size > 1) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "Verlauf ausblenden" else "Verlauf anzeigen")
                        }
                        if (expanded) state.r.events.forEach {
                            Text(it, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
