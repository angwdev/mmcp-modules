// unlimitednametags: UnlimitedNameTags: name tag formatting.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/UnlimitedNametags.jar"))
}
