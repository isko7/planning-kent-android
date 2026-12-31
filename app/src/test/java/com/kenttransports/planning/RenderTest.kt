package com.kenttransports.planning

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlin.math.abs

/** Règles des missions, et rendu réel des widgets : images dans app/build/rendu (les aperçus de la liste des widgets en viennent). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "fr-w411dp-h890dp-xxhdpi", application = Application::class)
class RenderTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun lay(view: View, w: Int, h: Int) = view.apply {
        val d = context.resources.displayMetrics.density
        measure(View.MeasureSpec.makeMeasureSpec((w * d).toInt(), View.MeasureSpec.EXACTLY), if (h == 0) View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED) else View.MeasureSpec.makeMeasureSpec((h * d).toInt(), View.MeasureSpec.EXACTLY))
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private fun show(scene: Scene, kind: Kind, w: Int = kind.w, h: Int = kind.h) = lay(Widgets.preview(context, scene, kind, w.toFloat(), h.toFloat()), w, h)

    private fun picture(view: View, wallpaper: Boolean = false): Bitmap = Bitmap.createBitmap(view.measuredWidth, view.measuredHeight, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        if (wallpaper) canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, it.width.toFloat(), it.height.toFloat(), intArrayOf(0xFF1D3B5C.toInt(), 0xFF5C8AA8.toInt(), 0xFFE8C9A0.toInt()), null, Shader.TileMode.CLAMP) })
        view.draw(canvas)
    }

    private fun save(name: String, scene: Scene, kind: Kind, w: Int = kind.w, h: Int = kind.h, wallpaper: Boolean = false): View {
        val view = show(scene, kind, w, h)
        val bitmap = picture(view, wallpaper)
        File("build/rendu").mkdirs()
        File("build/rendu/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return view
    }

    private fun texts(view: View): List<String> = if (view is ViewGroup) (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else if (view is TextView && view.visibility == View.VISIBLE) listOf(view.text.toString()) else emptyList()

    @Test fun reading() {
        val p = Planning.parse(Sample.json())
        assertTrue(p.admin); assertEquals(4, p.drivers.size); assertEquals(1, p.alerts.size)
        val (navette, transfert, musee, circuit, nuit) = p.missions
        assertEquals(LocalDateTime.parse("2027-03-10T06:30"), navette.from); assertEquals(LocalDateTime.parse("2027-03-10T12:45"), navette.to)
        assertEquals("XX 1234", transfert.flight!!.number); assertEquals(listOf("Pas envoyée au chauffeur"), transfert.check)
        assertEquals("SORTIE MUSEE *", musee.label); assertFalse(musee.timed); assertEquals(LocalDateTime.parse("2027-03-11T00:00"), musee.to)
        assertEquals("26CIRCUIT", circuit.label)
        assertEquals(LocalDateTime.parse("2027-03-12T02:15"), nuit.to)   // se termine le lendemain
        assertTrue(p.of(2).all { it.driverId == 2 }); assertEquals(p.missions.size, p.of(0).size)
    }

    @Test fun weeks() {
        assertEquals(LocalDate.parse("2027-03-01"), Grid.weeks(YearMonth.of(2027, 3)).first()); assertEquals(5, Grid.weeks(YearMonth.of(2027, 3)).size)
        assertEquals(4, Grid.weeks(YearMonth.of(2027, 2)).size); assertEquals(6, Grid.weeks(YearMonth.of(2027, 5)).size)
    }

    /** Prochain moment où un widget change : fin de la mission en cours, puis début de la suivante, puis minuit. */
    @Test fun changes() {
        val p = Planning.parse(Sample.json())
        fun next(at: String) = Refresh.next(p, LocalDateTime.parse("2027-03-10T$at")).toString()
        assertEquals("2027-03-10T12:45", next("10:20")); assertEquals("2027-03-10T14:15", next("12:45")); assertEquals("2027-03-11T00:00", next("19:00"))
    }

    @Test fun upcoming() {
        fun shown(at: String, driver: Int = 0) = texts(show(Sample.scene(now = LocalDateTime.parse(at), driver = driver), Kind.NEXT))
        val running = shown("2027-03-10T10:20")
        assertTrue(running.toString(), "En cours, jusqu'à 12:45" in running && "NAVETTE STADE" in running && "DEMO Alix · AA-123-AA" in running && "Y aller" in running)
        // Sans horaire, une mission du jour ne passe pas devant celle de l'après-midi.
        assertTrue("TRANSFERT 12 R" in shown("2027-03-10T13:00")); assertTrue("SORTIE MUSEE *" in shown("2027-03-10T20:00"))
        assertTrue("SORTIE MUSEE *" in shown("2027-03-10T10:20", driver = 3))
        val night = shown("2027-03-12T01:00", driver = 1)
        assertTrue(night.toString(), "CIRCUIT NORD A" in night && "En cours, jusqu'à 02:15" in night && "🛫 XX 567 · 23:55 · Exempleville" in night)
    }

    @Test fun lists() {
        fun rows(scene: Scene, kind: Kind) = Lists.rows(context, scene, kind).flatMap { texts(it.apply(context, FrameLayout(context))) }
        val scene = Sample.scene()
        val all = rows(scene, Kind.LIST)
        assertTrue(all.toString(), "Aujourd'hui · mercredi 10 mars" in all && "Demain · jeudi 11 mars" in all && "Vendredi 12 mars" in all && "EXEMPLE Sam · BB-456-BB" in all)
        val check = rows(scene, Kind.CHECK)
        assertTrue(check.toString(), "2 contrôles techniques à faire" in check && "Brouillon · Sans véhicule · Sans horaire" in check && "26CIRCUIT" !in check)
        assertEquals(3, rows(scene, Kind.FLIGHTS).count { it == "FR24" }); assertEquals(2, rows(scene, Kind.FLIGHTS).count { it == "ADP" })
        // Un chauffeur ne voit ni les noms des autres, ni ce qui reste à vérifier.
        val own = Sample.scene(Sample.json(admin = false))
        assertTrue(rows(own, Kind.LIST).none { "EXEMPLE" in it || "DEMO" in it }); assertTrue(rows(own, Kind.CHECK).isEmpty())
        assertEquals(listOf("Ce widget est réservé aux administrateurs."), texts(show(own, Kind.CHECK)))
    }

    /** Un bouton par jour, lu à voix haute, et les flèches bornées aux mois reçus. */
    @Test fun days() {
        val month = show(Sample.scene(), Kind.MONTH)
        val rows = month.findViewById<ViewGroup>(R.id.rows)
        assertEquals(6, rows.childCount)   // les noms des jours, puis cinq semaines
        val tenth = (rows.getChildAt(2) as ViewGroup).getChildAt(2)
        assertEquals("mercredi 10 mars : NAVETTE STADE, TRANSFERT 12 R, SORTIE MUSEE *", tenth.contentDescription); assertTrue(tenth.hasOnClickListeners())
        // Les cases couvrent exactement celles de l'image.
        val grid = month.findViewById<View>(R.id.grid)
        assertEquals(grid.width / 7f, tenth.width.toFloat(), 1f); assertEquals(grid.height, rows.height)
        fun arrows(offset: Int) = show(Sample.scene(offset = offset), Kind.MONTH).let { v -> listOf(R.id.prev, R.id.next).map { v.findViewById<View>(it).visibility == View.VISIBLE } }
        assertEquals(listOf(listOf(false, true), listOf(true, true), listOf(true, false)), listOf(-1, 0, 1).map(::arrows))
        assertEquals("Avril 2027", show(Sample.scene(offset = 1), Kind.MONTH).findViewById<TextView>(R.id.title).text)
        val week = show(Sample.scene(offset = 3), Kind.WEEK)
        assertEquals("29 mars – 4 avr.", week.findViewById<TextView>(R.id.title).text); assertEquals(7, week.findViewById<ViewGroup>(R.id.rows).childCount)
    }

    /** Chaque mission dessinée a son bouton, posé juste dessus, qui ouvre sa fiche ; à côté, le jour s'ouvre dans la vue du widget. */
    private fun tapping() {
        val app = context as Application
        fun opened(view: View): String { while (shadowOf(app).nextStartedActivity != null) { /* oublie les précédentes */ }; view.performClick(); return shadowOf(app).nextStartedActivity.dataString!!.removePrefix(SITE) }
        for ((kind, sizes) in mapOf(Kind.MONTH to listOf(340 to 420, 260 to 250, 400 to 620, 373 to 511), Kind.WEEK to listOf(340 to 380, 260 to 220, 400 to 560))) for ((w, h) in sizes) {
            val scene = Sample.scene()
            val view = show(scene, kind, w, h)
            val image = picture(view)
            val d = context.resources.displayMetrics.density
            fun buttons(v: View): List<View> = if (v.id == R.id.part && v.hasOnClickListeners()) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { buttons(v.getChildAt(it)) } else emptyList()
            val found = buttons(view)
            assertTrue("$kind $w×$h : ${found.size}", found.size >= if (h > 400 && kind == Kind.MONTH) 25 else 5)
            for (b in found) {
                val at = Rect(0, 0, b.width, b.height).also { (view as ViewGroup).offsetDescendantRectToMyCoords(b, it) }
                val url = opened(b)
                val mission = scene.missions.single { it.url == url }
                assertTrue(b.contentDescription.startsWith(mission.label)); assertTrue("trop petit : ${b.width / d}×${b.height / d}", b.width / d > 25 && b.height / d > 11)
                // Le bord droit et le bas du bouton tombent sur le bloc de couleur de cette mission, pas sur celui d'à côté.
                for (y in listOf(7.5f, b.height / d - 3.5f)) {
                    val seen = image.getPixel(at.right - (1.2f * d).toInt(), at.top + (y * d).toInt())
                    assertTrue("$kind $w×$h $url", (0..16 step 8).all { abs((seen ushr it and 255) - (mission.color ushr it and 255)) < 20 })   // bords lissés
                }
            }
            val rows = view.findViewById<ViewGroup>(R.id.rows)
            val today = if (kind == Kind.MONTH) (rows.getChildAt(2) as ViewGroup).getChildAt(2) else (rows.getChildAt(2) as ViewGroup).getChildAt(0)
            assertEquals(if (kind == Kind.MONTH) "/planning/?vue=mois&date=2027-03-10&jour=1" else "/planning/?vue=semaine&date=2027-03-10", opened(today))
        }
    }

    @Test fun tappingSharp() = tapping()
    @Test @Config(sdk = [28], qualifiers = "fr-w411dp-h890dp-420dpi") fun tappingOld() = tapping()

    private fun gallery(name: String) {
        val scene = Sample.scene()
        for (kind in Kind.entries) save("$name-${kind.name.lowercase()}", scene, kind)
        save("$name-month-grand", scene, Kind.MONTH, 400, 620); save("$name-month-petit", scene, Kind.MONTH, 260, 250); save("$name-month-mai", Sample.scene(offset = 1), Kind.MONTH)
        save("$name-week-petit", scene, Kind.WEEK, 260, 220); save("$name-week-grand", scene, Kind.WEEK, 400, 560)
        save("$name-next-petit", scene, Kind.NEXT, 160, 160); save("$name-next-bas", scene, Kind.NEXT, 340, 80)
        save("$name-search-haut", scene, Kind.SEARCH, 340, 120); save("$name-shortcuts-petit", scene, Kind.SHORTCUTS, 180, 80)
        val own = Sample.scene(Sample.json(admin = false))
        for (kind in listOf(Kind.MONTH, Kind.WEEK, Kind.LIST, Kind.SHORTCUTS)) save("$name-chauffeur-${kind.name.lowercase()}", own, kind)
        save("$name-ancien", Sample.scene(fetched = Sample.NOW.minusDays(2)), Kind.LIST); save("$name-vide", Sample.scene(Sample.json(missions = emptyList())), Kind.LIST)
        save("$name-deconnecte", Scene(null, false, Sample.NOW, Sample.NOW), Kind.MONTH, 340, 200)
    }

    private fun assertEquals(what: String, expected: Int, found: Int, margin: Int) = assertEquals(what, expected.toFloat(), found.toFloat(), margin.toFloat())

    /** Plus grand écart de couleur entre deux images, de 0 à 255. */
    private fun gap(a: Bitmap, b: Bitmap): Int {
        fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        val others = pixels(b)
        return pixels(a).withIndex().maxOf { (i, color) -> (0..24 step 8).maxOf { abs((color ushr it and 255) - (others[i] ushr it and 255)) } }
    }

    /** Un thème choisi donne sur tout téléphone ce que montre un téléphone réglé ainsi. */
    @Test fun themes() {
        fun pictures(theme: Look.Theme) = Kind.entries.associateWith { picture(show(Sample.scene(look = Look(theme)), it)) }
        val chosen = pictures(Look.Theme.DARK)
        RuntimeEnvironment.setQualifiers("+night")
        val dark = pictures(Look.Theme.AUTO); val light = pictures(Look.Theme.LIGHT)
        RuntimeEnvironment.setQualifiers("+notnight")
        val usual = pictures(Look.Theme.AUTO)
        for (kind in Kind.entries) {
            assertEquals("$kind sombre", 0, gap(chosen.getValue(kind), dark.getValue(kind)), 3); assertEquals("$kind clair", 0, gap(light.getValue(kind), usual.getValue(kind)), 3)
            assertTrue("$kind", gap(dark.getValue(kind), usual.getValue(kind)) > 100)
        }
    }

    /** Le fond s'efface, pas ce qui est écrit dessus. */
    @Test fun opacity() {
        fun corner(opacity: Int) = Color.alpha(picture(show(Sample.scene(look = Look(opacity = opacity)), Kind.NEXT)).getPixel(500, 12))
        assertEquals(255, corner(100)); assertEquals("moitié", 127, corner(50), 2); assertEquals(0, corner(0))
        assertEquals(255, Color.alpha(Look(opacity = 0).color(context, R.color.muted, false)))
        for (theme in listOf(Look.Theme.LIGHT, Look.Theme.DARK)) for (opacity in listOf(0, 60)) for (kind in Kind.entries)
            save("opacite-${theme.name.lowercase()}-$opacity-${kind.name.lowercase()}", Sample.scene(look = Look(theme, opacity)), kind, wallpaper = true)
    }

    @Test fun light() = gallery("clair")
    @Test @Config(qualifiers = "fr-w411dp-h890dp-night-xxhdpi") fun dark() = gallery("sombre")
    @Test @Config(sdk = [28]) fun old() { save("ancien-android", Sample.scene(), Kind.MONTH) }
}
