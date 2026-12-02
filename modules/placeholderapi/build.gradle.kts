// placeholderapi: PlaceholderAPI: resolve placeholders for a player.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/PlaceholderAPI-2.12.3.jar"))
}
