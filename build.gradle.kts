import java.util.Properties

// Turns each module (an implementation of net.angw.mmcp.api.Addon) into its own Paper plugin, from the module's
// module.properties:
//   name         plugin name (MMCP-LuckPerms); its data folder is plugins/<name>/
//   main         the Addon class (public no-argument constructor)
//   plugins      plugins it needs: softdepend, and checked on enable (missing ones leave the module idle)
//   softdepend   other plugins to load after, if present
//   description  plugin.yml description
// Generated: <package>.MmcpModulePlugin (registers the Addon with MMCP) and plugin.yml (depend: [MMCP]).
// The module's build.gradle.kts applies net.angw.mmcp.java and net.angw.mmcp.addon and adds its compile deps.
plugins {
    id("net.angw.mmcp.java") apply false
    id("net.angw.mmcp.addon") apply false
}

val paperApiVersion = MmcpBuildInfo.PAPER_API.substringAfterLast(':').substringBefore(".build")
val website = "https://github.com/angwdev/mmcp-modules"

subprojects {
    val propsFile = file("module.properties")
    if (!propsFile.isFile) return@subprojects
    val p = Properties().apply { propsFile.reader().use { load(it) } }
    val id = name
    fun prop(k: String) = p.getProperty(k)?.trim().orEmpty()
    fun list(k: String) = prop(k).split(',').map { it.trim() }.filter { it.isNotEmpty() }

    pluginManager.withPlugin("net.angw.mmcp.addon") {
        val main = prop("main")
        require(main.contains('.')) { "$id: module.properties needs main=<fully qualified Addon class>" }
        val pkg = main.substringBeforeLast('.')
        val needs = list("plugins")
        val values = mapOf(
            "name" to prop("name"), "main" to main, "plugins" to needs.joinToString(","),
            "softdepend" to list("softdepend").joinToString(","), "description" to prop("description"),
            "api" to paperApiVersion,
        )
        val out = layout.buildDirectory.dir("generated/mmcp-module")
        val gen = tasks.register("modulePlugin") {
            description = "Generates the plugin class and plugin.yml from module.properties."
            inputs.properties(values)
            outputs.dir(out)
            val softdepend = (needs + list("softdepend")).distinct()
            val pluginName = prop("name")
            val desc = prop("description")
            val site = website
            val moduleId = id
            doLast {
                require(Regex("[A-Za-z0-9 _.-]+").matches(pluginName)) { "$moduleId: invalid plugin name '$pluginName'" }
                require(!desc.contains('$')) { "$moduleId: description may not contain '$'" }
                val root = out.get().asFile
                root.deleteRecursively()
                val java = root.resolve("java/" + pkg.replace('.', '/') + "/MmcpModulePlugin.java")
                java.parentFile.mkdirs()
                java.writeText("""
                    |package $pkg;
                    |
                    |import java.util.List;
                    |import net.angw.mmcp.api.MmcpApi;
                    |import org.bukkit.plugin.java.JavaPlugin;
                    |
                    |/** Generated from module.properties: registers the $moduleId module with MMCP. */
                    |public final class MmcpModulePlugin extends JavaPlugin {
                    |    private static final List<String> NEEDS = List.of(${needs.joinToString(", ") { "\"$it\"" }});
                    |
                    |    @Override
                    |    public void onEnable() {
                    |        for (String p : NEEDS) {
                    |            if (!getServer().getPluginManager().isPluginEnabled(p)) {
                    |                getLogger().info(p + " is not enabled, so this module stays idle.");
                    |                return;
                    |            }
                    |        }
                    |        MmcpApi.get().register(this, new ${main.substringAfterLast('.')}());
                    |    }
                    |}
                    |""".trimMargin())
                val res = root.resolve("resources/plugin.yml")
                res.parentFile.mkdirs()
                res.writeText(buildString {
                    append("# Generated from module.properties.\n")
                    append("name: $pluginName\n")
                    append("version: \"\${version}\"\n")
                    append("main: $pkg.MmcpModulePlugin\n")
                    append("api-version: '${values["api"]}'\n")
                    append("description: \"${desc.replace("\"", "\\\"")}\"\n")
                    append("author: angwdev\n")
                    append("website: $site\n")
                    append("depend: [MMCP]\n")
                    if (softdepend.isNotEmpty()) append("softdepend: [${softdepend.joinToString(", ")}]\n")
                })
            }
        }
        extensions.getByType<SourceSetContainer>().named("main") {
            java.srcDir(files(out.map { it.dir("java") }).builtBy(gen))
            resources.srcDir(files(out.map { it.dir("resources") }).builtBy(gen))
        }
        tasks.named<Jar>("jar") {
            archiveBaseName = "mmcp-$id"
            archiveVersion = ""
        }
    }
}
