package com.aungheinmin.notes.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Folder::class, Note::class, Label::class, NoteLabel::class, SyncedItem::class, SyncMeta::class],
    version = 8,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)],
)
abstract class NotesDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun folderDao(): FolderDao
    abstract fun labelDao(): LabelDao
    abstract fun backupDao(): BackupDao
    abstract fun syncDao(): SyncDao

    companion object {
        const val NAME = "notes.db"

        private val seedOnCreate = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "INSERT INTO folders (id, name, uid) VALUES ($DEFAULT_FOLDER_ID, '$DEFAULT_FOLDER_NAME', '$DEFAULT_FOLDER_UID')",
                )
            }
        }

        /**
         * Written by hand because an auto-migration would build the unique uid indexes before any row has a uid,
         * and every existing row would collide on the empty default.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val randomUid = "lower(hex(randomblob(16)))"
                db.execSQL("ALTER TABLE `folders` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    "UPDATE `folders` SET `uid` = CASE WHEN `id` = $DEFAULT_FOLDER_ID THEN '$DEFAULT_FOLDER_UID' ELSE $randomUid END",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_folders_uid` ON `folders` (`uid`)")

                db.execSQL("ALTER TABLE `labels` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `labels` SET `uid` = $randomUid")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_labels_uid` ON `labels` (`uid`)")

                db.execSQL("ALTER TABLE `notes` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `notes` ADD COLUMN `changedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `notes` SET `uid` = $randomUid, `changedAt` = max(`updatedAt`, coalesce(`deletedAt`, 0))")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_notes_uid` ON `notes` (`uid`)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `folders` ADD COLUMN `changedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `labels` ADD COLUMN `changedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `synced` (`kind` TEXT NOT NULL, `uid` TEXT NOT NULL, " +
                        "`changedAt` INTEGER NOT NULL, PRIMARY KEY(`kind`, `uid`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sync_meta` (`id` INTEGER NOT NULL, `cursor` INTEGER NOT NULL, " +
                        "`lastSyncAt` INTEGER NOT NULL, `settingsAt` INTEGER NOT NULL, `userId` TEXT, PRIMARY KEY(`id`))",
                )
            }
        }

        /**
         * The cursor starts over because the server may already hold priority marks that this phone was sent, and
         * dropped, while it ran a version that didn't know them. See [ServerSync.applyItems].
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `notes` ADD COLUMN `priority` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `sync_meta` SET `cursor` = 0")
            }
        }

        /** The cursor starts over for the same reason as in [MIGRATION_6_7]. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `notes` ADD COLUMN `budget` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `sync_meta` SET `cursor` = 0")
            }
        }

        fun create(context: Context, name: String = NAME): NotesDatabase =
            Room.databaseBuilder(context, NotesDatabase::class.java, name)
                .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                .addCallback(seedOnCreate)
                .build()
    }
}
