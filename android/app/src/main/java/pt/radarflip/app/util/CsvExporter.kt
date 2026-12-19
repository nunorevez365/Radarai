// /android/app/src/main/java/pt/radarflip/app/util/CsvExporter.kt
package pt.radarflip.app.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import pt.radarflip.app.data.local.entity.PortfolioItemEntity
import pt.radarflip.app.data.local.entity.PortfolioStatus
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CsvExporter {

    fun exportAndSharePortfolio(context: Context, items: List<PortfolioItemEntity>): Result<Unit> {
        return try {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val csvFile = File(exportDir, "radarflip_carteira_$stamp.csv")

            val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val sb = StringBuilder()
            // UTF-8 BOM para Excel em Português abrir acentos corretamente
            sb.append('\uFEFF')
            sb.appendLine(
                "ID;Artigo;Estado;PrecoCompraEUR;CustosExtraEUR;CustoTotalEUR;" +
                    "PrecoAlvoEUR;PrecoVendaFinalEUR;LucroRealizadoEUR;Plataforma;DataCompra;DataVenda;Notas",
            )

            for (item in items) {
                val buyDate = dateFormat.format(Date(item.purchaseDateMillis))
                val saleDate = item.saleDateMillis?.let { dateFormat.format(Date(it)) } ?: ""
                val finalSale = item.finalSalePriceEur?.let { String.format(Locale.US, "%.2f", it) } ?: ""
                val profit = item.realizedProfitEur?.let { String.format(Locale.US, "%.2f", it) } ?: ""

                sb.appendLine(
                    listOf(
                        item.id.toString(),
                        escapeCsv(item.name),
                        escapeCsv(PortfolioStatus.labelPt(item.status)),
                        String.format(Locale.US, "%.2f", item.buyPriceEur),
                        String.format(Locale.US, "%.2f", item.extraCostsEur),
                        String.format(Locale.US, "%.2f", item.totalCostEur),
                        String.format(Locale.US, "%.2f", item.targetSalePriceEur),
                        finalSale,
                        profit,
                        escapeCsv(item.salePlatform),
                        buyDate,
                        saleDate,
                        escapeCsv(item.notes),
                    ).joinToString(";"),
                )
            }

            csvFile.writeText(sb.toString(), Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                csvFile,
            )

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_SUBJECT, "RadarFlip PT — Histórico da Carteira")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            val chooser = Intent.createChooser(shareIntent, "Exportar Carteira CSV").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun escapeCsv(value: String): String {
        val cleaned = value.replace("\n", " ").replace("\r", " ")
        return if (cleaned.contains(';') || cleaned.contains('"')) {
            "\"${cleaned.replace("\"", "\"\"")}\""
        } else {
            cleaned
        }
    }
}
