package de.kitshn.repo

internal fun validatedDefinitionName(name: String): String {
    val trimmed = name.trim()
    var codePoints = 0
    var i = 0
    while (i < trimmed.length) {
        val c = trimmed[i++]
        if (c.isHighSurrogate() && i < trimmed.length && trimmed[i].isLowSurrogate()) i++
        codePoints++
    }
    if (codePoints !in 1..128) throw LocalEditException(LocalEditIssue.INVALID_NAME)
    return trimmed
}

internal fun validatedShoppingAmount(amount: Double?): Double {
    val value = amount ?: return 0.0
    if (!value.isFinite() || kotlin.math.abs(value) >= 1e16) throw LocalEditException(LocalEditIssue.INVALID_AMOUNT)
    // Account for scientific notation in the JSON number sent to Tandoor.
    val parts = value.toString().lowercase().split('e')
    val fraction = parts.first().substringAfter('.', "").trimEnd('0').length
    val exponent = parts.getOrNull(1)?.toInt() ?: 0
    if (fraction - exponent > 16) throw LocalEditException(LocalEditIssue.INVALID_AMOUNT)
    return value
}
