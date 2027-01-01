package com.example.questlist

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.delay

private val goalIdKey = ActionParameters.Key<Long>("goalId")

class QuestWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val flow = Repo.state(context)
        provideContent {
            val state by flow.collectAsState()
            val category = state.widgetCategory
            val goals = state.inCategory(category)
            val ink = TextStyle(color = ColorProvider(Ink), fontSize = 15.sp)

            Column(
                GlanceModifier.fillMaxSize().background(Cream).cornerRadius(20.dp).padding(12.dp)
            ) {
                Text(
                    "Lv ${Levels.level(state.xp)} ${Levels.title(state.xp)}  •  ${state.xp} XP",
                    style = TextStyle(
                        color = ColorProvider(Purple), fontSize = 16.sp, fontWeight = FontWeight.Bold
                    ),
                    modifier = GlanceModifier.clickable(actionStartActivity<MainActivity>())
                )
                Spacer(GlanceModifier.height(6.dp))
                Text(
                    "${category.label}: ${goals.count { it.isDone }}/${goals.size}  (tap to switch ›)",
                    style = ink,
                    modifier = GlanceModifier.fillMaxWidth().padding(vertical = 6.dp)
                        .clickable(actionRunCallback<NextCategoryAction>())
                )
                LinearProgressIndicator(
                    progress = state.progress(category),
                    modifier = GlanceModifier.fillMaxWidth().height(8.dp),
                    color = ColorProvider(Purple),
                    backgroundColor = ColorProvider(Color(0xFFEDE8FF))
                )
                Spacer(GlanceModifier.height(6.dp))
                if (goals.isEmpty()) {
                    Text(
                        "No goals yet. Tap to add.",
                        style = ink,
                        modifier = GlanceModifier.clickable(actionStartActivity<MainActivity>())
                    )
                } else {
                    LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight()) {
                        items(goals, itemId = { it.id }) { goal ->
                            CheckBox(
                                checked = goal.isDone,
                                onCheckedChange = actionRunCallback<ToggleAction>(
                                    actionParametersOf(goalIdKey to goal.id)
                                ),
                                text = goal.title,
                                style = ink,
                                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

class ToggleAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[goalIdKey] ?: return
        val win = Repo.toggle(context, id)
        QuestWidget().update(context, glanceId)
        if (win != null) {
            Celebrate.notify(context, win)
            Celebrate.playSound(context)
            delay(Celebrate.MAX_SOUND_MS) // keeps the app awake while the sound plays
        }
    }
}

class NextCategoryAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Repo.nextWidgetCategory(context)
        QuestWidget().update(context, glanceId)
    }
}

class QuestWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuestWidget()

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        Repo.refresh(context) // periodic redraw, so ticks reset on a new day
        super.onUpdate(context, appWidgetManager, appWidgetIds)
    }
}
