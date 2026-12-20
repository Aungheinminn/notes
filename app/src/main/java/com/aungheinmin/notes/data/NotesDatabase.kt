package com.aungheinmin.notes.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Folder::class, Note::class, Label::class, NoteLabel::class],
    version = 4,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)],
)
abstract class NotesDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao
    abstract fun folderDao(): FolderDao
    abstract fun labelDao(): LabelDao

    companion object {
        const val NAME = "notes.db"

        private val seedOnCreate = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL("INSERT INTO folders (id, name) VALUES ($DEFAULT_FOLDER_ID, '$DEFAULT_FOLDER_NAME')")
            }
        }

        fun create(context: Context): NotesDatabase =
            Room.databaseBuilder(context, NotesDatabase::class.java, NAME)
                .addCallback(seedOnCreate)
                .build()
    }
}
