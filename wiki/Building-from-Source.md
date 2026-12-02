# Building from source

You need JDK 25 (the build uses a Java 25 toolchain) and Git. The Gradle wrapper (`./gradlew`) downloads Gradle
itself. Two other inputs take a little setup: MMCP's build plugins and API, and the jars of the plugins the
modules integrate with.

## 1. Get MMCP's artifacts

The modules need MMCP's Gradle plugins (`net.angw.mmcp.java`, `net.angw.mmcp.addon`) and `net.angw:mmcp-api`.
`mmcpVersion` in `gradle.properties` picks the MMCP release.

The simplest way is a clone of [mmcp](https://github.com/angwdev/mmcp) beside this one, in `../mmcp` or
`../MMCP` (or anywhere, with `-PmmcpCoreDir=<path>`). Gradle then builds MMCP's plugins and API from that clone,
so it picks up API changes without anything being published.

```
work/
  mmcp/            git clone https://github.com/angwdev/mmcp
  mmcp-modules/    git clone https://github.com/angwdev/mmcp-modules
```

Without a clone, the artifacts come from GitHub Packages (`https://maven.pkg.github.com/angwdev/mmcp`). GitHub
wants a login even for public packages, so create a personal access token with `read:packages` and put it in
`~/.gradle/gradle.properties`:

```properties
gpr.user=<your GitHub user name>
gpr.key=<token with read:packages>
```

In CI, `GITHUB_ACTOR` and `GITHUB_TOKEN` in the environment work too.

## 2. Supply the third-party plugin jars

The modules compile against the plugins they integrate with. Most of those plugins publish no usable Maven
artifact and their licences don't allow redistribution, so their jars aren't in this repository and are never
bundled into the module jars. They are `compileOnly`: needed to compile, provided by the server at runtime.

You put them in a git-ignored `libs/` folder at the root of the repository. The easiest way is to copy them from
the `plugins/` folder of a server that runs those plugins:

```sh
scripts/fetch-libs.sh <a server's plugins folder | host:path>
```

The script copies the plugin jars (not MMCP's own) into `./libs` with rsync; a `host:path` source copies over SSH.

Each module's `build.gradle.kts` names the jar files it compiles against in its `compileOnly(...)` lines. If your
file name differs (another version), edit that line or rename the jar. LuckPerms and WorldGuard come from Maven
repositories instead, with versions in `gradle/libs.versions.toml`. The WorldGuard module also needs the WorldEdit
API, which it takes from the same FastAsyncWorldEdit jar the WorldEdit module uses. To build only some modules,
you only need the jars those modules use.

## 3. Build

```sh
./gradlew jar                 # every module -> modules/<id>/build/libs/mmcp-<id>.jar
./gradlew :worldguard:jar     # one module
./gradlew test                # unit tests
./gradlew build               # compile, test and package
```

The jars have no version in their file name (`mmcp-luckperms.jar`), so a new build replaces the old file on the
server.

The first Denizen build downloads the Denizen, Denizen-Core and Beginner's Guide sources pinned by commit and
checksum in `modules/denizen/docs.lock` into the git-ignored `.cache/`, and generates the Denizen reference from
them. That needs network access once; later builds use the cache.

Unit tests cover the pure logic of the citizens, denizen, executableitems, luckperms and mypet modules; the next
release adds tests for worldedit and worldguard. To also check that every real ExecutableItems item file parses,
round-trips and is classified, set `MMCP_EI_CORPUS=<folder of item .yml files>`.

## 4. Install

Copy the jars you need into the server's `plugins/` folder next to `MMCP.jar` and restart. See
[Installation](Installation).

## Adding a module

Gradle picks up any new folder under `modules/` that has a `module.properties`. See
[Writing a module](Writing-a-Module).
