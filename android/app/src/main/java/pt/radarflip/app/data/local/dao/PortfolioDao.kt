// /android/app/src/main/java/pt/radarflip/app/data/local/dao/PortfolioDao.kt
package pt.radarflip.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import pt.radarflip.app.data.local.entity.PortfolioItemEntity

@Dao
interface PortfolioDao {

    @Query("SELECT * FROM portfolio_items ORDER BY created_at_millis DESC")
    fun observeAll(): Flow<List<PortfolioItemEntity>>

    @Query("SELECT * FROM portfolio_items WHERE status = :status ORDER BY created_at_millis DESC")
    fun observeByStatus(status: String): Flow<List<PortfolioItemEntity>>

    @Query("SELECT * FROM portfolio_items ORDER BY created_at_millis DESC")
    suspend fun getAllSnapshot(): List<PortfolioItemEntity>

    @Query("SELECT * FROM portfolio_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PortfolioItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: PortfolioItemEntity): Long

    @Update
    suspend fun update(item: PortfolioItemEntity)

    @Delete
    suspend fun delete(item: PortfolioItemEntity)

    @Query("DELETE FROM portfolio_items WHERE id = :id")
    suspend fun deleteById(id: Long)
}
