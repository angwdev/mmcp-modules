// citizens: full Citizens NPCs (shops, click commands, text, waypoints, skins); keeps the old `citizens_*`
// tool names as deprecated aliases. Compiles against the installed Citizens build (scripts/fetch-libs.sh).
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/Citizens-2.0.44-b4278.jar"))
    testImplementation(rootProject.files("libs/Citizens-2.0.44-b4278.jar"))
}
