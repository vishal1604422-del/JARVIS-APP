package com.vishu.jarvis2

import android.content.Context

/**
 * Small contact-language helper used by PhoneExtra before contact lookup.
 * The resolver performs the actual fuzzy matching against the user's contacts.
 */
object BrainCommands {
    fun relation(context: Context, spoken: String): String {
        return spoken
            .replace(Regex("\\b(?:mera|meri|mere|my|the)\\b", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
