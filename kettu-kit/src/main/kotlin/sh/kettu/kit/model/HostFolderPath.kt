package sh.kettu.kit.model

import sh.kettu.kit.remote.DevicePlatform
import java.util.Locale

/** Operating system family of a remote host, used for path syntax and volume shortcuts. */
enum class HostFolderPlatform {
    MACOS,
    WINDOWS,
    LINUX;

    /** Default path separator for this platform. */
    val separator: Char
        get() = if (this == WINDOWS) '\\' else '/'

    companion object {
        private val WINDOWS_DRIVE_PREFIX = Regex("""^[A-Za-z]:""")

        /** Infers the host platform from `HostInfo.system` and an optional observed host path. */
        fun detect(system: String?, samplePath: String? = null): HostFolderPlatform {
            if (system != null) {
                DevicePlatform.hostOS(system)?.let { hostOS ->
                    return when (hostOS) {
                        DevicePlatform.HostOS.MACOS -> MACOS
                        DevicePlatform.HostOS.WINDOWS -> WINDOWS
                        DevicePlatform.HostOS.LINUX -> LINUX
                    }
                }
                val lower = system.lowercase(Locale.ROOT)
                if ("windows" in lower || "win32" in lower) return WINDOWS
                if ("mac" in lower || "darwin" in lower) return MACOS
                if ("linux" in lower) return LINUX
            }
            if (samplePath != null) {
                if ('\\' in samplePath || WINDOWS_DRIVE_PREFIX.containsMatchIn(samplePath)) {
                    return WINDOWS
                }
            }
            return LINUX
        }
    }
}

/** One ready drive root returned by `paths.drives` (for example `C:\`, `D:\`). */
data class HostDrive(
    val root: String,
) {
    /** Display label such as `C:\`. */
    val label: String get() = root
}

/** One breadcrumb segment in the remote host folder path trail. */
data class HostFolderCrumb(
    val name: String,
    val path: String,
    /** True for the virtual Windows "This PC" entry above all drive letters. */
    val isDrivesPlace: Boolean = false,
) {
    val id: String get() = path
}

/** Quick-access location shown at the top of the remote folder browser. */
data class HostFolderShortcut(
    val path: String,
    val kind: Kind,
) {
    sealed class Kind {
        data object Home : Kind()
        data object Volumes : Kind()
        data object Root : Kind()
        data object Drives : Kind()
        data class Drive(val label: String) : Kind()
    }

    val id: String get() = path
}

/**
 * Cross-platform path helpers for browsing folders, mounted volumes, and Windows drive roots on a
 * remote Kettu host.
 */
object HostFolderPath {
    /** Virtual location above a Windows host's drive roots, matching desktop's `DRIVES`. */
    const val DRIVES_SENTINEL: String = "drives:"

    private val WINDOWS_DRIVE_PREFIX = Regex("""^[A-Za-z]:""")
    private val WINDOWS_DRIVE_ROOT = Regex("""^[A-Za-z]:[\\/]?""")
    private val UNC_SHARE_ROOT = Regex("""^\\\\[^\\/]+[\\/][^\\/]+[\\/]?""")

    /** Returns whether [path] is the virtual Windows drives overview sentinel. */
    fun isDrivesSentinel(path: String): Boolean = path == DRIVES_SENTINEL

    /** Returns whether [folder] starts with a Windows drive designator such as `C:` or `D:\`. */
    fun isWindowsDrivePath(folder: String): Boolean = WINDOWS_DRIVE_PREFIX.containsMatchIn(folder)

    /** Returns the path separator for [path], falling back to [platform]'s default. */
    fun separator(path: String, platform: HostFolderPlatform? = null): Char {
        if ('\\' in path && '/' !in path) return '\\'
        if (isWindowsDrivePath(path)) return '\\'
        if ('/' in path) return '/'
        return platform?.separator ?: '/'
    }

    /** Home-directory query accepted by `paths.complete` (`~/` on POSIX, `~\` on Windows). */
    fun homeListing(platform: HostFolderPlatform): String =
        if (platform == HostFolderPlatform.WINDOWS) "~\\" else "~/"

    /** Formats [folder] with a trailing separator so `paths.complete` lists its children. */
    fun listing(folder: String, platform: HostFolderPlatform): String {
        val sep = separator(folder, platform)
        if (folder.endsWith(sep) || (platform == HostFolderPlatform.WINDOWS && folder.endsWith('/'))) {
            return folder
        }
        return folder + sep
    }

    /** Joins a child entry [name] onto [folder] using the folder's separator. */
    fun join(folder: String, name: String): String {
        val sep = separator(folder)
        return if (folder.endsWith(sep)) folder + name else folder + sep + name
    }

    /**
     * The root prefix of [folder]: `/`, a Windows drive root (`C:\`), or a UNC share root
     * (`\\server\share\`).
     */
    fun root(folder: String, platform: HostFolderPlatform): String {
        if (platform != HostFolderPlatform.WINDOWS && !isWindowsDrivePath(folder) && !folder.startsWith("\\\\")) {
            return "/"
        }
        WINDOWS_DRIVE_ROOT.find(folder)?.let { match ->
            return "${match.value.take(2)}\\"
        }
        UNC_SHARE_ROOT.find(folder)?.let { match ->
            val matched = match.value
            return if (matched.endsWith('\\') || matched.endsWith('/')) {
                matched.dropLast(1) + "\\"
            } else {
                "$matched\\"
            }
        }
        return "\\"
    }

    /**
     * Breadcrumb trail from the top root down to [folder]. When [supportsDrives] is true on a
     * Windows drive path, the virtual `drives:` place precedes the drive root.
     */
    fun crumbs(
        folder: String,
        platform: HostFolderPlatform,
        supportsDrives: Boolean = false,
    ): List<HostFolderCrumb> {
        val drivesCrumb = HostFolderCrumb(name = "", path = DRIVES_SENTINEL, isDrivesPlace = true)
        if (isDrivesSentinel(folder)) {
            return listOf(drivesCrumb)
        }
        if (folder.startsWith("~")) {
            return listOf(HostFolderCrumb(name = folder, path = folder))
        }

        val rootPath = root(folder, platform)
        val isWin = platform == HostFolderPlatform.WINDOWS || isWindowsDrivePath(folder) || folder.startsWith("\\\\")
        val remainder = folder.drop(minOf(rootPath.length, folder.length))
        val parts = (if (isWin) remainder.split('\\', '/') else remainder.split('/')).filter { it.isNotEmpty() }

        val list = ArrayList<HostFolderCrumb>(parts.size + 2)
        if (supportsDrives && isWin && isWindowsDrivePath(folder)) {
            list.add(drivesCrumb)
        }
        list.add(HostFolderCrumb(name = rootPath, path = rootPath))

        var current = rootPath
        for (part in parts) {
            current = join(current, part)
            list.add(HostFolderCrumb(name = part, path = current))
        }
        return list
    }

    /**
     * The folder immediately above [folder], `drives:` above a Windows drive root when
     * [supportsDrives] is true, or `null` at the top of the hierarchy.
     */
    fun parent(
        folder: String,
        platform: HostFolderPlatform,
        supportsDrives: Boolean = false,
    ): String? {
        val trail = crumbs(folder, platform, supportsDrives)
        return if (trail.size > 1) trail[trail.size - 2].path else null
    }

    /**
     * Quick-access locations for jumping directly to the home folder, external volumes, root,
     * or Windows drives without stepping through intermediate parent folders.
     */
    fun shortcuts(
        platform: HostFolderPlatform,
        homePath: String?,
        currentFolder: String,
        drives: List<String>?,
        supportsDrives: Boolean,
    ): List<HostFolderShortcut> {
        val homeTarget = homePath ?: homeListing(platform)
        val out = ArrayList<HostFolderShortcut>()
        out.add(HostFolderShortcut(path = homeTarget, kind = HostFolderShortcut.Kind.Home))

        when (platform) {
            HostFolderPlatform.MACOS -> {
                out.add(HostFolderShortcut(path = "/Volumes", kind = HostFolderShortcut.Kind.Volumes))
                out.add(HostFolderShortcut(path = "/", kind = HostFolderShortcut.Kind.Root))
            }
            HostFolderPlatform.LINUX -> {
                out.add(HostFolderShortcut(path = "/", kind = HostFolderShortcut.Kind.Root))
            }
            HostFolderPlatform.WINDOWS -> {
                if (supportsDrives) {
                    out.add(HostFolderShortcut(path = DRIVES_SENTINEL, kind = HostFolderShortcut.Kind.Drives))
                    drives.orEmpty().forEach { drive ->
                        out.add(HostFolderShortcut(path = drive, kind = HostFolderShortcut.Kind.Drive(drive)))
                    }
                } else {
                    val sample = if (isWindowsDrivePath(currentFolder)) currentFolder else (homePath ?: "")
                    if (isWindowsDrivePath(sample)) {
                        val driveRoot = root(sample, HostFolderPlatform.WINDOWS)
                        out.add(HostFolderShortcut(path = driveRoot, kind = HostFolderShortcut.Kind.Drive(driveRoot)))
                    }
                }
            }
        }
        return out
    }

    /** Returns whether [path] is inside a macOS mounted volume directory (`/Volumes` or `/Volumes/...`). */
    fun isMountedVolumePath(path: String, platform: HostFolderPlatform): Boolean {
        if (platform != HostFolderPlatform.MACOS) return false
        val trimmed = if (path.length > 1 && path.endsWith('/')) path.dropLast(1) else path
        return trimmed == "/Volumes" || trimmed.startsWith("/Volumes/")
    }

    /**
     * Returns `true` when `paths.complete` indicates a folder that does not exist or cannot be
     * read by the host (for example an unmounted or permission-blocked volume).
     */
    fun isUnreadable(completion: PathCompletion): Boolean =
        completion.exact == null && completion.entries.isEmpty()

    /** Normalizes trailing separators for equality comparison between displayed paths and shortcuts. */
    fun normalizedForComparison(path: String, platform: HostFolderPlatform): String {
        if (isDrivesSentinel(path)) return path
        if (path.startsWith("~")) return "~"
        val rootPath = root(path, platform)
        if (path == rootPath) {
            return if (platform == HostFolderPlatform.WINDOWS) rootPath.uppercase(Locale.ROOT) else rootPath
        }
        val sep = separator(path, platform)
        var trimmed = path
        while (trimmed.length > rootPath.length && trimmed.endsWith(sep)) {
            trimmed = trimmed.dropLast(1)
        }
        return if (platform == HostFolderPlatform.WINDOWS) trimmed.lowercase(Locale.ROOT) else trimmed
    }

    /**
     * Normalizes a POSIX or Windows project path for cross-field matching (`project.path`,
     * `project.folders`, `project.repositories`, `session.projectPath`, and `session.projectOwner`).
     */
    fun normalizeProjectPathKey(path: String): String {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return ""
        val isAsciiDrive = trimmed.length >= 2 &&
            trimmed[1] == ':' &&
            (trimmed[0] in 'A'..'Z' || trimmed[0] in 'a'..'z')
        val isBackslashUnc = trimmed.startsWith("\\\\")
        val isForwardUnc = trimmed.startsWith("//") && trimmed.length > 2 && trimmed[2] != '/'
        if (isBackslashUnc || isForwardUnc) {
            val unified = trimmed.replace('\\', '/')
            val remainder = unified.trimStart('/').trimEnd('/')
            return if (remainder.isEmpty()) "//" else "//$remainder".lowercase(Locale.ROOT)
        }
        val isWindows = isAsciiDrive || ('\\' in trimmed && !trimmed.startsWith("/"))
        if (isWindows) {
            val unified = trimmed.replace('\\', '/')
            val collapsed = unified.trimEnd('/')
            val base = when {
                collapsed.length == 2 && collapsed[1] == ':' -> "$collapsed/"
                collapsed.isEmpty() -> "/"
                else -> collapsed
            }
            return base.lowercase(Locale.ROOT)
        }
        val collapsed = trimmed.trimEnd('/')
        return collapsed.ifEmpty { "/" }
    }

    /** Resolved canonical bucket for a session/task path within a [ProjectOwnerIndex]. */
    data class ResolvedProjectOwner(
        val key: String,
        val representativePath: String,
        val isCanonicalOwner: Boolean,
        val isArchivedOwner: Boolean = false,
    )

    /**
     * Primary-path-first, idempotent project ownership index shared across Home row grouping,
     * permission badges, mark-all-read, and archived session counting/filtering/faceting.
     *
     * Precedence mirrors Home's grouping:
     * 1. Active projects (`archivedAt == null`, primary -> explicit folders -> discovered repos),
     *    checked against `projectPath` then `projectOwner`.
     * 2. Archived projects (`archivedAt != null`, primary -> explicit folders -> discovered repos),
     *    checked against `projectPath` then `projectOwner`. When an archived project's primary path
     *    is already owned by an active project, its unclaimed folders/repos promote to that active
     *    owner so every mapped value stays a fixed point (`resolveTargetKey(representativePath) == key`)
     *    and Home rows, badges, and archived counts/filters always agree 1:1.
     */
    class ProjectOwnerIndex private constructor(
        private val activeOwnerByKey: Map<String, String>,
        private val archivedOwnerByKey: Map<String, String>,
    ) {
        /** Resolves a session or task to its owning project bucket key and representative path. */
        fun resolveSessionBucket(
            projectPath: String,
            projectOwner: String?,
        ): ResolvedProjectOwner {
            val normPath = normalizeProjectPathKey(projectPath)
            val normOwner = projectOwner?.let(::normalizeProjectPathKey).orEmpty()
            val activePrimary = (if (normPath.isNotEmpty()) activeOwnerByKey[normPath] else null)
                ?: (if (normOwner.isNotEmpty()) activeOwnerByKey[normOwner] else null)
            if (activePrimary != null) {
                val key = normalizeProjectPathKey(activePrimary).ifEmpty { activePrimary }
                return ResolvedProjectOwner(
                    key = key,
                    representativePath = activePrimary,
                    isCanonicalOwner = true,
                    isArchivedOwner = false,
                )
            }
            val archivedPrimary = (if (normPath.isNotEmpty()) archivedOwnerByKey[normPath] else null)
                ?: (if (normOwner.isNotEmpty()) archivedOwnerByKey[normOwner] else null)
            if (archivedPrimary != null) {
                val key = normalizeProjectPathKey(archivedPrimary).ifEmpty { archivedPrimary }
                return ResolvedProjectOwner(
                    key = key,
                    representativePath = archivedPrimary,
                    isCanonicalOwner = true,
                    isArchivedOwner = true,
                )
            }
            val preferredRaw = projectOwner?.takeIf { it.isNotBlank() } ?: projectPath
            val key = normalizeProjectPathKey(preferredRaw).ifEmpty { preferredRaw }
            return ResolvedProjectOwner(
                key = key,
                representativePath = preferredRaw,
                isCanonicalOwner = false,
                isArchivedOwner = false,
            )
        }

        /** Resolves a session or task to its normalized owning project key. */
        fun resolveSessionKey(projectPath: String, projectOwner: String?): String =
            resolveSessionBucket(projectPath, projectOwner).key

        /** Resolves a target/filter project path to its canonical owner path when registered. */
        fun resolveTargetPath(targetPath: String): String {
            val normTarget = normalizeProjectPathKey(targetPath)
            if (normTarget.isEmpty()) return targetPath
            return activeOwnerByKey[normTarget] ?: archivedOwnerByKey[normTarget] ?: targetPath
        }

        /** Resolves a target/filter project path to the same normalized key used for sessions. */
        fun resolveTargetKey(targetPath: String): String {
            val normTarget = normalizeProjectPathKey(targetPath)
            val ownedPrimary = if (normTarget.isNotEmpty()) {
                activeOwnerByKey[normTarget] ?: archivedOwnerByKey[normTarget]
            } else {
                null
            }
            return if (ownedPrimary != null) {
                normalizeProjectPathKey(ownedPrimary).ifEmpty { ownedPrimary }
            } else {
                normTarget.ifEmpty { targetPath }
            }
        }

        companion object {
            fun from(projects: List<Project>): ProjectOwnerIndex {
                if (projects.isEmpty()) return ProjectOwnerIndex(emptyMap(), emptyMap())
                val activeMap = HashMap<String, String>(projects.size * 2)
                val archivedMap = HashMap<String, String>()
                val active = projects.filter { it.archivedAt == null }
                val archived = projects.filter { it.archivedAt != null }

                // Active pass: primary -> explicit folders -> discovered repos.
                for (project in active) {
                    normalizeProjectPathKey(project.path)
                        .takeIf { it.isNotEmpty() }
                        ?.let { activeMap.putIfAbsent(it, project.path) }
                }
                for (project in active) {
                    val primaryKey = normalizeProjectPathKey(project.path)
                    if (primaryKey.isEmpty()) continue
                    val canonicalOwner = activeMap[primaryKey] ?: project.path
                    for (folder in project.folders.orEmpty()) {
                        normalizeProjectPathKey(folder)
                            .takeIf { it.isNotEmpty() }
                            ?.let { activeMap.putIfAbsent(it, canonicalOwner) }
                    }
                }
                for (project in active) {
                    val primaryKey = normalizeProjectPathKey(project.path)
                    if (primaryKey.isEmpty()) continue
                    val canonicalOwner = activeMap[primaryKey] ?: project.path
                    for (repo in project.repositories.orEmpty()) {
                        normalizeProjectPathKey(repo.path)
                            .takeIf { it.isNotEmpty() }
                            ?.let { activeMap.putIfAbsent(it, canonicalOwner) }
                    }
                }

                // Archived pass: primary -> explicit folders -> discovered repos.
                // Keys already owned by an active project stay in activeMap; keys owned by another
                // archived project stay in archivedMap so the two maps remain strictly disjoint.
                // If an archived project's primary path is already owned by an active project,
                // promote its unclaimed folders/repos to that active owner to keep idempotence.
                for (project in archived) {
                    val key = normalizeProjectPathKey(project.path)
                    if (key.isNotEmpty() && key !in activeMap) {
                        archivedMap.putIfAbsent(key, project.path)
                    }
                }
                for (project in archived) {
                    val primaryKey = normalizeProjectPathKey(project.path)
                    if (primaryKey.isEmpty()) continue
                    val activeAlias = activeMap[primaryKey]
                    val archivedCanonical = archivedMap[primaryKey] ?: project.path
                    for (folder in project.folders.orEmpty()) {
                        val key = normalizeProjectPathKey(folder)
                        if (key.isEmpty() || key in activeMap || key in archivedMap) continue
                        if (activeAlias != null) {
                            activeMap.putIfAbsent(key, activeAlias)
                        } else {
                            archivedMap.putIfAbsent(key, archivedCanonical)
                        }
                    }
                }
                for (project in archived) {
                    val primaryKey = normalizeProjectPathKey(project.path)
                    if (primaryKey.isEmpty()) continue
                    val activeAlias = activeMap[primaryKey]
                    val archivedCanonical = archivedMap[primaryKey] ?: project.path
                    for (repo in project.repositories.orEmpty()) {
                        val key = normalizeProjectPathKey(repo.path)
                        if (key.isEmpty() || key in activeMap || key in archivedMap) continue
                        if (activeAlias != null) {
                            activeMap.putIfAbsent(key, activeAlias)
                        } else {
                            archivedMap.putIfAbsent(key, archivedCanonical)
                        }
                    }
                }
                return ProjectOwnerIndex(activeOwnerByKey = activeMap, archivedOwnerByKey = archivedMap)
            }
        }
    }
}
