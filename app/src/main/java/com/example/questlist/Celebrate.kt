package com.example.questlist

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.random.Random

/** What just happened when a goal was ticked. */
data class Win(val title: String, val xp: Int, val newRank: String?) {
    val headline get() = if (newRank != null) "Level up: $newRank!" else "Goal complete!"
}

object Prefs {
    private fun prefs(context: Context) =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** null = phone's default notification sound, "" = silent. */
    fun sound(context: Context): String? = prefs(context).getString("sound", null)
    fun setSound(context: Context, value: String?) =
        prefs(context).edit().putString("sound", value).apply()

    fun popup(context: Context) = prefs(context).getBoolean("popup", true)
    fun setPopup(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("popup", value).apply()
}

object Celebrate {
    private const val CHANNEL = "wins"
    const val MAX_SOUND_MS = 4000L
    private var player: MediaPlayer? = null

    fun playSound(context: Context) {
        stop()
        val chosen = Prefs.sound(context)
        if (chosen == "") return
        val uri = chosen?.let(Uri::parse) ?: Settings.System.DEFAULT_NOTIFICATION_URI
        val next = MediaPlayer()
        runCatching {
            next.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .build()
            )
            next.setDataSource(context.applicationContext, uri)
            next.prepare()
            next.start()
            player = next
            Handler(Looper.getMainLooper()).postDelayed({ if (player === next) stop() }, MAX_SOUND_MS)
        }.onFailure { next.release() }
    }

    private fun stop() {
        player?.release()
        player = null
    }

    /** Pop-up used when a goal is ticked from the widget. */
    fun notify(context: Context, win: Win) {
        if (!Prefs.popup(context)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Goal completed", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null) // the app plays the chosen sound itself
                enableVibration(true)
            }
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        manager.notify(
            1,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(0xFF6C4DF6.toInt())
                .setContentTitle("🎉 ${win.headline}")
                .setContentText("${win.title}  •  +${win.xp} XP")
                .setContentIntent(open)
                .setAutoCancel(true)
                .setTimeoutAfter(10_000)
                .build()
        )
    }
}

private class Piece(
    val x: Float, val delay: Float, val speed: Float, val spin: Float, val color: Color
)

/** Full-screen confetti and banner; disappears by itself or on tap. */
@Composable
fun CelebrationOverlay(win: Win, onDone: () -> Unit) {
    val colors = listOf(Purple, Gold, Color(0xFFFF5C8A), Color(0xFF22C7A9), Color(0xFF3DA5FF))
    val pieces = remember(win) {
        List(120) {
            Piece(
                Random.nextFloat(), Random.nextFloat() * 0.35f,
                0.9f + Random.nextFloat() * 0.8f, Random.nextFloat() * 1080f, colors.random()
            )
        }
    }
    val time = remember(win) { Animatable(0f) }
    LaunchedEffect(win) {
        time.animateTo(1f, tween(2800, easing = LinearEasing))
    }
    LaunchedEffect(win) {
        delay(2800)
        onDone()
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable { onDone() },
        contentAlignment = Alignment.Center
    ) {
        Card(
            Modifier.padding(32.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White, contentColor = Ink),
            shape = RoundedCornerShape(28.dp)
        ) {
            Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("🏆", fontSize = 56.sp)
                Text(
                    win.headline, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                    color = Purple, textAlign = TextAlign.Center
                )
                Text(win.title, textAlign = TextAlign.Center)
                Text("+${win.xp} XP", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            pieces.forEach { p ->
                val t = (time.value - p.delay) * p.speed * 1.6f
                if (t > 0f) {
                    val spot = Offset(p.x * size.width, t * size.height - 20f)
                    rotate(p.spin * t, pivot = spot) {
                        drawRect(p.color, topLeft = spot, size = Size(9.dp.toPx(), 14.dp.toPx()))
                    }
                }
            }
        }
    }
}
