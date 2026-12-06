package br.com.pythoteca.experimental.reader

import android.content.Context
import java.io.*
import java.nio.file.Files
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/** Review-only container, not a complete application backup.
 * Both namespaces are mandatory even when empty. Unknown versions/parts fail closed.
 * Caller owns streams and must discard incomplete output on failure.
 */
internal object ReviewIntegratedBackup {
    internal val storageLock = Any()
    private val magic = "PYTHRVI1".toByteArray(Charsets.US_ASCII)
    private const val CONVENTIONAL_LIMIT = 9L*(80L*1024*1024+4160)+256
    private const val NUMERIC_LIMIT = 66L*1024*1024+4160+ReviewNumericRoundState.MAX_BYTES+4
    private val tags = listOf("conventional","numeric")
    data class Receipt(val conventional: ReviewBackupSet.Receipt,
                       val numeric: ReviewNumericBackup.Receipt,val sha256: String)
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun limit(index: Int) = if (index == 0) CONVENTIONAL_LIMIT else NUMERIC_LIMIT

    /** Both cooperating stores are frozen under the shared process-local lock. */
    fun export(destination: OutputStream,scratch: File,conventional: ReviewCheckpointStore,
               numeric: ReviewNumericStore): Receipt =
        synchronized(storageLock) {
            write(destination,scratch,{ conventional.exportSet(it) },{ numeric.exportTo(it) })
        }

    internal fun write(destination: OutputStream,scratch: File,
                       conventional: (OutputStream)->Unit,numeric: (OutputStream)->Unit): Receipt {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashed = DigestOutputStream(destination,digest)
        val out = DataOutputStream(hashed)
        out.write(magic)
        out.writeInt(1)
        out.writeInt(tags.size)
        var a: ReviewBackupSet.Receipt? = null
        var b: ReviewNumericBackup.Receipt? = null
        for ((index,tag) in tags.withIndex()) {
            val part = Files.createTempFile(scratch.toPath(),"review-integrated-",".tmp").toFile()
            try {
                FileOutputStream(part).use {
                    if (index == 0) conventional(it) else numeric(it)
                    it.fd.sync()
                }
                require(part.length() in 1..limit(index))
                part.inputStream().use {
                    if (index == 0) a = ReviewBackupSet.verify(it,scratch)
                    else b = ReviewNumericBackup.verify(it)
                }
                out.writeUTF(tag)
                out.writeLong(part.length())
                part.inputStream().use { it.copyTo(out) }
            } finally { check(part.delete()) }
        }
        val checksum = digest.digest()
        hashed.on(false)
        out.write(checksum)
        out.flush()
        return Receipt(requireNotNull(a),requireNotNull(b),hex(checksum))
    }

    /** Extract only into a fresh private scratch directory. A failure may leave
     * incomplete scratch files; caller must discard the directory, never publish it.
     */
    fun extract(source: InputStream,directory: File): Receipt {
        require(directory.isDirectory && directory.listFiles()?.isEmpty() == true)
        val digest = MessageDigest.getInstance("SHA-256")
        val hashed = DigestInputStream(source,digest)
        val input = DataInputStream(hashed)
        val header = ByteArray(magic.size)
        input.readFully(header)
        require(header.contentEquals(magic) && input.readInt() == 1 && input.readInt() == tags.size)
        for ((index,tag) in tags.withIndex()) {
            require(input.readUTF() == tag)
            var remaining = input.readLong()
            require(remaining in 1..limit(index))
            val target = File(directory,tag)
            check(target.createNewFile())
            FileOutputStream(target).use { out ->
                val buffer = ByteArray(8192)
                while (remaining > 0) {
                    val n = minOf(remaining,buffer.size.toLong()).toInt()
                    input.readFully(buffer,0,n)
                    out.write(buffer,0,n)
                    remaining -= n
                }
                out.fd.sync()
            }
        }
        val checksum = digest.digest()
        hashed.on(false)
        val expected = ByteArray(32)
        input.readFully(expected)
        require(MessageDigest.isEqual(checksum,expected) && input.read() == -1)
        val a = File(directory,tags[0]).inputStream().use { ReviewBackupSet.verify(it,directory) }
        val b = File(directory,tags[1]).inputStream().use { ReviewNumericBackup.verify(it) }
        return Receipt(a,b,hex(checksum))
    }

    /** A distinct, explicitly selected paired namespace. Not a migration of
     * existing default stores. Publish both restored trees with one rename.
     */
    data class RestoredPair(val conventional: ReviewCheckpointStore,val numeric: ReviewNumericStore)
    private fun pairRoot(context: Context,name: String): File {
        require(name.matches(Regex("[a-z0-9-]{1,48}")))
        return File(context.applicationContext.noBackupFilesDir,"review-pair-$name")
    }
    private fun exists(path: File) = Files.exists(path.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)

    fun openPair(context: Context,name: String): RestoredPair? = synchronized(storageLock) {
        val root = pairRoot(context,name)
        if (!exists(root)) return@synchronized null
        val noFollow = java.nio.file.LinkOption.NOFOLLOW_LINKS
        require(Files.isDirectory(root.toPath(),noFollow))
        val layout = File(root,"layout")
        require(Files.isRegularFile(layout.toPath(),noFollow) && layout.length() == 8L &&
            layout.readText(Charsets.US_ASCII) == "PYTHRVI1")
        require(listOf("conventional-restored","numeric-restored").all {
            Files.isDirectory(File(root,it).toPath(),noFollow)
        })
        RestoredPair(ReviewCheckpointStore(context,"conventional",storageRoot=root),
            ReviewNumericStore(context,"numeric",storageRoot=root))
    }

    fun restorePair(context: Context,name: String,source: InputStream): Receipt? = synchronized(storageLock) {
        val target = pairRoot(context,name)
        if (exists(target)) return@synchronized null
        val scratch = Files.createTempDirectory(target.parentFile!!.toPath(),"review-pair-stage-").toFile()
        try {
            val parts = File(scratch,"parts").also { check(it.mkdir()) }
            val receipt = extract(source,parts)
            val tree = File(scratch,"tree").also { check(it.mkdir()) }
            val conventional = ReviewCheckpointStore(context,"conventional",storageRoot=tree)
            val numeric = ReviewNumericStore(context,"numeric",storageRoot=tree)
            check(File(parts,"conventional").inputStream().use { conventional.restoreSet(it) })
            check(File(parts,"numeric").inputStream().use { numeric.restoreFrom(it) })
            val sink = object : OutputStream() {
                override fun write(b: Int) {}
                override fun write(b: ByteArray,off: Int,len: Int) {}
            }
            require(export(sink,scratch,conventional,numeric) == receipt)
            FileOutputStream(File(tree,"layout")).use {
                it.write("PYTHRVI1".toByteArray(Charsets.US_ASCII))
                it.fd.sync()
            }
            check(!exists(target))
            Files.move(tree.toPath(),target.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            check(openPair(context,name) != null)
            receipt
        } finally { check(scratch.deleteRecursively()) }
    }

    fun verify(source: InputStream,scratch: File): Receipt {
        val directory = Files.createTempDirectory(scratch.toPath(),"review-integrated-verify-").toFile()
        try { return extract(source,directory) }
        finally { check(directory.deleteRecursively()) }
    }
}
