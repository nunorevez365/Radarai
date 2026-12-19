// /android/app/src/main/java/pt/radarflip/app/data/local/RadarFlipDatabase.kt
package pt.radarflip.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import pt.radarflip.app.data.local.dao.PortfolioDao
import pt.radarflip.app.data.local.entity.PortfolioItemEntity

@Database(
    entities = [PortfolioItemEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class RadarFlipDatabase : RoomDatabase() {
    abstract fun portfolioDao(): PortfolioDao

    companion object {
        @Volatile
        private var INSTANCE: RadarFlipDatabase? = null

        fun getInstance(context: Context): RadarFlipDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RadarFlipDatabase::class.java,
                    "radarflip_pt.db",
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
