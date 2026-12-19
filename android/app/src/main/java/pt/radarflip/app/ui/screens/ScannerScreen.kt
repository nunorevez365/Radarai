// /android/app/src/main/java/pt/radarflip/app/ui/screens/ScannerScreen.kt
package pt.radarflip.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import pt.radarflip.app.ui.theme.RfRed
import pt.radarflip.app.ui.theme.RfSurface
import pt.radarflip.app.ui.theme.RfTextSecondary
import pt.radarflip.app.ui.viewmodel.ScannerViewModel
import pt.radarflip.app.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    viewModel: ScannerViewModel,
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
                title = {
                    Column {
                        Text("Scanner Manual PT", fontWeight = FontWeight.Bold)
                        Text(
                            text = "Valida qualquer link AliExpress, Amazon ou loja física em PT",
                            style = MaterialTheme.typography.bodySmall,
                            color = RfTextSecondary,
                        )
                    }
                },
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = RfSurface),
                border = BorderStroke(1.dp, RfOutline),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = state.queryOrUrl,
                        onValueChange = viewModel::updateQuery,
                        label = { Text("Link AliExpress/Amazon ou Marca/Modelo/EAN") },
                        placeholder = { Text("Ex.: JBL Flip 6 ou link do artigo...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = state.buyPrice,
                            onValueChange = viewModel::updateBuyPrice,
                            label = { Text("Preço Compra (€)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = state.shippingCost,
                            onValueChange = viewModel::updateShipping,
                            label = { Text("Portes (€)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Text(
                        text = "Origem / Envio",
                        style = MaterialTheme.typography.labelMedium,
                        color = RfTextSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "PT_LOCAL" to "Loja PT",
                            "UE" to "UE (0€ Alf.)",
                            "CHINA_IOSS" to "China (IOSS)",
                        ).forEach { (value, label) ->
                            FilterChip(
                                selected = state.origin == value,
                                onClick = { viewModel.updateOrigin(value) },
                                label = { Text(label) },
                            )
                        }
                    }

                    Button(
                        onClick = { viewModel.analyze() },
                        enabled = !state.isAnalyzing,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.isAnalyzing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Analisar Mercado PT")
                    }

                    state.errorMessage?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = RfRed,
                        )
                    }
                }
            }

            state.result?.let { res ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = RfSurface),
                    border = BorderStroke(1.dp, signalColor(res.signal).copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SignalBadge(signal = res.signal, score = res.score)
                        Text(
                            text = res.normalizedModel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text("Lucro Estimado", style = MaterialTheme.typography.bodySmall, color = RfTextSecondary)
                                Text(
                                    text = Formatters.eur(res.netProfitEur),
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = signalColor(res.signal),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Column {
                                Text("ROI", style = MaterialTheme.typography.bodySmall, color = RfTextSecondary)
                                Text(
                                    text = Formatters.percent(res.roiPercent),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Column {
                                Text("Venda Rápida", style = MaterialTheme.typography.bodySmall, color = RfTextSecondary)
                                Text(
                                    text = Formatters.eur(res.quickSalePriceEur),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }

                        HorizontalDivider(color = RfOutline)

                        Text(
                            text = "Loja PT (KuantoKusta): ${Formatters.eur(res.ptStoreMinPriceEur)} (${res.ptStoreName ?: "N/D"})",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "OLX.pt: Mediana ${Formatters.eur(res.olxMedianPriceEur)} · ${res.olxCompetitorsCount} anúncios (Saturação ${Formatters.saturationLabel(res.saturationLevel)})",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = res.decisionReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = RfTextSecondary,
                        )

                        res.warnings.forEach { warn ->
                            Text(
                                text = "Nota: $warn",
                                style = MaterialTheme.typography.bodySmall,
                                color = RfRed,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { openExternalUrl(context, res.olxSearchUrl) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Abrir OLX.pt")
                            }
                            OutlinedButton(
                                onClick = { openExternalUrl(context, res.kuantokustaUrl) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("KuantoKusta")
                            }
                        }

                        Button(
                            onClick = { viewModel.generatePreListingAd() },
                            enabled = !state.isGeneratingAd,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Campaign, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Gerar Pré-Anúncio PT-PT (Antes de Comprar)")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.saveToPortfolio(asPreListed = true) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Guardar Pré-Anúncio (0€)")
                            }
                            Button(
                                onClick = { viewModel.saveToPortfolio(asPreListed = false) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Guardar Encomendado")
                            }
                        }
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
                    text = "Pré-Anúncio PT-PT Pronto a Colar",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Publica primeiro no OLX / Marketplace a ${Formatters.eur(ad.suggestedListPrice)} e encomenda só quando tiveres comprador!",
                    style = MaterialTheme.typography.bodySmall,
                    color = RfGreen,
                )
                CopyableAdBlock(
                    label = "Título OLX",
                    content = ad.olxTitle,
                    onCopy = { clipboard.setText(AnnotatedString(ad.olxTitle)) },
                )
                CopyableAdBlock(
                    label = "Descrição OLX.pt",
                    content = ad.olxDescription,
                    onCopy = { clipboard.setText(AnnotatedString(ad.olxDescription)) },
                )
                CopyableAdBlock(
                    label = "Descrição Facebook Marketplace",
                    content = ad.marketplaceDescription,
                    onCopy = { clipboard.setText(AnnotatedString(ad.marketplaceDescription)) },
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
