package com.aungheinmin.notes.data

import org.json.JSONException
import org.json.JSONObject
import java.security.MessageDigest

/**
 * A readable copy of the notes in My Drive: a "Notes" folder, one folder in it per app folder, and one `.txt` file
 * per note named after its title. Locked notes and notes in Recently deleted are left out. It only ever goes from
 * the app to Drive; restoring uses the hidden backup, which keeps what text files can't (colors, labels, rich text).
 *
 * Which Drive item belongs to which folder or note is kept in the hidden folder as [NAME], so every phone on the
 * account updates the same files instead of adding copies. Items someone deleted in Drive are made again. A note
 * that gets locked has its file deleted for good; one deleted in the app goes to Drive's trash.
 *
 * While there are locked notes, [README_NAME] in the top folder says where they went, so their absence here doesn't
 * read as lost notes. It names none of them and doesn't count them.
 */
class DriveMirror {
    private class Entry(val id: String, val parent: String, val name: String, val hash: String)

    /** Returns whether anything in My Drive had to change. */
    suspend fun sync(backup: Backup, files: DriveFiles, tree: DriveTree): Boolean {
        val stored = files.read(NAME)?.let { parse(String(it)) }
        val before = stored?.toJson()
        val manifest = stored ?: Manifest()
        try {
            syncInto(manifest, backup, tree)
        } finally {
            // Saved even after a failure part way, so the items made so far aren't made twice next time.
            val after = manifest.toJson()
            if (after != before) files.write(NAME, after.toByteArray(), "application/json")
        }
        return manifest.toJson() != before
    }

    /** Deletes the readable copies of notes that are now locked, for good. Returns whether there were any. */
    suspend fun removeLocked(uids: Set<String>, files: DriveFiles, tree: DriveTree): Boolean {
        val manifest = files.read(NAME)?.let { parse(String(it)) } ?: return false
        val found = manifest.notes.filterKeys { it in uids }
        if (found.isEmpty()) return false
        try {
            for ((uid, entry) in found) {
                tree.delete(entry.id)
                manifest.notes.remove(uid)
            }
        } finally {
            files.write(NAME, manifest.toJson().toByteArray(), "application/json")
        }
        return true
    }

    private suspend fun syncInto(m: Manifest, backup: Backup, tree: DriveTree) {
        val root = m.root?.takeIf { tree.isLive(it) } ?: run {
            m.folders.clear()
            m.notes.clear()
            tree.createFolder(ROOT_NAME, null).also { m.root = it }
        }

        val folderIds = mutableMapOf<String, String>()
        for (folder in backup.folders) {
            val known = m.folders[folder.uid]
            if (known != null && tree.isLive(known.id)) {
                if (known.name != folder.name) {
                    tree.updateMetadata(known.id, folder.name, null, null)
                    m.folders[folder.uid] = Entry(known.id, root, folder.name, "")
                }
                folderIds[folder.uid] = known.id
            } else {
                // Its files went to the trash with it, so they are made again in the new folder.
                if (known != null) m.notes.values.removeAll { it.parent == known.id }
                val id = tree.createFolder(folder.name, root)
                m.folders[folder.uid] = Entry(id, root, folder.name, "")
                folderIds[folder.uid] = id
            }
        }

        val visible = backup.notes.filter { !it.locked && it.deletedAt == null }
        val names = fileNames(visible)
        for (note in visible) {
            val parent = folderIds[note.folder] ?: folderIds.getValue(DEFAULT_FOLDER_UID)
            val name = names.getValue(note.uid)
            val bytes = note.body.toByteArray()
            val hash = sha256(bytes)
            val known = m.notes[note.uid]
            m.notes[note.uid] = try {
                if (known == null) throw DriveException(404)
                if (known.hash != hash) tree.updateFile(known.id, bytes, TEXT)
                if (known.name != name || known.parent != parent || known.hash != hash) {
                    tree.updateMetadata(known.id, name.takeIf { it != known.name }, known.parent, parent)
                }
                Entry(known.id, parent, name, hash)
            } catch (e: DriveException) {
                if (e.status != 404) throw e
                Entry(tree.createFile(name, parent, bytes, TEXT), parent, name, hash)
            }
        }

        val keep = visible.map { it.uid }.toSet()
        val locked = backup.notes.filter { it.locked }.map { it.uid }.toSet()
        m.notes.keys.filter { it !in keep }.forEach { uid ->
            val id = m.notes.remove(uid)!!.id
            // Drive's trash and its older file versions would keep a now-locked note readable.
            if (uid in locked) tree.delete(id) else tree.trash(id)
        }
        val folders = backup.folders.map { it.uid }.toSet()
        m.folders.keys.filter { it !in folders }.forEach { tree.trash(m.folders.remove(it)!!.id) }

        val readme = m.readme
        if (locked.isEmpty()) {
            readme?.let { tree.delete(it.id) }
            m.readme = null
            return
        }
        val bytes = README_TEXT.toByteArray()
        val hash = sha256(bytes)
        m.readme = try {
            if (readme == null || readme.parent != root) throw DriveException(404)
            if (!tree.isLive(readme.id)) tree.updateMetadata(readme.id, null, null, null)
            if (readme.hash != hash) tree.updateFile(readme.id, bytes, TEXT)
            Entry(readme.id, root, README_NAME, hash)
        } catch (e: DriveException) {
            if (e.status != 404) throw e
            Entry(tree.createFile(README_NAME, root, bytes, TEXT), root, README_NAME, hash)
        }
    }

    private class Manifest(
        var root: String? = null,
        val folders: MutableMap<String, Entry> = mutableMapOf(),
        val notes: MutableMap<String, Entry> = mutableMapOf(),
        var readme: Entry? = null,
    ) {
        fun toJson(): String = JSONObject()
            .put("format", 1)
            .put("root", root ?: JSONObject.NULL)
            .put("folders", entries(folders))
            .put("notes", entries(notes))
            .apply { readme?.let { put("readme", entry(it)) } }
            .toString()

        private fun entry(e: Entry) = JSONObject().put("id", e.id).put("parent", e.parent).put("name", e.name).put("hash", e.hash)

        private fun entries(map: Map<String, Entry>) = JSONObject().apply {
            map.forEach { (uid, e) -> put(uid, entry(e)) }
        }
    }

    private fun parse(json: String): Manifest? = try {
        val o = JSONObject(json)
        fun entry(e: JSONObject) = Entry(e.getString("id"), e.getString("parent"), e.getString("name"), e.getString("hash"))
        fun entries(key: String) = o.getJSONObject(key).let { map ->
            map.keys().asSequence().associateWith { entry(map.getJSONObject(it)) }.toMutableMap()
        }
        Manifest(
            if (o.isNull("root")) null else o.getString("root"),
            entries("folders"),
            entries("notes"),
            o.optJSONObject("readme")?.let(::entry),
        )
    } catch (e: JSONException) {
        // A damaged list only costs a fresh copy, so it isn't worth stopping the backup over.
        null
    }

    companion object {
        const val NAME = "drive-mirror.json"
        const val ROOT_NAME = "Notes"
        private const val TEXT = "text/plain; charset=UTF-8"
        const val README_NAME = "Locked notes - read me.txt"

        // In both of the app's languages, since this is written without knowing which one the reader uses.
        const val README_TEXT =
            "Your locked notes are backed up too, encrypted, in a hidden Notes app folder in this Google Drive. " +
                "They don't show up here, so nobody can read them in Drive. To open them on another phone, sign in " +
                "to Notes and enter your recovery key.\n\n" +
                "လော့ခ်ချထားသော မှတ်စုများကိုလည်း ဤ Google Drive ထဲရှိ မမြင်ရသော Notes app ဖိုင်တွဲတွင် " +
                "စာဝှက်၍ အရန်သိမ်းထားပါသည်။ ဤနေရာတွင် မပေါ်သောကြောင့် Drive ထဲတွင် မည်သူမျှ ဖတ်၍မရပါ။ " +
                "အခြားဖုန်းတွင် ဖွင့်ရန် Notes သို့ အကောင့်ဝင်ပြီး သင့် ပြန်ဖွင့်ကုဒ်ကို ထည့်ပါ။\n"

        /** Each note's file name: its title, made safe and unique within its folder, oldest note first. */
        fun fileNames(notes: List<BackupNote>): Map<String, String> {
            val names = mutableMapOf<String, String>()
            notes.groupBy { it.folder }.values.forEach { inFolder ->
                val used = mutableSetOf<String>()
                inFolder.sortedWith(compareBy({ it.createdAt }, { it.uid })).forEach { note ->
                    val base = noteTitle(note.body)
                        ?.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "-")
                        ?.take(80)
                        ?.trim()
                        ?.ifEmpty { null }
                        ?: "Untitled"
                    var name = base
                    var n = 2
                    while (!used.add(name.lowercase())) name = "$base (${n++})"
                    names[note.uid] = "$name.txt"
                }
            }
            return names
        }

        private fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
