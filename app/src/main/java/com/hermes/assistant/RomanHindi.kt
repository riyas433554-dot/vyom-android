package com.hermes.assistant

/**
 * V: Roman Hinglish -> Devanagari transliteration for the local Hindi TTS voice.
 * Vyom's replies usually come back in Roman Hinglish; the Sherpa Hindi voice
 * only speaks Devanagari, so without this step the voice chain silently fell
 * back to the flat Android TTS (the owner's "feeki awaz" complaint). The
 * converter follows ordinary Hinglish spelling habits with word-final schwa
 * deletion; a small dictionary pins the common function words where the
 * letter rules alone would miss (ka/ki/ke/mein/hai/...).
 */
internal object RomanHindi {

    private val wordMap = mapOf(
        "main" to "मैं", "mein" to "में", "mujhe" to "मुझे", "mera" to "मेरा", "meri" to "मेरी", "mere" to "मेरे",
        "hai" to "है", "hain" to "हैं", "ho" to "हो", "hun" to "हूँ", "hoon" to "हूँ",
        "ka" to "का", "ki" to "की", "ke" to "के", "ko" to "को", "se" to "से", "ne" to "ने", "par" to "पर", "pe" to "पे",
        "aur" to "और", "tum" to "तुम", "aap" to "आप", "aapka" to "आपका", "aapki" to "आपकी", "aapke" to "आपके",
        "kya" to "क्या", "kyun" to "क्यों", "kyunki" to "क्योंकि", "kab" to "कब", "kahan" to "कहाँ",
        "kaisa" to "कैसा", "kaisi" to "कैसी", "kaise" to "कैसे",
        "nahi" to "नहीं", "nahin" to "नहीं", "mat" to "मत", "bhi" to "भी", "hi" to "ही",
        "uska" to "उसका", "uski" to "उसकी", "uske" to "उसके", "iska" to "इसका", "iski" to "इसकी", "iske" to "इसके",
        "yeh" to "यह", "woh" to "वह", "ye" to "ये", "wo" to "वो", "in" to "इन", "un" to "उन", "is" to "इस", "us" to "उस",
        "bahut" to "बहुत", "bohot" to "बहुत",
        "raha" to "रहा", "rahi" to "रही", "rahe" to "रहे", "tha" to "था", "thi" to "थी", "the" to "थे",
        "kar" to "कर", "karo" to "करो", "karke" to "करके", "do" to "दो", "de" to "दे", "lo" to "लो", "le" to "ले",
        "hua" to "हुआ", "hoga" to "होगा", "hogi" to "होगी", "hoye" to "हुये",
        "samajh" to "समझ", "samjhao" to "समझाओ", "samjhaya" to "समझाया", "samjho" to "समझो",
        "bolo" to "बोलो", "bol" to "बोल", "suno" to "सुनो", "sun" to "सुन",
        "chahiye" to "चाहिए", "chahta" to "चाहता", "chahti" to "चाहती", "chahte" to "चाहते",
        "bilkul" to "बिल्कुल", "zaroor" to "ज़रूर", "aaj" to "आज", "kal" to "कल", "abhi" to "अभी",
        "phir" to "फिर", "lekin" to "लेकिन", "isliye" to "इसलिए", "kyunke" to "क्योंकि",
        "waala" to "वाला", "vaala" to "वाला", "waali" to "वाली", "vaali" to "वाली",
        "naam" to "नाम", "kaam" to "काम", "baat" to "बात",
        "theek" to "ठीक", "thik" to "ठीक", "accha" to "अच्छा", "achha" to "अच्छा",
        "kuch" to "कुछ", "koi" to "कोई", "bhai" to "भाई", "yaar" to "यार",
        "batao" to "बताओ", "bata" to "बता", "dikhao" to "दिखाओ", "khelo" to "खेलो",
        "namaste" to "नमस्ते", "shukriya" to "शुक्रिया", "dhanyavaad" to "धन्यवाद",
        "tha" to "था", "hoga" to "होगा", "sakta" to "सकता", "sakti" to "सकती", "sakte" to "सकते",
        "chala" to "चला", "chalo" to "चलो", "chal" to "चल", "gaya" to "गया", "gayi" to "गई",
        "aaya" to "आया", "aayi" to "आई", "aaye" to "आये", "jao" to "जाओ", "ja" to "जा",
        "raha" to "रहा", "rahi" to "रही"
    )

    private val hindiWords: Set<String> = wordMap.keys + setOf(
        "ek", "samim", "vyom", "thoda", "zyada", "pehle", "baad", "andar", "bahar", "upar", "neeche",
        "saath", "liye", "bina", "ghar", "paas", "saamne", "peeche", "kabhi", "hamesha", "firse", "dobara",
        "khol", "kholo", "band", "chalu", "karna", "hona", "hoti", "hota", "hote", "karne", "karen", "karein",
        "bhejo", "bhejna", "pakad", "ruk", "ruko", "khel", "padho", "likho", "kha", "khao",
        "kaisa", "kaisi", "aisa", "aisi", "jaisa", "jaisi", "waisa", "vaisa",
        "kitna", "kitni", "kitne", "kaisa", "kidhar", "udhar", "idhar", "yehi", "wahi", "isko", "usko",
        "sab", "sabhi", "sabko", "hum", "humko", "humein", "log", "dost", "sirf", "bilkul",
        "thoda", "bahut", "bohot", "zyaada", "kam", "kaam", "baaki", "baad", "pehle", "ab", "tab"
    )

    private val latinWord = Regex("[A-Za-z]+")

    /**
     * Hinglish detector for TTS routing: Latin text with enough Hindi words
     * goes to the Hindi voice (after transliteration); pure English goes to
     * the English voice. Two lexicon hits, or one hit in a short sentence.
     */
    fun isHinglish(text: String): Boolean {
        val words = latinWord.findAll(text).map { it.value.lowercase() }.toList()
        if (words.size < 2) return false
        val hits = words.count { it in hindiWords }
        return hits >= 2 || (hits == 1 && words.size <= 4)
    }

    fun toDevanagari(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.code in 65..122 && c.isLetter()) {
                var j = i
                while (j < text.length && text[j].code in 65..122 && text[j].isLetter()) j++
                val word = text.substring(i, j).lowercase()
                out.append(wordMap[word] ?: transliterateWord(word))
                i = j
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private val consonants: List<Pair<String, String>> = listOf(
        "chh" to "छ", "kh" to "ख", "gh" to "घ", "ng" to "ङ", "ch" to "च", "jh" to "झ",
        "th" to "थ", "dh" to "ध", "ph" to "फ", "bh" to "भ", "sh" to "श", "zh" to "झ़",
        "gy" to "ग्य",
        "k" to "क", "g" to "ग", "j" to "ज", "t" to "त", "d" to "द", "n" to "न", "p" to "प",
        "f" to "फ", "b" to "ब", "m" to "म", "y" to "य", "r" to "र", "l" to "ल", "v" to "व", "w" to "व",
        "s" to "स", "h" to "ह", "z" to "ज़", "c" to "क", "q" to "क", "x" to "क्स"
    )

    private val vowels: List<Pair<String, String>> = listOf(
        "aa" to "आ", "ee" to "ई", "ii" to "ई", "oo" to "ऊ", "uu" to "ऊ", "ou" to "ऊ", "ei" to "ई",
        "ai" to "ऐ", "au" to "औ", "ri" to "ऋ",
        "a" to "अ", "i" to "इ", "u" to "उ", "e" to "ए", "o" to "ओ"
    )

    private fun vowelSign(v: String): String = when (v) {
        "aa" -> "ा"
        "i" -> "ि"
        "ee", "ii", "ei" -> "ी"
        "u" -> "ु"
        "oo", "uu", "ou" -> "ू"
        "e" -> "े"
        "ai" -> "ै"
        "o" -> "ो"
        "au" -> "ौ"
        "ri" -> "ृ"
        else -> "" // inherent "a" takes no sign
    }

    private fun transliterateWord(w: String): String {
        val sb = StringBuilder()
        var i = 0
        var atStart = true
        while (i < w.length) {
            val cons = consonants.firstOrNull { w.startsWith(it.first, i) }
            if (cons != null && !(atStart && cons.first == "ng")) {
                val afterIdx = i + cons.first.length
                val vow = vowels.firstOrNull { w.startsWith(it.first, afterIdx) }
                sb.append(cons.second)
                if (vow != null) {
                    if (vow.first != "a") sb.append(vowelSign(vow.first))
                    i = afterIdx + vow.first.length
                } else {
                    // No vowel follows: virama inside a word, silent schwa at the end.
                    if (afterIdx < w.length) sb.append("्")
                    i = afterIdx
                }
                atStart = false
                continue
            }
            val vow = vowels.firstOrNull { w.startsWith(it.first, i) }
            if (vow != null) {
                sb.append(if (atStart) vow.second else vowelSign(vow.first))
                i += vow.first.length
                atStart = false
                continue
            }
            sb.append(w[i])
            i++
        }
        return sb.toString()
    }
}
