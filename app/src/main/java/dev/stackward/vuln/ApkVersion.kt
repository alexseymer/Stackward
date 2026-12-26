package dev.stackward.vuln

/**
 * Alpine apk-tools version comparison.
 *
 * Format: `digit{.digit}...{letter}{_suf{#}}...{~hash}{-r#}`.
 * Suffix order: `_alpha` < `_beta` < `_pre` < `_rc` < (none) < `_cvs` < `_svn`
 * < `_git` < `_hg` < `_p`. Invalid input never throws; it falls back to
 * [String.compareTo].
 */
object ApkVersion {

    fun compare(a: String, b: String): Int {
        return try {
            val ta = tokenize(a) ?: return a.compareTo(b).sign()
            val tb = tokenize(b) ?: return a.compareTo(b).sign()
            compareTokens(ta, tb)
        } catch (_: Exception) {
            a.compareTo(b).sign()
        }
    }

    private enum class Kind {
        INITIAL_DIGIT,
        DIGIT,
        LETTER,
        SUFFIX,
        SUFFIX_NO,
        COMMIT_HASH,
        REVISION_NO,
        END,
    }

    private data class Token(
        val kind: Kind,
        val text: String = "",
        val suffix: Int = SUFFIX_NONE,
    )

    private const val SUFFIX_INVALID = 0
    private const val SUFFIX_ALPHA = 1
    private const val SUFFIX_BETA = 2
    private const val SUFFIX_PRE = 3
    private const val SUFFIX_RC = 4
    private const val SUFFIX_NONE = 5
    private const val SUFFIX_CVS = 6
    private const val SUFFIX_SVN = 7
    private const val SUFFIX_GIT = 8
    private const val SUFFIX_HG = 9
    private const val SUFFIX_P = 10

    private fun suffixValue(name: String): Int = when (name) {
        "alpha" -> SUFFIX_ALPHA
        "beta" -> SUFFIX_BETA
        "pre" -> SUFFIX_PRE
        "rc" -> SUFFIX_RC
        "cvs" -> SUFFIX_CVS
        "svn" -> SUFFIX_SVN
        "git" -> SUFFIX_GIT
        "hg" -> SUFFIX_HG
        "p" -> SUFFIX_P
        else -> SUFFIX_INVALID
    }

    private fun tokenize(version: String): List<Token>? {
        if (version.isEmpty()) return null
        val tokens = ArrayList<Token>()
        var i = 0
        val first = takeDigits(version, i) ?: return null
        tokens += Token(Kind.INITIAL_DIGIT, first)
        i += first.length
        var prev = Kind.INITIAL_DIGIT

        while (i < version.length) {
            val c = version[i]
            when {
                c in 'a'..'z' -> {
                    if (prev > Kind.DIGIT) return null
                    tokens += Token(Kind.LETTER, c.toString())
                    i++
                    prev = Kind.LETTER
                }
                c == '.' || c in '0'..'9' -> {
                    if (c == '.') {
                        if (prev > Kind.DIGIT) return null
                        i++
                    }
                    val nextKind = when (prev) {
                        Kind.INITIAL_DIGIT, Kind.DIGIT -> Kind.DIGIT
                        Kind.SUFFIX -> Kind.SUFFIX_NO
                        else -> return null
                    }
                    val digits = takeDigits(version, i) ?: return null
                    tokens += Token(nextKind, digits)
                    i += digits.length
                    prev = nextKind
                }
                c == '_' -> {
                    if (prev > Kind.SUFFIX_NO) return null
                    i++
                    val start = i
                    while (i < version.length && version[i] in 'a'..'z') i++
                    val name = version.substring(start, i)
                    val suffix = suffixValue(name)
                    if (suffix == SUFFIX_INVALID) return null
                    tokens += Token(Kind.SUFFIX, name, suffix)
                    prev = Kind.SUFFIX
                }
                c == '~' -> {
                    if (prev >= Kind.COMMIT_HASH) return null
                    i++
                    val start = i
                    while (i < version.length && isHex(version[i])) i++
                    if (i == start) return null
                    tokens += Token(Kind.COMMIT_HASH, version.substring(start, i))
                    prev = Kind.COMMIT_HASH
                }
                c == '-' -> {
                    if (prev >= Kind.REVISION_NO) return null
                    if (i + 1 >= version.length || version[i + 1] != 'r') return null
                    i += 2
                    val digits = takeDigits(version, i) ?: return null
                    tokens += Token(Kind.REVISION_NO, digits)
                    i += digits.length
                    prev = Kind.REVISION_NO
                }
                else -> return null
            }
        }
        tokens += Token(Kind.END)
        return tokens
    }

    private fun takeDigits(s: String, start: Int): String? {
        var i = start
        while (i < s.length && s[i] in '0'..'9') i++
        if (i == start) return null
        return s.substring(start, i)
    }

    private fun isHex(c: Char): Boolean =
        c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    private fun compareTokens(a: List<Token>, b: List<Token>): Int {
        val n = minOf(a.size, b.size)
        var i = 0
        while (i < n) {
            val ta = a[i]
            val tb = b[i]
            if (ta.kind != tb.kind || ta.kind == Kind.END) break
            val r = tokenCmp(ta, tb)
            if (r != 0) return r
            i++
        }
        val ta = a[i]
        val tb = b[i]
        if (ta.kind == tb.kind) return 0
        if (ta.kind == Kind.SUFFIX && ta.suffix < SUFFIX_NONE) return -1
        if (tb.kind == Kind.SUFFIX && tb.suffix < SUFFIX_NONE) return 1
        if (ta.kind > tb.kind) return -1
        if (tb.kind > ta.kind) return 1
        return 0
    }

    private fun tokenCmp(a: Token, b: Token): Int = when (a.kind) {
        Kind.DIGIT -> {
            if (a.text.startsWith('0') || b.text.startsWith('0')) {
                a.text.compareTo(b.text).sign()
            } else {
                compareNumeric(a.text, b.text)
            }
        }
        Kind.INITIAL_DIGIT, Kind.SUFFIX_NO, Kind.REVISION_NO -> compareNumeric(a.text, b.text)
        Kind.LETTER -> (a.text[0].code - b.text[0].code).sign()
        Kind.SUFFIX -> (a.suffix - b.suffix).sign()
        Kind.COMMIT_HASH -> a.text.compareTo(b.text).sign()
        Kind.END -> 0
    }

    private fun compareNumeric(a: String, b: String): Int {
        val as_ = a.trimStart('0').ifEmpty { "0" }
        val bs = b.trimStart('0').ifEmpty { "0" }
        if (as_.length != bs.length) return (as_.length - bs.length).sign()
        return as_.compareTo(bs).sign()
    }
}
