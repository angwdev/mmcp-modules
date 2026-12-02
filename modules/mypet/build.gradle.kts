// mypet: MyPet pets for MCP clients and the agent body (query, owner commands, operator edits,
// remove/restore). Compiles against the installed MyPet jar
// (scripts/fetch-libs.sh): the published mypet-api artifact lacks the repository the remove/restore tools need, and
// MyPet bundles adventure-nbt, which the pet snapshots use.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/MyPet-4.1.4.jar"))
    testImplementation(rootProject.files("libs/MyPet-4.1.4.jar"))
}
