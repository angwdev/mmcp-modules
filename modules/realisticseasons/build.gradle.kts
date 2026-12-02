// realisticseasons: RealisticSeasons: seasons, dates and temperature.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/RealisticSeasons-12.0.0.jar"))
}
