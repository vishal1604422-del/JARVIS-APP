package com.vishu.jarvis2

import android.content.Context

/**
 * Reminder summary entry points. These responses stay explicit until real data sources
 * (calendar, task list, expense tracker) are connected.
 */
object DailyCommands {
    fun briefing(context: Context): String =
        "आज की ब्रीफिंग के लिए अभी कोई कैलेंडर या शेड्यूल स्रोत कनेक्ट नहीं है।"

    fun todoSummary(context: Context): String =
        "अभी कोई टास्क सूची कनेक्ट नहीं है।"

    fun spendSummary(context: Context): String =
        "अभी कोई खर्च ट्रैकिंग स्रोत कनेक्ट नहीं है।"
}
