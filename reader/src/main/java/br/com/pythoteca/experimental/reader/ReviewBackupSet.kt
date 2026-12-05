package br.com.pythoteca.experimental.reader

import java.io.*
import java.nio.file.Files
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Complete backup set: one conventional local envelope and registered segments.
 * Plaintext personal data; checksums are not authentication.
 */
internal object ReviewBackupSet {
    private val magic = "PYTHSET1".toByteArray(Charsets.US_ASCII)
    private const val MAX_PART = 80L*1024*1024+4096+64
    private val pattern = Regex("[0-9a-f]{64}")
    data class Receipt(val local: ReviewHistoryBackup.Receipt, val segments: List<String>,
                       val sha256: String)
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }

    /** Each part is written to private scratch first, keeping memory bounded. */
    fun write(destination: OutputStream, scratch: File, ids: List<String>,
              local: (OutputStream) -> Unit, segment: (String,OutputStream) -> Unit): Receipt {
        require(ids == ids.distinct().sorted() && ids.size <= ReviewUnifiedHistory.MAX_SEGMENTS &&
            ids.all { it.matches(pattern) })
        val digest = MessageDigest.getInstance("SHA-256")
        val hashed = DigestOutputStream(destination,digest)
        val out = DataOutputStream(hashed)
        out.write(magic)
        out.writeInt(1)
        out.writeInt(ids.size)
        var localReceipt: ReviewHistoryBackup.Receipt? = null
        for (id in listOf("local")+ids) {
            val temp = Files.createTempFile(scratch.toPath(),"review-set-",".tmp").toFile()
            try {
                FileOutputStream(temp).use { stream ->
                    if (id == "local") local(stream) else segment(id,stream)
                    stream.fd.sync()
                }
                require(temp.length() in 1..MAX_PART)
                val partDigest = MessageDigest.getInstance("SHA-256")
                val receipt = temp.inputStream().use { raw ->
                    DigestInputStream(raw,partDigest).use { ReviewHistoryBackup.verify(it) }
                }
                if (id == "local") localReceipt = receipt
                else require(!receipt.hasActive && receipt.archived > 0 && hex(partDigest.digest()) == id)
                out.writeLong(temp.length())
                temp.inputStream().use { it.copyTo(out) }
            } finally { check(temp.delete()) }
        }
        val checksum = digest.digest()
        hashed.on(false)
        out.write(checksum)
        out.flush()
        return Receipt(requireNotNull(localReceipt),java.util.List.copyOf(ids),hex(checksum))
    }

    /** Extract only to an isolated directory created by the caller.
     * Never publish extracted parts until the outer checksum and all identities pass.
     */
    fun extract(source: InputStream, directory: File): Receipt {
        require(directory.isDirectory && directory.listFiles()?.isEmpty() == true)
        val digest = MessageDigest.getInstance("SHA-256")
        val hashed = DigestInputStream(source,digest)
        val input = DataInputStream(hashed)
        val header = ByteArray(magic.size)
        input.readFully(header)
        require(header.contentEquals(magic) && input.readInt() == 1)
        val count = input.readInt()
        require(count in 0..ReviewUnifiedHistory.MAX_SEGMENTS)
        val ids = ArrayList<String>()
        var localReceipt: ReviewHistoryBackup.Receipt? = null
        for (index in 0..count) {
            var remaining = input.readLong()
            require(remaining in 1..MAX_PART)
            val temp = File(directory,"part-$index")
            check(temp.createNewFile())
            FileOutputStream(temp).use { out ->
                val buffer = ByteArray(8192)
                while (remaining > 0) {
                    val n = minOf(remaining,buffer.size.toLong()).toInt()
                    input.readFully(buffer,0,n)
                    out.write(buffer,0,n)
                    remaining -= n
                }
                out.fd.sync()
            }
            val partDigest = MessageDigest.getInstance("SHA-256")
            val receipt = temp.inputStream().use { raw ->
                DigestInputStream(raw,partDigest).use { ReviewHistoryBackup.verify(it) }
            }
            val name = if (index == 0) {
                localReceipt = receipt
                "local"
            } else {
                require(!receipt.hasActive && receipt.archived > 0)
                val id = hex(partDigest.digest())
                require(ids.isEmpty() || ids.last() < id)
                ids.add(id)
                "$id.segment"
            }
            Files.move(temp.toPath(),File(directory,name).toPath())
        }
        val checksum = digest.digest()
        hashed.on(false)
        val expected = ByteArray(32)
        input.readFully(expected)
        require(MessageDigest.isEqual(checksum,expected) && input.read() == -1)
        // Validate the logical set as well as its individual envelopes.
        val local = ArrayList<ReviewHistory.Entry>()
        var active: ReviewCheckpointCodec.Saved? = null
        File(directory,"local").inputStream().use { stream ->
            ReviewHistoryBackup.parse(stream) { saved,isActive ->
                if (isActive) active = saved else local.add(ReviewHistory.entry(saved))
            }
        }
        val segments = ids.map { id ->
            File(directory,"$id.segment").inputStream().use { ReviewHistoryBackup.segmentHistory(it) }
        }
        val unified = ReviewUnifiedHistory.merge(local,segments).entries
        active?.let { saved ->
            val duplicate = unified.singleOrNull { it.sessionId == saved.sessionId }
            require(duplicate == null || (saved.checkpoint.finished && duplicate == ReviewHistory.entry(saved)))
        }
        return Receipt(requireNotNull(localReceipt),java.util.List.copyOf(ids),hex(checksum))
    }

    fun verify(source: InputStream, scratch: File): Receipt {
        val directory = Files.createTempDirectory(scratch.toPath(),"review-set-verify-").toFile()
        try { return extract(source,directory) }
        finally { check(directory.deleteRecursively()) }
    }
}
