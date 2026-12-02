// vault: Vault: balances and payments.
plugins {
    id("net.angw.mmcp.java")
    id("net.angw.mmcp.addon")
}

dependencies {
    compileOnly(rootProject.files("libs/vault-2.1.1-java21.jar"))
}
