// squaremap: squaremap: map markers and layers.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/squaremap-paper-mc26.3-1.4.4-SNAPSHOT+2e158c2.jar"))
}
