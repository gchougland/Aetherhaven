// Packs the Gingerbread asset pack as a zip and uploads it with the main mod's CurseForge script.
// Build: ../../gradlew -p addons/Gingerbread jar. Upload: ../../gradlew -p addons/Gingerbread publishCurseForge.
plugins {
    java
}

version = "1.0.1"

tasks.jar {
    archiveBaseName.set("AetherhavenGingerbread")
    archiveExtension.set("zip")
    // An asset pack carries no Java: the pack's own manifest.json sits at the root. The jar task still writes a small
    // META-INF/MANIFEST.MF, which the game ignores. docs/ stays out.
    isPreserveFileTimestamps = false
    from("manifest.json", "icon-256.png")
    from("Common") { into("Common") }
    from("Server") { into("Server") }
}

/** The pack's manifest must carry the version being built, or the game shows the old one. */
val checkManifestVersion =
    tasks.register("checkManifestVersion") {
        val manifest = file("manifest.json")
        val wanted = version.toString()
        doLast {
            val found = Regex("\"Version\"\\s*:\\s*\"([^\"]+)\"").find(manifest.readText())?.groupValues?.get(1)
            if (found != wanted) throw GradleException("manifest.json says Version $found; build.gradle.kts says $wanted.")
        }
    }
tasks.jar { dependsOn(checkManifestVersion) }

apply(from = "../../gradle/curseforge.gradle.kts")
