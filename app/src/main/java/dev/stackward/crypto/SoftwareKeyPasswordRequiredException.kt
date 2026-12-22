package dev.stackward.crypto

/** Keystore key generation failed; caller must supply a password for the software-sealed fallback. */
class SoftwareKeyPasswordRequiredException : Exception("Software SSH key requires a device password")