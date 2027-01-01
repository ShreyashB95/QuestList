package com.example.questlist

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth

/** Change xp here to tune rewards. */
enum class Category(val label: String, val xp: Int) {
    DAILY("Daily", 10),
    MONTHLY("Monthly", 50),
    YEARLY("Yearly", 200),
    LONG_TERM("Long term", 150),
    OPTIONAL("Optional", 5);

    /** A goal counts as done only within the period it was ticked in. */
    fun period(today: LocalDate = LocalDate.now()): String = when (this) {
        DAILY -> today.toString()
        MONTHLY -> YearMonth.from(today).toString()
        YEARLY -> today.year.toString()
        LONG_TERM, OPTIONAL -> "once"
    }
}

data class Goal(
    val id: Long,
    val title: String,
    val category: Category,
    val donePeriod: String = "",
    val reminderAt: Long? = null,
    val repeatDaily: Boolean = false
) {
    val isDone: Boolean get() = donePeriod == category.period()
}

data class AppState(
    val goals: List<Goal> = emptyList(),
    val xp: Int = 0,
    val widgetCategory: Category = Category.DAILY,
    val refresh: Long = 0 // bumped to redraw after the date changes
) {
    fun inCategory(c: Category) = goals.filter { it.category == c }

    fun progress(c: Category): Float {
        val list = inCategory(c)
        return if (list.isEmpty()) 0f else list.count { it.isDone }.toFloat() / list.size
    }
}

object Levels {
    /** Level names, lowest first. Edit freely. */
    private val names = listOf(
        "Wanderer", "Dune Walker", "Squire", "Knight", "Ranger",
        "Champion", "Warden", "Warlord", "Sovereign", "Legend"
    )

    /** Total XP needed to reach a level: 0, 100, 300, 600, 1000... */
    private fun threshold(level: Int) = 50 * level * (level - 1)

    fun level(xp: Int): Int {
        var l = 1
        while (xp >= threshold(l + 1)) l++
        return l
    }

    fun title(xp: Int) = names[minOf(level(xp), names.size) - 1]

    fun xpIntoLevel(xp: Int) = xp - threshold(level(xp))

    fun xpForLevel(xp: Int) = threshold(level(xp) + 1) - threshold(level(xp))

    fun progress(xp: Int) = xpIntoLevel(xp).toFloat() / xpForLevel(xp)
}

/** Single source of truth for both the app and the widget. */
object Repo {
    private const val PREFS = "quests"
    private const val KEY = "state"
    private val flow = MutableStateFlow(AppState())
    private var loaded = false

    @Synchronized
    fun state(context: Context): StateFlow<AppState> {
        if (!loaded) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, null)
                ?.let { flow.value = decode(it) }
            loaded = true
        }
        return flow
    }

    @Synchronized
    private fun change(context: Context, transform: (AppState) -> AppState) {
        val next = transform(state(context).value)
        flow.value = next
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, encode(next)).apply()
    }

    fun add(
        context: Context,
        title: String,
        category: Category,
        reminderAt: Long? = null,
        repeatDaily: Boolean = false
    ) {
        val id = System.currentTimeMillis()
        val cleanTitle = title.trim()
        val shouldRepeat = category == Category.DAILY && reminderAt != null && repeatDaily
        change(context) {
            it.copy(
                goals = it.goals + Goal(
                    id = id,
                    title = cleanTitle,
                    category = category,
                    reminderAt = reminderAt,
                    repeatDaily = shouldRepeat
                )
            )
        }
        if (reminderAt != null && reminderAt > System.currentTimeMillis()) {
            ReminderScheduler.scheduleReminder(context, id, cleanTitle, reminderAt, shouldRepeat)
        }
    }

    fun updateReminderTime(context: Context, id: Long, nextReminderAt: Long) = change(context) { s ->
        s.copy(goals = s.goals.map { if (it.id == id) it.copy(reminderAt = nextReminderAt) else it })
    }

    /** Deleting keeps the XP already earned and cancels any reminder. */
    fun delete(context: Context, id: Long) {
        ReminderScheduler.cancelReminder(context, id)
        change(context) { s ->
            s.copy(goals = s.goals.filterNot { it.id == id })
        }
    }

    /** Ticking adds XP, unticking takes it back. */
    /** Returns what to celebrate, or null if the goal was unticked. */
    fun toggle(context: Context, id: Long): Win? {
        var win: Win? = null
        change(context) { s ->
            val goal = s.goals.find { it.id == id } ?: return@change s
            val wasDone = goal.isDone
            val updated = goal.copy(donePeriod = if (wasDone) "" else goal.category.period())
            val xp = maxOf(0, s.xp + if (wasDone) -goal.category.xp else goal.category.xp)
            if (!wasDone) {
                if (!goal.repeatDaily) {
                    ReminderScheduler.cancelReminder(context, id)
                }
                val rank = if (Levels.level(xp) > Levels.level(s.xp)) Levels.title(xp) else null
                win = Win(goal.title, goal.category.xp, rank)
            }
            s.copy(goals = s.goals.map { if (it.id == id) updated else it }, xp = xp)
        }
        return win
    }

    fun resetProgress(context: Context) = change(context) { s ->
        s.copy(xp = 0, goals = s.goals.map { it.copy(donePeriod = "") })
    }

    fun eraseAll(context: Context) {
        state(context).value.goals.forEach { ReminderScheduler.cancelReminder(context, it.id) }
        change(context) { AppState() }
    }

    fun nextWidgetCategory(context: Context) = change(context) {
        val all = Category.entries
        it.copy(widgetCategory = all[(it.widgetCategory.ordinal + 1) % all.size])
    }

    fun refresh(context: Context) = change(context) {
        it.copy(refresh = System.currentTimeMillis())
    }

    private fun encode(s: AppState): String = JSONObject()
        .put("xp", s.xp)
        .put("widget", s.widgetCategory.name)
        .put("goals", JSONArray().apply {
            s.goals.forEach {
                put(
                    JSONObject().put("id", it.id).put("title", it.title)
                        .put("category", it.category.name).put("done", it.donePeriod)
                        .put("reminderAt", it.reminderAt ?: JSONObject.NULL)
                        .put("repeatDaily", it.repeatDaily)
                )
            }
        })
        .toString()

    private fun decode(text: String): AppState {
        val json = JSONObject(text)
        val array = json.getJSONArray("goals")
        return AppState(
            goals = (0 until array.length()).map { i ->
                val g = array.getJSONObject(i)
                val rem = if (g.has("reminderAt") && !g.isNull("reminderAt")) g.getLong("reminderAt") else null
                val rep = g.optBoolean("repeatDaily", false)
                Goal(
                    g.getLong("id"), g.getString("title"),
                    Category.valueOf(g.getString("category")), g.getString("done"),
                    rem, rep
                )
            },
            xp = json.getInt("xp"),
            widgetCategory = Category.valueOf(json.getString("widget"))
        )
    }
}
