package br.com.pythoteca.experimental.reader

import android.content.Context
import android.util.AtomicFile
import java.io.*
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID

/** Private plaintext checkpoint. Digest detects corruption, not authenticity. */
internal object ReviewNumericCodec {
    const val MAX_BYTES = 2*1024*1024
    private val magic = "PYTHNUM1".toByteArray(Charsets.US_ASCII)
    data class Saved(val sessionId: String, val generation: Long,
                     val attempt: ReviewNumericAttempt.Snapshot)

    private fun validate(saved: Saved) {
        require(UUID.fromString(saved.sessionId).toString() == saved.sessionId)
        require(saved.generation >= 0)
        ReviewNumericAttempt.restore(saved.attempt)
    }
    private fun DataOutputStream.text(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeInt(bytes.size)
        write(bytes)
    }
    private fun DataInputStream.text(max: Int): String {
        val count = readInt()
        require(count in 0..max*4 && count <= available())
        val bytes = ByteArray(count)
        readFully(bytes)
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes)).toString().also { require(it.length <= max) }
    }
    fun encode(saved: Saved): ByteArray {
        validate(saved)
        val buffer = ByteArrayOutputStream()
        val a = saved.attempt
        DataOutputStream(buffer).use { out ->
            out.write(magic)
            out.writeInt(1)
            out.text(saved.sessionId)
            out.writeLong(saved.generation)
            out.writeInt(a.version)
            out.writeInt(a.spec.version)
            out.writeInt(a.spec.family.sourceBase)
            out.writeInt(a.spec.family.targetBase)
            out.writeInt(a.spec.family.width)
            out.writeInt(a.spec.value)
            out.text(a.answer)
            out.text(a.notes)
            out.text(a.status.name)
            out.writeBoolean(a.finished)
            out.writeInt(a.priorErrors.size)
            a.priorErrors.forEach { out.text(it.answer); out.text(it.notes) }
        }
        val payload = buffer.toByteArray()
        require(payload.size <= MAX_BYTES-32)
        return payload+MessageDigest.getInstance("SHA-256").digest(payload)
    }
    fun decode(bytes: ByteArray): Saved {
        require(bytes.size in 48..MAX_BYTES)
        val payload = bytes.copyOfRange(0,bytes.size-32)
        require(MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(payload),
            bytes.copyOfRange(bytes.size-32,bytes.size)))
        return DataInputStream(ByteArrayInputStream(payload)).use { input ->
            val header = ByteArray(8)
            input.readFully(header)
            require(header.contentEquals(magic) && input.readInt() == 1)
            val id = input.text(36)
            val generation = input.readLong()
            val version = input.readInt()
            val specVersion = input.readInt()
            val family = ReviewNumeric.Family(input.readInt(),input.readInt(),input.readInt())
            val spec = ReviewNumeric.Spec(specVersion,family,input.readInt())
            val answer = input.text(ReviewNumericAttempt.MAX_ANSWER)
            val notes = input.text(ReviewNumericAttempt.MAX_NOTES)
            val status = ReviewNumericAttempt.Status.valueOf(input.text(16))
            val finished = when (input.readUnsignedByte()) {
                0 -> false
                1 -> true
                else -> error("Invalid flag")
            }
            val count = input.readInt()
            require(count in 0..ReviewNumericAttempt.MAX_PRIOR_ERRORS)
            val errors = List(count) {
                ReviewNumericAttempt.Failed(input.text(ReviewNumericAttempt.MAX_ANSWER),
                    input.text(ReviewNumericAttempt.MAX_NOTES))
            }
            require(input.available() == 0)
            Saved(id,generation,ReviewNumericAttempt.Snapshot(version,spec,answer,notes,status,
                java.util.List.copyOf(errors),finished)).also { validate(it) }
        }
    }
}

/** Experimental single active numeric slot. Process-local lock; worker thread only.
 * Completed resolutions are copied and verified before releasing the active slot.
 */
internal class ReviewNumericStore(context: Context, name: String = "review-numeric-active-v1",
    private val archiveLimit: Int = 1000, private val archiveBytes: Long = 64L*1024*1024,
    private val storageRoot: File? = null) {
    private val legacyFile: File
    private val legacyArchive: File
    private val restoredRoot: File
    private val file: AtomicFile get() = AtomicFile(if (restored()) File(restoredRoot,"active") else legacyFile)
    private val roundFile: AtomicFile get() = AtomicFile(if (restored())
        File(restoredRoot,"round") else File(legacyFile.path+"-round"))
    private val archiveDir: File get() = if (restored()) File(restoredRoot,"archive") else legacyArchive
    init {
        require(name.matches(Regex("[a-z0-9-]{1,64}")))
        require(archiveLimit in 1..1000 && archiveBytes in 1..64L*1024*1024)
        val root = storageRoot ?: context.applicationContext.noBackupFilesDir
        legacyFile = File(root,name)
        legacyArchive = File(root,"$name-archive")
        restoredRoot = File(root,"$name-restored")
    }
    private fun read(target: AtomicFile = file): ReviewNumericCodec.Saved? {
        val base = target.baseFile
        val bak = File(base.path+".bak")
        val pending = File(base.path+".new")
        val noFollow = java.nio.file.LinkOption.NOFOLLOW_LINKS
        fun exists(f: File) = java.nio.file.Files.exists(f.toPath(),noFollow)
        if (!exists(base) && !exists(bak)) {
            check(!exists(pending)) { "Uncommitted numeric checkpoint" }
            return null
        }
        require(listOf(base,bak,pending).all {
            !exists(it) || java.nio.file.Files.isRegularFile(it.toPath(),noFollow)
        })
        return target.openRead().use { ReviewNumericCodec.decode(it.readNBytes(ReviewNumericCodec.MAX_BYTES+1)) }
    }
    fun load(): ReviewNumericCodec.Saved? = synchronized(lock) { read() }

    fun start(spec: ReviewNumeric.Spec): ReviewNumericCodec.Saved? = synchronized(lock) {
        if (read() != null || readRound() != null) return@synchronized null
        val saved = ReviewNumericCodec.Saved(UUID.randomUUID().toString(),0,
            ReviewNumericAttempt(spec).snapshot())
        write(saved)
        saved
    }
    sealed interface Action {
        data class Answer(val value: String): Action
        data class Notes(val value: String): Action
        data class Draft(val answer: String,val notes: String): Action
        data object Submit: Action
        data object Retry: Action
        data object Finish: Action
    }
    data class Update(val saved: ReviewNumericCodec.Saved,
                      val submission: ReviewNumericAttempt.Submission? = null)
    /** Reconstruct and apply exactly one legal transition to a private candidate.
     * Publish only after durable file write and readback; stale callers are rejected.
     */
    fun apply(expected: ReviewNumericCodec.Saved, action: Action): Update? = synchronized(lock) {
        val current = read() ?: return@synchronized null
        if (current != expected || current.generation == Long.MAX_VALUE) return@synchronized null
        val attempt = ReviewNumericAttempt.restore(current.attempt)
        var submission: ReviewNumericAttempt.Submission? = null
        val accepted = when (action) {
            is Action.Answer -> attempt.answer(action.value)
            is Action.Notes -> attempt.notes(action.value)
            is Action.Draft -> attempt.answer(action.answer) && attempt.notes(action.notes)
            Action.Submit -> {
                submission = attempt.submit()
                submission != ReviewNumericAttempt.Submission.REJECTED
            }
            Action.Retry -> attempt.retry()
            Action.Finish -> if (current.attempt.finished) false else { attempt.finish(); true }
        }
        if (!accepted) return@synchronized null
        val snapshot = attempt.snapshot()
        if (snapshot == current.attempt) return@synchronized Update(current,submission)
        val next = current.copy(generation=current.generation+1,attempt=snapshot)
        write(next)
        Update(next,submission)
    }
    private fun write(saved: ReviewNumericCodec.Saved, target: AtomicFile = file) {
        val bytes = ReviewNumericCodec.encode(saved)
        val stream = target.startWrite()
        try {
            stream.write(bytes)
            stream.fd.sync()
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
        check(read(target) == saved) { "Numeric checkpoint readback failed" }
    }
    private fun exists(f: File): Boolean = java.nio.file.Files.exists(f.toPath(),
        java.nio.file.LinkOption.NOFOLLOW_LINKS)

    private fun legacyEmpty(): Boolean =
        listOf(legacyFile,File(legacyFile.path+".bak"),File(legacyFile.path+".new"),
            File(legacyFile.path+"-round"),File(legacyFile.path+"-round.bak"),
            File(legacyFile.path+"-round.new")).none { exists(it) } &&
            (!exists(legacyArchive) || (java.nio.file.Files.isDirectory(legacyArchive.toPath(),
                java.nio.file.LinkOption.NOFOLLOW_LINKS) && legacyArchive.listFiles()?.isEmpty() == true))

    private fun restored(): Boolean {
        if (!exists(restoredRoot)) return false
        require(java.nio.file.Files.isDirectory(restoredRoot.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
        check(legacyEmpty()) { "Conflicting numeric storage roots" }
        check(java.nio.file.Files.isDirectory(File(restoredRoot,"archive").toPath(),
            java.nio.file.LinkOption.NOFOLLOW_LINKS))
        return true
    }

    /** Complete numeric namespace, including interrupted archive duplicates only once. */
    fun exportTo(destination: OutputStream): ReviewNumericBackup.Receipt = synchronized(lock) {
        val round = readRound()
        val usage = inventory()
        require(usage.ids.size <= 1000 && usage.bytes <= 64L*1024*1024)
        val active = read()
        val ids = usage.ids.sorted()
        for (id in ids) {
            val saved = requireNotNull(archived(id))
            if (id == active?.sessionId) require(saved == active)
        }
        val selected = ids.filter { it != active?.sessionId }
        ReviewNumericBackup.write(destination,selected.size,active,round) { index ->
            requireNotNull(archived(selected[index]))
        }
    }

    /** Publish complete verified tree, only into a physically empty destination. */
    fun restoreFrom(source: InputStream): Boolean = synchronized(lock) {
        if (restored() || !legacyEmpty()) return@synchronized false
        val transaction = java.nio.file.Files.createTempDirectory(legacyFile.parentFile!!.toPath(),
            "numeric-restore-").toFile()
        try {
            val archive = File(transaction,"archive").also { check(it.mkdir()) }
            var total = 0L
            var count = 0
            val receipt = ReviewNumericBackup.parse(source) { saved,active ->
                val bytes = ReviewNumericCodec.encode(saved)
                if (!active) {
                    require(++count <= archiveLimit)
                    total = Math.addExact(total,bytes.size.toLong())
                    require(total <= archiveBytes)
                }
                val target = if (active) File(transaction,"active") else File(archive,saved.sessionId)
                check(target.createNewFile())
                FileOutputStream(target).use { out -> out.write(bytes); out.fd.sync() }
            }
            receipt.round?.let { round ->
                FileOutputStream(File(transaction,"round")).use { out ->
                    out.write(ReviewNumericRoundState.encode(round)); out.fd.sync()
                }
            }
            val archived = requireNotNull(archive.listFiles()).sortedBy { it.name }
            val active = read(AtomicFile(File(transaction,"active")))
            val sink = object : OutputStream() {
                override fun write(b: Int) {}
                override fun write(b: ByteArray,off: Int,len: Int) {}
            }
            val checked = ReviewNumericBackup.write(sink,archived.size,active,
                File(transaction,"round").takeIf { it.exists() }?.let {
                    ReviewNumericRoundState.decode(it.readBytes())
                }) { index ->
                requireNotNull(read(AtomicFile(archived[index]))).also {
                    require(it.sessionId == archived[index].name && it.attempt.finished)
                }
            }
            require(checked == receipt)
            check(!exists(restoredRoot) && legacyEmpty())
            java.nio.file.Files.move(transaction.toPath(),restoredRoot.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            check(restored())
            true
        } finally {
            if (transaction.exists()) check(transaction.deleteRecursively())
        }
    }

    private fun archived(id: String): ReviewNumericCodec.Saved? {
        require(UUID.fromString(id).toString() == id)
        if (!exists(archiveDir)) return null
        require(java.nio.file.Files.isDirectory(archiveDir.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
        return read(AtomicFile(File(archiveDir,id)))?.also {
            require(it.sessionId == id && it.attempt.finished)
        }
    }

    private data class Inventory(val ids: Set<String>,val bytes: Long)
    private fun inventory(): Inventory {
        if (!exists(archiveDir)) return Inventory(emptySet(),0)
        require(java.nio.file.Files.isDirectory(archiveDir.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))
        val ids = sortedSetOf<String>()
        var bytes = 0L
        var count = 0
        java.nio.file.Files.newDirectoryStream(archiveDir.toPath()).use { entries ->
            for (entry in entries) {
                require(++count <= 3000)
                val name = entry.fileName.toString()
                val id = name.removeSuffix(".bak").removeSuffix(".new")
                require(UUID.fromString(id).toString() == id && name in setOf(id,"$id.bak","$id.new"))
                require(java.nio.file.Files.isRegularFile(entry,java.nio.file.LinkOption.NOFOLLOW_LINKS))
                ids.add(id)
                bytes = Math.addExact(bytes,java.nio.file.Files.size(entry))
            }
        }
        return Inventory(ids,bytes)
    }

    enum class ArchiveOutcome { SAVED, REJECTED, FULL }
    /** An interrupted copy leaves the active slot intact. Exact duplicates are
     * safe to retry, even when the archive budget has subsequently been reached.
     */
    fun archive(expected: ReviewNumericCodec.Saved): ArchiveOutcome = synchronized(lock) {
        require(expected.attempt.finished)
        val current = read()
        if (current != null && current != expected) return@synchronized ArchiveOutcome.REJECTED
        val existing = archived(expected.sessionId)
        if (existing != null) {
            require(existing == expected) { "Numeric archive identity conflict" }
        } else {
            if (current == null) return@synchronized ArchiveOutcome.REJECTED
            val usage = inventory()
            val bytes = ReviewNumericCodec.encode(expected).size.toLong()
            if (usage.ids.size >= archiveLimit || bytes > archiveBytes-usage.bytes)
                return@synchronized ArchiveOutcome.FULL
            check(archiveDir.isDirectory || archiveDir.mkdir())
            write(expected,AtomicFile(File(archiveDir,expected.sessionId)))
        }
        check(archived(expected.sessionId) == expected)
        if (current != null) file.delete()
        check(read() == null && archived(expected.sessionId) == expected)
        ArchiveOutcome.SAVED
    }

    /** Private evidence projection: no answers, notes, or references. */
    data class Evidence(val sessionId: String,val questionId: String,
        val status: ReviewNumericAttempt.Status,val confirmedErrors: Int)
    data class SolvedEntry(val sessionId: String,val resolution: ReviewNumericAttempt.Solved)

    private fun scan(consume: (ReviewNumericCodec.Saved) -> Unit) {
        val usage = inventory()
        require(usage.ids.size <= archiveLimit && usage.bytes <= archiveBytes)
        for (id in usage.ids) consume(requireNotNull(archived(id)))
    }

    fun evidence(): List<Evidence> = synchronized(lock) {
        val entries = ArrayList<Evidence>()
        scan { saved ->
            val a = saved.attempt
            entries.add(Evidence(saved.sessionId,a.spec.id,a.status,
                a.priorErrors.size + if (a.status == ReviewNumericAttempt.Status.INCORRECT) 1 else 0))
        }
        java.util.List.copyOf(entries)
    }

    private fun readRound(): ReviewNumericRoundState.State? {
        val target = roundFile
        val base = target.baseFile
        val bak = File(base.path+".bak")
        val pending = File(base.path+".new")
        if (!exists(base) && !exists(bak)) {
            check(!exists(pending)) { "Uncommitted numeric round" }
            return null
        }
        require(listOf(base,bak,pending).all {
            !exists(it) || java.nio.file.Files.isRegularFile(it.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)
        })
        return target.openRead().use {
            ReviewNumericRoundState.decode(it.readNBytes(ReviewNumericRoundState.MAX_BYTES+1))
        }
    }
    private fun writeRound(state: ReviewNumericRoundState.State) {
        val bytes = ReviewNumericRoundState.encode(state)
        val target = roundFile
        val stream = target.startWrite()
        try {
            stream.write(bytes); stream.fd.sync(); target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream); throw e
        }
        check(readRound() == state)
    }

    fun roundState(): ReviewNumericRoundState.State? = synchronized(lock) { readRound() }

    /** Read-only recommendation, never replaces a current round. */
    fun recommendRound(seed: Long,allowed: Set<ReviewNumeric.Family>): ReviewNumericAdaptive.Recommendation? =
        synchronized(lock) {
            if (read() != null || readRound() != null) return@synchronized null
            ReviewNumericAdaptive.recommend(evidence(),seed,allowed)
        }

    /** Explicitly open a new cycle; never reset a live or exhausted one implicitly. */
    fun beginRound(request: ReviewNumericRounds.Request): ReviewNumericRoundState.State? = synchronized(lock) {
        require(request.count == 1)
        if (read() != null || readRound() != null) return@synchronized null
        val state = ReviewNumericRoundState.State(UUID.randomUUID().toString(),request)
        writeRound(state)
        state
    }

    /** A completed archive is the acknowledgement of a reservation. A crash
     * before active creation replays the exact reserved UUID and question.
     */
    private fun reconcile(state: ReviewNumericRoundState.State): ReviewNumericRoundState.State {
        val pending = state.pending ?: return state
        val saved = archived(pending.sessionId) ?: return state
        require(saved.attempt.spec == ReviewNumeric.Spec(ReviewNumeric.VERSION,state.request.family,pending.value))
        val active = read()
        if (active != null) {
            require(active == saved)
            check(archive(saved) == ArchiveOutcome.SAVED)
        }
        val next = state.copy(pending=null)
        writeRound(next)
        return next
    }

    /** Only explicit user action may close a cycle. No pending work is discarded. */
    fun closeRound(id: String): Boolean = synchronized(lock) {
        val old = readRound() ?: return@synchronized false
        if (old.id != id || read() != null) return@synchronized false
        val state = reconcile(old)
        if (state.pending != null) return@synchronized false
        roundFile.delete()
        check(readRound() == null)
        true
    }

    fun nextInRound(id: String): RoundStart = synchronized(lock) {
        val old = readRound() ?: return@synchronized RoundStart(StartStatus.NO_ROUND)
        if (old.id != id) return@synchronized RoundStart(StartStatus.NO_ROUND)
        val state = reconcile(old)
        val active = read()
        if (active != null) {
            val pending = requireNotNull(state.pending)
            require(active.sessionId == pending.sessionId &&
                active.attempt.spec == ReviewNumeric.Spec(ReviewNumeric.VERSION,state.request.family,pending.value))
            return@synchronized RoundStart(StartStatus.OCCUPIED,active)
        }
        if (state.exhausted) return@synchronized RoundStart(StartStatus.EXHAUSTED)
        val usage = inventory()
        if (usage.ids.size >= archiveLimit || usage.bytes >= archiveBytes)
            return@synchronized RoundStart(StartStatus.FULL)
        val pending = state.pending ?: run {
            val request = state.request
            val excluded = state.used.mapTo(HashSet()) {
                ReviewNumeric.Spec(ReviewNumeric.VERSION,request.family,it).id
            }
            val next = ReviewNumericRounds.select(request,evidence(),excluded).specs.firstOrNull()
            if (next == null) {
                writeRound(state.copy(exhausted=true))
                return@synchronized RoundStart(StartStatus.EXHAUSTED)
            }
            val reservation = ReviewNumericRoundState.Reservation(UUID.randomUUID().toString(),next.value)
            writeRound(state.copy(used=state.used+next.value,pending=reservation))
            reservation
        }
        val spec = ReviewNumeric.Spec(ReviewNumeric.VERSION,state.request.family,pending.value)
        val saved = ReviewNumericCodec.Saved(pending.sessionId,0,ReviewNumericAttempt(spec).snapshot())
        write(saved)
        RoundStart(StartStatus.STARTED,saved)
    }

    /** Select and start under the shared lock, never treating an unreadable
     * history as an empty one. Exclusions for repeat cycles are caller supplied.
     */
    enum class StartStatus { STARTED, OCCUPIED, EXHAUSTED, FULL, NO_ROUND }
    data class RoundStart(val status: StartStatus,val saved: ReviewNumericCodec.Saved? = null)
    fun startRound(request: ReviewNumericRounds.Request,usedInRound: Set<String> = emptySet()): RoundStart =
        synchronized(lock) {
            require(request.count == 1)
            if (read() != null || readRound() != null) return@synchronized RoundStart(StartStatus.OCCUPIED)
            val usage = inventory()
            if (usage.ids.size >= archiveLimit || usage.bytes >= archiveBytes)
                return@synchronized RoundStart(StartStatus.FULL)
            val selection = ReviewNumericRounds.select(request,evidence(),usedInRound)
            val next = selection.specs.firstOrNull()
                ?: return@synchronized RoundStart(StartStatus.EXHAUSTED)
            RoundStart(StartStatus.STARTED,requireNotNull(start(next)))
        }

    /** List only confirmed correct resolutions. Notes are loaded on demand. */
    fun solvedIds(): List<String> = synchronized(lock) {
        val ids = ArrayList<String>()
        scan { if (it.attempt.status == ReviewNumericAttempt.Status.CORRECT) ids.add(it.sessionId) }
        java.util.List.copyOf(ids)
    }

    fun consult(sessionId: String): SolvedEntry? = synchronized(lock) {
        val saved = archived(sessionId) ?: return@synchronized null
        ReviewNumericAttempt.restore(saved.attempt).solved()?.let { SolvedEntry(sessionId,it) }
    }

    companion object { private val lock = ReviewIntegratedBackup.storageLock }
}
