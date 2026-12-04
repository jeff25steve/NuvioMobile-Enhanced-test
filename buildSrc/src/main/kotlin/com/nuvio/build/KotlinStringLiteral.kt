package com.nuvio.build

/**
 * Encodes an arbitrary runtime value as a valid regular Kotlin string literal.
 *
 * Runtime configuration is generated into source files, so values must never be interpolated
 * directly between Kotlin quotes: quotes, backslashes, '$', and control characters otherwise
 * change the generated program or make it fail compilation.
 */
internal fun String.toKotlinStringLiteral(): String = buildString(length + 2) {
    append('"')
    for (character in this@toKotlinStringLiteral) {
        when (character) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '$' -> append("\\$")
            '\t' -> append("\\t")
            '\b' -> append("\\b")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> {
                if (character.code < 0x20 || character.code == 0x7f) {
                    append("\\u")
                    append(character.code.toString(16).uppercase().padStart(4, '0'))
                } else {
                    append(character)
                }
            }
        }
    }
    append('"')
}
