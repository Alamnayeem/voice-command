package com.offlinevoicecommander.utils

import kotlin.math.min

object TextNormalizer {

    private val banglaAppAliases: Map<String, List<String>> = mapOf(
        "ফেসবুক" to listOf("facebook", "fb"),
        "ইউটিউব" to listOf("youtube", "yt"),
        "হোয়াটসঅ্যাপ" to listOf("whatsapp"),
        "হোয়াটসঅ্যাপ" to listOf("whatsapp"),
        "মেসেঞ্জার" to listOf("messenger"),
        "ইনস্টাগ্রাম" to listOf("instagram"),
        "ক্রোম" to listOf("chrome"),
        "ক্যামেরা" to listOf("camera"),
        "গ্যালারি" to listOf("gallery", "photos"),
        "ফোন" to listOf("phone", "dialer"),
        "মেসেজ" to listOf("messages", "sms"),
        "সেটিংস" to listOf("settings"),
        "টেলিগ্রাম" to listOf("telegram"),
        "জিমেইল" to listOf("gmail"),
        "ম্যাপস" to listOf("maps")
    )

    fun normalize(input: String): String {
        return input
            .trim()
            .lowercase()
            .replace(Regex("[।.,!?\"'`;:()\\[\\]{}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun expandBanglaAppAlias(query: String): List<String> {
        val norm = normalize(query)
        val results = mutableListOf(norm)
        banglaAppAliases.forEach { (bnWord, enList) ->
            if (norm.contains(bnWord)) {
                results.addAll(enList)
            }
        }
        return results.distinct()
    }

    fun containsBanglaCharacters(text: String): Boolean {
        return text.any { ch -> ch in '\u0980'..'\u09FF' }
    }

    fun similarityScore(a: String, b: String): Double {
        val s1 = normalize(a)
        val s2 = normalize(b)
        if (s1.isEmpty() || s2.isEmpty()) return 0.0
        if (s1 == s2) return 1.0
        if (s2.contains(s1) || s1.contains(s2)) return 0.88
        val dist = levenshtein(s1, s2)
        val maxLen = maxOf(s1.length, s2.length)
        return 1.0 - (dist.toDouble() / maxLen.toDouble())
    }

    private fun levenshtein(lhs: String, rhs: String): Int {
        val m = lhs.length
        val n = rhs.length
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in 0..m) dp[i][0] = i
        for (j in 0..n) dp[0][j] = j
        for (i in 1..m) {
            for (j in 1..n) {
                val cost = if (lhs[i - 1] == rhs[j - 1]) 0 else 1
                dp[i][j] = min(
                    min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                    dp[i - 1][j - 1] + cost
                )
            }
        }
        return dp[m][n]
    }
}
