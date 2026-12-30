package com.aungheinmin.notes.data

/** The server side of `POST /api/sync` as the contract describes it, kept in memory. */
class FakeSyncServer(var pageSize: Int = 500) : SyncTransport {
    private class Stored(val key: String, val changedAt: Long, val seq: Long, val item: Any)

    private var seq = 0L
    private val rows = mutableMapOf<String, Stored>()
    private val tombs = mutableMapOf<String, Stored>()
    private var settings: Stored? = null

    val requests = mutableListOf<SyncRequest>()
    val bodies = mutableListOf<String>()
    val failures = ArrayDeque<Exception>()

    /** Requests it answers with an error, storing nothing from them. */
    var refuses: (SyncRequest) -> Boolean = { false }

    /** False is a server from before budgets, which drops them. */
    var knowsBudgets = true

    val notes: List<SyncNote> get() = rows.values.mapNotNull { it.item as? SyncNote }
    val folders: List<SyncFolder> get() = rows.values.mapNotNull { it.item as? SyncFolder }
    val labels: List<SyncLabel> get() = rows.values.mapNotNull { it.item as? SyncLabel }
    val tombstones: List<SyncDeleted> get() = tombs.values.map { it.item as SyncDeleted }
    val storedSettings: SyncSettings? get() = settings?.item as SyncSettings?
    val lastSeq: Long get() = seq

    /** Runs before a request is stored, for another phone to get in first. */
    var beforeStoring: suspend (SyncRequest) -> Unit = {}

    /** Runs once a request is stored, before its answer goes out; throwing here loses the answer. */
    var afterStoring: suspend (SyncRequest) -> Unit = {}

    override suspend fun post(token: String, body: String): String {
        failures.removeFirstOrNull()?.let { throw it }
        check(body.toByteArray().size <= 4_000_000) { "payload_too_large" }
        val request = SyncRequest.parse(body)
        check(request.itemCount <= 1000) { "bad_request" }
        check('\u0000' !in body) { "bad_request" }
        if (refuses(request)) throw AuthApiException(500, "internal_error")
        beforeStoring(request)
        requests += request
        bodies += body
        request.folders.forEach { upsert(SyncKind.FOLDER, it.uid, it.changedAt, it) }
        request.labels.forEach { upsert(SyncKind.LABEL, it.uid, it.changedAt, it) }
        request.notes.forEach { note ->
            val stored = rows["${SyncKind.NOTE}:${note.uid}"]?.item as? SyncNote
            val kept = note.copy(
                priority = note.priority ?: stored?.priority ?: false,
                budget = if (knowsBudgets) note.budget ?: stored?.budget ?: 0L else null,
            )
            upsert(SyncKind.NOTE, note.uid, note.changedAt, kept)
        }
        request.deleted.forEach { delete(it) }
        request.settings?.let { s ->
            if (s.changedAt > (storedSettings?.changedAt ?: -1)) settings = Stored("settings", s.changedAt, ++seq, s)
        }
        val newer = (rows.values + tombs.values + listOfNotNull(settings)).filter { it.seq > request.since }.sortedBy { it.seq }
        val page = newer.take(pageSize)
        afterStoring(request)
        return SyncResponse(
            cursor = page.lastOrNull()?.seq ?: request.since,
            more = newer.size > page.size,
            folders = page.mapNotNull { it.item as? SyncFolder },
            labels = page.mapNotNull { it.item as? SyncLabel },
            notes = page.mapNotNull { it.item as? SyncNote },
            deleted = page.mapNotNull { it.item as? SyncDeleted },
            settings = page.firstNotNullOfOrNull { it.item as? SyncSettings },
        ).toJson()
    }

    private fun upsert(kind: String, uid: String, changedAt: Long, item: Any) {
        val key = "$kind:$uid"
        tombs[key]?.let { if ((it.item as SyncDeleted).deletedAt >= changedAt) return }
        rows[key]?.let { if (it.changedAt >= changedAt) return }
        rows[key] = Stored(key, changedAt, ++seq, item)
        tombs.remove(key)
    }

    /** A deletion as if another phone had sent it. */
    fun delete(d: SyncDeleted) {
        val key = "${d.kind}:${d.uid}"
        val at = maxOf(d.deletedAt, (tombs[key]?.item as SyncDeleted?)?.deletedAt ?: Long.MIN_VALUE)
        tombs[key] = Stored(key, at, ++seq, d.copy(deletedAt = at))
        rows[key]?.let { if (it.changedAt <= d.deletedAt) rows.remove(key) }
        if (d.kind == SyncKind.LABEL) {
            // The label's note_labels rows go, but the notes themselves aren't written again.
            rows.replaceAll { _, row ->
                val note = row.item as? SyncNote
                if (note == null || d.uid !in note.labelUids) row else Stored(row.key, row.changedAt, row.seq, note.copy(labelUids = note.labelUids - d.uid))
            }
        }
    }
}
