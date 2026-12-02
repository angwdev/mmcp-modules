// executableitems: ExecutableItems custom items (a validated item model, activators made of vetted SCore
// mini-commands, an ADMIN tool for command lines, give, remove and restore); keeps the old
// `executableitems_*` tool names as deprecated aliases. Compiles against the installed ExecutableItems Premium and SCore builds (scripts/fetch-libs.sh);
// Citizens only to find MMCP's agent bodies for ei_give (soft dependency).
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

val pluginJars = rootProject.files(
    "libs/ExecutableItems_Prem-7.26.11.2.jar",
    "libs/SCore-5.26.11.2.jar",
    "libs/Citizens-2.0.44-b4278.jar",
)

dependencies {
    compileOnly(pluginJars)
    testImplementation(pluginJars)
}

tasks.withType<Test>().configureEach {
    // Optional: a folder of real item files to check every one parses, round-trips and classifies (EiCorpusTest).
    System.getenv("MMCP_EI_CORPUS")?.let { systemProperty("mmcp.ei.corpus", it) }
}
