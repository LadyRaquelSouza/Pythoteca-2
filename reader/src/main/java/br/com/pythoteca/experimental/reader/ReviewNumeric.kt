package br.com.pythoteca.experimental.reader

/** Local deterministic numeric exercises. No answer or solution in public question.
 * Version 1 supports unsigned integers, binary and decimal generation only.
 * Radix parser/formatter support 2..36 for future approved families.
 */
internal object ReviewNumeric {
    const val VERSION = 1
    const val MAX_VALUE = 65535
    enum class Verdict { CORRECT, INCORRECT, INVALID }
    data class Family(val sourceBase: Int, val targetBase: Int, val width: Int = 0) {
        init {
            require(sourceBase in 2..36 && targetBase in 2..36 && sourceBase != targetBase)
            require(width in 0..16)
        }
    }
    data class Spec(val version: Int, val family: Family, val value: Int) {
        init {
            require(version == VERSION && value in 0..MAX_VALUE)
            require(family.width == 0 || format(value,family.sourceBase).length <= family.width)
        }
        val id: String get() = "numeric-v$version-${family.sourceBase}-${family.targetBase}-${family.width}-$value"
    }
    data class Question(val id: String, val source: String, val sourceBase: Int, val targetBase: Int)
    fun question(spec: Spec): Question = Question(spec.id,
        format(spec.value,spec.family.sourceBase).padStart(spec.family.width,'0'),
        spec.family.sourceBase,spec.family.targetBase)

    /** ASCII digits only; surrounding whitespace allowed; leading zeroes equivalent.
     * No sign, separator, radix prefix or Unicode numeral. Overflow is invalid.
     */
    fun parse(text: String, base: Int): Int? {
        require(base in 2..36)
        if (text.length > 128) return null
        val raw = text.trim()
        if (raw.isEmpty()) return null
        var value = 0
        for (c in raw) {
            val digit = when (c) {
                in '0'..'9' -> c-'0'
                in 'A'..'Z' -> c-'A'+10
                in 'a'..'z' -> c-'a'+10
                else -> return null
            }
            if (digit >= base || value > (MAX_VALUE-digit)/base) return null
            value = value*base+digit
        }
        return value
    }

    fun format(value: Int, base: Int): String {
        require(value in 0..MAX_VALUE && base in 2..36)
        if (value == 0) return "0"
        var remaining = value
        val out = StringBuilder()
        while (remaining > 0) {
            out.append("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"[remaining%base])
            remaining /= base
        }
        return out.reverse().toString()
    }

    fun verify(spec: Spec, answer: String): Verdict {
        val value = parse(answer,spec.family.targetBase) ?: return Verdict.INVALID
        return if (value == spec.value) Verdict.CORRECT else Verdict.INCORRECT
    }

    /** Only a correct submitted answer unlocks the canonical reference. */
    fun reference(spec: Spec, submitted: String): String? =
        if (verify(spec,submitted) == Verdict.CORRECT) format(spec.value,spec.family.targetBase) else null

    /** Finite permutation, stable across platforms. Caller persists used IDs;
     * generation is not yet connected to the review controller or history.
     */
    fun generate(family: Family, bits: Int, seed: Long, usedIds: Set<String>, limit: Int): List<Spec> {
        require((family.sourceBase == 2 && family.targetBase == 10) ||
            (family.sourceBase == 10 && family.targetBase == 2))
        require(bits in 1..16 && limit in 1..50 && usedIds.size <= 131072)
        val size = 1 shl bits
        val start = Math.floorMod(seed,size.toLong()).toInt()
        val stride = (Math.floorMod(seed xor (seed ushr 32),size.toLong()).toInt() or 1)
        val selected = ArrayList<Spec>()
        for (i in 0 until size) {
            val value = ((start.toLong()+i.toLong()*stride)%size).toInt()
            if (family.width != 0 && format(value,family.sourceBase).length > family.width) continue
            val spec = Spec(VERSION,family,value)
            if (spec.id !in usedIds) selected.add(spec)
            if (selected.size == limit) break
        }
        return java.util.List.copyOf(selected)
    }
}
