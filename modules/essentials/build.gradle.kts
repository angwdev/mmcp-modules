// essentials: EssentialsX: homes, warps, mail, kits, users.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/EssentialsX-2.22.1-dev+28-f8724e2.jar"))
    compileOnly(rootProject.files("libs/EssentialsXSpawn-2.22.1-dev+28-f8724e2.jar"))
}
