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
import dev.stackward.security.AgentRotationKeys
import dev.stackward.security.AppUnlock
import dev.stackward.security.KeyRotationService
import dev.stackward.security.PanicRevokeService
import dev.stackward.security.SecuritySettingsRepository
import dev.stackward.security.SshKeyRemote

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
    val ignoredServicesRepository = IgnoredServicesRepository(appContext)
    val auditLogRepository = AuditLogRepository(appContext)
    val keyRemote = SshKeyRemote(ssh)
    val keyRotationService = KeyRotationService(
        AgentRotationKeys(keyManager, securitySettings),
        keyRemote,
        { auditLogRepository.append(it) },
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
    )
    val onboardingFlow = OnboardingFlow(
        context = appContext,
        keyManager = keyManager,
        ssh = ssh,
        pinStore = pinStore,
        profileRepository = profileRepository,
        checkScriptRunner = checkScriptRunner,
        activeKeyAlias = { securitySettings.getActiveKeyAlias() },
    )
}
