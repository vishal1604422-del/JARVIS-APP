package com.vishu.jarvis2

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local, persistent notes / to-do / expense storage for JARVIS.
 *
 * Public API intentionally matches PhoneCommands.kt:
 *   addTodo(ctx, text), todos(ctx), clearTodos(ctx)
 *   addNote(ctx, text), notes(ctx)
 *   addExpense(ctx, amount, description), fmt(amount)
 *   expenseToday(ctx), expenseTotal(ctx)
 *
 * All data stays in this app's private SharedPreferences. No network access is used.
 */
object JarvisNotes {
    private const val PREFS_NAME = "jarvis_notes_store_v1"
    private const val KEY_TODOS = "todos_json"
    private const val KEY_NOTES = "notes_json"
    private const val KEY_EXPENSES = "expenses_json"

    private const val MAX_TEXT_LENGTH = 500
    private const val MAX_TODOS = 500
    private const val MAX_NOTES = 500
    private const val MAX_EXPENSES = 1000

    private val lock = Any()

    private data class Expense(
        val amount: Double,
        val description: String,
        val timestamp: Long
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun cleanText(value: String): String =
        value.replace(Regex("[\\u0000-\\u001F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_TEXT_LENGTH)

    private fun readStrings(context: Context, key: String): MutableList<String> {
        val raw = prefs(context).getString(key, null) ?: return mutableListOf()
        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<String>()
            for (index in 0 until array.length()) {
                val item = array.optString(index, "")
                val cleaned = cleanText(item)
                if (cleaned.isNotBlank()) result.add(cleaned)
            }
            result
        } catch (_: Exception) {
            // A damaged preference should not crash the assistant.
            mutableListOf()
        }
    }

    private fun writeStrings(context: Context, key: String, values: List<String>) {
        val array = JSONArray()
        values.takeLast(when (key) {
            KEY_TODOS -> MAX_TODOS
            else -> MAX_NOTES
        }).forEach { array.put(it) }
        prefs(context).edit().putString(key, array.toString()).apply()
    }

    /** Adds a to-do item. Repeated identical items are ignored. */
    fun addTodo(context: Context, text: String) {
        val item = cleanText(text)
        if (item.isBlank()) return

        synchronized(lock) {
            val list = readStrings(context, KEY_TODOS)
            if (list.none { it.equals(item, ignoreCase = true) }) {
                list.add(item)
                writeStrings(context, KEY_TODOS, list)
            }
        }
    }

    /** Returns a stable, oldest-first snapshot of the current to-do list. */
    fun todos(context: Context): List<String> = synchronized(lock) {
        readStrings(context, KEY_TODOS).toList()
    }

    /** Removes all to-do items, but does not touch saved notes or expenses. */
    fun clearTodos(context: Context) {
        synchronized(lock) {
            prefs(context).edit().remove(KEY_TODOS).apply()
        }
    }

    /** Saves a note. Exact duplicates are ignored to prevent repeated voice-recognition saves. */
    fun addNote(context: Context, text: String) {
        val note = cleanText(text)
        if (note.isBlank()) return

        synchronized(lock) {
            val list = readStrings(context, KEY_NOTES)
            if (list.none { it.equals(note, ignoreCase = true) }) {
                list.add(note)
                writeStrings(context, KEY_NOTES, list)
            }
        }
    }

    /** Returns saved notes in the order they were added. */
    fun notes(context: Context): List<String> = synchronized(lock) {
        readStrings(context, KEY_NOTES).toList()
    }

    /** Optional management helper for a future clear-notes voice command. */
    fun clearNotes(context: Context) {
        synchronized(lock) {
            prefs(context).edit().remove(KEY_NOTES).apply()
        }
    }

    /** Records a positive expense amount and an optional description. */
    fun addExpense(context: Context, amount: Double, description: String) {
        if (!amount.isFinite() || amount <= 0.0 || amount > 1_000_000_000.0) return

        val safeDescription = cleanText(description)
        synchronized(lock) {
            val expenses = readExpenses(context).toMutableList()
            expenses.add(
                Expense(
                    amount = amount,
                    description = safeDescription,
                    timestamp = System.currentTimeMillis()
                )
            )
            writeExpenses(context, expenses.takeLast(MAX_EXPENSES))
        }
    }

    /** Formats a rupee amount without adding a currency symbol (caller adds 'रुपये'). */
    fun fmt(amount: Double): String {
        val safeAmount = if (amount.isFinite()) amount.coerceAtLeast(0.0) else 0.0
        return NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN")).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 2
            isGroupingUsed = true
        }.format(safeAmount)
    }

    /** Sum of expenses recorded on the phone's current local calendar day. */
    fun expenseToday(context: Context): Double {
        val today = dayKey(System.currentTimeMillis())
        return synchronized(lock) {
            readExpenses(context)
                .filter { dayKey(it.timestamp) == today }
                .sumOf { it.amount }
        }
    }

    /** Sum of all retained expense records. */
    fun expenseTotal(context: Context): Double = synchronized(lock) {
        readExpenses(context).sumOf { it.amount }
    }

    /** Optional helper: clears expense history without changing notes or to-dos. */
    fun clearExpenses(context: Context) {
        synchronized(lock) {
            prefs(context).edit().remove(KEY_EXPENSES).apply()
        }
    }

    private fun dayKey(timestamp: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(timestamp))

    private fun readExpenses(context: Context): List<Expense> {
        val raw = prefs(context).getString(KEY_EXPENSES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<Expense>()
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val amount = item.optDouble("amount", Double.NaN)
                val timestamp = item.optLong("timestamp", 0L)
                if (!amount.isFinite() || amount <= 0.0 || timestamp <= 0L) continue
                result.add(
                    Expense(
                        amount = amount,
                        description = cleanText(item.optString("description", "")),
                        timestamp = timestamp
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeExpenses(context: Context, expenses: List<Expense>) {
        val array = JSONArray()
        expenses.takeLast(MAX_EXPENSES).forEach { expense ->
            array.put(
                JSONObject()
                    .put("amount", expense.amount)
                    .put("description", expense.description)
                    .put("timestamp", expense.timestamp)
            )
        }
        prefs(context).edit().putString(KEY_EXPENSES, array.toString()).apply()
    }
}

