package br.com.pythoteca.experimental.reader

import br.com.pythoteca.experimental.reader.catalog.ReviewBank

internal object ReviewIdentityCheck {
    fun run() {
        val revision = "a".repeat(40)
        val newer = "b".repeat(40)
        val purpose = ReviewSession.Purpose.RECOVERY
        fun item(id: String, answer: String = "b") = ReviewBank.Activity(
            id,"Sintética",listOf("aula101"),listOf("arquitetura"),"arquitetura",
            listOf("Objetivo"),"teste",1,"quiz","Escolha",emptyList(),"Referência",
            "Explicação",2,listOf(ReviewBank.Option("a","A"),ReviewBank.Option("b","B")),answer)
        val first = item("rev-0001")
        val second = item("rev-0002")
        val changed = item(first.id(),"a")
        val digest = ReviewController.activityDigest(first)
        check(digest == ReviewController.activityDigest(item(first.id())))
        check(digest != ReviewController.activityDigest(changed))
        check(digest != ReviewController.activityDigest(second))
        val controller = ReviewController(listOf(first,second),purpose)
        check(controller.draft("b") && controller.submit())
        controller.finish()
        val checkpoint = controller.checkpoint()
        check(checkpoint.activityDigests == listOf(digest,ReviewController.activityDigest(second)))
        val saved = ReviewCheckpointCodec.Saved(java.util.UUID.randomUUID().toString(),
            revision,listOf(first.id(),second.id()),checkpoint)
        check(ReviewCheckpointCodec.decode(ReviewCheckpointCodec.encode(saved)) == saved)
        val history = listOf(ReviewHistory.entry(saved))
        val exact = ReviewEvidence.consolidate(history,newer,mapOf(first.id() to digest))
        check(exact.profile(first.id(),purpose).correct == 1)
        check(exact.profile(second.id(),purpose).presented == 0)
        check(ReviewEvidence.consolidate(history,newer,mapOf(first.id() to
            ReviewController.activityDigest(changed))).profiles.isEmpty())
        val legacy = saved.copy(checkpoint=checkpoint.copy(activityDigests=emptyList()))
        val old = listOf(ReviewHistory.entry(legacy))
        check(ReviewEvidence.consolidate(old,newer,mapOf(first.id() to digest)).profiles.isEmpty())
        check(ReviewEvidence.consolidate(old,revision,mapOf(first.id() to digest)).profile(first.id(),purpose).correct == 1)
        check(ReviewController.restore(listOf(first,second),legacy.checkpoint).checkpoint() == checkpoint)
        check(runCatching { ReviewController.restore(listOf(first,second),
            checkpoint.copy(activityDigests=checkpoint.activityDigests.reversed())) }.isFailure)
        check(runCatching { ReviewController.restore(listOf(changed,second),checkpoint) }.isFailure)
        android.util.Log.i("PythotecaProbe","REVIEW_IDENTITY_OK")
    }
}
