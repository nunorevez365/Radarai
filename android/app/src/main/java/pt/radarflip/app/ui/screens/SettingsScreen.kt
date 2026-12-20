// /android/app/src/main/java/pt/radarflip/app/ui/screens/SettingsScreen.kt
package pt.radarflip.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.radarflip.app.ui.theme.RfBackground
import pt.radarflip.app.ui.theme.RfGreen
import pt.radarflip.app.ui.theme.RfOutline
import pt.radarflip.app.ui.theme.RfRed
import pt.radarflip.app.ui.theme.RfSurface
import pt.radarflip.app.ui.theme.RfTextSecondary
import pt.radarflip.app.ui.viewmodel.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.sendTestNotification(context)
        }
    }

    LaunchedEffect(state.savedFeedback) {
        state.savedFeedback?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    Scaffold(
        containerColor = RfBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Opções & Alertas", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = RfBackground),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Estado autónomo: sem servidor nem API Key
            Card(
                colors = CardDefaults.cardColors(containerColor = RfSurface),
                border = BorderStroke(1.dp, if (!state.useCustomServer) RfGreen.copy(alpha = 0.5f) else RfOutline),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = RfGreen,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = if (!state.useCustomServer) {
                                "Modo Direto Ativo (Sem Servidor)"
                            } else {
                                "Servidor Externo Ativo"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Text(
                        text = if (!state.useCustomServer) {
                            "A app pesquisa diretamente na AliExpress PT (EUR + IVA) e valida preços no OLX.pt a partir do teu telemóvel. Não precisa de servidor nem de API Key."
                        } else {
                            "Ligação encaminhada para o teu servidor FastAPI próprio."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = RfTextSecondary,
                    )

                    OutlinedButton(
                        onClick = { viewModel.testConnection(context) },
                        enabled = !state.isTestingConnection,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.isTestingConnection) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.WifiFind, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (!state.useCustomServer) {
                                "Testar Acesso Direto (AliExpress + OLX)"
                            } else {
                                "Testar Servidor Externo"
                            },
                        )
                    }

                    if (state.connectionStatusMessage.isNotBlank()) {
                        Text(
                            text = state.connectionStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (state.connectionOk) {
                                true -> RfGreen
                                false -> RfRed
                                null -> RfTextSecondary
                            },
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            // Alertas Automáticos WorkManager (100% no telemóvel)
            Card(
                colors = CardDefaults.cardColors(containerColor = RfSurface),
                border = BorderStroke(1.dp, RfOutline),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Alertas em Segundo Plano", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Avisa automaticamente quando surgem negócios VERDES no teu orçamento.",
                                style = MaterialTheme.typography.bodySmall,
                                color = RfTextSecondary,
                            )
                        }
                        Switch(
                            checked = state.alertsEnabled,
                            onCheckedChange = viewModel::updateAlertsEnabled,
                        )
                    }

                    Text(
                        text = "Presets de Baixo Capital (€)",
                        style = MaterialTheme.typography.labelMedium,
                        color = RfTextSecondary,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("10", "25", "50", "100").forEach { preset ->
                            FilterChip(
                                selected = state.alertMaxBudget == preset,
                                onClick = {
                                    viewModel.updateAlertMaxBudget(preset)
                                    if (preset == "10") viewModel.updateAlertMinProfit("5")
                                },
                                label = { Text("Até ${preset}€") },
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = state.alertMaxBudget,
                            onValueChange = viewModel::updateAlertMaxBudget,
                            label = { Text("Orçamento Máx. (€)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = state.alertMinProfit,
                            onValueChange = viewModel::updateAlertMinProfit,
                            label = { Text("Lucro Mín. (€)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Apenas UE (Zero Alfândega)", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.alertEuOnly,
                            onCheckedChange = viewModel::updateAlertEuOnly,
                        )
                    }

                    Text("Intervalo de Verificação", style = MaterialTheme.typography.labelMedium, color = RfTextSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15L, 30L, 60L).forEach { mins ->
                            FilterChip(
                                selected = state.alertIntervalMinutes == mins,
                                onClick = { viewModel.updateAlertInterval(mins) },
                                label = { Text("$mins min") },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.sendTestNotification(context)
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Autorizar")
                        }
                        OutlinedButton(
                            onClick = { viewModel.sendTestNotification(context) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Testar Alerta")
                        }
                    }
                }
            }

            // Opção avançada oculta por defeito (só para quem tiver VPS próprio)
            Card(
                colors = CardDefaults.cardColors(containerColor = RfSurface),
                border = BorderStroke(1.dp, RfOutline),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Usar Servidor Externo (Opcional)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Deixa desligado para usar a app 100% autónoma no telemóvel.",
                                style = MaterialTheme.typography.bodySmall,
                                color = RfTextSecondary,
                            )
                        }
                        Switch(
                            checked = state.useCustomServer,
                            onCheckedChange = viewModel::updateUseCustomServer,
                        )
                    }

                    if (state.useCustomServer) {
                        OutlinedTextField(
                            value = state.serverUrl,
                            onValueChange = viewModel::updateServerUrl,
                            label = { Text("URL do Servidor Próprio") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.apiKey,
                            onValueChange = viewModel::updateApiKey,
                            label = { Text("X-API-Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Button(
                onClick = { viewModel.saveAllSettings(context) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Guardar Opções")
            }
        }
    }
}
