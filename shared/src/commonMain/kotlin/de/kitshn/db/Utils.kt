package de.kitshn.db

import doist.x.normalize.Form
import doist.x.normalize.normalize

private val DIACRITICS_REGEX = Regex("[\\u0300-\\u036F]")

fun String.toNormString(): String {
    return this.lowercase().trim().normalize(Form.NFKD).replace(DIACRITICS_REGEX, "")
}