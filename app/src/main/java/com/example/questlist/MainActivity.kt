package com.example.questlist

import android.Manifest
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val Purple = Color(0xFF6C4DF6)
val Cream = Color(0xFFFFF9F0)
val Ink = Color(0xFF1F1B2E)
val Gold = Color(0xFFFFB020)
val Lavender = Color(0xFFEDE8FF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 && savedInstanceState == null) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Purple, background = Cream, surface = Cream,
                    onBackground = Ink, onSurface = Ink, secondaryContainer = Lavender
                )
            ) { QuestScreen() }
        }
    }

    override fun onResume() {
        super.onResume()
        Repo.refresh(this) // picks up a new day
    }
}

@Composable
fun QuestScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by remember { Repo.state(context) }.collectAsState()
    var selected by rememberSaveable { mutableStateOf(Category.DAILY) }
    var adding by rememberSaveable { mutableStateOf(false) }

    var settings by rememberSaveable { mutableStateOf(false) }
    var win by remember { mutableStateOf<Win?>(null) }

    val reminderFormatter = remember { DateTimeFormatter.ofPattern("MMM d, h:mm a") }
    val timeOnlyFormatter = remember { DateTimeFormatter.ofPattern("h:mm a") }

    // Keep the widget in step with every change made in the app.
    LaunchedEffect(state) { QuestWidget().updateAll(context) }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            floatingActionButton = {
                ExtendedFloatingActionButton(
                    onClick = { adding = true },
                    containerColor = Purple,
                    contentColor = Color.White
                ) { Text("+  Add goal") }
            }
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                LevelCard(state.xp, onSettings = { settings = true })
                ScrollableTabRow(selectedTabIndex = selected.ordinal, edgePadding = 12.dp) {
                    Category.entries.forEach {
                        Tab(
                            selected = it == selected,
                            onClick = { selected = it },
                            text = { Text(it.label, fontSize = 16.sp) }
                        )
                    }
                }

                val goals = state.inCategory(selected)
                Column(Modifier.padding(16.dp)) {
                    Text("${goals.count { it.isDone }} of ${goals.size} done  •  +${selected.xp} XP each")
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { state.progress(selected) },
                        modifier = Modifier.fillMaxWidth().height(10.dp),
                        color = Purple,
                        trackColor = Lavender
                    )
                }

                if (goals.isEmpty()) {
                    Text("No goals here yet. Add your first one.", Modifier.padding(16.dp))
                }
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(goals, key = { it.id }) { goal ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = goal.isDone,
                                    onCheckedChange = {
                                        Repo.toggle(context, goal.id)?.let {
                                            win = it
                                            Celebrate.playSound(context)
                                        }
                                        scope.launch { QuestWidget().updateAll(context) }
                                    }
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        goal.title,
                                        fontSize = 17.sp,
                                        textDecoration = if (goal.isDone) TextDecoration.LineThrough else null
                                    )
                                    goal.reminderAt?.let { millis ->
                                        val dt = Instant.ofEpochMilli(millis)
                                            .atZone(ZoneId.systemDefault())
                                            .toLocalDateTime()
                                        val label = if (goal.repeatDaily) {
                                            "🔁 Daily at ${dt.format(timeOnlyFormatter)}"
                                        } else {
                                            "⏰ ${dt.format(reminderFormatter)}"
                                        }
                                        Text(
                                            label,
                                            fontSize = 13.sp,
                                            color = if (goal.isDone) Color.Gray else Purple
                                        )
                                    }
                                }
                                TextButton(onClick = { Repo.delete(context, goal.id) }) { Text("Delete") }
                            }
                        }
                    }
                }
            }
        }

        win?.let { CelebrationOverlay(it) { win = null } }
    }

    if (settings) SettingsDialog { settings = false }

    if (adding) {
        var title by rememberSaveable { mutableStateOf("") }
        var reminderAt by rememberSaveable { mutableStateOf<Long?>(null) }
        var repeatDaily by rememberSaveable { mutableStateOf(false) }

        fun openDateTimePicker() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                if (!alarmManager.canScheduleExactAlarms()) {
                    context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
                    return
                }
            }
            val now = LocalDateTime.now().plusMinutes(5)
            DatePickerDialog(
                context,
                { _, year, month, dayOfMonth ->
                    TimePickerDialog(
                        context,
                        { _, hourOfDay, minute ->
                            val picked = LocalDateTime.of(year, month + 1, dayOfMonth, hourOfDay, minute)
                            reminderAt = picked.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        },
                        now.hour,
                        now.minute,
                        false
                    ).show()
                },
                now.year,
                now.monthValue - 1,
                now.dayOfMonth
            ).apply {
                datePicker.minDate = System.currentTimeMillis() - 1000
            }.show()
        }

        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("New ${selected.label.lowercase()} goal") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Goal") },
                        singleLine = true
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { openDateTimePicker() }) {
                            val label = reminderAt?.let {
                                val dt = Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDateTime()
                                "⏰ ${dt.format(reminderFormatter)}"
} ?: "⏰ Set reminder"
Text(label)
}
if (reminderAt != null) {
TextButton(onClick = {
reminderAt = null
repeatDaily = false
}) {
Text("Clear")
}
}
}
if (selected == Category.DAILY && reminderAt != null) {
Row(
Modifier.fillMaxWidth(),
verticalAlignment = Alignment.CenterVertically
) {
Text("Repeat daily", Modifier.weight(1f))
Switch(
checked = repeatDaily,
onCheckedChange = { repeatDaily = it }
)
}
}
}
},
confirmButton = {
TextButton(
enabled = title.isNotBlank(),
onClick = {
Repo.add(context, title, selected, reminderAt, repeatDaily)
adding = false
}
) { Text("Add") }
},
dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } }
)
}
}
@Composable
fun LevelCard(xp: Int, onSettings: () -> Unit) {
Card(
Modifier.fillMaxWidth().padding(16.dp),
colors = CardDefaults.cardColors(containerColor = Purple, contentColor = Color.White),
shape = RoundedCornerShape(24.dp)
) {
Column(Modifier.padding(20.dp)) {
Row(verticalAlignment = Alignment.CenterVertically) {
Text("Level ${Levels.level(xp)}", Modifier.weight(1f))
TextButton(onClick = onSettings) { Text("⚙ Settings", color = Color.White) }
}
Text(Levels.title(xp), fontSize = 30.sp, fontWeight = FontWeight.Bold)
Spacer(Modifier.height(12.dp))
LinearProgressIndicator(
progress = { Levels.progress(xp) },
modifier = Modifier.fillMaxWidth().height(12.dp),
color = Gold,
trackColor = Color.White.copy(alpha = 0.3f)
)
Spacer(Modifier.height(6.dp))
Text("${Levels.xpIntoLevel(xp)} / ${Levels.xpForLevel(xp)} XP to next level")
}
}
}
