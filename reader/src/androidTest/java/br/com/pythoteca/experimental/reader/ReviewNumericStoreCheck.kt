package br.com.pythoteca.experimental.reader

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.util.UUID

internal object ReviewNumericStoreCheck {
    fun run(context: Context) {
        val name = "numeric-check-"+UUID.randomUUID()
        val file = File(context.noBackupFilesDir,name)
        val archive = File(file.parentFile,"$name-archive")
        val store = ReviewNumericStore(context,name,archiveLimit=3)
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
            check(store.solvedIds().isEmpty())
            check(archive.mkdir())
            // Simulate copy committed before active slot deletion.
            File(archive,final.sessionId).writeBytes(bytes)
            check(store.archive(final) == ReviewNumericStore.ArchiveOutcome.SAVED)
            check(store.archive(final) == ReviewNumericStore.ArchiveOutcome.SAVED)
            check(reopened.load() == null)
            check(reopened.solvedIds() == listOf(final.sessionId))
            val consultation = requireNotNull(reopened.consult(final.sessionId))
            check(consultation.resolution.submittedAnswer == "00101010")
            check(consultation.resolution.notes == "32 + 8 + 2")
            check(consultation.resolution.reference == "101010")
            val omitted = requireNotNull(store.start(spec))
            val omittedDraft = requireNotNull(store.apply(omitted,ReviewNumericStore.Action.Notes("rascunho"))).saved
            val omittedFinal = requireNotNull(store.apply(omittedDraft,ReviewNumericStore.Action.Finish)).saved
            check(store.archive(omittedFinal) == ReviewNumericStore.ArchiveOutcome.SAVED)
            val wrongStart = requireNotNull(store.start(spec))
            val wrongDraft = requireNotNull(store.apply(wrongStart,ReviewNumericStore.Action.Answer("0"))).saved
            val wrongSubmit = requireNotNull(store.apply(wrongDraft,ReviewNumericStore.Action.Submit)).saved
            val wrongFinal = requireNotNull(store.apply(wrongSubmit,ReviewNumericStore.Action.Finish)).saved
            check(store.archive(wrongFinal) == ReviewNumericStore.ArchiveOutcome.SAVED)
            check(reopened.consult(omittedFinal.sessionId) == null && reopened.consult(wrongFinal.sessionId) == null)
            check(reopened.solvedIds() == listOf(final.sessionId))
            check(reopened.evidence().size == 3)
            check(reopened.evidence().single { it.sessionId == final.sessionId }.confirmedErrors == 1)
            check(reopened.evidence().single { it.sessionId == wrongFinal.sessionId }.confirmedErrors == 1)
            val next = requireNotNull(store.start(spec))
            val nextFinal = requireNotNull(store.apply(next,ReviewNumericStore.Action.Finish)).saved
            check(store.archive(nextFinal) == ReviewNumericStore.ArchiveOutcome.FULL)
            check(store.load() == nextFinal)
            check(store.archive(final) == ReviewNumericStore.ArchiveOutcome.REJECTED)
            check(reopened.consult(final.sessionId) == consultation)
            val backup = java.io.ByteArrayOutputStream()
            val receipt = store.exportTo(backup)
            val backupBytes = backup.toByteArray()
            check(receipt.archived == 3 && receipt.hasActive)
            check(ReviewNumericBackup.verify(backupBytes.inputStream()) == receipt)
            // Both namespaces are mandatory, including an empty conventional history.
            val conventional = ReviewCheckpointStore(context,name+"-conv")
            val root = context.noBackupFilesDir
            val integrated = java.io.ByteArrayOutputStream()
            val integratedReceipt = ReviewIntegratedBackup.export(integrated,root,conventional,store)
            val integratedBytes = integrated.toByteArray()
            check(integratedReceipt.numeric == receipt && integratedReceipt.conventional.local.archived == 0 &&
                !integratedReceipt.conventional.local.hasActive)
            check(ReviewIntegratedBackup.verify(integratedBytes.inputStream(),root) == integratedReceipt)
            val extracted = java.nio.file.Files.createTempDirectory(root.toPath(),"review-integrated-test-").toFile()
            try {
                check(ReviewIntegratedBackup.extract(integratedBytes.inputStream(),extracted) == integratedReceipt)
                check(File(extracted,"numeric").readBytes().contentEquals(backupBytes))
                val conventionalBytes = java.io.ByteArrayOutputStream()
                check(conventional.exportSet(conventionalBytes) == integratedReceipt.conventional)
                check(File(extracted,"conventional").readBytes().contentEquals(conventionalBytes.toByteArray()))
                for (bad in listOf(integratedBytes.copyOf(integratedBytes.size-1),integratedBytes+byteArrayOf(0),
                    integratedBytes.copyOf().also { it[15]=1 },
                    integratedBytes.copyOf().also { it[it.lastIndex]=(it.last().toInt() xor 1).toByte() })) {
                    check(runCatching { ReviewIntegratedBackup.verify(bad.inputStream(),root) }.isFailure)
                }
                check(runCatching { ReviewIntegratedBackup.write(java.io.ByteArrayOutputStream(),root,
                    { it.write(backupBytes) },{ it.write(backupBytes) }) }.isFailure)
                check(store.load() == nextFinal && store.consult(final.sessionId) == consultation)
            } finally { extracted.deleteRecursively() }
            val pairName = "test-"+UUID.randomUUID()
            val pairRoot = File(root,"review-pair-$pairName")
            val convName = name+"-pop"
            val populated = ReviewCheckpointStore(context,convName)
            val item = br.com.pythoteca.experimental.reader.catalog.ReviewBank.Activity(
                "rev-0001","Sintética",listOf("aula101"),listOf("arquitetura"),"arquitetura",
                listOf("Objetivo"),"teste",1,"quiz","Escolha",emptyList(),"Referência","Explicação",
                2,listOf(br.com.pythoteca.experimental.reader.catalog.ReviewBank.Option("a","A"),
                    br.com.pythoteca.experimental.reader.catalog.ReviewBank.Option("b","B")),"b")
            try {
                ReviewCoordinator.start(populated,"a".repeat(40),listOf(item),ReviewSession.Purpose.RECOVERY)
                val original = requireNotNull(populated.load())
                val combined = java.io.ByteArrayOutputStream()
                val combinedReceipt = ReviewIntegratedBackup.export(combined,root,populated,store)
                val combinedBytes = combined.toByteArray()
                check(combinedReceipt.conventional.local.hasActive)
                check(ReviewIntegratedBackup.openPair(context,pairName) == null)
                check(runCatching { ReviewIntegratedBackup.restorePair(context,pairName,
                    combinedBytes.copyOf(combinedBytes.size-1).inputStream()) }.isFailure)
                check(!pairRoot.exists())
                check(ReviewIntegratedBackup.restorePair(context,pairName,combinedBytes.inputStream()) == combinedReceipt)
                val pair = requireNotNull(ReviewIntegratedBackup.openPair(context,pairName))
                check(pair.conventional.load() == original && pair.numeric.load() == nextFinal)
                check(pair.numeric.consult(final.sessionId) == consultation)
                val reexport = java.io.ByteArrayOutputStream()
                check(ReviewIntegratedBackup.export(reexport,root,pair.conventional,pair.numeric) == combinedReceipt)
                check(reexport.toByteArray().contentEquals(combinedBytes))
                check(ReviewIntegratedBackup.restorePair(context,pairName,combinedBytes.inputStream()) == null)
                check(pair.numeric.archive(nextFinal) == ReviewNumericStore.ArchiveOutcome.SAVED)
                check(pair.numeric.start(spec) != null)
                check(requireNotNull(ReviewIntegratedBackup.openPair(context,pairName)).numeric.load() != null)
                check(populated.load() == original && store.load() == nextFinal)
                check(File(pairRoot,"numeric-restored").deleteRecursively())
                check(runCatching { ReviewIntegratedBackup.openPair(context,pairName) }.isFailure)
            } finally {
                pairRoot.deleteRecursively()
                AtomicFile(File(root,convName)).delete()
            }
            val copyName = name+"-copy"
            val copyRoot = File(file.parentFile,"$copyName-restored")
            val copy = ReviewNumericStore(context,copyName)
            val reopenedCopy = ReviewNumericStore(context,copyName)
            try {
                check(!store.restoreFrom(backupBytes.inputStream()))
                for (bad in listOf(backupBytes.copyOf(backupBytes.size-1),backupBytes+byteArrayOf(0),
                    backupBytes.copyOf().also { it[it.lastIndex]=(it.last().toInt() xor 1).toByte() })) {
                    check(runCatching { copy.restoreFrom(bad.inputStream()) }.isFailure)
                    check(!copyRoot.exists() && copy.load() == null)
                }
                val limited = ReviewNumericStore(context,copyName,archiveLimit=1)
                check(runCatching { limited.restoreFrom(backupBytes.inputStream()) }.isFailure)
                check(!copyRoot.exists())
                check(copy.restoreFrom(backupBytes.inputStream()))
                check(reopenedCopy.load() == nextFinal)
                check(reopenedCopy.evidence() == store.evidence())
                check(reopenedCopy.solvedIds() == listOf(final.sessionId))
                check(reopenedCopy.consult(final.sessionId) == consultation)
                check(reopenedCopy.consult(wrongFinal.sessionId) == null)
                check(reopenedCopy.consult(omittedFinal.sessionId) == null)
                val roundtrip = java.io.ByteArrayOutputStream()
                check(reopenedCopy.exportTo(roundtrip) == receipt)
                check(roundtrip.toByteArray().contentEquals(backupBytes))
                check(!reopenedCopy.restoreFrom(backupBytes.inputStream()))
                check(reopenedCopy.archive(nextFinal) == ReviewNumericStore.ArchiveOutcome.SAVED)
                val request = ReviewNumericRounds.Request(spec.family,6,19L,ReviewNumericRounds.Mode.REPEAT)
                check(copy.startRound(request,setOf(spec.id)).status == ReviewNumericStore.StartStatus.EXHAUSTED)
                val selected = copy.startRound(request)
                check(selected.status == ReviewNumericStore.StartStatus.STARTED && selected.saved?.attempt?.spec == spec)
                check(reopenedCopy.startRound(request).status == ReviewNumericStore.StartStatus.OCCUPIED)
                check(reopenedCopy.load() == selected.saved)
            } finally { copyRoot.deleteRecursively() }
            check(store.load() == nextFinal && store.consult(final.sessionId) == consultation)
            val damaged = File(archive,wrongFinal.sessionId)
            damaged.writeBytes(byteArrayOf(1,2,3))
            check(runCatching { reopened.evidence() }.isFailure)
            check(runCatching { reopened.solvedIds() }.isFailure)
            check(store.load() == nextFinal)
            file.writeBytes(byteArrayOf(1,2,3))
            check(runCatching { reopened.load() }.isFailure)
            check(runCatching { reopened.start(spec) }.isFailure)
            check(file.readBytes().contentEquals(byteArrayOf(1,2,3)))
            val roundName = "round-check-"+UUID.randomUUID()
            val roundBase = File(context.noBackupFilesDir,roundName)
            val roundFile = File(roundBase.path+"-round")
            val rounds = ReviewNumericStore(context,roundName)
            val reopenedRounds = ReviewNumericStore(context,roundName)
            try {
                val request = ReviewNumericRounds.Request(spec.family,1,19L,ReviewNumericRounds.Mode.FRESH)
                val suggested = requireNotNull(rounds.recommendRound(19L,setOf(spec.family)))
                check(suggested.request.bits == 4 && suggested.eligible == 16)
                val round = requireNotNull(rounds.beginRound(request))
                check(rounds.recommendRound(19L,setOf(spec.family)) == null)
                check(rounds.roundState() == round)
                check(rounds.beginRound(request) == null && rounds.start(spec) == null)
                val first = requireNotNull(rounds.nextInRound(round.id).saved)
                val persisted = requireNotNull(reopenedRounds.roundState())
                check(persisted.used == setOf(first.attempt.spec.value))
                check(persisted.pending?.sessionId == first.sessionId)
                check(reopenedRounds.nextInRound(round.id).status == ReviewNumericStore.StartStatus.OCCUPIED)
                check(!rounds.closeRound(round.id))
                // Simulate interruption after reservation but before active checkpoint creation.
                AtomicFile(roundBase).delete()
                val reservationBackup = java.io.ByteArrayOutputStream()
                val reservationReceipt = reopenedRounds.exportTo(reservationBackup)
                check(!reservationReceipt.hasActive && reservationReceipt.round == persisted)
                val restoredName = roundName+"-copy"
                val restoredRoot = File(roundBase.parentFile,"$restoredName-restored")
                try {
                    val restoredRound = ReviewNumericStore(context,restoredName)
                    check(restoredRound.restoreFrom(reservationBackup.toByteArray().inputStream()))
                    check(restoredRound.roundState() == persisted)
                    check(restoredRound.nextInRound(round.id).saved == first)
                } finally { restoredRoot.deleteRecursively() }
                check(reopenedRounds.nextInRound(round.id).saved == first)
                val activeBackup = java.io.ByteArrayOutputStream()
                val activeReceipt = rounds.exportTo(activeBackup)
                check(activeReceipt.hasActive && activeReceipt.round == persisted)
                val pairName = "round-"+UUID.randomUUID()
                val pairRoot = File(roundBase.parentFile,"review-pair-$pairName")
                try {
                    val combined = java.io.ByteArrayOutputStream()
                    val receipt = ReviewIntegratedBackup.export(combined,context.noBackupFilesDir,
                        ReviewCheckpointStore(context,roundName+"-conv"),rounds)
                    check(receipt.numeric == activeReceipt)
                    check(ReviewIntegratedBackup.restorePair(context,pairName,combined.toByteArray().inputStream()) == receipt)
                    val pair = requireNotNull(ReviewIntegratedBackup.openPair(context,pairName))
                    check(pair.numeric.roundState() == persisted && pair.numeric.load() == first)
                    val repeated = java.io.ByteArrayOutputStream()
                    check(ReviewIntegratedBackup.export(repeated,context.noBackupFilesDir,pair.conventional,pair.numeric) == receipt)
                    check(repeated.toByteArray().contentEquals(combined.toByteArray()))
                } finally { pairRoot.deleteRecursively() }
                check(runCatching { ReviewNumericBackup.write(java.io.ByteArrayOutputStream(),0,
                    first.copy(sessionId=UUID.randomUUID().toString()),persisted) { error("No archive") } }.isFailure)
                val firstDone = requireNotNull(rounds.apply(first,ReviewNumericStore.Action.Finish)).saved
                check(rounds.archive(firstDone) == ReviewNumericStore.ArchiveOutcome.SAVED)
                val second = requireNotNull(reopenedRounds.nextInRound(round.id).saved)
                check(second.attempt.spec.value != first.attempt.spec.value)
                val secondDone = requireNotNull(rounds.apply(second,ReviewNumericStore.Action.Finish)).saved
                check(rounds.archive(secondDone) == ReviewNumericStore.ArchiveOutcome.SAVED)
                check(reopenedRounds.nextInRound(round.id).status == ReviewNumericStore.StartStatus.EXHAUSTED)
                check(rounds.roundState()?.exhausted == true)
                check(rounds.nextInRound(round.id).status == ReviewNumericStore.StartStatus.EXHAUSTED)
                val exhaustedBackup = java.io.ByteArrayOutputStream()
                val exhaustedReceipt = rounds.exportTo(exhaustedBackup)
                check(exhaustedReceipt.round == rounds.roundState())
                check(ReviewNumericBackup.verify(exhaustedBackup.toByteArray().inputStream()) == exhaustedReceipt)
                check(rounds.beginRound(request) == null)
                val encoded = ReviewNumericRoundState.encode(requireNotNull(rounds.roundState()))
                check(ReviewNumericRoundState.decode(encoded) == rounds.roundState())
                check(runCatching { ReviewNumericRoundState.decode(encoded.copyOf(encoded.size-1)) }.isFailure)
                check(rounds.closeRound(round.id))
                check(rounds.roundState() == null && rounds.evidence().size == 2)
                check(rounds.beginRound(request)?.id != round.id)
            } finally {
                AtomicFile(roundBase).delete()
                AtomicFile(roundFile).delete()
                File(roundBase.path+"-archive").deleteRecursively()
            }
            android.util.Log.i("PythotecaProbe","REVIEW_NUMERIC_DURABLE_ROUND_OK")
            val coordName = "coord-check-"+UUID.randomUUID()
            val base = File(context.noBackupFilesDir,coordName)
            try {
                val coord = ReviewNumericCoordinator(ReviewNumericStore(context,coordName))
                val other = ReviewNumericCoordinator(ReviewNumericStore(context,coordName))
                val request = ReviewNumericRounds.Request(spec.family,1,0L,ReviewNumericRounds.Mode.FRESH)
                fun action(a: ReviewNumericCoordinator.Action) = coord.apply(coord.view(),a)
                check(action(ReviewNumericCoordinator.Action.Next) == ReviewNumericCoordinator.Outcome.RELOAD_REQUIRED)
                check(coord.reload() == ReviewNumericCoordinator.Outcome.SAVED)
                check(action(ReviewNumericCoordinator.Action.Begin(request)) == ReviewNumericCoordinator.Outcome.SAVED)
                check(action(ReviewNumericCoordinator.Action.Next) == ReviewNumericCoordinator.Outcome.SAVED)
                val initialView = coord.view()
                check(initialView.exercise?.reference == null)
                check(other.reload() == ReviewNumericCoordinator.Outcome.SAVED)
                check(action(ReviewNumericCoordinator.Action.Submit) == ReviewNumericCoordinator.Outcome.INVALID)
                check(action(ReviewNumericCoordinator.Action.Notes("contas 🐍")) == ReviewNumericCoordinator.Outcome.SAVED)
                check(other.apply(other.view(),ReviewNumericCoordinator.Action.Answer("1")) == ReviewNumericCoordinator.Outcome.RELOAD_REQUIRED)
                check(coord.apply(initialView,ReviewNumericCoordinator.Action.Answer("1")) == ReviewNumericCoordinator.Outcome.REJECTED)
                val value = requireNotNull(coord.view().exercise).source.toInt()
                check(action(ReviewNumericCoordinator.Action.Answer((1-value).toString())) == ReviewNumericCoordinator.Outcome.SAVED)
                check(action(ReviewNumericCoordinator.Action.Submit) == ReviewNumericCoordinator.Outcome.SAVED)
                check(coord.view().exercise?.reference == null && coord.solvedIds().isEmpty())
                check(action(ReviewNumericCoordinator.Action.Retry) == ReviewNumericCoordinator.Outcome.SAVED)
                check(coord.view().exercise?.notes == "contas 🐍")
                check(action(ReviewNumericCoordinator.Action.Answer(value.toString())) == ReviewNumericCoordinator.Outcome.SAVED)
                check(coord.view().exercise?.reference == null)
                check(action(ReviewNumericCoordinator.Action.Submit) == ReviewNumericCoordinator.Outcome.SAVED)
                check(coord.view().exercise?.reference == value.toString())
                check(action(ReviewNumericCoordinator.Action.Finish) == ReviewNumericCoordinator.Outcome.SAVED)
                val id = requireNotNull(coord.view().exercise).sessionId
                check(action(ReviewNumericCoordinator.Action.Archive) == ReviewNumericCoordinator.Outcome.SAVED)
                check(coord.view().exercise == null && coord.solvedIds() == listOf(id))
                check(coord.consult(id)?.notes == "contas 🐍")
                check(coord.consult(id)?.attemptNumber == 2)
                check(action(ReviewNumericCoordinator.Action.Next) == ReviewNumericCoordinator.Outcome.SAVED)
                check(other.reload() == ReviewNumericCoordinator.Outcome.SAVED && other.view() == coord.view())
            } finally {
                AtomicFile(base).delete()
                AtomicFile(File(base.path+"-round")).delete()
                File(base.path+"-archive").deleteRecursively()
            }
            android.util.Log.i("PythotecaProbe","REVIEW_NUMERIC_COORDINATOR_OK")
            android.util.Log.i("PythotecaProbe","REVIEW_NUMERIC_STORE_OK")
        } finally { AtomicFile(file).delete(); archive.deleteRecursively() }
    }
}
