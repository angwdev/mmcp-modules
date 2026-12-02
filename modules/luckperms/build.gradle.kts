// luckperms: LuckPerms: users, groups, tracks and permission nodes.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(libs.luckperms.api)
    testImplementation(libs.luckperms.api)
}
