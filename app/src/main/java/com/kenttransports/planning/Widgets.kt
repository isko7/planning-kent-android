package com.kenttransports.planning

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RemoteViews
import androidx.core.net.toUri
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

abstract class KentWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Refresh.all(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = Refresh.all(context)
    override fun onDeleted(context: Context, ids: IntArray) = Store(context).remove(ids)
}

class MonthWidget : KentWidget()
class WeekWidget : KentWidget()
class ListWidget : KentWidget()
class NextWidget : KentWidget()
class SearchWidget : KentWidget()
class FlightsWidget : KentWidget()
class CheckWidget : KentWidget()
class ShortcutsWidget : KentWidget()

/** w et h : taille en dp quand le lanceur ne la donne pas. driver : l'administrateur choisit un chauffeur, ou tous. */
enum class Kind(val type: Class<out KentWidget>, val title: Int, val w: Int, val h: Int, val driver: Boolean = false, val adminOnly: Boolean = false) {
    MONTH(MonthWidget::class.java, R.string.month_name, 340, 420, driver = true),
    WEEK(WeekWidget::class.java, R.string.week_name, 340, 380, driver = true),
    LIST(ListWidget::class.java, R.string.list_name, 340, 300, driver = true),
    NEXT(NextWidget::class.java, R.string.next_name, 340, 160, driver = true),
    SEARCH(SearchWidget::class.java, R.string.search_name, 340, 70),
    FLIGHTS(FlightsWidget::class.java, R.string.flights_name, 340, 220, driver = true),
    CHECK(CheckWidget::class.java, R.string.check_name, 340, 220, adminOnly = true),
    SHORTCUTS(ShortcutsWidget::class.java, R.string.shortcuts_name, 340, 90),
}

/** Ce qu'un widget doit savoir pour se dessiner. */
class Scene(val planning: Planning?, val signedIn: Boolean, val now: LocalDateTime, val fetched: LocalDateTime, val driver: Int = 0, val offset: Int = 0,
            val look: Look = Look()) {
    val today: LocalDate = now.toLocalDate()
    val missions = planning?.of(driver).orEmpty()

    /** Toutes les missions sont celles de plusieurs chauffeurs : leur nom s'affiche. */
    val several = planning?.admin == true && driver == 0
}

object Widgets {
    // Place prise autour du calendrier (layout/widget_grid.xml).
    private const val HEADER = 42f
    private const val BOTTOM = 8f
    private const val SIDES = 12f
    private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRANCE)
    private val CELLS = listOf(R.id.d1, R.id.d2, R.id.d3, R.id.d4, R.id.d5, R.id.d6, R.id.d7)

    fun ids(context: Context, kind: Kind): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, kind.type))
    fun any(context: Context) = Kind.entries.any { ids(context, it).isNotEmpty() }

    fun scene(store: Store, widget: Int = 0) =
        Scene(store.planning, store.token != null, LocalDateTime.now(PARIS), store.fetched, if (store.planning?.admin == true) store.driver(widget) else 0, store.offset(widget), store.look(widget))

    fun draw(context: Context, store: Store) {
        val manager = AppWidgetManager.getInstance(context)
        for (kind in Kind.entries) for (id in ids(context, kind)) {
            val options = manager.getAppWidgetOptions(id)
            val scene = scene(store, id)
            fun drawn(w: String, h: String) = views(context, scene, kind, id, (options.getInt(w).takeIf { it > 0 } ?: kind.w).toFloat(), (options.getInt(h).takeIf { it > 0 } ?: kind.h).toFloat())
            // Écran debout : la plus petite largeur et la plus grande hauteur. Couché, l'inverse : seules les tablettes tournent leur écran d'accueil.
            val upright = drawn(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
            manager.updateAppWidget(id, if (context.resources.configuration.smallestScreenWidthDp < 600) upright
                else RemoteViews(drawn(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT), upright))
            if (kind in Lists.KINDS) @Suppress("DEPRECATION") manager.notifyAppWidgetViewDataChanged(id, R.id.list)
        }
    }

    /** w et h : taille du widget en dp. */
    fun views(context: Context, scene: Scene, kind: Kind, id: Int, w: Float, h: Float): RemoteViews {
        val planning = scene.planning
        if (planning?.allowed == false) return message(context, scene, R.string.no_planning)
        if (kind != Kind.SEARCH) {
            if (planning == null) return message(context, scene, if (scene.signedIn) R.string.waiting else R.string.sign_in)
            if (kind.adminOnly && !planning.admin) return message(context, scene, R.string.admin_only)
        }
        return when (kind) {
            Kind.MONTH -> month(context, scene, planning!!, id, w, h)
            Kind.WEEK -> week(context, scene, planning!!, id, w, h)
            Kind.LIST, Kind.FLIGHTS, Kind.CHECK -> list(context, scene, kind, id)
            Kind.NEXT -> next(context, scene, w, h)
            Kind.SEARCH -> search(context, scene, h)
            Kind.SHORTCUTS -> shortcuts(context, scene, planning!!.admin, w)
        }
    }

    /** Le widget tel qu'il s'affiche, pour le montrer dans l'appli : Android ne remplit les listes que sur l'écran d'accueil. */
    fun preview(context: Context, scene: Scene, kind: Kind, w: Float, h: Float): View {
        val view = views(context, scene, kind, 0, w, h).apply(context, FrameLayout(context))
        val list = view.findViewById<View>(R.id.list) ?: return view
        val rows = Lists.rows(context, scene, kind)
        val stack = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rows.forEach { stack.addView(it.apply(context, stack)) }
        list.visibility = View.GONE
        (list.parent as ViewGroup).addView(stack)
        view.findViewById<View>(R.id.empty).visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        return view
    }

    // ---------------------------------------------------------------- ce qu'ouvre un appui
    /** Page du site, dans l'appli ; sans adresse, celle qui y est déjà ouverte. */
    fun site(context: Context, path: String? = null): PendingIntent = PendingIntent.getActivity(context, 0,
        if (path == null) Intent(context, StartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        else Intent(Intent.ACTION_VIEW, (SITE + path).toUri(), context, StartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)

    private fun action(context: Context, action: String, id: Int, step: Int = 0): PendingIntent = PendingIntent.getBroadcast(context, 0,
        Intent(context, RefreshReceiver::class.java).setAction(action).setData("kent://widget/$id/$step".toUri()), PendingIntent.FLAG_IMMUTABLE)

    private fun message(context: Context, scene: Scene, text: Int) = scene.look.views(context, R.layout.widget_message).apply {
        setTextViewText(R.id.message, context.getString(text))
        setOnClickPendingIntent(android.R.id.background, site(context))
    }

    // ---------------------------------------------------------------- en-tête
    /** À droite du titre : le chauffeur, ou depuis quand les missions n'ont pas pu être relues. */
    private fun header(context: Context, views: RemoteViews, scene: Scene, title: String) {
        views.setTextViewText(R.id.title, title)
        val old = scene.fetched.isBefore(scene.now.minusHours(12))
        val planning = scene.planning!!
        val note = if (old) context.getString(R.string.stale, scene.fetched.format(DateTimeFormatter.ofPattern("d/MM à HH:mm", Locale.FRANCE)))
            else if (!planning.admin) "" else planning.drivers.find { it.id == scene.driver }?.name ?: context.getString(R.string.all_drivers)
        views.setTextViewText(R.id.note, note)
        scene.look.tint(context, views, R.id.note, if (old) R.color.accent else R.color.muted)
        views.setOnClickPendingIntent(R.id.refresh, action(context, RefreshReceiver.FETCH, 0))
    }

    private fun arrows(context: Context, views: RemoteViews, id: Int, back: Boolean, forward: Boolean) {
        for ((view, step, on) in listOf(Triple(R.id.prev, -1, back), Triple(R.id.next, 1, forward))) {
            views.setViewVisibility(view, if (on) View.VISIBLE else View.INVISIBLE)
            if (on) views.setOnClickPendingIntent(view, action(context, RefreshReceiver.MOVE, id, step))
        }
        views.setOnClickPendingIntent(R.id.title, action(context, RefreshReceiver.MOVE, id, 0))   // retour à aujourd'hui
    }

    // ---------------------------------------------------------------- mois et semaine
    private fun month(context: Context, scene: Scene, planning: Planning, id: Int, w: Float, h: Float): RemoteViews {
        val views = scene.look.views(context, R.layout.widget_grid)
        val month = YearMonth.from(scene.today).plusMonths(scene.offset.toLong())
        header(context, views, scene, title("LLLL yyyy", month.atDay(1)))
        arrows(context, views, id, back = month.atDay(1) > planning.from.plusDays(6), forward = month.atEndOfMonth() < planning.to.minusDays(6))
        val spots = grid(context, scene.look, views) { night -> Grid(context, w - SIDES, h - HEADER - BOTTOM, scene.look, night).month(month, scene.today, scene.missions) }
        val byDay = scene.missions.groupBy { it.date }
        val height = (h - HEADER - BOTTOM - Grid.HEAD) / Grid.weeks(month).size
        views.removeAllViews(R.id.rows)
        views.addView(R.id.rows, RemoteViews(context.packageName, R.layout.grid_head))
        Grid.weeks(month).forEachIndexed { r, monday ->
            val row = RemoteViews(context.packageName, R.layout.grid_week)
            CELLS.forEachIndexed { i, cell ->
                val day = monday.plusDays(i.toLong())
                day(context, row, cell, day, scene, byDay, "mois")
                missions(context, row, cell, spots[day].orEmpty(), (w - SIDES) / 7 * i, Grid.HEAD + height * r)
            }
            views.addView(R.id.rows, row)
        }
        return views
    }

    private fun week(context: Context, scene: Scene, planning: Planning, id: Int, w: Float, h: Float): RemoteViews {
        val views = scene.look.views(context, R.layout.widget_grid)
        val monday = Grid.monday(scene.today).plusWeeks(scene.offset.toLong())
        val sunday = monday.plusDays(6)
        val from = if (monday.month == sunday.month) "${monday.dayOfMonth}" else title("d MMM", monday)
        header(context, views, scene, "$from – ${title("d MMM", sunday)}")
        arrows(context, views, id, back = monday > planning.from, forward = sunday < planning.to)
        val spots = grid(context, scene.look, views) { night -> Grid(context, w - SIDES, h - HEADER - BOTTOM, scene.look, night).week(monday, scene.today, scene.missions, scene.several) }
        val byDay = scene.missions.groupBy { it.date }
        views.removeAllViews(R.id.rows)
        for (i in 0..6) {
            val row = RemoteViews(context.packageName, R.layout.grid_day)
            val day = monday.plusDays(i.toLong())
            day(context, row, R.id.d1, day, scene, byDay, "semaine")
            missions(context, row, R.id.d1, spots[day].orEmpty(), 0f, (h - HEADER - BOTTOM) / 7 * i)
            views.addView(R.id.rows, row)
        }
        return views
    }

    private fun title(pattern: String, day: LocalDate) = day.format(DateTimeFormatter.ofPattern(pattern, Locale.FRANCE)).replaceFirstChar { it.titlecase(Locale.FRANCE) }

    /** Thème automatique, Android 12 et plus : l'image claire et la sombre, le téléphone choisit. */
    private fun grid(context: Context, look: Look, views: RemoteViews, draw: (Boolean) -> Grid): Map<LocalDate, List<Grid.Spot>> {
        val both = look.theme == Look.Theme.AUTO && Build.VERSION.SDK_INT >= 31
        val grid = draw(!both && look.night(context))
        if (both) views.setIcon(R.id.grid, "setImageIcon", Icon.createWithBitmap(grid.bitmap), Icon.createWithBitmap(draw(true).bitmap))
        else views.setImageViewBitmap(R.id.grid, grid.bitmap)
        return grid.spots.groupBy { it.mission.date }
    }

    /** Boutons invisibles des missions d'une case, dont le coin est en [left], [top] sur l'image : chacun ouvre sa fiche. Avant Android 12, un
        widget ne place rien à un endroit précis ; des morceaux à la bonne taille, l'un après l'autre, y arrivent partout. */
    private fun missions(context: Context, row: RemoteViews, cell: Int, spots: List<Grid.Spot>, left: Float, top: Float) {
        val density = context.resources.displayMetrics.density
        fun part(layout: Int, w: Float, h: Float) = RemoteViews(context.packageName, layout).apply {
            setViewPadding(R.id.part, (w * density).roundToInt(), (h * density).roundToInt(), 0, 0)
        }
        val near = 2 * Grid.GAP   // en deçà, le bouton prend la place : il n'en est que plus facile à toucher
        var y = top
        for (line in spots.groupBy { it.box.top }.values) {
            val box = line[0].box
            if (box.top - y > near) { row.addView(cell, part(R.layout.grid_gap, 1f, box.top - y)); y = box.top }
            var x = left
            val parts = mutableListOf<RemoteViews>()
            for (spot in line) {
                if (spot.box.left - x > near) { parts += part(R.layout.grid_gap, spot.box.left - x, 1f); x = spot.box.left }
                parts += part(R.layout.grid_spot, spot.box.right - x, box.bottom + Grid.GAP / 2 - y).apply {
                    setContentDescription(R.id.part, listOfNotNull(spot.mission.label, spot.mission.start?.format(Grid.HM)).joinToString())
                    setOnClickPendingIntent(R.id.part, site(context, spot.mission.url))
                }
                x = spot.box.right
            }
            row.addView(cell, parts.singleOrNull() ?: RemoteViews(context.packageName, R.layout.grid_line).apply { parts.forEach { addView(R.id.line, it) } })
            y = box.bottom + Grid.GAP / 2
        }
    }

    /** Bouton invisible d'un jour : le site s'ouvre dans la même vue que le widget ; lu à voix haute pour qui n'y voit pas. */
    private fun day(context: Context, row: RemoteViews, cell: Int, day: LocalDate, scene: Scene, byDay: Map<LocalDate, List<Mission>>, view: String) {
        val names = byDay[day].orEmpty().joinToString { it.label }
        row.setContentDescription(cell, day.format(DAY) + if (names.isEmpty()) "" else " : $names")
        val driver = if (scene.driver == 0) "" else "&driver_id=${scene.driver}"
        val list = if (view == "mois") "&jour=1" else ""   // la liste de ses missions, déjà ouverte
        row.setOnClickPendingIntent(cell, site(context, "/planning/?vue=$view&date=$day$list$driver"))
    }

    // ---------------------------------------------------------------- listes : le contenu est dans Lists.kt
    private fun list(context: Context, scene: Scene, kind: Kind, id: Int): RemoteViews {
        val views = scene.look.views(context, R.layout.widget_list)
        header(context, views, scene, context.getString(kind.title))
        if (kind == Kind.CHECK) views.setTextViewText(R.id.note, "")
        views.setTextViewText(R.id.empty, context.getString(when (kind) { Kind.LIST -> R.string.no_mission; Kind.FLIGHTS -> R.string.no_flight; else -> R.string.nothing_to_check }))
        views.setEmptyView(R.id.list, R.id.empty)
        @Suppress("DEPRECATION")
        views.setRemoteAdapter(R.id.list, Intent(context, ListService::class.java).setData("kent://list/${kind.name}/$id".toUri()))
        // L'adresse vient de la ligne touchée : Android doit pouvoir compléter cette ouverture, qui ne vise que cette appli.
        val open = Intent(Intent.ACTION_VIEW).setClass(context, if (kind == Kind.FLIGHTS) OpenActivity::class.java else StartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        views.setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(context, 1 + kind.ordinal, open,
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
        views.setOnClickPendingIntent(R.id.title, site(context, when (kind) { Kind.FLIGHTS -> "/suivi-vol/"; else -> "/missions/" }))
        return views
    }

    // ---------------------------------------------------------------- prochaine mission
    private fun next(context: Context, scene: Scene, w: Float, h: Float): RemoteViews {
        val views = scene.look.views(context, R.layout.widget_next)
        // Dans une même journée, une mission sans horaire ne passe pas devant celles qui en ont un.
        val m = scene.missions.filter { it.to > scene.now }.minWithOrNull(compareBy({ it.date }, { it.start == null }, { it.from }, { it.to }))
            ?: return message(context, scene, R.string.no_mission)
        val small = w < 220
        val running = m.timed && m.from <= scene.now
        val day = when (m.date) {
            scene.today -> context.getString(R.string.today)
            scene.today.plusDays(1) -> context.getString(R.string.tomorrow)
            else -> title(if (small) "EEE d MMM" else "EEEE d MMMM", m.date)
        }
        views.setTextViewText(R.id.kicker, if (running) context.getString(if (small) R.string.running else R.string.running_until, m.end!!.format(Grid.HM))
            else if (small) day else context.getString(R.string.next_on, day))
        views.setTextViewText(R.id.time, m.start?.format(Grid.HM)?.plus(m.end?.takeIf { !small }?.let { " – " + it.format(Grid.HM) }.orEmpty()) ?: context.getString(R.string.no_time))
        views.setTextViewTextSize(R.id.time, android.util.TypedValue.COMPLEX_UNIT_DIP, if (h < 100) 22f else if (m.start == null) 20f else if (small) 32f else 30f)
        views.setTextViewText(R.id.name, m.label)
        views.setTextViewTextSize(R.id.name, android.util.TypedValue.COMPLEX_UNIT_DIP, if (small) 14f else 16f)
        views.setInt(R.id.bar, "setBackgroundColor", m.color)
        val lines = listOf(
            R.id.line1 to listOf(m.driver.takeIf { scene.several }.orEmpty(), m.vehicle).filter { it.isNotEmpty() }.take(if (small) 1 else 2).joinToString(" · "),
            R.id.line2 to m.place,
            R.id.line3 to m.flight?.run { listOf("$icon $number", time, city).filter { it.isNotBlank() }.joinToString(" · ") }.orEmpty())
        val room = ((h - 28 - (if (h < 100) 60 else 78)) / 17).toInt()   // lignes qui tiennent sous le nom
        var left = room
        for ((view, text) in lines) {
            views.setTextViewText(view, text)
            views.setViewVisibility(view, if (text.isEmpty() || left-- <= 0) View.GONE else View.VISIBLE)
        }
        val go = m.place.isNotEmpty() && !small && h >= 96
        views.setViewVisibility(R.id.go, if (go) View.VISIBLE else View.GONE)
        if (go) views.setOnClickPendingIntent(R.id.go, PendingIntent.getActivity(context, 0, Intent(Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/maps/dir/?api=1&destination=" + Uri.encode(m.place))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
        views.setOnClickPendingIntent(android.R.id.background, site(context, m.url))
        return views
    }

    // ---------------------------------------------------------------- recherche de vol
    private fun search(context: Context, scene: Scene, h: Float): RemoteViews {
        val views = scene.look.views(context, R.layout.widget_search)
        views.setOnClickPendingIntent(R.id.field, PendingIntent.getActivity(context, 0,
            Intent(context, FlightSearchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
        views.setViewVisibility(R.id.boards, if (h >= 104) View.VISIBLE else View.GONE)
        for ((view, board) in listOf(R.id.b1 to FlightSearchActivity.board("CDG", true), R.id.b2 to FlightSearchActivity.board("CDG", false),
                R.id.b3 to FlightSearchActivity.board("ORY", true), R.id.b4 to FlightSearchActivity.board("ORY", false)))
            views.setOnClickPendingIntent(view, site(context, board))
        return views
    }

    // ---------------------------------------------------------------- raccourcis
    private class Shortcut(val icon: Int, val label: Int, val path: String?, val color: Int = R.color.text)

    private fun shortcuts(context: Context, scene: Scene, admin: Boolean, w: Float): RemoteViews {
        val views = scene.look.views(context, R.layout.widget_shortcuts)
        val all = listOfNotNull(
            Shortcut(R.drawable.ic_plus, R.string.go_new, "/missions/nouveau", R.color.accent).takeIf { admin },
            Shortcut(R.drawable.ic_calendar, R.string.go_planning, "/planning/"),
            Shortcut(R.drawable.ic_list, R.string.go_missions, "/missions/"),
            Shortcut(R.drawable.ic_plane, R.string.go_flight, null),
            Shortcut(R.drawable.ic_route, R.string.go_tours, "/tournees/").takeIf { admin })
        views.removeAllViews(R.id.row)
        for (s in all.take((w / 62).toInt().coerceAtLeast(2))) {
            val item = scene.look.views(context, R.layout.shortcut)
            item.setImageViewResource(R.id.icon, s.icon)
            if (!scene.look.plain) scene.look.tint(context, item, R.id.icon, s.color)
            item.setTextViewText(R.id.label, context.getString(s.label))
            item.setOnClickPendingIntent(R.id.shortcut, if (s.path != null) site(context, s.path) else PendingIntent.getActivity(context, 0,
                Intent(context, FlightSearchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
            views.addView(R.id.row, item)
        }
        return views
    }
}
