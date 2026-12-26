package dev.stackward.security

/**
 * Shell commands that edit the connected user's OWN `~/.ssh/authorized_keys`. The agent user owns
 * that file, so none of this needs root or sudo (PRD invariant 4). All values are single-quoted,
 * so a hostile key line or marker cannot break out of its argument.
 */
object AuthorizedKeysCommands {

    private const val FILE = "~/.ssh/authorized_keys"

    /** Appends [publicKeyLine] unless it is already present. Prints `key pushed` / `key already present`. */
    fun pushKey(publicKeyLine: String): String {
        require(publicKeyLine.isNotBlank() && publicKeyLine.none { it == '\n' || it == '\r' }) {
            "Public key must be one non-blank line"
        }
        val key = quote(publicKeyLine)
        return "umask 077 && mkdir -p ~/.ssh && chmod 700 ~/.ssh && touch $FILE && chmod 600 $FILE && " +
            "{ if grep -qF -- $key $FILE; then echo key already present; " +
            "else printf '%s\\n' $key >> $FILE && echo key pushed; fi; }"
    }

    /** Removes every line containing [marker] (the base64 key body). Prints `key revoked`. */
    fun revokeKey(marker: String): String {
        require(marker.isNotBlank()) { "Revoke marker must not be blank" }
        return revokeKeys(listOf(marker))
    }

    /**
     * Removes every line containing any of [markers]. Prints `key revoked`.
     * Tolerates a missing file; never empties or replaces the file wholesale. grep exits 1 when every line
     * matched (all removed, fine) and 2 on an error (unreadable file, disk full): then the half-written copy is
     * discarded, the file stays as it was and the command fails, so a key that must stay is never lost.
     */
    fun revokeKeys(markers: List<String>): String {
        require(markers.isNotEmpty()) { "Revoke markers must not be empty" }
        // grep -F splits a pattern at a newline, and an empty pattern matches every line.
        require(markers.none { it.isBlank() || '\n' in it || '\r' in it }) { "Revoke marker must be one non-blank line" }
        val patterns = markers.joinToString(" ") { marker -> "-e ${quote(marker)}" }
        return "umask 077 && if [ -f $FILE ]; then " +
            "grep -vF $patterns $FILE > $FILE.tmp; rc=\$?; " +
            "if [ \$rc -le 1 ] && mv $FILE.tmp $FILE && chmod 600 $FILE; then :; " +
            "else rm -f $FILE.tmp; echo 'key revoke failed' >&2; exit 1; fi; fi; echo key revoked"
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"
}
