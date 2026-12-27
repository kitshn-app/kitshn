package de.kitshn.util

/*
 * Converts internationalized domain names (IDN, e.g. `küche.example`) to their ASCII form
 * (`xn--kche-0ra.example`), so self-hosted Tandoor instances on such domains work on every
 * platform without the user typing punycode by hand.
 *
 * Covers what a user realistically types as a server address: NFC normalization,
 * lowercasing and punycode (RFC 3492). The full UTS #46 mapping tables are left out on purpose.
 * `ß` is kept as is (IDNA2008), not mapped to `ss`.
 */

private const val BASE = 36
private const val TMIN = 1
private const val TMAX = 26
private const val SKEW = 38
private const val DAMP = 700
private const val INITIAL_BIAS = 72
private const val INITIAL_N = 128

private const val ACE_PREFIX = "xn--"

// IDNA treats these as label separators too
private val LABEL_SEPARATORS = charArrayOf('.', '。', '．', '｡')

/**
 * Converts the host of [this] URL to its ASCII form, leaving scheme, user info,
 * port, path, query and fragment untouched. URLs with an ASCII host are returned unchanged.
 */
fun String.idnUrlToAscii(): String {
    val authorityStart = indexOf("://").let { if(it == -1) 0 else it + 3 }
    val authorityEnd = indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
        .let { if(it == -1) length else it }

    val authority = substring(authorityStart, authorityEnd)
    val hostStart = authority.lastIndexOf('@') + 1
    // cutting at the first ':' would break IPv6 literals ([::1]), but those are ASCII and returned below
    val hostEnd = authority.indexOf(':', hostStart).let { if(it == -1) authority.length else it }

    val host = authority.substring(hostStart, hostEnd)
    if(host.all { it.code < 0x80 }) return this

    return substring(0, authorityStart + hostStart) +
            host.idnHostToAscii() +
            substring(authorityStart + hostEnd)
}

/**
 * Converts an internationalized host name to its ASCII form, e.g. `küche.example` → `xn--kche-0ra.example`.
 * Labels that are already ASCII are returned unchanged.
 */
fun String.idnHostToAscii(): String = split(*LABEL_SEPARATORS).joinToString(".") { label ->
    if(label.all { it.code < 0x80 }) {
        label
    } else {
        ACE_PREFIX + punycodeEncode(label.normalizeNfc().lowercase())
    }
}

/** Encodes [input] with punycode (RFC 3492), without the `xn--` prefix. */
internal fun punycodeEncode(input: String): String {
    val codePoints = input.toCodePoints()
    val output = StringBuilder()

    codePoints.filter { it < INITIAL_N }.forEach { output.append(it.toChar()) }
    val basicCount = output.length
    if(basicCount > 0) output.append('-')

    var n = INITIAL_N
    var delta = 0
    var bias = INITIAL_BIAS
    var handled = basicCount

    while(handled < codePoints.size) {
        val m = codePoints.filter { it >= n }.min()
        delta += (m - n) * (handled + 1)
        n = m

        for(c in codePoints) {
            if(c < n) delta++
            if(c != n) continue

            var q = delta
            var k = BASE
            while(true) {
                val t = when {
                    k <= bias -> TMIN
                    k >= bias + TMAX -> TMAX
                    else -> k - bias
                }
                if(q < t) break

                output.append(punycodeDigit(t + (q - t) % (BASE - t)))
                q = (q - t) / (BASE - t)
                k += BASE
            }

            output.append(punycodeDigit(q))
            bias = punycodeAdapt(delta, handled + 1, handled == basicCount)
            delta = 0
            handled++
        }

        delta++
        n++
    }

    return output.toString()
}

private fun punycodeDigit(digit: Int): Char =
    if(digit < 26) 'a' + digit else '0' + (digit - 26)

private fun punycodeAdapt(delta: Int, numPoints: Int, firstTime: Boolean): Int {
    var d = if(firstTime) delta / DAMP else delta / 2
    d += d / numPoints

    var k = 0
    while(d > ((BASE - TMIN) * TMAX) / 2) {
        d /= BASE - TMIN
        k += BASE
    }

    return k + (BASE - TMIN + 1) * d / (d + SKEW)
}

private fun String.toCodePoints(): List<Int> {
    val result = ArrayList<Int>(length)
    var i = 0
    while(i < length) {
        val c = this[i]
        if(c.isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) {
            result.add(((c.code - 0xD800) shl 10) + (this[i + 1].code - 0xDC00) + 0x10000)
            i += 2
        } else {
            result.add(c.code)
            i++
        }
    }
    return result
}
