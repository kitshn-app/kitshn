package de.kitshn.util

import co.touchlab.kermit.Logger
import nl.jacobras.humanreadable.HumanReadable
import kotlin.math.floor
import kotlin.math.round

//source code from androidX
fun String.toColorInt(): Int {
    if(this[0] == '#') {
        var color = substring(1).toLong(16)
        if(length == 7) {
            color = color or 0x00000000ff000000L
        } else if(length != 9) {
            throw IllegalArgumentException("Unknown color")
        }
        return color.toInt()
    }
    throw IllegalArgumentException("Unknown color")
}

fun formatDecimalToFraction(decimal: Double): String {
    return if(decimal == 0.0) ""
    else if(decimal <= 0.16) "⅛"
    else if(decimal <= 0.23) "⅕"
    else if(decimal <= 0.29) "¼"
    else if(decimal <= 0.35) "⅓"
    else if(decimal <= 0.39) "⅜"
    else if(decimal <= 0.45) "⅖"
    else if(decimal <= 0.55) "½"
    else if(decimal <= 0.61) "⅗"
    else if(decimal <= 0.65) "⅝"
    else if(decimal <= 0.71) "⅔"
    else if(decimal <= 0.78) "¾"
    else if(decimal <= 0.84) "⅘"
    else "⅞"
}

fun Double.roundToPrecision(precision: Double): Double {
    if(precision <= 0.0) return this
    return round(this / precision) * precision
}

fun Double.formatAmount(fractional: Boolean = true): String {
    if(fractional) {
        val int = floor(this).toInt()
        val decimal = this - int

        val value = if(int == 0) "" else "$int "
        return "$value${formatDecimalToFraction(decimal)}"
    } else {
        try {
            return HumanReadable.number(this, 2).run {
                if(endsWith("00")) {
                    substring(0, length - 3)
                } else if(endsWith("0")) {
                    substring(0, length - 1)
                } else {
                    this
                }
            }
        } catch(e: Exception) {
            Logger.e("Utils.kt", e)
            return this.toString()
        }
    }
}

fun Int.withLeadingZeros(length: Int): String {
    val output = StringBuilder()
    repeat(length - toString().length) { output.append("0") }
    output.append(toString())
    return output.toString()
}

fun Boolean.toTFString(): String {
    return if(this) "true" else "false"
}
