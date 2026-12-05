package br.com.pythoteca.experimental.reader

import android.util.AtomicFile
import java.io.*
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

/** Private local copies, immutable by contract. Manifest is the authoritative
 * list; missing registered files are errors, unregistered files are not evidence.
 * Caller serializes operations under the store lock.
 */
internal class ReviewSegmentRegistry(private val root: File) {
    private val manifest = AtomicFile(File(root,"manifest"))
    private val noFollow = LinkOption.NOFOLLOW_LINKS
    private val pattern = Regex("[0-9a-f]{64}")
    private val maxBytes = 80L*1024*1024+4096+64
    private fun exists(f: File) = Files.exists(f.toPath(),noFollow)
    private fun ids(): List<String> {
        if (!exists(root)) return emptyList()
        require(Files.isDirectory(root.toPath(),noFollow))
        val base = manifest.baseFile
        val bak = File(base.path+".bak")
        if (!exists(base) && !exists(bak)) {
            // A committed registry is never silently treated as empty.
            require(root.listFiles()?.isEmpty() == true) { "Registry manifest missing" }
            return emptyList()
        }
        require(listOf(base,bak,File(base.path+".new")).all {
            !exists(it) || Files.isRegularFile(it.toPath(),noFollow)
        })
        val bytes = manifest.openRead().use { it.readNBytes(1025) }
        require(bytes.size in 1..1024)
        val text = bytes.toString(Charsets.US_ASCII)
        require(text.endsWith("\n"))
        val lines = text.dropLast(1).split("\n")
        require(lines.first() == "PYTHSEG1")
        val ids = lines.drop(1)
        require(ids.size <= ReviewUnifiedHistory.MAX_SEGMENTS && ids == ids.distinct().sorted() &&
            ids.all { it.matches(pattern) })
        return ids
    }

    private fun segment(id: String): File = File(root,"$id.segment")

    private fun read(id: String): List<ReviewHistory.Entry> {
        val file = segment(id)
        require(Files.isRegularFile(file.toPath(),noFollow) && file.length() in 1..maxBytes)
        val digest = MessageDigest.getInstance("SHA-256")
        val entries = file.inputStream().use { raw ->
            java.security.DigestInputStream(raw,digest).use { ReviewHistoryBackup.segmentHistory(it) }
        }
        require(digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == id)
        return entries
    }

    fun history(): List<List<ReviewHistory.Entry>> = ids().map { read(it) }
    fun registered(): List<String> = java.util.List.copyOf(ids())

    /** Explicit import of a user-authorized segment. Source stream belongs to caller.
     * Validate candidate and unified view before committing manifest. No deletion
     * of registered data; interrupted unregistered files require later cleanup.
     */
    fun register(source: InputStream, local: List<ReviewHistory.Entry>): String {
        val old = ids()
        val existing = old.map { read(it) }
        val parent = requireNotNull(root.parentFile)
        val temp = Files.createTempFile(parent.toPath(),"review-segment-",".tmp").toFile()
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            FileOutputStream(temp).use { out ->
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val n = source.read(buffer)
                    if (n < 0) break
                    require(n > 0)
                    total += n
                    require(total <= maxBytes)
                    digest.update(buffer,0,n)
                    out.write(buffer,0,n)
                }
                out.fd.sync()
            }
            val id = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            val candidate = temp.inputStream().use { ReviewHistoryBackup.segmentHistory(it) }
            if (id in old) {
                require(candidate == existing[old.indexOf(id)])
                return id
            }
            require(old.size < ReviewUnifiedHistory.MAX_SEGMENTS)
            ReviewUnifiedHistory.merge(local,existing+listOf(candidate))
            if (!exists(root)) check(root.mkdir())
            // Initialize empty manifest before publishing any segment file.
            if (!exists(manifest.baseFile)) writeIds(old)
            val target = segment(id)
            if (exists(target)) {
                require(read(id) == candidate)
            } else Files.move(temp.toPath(),target.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            require(read(id) == candidate)
            writeIds((old+id).sorted())
            check(id in ids())
            return id
        } finally {
            if (temp.exists()) check(temp.delete())
        }
    }

    private fun writeIds(ids: List<String>) {
        val bytes = (listOf("PYTHSEG1")+ids).joinToString("\n",postfix="\n").toByteArray(Charsets.US_ASCII)
        val out = manifest.startWrite()
        try {
            out.write(bytes)
            out.fd.sync()
            manifest.finishWrite(out)
        } catch (e: Exception) {
            manifest.failWrite(out)
            throw e
        }
    }
}
