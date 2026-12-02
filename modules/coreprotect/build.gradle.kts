// coreprotect: CoreProtect: lookups and rollbacks; logs MMCP's own block changes.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/CoreProtect-25.1.jar"))
}
