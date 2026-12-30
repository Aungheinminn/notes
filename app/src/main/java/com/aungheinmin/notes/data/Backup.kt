package com.aungheinmin.notes.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class BackupFormatException(message: String) : Exception(message)

data class BackupFolder(val uid: String, val name: String)

data class BackupLabel(val uid: String, val name: String)

/** A note as stored: a locked note's [body] and [doc] stay sealed. [folder] and [labels] are uids. */
data class BackupNote(
    val uid: String,
    val folder: String,
    val body: String,
    val doc: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val changedAt: Long,
    val pinned: Boolean,
    val color: Int,
    val locked: Boolean,
    val deletedAt: Long?,
    val labels: List<String>,
    /** Null when it came from an app version that didn't know priority notes; a merge then keeps this phone's mark. */
    val priority: Boolean? = null,
    /** As in [Note.budget]; null when it came from an app version that didn't know budgets, as for [priority]. */
    val budget: Long? = null,
)

/**
 * A set of notes with the folders and labels they use. In Google Drive the locked notes are kept apart in
 * [LOCKED_NAME], so either part can be saved without the other; format 1 had everything in [NAME]. [vaultKeyId]
 * names the key pair that sealed the locked notes, or is null when there were none.
 */
data class Backup(
    val exportedAt: Long,
    val vaultKeyId: String?,
    val folders: List<BackupFolder>,
    val labels: List<BackupLabel>,
    val notes: List<BackupNote>,
) {
    val hasLockedNotes: Boolean get() = notes.any { it.locked }

    /** Everything but the locked notes. */
    fun withoutLocked() = copy(vaultKeyId = null, notes = notes.filter { !it.locked })

    /** The locked notes, with only the folders and labels they use. */
    fun onlyLocked() = keepNotes { it.locked }

    fun keepNotes(keep: (BackupNote) -> Boolean): Backup {
        val kept = notes.filter(keep)
        val folderUids = kept.map { it.folder }.toSet()
        val labelUids = kept.flatMap { it.labels }.toSet()
        return copy(
            vaultKeyId = vaultKeyId.takeIf { kept.any { it.locked } },
            folders = folders.filter { it.uid in folderUids },
            labels = labels.filter { it.uid in labelUids },
            notes = kept,
        )
    }

    /** Both together. A note in both, because it was locked or unlocked between two saves, keeps its later copy. */
    fun joinedWith(other: Backup): Backup {
        val (newer, older) = if (exportedAt >= other.exportedAt) this to other else other to this
        return Backup(
            exportedAt = newer.exportedAt,
            vaultKeyId = newer.vaultKeyId ?: older.vaultKeyId,
            folders = (newer.folders + older.folders).distinctBy { it.uid },
            labels = (newer.labels + older.labels).distinctBy { it.uid },
            notes = (newer.notes + older.notes)
                .sortedWith(compareByDescending<BackupNote> { it.changedAt }.thenByDescending { it.locked })
                .distinctBy { it.uid },
        )
    }

    /** True when the two differ at most in when they were made and in what order. */
    fun hasSameContent(other: Backup): Boolean = normalized() == other.normalized()

    /** Stays the same until something in it changes. */
    fun fingerprint(): String = MessageDigest.getInstance("SHA-256")
        .digest(normalized().copy(vaultKeyId = null).toJson().toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun normalized() = copy(
        exportedAt = 0,
        folders = folders.sortedBy { it.uid },
        labels = labels.sortedBy { it.uid },
        notes = notes.sortedBy { it.uid }.map {
            it.copy(labels = it.labels.sorted(), priority = it.priority.takeIf { p -> p == true }, budget = it.budget.takeIf { b -> b != 0L })
        },
    )

    fun toJson(): String = JSONObject()
        .put("format", FORMAT)
        .put("exportedAt", exportedAt)
        .put("vaultKeyId", vaultKeyId ?: JSONObject.NULL)
        .put("folders", JSONArray(folders.map { JSONObject().put("uid", it.uid).put("name", it.name) }))
        .put("labels", JSONArray(labels.map { JSONObject().put("uid", it.uid).put("name", it.name) }))
        .put("notes", JSONArray(notes.map { it.toJson() }))
        .toString()

    fun encode(): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(toJson().toByteArray()) }
        return out.toByteArray()
    }

    companion object {
        const val NAME = "notes-backup.json.gz"
        /** Where test builds kept the backup before last; deleted on the next backup. */
        const val PREVIOUS_NAME = "notes-backup.prev.json.gz"
        const val LOCKED_NAME = "locked-backup.json.gz"
        const val FORMAT = 2

        fun decode(bytes: ByteArray): Backup {
            val json = try {
                GZIPInputStream(ByteArrayInputStream(bytes)).use { String(it.readBytes()) }
            } catch (e: IOException) {
                throw BackupFormatException("Not a backup file: ${e.message}")
            }
            return parse(json)
        }

        fun parse(json: String): Backup = try {
            val o = JSONObject(json)
            val format = o.getInt("format")
            // A newer app may have added things this one would silently drop, so it doesn't guess.
            if (format > FORMAT) throw BackupFormatException("Made by a newer version of Notes (format $format)")
            Backup(
                exportedAt = o.getLong("exportedAt"),
                vaultKeyId = o.optString("vaultKeyId").takeIf { !o.isNull("vaultKeyId") && it.isNotEmpty() },
                folders = o.getJSONArray("folders").objects().map { BackupFolder(it.getString("uid"), it.getString("name")) },
                labels = o.getJSONArray("labels").objects().map { BackupLabel(it.getString("uid"), it.getString("name")) },
                notes = o.getJSONArray("notes").objects().map(::noteFromJson),
            )
        } catch (e: JSONException) {
            throw BackupFormatException("Not a backup file: ${e.message}")
        }

        private fun BackupNote.toJson(): JSONObject = JSONObject()
            .put("uid", uid)
            .put("folder", folder)
            .put("body", body)
            .put("doc", doc ?: JSONObject.NULL)
            .put("createdAt", createdAt)
            .put("updatedAt", updatedAt)
            .put("changedAt", changedAt)
            .put("pinned", pinned)
            .put("color", color)
            .put("locked", locked)
            .put("deletedAt", deletedAt ?: JSONObject.NULL)
            .put("labels", JSONArray(labels))
            .apply { priority?.let { put("priority", it) } }
            .apply { budget?.let { put("budget", it) } }

        private fun noteFromJson(o: JSONObject) = BackupNote(
            uid = o.getString("uid"),
            folder = o.getString("folder"),
            body = o.getString("body"),
            doc = if (o.isNull("doc")) null else o.getString("doc"),
            createdAt = o.getLong("createdAt"),
            updatedAt = o.getLong("updatedAt"),
            changedAt = o.getLong("changedAt"),
            pinned = o.getBoolean("pinned"),
            color = o.getInt("color"),
            locked = o.getBoolean("locked"),
            deletedAt = if (o.isNull("deletedAt")) null else o.getLong("deletedAt"),
            labels = o.getJSONArray("labels").let { a -> (0 until a.length()).map { a.getString(it) } },
            priority = if (o.has("priority")) o.getBoolean("priority") else null,
            budget = if (o.isNull("budget")) null else o.getLong("budget").coerceAtLeast(0),
        )

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
    }
}

enum class RestoreMode {
    /** Keeps this phone's notes and adds or updates from the backup, newest change winning. */
    MERGE,

    /** Makes this phone match the backup exactly. */
    REPLACE,
}

data class RestoreSummary(val added: Int, val updated: Int, val conflicts: Int)
