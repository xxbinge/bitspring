package dev.local.hifi.ui.player

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import dev.local.hifi.ui.theme.LocalTokens
import dev.local.hifi.ui.theme.Type
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

private const val FLOOR = -60.0
private const val SEGMENTS = 30

/** Top edge (dB) of segment [i]. */
private fun segDb(i: Int) = FLOOR + (i + 1) * -FLOOR / SEGMENTS

/**
 * The level meters' ballistics, as Display.svelte has them: instant attack, a release of
 * 0.8 dB per 40 ms frame (about 20 dB/s), and a peak mark that holds for 1.5 s, then sinks at
 * about 10 dB/s until the level meets it.
 */
class MeterBallistics(val channels: Int = 2) {
    val level = DoubleArray(channels) { FLOOR }
    val hold = DoubleArray(channels) { FLOOR }
    private val holdAt = LongArray(channels)

    fun step(peaks: List<Double>, nowMs: Long) {
        for (c in 0 until channels) {
            level[c] = maxOf(peaks.getOrElse(c) { FLOOR }, level[c] - 0.8, FLOOR)
            if (level[c] >= hold[c]) {
                hold[c] = level[c]
                holdAt[c] = nowMs
            } else if (nowMs - holdAt[c] > 1500) {
                hold[c] = max(level[c], hold[c] - 0.4)
            }
        }
    }

    val atRest: Boolean get() = level.all { it <= FLOOR } && hold.all { it <= FLOOR }

    /** The one segment the held peak falls in, or −1. */
    fun holdSegment(c: Int): Int {
        if (hold[c] <= FLOOR + 1) return -1
        return (ceil((hold[c] - FLOOR) * SEGMENTS / -FLOOR).toInt() - 1).coerceIn(0, SEGMENTS - 1)
    }
}

/**
 * Level meters, 30 segments from −60 dB, one per channel of [layout]:
 * Stereo → L/R, 5.1 → FL/FR/C/LFE/SL/SR, 7.1 → FL/FR/C/LFE/BL/BR/SL/SR.
 * They ask [meter] once per 40 ms while [playing], and keep going after a stop only until
 * they have fallen back to rest.
 */
@Composable
fun LevelMeters(playing: Boolean, layout: String, meter: suspend () -> List<Double>, modifier: Modifier = Modifier) {
    val labels = when (layout) {
        "5.1" , "6.1"-> listOf("FL", "FR", "C", "LFE", "SL", "SR")
        "7.1" -> listOf("FL", "FR", "C", "LFE", "BL", "BR", "SL", "SR")
        else -> listOf("L", "R")
    }
    val channels = labels.size
    val ballistics = remember(channels) { MeterBallistics(channels) }
    // One state bumped per frame redraws the ladders (Canvas reads it) without recomposing.
    val frame = remember { mutableStateOf(0) }
    LaunchedEffect(playing, channels) {
        var last = 0L
        while (playing || !ballistics.atRest) {
            val t = withFrameMillis { it }
            if (t - last >= 40) {
                last = t
                ballistics.step(if (playing) meter() else emptyList(), t)
                frame.value++
            }
        }
    }
    // A level meter reads left to right in every language, like a scale.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        // A layer of their own, with no glass in it: 25 redraws a second (and the figures beside
        // them) leave the signal card and its blurred pane as they were drawn.
        Column(modifier.graphicsLayer(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            labels.forEachIndexed { c, name -> MeterRow(name, c, ballistics, frame) }
        }
    }
}

@Composable
private fun MeterRow(name: String, c: Int, b: MeterBallistics, frame: MutableState<Int>) {
    val colors = LocalTokens.current.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        // 24dp for "FL"/"LFE", wider than the old 10dp that fit only "L"/"R".
        Text(name, style = Type.caption, color = colors.mist, modifier = Modifier.width(24.dp))
        Canvas(Modifier.weight(1f).padding(start = 10.dp).height(11.dp)) {
            frame.value
            val gap = 3.dp.toPx()
            val w = (size.width - gap * (SEGMENTS - 1)) / SEGMENTS
            val holdSeg = b.holdSegment(c)
            for (i in 0 until SEGMENTS) {
                val db = segDb(i)
                val lit = b.level[c] >= db - 0.01 || i == holdSeg
                val color = when {
                    !lit -> colors.track
                    db > -1 -> colors.alarm
                    else -> colors.played
                }
                drawRoundRect(color, Offset(i * (w + gap), 0f), Size(w, size.height), CornerRadius(1.dp.toPx()))
            }
        }
        DbFigure(b, c, frame)
    }
}

@Composable
private fun DbFigure(b: MeterBallistics, c: Int, frame: MutableState<Int>) {
    // Whole decibels change a few times a second at most: the text recomposes only then.
    val text by remember {
        derivedStateOf {
            frame.value
            val v = b.level[c]
            if (v <= FLOOR) "−∞" else v.roundToInt().toString().replace("-", "−")
        }
    }
    Text(text, style = Type.figures, color = LocalTokens.current.colors.mist, textAlign = TextAlign.End, modifier = Modifier.width(30.dp))
}