package com.kinescope.desktop.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.kinescope.app.BypassVpnController
import com.kinescope.app.heartbeatSample
import com.kinescope.desktop.core.AppServices
import com.kinescope.desktop.platform.Str

/** The Home dashboard: how the bypass is doing, "Watch YouTube", the strategy check and the router controls. */
@Composable
fun HomeScreen() {
    val bypass = AppServices.bypass
    val search by bypass.search.collectAsState()
    val route by BypassVpnController.state.collectAsState()
    var automatic by remember { mutableStateOf(bypass.isAutomatic()) }
    var message by remember { mutableStateOf<String?>(null) }
    val chain = remember(search.finished, automatic, route.active) { bypass.chainWithNames() }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Section(Str("home_bypass_title")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    when {
                        route.starting -> Str("home_status_starting")
                        route.active -> Str("home_status_active")
                        else -> Str("home_status_off")
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { bypass.startSearch(full = false) }, enabled = !search.running) { Text(Str("home_refresh")) }
            }
            Heartbeat(active = route.active, modifier = Modifier.fillMaxWidth().height(56.dp))
            if (search.running) {
                if (search.fraction != null) LinearProgressIndicator(progress = { search.fraction ?: 0f }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(search.text, style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { bypass.stopSearch() }) { Text(Str("home_stop_check")) }
            } else if (search.text.isNotEmpty()) {
                Text(search.text, style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = route.active, onCheckedChange = { on ->
                    Thread { if (on) bypass.startRoute() else bypass.stopRoute() }.start()
                })
                Text(Str("home_route_switch"), modifier = Modifier.weight(1f))
            }
            Button(onClick = {
                Thread {
                    message = bypass.watchYouTube()?.let { Str(it) }
                }.start()
            }, modifier = Modifier.fillMaxWidth()) { Text(Str("home_watch_youtube")) }
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }

        Section(Str("home_strategy_title")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Switch(checked = automatic, onCheckedChange = {
                    bypass.setAutomatic(it)
                    automatic = it
                })
                Text(Str("home_auto_strategy"), modifier = Modifier.weight(1f))
            }
            if (chain.isEmpty()) {
                Text(Str("home_no_strategies"), style = MaterialTheme.typography.bodyMedium)
            } else if (!automatic) {
                ChoiceButton(
                    selected = chain.first().second.ifEmpty { Str("home_strategy_unnamed") },
                    options = chain.map { (it.second.ifEmpty { Str("home_strategy_unnamed") }) to it.first },
                    onPick = { bypass.pinStrategy(it) }
                )
            } else {
                Text(Str("home_strategy_in_use", chain.first().second.ifEmpty { Str("home_strategy_unnamed") }), style = MaterialTheme.typography.bodyMedium)
            }
        }

        Section(Str("home_hints_title")) {
            Text(Str("home_hint_router"), style = MaterialTheme.typography.bodyMedium)
            Text(Str("home_hint_watch"), style = MaterialTheme.typography.bodyMedium)
            Text(Str("home_hint_downloads"), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The heartbeat line of the dashboard: a green pulse running along it while the route is up, a flat grey line while it is off. */
@Composable
private fun Heartbeat(active: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "heartbeat")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )
    val lineColor = if (active) Color(0xFF22C55E) else Color(0xFF94A3B8)
    Canvas(modifier) {
        val mid = size.height / 2f
        if (!active) {
            drawLine(lineColor, Offset(0f, mid), Offset(size.width, mid), strokeWidth = 3f, cap = StrokeCap.Round)
            return@Canvas
        }
        val path = Path()
        val steps = 240
        for (i in 0..steps) {
            val x = i / steps.toFloat()
            val y = mid - heartbeatSample((x + phase) % 1f) * (size.height * 0.45f)
            if (i == 0) path.moveTo(0f, y) else path.lineTo(x * size.width, y)
        }
        drawPath(path, lineColor, style = Stroke(width = 3f, cap = StrokeCap.Round))
    }
}
