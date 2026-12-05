package br.com.pythoteca.experimental.reader

internal object ReviewNumericCheck {
    fun run() {
        val binary = ReviewNumeric.Family(10,2)
        val decimal = ReviewNumeric.Family(2,10,8)
        val spec = ReviewNumeric.Spec(1,binary,42)
        check(ReviewNumeric.question(spec).source == "42")
        check(ReviewNumeric.reference(spec,"") == null)
        check(ReviewNumeric.reference(spec,"101011") == null)
        check(ReviewNumeric.verify(spec,"102010") == ReviewNumeric.Verdict.INVALID)
        check(ReviewNumeric.verify(spec,"101011") == ReviewNumeric.Verdict.INCORRECT)
        check(ReviewNumeric.reference(spec,"00101010") == "101010")
        check(ReviewNumeric.question(ReviewNumeric.Spec(1,decimal,42)).source == "00101010")
        for (base in 2..36) {
            for (value in listOf(0,1,base-1,base,42,255,256,65535)) {
                val oracle = Integer.toString(value,base)
                check(ReviewNumeric.format(value,base).equals(oracle,ignoreCase=true))
                check(ReviewNumeric.parse(oracle,base) == value)
                check(ReviewNumeric.parse("00"+oracle,base) == value)
            }
            check(ReviewNumeric.parse(Integer.toString(65536,base),base) == null)
        }
        for (bad in listOf("-1","+1","0b1","1 0","１","1".repeat(129))) {
            check(ReviewNumeric.parse(bad,2) == null)
        }
        val hex = ReviewNumeric.Spec(1,ReviewNumeric.Family(16,10),255)
        check(ReviewNumeric.question(hex).source == "FF")
        check(ReviewNumeric.verify(hex,"255") == ReviewNumeric.Verdict.CORRECT)
        check(runCatching { ReviewNumeric.generate(hex.family,8,1L,emptySet(),4) }.isFailure)
        val all = ReviewNumeric.generate(binary,5,17L,emptySet(),50)
        check(all.size == 32 && all.map { it.value }.toSet() == (0..31).toSet())
        check(all == ReviewNumeric.generate(binary,5,17L,emptySet(),50))
        val used = all.take(12).map { it.id }.toSet()
        check(ReviewNumeric.generate(binary,5,17L,used,50) == all.drop(12))
        check(ReviewNumeric.generate(binary,5,17L,all.map { it.id }.toSet(),50).isEmpty())
        check(ReviewNumeric.generate(ReviewNumeric.Family(2,10,3),5,Long.MIN_VALUE,emptySet(),50)
            .map { it.value }.toSet() == (0..7).toSet())
        android.util.Log.i("PythotecaProbe","REVIEW_NUMERIC_OK")
    }
}
