package br.com.pythoteca.experimental.reader

import android.content.Context
import java.io.File
import java.util.UUID

internal object ReviewCheckpointStoreCheck {
    fun run(context: Context) {
        val id = UUID.randomUUID().toString()
        val name = "review-probe-$id"
        val path = File(context.noBackupFilesDir, name)
        val initial = ReviewCheckpointCodec.Saved(id, "a".repeat(40), listOf("rev-0001","rev-0002"),
            ReviewController.Checkpoint(1, "b".repeat(64), ReviewSession.Purpose.RECOVERY, 0, false,
                listOf(ReviewController.Response("rascunho 🐍"), ReviewController.Response())))
        val next = initial.copy(checkpoint=initial.checkpoint.copy(position=1,
            responses=listOf(ReviewController.Response("resposta",ReviewController.Result.SELF_REVIEWED,1,true),
                ReviewController.Response("segundo rascunho"))))
        val encoded = ReviewCheckpointCodec.encode(next)
        check(ReviewCheckpointCodec.decode(encoded) == next)
        check(ReviewCheckpointCodec.encode(next).contentEquals(encoded))
        check(runCatching { ReviewCheckpointCodec.decode(encoded.copyOf(encoded.size-1)) }.isFailure)
        check(runCatching { ReviewCheckpointCodec.decode(encoded.copyOf().also { it[20]=(it[20].toInt() xor 1).toByte() }) }.isFailure)
        check(runCatching { ReviewCheckpointCodec.encode(next.copy(activityIds=listOf("rev-0001","rev-0001"))) }.isFailure)
        check(runCatching { ReviewCheckpointCodec.encode(next.copy(publicationRevision="../bad")) }.isFailure)
        check(runCatching { ReviewCheckpointCodec.encode(next.copy(checkpoint=next.checkpoint.copy(position=2))) }.isFailure)
        val first = ReviewCheckpointStore(context,name)
        try {
            check(first.load() == null)
            check(first.save(null,initial))
            val second = ReviewCheckpointStore(context,name)
            check(second.load() == initial)
            check(!second.save(null,next))
            check(second.save(initial,next))
            check(first.load() == next)
            check(!first.save(initial,initial))
            check(runCatching { first.save(next,next.copy(sessionId=UUID.randomUUID().toString())) }.isFailure)
            val terminal = next.copy(checkpoint=next.checkpoint.copy(finished=true))
            check(first.save(next,terminal))
            check(second.load() == terminal)
            check(runCatching { second.save(terminal,next) }.isFailure)
            // Simulate an interrupted AtomicFile write, leaving the previous committed base intact.
            val atomic = android.util.AtomicFile(path)
            val pending = atomic.startWrite()
            pending.write(byteArrayOf(1,2,3))
            atomic.failWrite(pending)
            check(first.load() == terminal)
            path.writeBytes(byteArrayOf(1,2,3))
            check(runCatching { first.load() }.isFailure)
            check(runCatching { first.save(null,initial) }.isFailure)
            check(path.readBytes().contentEquals(byteArrayOf(1,2,3)))
            android.util.Log.i("PythotecaProbe","REVIEW_CHECKPOINT_STORAGE_OK")
        } finally {
            android.util.AtomicFile(path).delete()
        }
    }
}
