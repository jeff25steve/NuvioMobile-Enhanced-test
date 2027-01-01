package com.nuvio.build

private const val MAX_CLASSFILE_UTF8_BYTES = 0xFFFF

/**
 * Encodes a decoded runtime configuration value as one ordinary Java string literal.
 *
 * The generated source is ASCII-only. Java translates Unicode escapes before it
 * recognizes quoted literals, so ASCII delimiters, backslashes and controls must
 * use ordinary Java escapes, not Unicode escapes. Non-ASCII UTF-16 code units
 * are safe to represent by Unicode escapes; supplementary characters are
 * represented by their original surrogate pairs.
 *
 * Malformed UTF-16 is rejected rather than silently altered by a source writer.
 * The exception messages intentionally contain no runtime configuration values.
 */
fun String.toJavaStringLiteral(): String {
    // javac also rejects a string constant with 65,535 UTF-16 code units.
    require(length < MAX_CLASSFILE_UTF8_BYTES) {
        "Runtime configuration string exceeds Java string constant capacity."
    }
    var modifiedUtf8Bytes = 0
    var index = 0
    while (index < length) {
        val character = this[index]
        when {
            character.isHighSurrogate() -> {
                require(index + 1 < length && this[index + 1].isLowSurrogate()) {
                    "Runtime configuration string contains malformed UTF-16."
                }
                // Modified UTF-8 encodes each surrogate separately.
                modifiedUtf8Bytes += 6
                index += 2
            }
            character.isLowSurrogate() -> throw IllegalArgumentException(
                "Runtime configuration string contains malformed UTF-16."
            )
            else -> {
                modifiedUtf8Bytes += when (character.code) {
                    0 -> 2
                    in 1..0x7F -> 1
                    in 0x80..0x7FF -> 2
                    else -> 3
                }
                index++
            }
        }
        require(modifiedUtf8Bytes <= MAX_CLASSFILE_UTF8_BYTES) {
            "Runtime configuration string exceeds Java string constant capacity."
        }
    }

    return buildString(length + 2) {
        append('"')
        for (character in this@toJavaStringLiteral) {
            when {
                character == '"' -> append("\\\"")
                character == '\\' -> append("\\\\")
                character.code < 0x20 || character.code == 0x7F -> {
                    // Exactly three octal digits: a following decimal digit
                    // cannot become part of this escape.
                    append('\\')
                    append(('0'.code + (character.code shr 6)).toChar())
                    append(('0'.code + ((character.code shr 3) and 7)).toChar())
                    append(('0'.code + (character.code and 7)).toChar())
                }
                character.code <= 0x7E -> append(character)
                else -> {
                    append("\\u")
                    // Append four ASCII hex digits without locale-sensitive
                    // formatting or a second interpretation of the value.
                    val hex = "0123456789ABCDEF"
                    for (shift in 12 downTo 0 step 4) {
                        append(hex[(character.code shr shift) and 0xF])
                    }
                }
            }
        }
        append('"')
    }
}
