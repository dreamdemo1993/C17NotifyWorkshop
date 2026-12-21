package com.c17.notify.workshop.rules

internal object VersionedRuleFiles {
    private val sha256 = Regex("[0-9a-f]{64}")
    private val versionedName = Regex("rules-(${sha256.pattern})(?:-repair-[0-9]+)?\\.json")
    private val temporaryName = Regex(
        "\\.rules-${sha256.pattern}\\.[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.tmp"
    )

    fun nameFor(sha256: String): String {
        require(sha256.matches(this.sha256)) { "SHA-256 must be lowercase hexadecimal" }
        return "rules-$sha256.json"
    }

    fun shaFromName(fileName: String): String? =
        versionedName.matchEntire(fileName)?.groupValues?.get(1)

    data class RemotePlan(val fileName: String, val previousFile: String?, val needsWrite: Boolean)

    /** Never overwrite either published pointer. A repair copy is committed just like a new hash. */
    fun remotePlan(
        targetSha256: String,
        currentFile: String?,
        previousFile: String?,
        files: Set<String>,
        readSha256: (String) -> String,
    ): RemotePlan {
        val canonical = nameFor(targetSha256)
        val pointers = listOfNotNull(currentFile, previousFile).distinct()
        val existing = (pointers + canonical).distinct().firstOrNull {
            it in files && shaFromName(it) == targetSha256 && readSha256(it) == targetSha256
        }
        // No change of catalog: keep the same rollback pointer without reading both files on every toggle.
        if (existing != null && existing == currentFile) {
            val retained = previousFile?.takeIf { file ->
                val hash = shaFromName(file)
                file in files && hash != null && hash != targetSha256
            }
            return RemotePlan(existing, retained, needsWrite = false)
        }
        val fallback = pointers.firstOrNull { file ->
            val hash = shaFromName(file)
            hash != null && hash != targetSha256 && file in files && readSha256(file) == hash
        }
        val target = existing ?: if (canonical !in pointers) canonical else {
            generateSequence(1) { it + 1 }.map { "rules-$targetSha256-repair-$it.json" }
                .first { it !in files && it !in pointers }
        }
        return RemotePlan(target, fallback, needsWrite = existing == null)
    }

    fun isTemporaryName(fileName: String): Boolean = temporaryName.matches(fileName)

    fun previousFor(
        targetFile: String,
        currentFile: String?,
        previousFile: String?,
    ): String? = when {
        currentFile != null && currentFile != targetFile && versionedName.matches(currentFile) -> currentFile
        previousFile != null && previousFile != targetFile && versionedName.matches(previousFile) -> previousFile
        else -> null
    }

    fun previousAfterValidatedUpdate(
        targetFile: String,
        validatedCurrentFile: String?,
        storedPreviousFile: String?,
    ): String? = previousFor(
        targetFile = targetFile,
        currentFile = validatedCurrentFile,
        previousFile = storedPreviousFile.takeIf { validatedCurrentFile == targetFile },
    )

    fun obsoleteFiles(
        allFiles: Iterable<String>,
        currentFile: String,
        previousFile: String?,
        includeLegacy: Boolean,
    ): Set<String> {
        val retained = setOfNotNull(
            currentFile,
            previousFile?.takeIf(versionedName::matches),
        )
        return allFiles
            .filter { versionedName.matches(it) || includeLegacy && it == RuleStore.LEGACY_RULES_FILE_NAME }
            .filterNot(retained::contains)
            .toSet()
    }
}
