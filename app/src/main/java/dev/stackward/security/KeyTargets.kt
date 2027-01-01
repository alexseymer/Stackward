package dev.stackward.security

import dev.stackward.onboarding.ServerProfile

data class KeyTarget(
    val host: String, val port: Int, val username: String, val hostKeyFingerprint: String?,
    val jumpHost: String? = null, val jumpHostPort: Int = 22, val jumpHostKeyFingerprint: String? = null,
    val isJumpHost: Boolean = false,
) { val label: String get() = "$username@$host:$port" }

object KeyTargets {
    /** Every jump host and every host, each (host, port, username) once. Jump hosts first (in first-seen order), then hosts. */
    fun from(profiles: List<ServerProfile>): List<KeyTarget> {
        val seen = LinkedHashSet<Triple<String, Int, String>>()
        val jumps = mutableListOf<KeyTarget>()
        val hosts = mutableListOf<KeyTarget>()

        for (profile in profiles) {
            val jump = profile.jumpHost?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val key = Triple(jump, profile.jumpHostPort, profile.username)
            if (seen.add(key)) {
                jumps += KeyTarget(
                    host = jump,
                    port = profile.jumpHostPort,
                    username = profile.username,
                    hostKeyFingerprint = profile.jumpHostKeyFingerprint,
                    isJumpHost = true,
                )
            }
        }

        for (profile in profiles) {
            val key = Triple(profile.host, profile.port, profile.username)
            if (seen.add(key)) {
                hosts += KeyTarget(
                    host = profile.host,
                    port = profile.port,
                    username = profile.username,
                    hostKeyFingerprint = profile.hostKeyFingerprint,
                    jumpHost = profile.jumpHost,
                    jumpHostPort = profile.jumpHostPort,
                    jumpHostKeyFingerprint = profile.jumpHostKeyFingerprint,
                    isJumpHost = false,
                )
            }
        }

        return jumps + hosts
    }
}
