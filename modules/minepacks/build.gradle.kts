// minepacks: Minepacks: backpacks.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/Minepacks.jar"))
}
