package dev.stackward.ui.dashboard

import dev.stackward.onboarding.ServerProfile

/** SSH-style labels for lists and titles (`user@hostname`). */
object HostLabels {

    /**
     * `username@hostname` using the best available name (reported hostname or connection host).
     * Raw IPs are omitted from the title when any non-IP name exists; if only IPs are known, shows
     * [ServerProfile.username] alone.
     */
    fun sshCli(profile: ServerProfile, remoteHostname: String?): String {
        val name = displayHostname(profile.host, remoteHostname)
        return if (name != null) "${profile.username}@$name" else profile.username
    }

    /**
     * Second line under [sshCli]: where SSH actually connects (IP/DNS[:port]), when that is not
     * already the name in the title.
     */
    fun connectionEndpoint(profile: ServerProfile, remoteHostname: String?): String? {
        val hostPart = profile.host.trim()
        if (hostPart.isEmpty()) return null
        val endpoint = if (profile.port != 22) "$hostPart:${profile.port}" else hostPart
        val display = displayHostname(profile.host, remoteHostname)
        if (display == null) return endpoint
        if (hostMatches(hostPart, display) || hostMatches(endpoint, display)) {
            return if (profile.port != 22) endpoint else null
        }
        val connIp = ipv4Literal(hostPart) ?: embeddedIpv4Suffix(hostPart)?.second
        val remoteIp = remoteHostname?.let { ipv4Literal(it) ?: embeddedIpv4Suffix(it)?.second }
        if (connIp != null && remoteIp != null && connIp == remoteIp) {
            return if (profile.port != 22) "$connIp:${profile.port}" else connIp
        }
        return endpoint
    }

    internal fun displayHostname(connectionHost: String, remoteHostname: String?): String? {
        val remote = remoteHostname?.trim()?.takeIf { it.isNotEmpty() }
        val conn = connectionHost.trim().substringBefore(':')
        val ordered = listOfNotNull(remote, conn.takeIf { it.isNotEmpty() })
        for (raw in ordered) {
            friendlyLabel(raw)?.let { return it }
        }
        return null
    }

    /** Short name for UI, or null if [raw] is only an IP address. */
    internal fun friendlyLabel(raw: String): String? {
        val host = raw.trim().substringBefore(':')
        if (host.isEmpty()) return null
        ipv4Literal(host)?.let { return null }
        embeddedIpv4Suffix(host)?.first?.takeIf { it.isNotEmpty() }?.let { return it }
        return host
    }

    /**
     * Hostnames like `ollama.192.168.8.101` from broken `hostname -f` / hosts files:
     * returns short label and trailing IPv4.
     */
    internal fun embeddedIpv4Suffix(host: String): Pair<String, String>? {
        val parts = host.split('.')
        if (parts.size < 5) return null
        val last4 = parts.takeLast(4)
        if (last4.any { it.toIntOrNull() == null || it.toInt() !in 0..255 }) return null
        val shortName = parts.dropLast(4).joinToString(".")
        if (shortName.isEmpty()) return null
        return shortName to last4.joinToString(".")
    }

    private fun hostMatches(connectionHost: String, displayName: String): Boolean {
        val conn = connectionHost.trim().substringBefore(':')
        val disp = displayName.trim()
        if (conn.equals(disp, ignoreCase = true)) return true
        if (friendlyLabel(conn)?.equals(disp, ignoreCase = true) == true) return true
        val connShort = conn.substringBefore('.')
        val dispShort = disp.substringBefore('.')
        return connShort.equals(disp, ignoreCase = true) || dispShort.equals(conn, ignoreCase = true)
    }

    private fun ipv4Literal(host: String): String? {
        val h = host.trim().substringBefore(':')
        return h.takeIf { isIpLiteral(h) }
    }

    private fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true // IPv6 or host:port
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { it.toIntOrNull() in 0..255 }
    }
}