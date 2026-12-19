// /android/app/src/main/java/pt/radarflip/app/ui/screens/PortfolioScreen.kt
package pt.radarflip.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.radarflip.app.data.local.entity.PortfolioItemEntity
import pt.radarflip.app.data.local.entity.PortfolioStatus
import pt.radarflip.app.ui.theme.RfBackground
import pt.radarflip.app.ui.theme.RfBlue
import pt.radarflip.app.ui.theme.RfGreen
import pt.radarflip.app.ui.theme.RfOutline
import pt.radarflip.app.ui.theme.RfRed
import pt.radarflip.app.ui.theme.RfSurface
import pt.radarflip.app.ui.theme.RfTextSecondary
import pt.radarflip.app.ui.theme.RfYellow
import pt.radarflip.app.ui.viewmodel.PortfolioViewModel
import pt.radarflip.app.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortfolioScreen(
    viewModel: PortfolioViewModel,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var editingItem by remember { mutableStateOf<PortfolioItemEntity?>(null) }
    var showEditDialog by remember { mutableStateOf(false) }

    LaunchedEffect(state.feedbackMessage) {
        state.feedbackMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    Scaffold(
        containerColor = RfBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Carteira & Bola de Neve", fontWeight = FontWeight.Bold)
                        Text(
                            text = "${state.kpis.preListedCount} pré-anunciados (0€ empatado)",
                            style = MaterialTheme.typography.bodySmall,
                            color = RfTextSecondary,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = RfBackground),
                actions = {
                    IconButton(onClick = { viewModel.exportCsv(context) }) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = "Exportar CSV",
                            tint = RfGreen,
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingItem = null
                    showEditDialog = true
                },
                containerColor = RfGreen,
                contentColor = RfBackground,
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Adicionar artigo")
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // 4 Cartões KPI Financeiros
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KpiCard(
                        title = "Capital Empatado",
                        value = Formatters.eur(state.kpis.capitalTiedUpEur),
                        valueColor = RfYellow,
                        modifier = Modifier.weight(1f),
                    )
                    KpiCard(
                        title = "Lucro Realizado",
                        value = Formatters.eur(state.kpis.realizedProfitEur),
                        valueColor = RfGreen,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KpiCard(
                        title = "ROI Médio Real",
                        value = Formatters.percent(state.kpis.averageRealRoiPercent),
                        valueColor = RfBlue,
                        modifier = Modifier.weight(1f),
                    )
                    KpiCard(
                        title = "Tempo Médio Venda",
                        value = String.format("%.1f dias", state.kpis.averageDaysToSell),
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Filtros por estado
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    null to "Todos",
                    PortfolioStatus.PRE_LISTED to "Pré-Anunciado",
                    PortfolioStatus.ORDERED to "Encomendado",
                    PortfolioStatus.IN_STOCK to "Em Stock",
                    PortfolioStatus.LISTED to "Anunciado",
                    PortfolioStatus.SOLD to "Vendido",
                ).forEach { (statusCode, label) ->
                    FilterChip(
                        selected = state.selectedStatusFilter == statusCode,
                        onClick = { viewModel.selectFilter(statusCode) },
                        label = { Text(label) },
                    )
                }
            }

            if (state.items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Sem artigos nesta vista. Usa '+' ou regista diretamente a partir do Radar ou Scanner.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = RfTextSecondary,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.items, key = { it.id }) { item ->
                        PortfolioItemCard(
                            item = item,
                            onAdvance = { viewModel.advanceStatus(item) },
                            onEdit = {
                                editingItem = item
                                showEditDialog = true
                            },
                            onDelete = { viewModel.deleteItem(item) },
                            onOpenSource = { openExternalUrl(context, item.sourceUrl) },
                        )
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        PortfolioEditDialog(
            initial = editingItem,
            onDismiss = { showEditDialog = false },
            onConfirm = { saved ->
                viewModel.saveItem(saved)
                showEditDialog = false
            },
        )
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = RfSurface),
        border = BorderStroke(1.dp, RfOutline),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodySmall, color = RfTextSecondary)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                color = valueColor,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun PortfolioItemCard(
    item: PortfolioItemEntity,
    onAdvance: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onOpenSource: () -> Unit,
) {
    val statusColor = when (item.status) {
        PortfolioStatus.PRE_LISTED -> RfBlue
        PortfolioStatus.SOLD -> RfGreen
        else -> RfYellow
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = RfSurface),
        border = BorderStroke(1.dp, RfOutline),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = PortfolioStatus.labelPt(item.status),
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                    fontWeight = FontWeight.Bold,
                )
                Row {
                    if (item.sourceUrl.isNotBlank()) {
                        IconButton(onClick = onOpenSource, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.OpenInNew, contentDescription = "Abrir fornecedor", modifier = Modifier.size(18.dp))
                        }
                    }
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Editar", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Eliminar", tint = RfRed, modifier = Modifier.size(18.dp))
                    }
                }
            }

            Text(
                text = item.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Custo: ${Formatters.eur(item.totalCostEur)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = RfTextSecondary,
                )
                Text(
                    text = if (item.status == PortfolioStatus.SOLD) {
                        "Vendido: ${Formatters.eur(item.finalSalePriceEur)}"
                    } else {
                        "Alvo: ${Formatters.eur(item.targetSalePriceEur)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                val profit = if (item.status == PortfolioStatus.SOLD) {
                    item.realizedProfitEur ?: 0.0
                } else {
                    item.expectedProfitEur
                }
                Text(
                    text = "Lucro: ${Formatters.eur(profit)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (profit >= 0) RfGreen else RfRed,
                    fontWeight = FontWeight.Bold,
                )
            }

            Text(
                text = "${item.salePlatform} · Compra: ${Formatters.shortDate(item.purchaseDateMillis)}" +
                    if (item.saleDateMillis != null) " · Venda: ${Formatters.shortDate(item.saleDateMillis)}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = RfTextSecondary,
            )

            if (item.notes.isNotBlank()) {
                Text(text = item.notes, style = MaterialTheme.typography.bodySmall, color = RfTextSecondary)
            }

            if (item.status != PortfolioStatus.SOLD) {
                val nextLabel = PortfolioStatus.labelPt(PortfolioStatus.nextStatus(item.status))
                OutlinedButton(
                    onClick = onAdvance,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Avançar para $nextLabel")
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun PortfolioEditDialog(
    initial: PortfolioItemEntity?,
    onDismiss: () -> Unit,
    onConfirm: (PortfolioItemEntity) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var status by remember { mutableStateOf(initial?.status ?: PortfolioStatus.PRE_LISTED) }
    var buyPrice by remember { mutableStateOf(initial?.buyPriceEur?.toString() ?: "") }
    var extraCosts by remember { mutableStateOf(initial?.extraCostsEur?.toString() ?: "0") }
    var targetSale by remember { mutableStateOf(initial?.targetSalePriceEur?.toString() ?: "") }
    var finalSale by remember { mutableStateOf(initial?.finalSalePriceEur?.toString() ?: "") }
    var platform by remember { mutableStateOf(initial?.salePlatform ?: "OLX") }
    var sourceUrl by remember { mutableStateOf(initial?.sourceUrl ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RfSurface,
        title = { Text(if (initial == null) "Novo Artigo na Carteira" else "Editar Artigo") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome do Artigo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        PortfolioStatus.PRE_LISTED,
                        PortfolioStatus.ORDERED,
                        PortfolioStatus.IN_STOCK,
                        PortfolioStatus.LISTED,
                        PortfolioStatus.SOLD,
                    ).forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(PortfolioStatus.labelPt(st)) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = buyPrice,
                        onValueChange = { buyPrice = it },
                        label = { Text("Compra (€)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = extraCosts,
                        onValueChange = { extraCosts = it },
                        label = { Text("Extra (€)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = targetSale,
                        onValueChange = { targetSale = it },
                        label = { Text("Alvo (€)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = finalSale,
                        onValueChange = { finalSale = it },
                        label = { Text("Venda Final (€)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("OLX", "Marketplace", "Wallapop", "Em Mão").forEach { plat ->
                        FilterChip(
                            selected = platform == plat,
                            onClick = { platform = plat },
                            label = { Text(plat) },
                        )
                    }
                }
                OutlinedTextField(
                    value = sourceUrl,
                    onValueChange = { sourceUrl = it },
                    label = { Text("Link Fornecedor (AliExpress/Amazon)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notas") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim().ifBlank { "Artigo" }
                    val buy = buyPrice.replace(",", ".").toDoubleOrNull() ?: 0.0
                    val extra = extraCosts.replace(",", ".").toDoubleOrNull() ?: 0.0
                    val target = targetSale.replace(",", ".").toDoubleOrNull() ?: 0.0
                    val soldVal = finalSale.replace(",", ".").toDoubleOrNull()
                    val now = System.currentTimeMillis()

                    onConfirm(
                        PortfolioItemEntity(
                            id = initial?.id ?: 0L,
                            name = cleanName,
                            status = status,
                            buyPriceEur = buy,
                            extraCostsEur = extra,
                            targetSalePriceEur = target,
                            finalSalePriceEur = if (status == PortfolioStatus.SOLD) (soldVal ?: target) else soldVal,
                            salePlatform = platform,
                            sourceUrl = sourceUrl.trim(),
                            purchaseDateMillis = initial?.purchaseDateMillis ?: now,
                            saleDateMillis = if (status == PortfolioStatus.SOLD) (initial?.saleDateMillis ?: now) else initial?.saleDateMillis,
                            notes = notes.trim(),
                            createdAtMillis = initial?.createdAtMillis ?: now,
                        ),
                    )
                },
            ) {
                Text("Guardar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        },
    )
}
