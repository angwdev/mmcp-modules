// mcmmo: mcMMO: skills and levels.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/mcMMO.jar"))
}
