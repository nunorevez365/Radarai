// /android/app/src/main/java/pt/radarflip/app/ui/screens/DealDetailScreen.kt
package pt.radarflip.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.radarflip.app.ui.components.SignalBadge
import pt.radarflip.app.ui.components.signalColor
import pt.radarflip.app.ui.theme.RfBackground
import pt.radarflip.app.ui.theme.RfGreen
import pt.radarflip.app.ui.theme.RfOutline
import pt.radarflip.app.ui.theme.RfSurface
import pt.radarflip.app.ui.theme.RfSurfaceVariant
import pt.radarflip.app.ui.theme.RfTextSecondary
import pt.radarflip.app.ui.viewmodel.DealDetailViewModel
import pt.radarflip.app.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DealDetailScreen(
    viewModel: DealDetailViewModel,
    canNavigateBack: Boolean,
    onNavigateBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }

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
                title = { Text(state.deal?.normalizedModel ?: "Simulador & Decisão PT") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = RfBackground),
                navigationIcon = {
                    if (canNavigateBack) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Voltar",
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = RfGreen)
            }
            return@Scaffold
        }

        val sim = state.simulated
        val deal = state.deal

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Comparação lado a lado do Mercado Português
            Card(
                colors = CardDefaults.cardColors(containerColor = RfSurface),
                border = BorderStroke(1.dp, RfOutline),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SignalBadge(signal = deal?.signal ?: sim.signal, score = deal?.score)
                        Text(
                            text = deal?.storeName ?: "Simulação Livre",
                            style = MaterialTheme.typography.bodySmall,
                            color = RfTextSecondary,
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        CompareCell("Custo Total", Formatters.eur(sim.totalCostEur))
                        CompareCell(
                            "Loja PT (${deal?.ptStoreName ?: "KK"})",
                            Formatters.eur(deal?.ptStoreMinPriceEur),
                        )
                        CompareCell(
                            "OLX (${deal?.olxCompetitorsCount ?: 0})",
                            Formatters.eur(deal?.olxMedianPriceEur),
                        )
                    }

                    if (!deal?.decisionReason.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = RfOutline)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = deal!!.decisionReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = RfTextSecondary,
                        )
                    }
                }
            }

            // Simulador Interativo ao Vivo antes de gastar 1€
            Card(
                colors = CardDefaults.cardColors(containerColor = RfSurface),
                border = BorderStroke(1.dp, RfOutline),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Simulador Interativo ao Vivo",
                        style = MaterialTheme.typography.titleMedium,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = state.simBuyPrice,
                            onValueChange = viewModel::updateSimBuyPrice,
                            label = { Text("Compra (€)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = state.simShippingCost,
                            onValueChange = viewModel::updateSimShippingCost,
                            label = { Text("Portes/Extra (€)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    OutlinedTextField(
                        value = state.simExpectedSalePrice,
                        onValueChange = viewModel::updateSimExpectedSale,
                        label = { Text("Preço de Venda Esperado em PT (€)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Folga de Negociação OLX",
                                style = MaterialTheme.typography.bodySmall,
                                color = RfTextSecondary,
                            )
                            Text(
                                text = "${state.simNegotiationPercent.toInt()}% (-${Formatters.eur(sim.negotiationBufferEur)})",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        Slider(
                            value = state.simNegotiationPercent,
                            onValueChange = viewModel::updateSimNegotiationPercent,
                            valueRange = 0f..25f,
                            steps = 24,
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(RfSurfaceVariant, RoundedCornerShape(10.dp))
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "Lucro Líquido Simulado",
                                style = MaterialTheme.typography.bodySmall,
                                color = RfTextSecondary,
                            )
                            Text(
                                text = Formatters.eur(sim.netProfitEur),
                                style = MaterialTheme.typography.headlineSmall,
                                color = signalColor(sim.signal),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "ROI Simulado",
                                style = MaterialTheme.typography.bodySmall,
                                color = RfTextSecondary,
                            )
                            Text(
                                text = Formatters.percent(sim.roiPercent),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Modo Pré-Anúncio (Antes de Comprar)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "Inclui prazo 3–5 dias úteis no anúncio para validar procura antes de encomendar na AliExpress/Amazon.",
                                style = MaterialTheme.typography.bodySmall,
                                color = RfTextSecondary,
                            )
                        }
                        Switch(
                            checked = state.preListLeadTimeMode,
                            onCheckedChange = viewModel::togglePreListLeadTimeMode,
                        )
                    }
                }
            }

            // Ações Rápidas (Pré-Anúncio, Gerar Anúncio, Abrir Links e Carteira)
            Button(
                onClick = { viewModel.generateAd() },
                enabled = !state.isGeneratingAd,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isGeneratingAd) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Campaign, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("Gerar Anúncio Pronto (OLX / Marketplace)")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { viewModel.registerInPortfolio(asPreListed = true) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Pré-Anunciar (0€)")
                }
                Button(
                    onClick = { viewModel.registerInPortfolio(asPreListed = false) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.ShoppingCart, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Encomendado")
                }
            }

            if (deal != null) {
                OutlinedButton(
                    onClick = { openExternalUrl(context, deal.sourceUrl) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Abrir Oferta para Comprar (${deal.storeName})")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { openExternalUrl(context, deal.olxSearchUrl) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Confirmar OLX.pt")
                    }
                    OutlinedButton(
                        onClick = { openExternalUrl(context, deal.kuantokustaUrl) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("KuantoKusta")
                    }
                }
            }
        }
    }

    if (state.showAdSheet && state.generatedAd != null) {
        val ad = state.generatedAd!!
        ModalBottomSheet(
            onDismissRequest = { viewModel.dismissAdSheet() },
            containerColor = RfSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Anúncio PT-PT Pronto a Publicar",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Preço listado sugerido (+10% folga OLX): ${Formatters.eur(ad.suggestedListPrice)} · Mínimo alvo: ${Formatters.eur(ad.minAcceptablePrice)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = RfGreen,
                )

                CopyableAdBlock(
                    label = "Título OLX",
                    content = ad.olxTitle,
                    onCopy = {
                        clipboard.setText(AnnotatedString(ad.olxTitle))
                    },
                )
                CopyableAdBlock(
                    label = "Descrição OLX.pt",
                    content = ad.olxDescription,
                    onCopy = {
                        clipboard.setText(AnnotatedString(ad.olxDescription))
                    },
                )
                CopyableAdBlock(
                    label = "Descrição Facebook Marketplace",
                    content = ad.marketplaceDescription,
                    onCopy = {
                        clipboard.setText(AnnotatedString(ad.marketplaceDescription))
                    },
                )

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun CompareCell(label: String, value: String) {
    Column {
        Text(text = label, style = MaterialTheme.typography.bodySmall, color = RfTextSecondary)
        Text(text = value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun CopyableAdBlock(
    label: String,
    content: String,
    onCopy: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = RfBackground),
        border = BorderStroke(1.dp, RfOutline),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = label, style = MaterialTheme.typography.labelMedium, color = RfTextSecondary)
                IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copiar $label",
                        tint = RfGreen,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(text = content, style = MaterialTheme.typography.bodySmall)
        }
    }
}

fun openExternalUrl(context: Context, rawUrl: String) {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return
    }
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
