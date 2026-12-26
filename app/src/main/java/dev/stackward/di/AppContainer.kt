package dev.stackward.di

import android.content.Context
import dev.stackward.check.CheckResultStore
import dev.stackward.check.IgnoredServicesRepository
import dev.stackward.check.CheckScriptBundle
import dev.stackward.check.CheckScriptRunner
import dev.stackward.connection.ConnectionHealthRepository
import dev.stackward.connection.HostKeyPinStore
import dev.stackward.connection.SshConnectionManager
import dev.stackward.crypto.AgentKeyManager
import dev.stackward.onboarding.OnboardingFlow
import dev.stackward.onboarding.ServerProfileRepository
import dev.stackward.permissions.AuditLogRepository
import dev.stackward.security.AppUnlock
import dev.stackward.security.KeyRotationService
import dev.stackward.security.PanicRevokeService
import dev.stackward.security.SecuritySettingsRepository
import dev.stackward.vuln.FeedSyncAdapter
import dev.stackward.vuln.HostDirectory
import dev.stackward.vuln.ScanAdapter
import dev.stackward.vuln.VulnService
import dev.stackward.vuln.feed.FeedSync
import dev.stackward.vuln.feed.HttpsFetcher
import dev.stackward.vuln.feed.SqliteFeedStore
import dev.stackward.vuln.inventory.InventoryRunner
import dev.stackward.vuln.inventory.InventoryScriptBundle
import dev.stackward.vuln.scan.VulnScanner
import dev.stackward.vuln.store.KeystoreBlobCipher
import dev.stackward.vuln.store.VulnStore
import java.io.File

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val keyManager = AgentKeyManager(appContext)
    val securitySettings = SecuritySettingsRepository(appContext)
    val appUnlock = AppUnlock(keyManager) { securitySettings.getActiveKeyAlias() }
    val pinStore = HostKeyPinStore(appContext)
    val connectionHealth = ConnectionHealthRepository(appContext)
    val profileRepository = ServerProfileRepository(appContext)
    val ssh = SshConnectionManager(keyManager, pinStore, securitySettings, connectionHealth)
    val checkScriptBundle = CheckScriptBundle(appContext)
    val checkScriptRunner = CheckScriptRunner({ profile, command -> ssh.execute(profile, command) }, checkScriptBundle)
    val checkResultStore = CheckResultStore(appContext)
    val vulnStore = VulnStore(
        dir = File(appContext.noBackupFilesDir, "vuln"),
        cipher = KeystoreBlobCipher(),
    )
    val feedStore = SqliteFeedStore(appContext)
    val feedSync = FeedSync(HttpsFetcher(), feedStore)
    val vulnScanner = VulnScanner(feedStore)
    val inventoryScriptBundle = InventoryScriptBundle(appContext)
    val inventoryRunner = InventoryRunner({ profile, command -> ssh.execute(profile, command) }, inventoryScriptBundle)
    val vulnService = VulnService(
        inventoryRunner = inventoryRunner,
        vulnStore = vulnStore,
        feedSync = FeedSyncAdapter(feedSync),
        scanner = ScanAdapter(vulnScanner),
        hosts = object : HostDirectory {
            override fun loadAll() = profileRepository.loadAll()
        },
    )
    val ignoredServicesRepository = IgnoredServicesRepository(appContext)
    val auditLogRepository = AuditLogRepository(appContext)
    val keyRotationService = KeyRotationService(
        keyManager = keyManager,
        securitySettings = securitySettings,
        ssh = ssh,
        auditLog = auditLogRepository,
    )
    val panicRevokeService = PanicRevokeService(
        context = appContext,
        ssh = ssh,
        keyManager = keyManager,
        securitySettings = securitySettings,
        profileRepository = profileRepository,
        pinStore = pinStore,
        auditLog = auditLogRepository,
        connectionHealth = connectionHealth,
        checkResultStore = checkResultStore,
        vulnStore = vulnStore,
    )
    val onboardingFlow = OnboardingFlow(
        context = appContext,
        keyManager = keyManager,
        ssh = ssh,
        pinStore = pinStore,
        profileRepository = profileRepository,
        checkScriptRunner = checkScriptRunner,
        inventoryRunner = inventoryRunner,
    )
}
