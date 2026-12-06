package br.com.pythoteca.experimental.reader

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.UUID

internal object ReviewNumericStoreCheck {
    fun run(context: Context) {
        val name = "numeric-check-"+UUID.randomUUID()
        val file = File(context.noBackupFilesDir,name)
        val store = ReviewNumericStore(context,name)
        val spec = ReviewNumeric.Spec(1,ReviewNumeric.Family(10,2),42)
        try {
            val initial = requireNotNull(store.start(spec))
            check(store.start(spec) == null)
            val notes = "42 ÷ 2\nresto 0"
            val drafted = requireNotNull(store.apply(initial,ReviewNumericStore.Action.Notes(notes))).saved
            check(store.apply(initial,ReviewNumericStore.Action.Answer("0")) == null)
            val reopened = ReviewNumericStore(context,name)
            check(reopened.load() == drafted && drafted.attempt.notes == notes)
            val wrong = requireNotNull(reopened.apply(drafted,ReviewNumericStore.Action.Answer("101011"))).saved
            val failed = requireNotNull(store.apply(wrong,ReviewNumericStore.Action.Submit))
            check(failed.submission == ReviewNumericAttempt.Submission.INCORRECT)
            check(ReviewNumericAttempt.restore(failed.saved.attempt).solved() == null)
            val retry = requireNotNull(reopened.apply(failed.saved,ReviewNumericStore.Action.Retry)).saved
            check(retry.attempt.answer.isEmpty() && retry.attempt.notes == notes)
            val corrected = requireNotNull(store.apply(retry,ReviewNumericStore.Action.Notes("32 + 8 + 2"))).saved
            val answered = requireNotNull(store.apply(corrected,ReviewNumericStore.Action.Answer("00101010"))).saved
            val solved = requireNotNull(reopened.apply(answered,ReviewNumericStore.Action.Submit))
            check(solved.submission == ReviewNumericAttempt.Submission.CORRECT)
            val final = requireNotNull(store.apply(solved.saved,ReviewNumericStore.Action.Finish)).saved
            check(reopened.load() == final)
            check(ReviewNumericAttempt.restore(final.attempt).solved()?.notes == "32 + 8 + 2")
            check(final.attempt.priorErrors.single().notes == notes)
            check(store.apply(final,ReviewNumericStore.Action.Notes("change")) == null)
            val bytes = ReviewNumericCodec.encode(final)
            check(ReviewNumericCodec.decode(bytes) == final)
            check(runCatching { ReviewNumericCodec.decode(bytes+byteArrayOf(0)) }.isFailure)
            check(runCatching { ReviewNumericCodec.decode(bytes.copyOf(bytes.size-1)) }.isFailure)
            check(runCatching { ReviewNumericCodec.encode(final.copy(attempt=final.attempt.copy(answer="0"))) }.isFailure)
            file.writeBytes(byteArrayOf(1,2,3))
            check(runCatching { reopened.load() }.isFailure)
            check(runCatching { reopened.start(spec) }.isFailure)
            check(file.readBytes().contentEquals(byteArrayOf(1,2,3)))
            android.util.Log.i("PythotecaProbe","REVIEW_NUMERIC_STORE_OK")
        } finally { AtomicFile(file).delete() }
    }
}
