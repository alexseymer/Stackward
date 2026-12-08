package dev.stackward.di

import dev.stackward.onboarding.ServerProfile

/** Deletes a host from the phone only (profile, pins, cached checks — not the server). */
fun AppContainer.removeProvisionedHost(profile: ServerProfile) {
    profileRepository.delete(profile.id)
    checkResultStore.clear(profile.id)
    ignoredServicesRepository.clearHost(profile.id)
    connectionHealth.clear(profile.id)
    val remaining = profileRepository.loadAll()
    if (remaining.none { it.host == profile.host && it.port == profile.port }) {
        pinStore.clearPin(profile.host, profile.port)
    }
    profile.jumpHost?.let { jump ->
        if (remaining.none { it.jumpHost == jump && it.jumpHostPort == profile.jumpHostPort }) {
            pinStore.clearPin(jump, profile.jumpHostPort)
        }
    }
}