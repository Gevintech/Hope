package com.xscanner.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xscanner.app.data.Doc
import com.xscanner.app.pdf.Filter
import com.xscanner.app.pdf.PageSize
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** An option with a name and a short explanation, as listed in Settings. */
interface Option { val label: String; val detail: String }

enum class Theme(override val label: String, override val detail: String) : Option {
    LIGHT("Light", "White background, day and night"),
    DARK("Dark", "Easier on the eyes in low light"),
    SYSTEM("Same as phone", "Follows your phone's dark mode"),
}

enum class ScanColor(override val label: String, override val detail: String, val filter: Filter?) : Option {
    AS_SCANNED("As scanned", "Keeps what you chose while scanning", null),
    MAGIC(Filter.MAGIC.label, "Bright paper, strong colors", Filter.MAGIC),
    GRAY(Filter.GRAY.label, "Soft tones, no color", Filter.GRAY),
    BW(Filter.BW.label, "Crisp text, smallest look", Filter.BW),
}

/** [maxSide] is null when pictures are kept as they are. */
enum class Quality(override val label: String, override val detail: String, val maxSide: Int?, val jpeg: Int) : Option {
    BEST("Best", "Full detail, larger files", null, 92),
    STANDARD("Standard", "Clear on screen and in print", 2200, 80),
    SMALL("Small", "Good for email and uploads", 1400, 62),
}

enum class NameStyle(override val label: String, private val pattern: String, private val dateFirst: Boolean = false) : Option {
    DATE_TIME("Type, date and time", "d MMM yyyy HH.mm"),
    DATE("Type and date", "d MMM yyyy"),
    DATE_FIRST("Date first", "yyyy-MM-dd", dateFirst = true);

    override val detail get() = name("Scan")

    fun name(type: String, now: Date = Date()): String {
        val date = SimpleDateFormat(pattern, if (dateFirst) Locale.US else Locale.getDefault()).format(now)
        return if (dateFirst) "$date $type" else "$type $date"
    }
}

enum class Sort(override val label: String, val by: Comparator<Doc>) : Option {
    NEWEST("Newest first", compareByDescending { it.modified }),
    OLDEST("Oldest first", compareBy { it.modified }),
    NAME("Name", compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }),
    SIZE("Largest first", compareByDescending { it.size });

    override val detail get() = ""
}

/** The user's choices. Each is saved as soon as it changes and redraws whatever reads it. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var theme by choice("theme", Theme.LIGHT)
    /** Whether to offer a digital copy as soon as a scan is saved. */
    var offerDigital by switch("offerDigital", true)
    /** The camera button lists the kinds of scan instead of starting a document. */
    var scanMenu by switch("scanMenu", true)
    var scanColor by choice("scanColor", ScanColor.AS_SCANNED)
    var quality by choice("quality", Quality.BEST)
    var pageSize by choice("paper", PageSize.entries.getOrElse(prefs.getInt("pageSize", 0)) { PageSize.AUTO }) // "pageSize" is how 1.1 stored it.
    var nameStyle by choice("nameStyle", NameStyle.DATE_TIME)
    var sort by choice("sort", Sort.NEWEST)
    var appLock by switch("appLock", false)
    var hideScreen by switch("hideScreen", false)

    /** How often the app was opened, and whether it has offered the free trial by itself. */
    var starts: Int
        get() = prefs.getInt("starts", 0)
        set(v) = prefs.edit().putInt("starts", v).apply()
    var trialShown by switch("trialShown", false)

    private inline fun <reified T : Enum<T>> choice(key: String, default: T) =
        Stored(enumValues<T>().find { it.name == prefs.getString(key, null) } ?: default) { prefs.edit().putString(key, it.name).apply() }

    private fun switch(key: String, default: Boolean) = Stored(prefs.getBoolean(key, default)) { prefs.edit().putBoolean(key, it).apply() }

    private class Stored<T>(start: T, private val save: (T) -> Unit) : ReadWriteProperty<Any?, T> {
        private var state by mutableStateOf(start)
        override fun getValue(thisRef: Any?, property: KProperty<*>) = state
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { state = value; save(value) }
    }
}
