package dev.stackward.vuln.scan

import dev.stackward.vuln.VersionScheme
import dev.stackward.vuln.feed.AffectedRecord
import dev.stackward.vuln.feed.FeedStore
import dev.stackward.vuln.feed.FeedSync
import dev.stackward.vuln.inventory.InstalledPackage
import dev.stackward.vuln.inventory.Inventory
import dev.stackward.vuln.severity.SeverityResolver
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Offline CVE scanner: inventory + local feed → findings (PRD.md §5.5 part 4).
 * Pure Kotlin, no Android APIs. The clock is injected so scans are deterministic.
 *
 * Third-party / not-covered heuristic (documented because it is approximate):
 * a package is listed in [ScanResult.notCoveredPackages] when its binary name or
 * source starts with `pve-` or `proxmox-`; when its name or source starts with
 * `ceph` **and** the installed or source version contains `pve`; or when the
 * binary name is `docker-ce`, `docker-ce-cli`, or `containerd.io`. Those names
 * come from Proxmox, Ceph-on-Proxmox, and Docker's own apt repos, which the
 * Debian OSV feed does not describe. Matching against Debian data still runs;
 * the notice only says those packages are not fully covered.
 */
class VulnScanner(
    private val store: FeedStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    fun scan(inventory: Inventory, inventorySavedAt: Long): ScanResult {
        val scannedAt = clock()
        val mapping = DistroMapping.ecosystemFor(inventory.os)
        if (mapping is DistroMapping.Mapping.Unsupported) {
            return emptyResult(
                status = ScanStatus.UNSUPPORTED_DISTRO,
                reason = mapping.reason,
                ecosystem = null,
                inventory = inventory,
                inventorySavedAt = inventorySavedAt,
                scannedAt = scannedAt,
                feedAsOf = null,
                notices = staleInventoryNotice(inventorySavedAt, scannedAt),
            )
        }
        val supported = mapping as DistroMapping.Mapping.Supported
        val notCovered = notCoveredPackages(inventory.packages)
        val notices = LinkedHashSet<ScanNotice>()
        notices.addAll(staleInventoryNotice(inventorySavedAt, scannedAt))
        if (notCovered.isNotEmpty()) {
            notices.add(ScanNotice.THIRD_PARTY_NOT_COVERED)
        }

        if (inventory.coverage["packages"] != "ok" || inventory.packages.isEmpty()) {
            return emptyResult(
                status = ScanStatus.NO_PACKAGES,
                reason = "Package inventory is missing or incomplete",
                ecosystem = supported.ecosystem,
                inventory = inventory,
                inventorySavedAt = inventorySavedAt,
                scannedAt = scannedAt,
                feedAsOf = store.getMeta(FeedSync.META_DEBIAN_LAST_SYNC),
                notices = notices,
                notCovered = notCovered,
            )
        }

        val lastSync = store.getMeta(FeedSync.META_DEBIAN_LAST_SYNC)
        if (lastSync == null || supported.ecosystem !in FeedSync.heldEcosystems(store)) {
            return emptyResult(
                status = ScanStatus.NO_FEED,
                reason = "No vulnerability data for ${supported.ecosystem} yet",
                ecosystem = supported.ecosystem,
                inventory = inventory,
                inventorySavedAt = inventorySavedAt,
                scannedAt = scannedAt,
                feedAsOf = null,
                notices = notices,
                notCovered = notCovered,
            )
        }

        notices.addAll(feedNotices(lastSync, scannedAt))
        if (!runsDebianKernel(inventory)) {
            notices.add(ScanNotice.KERNEL_NOT_COVERED)
        }
        val matched = match(inventory, supported)
        if (matched.rebootPending) {
            notices.add(ScanNotice.REBOOT_PENDING)
        }

        val cveIds = matched.findings.map { it.cveId }.toSet()
        val scores = store.scoresFor(cveIds)
        val kev = store.kevFor(cveIds)
        val findings = matched.findings.map { draft ->
            val kevEntry = kev[draft.cveId]
            Finding(
                cveId = draft.cveId,
                sourcePackage = draft.sourcePackage,
                binaryPackages = draft.binaryPackages,
                installedVersion = draft.installedVersion,
                fixedVersion = draft.fixedVersion,
                severity = SeverityResolver.resolve(
                    distroScore = null,
                    nvdScores = scores[draft.cveId].orEmpty(),
                    distroLabel = draft.urgency,
                ),
                kev = kevEntry != null,
                kevDateAdded = kevEntry?.dateAdded,
                ransomware = kevEntry?.ransomware ?: false,
                urgency = draft.urgency,
                advice = Finding.adviceFor(draft.sourcePackage, draft.fixedVersion),
                isKernel = draft.isKernel,
            )
        }.sortedWith(FINDING_ORDER)

        return ScanResult(
            status = ScanStatus.SCANNED,
            reason = null,
            ecosystem = supported.ecosystem,
            findings = findings,
            countsByBand = ScanResult.countsOf(findings),
            kevCount = findings.count { it.kev },
            notCoveredPackages = notCovered,
            notices = notices,
            inventoryTakenAt = inventorySavedAt,
            feedAsOf = lastSync,
            scannedAt = scannedAt,
        )
    }

    /** CVE ids [scan] would report. Used to pick NVD years before scores are fetched. */
    fun matchedCveIds(inventory: Inventory): Set<String> {
        val mapping = DistroMapping.ecosystemFor(inventory.os)
        if (mapping !is DistroMapping.Mapping.Supported) return emptySet()
        if (inventory.coverage["packages"] != "ok" || inventory.packages.isEmpty()) return emptySet()
        if (store.getMeta(FeedSync.META_DEBIAN_LAST_SYNC) == null) return emptySet()
        if (mapping.ecosystem !in FeedSync.heldEcosystems(store)) return emptySet()
        return match(inventory, mapping).findings.map { it.cveId }.toSet()
    }

    private fun match(inventory: Inventory, mapping: DistroMapping.Mapping.Supported): MatchOutcome {
        val groups = groupSources(inventory, mapping.scheme)
        val sourceNames = groups.map { it.source }.distinct()
        val records = ArrayList<AffectedRecord>()
        var offset = 0
        while (offset < sourceNames.size) {
            val end = minOf(offset + AFFECTED_CHUNK, sourceNames.size)
            records.addAll(store.affectedFor(mapping.ecosystem, sourceNames.subList(offset, end)))
            offset = end
        }
        val byPackage = records.groupBy { it.packageName }
        val chosen = LinkedHashMap<MatchKey, DraftFinding>()
        for (group in groups) {
            val candidates = byPackage[group.source].orEmpty()
            for (record in candidates) {
                if (!isVulnerable(mapping.scheme, group.version, record)) continue
                val key = MatchKey(record.cveId, group.source, group.version)
                val draft = DraftFinding(
                    cveId = record.cveId,
                    sourcePackage = group.source,
                    binaryPackages = group.binaries,
                    installedVersion = group.version,
                    fixedVersion = record.fixed,
                    urgency = record.urgency,
                    isKernel = group.isKernel,
                )
                val existing = chosen[key]
                chosen[key] = if (existing == null) draft else prefer(existing, draft, mapping.scheme)
            }
        }
        return MatchOutcome(chosen.values.toList(), groups.any { it.rebootPending })
    }

    private fun groupSources(inventory: Inventory, scheme: VersionScheme): List<SourceGroup> {
        val bySource = LinkedHashMap<String, MutableList<InstalledPackage>>()
        for (pkg in inventory.packages) {
            val source = pkg.source.ifBlank { pkg.name }
            bySource.getOrPut(source) { ArrayList() }.add(pkg)
        }
        val groups = ArrayList<SourceGroup>()
        val runningKernel = inventory.kernel.packageVersion.trim()
        val debianKernel = runsDebianKernel(inventory)
        for ((source, packages) in bySource) {
            val isKernel = source == KERNEL_SOURCE
            if (isKernel && !debianKernel) continue
            if (isKernel && runningKernel.isNotEmpty()) {
                val binaries = packages.map { it.name }.distinct().sorted()
                val rebootPending = packages.any { installed ->
                    val installedVersion = installed.sourceVersion.ifBlank { installed.version }
                    installedVersion.isNotBlank() && scheme.compare(installedVersion, runningKernel) > 0
                }
                groups.add(
                    SourceGroup(
                        source = source,
                        version = runningKernel,
                        binaries = binaries,
                        isKernel = true,
                        rebootPending = rebootPending,
                    ),
                )
                continue
            }
            val byVersion = LinkedHashMap<String, MutableList<InstalledPackage>>()
            for (pkg in packages) {
                val version = pkg.sourceVersion.ifBlank { pkg.version }
                byVersion.getOrPut(version) { ArrayList() }.add(pkg)
            }
            for ((version, versionPackages) in byVersion) {
                groups.add(
                    SourceGroup(
                        source = source,
                        version = version,
                        binaries = versionPackages.map { it.name }.distinct().sorted(),
                        isKernel = isKernel,
                        rebootPending = false,
                    ),
                )
            }
        }
        return groups
    }

    /**
     * Source "linux" also builds header packages such as linux-libc-dev, which contain no kernel.
     * Kernel CVEs only apply when a Debian kernel image is installed and a Proxmox kernel is not
     * the one running. Containers and Proxmox hosts otherwise get hundreds of false findings.
     */
    private fun runsDebianKernel(inventory: Inventory): Boolean =
        !inventory.kernel.release.contains("pve", ignoreCase = true) &&
            inventory.packages.any { it.name.startsWith("linux-image-") }

    private fun isVulnerable(scheme: VersionScheme, version: String, record: AffectedRecord): Boolean {
        val introduced = record.introduced
        val afterIntroduced = introduced == null ||
            introduced == "0" ||
            scheme.compare(version, introduced) >= 0
        if (!afterIntroduced) return false
        val fixed = record.fixed
        return fixed == null || scheme.compare(version, fixed) < 0
    }

    private fun prefer(left: DraftFinding, right: DraftFinding, scheme: VersionScheme): DraftFinding {
        val leftFixed = left.fixedVersion
        val rightFixed = right.fixedVersion
        return when {
            leftFixed == null && rightFixed != null -> right
            leftFixed != null && rightFixed == null -> left
            leftFixed != null && rightFixed != null ->
                if (scheme.compare(rightFixed, leftFixed) < 0) right else left
            else -> left
        }
    }

    private fun feedNotices(lastSync: String, scannedAt: Long): Set<ScanNotice> {
        val notices = LinkedHashSet<ScanNotice>()
        if (store.getMeta(FeedSync.META_DEBIAN_COMPLETE) == "false") {
            notices.add(ScanNotice.FEED_INCOMPLETE)
        }
        val instant = parseInstant(lastSync)
        if (instant != null && instant.toEpochMilli() < scannedAt - FEED_STALE_MS) {
            notices.add(ScanNotice.FEED_STALE)
        }
        return notices
    }

    private fun staleInventoryNotice(inventorySavedAt: Long, scannedAt: Long): Set<ScanNotice> =
        if (inventorySavedAt < scannedAt - INVENTORY_STALE_MS) {
            setOf(ScanNotice.INVENTORY_STALE)
        } else {
            emptySet()
        }

    private fun parseInstant(raw: String): Instant? = try {
        Instant.parse(raw)
    } catch (_: DateTimeParseException) {
        null
    }

    private fun notCoveredPackages(packages: List<InstalledPackage>): List<String> =
        packages.filter { isNotCovered(it) }.map { it.name }.distinct().sorted()

    /**
     * Heuristic for packages the Debian feed does not describe. See the class KDoc.
     */
    internal fun isNotCovered(pkg: InstalledPackage): Boolean {
        val name = pkg.name.lowercase(Locale.US)
        val source = pkg.source.ifBlank { pkg.name }.lowercase(Locale.US)
        if (name.startsWith("pve-") || source.startsWith("pve-")) return true
        if (name.startsWith("proxmox-") || source.startsWith("proxmox-")) return true
        val versionHasPve = pkg.version.lowercase(Locale.US).contains("pve") ||
            pkg.sourceVersion.lowercase(Locale.US).contains("pve")
        if ((name.startsWith("ceph") || source.startsWith("ceph")) && versionHasPve) return true
        return name == "docker-ce" || name == "docker-ce-cli" || name == "containerd.io"
    }

    private fun emptyResult(
        status: ScanStatus,
        reason: String?,
        ecosystem: String?,
        inventory: Inventory,
        inventorySavedAt: Long,
        scannedAt: Long,
        feedAsOf: String?,
        notices: Set<ScanNotice>,
        notCovered: List<String> = notCoveredPackages(inventory.packages),
    ): ScanResult = ScanResult(
        status = status,
        reason = reason,
        ecosystem = ecosystem,
        findings = emptyList(),
        countsByBand = ScanResult.emptyCounts(),
        kevCount = 0,
        notCoveredPackages = notCovered,
        notices = notices,
        inventoryTakenAt = inventorySavedAt,
        feedAsOf = feedAsOf,
        scannedAt = scannedAt,
    )

    private data class SourceGroup(
        val source: String,
        val version: String,
        val binaries: List<String>,
        val isKernel: Boolean,
        val rebootPending: Boolean,
    )

    private data class MatchKey(
        val cveId: String,
        val sourcePackage: String,
        val installedVersion: String,
    )

    private data class DraftFinding(
        val cveId: String,
        val sourcePackage: String,
        val binaryPackages: List<String>,
        val installedVersion: String,
        val fixedVersion: String?,
        val urgency: String?,
        val isKernel: Boolean,
    )

    private data class MatchOutcome(
        val findings: List<DraftFinding>,
        val rebootPending: Boolean,
    )

    companion object {
        private const val KERNEL_SOURCE = "linux"
        private const val AFFECTED_CHUNK = 500
        private const val FEED_STALE_MS = 3L * 24L * 60L * 60L * 1000L
        private const val INVENTORY_STALE_MS = 7L * 24L * 60L * 60L * 1000L

        private val FINDING_ORDER = Comparator<Finding> { left, right ->
            val band = ScanResult.bandRank(left.severity.band) - ScanResult.bandRank(right.severity.band)
            if (band != 0) return@Comparator band
            val kev = right.kev.compareTo(left.kev)
            if (kev != 0) return@Comparator kev
            val scoreCmp = compareScores(left.severity.score, right.severity.score)
            if (scoreCmp != 0) return@Comparator scoreCmp
            val cve = left.cveId.compareTo(right.cveId)
            if (cve != 0) return@Comparator cve
            left.sourcePackage.compareTo(right.sourcePackage)
        }

        private fun compareScores(left: Double?, right: Double?): Int = when {
            left == null && right == null -> 0
            left == null -> 1
            right == null -> -1
            else -> right.compareTo(left)
        }

        /**
         * Recomputes the age notices for a stored result. They were true when the scan ran; a result
         * opened weeks later must not look current.
         */
        fun withCurrentAge(result: ScanResult, now: Long): ScanResult {
            val notices = LinkedHashSet(result.notices)
            if (result.inventoryTakenAt < now - INVENTORY_STALE_MS) notices.add(ScanNotice.INVENTORY_STALE)
            val feedAt = result.feedAsOf?.let { raw -> runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull() }
            if (feedAt != null && feedAt < now - FEED_STALE_MS) notices.add(ScanNotice.FEED_STALE)
            return if (notices == result.notices) result else result.copy(notices = notices)
        }

        /** Ecosystems the feed sync should keep, from inventories whose distro is supported. */
        fun wantedEcosystems(inventories: Collection<Inventory>): Set<String> {
            val out = LinkedHashSet<String>()
            for (inventory in inventories) {
                val mapping = DistroMapping.ecosystemFor(inventory.os)
                if (mapping is DistroMapping.Mapping.Supported) {
                    out.add(mapping.ecosystem)
                }
            }
            return out
        }
    }
}
