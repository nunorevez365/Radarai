// /android/app/src/main/java/pt/radarflip/app/ui/screens/RadarScreen.kt
package pt.radarflip.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import pt.radarflip.app.data.remote.dto.DealDto
import pt.radarflip.app.ui.components.SignalBadge
import pt.radarflip.app.ui.theme.RfBackground
import pt.radarflip.app.ui.theme.RfBlue
import pt.radarflip.app.ui.theme.RfGreen
import pt.radarflip.app.ui.theme.RfOutline
import pt.radarflip.app.ui.theme.RfSurface
import pt.radarflip.app.ui.theme.RfSurfaceVariant
import pt.radarflip.app.ui.theme.RfTextSecondary
import pt.radarflip.app.ui.theme.RfYellow
import pt.radarflip.app.ui.viewmodel.RadarViewModel
import pt.radarflip.app.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RadarScreen(
    viewModel: RadarViewModel,
    onDealClick: (Int) -> Unit,
    onGoToSettings: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = RfBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "RadarFlip PT",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${state.deals.size} oportunidades validadas em PT",
                            style = MaterialTheme.typography.bodySmall,
                            color = RfTextSecondary,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RfBackground,
                ),
                actions = {
                    IconButton(
                        onClick = { viewModel.triggerRemoteScan() },
                        enabled = !state.isTriggeringScan,
                    ) {
                        if (state.isTriggeringScan) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = RfGreen,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = "Atualizar Radar",
                                tint = RfGreen,
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Campo de pesquisa
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = { viewModel.setSearchQuery(it) },
                placeholder = { Text("Pesquisar marca, modelo ou loja...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = { viewModel.loadDeals() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Pesquisar")
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { viewModel.loadDeals() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )

            // Barra horizontal de filtros de orçamento baixo capital
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val budgets: List<Pair<String, Double?>> = listOf(
                    "Todos" to null,
                    "10€ (2x+)" to 10.0,
                    "Até 15€" to 15.0,
                    "Até 25€" to 25.0,
                    "Até 35€" to 35.0,
                    "Até 50€" to 50.0,
                    "Até 100€" to 100.0,
                )
                budgets.forEach { (label, value) ->
                    FilterChip(
                        selected = state.maxBudgetFilter == value,
                        onClick = { viewModel.setMaxBudget(value) },
                        label = { Text(label) },
                    )
                }
            }

            // Filtros secundários: Só UE, Só Verdes, Categorias
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.euOnly,
                    onClick = { viewModel.toggleEuOnly() },
                    label = { Text("Só UE (Zero Alfândega)") },
                )
                FilterChip(
                    selected = state.onlyGreen,
                    onClick = { viewModel.toggleOnlyGreen() },
                    label = { Text(if (state.onlyGreen) "Só 🟢" else "🟢 + 🟡") },
                )
                listOf(
                    "Todas" to null,
                    "Tech" to "TECH",
                    "Auto" to "AUTO",
                    "Ferramentas" to "TOOLS",
                    "Casa" to "HOME",
                ).forEach { (label, cat) ->
                    FilterChip(
                        selected = state.selectedCategory == cat,
                        onClick = { viewModel.setCategory(cat) },
                        label = { Text(label) },
                    )
                }
            }

            state.statusBanner?.let { banner ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    colors = CardDefaults.cardColors(containerColor = RfSurfaceVariant),
                    border = BorderStroke(1.dp, RfGreen.copy(alpha = 0.4f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "Fechar",
                            style = MaterialTheme.typography.labelMedium,
                            color = RfGreen,
                            modifier = Modifier
                                .clickable { viewModel.clearBanner() }
                                .padding(start = 12.dp),
                        )
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = { viewModel.loadDeals(isPullRefresh = true) },
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    state.isLoading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = RfGreen)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "A consultar oportunidades reais em PT...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = RfTextSecondary,
                                )
                            }
                        }
                    }

                    state.errorMessage != null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = RfYellow,
                                    modifier = Modifier.size(44.dp),
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = state.errorMessage ?: "Erro ao consultar oportunidades.",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(onClick = { viewModel.loadDeals() }) {
                                        Text("Tentar Novamente")
                                    }
                                    OutlinedButton(onClick = onGoToSettings) {
                                        Icon(
                                            Icons.Rounded.Settings,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Opções")
                                    }
                                }
                            }
                        }
                    }

                    state.deals.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "Nenhuma oportunidade corresponde aos filtros atuais.",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Falsos negócios sem margem real em Portugal são descartados automaticamente. Alarga o orçamento ou dispara uma nova varredura.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = RfTextSecondary,
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(onClick = { viewModel.triggerRemoteScan() }) {
                                    Text("Atualizar Radar Agora")
                                }
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(state.deals, key = { it.id }) { deal ->
                                DealRadarCard(
                                    deal = deal,
                                    onClick = { onDealClick(deal.id) },
                                )
                            }

                            item(key = "load_more_footer") {
                                OutlinedButton(
                                    onClick = { viewModel.loadMoreDeals() },
                                    enabled = !state.isLoadingMore,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                ) {
                                    if (state.isLoadingMore) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = RfGreen,
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("A procurar mais nichos em PT...")
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Carregar Mais Artigos Diferentes")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DealRadarCard(
    deal: DealDto,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = RfSurface),
        border = BorderStroke(1.dp, RfOutline),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SignalBadge(signal = deal.signal, score = deal.score)
                Text(
                    text = Formatters.originLabel(deal.origin),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (deal.origin == "UE") RfBlue else RfYellow,
                    fontWeight = FontWeight.Medium,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!deal.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = deal.imageUrl,
                        contentDescription = deal.normalizedModel,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(RfSurfaceVariant),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = deal.normalizedModel,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${deal.storeName} · ${Formatters.categoryLabel(deal.category)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = RfTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = RfOutline)
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricColumn("Compra Total", Formatters.eur(deal.totalCostEur))
                MetricColumn("Loja PT (KK)", Formatters.eur(deal.ptStoreMinPriceEur))
                MetricColumn(
                    "OLX (${deal.olxCompetitorsCount})",
                    Formatters.eur(deal.olxMedianPriceEur),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(RfSurfaceVariant, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Lucro Líquido Estimado",
                        style = MaterialTheme.typography.bodySmall,
                        color = RfTextSecondary,
                    )
                    Text(
                        text = Formatters.eur(deal.netProfitEur),
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (deal.signal == "GREEN") RfGreen else RfYellow,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (deal.roiPercent >= 100.0) "Multiplicador · ROI" else "ROI Realista",
                        style = MaterialTheme.typography.bodySmall,
                        color = RfTextSecondary,
                    )
                    val multText = if (deal.roiPercent >= 100.0 && deal.totalCostEur > 0.0) {
                        val mult = (deal.totalCostEur + deal.netProfitEur) / deal.totalCostEur
                        "${Formatters.ratio(mult)} · ${Formatters.percent(deal.roiPercent)}"
                    } else {
                        Formatters.percent(deal.roiPercent)
                    }
                    Text(
                        text = multText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricColumn(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = RfTextSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
