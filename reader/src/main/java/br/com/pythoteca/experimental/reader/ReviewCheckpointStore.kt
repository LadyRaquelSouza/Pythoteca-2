package br.com.pythoteca.experimental.reader

import android.content.Context
import br.com.pythoteca.experimental.reader.assessment.AssessmentEvidence
import br.com.pythoteca.experimental.reader.assessment.AssessmentBinding
import br.com.pythoteca.experimental.reader.assessment.AssessmentContract
import android.util.AtomicFile
import java.io.*
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID

/** Local checkpoint envelope. Digest detects damage, not authenticity. */
internal object ReviewCheckpointCodec {
    const val MAX_BYTES = 14 * 1024 * 1024
    private val magic = "PYTHREV1".toByteArray(Charsets.US_ASCII)
    data class Saved(
        val sessionId: String,
        val publicationRevision: String,
        val activityIds: List<String>,
        val checkpoint: ReviewController.Checkpoint,
        val createdAt: Long = 0,
        val finishedAt: Long = 0
    )
    private fun validate(s: Saved) {
        require(UUID.fromString(s.sessionId).toString() == s.sessionId)
        require(s.publicationRevision.matches(Regex("[0-9a-f]{40}")))
        val c = s.checkpoint
        require(s.createdAt >= 0 && s.finishedAt >= 0)
        require(s.finishedAt == 0L || (c.finished && s.createdAt > 0 && s.finishedAt >= s.createdAt))
        require(c.version == 1 && c.contentDigest.matches(Regex("[0-9a-f]{64}")))
        require(s.activityIds.size in 1..50 && s.activityIds.toSet().size == s.activityIds.size)
        require(s.activityIds.all { it.matches(Regex("rev-[0-9]{4,12}")) })
        require(c.responses.size == s.activityIds.size && c.position in s.activityIds.indices)
        require(c.activityDigests.isEmpty() || (c.activityDigests.size == s.activityIds.size &&
            c.activityDigests.all { it.matches(Regex("[0-9a-f]{64}")) }))
        val evidence = c.responses.mapNotNull { it.assessmentEvidence }
        require(evidence.map { it.attemptId }.toSet().size == evidence.size)
        require(evidence.map { it.requestId }.toSet().size == evidence.size)
        if (evidence.isNotEmpty()) require(c.activityDigests.size == s.activityIds.size)
        c.responses.forEach {
            it.assessmentEvidence?.let { e ->
                require(it.result == ReviewController.Result.UNANSWERED && it.hintsShown == 0 &&
                    !it.solutionSeen && it.priorErrors.isEmpty())
                require(AssessmentBinding.responseDigest(it.draft) == e.responseDigest)
            }
            require(it.draft.length <= 65536 && it.hintsShown in 0..32)
            require(it.priorErrors.size <= ReviewController.MAX_PRIOR_ERRORS)
            require(it.priorErrors.isEmpty() || it.result != ReviewController.Result.SELF_REVIEWED)
            require(it.priorErrors.all { a -> a.optionId.matches(Regex("[A-Za-z0-9_-]{1,128}")) && a.hintsShown in 0..32 })
        }
    }
    private fun DataOutputStream.text(s: String) {
        val b = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(s))
        require(b.remaining() <= 262144)
        val raw = ByteArray(b.remaining())
        b.get(raw)
        writeInt(raw.size)
        write(raw)
    }
    private fun DataInputStream.text(max: Int): String {
        val n = readInt()
        require(n in 0..max && n <= available())
        val b = ByteArray(n)
        readFully(b)
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
    }
    private fun DataInputStream.flag(): Boolean = when (readUnsignedByte()) {
        0 -> false
        1 -> true
        else -> throw IllegalArgumentException("Invalid flag")
    }
    fun encode(saved: Saved): ByteArray {
        validate(saved)
        val buffer = ByteArrayOutputStream()
        val c = saved.checkpoint
        DataOutputStream(buffer).use { out ->
            out.write(magic)
            val version = if (c.responses.any { it.assessmentEvidence != null }) 5 else if (c.activityDigests.isNotEmpty()) 4 else if (c.responses.any { it.priorErrors.isNotEmpty() }) 3 else 2
            out.writeInt(version)
            out.writeLong(saved.createdAt)
            out.writeLong(saved.finishedAt)
            out.text(saved.sessionId)
            out.text(saved.publicationRevision)
            out.text(c.contentDigest)
            out.text(c.purpose.name)
            out.writeInt(c.position)
            out.writeBoolean(c.finished)
            out.writeInt(saved.activityIds.size)
            saved.activityIds.forEachIndexed { i, id ->
                val response = c.responses[i]
                out.text(id)
                if (version >= 4) out.text(c.activityDigests[i])
                out.text(response.draft)
                out.text(response.result.name)
                out.writeInt(response.hintsShown)
                out.writeBoolean(response.solutionSeen)
                if (version >= 3) {
                    out.writeInt(response.priorErrors.size)
                    response.priorErrors.forEach { attempt ->
                        out.text(attempt.optionId)
                        out.writeInt(attempt.hintsShown)
                        out.writeBoolean(attempt.solutionSeen)
                    }
                }
                if (version >= 5) {
                    val evidence = response.assessmentEvidence
                    out.writeBoolean(evidence != null)
                    evidence?.let { e ->
                        out.text(e.attemptId.toString()); out.text(e.requestId.toString())
                        out.writeLong(e.generation); out.writeInt(e.rubricRevision)
                        out.text(e.responseDigest); out.text(e.verdict.name)
                    }
                }
                require(buffer.size() <= MAX_BYTES - 32)
            }
        }
        val payload = buffer.toByteArray()
        return payload + MessageDigest.getInstance("SHA-256").digest(payload)
    }
    fun decode(bytes: ByteArray): Saved {
        require(bytes.size in 48..MAX_BYTES)
        val payload = bytes.copyOfRange(0, bytes.size - 32)
        require(MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(payload),
            bytes.copyOfRange(bytes.size - 32, bytes.size)))
        return DataInputStream(ByteArrayInputStream(payload)).use { input ->
            val header = ByteArray(8)
            input.readFully(header)
            require(header.contentEquals(magic))
            val version = input.readInt()
            require(version in 1..5)
            val createdAt = if (version >= 2) input.readLong() else 0L
            val finishedAt = if (version >= 2) input.readLong() else 0L
            val id = input.text(36)
            val revision = input.text(40)
            val digest = input.text(64)
            val purpose = ReviewSession.Purpose.valueOf(input.text(32))
            val position = input.readInt()
            val finished = input.flag()
            val count = input.readInt()
            require(count in 1..50)
            val ids = ArrayList<String>(count)
            val responses = ArrayList<ReviewController.Response>(count)
            val activityDigests = ArrayList<String>(count)
            repeat(count) {
                ids.add(input.text(16))
                if (version >= 4) activityDigests.add(input.text(64))
                val response = ReviewController.Response(input.text(262144),
                    ReviewController.Result.valueOf(input.text(32)), input.readInt(), input.flag())
                val attempts = if (version >= 3) {
                    val n = input.readInt()
                    require(n in 0..ReviewController.MAX_PRIOR_ERRORS)
                    java.util.List.copyOf(List(n) {
                        ReviewController.FailedAttempt(input.text(512), input.readInt(), input.flag())
                    })
                } else emptyList()
                val evidence = if (version >= 5 && input.flag()) {
                    fun uuid(): UUID {
                        val raw = input.text(36)
                        return UUID.fromString(raw).also { require(it.toString() == raw) }
                    }
                    AssessmentEvidence(uuid(), uuid(), input.readLong(), input.readInt(),
                        input.text(64), AssessmentContract.Verdict.valueOf(input.text(32)))
                } else null
                responses.add(response.copy(priorErrors = attempts, assessmentEvidence = evidence))
            }
            require(input.available() == 0)
            if (version == 5) require(responses.any { it.assessmentEvidence != null })
            Saved(id, revision, ids.toList(), ReviewController.Checkpoint(
                1, digest, purpose, position, finished, responses.toList(), activityDigests.toList()), createdAt, finishedAt).also { validate(it) }
        }
    }
    fun readBounded(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val n = input.read(chunk, 0, minOf(chunk.size, MAX_BYTES - out.size() + 1))
            if (n < 0) break
            require(n in 1..(MAX_BYTES - out.size()))
            out.write(chunk, 0, n)
        }
        return out.toByteArray()
    }
}

/** One checkpoint slot per store. Process-local serialization; worker thread only.
 * No public API, backup integration or production caller yet.
 */
internal class ReviewCheckpointStore(context: Context, name: String = "review-active-v1",
    private val budget: ArchiveBudget = ArchiveBudget(), private val storageRoot: File? = null) {
    data class ArchiveBudget(val sessions: Int = 1000, val bytes: Long = 64L * 1024 * 1024) {
        init { require(sessions in 1..1000 && bytes in 1..64L*1024*1024) }
    }
    data class ArchiveUsage(val sessions: Int, val bytes: Long)
    private data class Inventory(val ids: Set<String>, val usage: ArchiveUsage)
    class ArchiveFull : IOException("Review archive budget exhausted")
    private val legacyFile: File
    private val legacyArchive: File
    private val restoredRoot: File
    private val segmentRoot: File
    private val segments: ReviewSegmentRegistry get() = ReviewSegmentRegistry(
        if (restored() && (exists(File(restoredRoot,"set-layout")) || exists(File(restoredRoot,"segments")))) File(restoredRoot,"segments") else segmentRoot)
    private val file: AtomicFile get() = AtomicFile(if (restored()) File(restoredRoot,"active") else legacyFile)
    private val archiveDir: File get() = if (restored()) File(restoredRoot,"archive") else legacyArchive
    private data class CachedEntry(val digest: String, val entry: ReviewHistory.Entry)
    private var historyCache: Map<String,CachedEntry> = emptyMap()
    data class HistoryRead(val entries: List<ReviewHistory.Entry>, val usage: ArchiveUsage,
                           val decoded: Int, val reused: Int)

    init {
        require(name.matches(Regex("[a-z0-9-]{1,64}")))
        val root = storageRoot ?: context.applicationContext.noBackupFilesDir
        legacyFile = File(root,name)
        legacyArchive = File(root,"$name-archive")
        restoredRoot = File(root,"$name-restored")
        segmentRoot = File(root,"$name-segments")
    }

    private fun exists(path: File): Boolean = java.nio.file.Files.exists(path.toPath(),
        java.nio.file.LinkOption.NOFOLLOW_LINKS)
    private fun legacyEmpty(): Boolean =
        listOf(legacyFile,File(legacyFile.path+".bak"),File(legacyFile.path+".new")).none { exists(it) } &&
            (!exists(legacyArchive) || (java.nio.file.Files.isDirectory(legacyArchive.toPath(),
                java.nio.file.LinkOption.NOFOLLOW_LINKS) && legacyArchive.listFiles()?.isEmpty() == true))

    private fun restored(): Boolean {
        if (!exists(restoredRoot)) return false
        check(java.nio.file.Files.isDirectory(restoredRoot.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
        check(legacyEmpty()) { "Conflicting review roots" }
        val layout = File(restoredRoot,"set-layout")
        if (exists(layout)) {
            check(java.nio.file.Files.isRegularFile(layout.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
            check(layout.length() == 8L && layout.readText(Charsets.US_ASCII) == "PYTHSET1")
            check(java.nio.file.Files.isDirectory(File(restoredRoot,"segments").toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)) { "Restored segment namespace missing" }
        }
        if (exists(File(restoredRoot,"segments"))) {
            check(!exists(segmentRoot) || (java.nio.file.Files.isDirectory(segmentRoot.toPath(),
                java.nio.file.LinkOption.NOFOLLOW_LINKS) && segmentRoot.listFiles()?.isEmpty() == true)) { "Conflicting segment roots" }
        }
        check(java.nio.file.Files.isDirectory(File(restoredRoot,"archive").toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
        return true
    }

    /** Empty-destination only. Publish an entire verified tree by same-filesystem atomic rename.
     * No fallback to per-record publication. Interrupted preparations remain invisible.
     * All cooperating stores resolve the root under the same process-local lock.
     */
    fun restore(stage: ReviewRestoreStage): Boolean = synchronized(lock) {
        if (restored() || !legacyEmpty() || segments.registered().isNotEmpty()) return@synchronized false
        stage.verify()
        require(stage.receipt.archived <= budget.sessions)
        val transaction = java.nio.file.Files.createTempDirectory(
            restoredRoot.parentFile!!.toPath(),"review-promote-").toFile()
        try {
            val records = File(transaction,"records")
            check(records.mkdir())
            stage.copyTo(records)
            val archive = File(transaction,"archive")
            check(archive.mkdir())
            var bytes = 0L
            for (record in requireNotNull(records.listFiles())) {
                val target = if (record.name == "active") File(transaction,"active")
                    else File(archive,record.name).also { bytes += record.length() }
                java.nio.file.Files.move(record.toPath(),target.toPath())
            }
            check(records.delete())
            require(bytes <= budget.bytes)
            // Reconstruct from the exact tree to be published.
            val active = File(transaction,"active").takeIf { it.exists() }?.inputStream()?.use {
                ReviewCheckpointCodec.decode(ReviewCheckpointCodec.readBounded(it))
            }
            val archived = requireNotNull(archive.listFiles()).sortedBy { it.name }
            val receipt = ReviewHistoryBackup.write(object : OutputStream() {
                override fun write(b: Int) {}
                override fun write(b: ByteArray, off: Int, len: Int) {}
            },archived.size,active) { index ->
                requireNotNull(readArchive(AtomicFile(archived[index])))
            }
            require(receipt == stage.receipt)
            check(!exists(restoredRoot) && legacyEmpty())
            java.nio.file.Files.move(transaction.toPath(),restoredRoot.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            historyCache = emptyMap()
            check(restored())
            true
        } finally {
            if (transaction.exists()) check(transaction.deleteRecursively()) { "Cannot clean restore transaction" }
        }
    }
    /** Restore a complete set in a physically empty destination. All parts are
     * staged and verified before a single same-filesystem publication.
     */
    fun restoreSet(source: InputStream): Boolean = synchronized(lock) {
        if (restored() || !legacyEmpty() || exists(segmentRoot)) return@synchronized false
        val parent = restoredRoot.parentFile!!
        val scratch = java.nio.file.Files.createTempDirectory(parent.toPath(),"review-set-restore-").toFile()
        try {
            val parts = File(scratch,"parts").also { check(it.mkdir()) }
            val receipt = ReviewBackupSet.extract(source,parts)
            require(receipt.local.archived <= budget.sessions)
            val transaction = File(scratch,"tree").also { check(it.mkdir()) }
            val archive = File(transaction,"archive").also { check(it.mkdir()) }
            val local = ArrayList<ReviewHistory.Entry>()
            var active: ReviewCheckpointCodec.Saved? = null
            var archivedBytes = 0L
            val localReceipt = File(parts,"local").inputStream().use { input ->
                ReviewHistoryBackup.parse(input) { saved,isActive ->
                    val bytes = ReviewCheckpointCodec.encode(saved)
                    if (isActive) active = saved else {
                        archivedBytes = Math.addExact(archivedBytes,bytes.size.toLong())
                        require(archivedBytes <= budget.bytes)
                        local.add(ReviewHistory.entry(saved))
                    }
                    val target = if (isActive) File(transaction,"active") else File(archive,saved.sessionId)
                    check(target.createNewFile())
                    FileOutputStream(target).use { out -> out.write(bytes); out.fd.sync() }
                }
            }
            require(localReceipt == receipt.local)
            val registry = ReviewSegmentRegistry(File(transaction,"segments"))
            for (id in receipt.segments) {
                val imported = File(parts,"$id.segment").inputStream().use { registry.register(it,local) }
                require(imported == id)
            }
            // Always create the segment namespace, even for an empty set.
            val segmentDirectory = File(transaction,"segments")
            check(segmentDirectory.isDirectory || segmentDirectory.mkdir())
            FileOutputStream(File(transaction,"set-layout")).use { out ->
                out.write("PYTHSET1".toByteArray(Charsets.US_ASCII)); out.fd.sync()
            }
            val unified = ReviewUnifiedHistory.merge(local,registry.history()).entries
            active?.let { saved ->
                val duplicate = unified.singleOrNull { it.sessionId == saved.sessionId }
                require(duplicate == null || (saved.checkpoint.finished && duplicate == ReviewHistory.entry(saved)))
            }
            val sink = object : OutputStream() {
                override fun write(b: Int) {}
                override fun write(b: ByteArray, off: Int, len: Int) {}
            }
            val archived = requireNotNull(archive.listFiles()).sortedBy { it.name }
            val restoredActive = File(transaction,"active").takeIf { it.exists() }?.inputStream()?.use {
                ReviewCheckpointCodec.decode(ReviewCheckpointCodec.readBounded(it))
            }
            val checked = ReviewBackupSet.write(sink,scratch,registry.registered(),{ out ->
                ReviewHistoryBackup.write(out,archived.size,restoredActive) { index ->
                    requireNotNull(readArchive(AtomicFile(archived[index])))
                }
            },{ id,out -> registry.copyRegistered(id,out) })
            require(checked == receipt)
            check(!exists(restoredRoot) && legacyEmpty() && !exists(segmentRoot))
            java.nio.file.Files.move(transaction.toPath(),restoredRoot.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            historyCache = emptyMap()
            check(restored())
            true
        } finally {
            check(scratch.deleteRecursively()) { "Cannot clean backup-set restore scratch" }
        }
    }

    fun load(): ReviewCheckpointCodec.Saved? = synchronized(lock) { read() }
    private fun read(): ReviewCheckpointCodec.Saved? {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return null
        return file.openRead().use { ReviewCheckpointCodec.decode(ReviewCheckpointCodec.readBounded(it)) }
    }
    /** Compare previous state to prevent stale writers and accidental session replacement.
     * Failure or corruption is not interpreted as an empty slot.
     */
    fun save(expected: ReviewCheckpointCodec.Saved?, next: ReviewCheckpointCodec.Saved): Boolean = synchronized(lock) {
        val encoded = ReviewCheckpointCodec.encode(next)
        val current = read()
        if (current != expected) return@synchronized false
        if (current != null) {
            require(current.sessionId == next.sessionId && current.publicationRevision == next.publicationRevision &&
                current.activityIds == next.activityIds && current.checkpoint.contentDigest == next.checkpoint.contentDigest &&
                current.checkpoint.purpose == next.checkpoint.purpose && current.createdAt == next.createdAt)
            require(!current.checkpoint.finished || current == next)
            require(current.checkpoint.activityDigests.isEmpty() || current.checkpoint.activityDigests == next.checkpoint.activityDigests)
            current.checkpoint.responses.zip(next.checkpoint.responses).forEach { (old,new) ->
                require(new.priorErrors.take(old.priorErrors.size) == old.priorErrors)
                if (old.assessmentEvidence != null) require(new == old) { "Experimental assessment evidence is frozen" }
                if (new.priorErrors.size == old.priorErrors.size && old.result == ReviewController.Result.INCORRECT) {
                    require(new.result == old.result && new.draft == old.draft)
                }
                if (new.priorErrors.size != old.priorErrors.size) {
                    require(old.result == ReviewController.Result.INCORRECT && new.result == ReviewController.Result.UNANSWERED &&
                        new.priorErrors == old.priorErrors + ReviewController.FailedAttempt(old.draft,old.hintsShown,old.solutionSeen))
                }
            }
        }
        val stream = file.startWrite()
        try {
            stream.write(encoded)
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        // Android AtomicFile may log rather than throw some rename errors.
        read() == next
    }
    /** Preserve a completed checkpoint before releasing its active slot.
     * A retry after interruption between copy and deletion is idempotent.
     * Worker-thread only; all callers must be in the same process.
     */
    fun archive(expected: ReviewCheckpointCodec.Saved): Boolean = synchronized(lock) {
        require(expected.checkpoint.finished)
        val bytes = ReviewCheckpointCodec.encode(expected)
        val current = read()
        if (current != null && current != expected) return@synchronized false
        val target = AtomicFile(File(archiveDir, expected.sessionId))
        val existing = readArchive(target)
        if (existing != null) {
            require(existing == expected) { "Archive identity conflict" }
        } else {
            if (current == null) return@synchronized false
            val inventory = inventory()
            // Charge even interrupted temporary files; never evict old sessions.
            if ((expected.sessionId !in inventory.ids && inventory.usage.sessions >= budget.sessions) ||
                bytes.size.toLong() > budget.bytes - inventory.usage.bytes) throw ArchiveFull()
            check(archiveDir.isDirectory || archiveDir.mkdirs()) { "Cannot create archive directory" }
            val stream = target.startWrite()
            try {
                stream.write(bytes)
                stream.fd.sync()
                target.finishWrite(stream)
            } catch (e: Exception) {
                target.failWrite(stream)
                throw e
            }
            if (readArchive(target) != expected) return@synchronized false
        }
        if (current != null) file.delete()
        read() == null && readArchive(target) == expected
    }

    fun loadArchived(sessionId: String): ReviewCheckpointCodec.Saved? = synchronized(lock) {
        require(UUID.fromString(sessionId).toString() == sessionId)
        readArchive(AtomicFile(File(archiveDir, sessionId)))
    }

    /** Internal proof for terminal assessment replacement. Local and registered
     * segment copies must agree; missing, incomplete or corrupted data is not
     * permission to release the operational slot. Not a UI/history projection.
     */
    fun loadArchivedForAssessment(sessionId: String): ReviewCheckpointCodec.Saved? = synchronized(lock) {
        require(UUID.fromString(sessionId).toString() == sessionId)
        val target = File(archiveDir, sessionId)
        val sidecars = listOf(target, File(target.path + ".bak"), File(target.path + ".new"))
        require(sidecars.all { !exists(it) ||
            java.nio.file.Files.isRegularFile(it.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS) })
        val local = readArchive(AtomicFile(target))
        if (local == null) require(sidecars.none { exists(it) }) { "Unconfirmed archived checkpoint" }
        val segmented = segments.loadArchived(sessionId, history())
        require(local == null || segmented == null || local == segmented) { "Archive copies disagree" }
        local ?: segmented
    }

    /** Metadata-only inventory; counts physical files including recovery sidecars. */
    private fun inventory(directory: File = archiveDir): Inventory {
        if (!directory.exists()) return Inventory(emptySet(), ArchiveUsage(0,0))
        check(java.nio.file.Files.isDirectory(directory.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
        val ids = sortedSetOf<String>()
        var totalBytes = 0L
        java.nio.file.Files.newDirectoryStream(directory.toPath()).use { entries ->
            var count = 0
            for (entry in entries) {
                require(++count <= 2048) { "Archive scan limit" }
                val name = entry.fileName.toString()
                val id = name.removeSuffix(".bak").removeSuffix(".new")
                require(UUID.fromString(id).toString() == id &&
                    name in setOf(id, "$id.bak", "$id.new") &&
                    java.nio.file.Files.isRegularFile(entry, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                ids.add(id)
                totalBytes = Math.addExact(totalBytes, java.nio.file.Files.size(entry))
            }
        }
        return Inventory(ids, ArchiveUsage(ids.size,totalBytes))
    }

    /** Export a bounded standalone segment without changing the live store.
     * Explicit UUID selection, no active record, no pruning. A receipt is not
     * permission to delete the source. Segments remain compatible with PYTHRBK1.
     */
    fun exportSegment(sessionIds: Set<String>, destination: OutputStream): ReviewHistoryBackup.Receipt = synchronized(lock) {
        require(sessionIds.size in 1..1000)
        require(sessionIds.all { UUID.fromString(it).toString() == it })
        val ids = sessionIds.sorted()
        val available = inventory()
        require(available.ids.containsAll(ids))
        val active = read()
        require(active == null || active.sessionId !in sessionIds) { "Active archive transition" }
        // Validate the selection and its encoded size before writing any output.
        var bytes = 0L
        for (id in ids) {
            val saved = requireNotNull(readArchive(AtomicFile(File(archiveDir,id))))
            bytes = Math.addExact(bytes,ReviewCheckpointCodec.encode(saved).size.toLong())
            require(bytes <= 64L*1024*1024)
        }
        ReviewHistoryBackup.write(destination,ids.size,null) { index ->
            requireNotNull(readArchive(AtomicFile(File(archiveDir,ids[index]))))
        }
    }

    /** Explicit transfer of archived records into a verified registered segment.
     * Copy/register/readback first, then remove only identical redundant copies.
     * An interrupted deletion leaves duplicates, which unified history deduplicates.
     * Retry with the same segment ID and remaining local UUIDs is safe.
     */
    fun transferArchived(sessionIds: Set<String>): String = synchronized(lock) {
        val ids = sessionIds.toSet()
        require(ids.isNotEmpty() && ids.size <= 1000)
        val temp = java.nio.file.Files.createTempFile(legacyFile.parentFile!!.toPath(),
            "review-transfer-",".tmp").toFile()
        try {
            FileOutputStream(temp).use { out ->
                exportSegment(ids,out)
                out.fd.sync()
            }
            val id = temp.inputStream().use { registerSegment(it) }
            releaseRedundant(id,ids)
            id
        } finally {
            if (temp.exists()) check(temp.delete())
        }
    }

    /** No external receipt suffices: all records must still be locally registered
     * and the entire unified view must be valid before removing redundant files.
     */
    fun releaseRedundant(segmentId: String, sessionIds: Set<String>): Int = synchronized(lock) {
        val ids = sessionIds.toSet()
        require(ids.size in 1..1000 && ids.all { UUID.fromString(it).toString() == it })
        val entries = segments.seal()
        val registered = segments.registered()
        require(segmentId in registered)
        val replacement = entries[registered.indexOf(segmentId)].associateBy { it.sessionId }
        require(replacement.keys.containsAll(ids))
        val local = history()
        val before = ReviewUnifiedHistory.merge(local,entries).entries
        val active = read()
        require(active == null || active.sessionId !in ids)
        val targets = ids.sorted().mapNotNull { id ->
            val target = AtomicFile(File(archiveDir,id))
            val saved = readArchive(target)
            if (saved == null) {
                // Already transferred is fine; unresolved sidecars are not.
                require(listOf(target.baseFile,File(target.baseFile.path+".bak"),
                    File(target.baseFile.path+".new")).none { exists(it) })
                null
            } else {
                require(ReviewHistory.entry(saved) == replacement.getValue(id))
                target
            }
        }
        // Verify the whole proposed operation before the first deletion.
        for (target in targets) {
            target.delete()
            check(listOf(target.baseFile,File(target.baseFile.path+".bak"),
                File(target.baseFile.path+".new")).none { exists(it) })
        }
        historyCache = emptyMap()
        check(recommendationHistory() == before)
        targets.size
    }

    fun archiveUsage(): ArchiveUsage = synchronized(lock) { inventory().usage }

    data class Capacity(val usage: ArchiveUsage, val limit: ArchiveBudget, val activeFinished: Boolean,
                        val activeBytes: Int, val canArchiveActive: Boolean)
    fun capacity(): Capacity = synchronized(lock) {
        val inventory = inventory()
        val active = read()
        val bytes = if (active == null) 0 else ReviewCheckpointCodec.encode(active).size
        val finished = active?.checkpoint?.finished == true
        val alreadyCopied = if (finished && active != null)
            readArchive(AtomicFile(File(archiveDir,active.sessionId))) == active else false
        Capacity(inventory.usage,budget,finished,bytes,finished && (alreadyCopied ||
            (active != null && (active.sessionId in inventory.ids || inventory.usage.sessions < budget.sessions) &&
                bytes.toLong() <= budget.bytes - inventory.usage.bytes)))
    }

    /** Caller owns the destination and must discard incomplete output on failure.
     * Includes the active slot; an interrupted archive copy is exported once.
     * No deletion or import side effects.
     */
    fun exportTo(destination: OutputStream): ReviewHistoryBackup.Receipt = synchronized(lock) {
        require(segments.registered().isEmpty()) { "Use complete segmented backup" }
        exportLocal(destination)
    }

    /** Full snapshot, including the active slot and every registered segment. */
    fun exportSet(destination: OutputStream): ReviewBackupSet.Receipt = synchronized(lock) {
        val unified = recommendationHistory()
        val active = read()
        if (active != null) {
            val duplicate = unified.singleOrNull { it.sessionId == active.sessionId }
            require(duplicate == null || (active.checkpoint.finished &&
                duplicate == ReviewHistory.entry(active)))
        }
        ReviewBackupSet.write(destination,legacyFile.parentFile!!,segments.registered(),
            { exportLocal(it) }, { id,out -> segments.copyRegistered(id,out) })
    }

    private fun exportLocal(destination: OutputStream): ReviewHistoryBackup.Receipt {
        val inventory = inventory()
        require(inventory.usage.sessions <= 1000 && inventory.usage.bytes <= 64L*1024*1024)
        val active = read()
        val ids = inventory.ids.filter { id ->
            val target = File(archiveDir,id)
            target.exists() || File(target.path + ".bak").exists()
        }
        val duplicate = active != null && active.sessionId in ids
        if (duplicate) require(readArchive(AtomicFile(File(archiveDir,active!!.sessionId))) == active)
        val archived = ids.filter { !duplicate || it != active?.sessionId }
        return ReviewHistoryBackup.write(destination,archived.size,active) { index ->
            requireNotNull(readArchive(AtomicFile(File(archiveDir,archived[index]))))
        }
    }

    /** Reuse only projections whose entire on-disk envelope still matches.
     * Metadata alone cannot detect same-length corruption or restored timestamps.
     * Cache is process-local and disposable; a failed scan publishes nothing.
     */
    fun history(): List<ReviewHistory.Entry> = historyRead().entries

    fun registerSegment(source: InputStream): String = synchronized(lock) {
        segments.register(source,history())
    }

    fun registeredSegments(): List<String> = synchronized(lock) { segments.registered() }

    data class StorageStatus(val local: ArchiveUsage, val registeredSegments: Int,
        val uniqueSessions: Int, val sessionLimit: Int, val segmentLimit: Int,
        val segmentBytes: Long, val belowGlobalSessionLimit: Boolean)

    /** Verified global occupancy, not a guarantee of physical free space. */
    fun storageStatus(): StorageStatus = synchronized(lock) {
        val unified = recommendationHistory()
        val registered = segments.registered()
        StorageStatus(inventory().usage,registered.size,unified.size,
            ReviewUnifiedHistory.MAX_SESSIONS,ReviewUnifiedHistory.MAX_SEGMENTS,
            segments.registeredBytes(),unified.size < ReviewUnifiedHistory.MAX_SESSIONS)
    }

    fun recommendationHistory(): List<ReviewHistory.Entry> = synchronized(lock) {
        ReviewUnifiedHistory.merge(history(),segments.history()).entries
    }

    /** Caller explicitly supplies segment streams from trusted personal storage.
     * No source is registered or retained by this read-only operation.
     */
    fun unifiedHistory(segments: List<() -> InputStream>): ReviewUnifiedHistory.Result = synchronized(lock) {
        require(segments.size <= ReviewUnifiedHistory.MAX_SEGMENTS)
        val local = history()
        val external = segments.map { open ->
            open().use { ReviewHistoryBackup.segmentHistory(it) }
        }
        ReviewUnifiedHistory.merge(local,external)
    }

    fun historyRead(): HistoryRead = synchronized(lock) {
        val inventory = inventory()
        require(inventory.usage.sessions <= budget.sessions && inventory.usage.bytes <= budget.bytes) {
            "Archive read budget"
        }
        val next = HashMap<String,CachedEntry>()
        var decoded = 0
        var reused = 0
        try {
            for (id in inventory.ids) {
                val target = AtomicFile(File(archiveDir,id))
                if (!target.baseFile.exists() && !File(target.baseFile.path + ".bak").exists()) continue
                val bytes = target.openRead().use { ReviewCheckpointCodec.readBounded(it) }
                val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it.toInt() and 255) }
                val cached = historyCache[id]
                if (cached != null && cached.digest == digest) {
                    next[id] = cached
                    reused++
                } else {
                    val saved = ReviewCheckpointCodec.decode(bytes)
                    require(saved.checkpoint.finished && saved.sessionId == id)
                    next[id] = CachedEntry(digest,ReviewHistory.entry(saved))
                    decoded++
                }
            }
            val entries = java.util.List.copyOf(next.values.map { it.entry }
                .sortedWith(compareByDescending<ReviewHistory.Entry> { it.finishedAt }.thenBy { it.sessionId }))
            historyCache = java.util.Map.copyOf(next)
            HistoryRead(entries,inventory.usage,decoded,reused)
        } catch (e: Exception) {
            historyCache = emptyMap()
            throw e
        }
    }

    private fun readArchive(target: AtomicFile): ReviewCheckpointCodec.Saved? {
        if (!target.baseFile.exists() && !File(target.baseFile.path + ".bak").exists()) return null
        val saved = target.openRead().use { ReviewCheckpointCodec.decode(ReviewCheckpointCodec.readBounded(it)) }
        require(saved.checkpoint.finished && saved.sessionId == target.baseFile.name)
        return saved
    }

    companion object { private val lock = ReviewIntegratedBackup.storageLock }
}
