// Uploads this mod's jar to CurseForge, with the right Hytale game version.
//
//   ./gradlew curseforgeGameVersions               Lists the Hytale versions CurseForge offers. Uploads nothing.
//   ./gradlew publishCurseForge -PcurseforgeDryRun  Builds and shows exactly what would be uploaded. Uploads nothing.
//   ./gradlew publishCurseForge                    Builds, runs the tests, then uploads the jar.
//
// Token: the environment variable CURSEFORGE_TOKEN (create one at https://www.curseforge.com/account/api-tokens).
// It is read only by the two tasks above, sent only to www.curseforge.com, and never printed.
//
// Settings in gradle.properties:
//   curseforge_project_id     Required. The Project ID on the CurseForge project page.
//   curseforge_game_versions  CurseForge's names for the Hytale versions, comma-separated, for example 0.7.
//                             Default: the Update in server_version (">=0.7.0-pre.0 <0.8.0" gives 0.7), or the
//                             manifest's ServerVersion. A name CurseForge does not offer stops the upload.
//   curseforge_release_type   release, beta or alpha. Default: alpha or beta when the version says so, else release.
//   curseforge_relations      Other CurseForge projects, slug:type, comma-separated, for example
//                             aetherhaven:optionalDependency. Types: requiredDependency, optionalDependency,
//                             embeddedLibrary, tool, incompatible.
//   curseforge_display_name   The file's name on CurseForge; {version} is replaced. Default: "<project name> <version>".
//
// The changelog is the CHANGELOG.md section headed with this version, for example "## [1.2.3] - 12/3/2026".
// Every upload is recorded in curseforge-uploads.txt; commit it. A version listed there is not uploaded again
// unless you pass -PcurseforgeForce.

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.UUID

val curseforgeApi = "https://www.curseforge.com"
val curseforgeTokenVariable = "CURSEFORGE_TOKEN"
val curseforgeRelationTypes = setOf("requiredDependency", "optionalDependency", "embeddedLibrary", "tool", "incompatible")

fun curseforgeProperty(name: String): String? = providers.gradleProperty(name).orNull?.trim()?.takeIf { it.isNotEmpty() }

/** Only www.curseforge.com, or a server on this machine for testing: the token goes wherever this points. */
val curseforgeApiBase: String = run {
    val configured = curseforgeProperty("curseforge_api_base")?.trimEnd('/') ?: return@run curseforgeApi
    val host = runCatching { URI.create(configured).host }.getOrNull()
    if (configured != curseforgeApi && host !in setOf<String?>("localhost", "127.0.0.1", "[::1]")) {
        throw GradleException("curseforge_api_base may only be $curseforgeApi or a localhost address, not $configured")
    }
    configured
}

/** The Update a server_version range targets: ">=0.7.0-pre.0 <0.8.0" gives "0.7". */
fun curseforgeUpdateOf(serverVersion: String?): String? {
    if (serverVersion == null || serverVersion.contains("\${")) return null
    val match = Regex("""(\d+)\.(\d+)""").find(serverVersion) ?: return null
    return "${match.groupValues[1]}.${match.groupValues[2]}"
}

val curseforgeServerVersion: String? =
    curseforgeProperty("server_version")
        ?: file("src/main/resources/manifest.json").takeIf { it.isFile }?.let { manifest ->
            ((JsonSlurper().parse(manifest) as? Map<*, *>)?.get("ServerVersion") as? String)
        }

val curseforgeGameVersionNames: List<String> =
    curseforgeProperty("curseforge_game_versions")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        ?: listOfNotNull(curseforgeUpdateOf(curseforgeServerVersion))

val curseforgeVersion = project.version.toString()

val curseforgeReleaseType: String = run {
    val configured = curseforgeProperty("curseforge_release_type")?.lowercase()
    val lower = curseforgeVersion.lowercase()
    when {
        configured != null -> configured
        "alpha" in lower -> "alpha"
        listOf("beta", "-rc", "-pre").any { it in lower } -> "beta"
        else -> "release"
    }
}

val curseforgeRelations: List<Pair<String, String>> =
    curseforgeProperty("curseforge_relations")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.map { entry ->
        val parts = entry.split(':').map { it.trim() }
        if (parts.size != 2 || parts[0].isEmpty() || parts[1] !in curseforgeRelationTypes) {
            throw GradleException("curseforge_relations entry '$entry' must be slug:type, type one of $curseforgeRelationTypes")
        }
        parts[0] to parts[1]
    } ?: emptyList()

val curseforgeProjectId = curseforgeProperty("curseforge_project_id")
val curseforgeDisplayName =
    curseforgeProperty("curseforge_display_name")?.replace("{version}", curseforgeVersion) ?: "${rootProject.name} $curseforgeVersion"
val curseforgeWebsite = curseforgeProperty("plugin_website")?.trimEnd('/')
val curseforgeDryRun = providers.gradleProperty("curseforgeDryRun").isPresent
val curseforgeForce = providers.gradleProperty("curseforgeForce").isPresent
val curseforgeChangelogFile = file("CHANGELOG.md")
val curseforgeRecordFile = file("curseforge-uploads.txt")
val curseforgePrepared = layout.buildDirectory.file("curseforge/upload.json")

fun curseforgeToken(): String? = System.getenv(curseforgeTokenVariable)?.trim()?.takeIf { it.isNotEmpty() }

fun curseforgeRequireToken(): String =
    curseforgeToken() ?: throw GradleException(
        "Set the environment variable $curseforgeTokenVariable to a CurseForge API token " +
            "(https://www.curseforge.com/account/api-tokens), then open a new terminal."
    )

fun curseforgeRedact(text: String, token: String): String = text.replace(token, "***").take(2000)

fun curseforgeClient(): HttpClient =
    HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(20))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

/** The Hytale game versions CurseForge accepts for uploads. The game must be named: the unscoped list is another game's. */
fun curseforgeFetchGameVersions(token: String): List<Map<*, *>> {
    val request =
        HttpRequest.newBuilder(URI.create("$curseforgeApiBase/api/game/hytale/versions"))
            .header("X-Api-Token", token)
            .header("Accept", "application/json")
            .timeout(Duration.ofSeconds(60))
            .GET()
            .build()
    val response = curseforgeClient().send(request, HttpResponse.BodyHandlers.ofString())
    if (response.statusCode() != 200) {
        throw GradleException(
            "CurseForge did not return its Hytale versions (HTTP ${response.statusCode()}): " +
                curseforgeRedact(response.body(), token)
        )
    }
    val versions = (JsonSlurper().parseText(response.body()) as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()
    if (versions.isEmpty()) throw GradleException("CurseForge returned no Hytale versions; nothing to match against.")
    return versions
}

fun curseforgeDescribe(versions: List<Map<*, *>>): String =
    versions.joinToString(", ") { "${it["name"]} (id ${it["id"]})" }

/** Exact names only. No match, or two versions with one name, stops the upload. */
fun curseforgeResolve(names: List<String>, versions: List<Map<*, *>>): List<Int> =
    names.map { name ->
        val matches = versions.filter { (it["name"] as? String)?.trim().equals(name, ignoreCase = true) }
        when (matches.size) {
            1 -> (matches[0]["id"] as Number).toInt()
            0 -> throw GradleException(
                "CurseForge offers no Hytale version named '$name'. Set curseforge_game_versions to one of: " +
                    curseforgeDescribe(versions)
            )
            else -> throw GradleException("CurseForge lists '$name' more than once: ${curseforgeDescribe(matches)}")
        }
    }

/** The CHANGELOG.md section headed with this version. */
fun curseforgeChangelog(): String {
    if (!curseforgeChangelogFile.isFile) throw GradleException("No CHANGELOG.md next to the build to take the changelog from.")
    val lines = curseforgeChangelogFile.readLines()
    val heading = Regex("""^##\s+\[?v?${Regex.escape(curseforgeVersion)}]?(\s|$)""")
    val start = lines.indexOfFirst { heading.containsMatchIn(it) }
    if (start < 0) {
        throw GradleException("CHANGELOG.md has no section for $curseforgeVersion. Add one headed \"## [$curseforgeVersion] - date\".")
    }
    val end = (start + 1 until lines.size).firstOrNull { lines[it].startsWith("## ") } ?: lines.size
    val text = lines.subList(start + 1, end).joinToString("\n").trim()
    if (text.isEmpty()) throw GradleException("The CHANGELOG.md section for $curseforgeVersion is empty.")
    return text
}

/** version, file id, time, game versions, release type; # starts a comment. */
fun curseforgeRecorded(version: String): String? =
    curseforgeRecordFile.takeIf { it.isFile }?.readLines()
        ?.map { it.trim() }
        ?.firstOrNull { it.isNotEmpty() && !it.startsWith("#") && it.split('\t').first() == version }

fun curseforgeRecord(fileId: Long, gameVersions: List<String>) {
    if (!curseforgeRecordFile.isFile) {
        curseforgeRecordFile.writeText("# CurseForge uploads made by publishCurseForge: version, file id, time, game versions, release type\n")
    }
    curseforgeRecordFile.appendText(
        listOf(curseforgeVersion, fileId, Instant.now(), gameVersions.joinToString(","), curseforgeReleaseType)
            .joinToString("\t") + "\n"
    )
}

tasks.register("curseforgeGameVersions") {
    group = "publishing"
    description = "Lists the Hytale game versions CurseForge offers for uploads. Needs $curseforgeTokenVariable."
    notCompatibleWithConfigurationCache("Talks to CurseForge.")
    doLast {
        val versions = curseforgeFetchGameVersions(curseforgeRequireToken())
        logger.lifecycle("CurseForge Hytale game versions (name, id, type):")
        for (version in versions) logger.lifecycle("  ${version["name"]}\t${version["id"]}\t${version["gameVersionTypeID"]}")
        val wanted = curseforgeGameVersionNames
        if (wanted.isEmpty()) {
            logger.lifecycle("This mod names no game version yet: set curseforge_game_versions.")
        } else {
            val ids = runCatching { curseforgeResolve(wanted, versions) }
            logger.lifecycle(
                ids.fold(
                    { "This mod would upload for ${wanted.joinToString(", ")} (ids ${it.joinToString(", ")})." },
                    { "This mod would not upload: ${it.message}" }
                )
            )
        }
    }
}

val curseforgePrepare =
    tasks.register("curseforgePrepare") {
        group = "publishing"
        description = "Checks the CurseForge settings and looks up the game version before the build starts."
        notCompatibleWithConfigurationCache("Talks to CurseForge.")
        outputs.upToDateWhen { false }
        doLast {
            val projectId = curseforgeProjectId
            if (projectId == null || !projectId.all(Char::isDigit)) {
                throw GradleException("Set curseforge_project_id in gradle.properties to the Project ID on the CurseForge project page.")
            }
            if (curseforgeReleaseType !in setOf("release", "beta", "alpha")) {
                throw GradleException("curseforge_release_type must be release, beta or alpha, not $curseforgeReleaseType.")
            }
            val recorded = curseforgeRecorded(curseforgeVersion)
            if (recorded != null && !curseforgeForce) {
                throw GradleException(
                    "$curseforgeVersion is already on CurseForge (curseforge-uploads.txt: $recorded). " +
                        "Bump the version, or pass -PcurseforgeForce to upload it again."
                )
            }
            if (curseforgeGameVersionNames.isEmpty()) {
                throw GradleException(
                    "No game version: server_version is '${curseforgeServerVersion ?: "unset"}'. " +
                        "Set curseforge_game_versions in gradle.properties (run curseforgeGameVersions for the names)."
                )
            }
            val changelog = curseforgeChangelog()
            val token = if (curseforgeDryRun) curseforgeToken() else curseforgeRequireToken()
            val gameVersionIds =
                if (token != null) {
                    curseforgeResolve(curseforgeGameVersionNames, curseforgeFetchGameVersions(token))
                } else {
                    logger.lifecycle("$curseforgeTokenVariable is not set: the game version names were not looked up.")
                    emptyList()
                }
            val metadata =
                linkedMapOf<String, Any>(
                    "changelog" to changelog,
                    "changelogType" to "markdown",
                    "displayName" to curseforgeDisplayName,
                    "gameVersions" to gameVersionIds,
                    "releaseType" to curseforgeReleaseType,
                )
            if (curseforgeRelations.isNotEmpty()) {
                metadata["relations"] = mapOf("projects" to curseforgeRelations.map { (slug, type) -> mapOf("slug" to slug, "type" to type) })
            }
            val out = curseforgePrepared.get().asFile
            out.parentFile.mkdirs()
            out.writeText(
                JsonOutput.toJson(
                    mapOf(
                        "projectId" to projectId,
                        "gameVersionNames" to curseforgeGameVersionNames,
                        "metadata" to metadata,
                    )
                )
            )
        }
    }

tasks.named("build") { mustRunAfter(curseforgePrepare) }

tasks.register("publishCurseForge") {
    group = "publishing"
    description = "Builds, tests and uploads the jar to CurseForge. -PcurseforgeDryRun shows the upload without sending it."
    notCompatibleWithConfigurationCache("Talks to CurseForge.")
    dependsOn(curseforgePrepare, "build")
    dependsOn(tasks.matching { it.name == "verifyReleaseJar" })
    val jarFile = tasks.named("jar", Jar::class.java).flatMap { it.archiveFile }
    doLast {
        val prepared = JsonSlurper().parse(curseforgePrepared.get().asFile) as Map<*, *>
        val projectId = prepared["projectId"] as String
        val gameVersionNames = (prepared["gameVersionNames"] as List<*>).map { it.toString() }
        val metadata = JsonOutput.toJson(prepared["metadata"])
        val jar = jarFile.get().asFile
        val endpoint = "$curseforgeApiBase/api/projects/$projectId/upload-file"
        if (curseforgeDryRun) {
            logger.lifecycle("Dry run, nothing uploaded. Would POST to $endpoint:")
            logger.lifecycle("  file: ${jar.name} (${jar.length()} bytes)")
            logger.lifecycle("  game versions: ${gameVersionNames.joinToString(", ")}")
            logger.lifecycle("  metadata: ${JsonOutput.prettyPrint(metadata)}")
            return@doLast
        }
        val token = curseforgeRequireToken()
        val boundary = "----CurseForgeUpload" + UUID.randomUUID().toString().replace("-", "")
        // One array with a known length: some servers refuse a chunked multipart upload.
        val body = java.io.ByteArrayOutputStream()
        listOf(
                ("--$boundary\r\nContent-Disposition: form-data; name=\"metadata\"\r\n" +
                    "Content-Type: application/json\r\n\r\n").toByteArray(),
                metadata.toByteArray(),
                ("\r\n--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${jar.name}\"\r\n" +
                    "Content-Type: application/java-archive\r\n\r\n").toByteArray(),
                jar.readBytes(),
                "\r\n--$boundary--\r\n".toByteArray(),
            ).forEach(body::writeBytes)
        val request =
            HttpRequest.newBuilder(URI.create(endpoint))
                .header("X-Api-Token", token)
                .header("Content-Type", "multipart/form-data; boundary=$boundary")
                .timeout(Duration.ofMinutes(5))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build()
        val response =
            try {
                curseforgeClient().send(request, HttpResponse.BodyHandlers.ofString())
            } catch (e: java.io.IOException) {
                throw GradleException(
                    "The upload did not finish (${e.message}). It may still have reached CurseForge: " +
                        "check the project's Files page before running again."
                )
            }
        if (response.statusCode() != 200) {
            throw GradleException("CurseForge refused the upload (HTTP ${response.statusCode()}): ${curseforgeRedact(response.body(), token)}")
        }
        val fileId = ((JsonSlurper().parseText(response.body()) as? Map<*, *>)?.get("id") as? Number)?.toLong()
            ?: throw GradleException("CurseForge accepted the upload but sent no file id: ${curseforgeRedact(response.body(), token)}")
        curseforgeRecord(fileId, gameVersionNames)
        logger.lifecycle("Uploaded ${jar.name} to CurseForge as file $fileId for Hytale ${gameVersionNames.joinToString(", ")}.")
        if (curseforgeWebsite != null && "curseforge.com" in curseforgeWebsite) {
            logger.lifecycle("  $curseforgeWebsite/files/$fileId")
        }
        logger.lifecycle("It is recorded in curseforge-uploads.txt; commit that file. CurseForge reviews the file before it goes live.")
    }
}
