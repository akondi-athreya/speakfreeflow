package com.freeflow.voiceime

/**
 * Telugu script to Latin letters, so dictated Telugu comes out as
 * "ela unnavu" rather than ఎలా ఉన్నావు.
 *
 * This is transliteration, not translation: the words stay Telugu, only the
 * letters change. Vowel length is deliberately collapsed (ఎ and ఏ both become
 * "e"), because doubled letters read wrong in casual typing — people write
 * "ela", not "elaa".
 */
object Transliterate {

    private const val VIRAMA = '\u0C4D'
    private const val ANUSVARA = '\u0C02'
    private const val VISARGA = '\u0C03'

    /** Consonants without their inherent vowel. */
    private val consonants = mapOf(
        'క' to "k", 'ఖ' to "kh", 'గ' to "g", 'ఘ' to "gh", 'ఙ' to "ng",
        'చ' to "ch", 'ఛ' to "chh", 'జ' to "j", 'ఝ' to "jh", 'ఞ' to "ny",
        'ట' to "t", 'ఠ' to "th", 'డ' to "d", 'ఢ' to "dh", 'ణ' to "n",
        'త' to "t", 'థ' to "th", 'ద' to "d", 'ధ' to "dh", 'న' to "n",
        'ప' to "p", 'ఫ' to "ph", 'బ' to "b", 'భ' to "bh", 'మ' to "m",
        'య' to "y", 'ర' to "r", 'ల' to "l", 'వ' to "v", 'శ' to "sh",
        'ష' to "sh", 'స' to "s", 'హ' to "h", 'ళ' to "l", 'ఱ' to "r",
        'ఴ' to "zh",
    )

    /** Standalone vowels. */
    private val vowels = mapOf(
        'అ' to "a", 'ఆ' to "a", 'ఇ' to "i", 'ఈ' to "i", 'ఉ' to "u",
        'ఊ' to "u", 'ఋ' to "ru", 'ఌ' to "lu", 'ఎ' to "e", 'ఏ' to "e",
        'ఐ' to "ai", 'ఒ' to "o", 'ఓ' to "o", 'ఔ' to "au",
    )

    /** Vowel signs that attach to a consonant and replace its inherent "a". */
    private val matras = mapOf(
        '\u0C3E' to "a", '\u0C3F' to "i", '\u0C40' to "i", '\u0C41' to "u",
        '\u0C42' to "u", '\u0C43' to "ru", '\u0C44' to "lu", '\u0C46' to "e",
        '\u0C47' to "e", '\u0C48' to "ai", '\u0C4A' to "o", '\u0C4B' to "o",
        '\u0C4C' to "au",
    )

    private val digits = mapOf(
        '౦' to "0", '౧' to "1", '౨' to "2", '౩' to "3", '౪' to "4",
        '౫' to "5", '౬' to "6", '౭' to "7", '౮' to "8", '౯' to "9",
    )

    fun containsTelugu(text: String): Boolean =
        text.any { it in '\u0C00'..'\u0C7F' }

    fun teluguToLatin(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]

            val consonant = consonants[ch]
            if (consonant != null) {
                out.append(consonant)
                val next = input.getOrNull(i + 1)
                when {
                    next == VIRAMA -> {
                        i += 2
                        continue
                    }
                    next != null && matras.containsKey(next) -> {
                        out.append(matras[next])
                        i += 2
                        continue
                    }
                    else -> {
                        out.append('a')
                        i += 1
                        continue
                    }
                }
            }

            val vowel = vowels[ch]
            if (vowel != null) {
                out.append(vowel)
                i++
                continue
            }

            when (ch) {
                ANUSVARA -> out.append('n')
                VISARGA -> out.append('h')
                else -> out.append(digits[ch] ?: ch)
            }
            i++
        }
        return out.toString()
    }
}
