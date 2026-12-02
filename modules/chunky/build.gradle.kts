// chunky: Chunky: pre-generation tasks and borders.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/Chunky-Bukkit-1.5.66.jar"))
    compileOnly(rootProject.files("libs/ChunkyBorder-Bukkit-1.2.75.jar"))
}
