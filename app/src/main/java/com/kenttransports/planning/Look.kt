package com.kenttransports.planning

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils

/** Apparence d'un widget : son thème et l'opacité de son fond, de 0 à 100. */
data class Look(val theme: Theme = Theme.AUTO, val opacity: Int = 100) {
    enum class Theme(val label: Int) { AUTO(R.string.theme_auto), LIGHT(R.string.theme_light), DARK(R.string.theme_dark) }

    /** Rien de réglé : les couleurs des ressources suffisent, et suivent seules le thème du téléphone. */
    val plain get() = theme == Theme.AUTO && opacity == 100
    private val colors = HashMap<Pair<Int, Boolean>, Int>()

    fun night(context: Context) = when (theme) {
        Theme.LIGHT -> false
        Theme.DARK -> true
        Theme.AUTO -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }

    /** Plus le fond s'efface, plus les couleurs se rapprochent du texte : elles restent lisibles sur une photo. */
    fun color(context: Context, id: Int, night: Boolean): Int = colors.getOrPut(id to night) {
        val themed = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        })
        val closer = when (id) { R.color.muted -> .75f; R.color.faint -> .6f; R.color.warn_text -> .5f; R.color.accent, R.color.line -> .35f; else -> 0f }
        ColorUtils.blendARGB(themed.getColor(id), themed.getColor(R.color.text), closer * (100 - opacity) / 100)
    }

    /** Une partie de widget aux couleurs voulues. */
    fun views(context: Context, layout: Int) = RemoteViews(context.packageName, layout).also { views ->
        if (plain) return@also
        val colors = COLORS[layout].orEmpty()
        for ((view, color) in colors) tint(context, views, view, color)
        if (R.id.back in colors) views.setInt(R.id.back, "setImageAlpha", opacity * 255 / 100)
    }

    /** Android 12 et plus : les deux couleurs, le téléphone choisit. */
    fun tint(context: Context, views: RemoteViews, view: Int, color: Int) {
        val method = if (view in IMAGES) "setColorFilter" else "setTextColor"
        if (theme == Theme.AUTO && Build.VERSION.SDK_INT >= 31) views.setColorInt(view, method, color(context, color, false), color(context, color, true))
        else views.setInt(view, method, color(context, color, night(context)))
    }

    private companion object {
        val IMAGES = setOf(R.id.back, R.id.prev, R.id.next, R.id.refresh, R.id.icon, R.id.plane, R.id.loupe)

        /** Couleur de chaque texte et de chaque icône, comme dans les fichiers layout/. Les boutons et leurs fonds conviennent aux deux thèmes. */
        val COLORS = mapOf(
            R.layout.widget_grid to mapOf(R.id.back to R.color.card, R.id.title to R.color.text, R.id.prev to R.color.text, R.id.next to R.color.text, R.id.refresh to R.color.muted),
            R.layout.widget_list to mapOf(R.id.back to R.color.card, R.id.title to R.color.text, R.id.refresh to R.color.muted, R.id.empty to R.color.muted),
            R.layout.widget_next to mapOf(R.id.back to R.color.card, R.id.kicker to R.color.accent, R.id.time to R.color.text, R.id.name to R.color.text,
                R.id.line1 to R.color.muted, R.id.line2 to R.color.text, R.id.line3 to R.color.text),
            R.layout.widget_search to mapOf(R.id.back to R.color.card, R.id.plane to R.color.text, R.id.hint to R.color.muted, R.id.loupe to R.color.muted,
                R.id.b1 to R.color.text, R.id.b2 to R.color.text, R.id.b3 to R.color.text, R.id.b4 to R.color.text),
            R.layout.widget_shortcuts to mapOf(R.id.back to R.color.card),
            R.layout.widget_message to mapOf(R.id.back to R.color.card, R.id.message to R.color.muted),
            R.layout.shortcut to mapOf(R.id.icon to R.color.text, R.id.label to R.color.text),
            R.layout.item_today to mapOf(R.id.day to R.color.accent),
            R.layout.item_day to mapOf(R.id.day to R.color.muted),
            R.layout.item_mission to mapOf(R.id.start to R.color.text, R.id.end to R.color.muted, R.id.name to R.color.text, R.id.detail to R.color.muted,
                R.id.warning to R.color.warn_text, R.id.flight to R.color.text),
            R.layout.item_flight to mapOf(R.id.flight to R.color.text, R.id.detail to R.color.muted),
            R.layout.item_alert to mapOf(R.id.alert to R.color.warn_text))
    }
}
