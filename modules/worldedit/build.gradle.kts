// worldedit: WorldEdit / FAWE: selections, schematics and bulk edits.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/FastAsyncWorldEdit-Paper-2.16.3.jar"))
}
