// /android/app/src/main/java/pt/radarflip/app/data/local/entity/PortfolioItemEntity.kt
package pt.radarflip.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

object PortfolioStatus {
    const val PRE_LISTED = "PRE_LISTED" // Pré-Anunciado (testar procura antes de comprar — 0€ empatado)
    const val ORDERED = "ORDERED"       // Encomendado
    const val IN_STOCK = "IN_STOCK"     // Em Stock
    const val LISTED = "LISTED"         // Anunciado
    const val SOLD = "SOLD"             // Vendido

    fun nextStatus(current: String): String = when (current) {
        PRE_LISTED -> ORDERED
        ORDERED -> IN_STOCK
        IN_STOCK -> LISTED
        LISTED -> SOLD
        else -> SOLD
    }

    fun labelPt(status: String): String = when (status) {
        PRE_LISTED -> "Pré-Anunciado"
        ORDERED -> "Encomendado"
        IN_STOCK -> "Em Stock"
        LISTED -> "Anunciado"
        SOLD -> "Vendido"
        else -> status
    }
}

@Entity(tableName = "portfolio_items")
data class PortfolioItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "status")
    val status: String = PortfolioStatus.ORDERED,
    @ColumnInfo(name = "buy_price_eur")
    val buyPriceEur: Double,
    @ColumnInfo(name = "extra_costs_eur")
    val extraCostsEur: Double = 0.0,
    @ColumnInfo(name = "target_sale_price_eur")
    val targetSalePriceEur: Double,
    @ColumnInfo(name = "final_sale_price_eur")
    val finalSalePriceEur: Double? = null,
    @ColumnInfo(name = "sale_platform")
    val salePlatform: String = "OLX",
    @ColumnInfo(name = "source_url")
    val sourceUrl: String = "",
    @ColumnInfo(name = "purchase_date_millis")
    val purchaseDateMillis: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "sale_date_millis")
    val saleDateMillis: Long? = null,
    @ColumnInfo(name = "notes")
    val notes: String = "",
    @ColumnInfo(name = "created_at_millis")
    val createdAtMillis: Long = System.currentTimeMillis(),
) {
    val totalCostEur: Double
        get() = buyPriceEur + extraCostsEur

    val realizedProfitEur: Double?
        get() = finalSalePriceEur?.let { it - totalCostEur }

    val expectedProfitEur: Double
        get() = targetSalePriceEur - totalCostEur
}
