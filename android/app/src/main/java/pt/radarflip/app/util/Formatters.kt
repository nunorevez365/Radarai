// /android/app/src/main/java/pt/radarflip/app/util/Formatters.kt
package pt.radarflip.app.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private val ptLocale = Locale("pt", "PT")

    fun eur(value: Double?): String {
        if (value == null) return "N/D"
        return String.format(ptLocale, "%.2f€", value)
    }

    fun percent(value: Double): String {
        return String.format(ptLocale, "%.1f%%", value)
    }

    fun ratio(value: Double?): String {
        if (value == null) return "N/D"
        return String.format(ptLocale, "%.2fx", value)
    }

    fun shortDate(millis: Long?): String {
        if (millis == null || millis <= 0L) return "—"
        return SimpleDateFormat("dd/MM/yyyy", ptLocale).format(Date(millis))
    }

    fun originLabel(origin: String): String = when (origin.uppercase()) {
        "UE" -> "UE · Zero Alfândega"
        "PT_LOCAL" -> "Loja PT"
        "CHINA_IOSS" -> "China · IOSS (<150€)"
        else -> origin
    }

    fun saturationLabel(level: String): String = when (level.uppercase()) {
        "LOW" -> "Baixa"
        "MEDIUM" -> "Média"
        "HIGH" -> "Alta"
        else -> level
    }

    fun categoryLabel(category: String): String = when (category.uppercase()) {
        "TECH" -> "Tecnologia"
        "AUTO" -> "Auto"
        "TOOLS" -> "Ferramentas"
        "HOME" -> "Casa"
        else -> "Outros"
    }
}
