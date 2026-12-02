// floodgate: Floodgate: Bedrock players and forms.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/floodgate-spigot.jar"))
}
