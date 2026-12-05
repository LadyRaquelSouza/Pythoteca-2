package br.com.pythoteca.experimental.reader

import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption

/** Private temporary staging; never writes the live archive.
 * A candidate is returned only after full backup verification and readback.
 * Caller owns the candidate and must close it; no automatic promotion.
 */
internal class ReviewRestoreStage private constructor(
    private val directory: File,
    val receipt: ReviewHistoryBackup.Receipt
) : Closeable {
    private var closed = false
    private val noFollow = LinkOption.NOFOLLOW_LINKS

    private fun records(): List<File> {
        check(!closed)
        check(Files.isDirectory(directory.toPath(),noFollow))
        val files = directory.listFiles() ?: error("Cannot inspect restore stage")
        require(files.size == receipt.archived + if (receipt.hasActive) 1 else 0)
        require(files.all { Files.isRegularFile(it.toPath(),noFollow) })
        return files.sortedBy { it.name }
    }

    /** Reconstruct the canonical export and compare its receipt before using the stage.
     * No drafts or answers returned in the preview.
     */
    @Synchronized fun verify(): ReviewHistoryBackup.Receipt {
        val files = records()
        val archived = files.filter { it.name != "active" }
        val active = files.singleOrNull { it.name == "active" }
        require(archived.size == receipt.archived && (active != null) == receipt.hasActive)
        fun read(file: File): ReviewCheckpointCodec.Saved {
            val saved = file.inputStream().use { ReviewCheckpointCodec.decode(ReviewCheckpointCodec.readBounded(it)) }
            if (file.name != "active") require(file.name == saved.sessionId && saved.checkpoint.finished)
            return saved
        }
        // Canonical store export uses ascending UUID order, not chronological order.
        val checked = ReviewHistoryBackup.write(object : OutputStream() {
            override fun write(b: Int) {}
            override fun write(b: ByteArray, off: Int, len: Int) {}
        }, archived.size, active?.let { read(it) }) { index -> read(archived[index]) }
        require(checked == receipt) { "Restore stage differs from verified backup" }
        return checked
    }

    /** Copy verified records into a fresh private transaction directory.
     * The caller owns the destination and must verify it before publication.
     */
    @Synchronized fun copyTo(destination: File) {
        verify()
        require(destination.isDirectory && destination.listFiles()?.isEmpty() == true)
        for (source in records()) {
            val target = File(destination,source.name)
            check(target.createNewFile())
            FileOutputStream(target).use { out ->
                source.inputStream().use { input ->
                    val bytes = ReviewCheckpointCodec.readBounded(input)
                    out.write(bytes)
                }
                out.fd.sync()
            }
        }
        ReviewRestoreStage(destination,receipt).verify()
    }

    @Synchronized override fun close() {
        if (closed) return
        check(directory.deleteRecursively()) { "Cannot remove temporary restore stage" }
        closed = true
    }

    companion object {
        /** Stage only canonical records; reject a noncanonical backup rather than
         * silently reinterpret its checksum. Exporter always emits canonical records.
         */
        fun prepare(privateRoot: File, source: InputStream): ReviewRestoreStage {
            require(privateRoot.isDirectory)
            val directory = Files.createTempDirectory(privateRoot.toPath(),"review-restore-").toFile()
            try {
                var previousId: String? = null
                val receipt = ReviewHistoryBackup.parse(source) { saved, active ->
                    if (!active) {
                        require(previousId == null || previousId!! < saved.sessionId) { "Noncanonical archive order" }
                        previousId = saved.sessionId
                    }
                    val file = File(directory,if (active) "active" else saved.sessionId)
                    check(file.createNewFile())
                    FileOutputStream(file).use { out ->
                        out.write(ReviewCheckpointCodec.encode(saved))
                        out.fd.sync()
                    }
                }
                return ReviewRestoreStage(directory,receipt).also { it.verify() }
            } catch (e: Exception) {
                if (!directory.deleteRecursively()) e.addSuppressed(IOException("Cannot clean restore stage"))
                throw e
            }
        }
    }
}
