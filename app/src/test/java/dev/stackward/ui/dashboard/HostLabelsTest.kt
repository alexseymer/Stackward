package dev.stackward.ui.dashboard

import dev.stackward.onboarding.HostType
import dev.stackward.onboarding.ServerProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HostLabelsTest {

    private val ipProfile = ServerProfile(
        id = "1",
        host = "192.168.8.100",
        port = 22,
        username = "stackward-agent",
        hostType = HostType.PLAIN_LINUX,
        hostKeyFingerprint = "fp",
    )

    @Test
    fun sshCli_usesRemoteHostnameWhenKnown() {
        assertEquals("stackward-agent@ubuntu", HostLabels.sshCli(ipProfile, "ubuntu"))
    }

    @Test
    fun sshCli_omitsIpUntilHostnameKnown() {
        assertEquals("stackward-agent", HostLabels.sshCli(ipProfile, null))
    }

    @Test
    fun sshCli_usesDnsConnectionHost() {
        val dns = ipProfile.copy(host = "myserver.example.com")
        assertEquals("stackward-agent@myserver.example.com", HostLabels.sshCli(dns, null))
    }

    @Test
    fun sshCli_prefersConnectionNameWhenRemoteIsIp() {
        val named = ipProfile.copy(host = "ollama")
        assertEquals("root@ollama", HostLabels.sshCli(named.copy(username = "root"), "192.168.1.50"))
    }

    @Test
    fun displayHostname_prefersNonIpOverReportedIp() {
        assertEquals("ollama", HostLabels.displayHostname("ollama", "192.168.1.50"))
    }

    @Test
    fun displayHostname_nullWhenOnlyIps() {
        assertNull(HostLabels.displayHostname("192.168.1.50", "192.168.1.51"))
    }

    @Test
    fun connectionEndpoint_showsIpBelowHostname() {
        val named = ipProfile.copy(host = "192.168.8.100", username = "root")
        assertEquals("192.168.8.100", HostLabels.connectionEndpoint(named, "ollama"))
    }

    @Test
    fun connectionEndpoint_nullWhenSameAsTitle() {
        val named = ipProfile.copy(host = "ollama")
        assertNull(HostLabels.connectionEndpoint(named, "ollama"))
    }

    @Test
    fun connectionEndpoint_whenTitleIsUsernameOnly() {
        assertEquals("192.168.8.100", HostLabels.connectionEndpoint(ipProfile, null))
    }

    @Test
    fun friendlyLabel_splitsHostnameWithEmbeddedIp() {
        assertEquals("ollama", HostLabels.friendlyLabel("ollama.192.168.8.101"))
    }

    @Test
    fun sshCli_usesShortNameWhenRemoteHostnameContainsIp() {
        val profile = ipProfile.copy(host = "192.168.8.101", username = "root")
        assertEquals("root@ollama", HostLabels.sshCli(profile, "ollama.192.168.8.101"))
        assertEquals("192.168.8.101", HostLabels.connectionEndpoint(profile, "ollama.192.168.8.101"))
    }
}