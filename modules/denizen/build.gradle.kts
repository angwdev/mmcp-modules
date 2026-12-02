import java.util.Properties

// denizen: Denizen scripts (meta lookups, a script checker, write/reload and run tools) backed by Denizen's
// own documentation. The docs pack and the structured meta are generated at build time from the Denizen, Denizen-Core
// and Beginners Guide sources pinned in docs.lock (all MIT). Also
// reads and edits Denizen flags (denizen_query, denizen_edit).
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

val metaGen: Configuration = configurations.create("metaGen") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    compileOnly(rootProject.files("libs/Denizen-1.3.4-b7314-DEV.jar"))
    testImplementation(rootProject.files("libs/Denizen-1.3.4-b7314-DEV.jar"))
    metaGen("com.google.code.gson:gson:2.11.0")
}

// ---- pinned sources (docs.lock) -> .cache/denizen/ -> build/denizen-src/<name>/ --------------------------------------
val lock = Properties().apply { layout.projectDirectory.file("docs.lock").asFile.reader().use { load(it) } }
val cacheDir = rootProject.layout.projectDirectory.dir(".cache/denizen")
val pinned = listOf("denizen", "denizen-core", "guide")

val fetchTasks = pinned.map { name ->
    tasks.register<FetchArchive>("fetch-" + name) {
        description = "Fetches the pinned $name sources (docs.lock) into .cache/denizen/."
        url = lock.getProperty("$name.archive")
        sha256 = lock.getProperty("$name.sha256")
        archive = cacheDir.file(name + "-" + lock.getProperty("$name.commit").take(12) + ".tar.gz")
    }
}

val unpackSources = tasks.register<Sync>("unpackDenizenSources") {
    description = "Unpacks the pinned Denizen sources (Java files and guide chapters only)."
    dependsOn(fetchTasks)
    for ((i, name) in pinned.withIndex()) {
        from(tarTree(fetchTasks[i].flatMap { it.archive })) {
            if (name == "guide") include("*/source/**/*.md") else include("**/*.java")
            // <repo>-<commit>/path -> <name>/path
            eachFile { relativePath = RelativePath(true, name, *relativePath.segments.drop(1).toTypedArray()) }
            includeEmptyDirs = false
        }
    }
    into(layout.buildDirectory.dir("denizen-src"))
}

// ---- meta.json.gz + generated pages ------------------------------------------------------------------------------
val generatedMeta = layout.buildDirectory.dir("generated/denizen-meta")
val generatedPages = layout.buildDirectory.dir("generated/denizen-pages")
val denizenMeta = tasks.register<JavaExec>("denizenMeta") {
    description = "Parses Denizen's meta comments into mmcp/denizen/meta.json.gz and one markdown page per entry."
    dependsOn(unpackSources)
    classpath = files(sourceSets.main.get().output.classesDirs) + metaGen
    mainClass = "net.angw.mmcp.modules.denizen.meta.MetaGenerator"
    val src = layout.buildDirectory.dir("denizen-src")
    inputs.dir(src).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("docs.lock"))
    outputs.dir(generatedMeta)
    outputs.dir(generatedPages)
    val srcDir = src.map { it.asFile }
    val metaFile = generatedMeta.map { it.file("mmcp/denizen/meta.json.gz").asFile }
    val pagesDir = generatedPages.map { it.asFile }
    val lockFile = layout.projectDirectory.file("docs.lock").asFile
    fun blob(name: String) = lock.getProperty("$name.url") + "/blob/" + lock.getProperty("$name.commit")
    val denizenLink = blob("denizen")
    val coreLink = blob("denizen-core")
    val guideSite = lock.getProperty("guide.url")
    argumentProviders.add(CommandLineArgumentProvider {
        val s = srcDir.get()
        listOf(
            "--source", s.resolve("denizen").path + "=" + denizenLink,
            "--source", s.resolve("denizen-core").path + "=" + coreLink,
            "--guide", s.resolve("guide/source").path + "=" + guideSite,
            "--lock", lockFile.path,
            "--meta", metaFile.get().path,
            "--docs", pagesDir.get().path,
        )
    })
}

// The pack is the generated pages plus the hand-written ones in src/main/docs (index, tools, license).
val docsTree = tasks.register<Sync>("denizenDocs") {
    dependsOn(denizenMeta)
    from(generatedPages)
    from(layout.projectDirectory.dir("src/main/docs"))
    into(layout.buildDirectory.dir("denizen-docs"))
}
mmcpAddon {
    docs = docsTree.map { layout.buildDirectory.dir("denizen-docs").get() }
}
tasks.named("docsPack") { dependsOn(docsTree) }

tasks.named<ProcessResources>("processResources") {
    dependsOn(denizenMeta)
    from(generatedMeta)
    from(layout.projectDirectory.dir("licenses")) { into("mmcp/denizen/licenses") }
}

// The checker tests also run against the real, full meta.
tasks.named<Test>("test") {
    dependsOn(denizenMeta)
    val metaFile = generatedMeta.map { it.file("mmcp/denizen/meta.json.gz").asFile.path }
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dmmcp.denizen.meta=" + metaFile.get()) })
}
