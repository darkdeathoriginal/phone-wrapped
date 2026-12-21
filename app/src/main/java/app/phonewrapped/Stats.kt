package app.phonewrapped

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Parcel
import android.os.Process
import java.util.Calendar
import kotlin.math.roundToInt

const val HOUR = 3_600_000.0
const val DAY = 86_400_000.0

data class AppUse(val pkg: String, val label: String, val ms: Long, val opens: Int?, val game: Boolean) {
    val hours get() = ms / HOUR
}
data class Period(val days: Double, val hoursPerDay: Double, val end: Long)
data class HourChart(val minutes: IntArray, val from: Long, val to: Long)
data class Wrapped(
    val year: Int, val from: Long, val to: Long, val screenMs: Long, val unlocks: Int,
    val apps: List<AppUse>, val games: List<AppUse>, val trend: List<Period>, val hours: HourChart?, val sample: Boolean = false,
) {
    val spanDays get() = maxOf(1, ((to - from) / DAY).roundToInt())
}

/** What the person changed on the "Choose apps" screen. */
class Choices(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("choices", Context.MODE_PRIVATE)
    fun hidden(pkg: String) = prefs.getBoolean("hide:$pkg", false)
    fun game(pkg: String, guess: Boolean) = prefs.getBoolean("game:$pkg", guess)
    fun setHidden(pkg: String, on: Boolean) = prefs.edit().putBoolean("hide:$pkg", on).apply()
    fun setGame(pkg: String, on: Boolean) = prefs.edit().putBoolean("game:$pkg", on).apply()
}

class Stats(private val ctx: Context) {
    private val usm = ctx.getSystemService(UsageStatsManager::class.java)
    private val pm = ctx.packageManager
    private val choices = Choices(ctx)

    fun allowed(): Boolean = ctx.getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName) == AppOpsManager.MODE_ALLOWED

    /** Every app with real use, including the ones the person has hidden. */
    var allApps: List<AppUse> = emptyList(); private set

    /** Returns null when the phone has recorded less than an hour of use this year. */
    fun load(): Wrapped? {
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()
        // In January, people still want last year's Wrapped.
        val year = cal.get(Calendar.YEAR) - if (cal.get(Calendar.MONTH) == Calendar.JANUARY) 1 else 0
        val jan1 = Calendar.getInstance().apply { clear(); set(year, Calendar.JANUARY, 1) }.timeInMillis

        // Android files usage in buckets it never splits, and a yearly bucket can start on any date. One that began
        // last year mixes both years, so use only buckets that began this year, from whichever size reaches back furthest.
        fun buckets(interval: Int) = usm.queryUsageStats(interval, jan1, now).orEmpty().filter { it.firstTimeStamp >= jan1 }
        val sizes = listOf(UsageStatsManager.INTERVAL_YEARLY, UsageStatsManager.INTERVAL_MONTHLY, UsageStatsManager.INTERVAL_WEEKLY, UsageStatsManager.INTERVAL_DAILY)
        var interval = sizes[0]; var stats = buckets(sizes[0]); var from = stats.minOfOrNull { it.firstTimeStamp } ?: Long.MAX_VALUE
        for (s in sizes.drop(1)) {
            val b = buckets(s); val start = b.minOfOrNull { it.firstTimeStamp } ?: continue
            if (from == Long.MAX_VALUE || start < from - 7 * DAY) { interval = s; stats = b; from = start }
        }
        if (stats.isEmpty()) return null

        var screen = 0L; var unlocks = 0
        usm.queryEventStats(interval, jan1, now).orEmpty().filter { it.firstTimeStamp >= jan1 }.forEach {
            if (it.eventType == UsageEvents.Event.SCREEN_INTERACTIVE) screen += it.totalTime
            if (it.eventType == UsageEvents.Event.KEYGUARD_HIDDEN) unlocks += it.count
        }
        if (screen < HOUR) return null

        val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }.toSet()
        allApps = stats.groupBy { it.packageName }.mapNotNull { (pkg, list) ->
            val ms = list.sumOf { it.totalTimeInForeground }
            if (ms < 60_000 || pkg in homes || pkg == ctx.packageName) return@mapNotNull null
            val info = try { pm.getApplicationInfo(pkg, 0) } catch (_: Exception) { null }
            // Installed but not launchable means system UI, not something a person chose to open.
            if (info != null && pm.getLaunchIntentForPackage(pkg) == null) return@mapNotNull null
            val opens = list.map(::opens).let { o -> if (o.any { it == null }) null else o.sumOf { it!! } }
            AppUse(pkg, label(pkg, info), ms, opens, choices.game(pkg, isGame(pkg, info)))
        }.sortedByDescending { it.ms }
        val shown = allApps.filterNot { choices.hidden(it.pkg) }
        if (shown.isEmpty()) return null
        return Wrapped(year, from, now, screen, unlocks, shown, shown.filter { it.game }, trend(shown[0], from, now), hourChart(now))
    }

    private fun label(pkg: String, info: ApplicationInfo?): String = NAMES[pkg]
        ?: info?.let { pm.getApplicationLabel(it).toString().replace(Regex("\\s+"), " ").trim() }?.ifEmpty { null }
        ?: pkg.split('.').last { it !in setOf("android", "app", "mobile") || pkg.count { c -> c == '.' } == 0 }.replaceFirstChar(Char::uppercase)

    @Suppress("DEPRECATION")
    private fun isGame(pkg: String, info: ApplicationInfo?) = info?.category == ApplicationInfo.CATEGORY_GAME ||
        (info != null && info.flags and ApplicationInfo.FLAG_IS_GAME != 0) || GAMES.any { pkg.startsWith(it) }

    /** Average hours a day in the top app, one bar for each monthly bucket. */
    private fun trend(app: AppUse, from: Long, now: Long): List<Period> {
        val months = usm.queryUsageStats(UsageStatsManager.INTERVAL_MONTHLY, from, now).orEmpty()
            .filter { it.firstTimeStamp >= from }.groupBy { it.firstTimeStamp }.toSortedMap()
        if (months.isEmpty()) return emptyList()
        data class Part(val start: Long, val end: Long, val ms: Long)
        val parts = months.map { (start, l) -> Part(start, l.maxOf { it.lastTimeStamp }, l.filter { it.packageName == app.pkg }.sumOf { it.totalTimeInForeground }) }.toMutableList()
        // Android drops monthly detail after about six months. What is left of the year's total belongs before that.
        val first = parts.first().start
        if ((first - from) / DAY >= 3) parts.add(0, Part(from, first, maxOf(0, app.ms - parts.sumOf { it.ms })))
        val last = parts.last()
        if (parts.size > 1 && (last.end - last.start) / DAY < 15) {
            parts.removeAt(parts.lastIndex); val p = parts.removeAt(parts.lastIndex)
            parts.add(Part(p.start, last.end, p.ms + last.ms))
        }
        return parts.map { val d = maxOf((it.end - it.start) / DAY, .5); Period(d, it.ms / HOUR / d, it.end) }
    }

    /** Average screen-on minutes for each hour of the day. Android keeps this detail for roughly ten days. */
    private fun hourChart(now: Long): HourChart? {
        val events = usm.queryEvents(now - (14 * DAY).toLong(), now) ?: return null
        val e = UsageEvents.Event(); var first = 0L; var on = 0L
        val total = LongArray(24); val cal = Calendar.getInstance()
        fun spread(a: Long, b: Long, into: LongArray) {
            var t = a
            while (t < b) {
                cal.timeInMillis = t; val h = cal.get(Calendar.HOUR_OF_DAY)
                cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                val end = minOf(b, cal.timeInMillis + HOUR.toLong()); into[h] += end - t; t = end
            }
        }
        while (events.getNextEvent(e)) {
            if (first == 0L) first = e.timeStamp
            when (e.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> if (on == 0L) on = e.timeStamp
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> if (on != 0L) { spread(on, e.timeStamp, total); on = 0 }
            }
        }
        if (on != 0L) spread(on, now, total)
        if (first == 0L || now - first < 2 * DAY) return null
        val covered = LongArray(24).also { spread(first, now, it) }
        val m = IntArray(24) { (total[it] * 60.0 / maxOf(1, covered[it])).roundToInt().coerceAtMost(60) }
        return if (m.max() < 1) null else HourChart(m, first, now)
    }

    /**
     * Android records how often each app was opened but has no public getter for it. The number is in the parcelled form,
     * so read it there, and trust it only if the public values just before it match.
     */
    private fun opens(s: UsageStats): Int? {
        for (times in intArrayOf(6, 5)) {
            val p = Parcel.obtain()
            try {
                s.writeToParcel(p, 0); p.setDataPosition(0)
                if (p.readString() != s.packageName) continue
                repeat(times) { p.readLong() }
                if (p.readLong() != s.totalTimeInForeground || p.readLong() != s.totalTimeVisible || p.readLong() != s.totalTimeForegroundServiceUsed) continue
                p.readInt()
                return p.readInt().takeIf { it in 0..5_000_000 }
            } catch (_: Exception) { } finally { p.recycle() }
        }
        return null
    }

    companion object {
        /** Modified clients, shown under the name of the service people think of. */
        private val NAMES = mapOf("com.myinsta.android" to "Instagram", "app.revanced.android.youtube" to "YouTube", "com.activision.callofduty.shooter" to "Call of Duty: Mobile", "com.viewer.comicscreen" to "ComicScreen")
        /** Many games do not declare themselves as games, so recognise the big publishers too. */
        private val GAMES = listOf("com.activision.", "com.supercell.", "com.appsomniacs.", "com.ansangha.", "com.nekki.", "com.kiloo.", "com.rovio.", "com.plato.", "com.king.", "com.robtopx.", "com.innersloth.", "com.mojang.", "com.roblox.", "com.tencent.ig", "com.pubg.", "com.dts.freefire", "com.miHoYo.", "com.HoYoverse.", "com.nianticlabs.pokemongo", "com.ea.gp.", "com.gameloft.", "com.fingersoft.", "com.ludo.", "com.chess", "com.playrix.", "com.outfit7.", "com.miniclip.", "com.halfbrick.", "com.imangi.", "com.epicgames.")

        fun sample(): Wrapped {
            val cal = Calendar.getInstance(); val year = cal.get(Calendar.YEAR)
            fun at(m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(year, m, d) }.timeInMillis
            fun app(n: String, h: Double, o: Int, g: Boolean = false) = AppUse("sample.$n", n, (h * HOUR).toLong(), o, g)
            val apps = listOf(app("Videos", 412.0, 5210), app("Block Puzzle", 188.0, 640, true), app("Messages", 141.0, 9120), app("Browser", 96.0, 3100), app("Podcasts", 58.0, 410), app("Kart Racer", 31.0, 90, true), app("Word Game", 14.0, 120, true))
            val trend = listOf(.9, 1.6, 2.4, 1.9, 1.3, 1.1).mapIndexed { i, h -> Period(if (i == 0) 180.0 else 30.0, h, at(5 + i, 28)) }
            val hours = intArrayOf(6, 1, 0, 0, 0, 1, 9, 22, 18, 12, 14, 15, 24, 20, 13, 12, 16, 21, 24, 27, 33, 38, 31, 17)
            return Wrapped(year, at(0, 1), at(11, 1), (1130 * HOUR).toLong(), 18_340, apps, apps.filter { it.game }, trend, HourChart(hours, at(10, 20), at(11, 1)), sample = true)
        }
    }
}
