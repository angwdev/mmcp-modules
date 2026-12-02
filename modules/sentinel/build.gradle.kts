// sentinel: Sentinel: guard NPCs.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/Sentinel-2.9.4-SNAPSHOT-b534.jar"))
    compileOnly(rootProject.files("libs/Citizens-2.0.44-b4278.jar"))
}
