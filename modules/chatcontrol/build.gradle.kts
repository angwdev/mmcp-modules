// chatcontrol: ChatControl: channels, rule checks, and the agent's chat channel.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/ChatControl-12.2.26.jar"))
}
