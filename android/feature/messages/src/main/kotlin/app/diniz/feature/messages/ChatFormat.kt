package app.diniz.feature.messages

import app.diniz.core.domain.tr
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Les dates et durées de la messagerie, dans la langue de l'app. */
internal object ChatFormat {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val time: DateTimeFormatter get() = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault())
    private val dayMonth: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())
    private val weekday: DateTimeFormatter get() = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
    private val dayMonthYear: DateTimeFormatter get() = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())

    /** Dans la boîte : « 20:12 » aujourd'hui, « Hier », le jour de la semaine, puis « 12 nov. » (« 12 nov. 2025 » une autre année). */
    fun inboxDate(instant: Instant): String {
        val date = instant.atZone(zone)
        val today = LocalDate.now(zone)
        val days = ChronoUnit.DAYS.between(date.toLocalDate(), today)
        return when {
            days == 0L -> date.format(time)
            days == 1L -> tr("Hier")
            days < 7 -> date.format(weekday)
            // Une autre année : elle s'écrit (comme l'iPhone).
            date.year == today.year -> date.format(dayMonth)
            else -> date.format(dayMonthYear)
        }
    }

    /** Entre deux moments d'une conversation : « Aujourd'hui · 19:32 », « Hier · 08:10 », « 12 nov. · 18:00 ». */
    fun separator(instant: Instant): String {
        val date = instant.atZone(zone)
        val at = date.format(time)
        return when (ChronoUnit.DAYS.between(date.toLocalDate(), LocalDate.now(zone))) {
            0L -> tr("Aujourd'hui · %1\$s", at)
            1L -> tr("Hier · %1\$s", at)
            else -> "${date.format(dayMonth)} · $at"
        }
    }

    /** Un nouveau repère de temps quand plus d'une heure sépare deux messages. */
    fun needsSeparator(message: Instant, previous: Instant?): Boolean =
        previous == null || Duration.between(previous, message).toMinutes() > 60

    fun clock(instant: Instant): String = instant.atZone(zone).format(time)

    /** Ce qui reste pour supprimer sans trace : « encore 2 j 23 h », « encore 40 min ». */
    fun remaining(until: Instant): String {
        val seconds = Duration.between(Instant.now(), until).seconds.coerceAtLeast(0)
        val left = when {
            seconds >= 86_400 -> tr("%1\$d j %2\$d h", seconds / 86_400, (seconds % 86_400) / 3_600)
            seconds >= 3_600 -> tr("%1\$d h", seconds / 3_600)
            else -> tr("%1\$d min", seconds / 60)
        }
        return tr("encore %1\$s", left)
    }
}
