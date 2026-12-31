package com.kenttransports.planning

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.concurrent.thread

/** Réglages : widgets, mise à jour. Ouverts par « Appli » dans le menu du site, ou par un appui long sur l'icône. */
class SettingsActivity : Activity() {
    private val store by lazy { Store(this) }
    private lateinit var page: LinearLayout
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.bg))
            clipToPadding = false
            addView(page)
            val p = dp(18)
            setPadding(p, p, p, p)
            ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.setPadding(p + bars.left, p + bars.top, p + bars.right, p + bars.bottom)
                insets
            }
        })
        thread {
            val ok = Fetch.planning(this)
            runCatching { Fetch.version(store) }
            Refresh.all(this)
            runOnUiThread { if (!isDestroyed) { render(); if (!ok) toast(R.string.no_network) } }
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        page.removeAllViews()
        page.addView(label(getString(R.string.app_name), 24f, R.color.text, bold = true))
        if (Update.available(store)) card {
            title(R.string.update_available)
            addView(button(if (busy) R.string.update_busy else R.string.update_install, enabled = !busy) { update() }, space(10))
        }
        val planning = store.planning
        card {
            title(R.string.widgets)
            when {
                store.token == null -> note(getString(R.string.widgets_sign_in))
                planning?.allowed == false -> note(getString(R.string.no_planning))
                !getSystemService(AppWidgetManager::class.java).isRequestPinAppWidgetSupported -> note(getString(R.string.widgets_by_hand))
                else -> {
                    note(getString(if (planning?.admin == true) R.string.widgets_admin else R.string.widgets_own))
                    for (kind in Kind.entries) if (!kind.adminOnly || planning?.admin == true) addView(button(kind.title, primary = false) { pin(kind) }, space(8))
                }
            }
        }
        if (store.token != null && planning?.allowed != false) card {
            title(R.string.look)
            note(getString(if (Build.VERSION.SDK_INT >= 31) R.string.look_note else R.string.look_note_old))
            addView(button(R.string.look_open, primary = false) { startActivity(Intent(context, WidgetActivity::class.java)) }, space(8))
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) card {
            title(R.string.notify)
            note(getString(R.string.notify_note))
            addView(button(R.string.notify_allow, primary = false) { allow() }, space(8))
        }
        page.addView(button(R.string.open) { startActivity(Intent(this, StartActivity::class.java)); finish() }, space(16))
        page.addView(label(getString(R.string.version, BuildConfig.VERSION_NAME), 14f, R.color.muted).apply { gravity = Gravity.CENTER }, space(16))
    }

    private fun pin(kind: Kind) {
        val planning = store.planning
        if (kind.driver && planning?.admin == true && planning.drivers.isNotEmpty()) chooseDriver(planning, 0, {}) { pin(kind, it) } else pin(kind, 0)
    }

    private fun pin(kind: Kind, driver: Int) {
        val pinned = Intent(this, RefreshReceiver::class.java).setAction(RefreshReceiver.PINNED).setData("kent://pin/$driver".toUri())
        // Android y ajoute le numéro du widget posé : il doit pouvoir compléter cet envoi, qui ne vise que cette appli.
        val done = PendingIntent.getBroadcast(this, 0, pinned, PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        getSystemService(AppWidgetManager::class.java).requestPinAppWidget(ComponentName(this, kind.type), null, done)
    }

    private var asked = false
    private fun allow() {
        // Déjà refusée deux fois : Android ne repose plus la question, seule la page des réglages reste.
        if (Build.VERSION.SDK_INT >= 33 && !asked) { asked = true; requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
        else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }

    private fun update() {
        if (!packageManager.canRequestPackageInstalls()) {
            toast(R.string.update_allow)
            return startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:$packageName".toUri()))
        }
        busy = true
        render()
        thread {
            val ok = runCatching { Update.install(applicationContext) }.isSuccess
            runOnUiThread { busy = false; if (!ok) toast(R.string.update_failed); if (!isDestroyed) render() }
        }
    }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun card(content: LinearLayout.() -> Unit) = page.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(16)
        setPadding(p, p, p, p)
        background = shape(getColor(R.color.card), 12, getColor(R.color.line))
        content()
    }, space(14))

    private fun LinearLayout.title(text: Int) = addView(label(getString(text), 17f, R.color.text, bold = true))
    private fun LinearLayout.note(text: String) = addView(label(text, 15f, R.color.muted), space(4))
}

/** Réglages d'un widget : chauffeur, thème, opacité du fond, et leur effet sur le fond d'écran du téléphone. S'ouvrent quand on le pose, puis
    par un appui long (Android 12 et plus). Sans widget désigné : l'apparence de tous. */
class WidgetActivity : Activity() {
    private val store by lazy { Store(this) }
    private val widget by lazy { intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0) }
    private val manager by lazy { AppWidgetManager.getInstance(this) }
    private val kind by lazy { Kind.entries.find { widget in Widgets.ids(this, it) } ?: Kind.MONTH }
    private var driver = 0
    private var theme = Look.Theme.AUTO
    private var opacity = 100
    private lateinit var preview: FrameLayout
    private lateinit var choices: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        val look = store.look(widget)
        driver = savedInstanceState?.getInt("driver") ?: store.driver(widget)
        theme = savedInstanceState?.getInt("theme")?.let { Look.Theme.entries[it] } ?: look.theme
        opacity = savedInstanceState?.getInt("opacity") ?: look.opacity
        // L'aperçu est une image : un appui n'y ouvre rien.
        preview = object : FrameLayout(this) { override fun onInterceptTouchEvent(event: MotionEvent) = true }
        preview.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB -> if (r - l != oldR - oldL || b - t != oldB - oldT) preview.post(::show) }
        val p = dp(18)
        choices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(p, p, p, p) }
        val panel = ScrollView(this).apply { background = shape(getColor(R.color.card), 0, 0); addView(choices) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(preview, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(panel, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                preview.setPadding(bars.left, bars.top, bars.right, 0)
                choices.setPadding(p + bars.left, p, p + bars.right, p + bars.bottom)
                insets
            }
        })
        render()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("driver", driver)
        out.putInt("theme", theme.ordinal)
        out.putInt("opacity", opacity)
    }

    private fun render() {
        choices.removeAllViews()
        choices.addView(label(getString(if (widget == 0) R.string.look else kind.title), 19f, R.color.text, bold = true))
        if (widget == 0) choices.addView(label(getString(R.string.look_all), 14f, R.color.muted), space(4))
        val planning = store.planning
        if (widget != 0 && kind.driver && planning?.admin == true && planning.drivers.isNotEmpty()) {
            choices.addView(label(getString(R.string.choose_driver), 14f, R.color.muted, bold = true), space(16))
            val name = planning.drivers.find { it.id == driver }?.name ?: getString(R.string.all_drivers)
            choices.addView(chip(name, false) { chooseDriver(planning, driver, {}) { driver = it; render(); show() } }, space(6))
        }
        choices.addView(label(getString(R.string.theme), 14f, R.color.muted, bold = true), space(16))
        choices.addView(LinearLayout(this).apply {
            for (t in Look.Theme.entries) addView(chip(getString(t.label), t == theme) { theme = t; render(); show() },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, if (t == Look.Theme.AUTO) 1.35f else 1f).apply { if (t.ordinal > 0) marginStart = dp(6) })
        }, space(6))
        val title = label(getString(R.string.opacity, opacity), 14f, R.color.muted, bold = true)
        choices.addView(title, space(16))
        choices.addView(SeekBar(this).apply {
            id = R.id.opacity
            contentDescription = getString(R.string.opacity_label)
            max = 100 / STEP
            progress = opacity / STEP
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    opacity = value * STEP
                    title.text = getString(R.string.opacity, opacity)
                    show()
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }, space(8))
        choices.addView(button(R.string.save) { save() }, space(16))
    }

    /** Le widget à sa taille sur l'écran d'accueil, ou plus petit s'il ne tient pas. */
    private fun show() {
        val density = resources.displayMetrics.density
        val margin = 16
        val room = { size: Int, used: Int -> (size - used) / density - 2 * margin }
        val options = manager.getAppWidgetOptions(widget)
        fun size(option: String, usual: Int, most: Float) = (options.getInt(option).takeIf { it > 0 } ?: usual).toFloat().coerceAtMost(most)
        val w = size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, kind.w, room(preview.width, preview.paddingLeft + preview.paddingRight))
        val h = size(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, kind.h, room(preview.height, preview.paddingTop))
        preview.removeAllViews()
        if (w < 40 || h < 40) return   // écran couché : pas la place
        val kept = Widgets.scene(store)
        val scene = Scene(kept.planning, kept.signedIn, kept.now, kept.fetched, if (kept.planning?.admin == true) driver else 0, 0, Look(theme, opacity))
        preview.addView(Widgets.preview(this, scene, kind, w, h), FrameLayout.LayoutParams((w * density).toInt(), (h * density).toInt(), Gravity.CENTER))
    }

    private fun save() {
        if (widget != 0) store.setDriver(widget, if (kind.driver && store.planning?.admin == true) driver else 0)
        store.setLook(Look(theme, opacity), widget)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget))
        Refresh.all(this)
        finish()
    }

    private companion object { const val STEP = 5 }
}

private fun Activity.chooseDriver(planning: Planning, current: Int, cancelled: () -> Unit, chosen: (Int) -> Unit) {
    val names = listOf(getString(R.string.all_drivers)) + planning.drivers.map { it.name }
    AlertDialog.Builder(this).setTitle(R.string.choose_driver)
        .setSingleChoiceItems(names.toTypedArray(), planning.drivers.indexOfFirst { it.id == current } + 1) { dialog, i ->
            dialog.dismiss()
            chosen(if (i == 0) 0 else planning.drivers[i - 1].id)
        }
        .setOnCancelListener { cancelled() }
        .show()
}

/** Fenêtre du widget « Recherche de vol » : un numéro et un jour, ou les tableaux d'un aéroport. Le résultat s'ouvre dans l'appli. */
class FlightSearchActivity : Activity() {
    private var day: LocalDate = LocalDate.now(PARIS)
    private lateinit var number: EditText
    private lateinit var days: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString("day")?.let { day = LocalDate.parse(it) }
        number = EditText(this).apply {
            id = R.id.number
            hint = getString(R.string.flight_hint)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.text))
            setHintTextColor(getColor(R.color.faint))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(10))
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = shape(getColor(R.color.bg), 10, getColor(R.color.line))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnEditorActionListener { _, _, _ -> track(); true }
        }
        days = LinearLayout(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(18)
            setPadding(p, p, p, p)
            background = shape(getColor(R.color.card), 18, getColor(R.color.line))
            addView(label(getString(R.string.search_name), 19f, R.color.text, bold = true))
            addView(number, space(12))
            addView(days, space(10))
            addView(button(R.string.track) { track() }, space(12))
            addView(button(R.string.on_fr24, back = R.color.yellow, ink = R.color.yellow_ink) { fr24() }, space(8))
            addView(label(getString(R.string.boards), 14f, R.color.muted, bold = true), space(18))
            for ((arrivals, title) in listOf(true to R.string.arrivals, false to R.string.departures)) addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(label(getString(title), 14f, R.color.text), LinearLayout.LayoutParams(dp(74), WRAP_CONTENT))
                for ((code, name) in listOf("CDG" to "CDG", "ORY" to "Orly", "BVA" to "Beauvais"))
                    addView(chip(name, false) { site(board(code, arrivals)) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
            }, space(8))
        }
        setContentView(ScrollView(this).apply { addView(page) })
        window.setLayout(MATCH_PARENT, WRAP_CONTENT)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        number.requestFocus()
        showDays()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("day", day.toString())
    }

    private fun showDays() {
        val today = LocalDate.now(PARIS)
        days.removeAllViews()
        val near = listOf(today.minusDays(1) to R.string.yesterday, today to R.string.today, today.plusDays(1) to R.string.tomorrow)
        val other = if (near.any { it.first == day }) getString(R.string.other_day) else day.format(DateTimeFormatter.ofPattern("d MMM", Locale.FRANCE))
        val chips = near.map { (date, name) -> chip(getString(name), date == day) { day = date; showDays() } } + chip(other, near.none { it.first == day }) {
            DatePickerDialog(this, { _, y, m, d -> day = LocalDate.of(y, m + 1, d); showDays() }, day.year, day.monthValue - 1, day.dayOfMonth).show()
        }
        chips.forEachIndexed { i, view -> days.addView(view, LinearLayout.LayoutParams(0, WRAP_CONTENT, if (i == 1) 1.35f else 1f).apply { if (i > 0) marginStart = dp(6) }) }
    }

    /** « xx 1234 » → « XX1234 » ; null, et le champ le dit, si ce n'est pas un numéro de vol. */
    private fun typed(): String? {
        val text = number.text.toString().uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        if (Regex("[A-Z0-9]{2,3}[0-9]{1,4}[A-Z]?").matches(text)) return text
        number.error = getString(R.string.flight_bad)
        return null
    }

    private fun track() { typed()?.let { site("/suivi-vol/?mode=vol&numero=$it&date=$day") } }
    private fun fr24() { typed()?.let { FlightApps.open(this, "https://www.flightradar24.com/data/flights/${it.lowercase(Locale.ROOT)}".toUri()); finish() } }

    private fun site(path: String) {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SITE + path), this, StartActivity::class.java))
        finish()
    }

    companion object {
        /** Tableau des vols d'un aéroport, maintenant. */
        fun board(airport: String, arrivals: Boolean) = "/suivi-vol/?mode=aeroport&aeroport=$airport&sens=${if (arrivals) "arrivees" else "departs"}"
    }
}

// ---------------------------------------------------------------- éléments des écrans
internal fun Activity.dp(n: Int) = (n * resources.displayMetrics.density).toInt()
private fun Activity.space(top: Int) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) }
private fun Activity.shape(color: Int, radius: Int, line: Int = 0) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat(); if (line != 0) setStroke(dp(1), line) }

private fun Activity.label(text: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(getColor(color))
    if (bold) typeface = Typeface.DEFAULT_BOLD
}

private fun Activity.button(text: Int, primary: Boolean = true, enabled: Boolean = true, back: Int = if (primary) R.color.red else R.color.soft,
                            ink: Int = if (primary) R.color.white else R.color.text, action: () -> Unit): View = Button(this).apply {
    setText(text)
    isAllCaps = false
    textSize = 16f
    isEnabled = enabled
    stateListAnimator = null
    setTextColor(getColor(ink))
    background = shape(getColor(back), 8)
    setOnClickListener { action() }
}

private fun Activity.chip(text: String, on: Boolean, action: () -> Unit): View = Button(this).apply {
    this.text = text
    isAllCaps = false
    textSize = 14f
    maxLines = 1
    minWidth = 0
    minimumWidth = 0
    setPadding(dp(4), 0, dp(4), 0)
    stateListAnimator = null
    isSelected = on
    setTextColor(getColor(if (on) R.color.card else R.color.text))
    background = shape(getColor(if (on) R.color.text else R.color.soft), 20)
    setOnClickListener { action() }
}
