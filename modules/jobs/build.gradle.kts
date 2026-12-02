// jobs: Jobs Reborn: jobs, levels and points.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/Jobs5.2.6.7.jar"))
    compileOnly(rootProject.files("libs/CMILib1.6.1.2.jar"))
}
