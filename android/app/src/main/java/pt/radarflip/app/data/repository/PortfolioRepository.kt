// /android/app/src/main/java/pt/radarflip/app/data/repository/PortfolioRepository.kt
package pt.radarflip.app.data.repository

import kotlinx.coroutines.flow.Flow
import pt.radarflip.app.data.local.dao.PortfolioDao
import pt.radarflip.app.data.local.entity.PortfolioItemEntity
import pt.radarflip.app.data.local.entity.PortfolioStatus

class PortfolioRepository(
    private val dao: PortfolioDao,
) {
    val allItems: Flow<List<PortfolioItemEntity>> = dao.observeAll()

    suspend fun getAllSnapshot(): List<PortfolioItemEntity> = dao.getAllSnapshot()

    suspend fun insertItem(item: PortfolioItemEntity): Long = dao.insert(item)

    suspend fun updateItem(item: PortfolioItemEntity) = dao.update(item)

    suspend fun deleteItem(item: PortfolioItemEntity) = dao.delete(item)

    suspend fun advanceStatus(item: PortfolioItemEntity) {
        val next = PortfolioStatus.nextStatus(item.status)
        val now = System.currentTimeMillis()
        val updated = when (next) {
            PortfolioStatus.ORDERED -> item.copy(
                status = next,
                purchaseDateMillis = now,
            )
            PortfolioStatus.SOLD -> item.copy(
                status = next,
                finalSalePriceEur = item.finalSalePriceEur ?: item.targetSalePriceEur,
                saleDateMillis = item.saleDateMillis ?: now,
            )
            else -> item.copy(status = next)
        }
        dao.update(updated)
    }
}
