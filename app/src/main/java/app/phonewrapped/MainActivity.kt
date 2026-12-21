package app.phonewrapped

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import java.util.concurrent.CancellationException
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private enum class Screen { WELCOME, LOADING, EMPTY, PLAYER, APPS, EXPORT, DONE }

    private lateinit var root: FrameLayout
    private lateinit var stats: Stats
    private lateinit var poster: Typeface
    private lateinit var body: Typeface
    private var screen = Screen.LOADING
    private var wrapped: Wrapped? = null
    private var player: PlayerView? = null
    private var exporter: Exporter? = null

    private val ink = Color.parseColor("#260C16"); private val orange = Color.parseColor("#FF6226"); private val pink = Color.parseColor("#FFC6DE"); private val plum = Color.parseColor("#3D1726"); private val white = Color.parseColor("#FFF6F1")

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        stats = Stats(this)
        poster = Typeface.createFromAsset(assets, "fonts/DelaGothicOne.ttf")
        body = Typeface.Builder(assets, "fonts/Figtree.ttf").setFontVariationSettings("'wght' 600").build()
        root = FrameLayout(this).apply {
            setBackgroundColor(ink)
            setOnApplyWindowInsetsListener { v, i ->
                if (android.os.Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { v.setPadding(it.left, it.top, it.right, it.bottom) }
                else @Suppress("DEPRECATION") v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
                i
            }
        }
        setContentView(root)
        if (stats.allowed()) load() else welcome()
    }

    override fun onResume() {
        super.onResume()
        // Coming back from Settings with access turned on.
        if (screen == Screen.WELCOME && stats.allowed()) load()
        if (screen == Screen.PLAYER) player?.playing = true
    }

    override fun onPause() { super.onPause(); player?.playing = false }
    override fun onDestroy() { exporter?.cancelled = true; super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (screen) {
            Screen.APPS -> load()
            Screen.EXPORT -> exporter?.cancelled = true
            Screen.DONE -> play()
            Screen.PLAYER -> if (wrapped?.sample == true) start() else finish()
            else -> finish()
        }
    }

    private fun start() { if (stats.allowed()) load() else welcome() }

    // ---- screens ----

    private fun welcome() = show(Screen.WELCOME, column(orange) {
        space(1f)
        text("Your phone, wrapped", 40f, ink, poster)
        text("Android already keeps a record of your screen time. Turn on usage access and this app will turn it into an animated story and a video.", 17f, ink, top = 18)
        text("The app has no internet access, so your usage data stays on this phone.", 17f, ink, top = 12)
        space(1f)
        button("Turn on usage access", ink, pink) { askAccess() }
        button("Watch a sample first", Color.TRANSPARENT, ink) { wrapped = Stats.sample(); play() }
    })

    private fun askAccess() {
        try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", packageName, null))) }
        catch (_: ActivityNotFoundException) { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
    }

    private fun load() {
        show(Screen.LOADING, column(ink) {
            space(1f); addView(ProgressBar(context), LinearLayout.LayoutParams(dp(48), dp(48)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            text("Adding up your year…", 17f, pink, top = 18, center = true); space(1f)
        })
        thread {
            val r = runCatching { stats.load() }
            r.exceptionOrNull()?.let { Log.e("PhoneWrapped", "Could not read usage", it) }
            runOnUiThread { if (!isDestroyed && screen == Screen.LOADING) { wrapped = r.getOrNull(); if (wrapped != null) play() else empty(r.isFailure) } }
        }
    }

    private fun empty(failed: Boolean) = show(Screen.EMPTY, column(orange) {
        val hidden = stats.allApps.isNotEmpty()
        space(1f)
        text(if (failed) "Couldn’t read your usage" else if (hidden) "Every app is hidden" else "Not enough to wrap yet", 34f, ink, poster)
        text(if (failed) "Android returned an error. Check that usage access is still on, then try again." else if (hidden) "Show at least one app to make your Wrapped." else "Your phone has recorded less than an hour of use this year. Come back in a few days.", 17f, ink, top = 16)
        space(1f)
        if (hidden && !failed) button("Choose apps", ink, pink) { apps() } else button("Try again", ink, pink) { start() }
        button("Watch a sample", Color.TRANSPARENT, ink) { wrapped = Stats.sample(); play() }
    })

    private fun play() {
        val w = wrapped ?: return start()
        val view = PlayerView(this, Renderer(this, w))
        show(Screen.PLAYER, column(ink, 0) {
            addView(view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            row {
                cell("Replay", plum, pink) { view.replay() }
                if (w.sample) cell("Use my data", plum, pink) { if (stats.allowed()) load() else askAccessFromSample() } else cell("Choose apps", plum, pink) { apps() }
                cell("Save video", orange, ink) { export() }
            }
        })
        player = view
    }

    private fun askAccessFromSample() { welcome(); askAccess() }

    private fun apps() {
        val choices = Choices(this); val list = stats.allApps
        val adapter = object : BaseAdapter() {
            override fun getCount() = list.size
            override fun getItem(i: Int) = list[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup): View {
                val a = list[i]
                val v = old ?: LinearLayout(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(6), dp(12), dp(6)); minimumHeight = dp(64)
                    addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(label("", 17f, white)); addView(label("", 14f, pink)) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    for (n in listOf("Show", "Game")) addView(CheckBox(context).apply { text = n; typeface = body; textSize = 15f; setTextColor(pink); buttonTintList = ColorStateList.valueOf(orange); minHeight = dp(48); setPadding(dp(2), 0, dp(10), 0) })
                }
                val row = v as LinearLayout; val names = row.getChildAt(0) as LinearLayout
                (names.getChildAt(0) as TextView).text = a.label
                (names.getChildAt(1) as TextView).text = if (a.hours >= 1) "${Math.round(a.hours)} h" else "${a.ms / 60_000} min"
                (row.getChildAt(1) as CheckBox).apply { setOnCheckedChangeListener(null); isChecked = !choices.hidden(a.pkg); contentDescription = "Show ${a.label}"; setOnCheckedChangeListener { _, on -> choices.setHidden(a.pkg, !on) } }
                (row.getChildAt(2) as CheckBox).apply { setOnCheckedChangeListener(null); isChecked = choices.game(a.pkg, a.game); contentDescription = "${a.label} is a game"; setOnCheckedChangeListener { _, on -> choices.setGame(a.pkg, on) } }
                return row
            }
        }
        show(Screen.APPS, column(ink, 0) {
            text("Choose apps", 30f, pink, poster, top = 20, side = 20)
            text("Untick Show to keep an app out of your Wrapped. Total screen time still counts it.", 16f, white, top = 8, side = 20)
            addView(ListView(context).apply { this.adapter = adapter; divider = ColorDrawable(plum); dividerHeight = dp(1); itemsCanFocus = true }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(12) })
            row { cell("Done", orange, ink) { load() } }
        })
    }

    private fun export() {
        val w = wrapped ?: return
        val job = Exporter(applicationContext, Renderer(this, w), "phone-wrapped-${w.year}" + if (w.sample) "-sample" else ""); exporter = job
        lateinit var pct: TextView; lateinit var bar: ProgressBar
        show(Screen.EXPORT, column(ink) {
            space(1f)
            pct = text("0%", 72f, orange, poster)
            text("Making your video. Keep the app open.", 17f, pink, top = 8)
            bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progressTintList = ColorStateList.valueOf(orange) }
            addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(24)).apply { topMargin = dp(16) })
            space(1f)
            button("Cancel", plum, pink) { job.cancelled = true }
        })
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread {
            val r = runCatching { job.run { f -> runOnUiThread { val n = (f * 100).toInt(); pct.text = "$n%"; bar.progress = n } } }
            runOnUiThread {
                exporter = null; window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (isDestroyed) return@runOnUiThread
                r.onSuccess(::done).onFailure { if (it is CancellationException) play() else { Log.e("PhoneWrapped", "Export failed", it); failed(it) } }
            }
        }
    }

    private fun done(uri: Uri) = show(Screen.DONE, column(pink) {
        space(1f)
        text("Your video is ready", 40f, ink, poster)
        text("It’s in Movies, in the Phone Wrapped folder. You’ll find it in your gallery too.", 17f, ink, top = 16)
        space(1f)
        button("Share video", ink, pink) {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
        }
        button("Back to my Wrapped", Color.TRANSPARENT, ink) { play() }
    })

    private fun failed(e: Throwable) = show(Screen.DONE, column(pink) {
        space(1f)
        text("The video didn’t save", 40f, ink, poster)
        text("${e.message ?: "The phone’s video encoder stopped"}. Check that you have about 60 MB free, then try again.", 17f, ink, top = 16)
        space(1f)
        button("Try again", ink, pink) { export() }
        button("Back to my Wrapped", Color.TRANSPARENT, ink) { play() }
    })

    // ---- view helpers ----

    private fun show(s: Screen, v: View) {
        screen = s; player = null
        root.removeAllViews(); root.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val bg = (v.background as ColorDrawable).color; root.setBackgroundColor(bg)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (bg == ink) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        @Suppress("DEPRECATION") run { window.statusBarColor = bg; window.navigationBarColor = bg }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun column(bg: Int, pad: Int = 24, build: LinearLayout.() -> Unit) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg); setPadding(dp(pad), dp(pad), dp(pad), dp(pad)); build() }
    private fun LinearLayout.space(weight: Float) = addView(View(context), LinearLayout.LayoutParams(0, 0, weight))
    private fun label(s: String, size: Float, color: Int, face: Typeface = body) = TextView(this).apply { text = s; textSize = size; setTextColor(color); typeface = face }
    private fun LinearLayout.text(s: String, size: Float, color: Int, face: Typeface = body, top: Int = 0, side: Int = 0, center: Boolean = false) = label(s, size, color, face).also {
        if (face == poster) it.setLineSpacing(0f, .92f) else it.setLineSpacing(0f, 1.15f)
        if (center) it.gravity = Gravity.CENTER_HORIZONTAL
        addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top); marginStart = dp(side); marginEnd = dp(side) })
    }
    private fun pill(s: String, bg: Int, fg: Int, click: () -> Unit) = label(s, 16f, fg).apply {
        gravity = Gravity.CENTER; minHeight = dp(52); setPadding(dp(8), dp(8), dp(8), dp(8)); isClickable = true; isFocusable = true
        fun shape(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(26).toFloat() }
        background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(bg), shape(white))
        accessibilityDelegate = object : View.AccessibilityDelegate() { override fun onInitializeAccessibilityNodeInfo(h: View, i: android.view.accessibility.AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(h, i); i.className = "android.widget.Button" } }
        setOnClickListener { click() }
    }
    private fun LinearLayout.button(s: String, bg: Int, fg: Int, click: () -> Unit) = addView(pill(s, bg, fg, click), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
    private fun LinearLayout.row(build: LinearLayout.() -> Unit) = addView(LinearLayout(context).apply { setPadding(dp(8), dp(10), dp(8), dp(10)); build() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    private fun LinearLayout.cell(s: String, bg: Int, fg: Int, click: () -> Unit) = addView(pill(s, bg, fg, click), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
}
