// worldguard: WorldGuard: regions and flags; protection checks for the agent body.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(libs.worldguard.bukkit) {
        exclude(group = "org.spigotmc")
        exclude(group = "org.bukkit")
        exclude(group = "io.papermc.paper")
        exclude(group = "com.sk89q.worldedit") // the WorldEdit API comes from the installed FAWE jar
    }
    compileOnly(rootProject.files("libs/FastAsyncWorldEdit-Paper-2.16.3.jar"))
}
