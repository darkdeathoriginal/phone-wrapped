package app.phonewrapped

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

const val W = 1080f
const val H = 1920f

private val ORANGE = Color.parseColor("#FF6226")
private val INK = Color.parseColor("#260C16")
private val PINK = Color.parseColor("#FFC6DE")
private val BLUE = Color.parseColor("#2130C9")
private val WHITE = Color.parseColor("#FFF6F1")
private val PLUM = Color.parseColor("#3D1726")
private val MAUVE = Color.parseColor("#5C2A3D")

private typealias Ease = (Float) -> Float
private val out: Ease = { if (it >= 1) 1f else 1 - 2f.pow(-10 * it) }
private val io: Ease = { if (it < .5f) 8 * it.pow(4) else 1 - (-2 * it + 2).pow(4) / 2 }
private val cub: Ease = { 1 - (1 - it).pow(3) }
private val back: Ease = { if (it <= 0) 0f else 1 + 2.4f * (it - 1).pow(3) + 1.4f * (it - 1).pow(2) }
private fun cl(x: Float) = x.coerceIn(0f, 1f)
private fun p(t: Float, a: Float, d: Float, e: Ease = out) = e(cl((t - a) / d))
private fun turn(deg: Float) = deg * PI.toFloat() / 180

/** Draws any moment of the Wrapped on a 1080 x 1920 canvas. A frame depends only on its time, so the player and the video match. */
class Renderer(ctx: Context, private val d: Wrapped) {
    private val display = Typeface.createFromAsset(ctx.assets, "fonts/DelaGothicOne.ttf")
    private val body = figtree(ctx, 600)
    private val bold = figtree(ctx, 800)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val measure = Paint().apply { textSize = 100f }
    private val rect = RectF()
    private val path = Path()
    private lateinit var c: Canvas

    private enum class Wipe { PHONE, BANDS, CIRCLE, SLIDE }
    private class Scene(val len: Float, val bg: Int, val wipe: Wipe, val c1: Int, val c2: Int, val draw: (Float) -> Unit) { var start = 0f }

    private val top = d.apps[0]
    private val topGame = d.games.firstOrNull()?.takeIf { it.hours >= 1 }
    private val peaks: List<Int> = d.hours?.minutes?.let { m ->
        val a = m.indices.maxBy { m[it] }
        val far = m.indices.filter { min(abs(it - a), 24 - abs(it - a)) >= 3 }
        listOfNotNull(a, far.maxByOrNull { m[it] }?.takeIf { m[it] >= .9f * m[a] }).sorted()
    } ?: emptyList()

    private val scenes = buildList {
        add(Scene(3.5f, INK, Wipe.PHONE, INK, INK, ::intro))
        add(Scene(6.7f, ORANGE, Wipe.PHONE, PINK, INK, ::days))
        add(Scene(6.4f, PINK, Wipe.BANDS, BLUE, INK, ::topApp))
        if (d.apps.size >= 3) add(Scene(5.2f, INK, Wipe.CIRCLE, BLUE, ORANGE, ::topFive))
        if (d.trend.size >= 3) add(Scene(5.6f, BLUE, Wipe.SLIDE, PINK, ORANGE, ::trend))
        if (topGame != null) add(Scene(6.2f, ORANGE, Wipe.PHONE, INK, PINK, ::game))
        if (peaks.isNotEmpty()) add(Scene(5.6f, INK, Wipe.BANDS, PINK, BLUE, ::clock))
        if (d.unlocks > 0) add(Scene(5f, PINK, Wipe.CIRCLE, ORANGE, INK, ::unlocks))
        add(Scene(6.4f, BLUE, Wipe.SLIDE, ORANGE, INK, ::finale))
    }.also { var t = 0f; for (s in it) { s.start = t; t += s.len } }

    val duration = scenes.last().let { it.start + it.len }
    val starts = scenes.map { it.start }

    fun draw(canvas: Canvas, time: Float) {
        c = canvas
        for ((i, s) in scenes.withIndex()) {
            val l = time - s.start
            val next = scenes.getOrNull(i + 1)
            if (l < 0 || (next != null && time > next.start + 1)) continue
            if (i == 0 || l > 1) { fillAll(s.bg); s.draw(l); continue }
            fillPath(shape(s.wipe, p(l, 0f, .68f, io)), s.c1)
            fillPath(shape(s.wipe, p(l, .1f, .68f, io)), s.c2)
            c.save(); c.clipPath(shape(s.wipe, p(l, .2f, .7f, io)))
            fillAll(s.bg); s.draw(l); c.restore()
        }
    }

    // ---- scenes ----

    private fun intro(t: Float) {
        fillAll(ORANGE)
        val u = 6 + 16 * p(t, 0f, 1.7f) { it * it * (1.6f - .6f * it) }
        val cs = intArrayOf(PINK, BLUE, INK, ORANGE, PINK, BLUE, ORANGE, INK)
        for (n in 0 until 8) {
            val k = .06f * 1.6f.pow(u - n); val w = 900 * k; val h = 1850 * k
            if (w < 4) continue
            at(540f, 960f, rot = 14 * sin(t * 1.5f - n * .5f) * (1 - p(t, .8f, .9f, cub))) { rr(-w / 2, -h / 2, w, h, w * .15f, cs[n]) }
        }
        val s = d.year.toString(); val z = fit(s, 960f, 500f); val spread = p(t, 1.75f, 1.1f, back); val y = 960 + z * .36f
        if (t > 1.7f) for ((k, col) in listOf(2 to BLUE, 1 to PINK)) for (q in intArrayOf(-1, 1))
            tx(540f, y + q * k * z * .62f * spread + q * k * 6 * sin(t * 3), z, s, col, a = MID)
        var x = 540 - wd(s) * z / 2
        s.forEachIndexed { i, ch ->
            val a = 1.15f + i * .07f
            if (t > a) tx(x, y + (1 - p(t, a, .7f, back)) * 900, z, ch.toString(), ORANGE)
            x += wd(ch.toString()) * z
        }
        rise(t, 1.5f, 540f, 330f, fit("Your phone,", 900f, 104f), "Your phone,", WHITE, a = MID)
        rise(t, 1.65f, 540f, 1690f, fit("wrapped", 900f, 150f), "wrapped", WHITE, a = MID)
    }

    private fun days(t: Float) {
        val b = 1.75f
        listOf("How long", "did you", "look at", "this?").forEachIndexed { i, s -> rise(t, .35f + i * .11f, 80f, 760 + i * 155f, 136f, s, INK, leave = b + i * .05f) }
        if (t < b + .1f) return
        val q = t - b
        val total = (d.screenMs / DAY).toFloat(); val inDays = total >= 2
        val lit = total * p(q, .45f, 2.3f, io)
        val n = d.spanDays
        // The column count that gives the largest squares while every day still fits on the drawn phone's screen.
        fun cell(k: Int) = min(465f / k, 945f / ceil(n / k.toFloat()))
        val cols = (5..20).maxBy(::cell); val gap = cell(cols); val size = gap * .81f; val inset = 264.5f - (cols * gap - (gap - size)) / 2
        val litCount = floor(total).toInt()
        at(540f, 1305 + (1 - p(q, 0f, 1f, back)) * 1300, rot = 2.2f * sin(q * 1.3f)) {
            c.translate(-264.5f, -520f)
            rr(18f, 22f, 529f, 1040f, 74f, Color.parseColor("#C93C0A")); rr(0f, 0f, 529f, 1040f, 74f, INK)
            rr(16f, 16f, 497f, 1008f, 60f, PLUM); dot(264.5f, 44f, 10f, Color.parseColor("#12050A"))
            for (i in 0 until n) {
                val x = inset + i % cols * gap; val y = 72 + i / cols * gap
                val on = i < litCount && lit >= i + 1; val age = lit - i - 1 + max(0f, q - 2.6f) * 14
                val wave = if (q > 3) 1 + .16f * exp(-((q - 3.1f) * 28 - i / cols - i % cols).pow(2) / 9) else 1f
                val s = size * if (on) (1 + .5f * exp(-age * .45f)) * wave else 1f
                rr(x + (size - s) / 2, y + (size - s) / 2, s, s, size * .23f, if (on) (if (age < 5) WHITE else PINK) else MAUVE)
            }
        }
        val num = if (inDays) floor(lit + .001f).toInt().toString() else hoursText(d.screenMs / HOUR * p(q, .45f, 2.3f, io))
        val z = min(330f, 900 / wd(num))
        if (q > .4f) at(80f, 520f, s = 1 + .07f * exp(-((q - 2.8f) * 5).pow(2))) { tx(-6f, 0f, z, num, INK) }
        val line = if (inDays) "full days of screen time" else "hours of screen time"
        rise(q, .6f, 80f, 610f, fit(line, 920f, 66f), line, INK)
        rise(q, 2.7f, 80f, 688f, 44f, (if (inDays) "${int(d.screenMs / HOUR)} hours, or " else "That’s ") + "${perDay()} a day", INK, body)
        rise(q, 2.85f, 80f, 742f, 34f, "One square is one day, ${range()}", INK, body)
    }

    private fun topApp(t: Float) {
        listOf("Your", "top app", "was…").forEachIndexed { i, s -> rise(t, .35f + i * .11f, 80f, 860 + i * 171f, 150f, s, INK, leave = 1.35f + i * .05f) }
        val a = 1.6f; if (t < a) return
        val z = 212f; val w = (wd(top.label) + .28f) * z; val reps = ceil(W / w).toInt() + 2
        for (i in 0 until 9) {
            val q = p(t, a + i * .045f, .6f); val left = i % 2 == 0; val off = (t * 190 + i * 137) % w
            val x0 = (if (left) -1 else 1) * (1 - q) * 1300 + if (left) -off else off - w
            for (k in 0 until reps) tx(x0 + k * w, 178 + i * 215f, z, top.label, when (i % 3) { 1 -> ORANGE; 2 -> BLUE; else -> INK })
        }
        if (t <= 2.75f) return
        at(540f, 960f, s = .92f * p(t, 2.75f, .75f, back), rot = -5 + 2 * sin(t * 1.7f)) {
            rr(-440f, -470f, 900f, 980f, 90f, INK); rr(-460f, -490f, 920f, 980f, 90f, ORANGE)
        }
        at(540f, 960f, s = .92f, rot = -5 + 2 * sin(t * 1.7f)) {
            c.translate(-540f, -960f)
            rise(t, 3f, 540f, 640f, 50f, "Your number one", INK, bold, MID)
            val full = hoursText(top.hours)
            if (t > 3) tx(540f, 950f, fit(full.replace(Regex("\\d"), "0"), 720f, 330f), hoursText(top.hours * p(t, 3f, 1.3f, cub)), INK, a = MID)
            val on = "hours on ${top.label}"
            rise(t, 3.15f, 540f, 1050f, fit(on, 820f, 62f), on, INK, a = MID)
            val days = (top.hours / 24).roundToInt()
            val sub = if (days >= 2) "That’s $days full days." else "That’s ${duration(top.ms / d.spanDays.toDouble())} a day."
            rise(t, 4.1f, 540f, 1180f, 52f, sub, INK, bold, MID)
            top.opens?.takeIf { it > 1 }?.let { rise(t, 4.25f, 540f, 1252f, 44f, "You opened it ${int(it.toDouble())} times.", INK, body, MID) }
        }
    }

    private fun topFive(t: Float) {
        val list = d.apps.take(5); val names = listOf("zero", "one", "two", "three", "four", "five")
        rise(t, .35f, 80f, 360f, 112f, "Your", PINK); rise(t, .46f, 80f, 488f, 112f, "top ${names[list.size]}", PINK)
        list.forEachIndexed { i, app ->
            val a = .75f + (list.size - 1 - i) * .28f + if (i == 0) .25f else 0f
            if (t < a) return@forEachIndexed
            val y = 640 + i * 212f; val w = max(10f, (920 * app.ms / top.ms.toDouble()).toFloat()); val q = p(t, a, 1.1f); val col = if (i == 0) ORANGE else PINK
            val h = 86 * if (i == 0) 1 + .05f * exp(-((t - a - .9f) * 6).pow(2)) else 1f
            rise(t, a, 80f, y, fit(app.label, 680f, 54f), app.label, col)
            rise(t, a + .05f, 1000f, y, 54f, hoursText(app.hours * p(t, a, 1.1f, cub)) + " h", col, a = END)
            rr(80f, y + 26, w * q, h, min(10f, w / 2), col)
            if (i == 0 && q > .97f) for (k in 0 until 3) {
                val m = (t * .55f + k / 3f) % 1; rr(80 + m * (w - 50), y + 26, 50 * (1 - abs(m - .5f)), h, 0f, Color.parseColor("#FF8A5C"))
            }
        }
    }

    private fun trend(t: Float) {
        val bars = d.trend; val peak = bars.indices.maxBy { bars[it].hoursPerDay }; val hi = bars[peak].hoursPerDay.toFloat(); val last = bars.last().hoursPerDay.toFloat()
        val ratio = last / hi
        val head = when {
            peak == bars.lastIndex -> "And it only" to "kept growing"
            ratio < .45f -> "Then you cut" to "way back"
            ratio < .56f -> "Then you" to "cut it in half"
            ratio < .85f -> "Then you" to "eased off"
            else -> "And you never" to "let up"
        }
        rise(t, .35f, 80f, 350f, fit(head.first, 920f, 124f), head.first, WHITE); rise(t, .46f, 80f, 491f, fit(head.second, 920f, 124f), head.second, WHITE)
        val total = bars.sumOf { it.days }.toFloat(); val step = min(.3f, 1.8f / bars.size); var x = 80f; val base = 1500f
        bars.forEachIndexed { i, b ->
            val w = (b.days / total).toFloat() * (920 - (bars.size - 1) * 8); val a = 1 + i * step
            if (t > a) {
                val h = max(4f, 720 * b.hoursPerDay.toFloat() / hi) * p(t, a, .75f, back) * (1 + .012f * sin(t * 4 - i)); val col = if (i == peak) ORANGE else PINK
                rr(x, base - h, w, h, min(12f, h / 2), col); rr(x, base - min(14f, h), w, min(14f, h), 0f, col)
                if (w > 40) tx(x + w / 2, base - h - 22, fit(one(b.hoursPerDay), w - 4, if (i == peak || i == bars.lastIndex) 50f else 40f), one(b.hoursPerDay), if (i == peak) ORANGE else WHITE, a = MID)
            }
            if (w > 60) rise(t, a, x + w / 2, base + 52, min(31f, w / wd(date(b.end, "d MMM"), body)), date(b.end, "d MMM"), WHITE, body, MID)
            x += w + 8
        }
        rise(t, 3.1f, 80f, 1640f, 46f, if (peak == bars.lastIndex) "Up to ${one(last.toDouble())} hours a day." else "From ${one(hi.toDouble())} hours a day to ${one(last.toDouble())}.", WHITE, bold)
        val cap = "${top.label} hours a day, up to each date"
        rise(t, 3.2f, 80f, 1700f, min(36f, 920 / wd(cap, body)), cap, WHITE, body)
    }

    private fun game(t: Float) {
        val g = topGame!!; val rest = d.games.drop(1).take(7); val restHours = rest.sumOf { it.hours }
        rise(t, .35f, 80f, 320f, 118f, if (rest.isEmpty()) "One game." else "Top game.", INK)
        val x = 540f; val y = 850f; val r = 400f
        at(x, y, s = p(t, .75f, .9f, back)) {
            stroke.color = PINK; stroke.strokeWidth = 16f; stroke.pathEffect = DashPathEffect(floatArrayOf(150f, 60f), 0f)
            at(0f, 0f, rot = t * 50) { c.drawCircle(0f, 0f, r + 46 + 8 * sin(t * 5), stroke) }
            dot(0f, 0f, r, INK)
            stroke.color = MAUVE; stroke.strokeWidth = 5f; stroke.pathEffect = DashPathEffect(floatArrayOf(8f, 22f), 0f)
            at(0f, 0f, rot = -t * 30) { c.drawCircle(0f, 0f, r - 40, stroke) }
            stroke.pathEffect = null
            for (k in 0 until 4) at(0f, 0f, rot = k * 90f) { rr(-7f, -r - 92 + 26 * p(t, 1.2f, .5f, back), 14f, 150f, 0f, WHITE) }
        }
        val full = hoursText(g.hours)
        if (t > 1) tx(x, y + 70, fit(full.replace(Regex("\\d"), "4"), 530f, 290f), hoursText(g.hours * p(t, 1f, 1.5f, cub)), PINK, a = MID)
        rise(t, 1.25f, x, y + 150, 46f, "hours of", PINK, bold, MID)
        rise(t, 1.35f, x, y + 212, fit(g.label, 570f, 48f), g.label, PINK, a = MID)
        if (rest.isNotEmpty()) {
            // Both circles use the same area per hour, so drop the small one if it would no longer be small.
            val r2 = (r * sqrt(restHours / g.hours)).toFloat(); val circle = r2 in 60f..190f
            val words = listOf("", "one", "two", "three", "four", "five", "six", "seven"); val k = p(t, 2.7f, .7f, back); val num = hoursText(restHours)
            if (circle && t > 2.7f) {
                at(980 - r2, 1480f, s = k) { dot(0f, 0f, r2, BLUE) }
                if (t > 2.8f) { tx(980 - r2, 1490f, min(100f, r2 * 1.1f / wd(num)), hoursText(restHours * p(t, 2.8f, .8f, cub)), WHITE, a = MID); tx(980 - r2, 1490 + min(50f, r2 * .32f), min(36f, r2 * .26f), "hours", WHITE, body, MID) }
            }
            val lines = when { rest.size == 1 -> listOf("Your next game,", rest[0].label); else -> listOf("Your next", "${words[rest.size]} games,", "combined") } + if (circle) emptyList() else listOf("$num hours")
            lines.forEachIndexed { i, s -> rise(t, 2.95f + i * .08f, 80f, 1450 + i * 60f, fit(s, 540f, 48f), s, if (!circle && i == lines.lastIndex) BLUE else INK) }
        }
        g.opens?.takeIf { it > 1 }?.let { n ->
            val s = "You opened it ${int(n.toDouble())} times, about ${duration(g.ms / n.toDouble())} each."
            rise(t, 3.7f, 80f, 1730f, min(40f, 920 / wd(s, body)), s, INK, body)
        }
    }

    private fun clock(t: Float) {
        val m = d.hours!!.minutes; val hi = m.max(); val two = peaks.size == 2
        val head = if (two) "You peak twice" else "You peak at ${hour(peaks[0])}"
        rise(t, .35f, 80f, 330f, fit(head, 920f, 112f), head, PINK)
        val x = 540f; val y = 1010f; val r = 175f; val sw = 24 * p(t, .8f, 1.9f, io)
        dot(x, y, 150 * p(t, .5f, .7f, back), PLUM)
        if (t > .9f) for ((s, h) in listOf("12 am" to 0, "6 am" to 6, "noon" to 12, "6 pm" to 18)) { val a = turn(h * 15f); tx(x + 104 * sin(a), y - 112 * cos(a) + 10, 28f, s, PINK, body, MID) }
        m.forEachIndexed { h, v ->
            if (sw <= h) return@forEachIndexed
            val hot = h in peaks && t > 2.6f; val pulse = if (hot && t > 2.7f) 1 + .06f * sin((t - 2.7f) * 7) else 1f
            val l = max(6f, v * 300f / hi * back(cl((sw - h) / 2.2f)) * pulse)
            at(x, y, rot = h * 15f) { rr(-19f, -r - l, 38f, l, min(9f, l / 2), if (hot) ORANGE else PINK, if (hot || t < 2.6f) 255 else 158) }
        }
        if (t > .8f && t < 2.9f) at(x, y, rot = sw * 15) { rr(-4f, -500f, 8f, 340f, 4f, WHITE) }
        peaks.forEachIndexed { i, h ->
            val a = 2.75f + i * .2f; val g = turn(h * 15f)
            // The dial nearly fills the width, so keep the labels at 3 and 9 o'clock on screen.
            if (t > a) at((x + 540 * sin(g)).coerceIn(130f, 950f), y - 540 * cos(g), s = p(t, a, .6f, back)) { rr(-110f, -48f, 220f, 96f, 48f, ORANGE); tx(0f, 19f, 50f, hour(h), INK, a = MID) }
        }
        rise(t, 3.2f, 80f, 1690f, 42f, "Screen on for about ${peaks.map { m[it] }.average().roundToInt()} minutes of ${if (two) "each" else "that"} hour.", WHITE, bold)
        rise(t, 3.3f, 80f, 1746f, 34f, "Average for ${range(d.hours.from, d.hours.to)}", PINK, body)
    }

    private fun unlocks(t: Float) {
        rise(t, .35f, 540f, 330f, fit("You unlocked it", 920f, 120f), "You unlocked it", INK, a = MID)
        val x = 540f; val y = 800f; val ph = if (t < .9f) 0f else (t - .9f) * 2.1f; val k = ph % 1; val im = floor(ph).toInt()
        val up = when { t < .9f -> 0f; k < .6f -> back(cl(k / .22f)); else -> 1 - cl((k - .6f) / .25f) }
        for (i in 0 until 3) {
            val a = ph - (im - i)
            if (im - i >= 0 && t > .9f && a < 2) { stroke.color = if ((im - i) % 2 == 0) ORANGE else BLUE; stroke.strokeWidth = 40 * (1 - a / 2); c.drawCircle(x, y + 60, 200 + a * 62, stroke) }
        }
        at(x, y, s = p(t, .5f, .8f, back) * (1 + .04f * up), rot = -5 * up) {
            stroke.color = INK; stroke.strokeWidth = 54f; stroke.strokeCap = Paint.Cap.ROUND
            path.reset(); path.moveTo(-105f, 30 - 72 * up); path.lineTo(-105f, -100 - 72 * up)
            rect.set(-105f, -205 - 72 * up, 105f, 5 - 72 * up); path.arcTo(rect, 180f, 180f); path.lineTo(105f, (if (up > .5f) -40 else 30) - 72 * up)
            c.drawPath(path, stroke); stroke.strokeCap = Paint.Cap.BUTT
            rr(-200f, -10f, 400f, 310f, 62f, INK); dot(0f, 115f, 38f, ORANGE); rr(-15f, 125f, 30f, 88f, 15f, ORANGE)
        }
        val s = int(d.unlocks.toDouble()); val z = fit(s, 920f, 260f); var left = 540 - wd(s) * z / 2
        if (t > 1) s.forEachIndexed { i, ch ->
            val w = wd(ch.toString()) * z
            if (!ch.isDigit()) rise(t, 1f, left, 1400f, z, ch.toString(), INK) else {
                val v = (20 + ch.digitToInt()) * p(t, 1 + i * .06f, 1.9f + i * .14f) { 1 - (1 - it).pow(4) }
                c.save(); c.clipRect(left - 8, 1400 - z * .95f, left + w + 8, 1400 + z * .17f)
                for (j in floor(v).toInt() - 1..floor(v).toInt() + 2) tx(left + w / 2, 1400 + (j - v) * z * 1.1f, z, j.mod(10).toString(), INK, a = MID)
                c.restore()
            }
            left += w
        }
        rise(t, 1.6f, 540f, 1520f, 74f, if (d.unlocks == 1) "time" else "times", INK, a = MID)
        rise(t, 2.9f, 540f, 1630f, 50f, "That’s about ${int(d.unlocks / d.spanDays.toDouble())} a day.", INK, bold, MID)
    }

    private fun finale(t: Float) {
        val turnBy = t * .45f; val cs = intArrayOf(ORANGE, PINK, WHITE)
        for (i in 6 downTo 0) {
            val k = (i + turnBy % 1) / 6; val w = 780 + k * 900; val h = 1387 + k * 1000
            stroke.color = cs[(i - floor(turnBy).toInt() + 99) % 3]; stroke.alpha = (255 * cl(p(t, .5f + i * .06f, .6f)) * (1 - k * .2f)).toInt(); stroke.strokeWidth = 22f
            rect.set(540 - w / 2, 960 - h / 2, 540 + w / 2, 960 + h / 2); c.drawRoundRect(rect, 40 + k * 90, 40 + k * 90, stroke)
        }
        stroke.alpha = 255
        val q = p(t, .45f, 1f, back); val x = 52f
        if (t > .45f) at(540f, 960 + (1 - q) * 1500, s = .6f + .4f * q, rot = (1 - q) * -24) {
            c.translate(-390f, -693.5f); rr(0f, 0f, 780f, 1387f, 36f, ORANGE)
            rise(t, .9f, x, 96f, 34f, if (d.sample) "Phone Wrapped (sample)" else "Phone Wrapped", INK, bold); rise(t, .9f, 728f, 96f, 34f, d.year.toString(), INK, bold, END)
            val total = d.screenMs / DAY; val inDays = total >= 2; val g = p(t, 1f, 1f, cub)
            val num = if (inDays) floor(total * g + .001).toInt().toString() else hoursText(d.screenMs / HOUR * g)
            if (t > 1) tx(x - 6, 460f, fit(num, 676f, 290f), num, INK)
            val line = if (inDays) "full days of screen time" else "hours of screen time"
            rise(t, 1.2f, x, 540f, fit(line, 676f, 54f), line, INK)
            val list = d.apps.take(5)
            rr(x, 640f, 676 * p(t, 1.3f, .6f), 50 + list.size * 58f, 30f, INK)
            list.forEachIndexed { i, app ->
                rise(t, 1.5f + i * .08f, x + 36, 704 + i * 58f, min(34f, 460 / wd(app.label, body)), app.label, PINK, body)
                rise(t, 1.5f + i * .08f, 692f, 704 + i * 58f, 34f, hoursText(app.hours) + " h", PINK, body, END)
            }
            val facts = buildList {
                add(perDayShort() to "a day")
                if (d.unlocks > 0) add(int(d.unlocks / d.spanDays.toDouble()) to "unlocks a day")
                if (peaks.isNotEmpty()) add(peakText() to if (peaks.size == 2) "peak hours" else "peak hour")
            }
            facts.forEachIndexed { i, (a, b) -> val fx = floatArrayOf(x, 300f, 526f)[i]; rise(t, 2 + i * .1f, fx, 1120f, fit(a, 205f, 36f), a, INK); rise(t, 2.05f + i * .1f, fx, 1166f, 32f, b, INK, body) }
            rise(t, 2.4f, x, 1320f, 30f, range(), INK, body)
        }
        val e = t - .9f
        if (e > 0 && e < 3) for (i in 0 until 60) {
            val a = rnd(i) * 2 * PI.toFloat(); val v = (700 + 900 * rnd(i + 99)) * (1 - exp(-e * 2.4f)) * .75f; val z = 20 + 30 * rnd(i + 50); val y = 960 + sin(a) * v + 210 * e * e
            if (y < 2000) at(540 + cos(a) * v, y, rot = e * 300 * (rnd(i + 7) - .5f)) { rr(-z / 2, -z / 2, z, z, 8f, cs[i % 3]) }
        }
    }

    // ---- words and numbers ----

    private fun int(n: Double) = String.format(Locale.UK, "%,d", n.roundToInt())
    private fun one(n: Double) = String.format(Locale.UK, "%.1f", n)
    private fun hoursText(h: Double) = if (h < 9.95) one(h) else int(h)
    private fun date(ms: Long, f: String) = SimpleDateFormat(f, Locale.US).format(Date(ms))
    private fun range(a: Long = d.from, b: Long = d.to) = "${date(a, "d MMMM")} to ${date(b, "d MMMM")}"
    private fun hour(h: Int) = "${if (h % 12 == 0) 12 else h % 12} ${if (h < 12) "am" else "pm"}"
    private fun peakText() = if (peaks.size == 1) hour(peaks[0]) else {
        val (a, b) = peaks.map(::hour); if (a.takeLast(2) == b.takeLast(2)) "${a.dropLast(3)} & $b" else "$a & $b"
    }
    private fun duration(ms: Double): String {
        val s = (ms / 1000).roundToInt(); val m = (ms / 60_000).roundToInt()
        return when { s < 60 -> plural(s, "second"); m < 60 -> plural(m, "minute"); else -> "${m / 60}h ${m % 60}m" }
    }
    private fun plural(n: Int, w: String) = "$n $w${if (n == 1) "" else "s"}"
    private val dailyMs = d.screenMs / ((d.to - d.from) / DAY)
    private fun perDay() = duration(dailyMs)
    private fun perDayShort() = (dailyMs / 60_000).roundToInt().let { if (it < 60) "${it}m" else "${it / 60}h ${it % 60}m" }

    val summary get() = "Your ${d.year} phone wrapped. ${int(d.screenMs / HOUR)} hours of screen time, ${range()}. Top apps: " + d.apps.take(5).joinToString { "${it.label}, ${hoursText(it.hours)} hours" }

    // ---- drawing ----

    private val MID = Paint.Align.CENTER
    private val END = Paint.Align.RIGHT

    private fun figtree(ctx: Context, w: Int) = Typeface.Builder(ctx.assets, "fonts/Figtree.ttf").setFontVariationSettings("'wght' $w").build()
    private fun wd(s: String, f: Typeface = display): Float { measure.typeface = f; return measure.measureText(s) / 100 }
    private fun fit(s: String, w: Float, most: Float) = min(most, w / max(.01f, wd(s)))
    private fun rnd(i: Int): Float { val x = sin(i * 127.1 + 3.7) * 43758.5453; return (x - floor(x)).toFloat() }
    private fun fillAll(col: Int) { paint.color = col; c.drawRect(0f, 0f, W, H, paint) }
    private fun fillPath(p: Path, col: Int) { paint.color = col; c.drawPath(p, paint) }
    private fun rr(x: Float, y: Float, w: Float, h: Float, r: Float, col: Int, alpha: Int = 255) {
        if (w <= 0 || h <= 0) return
        paint.color = col; paint.alpha = alpha; c.drawRoundRect(x, y, x + w, y + h, r, r, paint)
    }
    private fun dot(x: Float, y: Float, r: Float, col: Int) { paint.color = col; if (r > 0) c.drawCircle(x, y, r, paint) }
    private fun tx(x: Float, y: Float, z: Float, s: String, col: Int, f: Typeface = display, a: Paint.Align = Paint.Align.LEFT) {
        paint.color = col; paint.typeface = f; paint.textSize = z; paint.textAlign = a; c.drawText(s, x, y, paint)
    }
    private inline fun at(x: Float, y: Float, s: Float = 1f, rot: Float = 0f, block: () -> Unit) { c.save(); c.translate(x, y); c.rotate(rot); c.scale(s, s); block(); c.restore() }

    /** A line of text that slides up out of a mask at [t0] and, if [leave] is set, slides away upwards then. */
    private fun rise(t: Float, t0: Float, x: Float, y: Float, z: Float, s: String, col: Int, f: Typeface = display, a: Paint.Align = Paint.Align.LEFT, leave: Float = 0f) {
        val gone = if (leave > 0) p(t, leave, .4f) { it * it * it } else 0f
        if (t < t0 || gone >= 1) return
        val h = z * 1.36f
        c.save(); c.clipRect(-2000f, y - z * 1.02f, 3000f, y - z * 1.02f + h)
        tx(x, y + (1 - p(t, t0, .8f) - gone) * h, z, s, col, f, a); c.restore()
    }

    private fun shape(k: Wipe, z: Float): Path {
        path.reset()
        when (k) {
            Wipe.PHONE -> { val w = 1500 * z; val h = 2500 * z; val r = min(w, h) * .2f * (1 - z * .6f); path.addRoundRect(540 - w / 2, 960 - h / 2, 540 + w / 2, 960 + h / 2, r, r, Path.Direction.CW) }
            Wipe.CIRCLE -> path.addCircle(540f, 1500f, 1900 * z, Path.Direction.CW)
            Wipe.SLIDE -> { val y = H * (1 - z); val b = 420 * sin(z * PI.toFloat()); path.moveTo(0f, y + b * .4f); path.quadTo(540f, y - b, W, y + b * .4f); path.lineTo(W, H + 1); path.lineTo(0f, H + 1); path.close() }
            Wipe.BANDS -> for (i in 0 until 6) { val h = H * cl(z * 1.6f - i * .12f); val x = i * 180 - .5f; if (h > 0) { if (i % 2 == 1) path.addRect(x, 0f, x + 181, h, Path.Direction.CW) else path.addRect(x, H - h, x + 181, H, Path.Direction.CW) } }
        }
        return path
    }
}
