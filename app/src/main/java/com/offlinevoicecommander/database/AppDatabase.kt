package com.offlinevoicecommander.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.offlinevoicecommander.commands.CommandActionType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        CustomCommandEntity::class,
        AutomationRuleEntity::class,
        AutomationExecutionEntity::class,
        CommandHistoryEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun customCommandDao(): CustomCommandDao
    abstract fun automationRuleDao(): AutomationRuleDao
    abstract fun automationExecutionDao(): AutomationExecutionDao
    abstract fun commandHistoryDao(): CommandHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "offline_voice_commander.db"
                )
                    .addCallback(SeedCallback())
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }

    private class SeedCallback : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            CoroutineScope(Dispatchers.IO).launch {
                val instance = INSTANCE ?: return@launch
                if (instance.customCommandDao().count() == 0) {
                    instance.customCommandDao().insert(
                        CustomCommandEntity(
                            title = "Quick Flashlight On",
                            englishPhrase = "light up",
                            banglaPhrase = "আলো জ্বালাও",
                            actionType = CommandActionType.FLASHLIGHT_ON.name
                        )
                    )
                    instance.customCommandDao().insert(
                        CustomCommandEntity(
                            title = "Check Battery",
                            englishPhrase = "check power",
                            banglaPhrase = "ব্যাটারি অবস্থা বলো",
                            actionType = CommandActionType.BATTERY_STATUS.name
                        )
                    )
                }
                if (instance.automationRuleDao().count() == 0) {
                    instance.automationRuleDao().insert(
                        AutomationRuleEntity(
                            name = "Night Torch Shortcut",
                            triggerPhrase = "night mode torch",
                            actionType = CommandActionType.FLASHLIGHT_ON.name
                        )
                    )
                    instance.automationRuleDao().insert(
                        AutomationRuleEntity(
                            name = "Network Quick Check",
                            triggerPhrase = "open network panel",
                            actionType = CommandActionType.OPEN_WIFI_SETTINGS.name
                        )
                    )
                }
            }
        }
    }
}
