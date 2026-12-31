<h1 align="center">ModularMCLib Utils</h1>

<p align="center">
  面向 NeoForge 模组的通用工具库。<br>
  A general-purpose utility library for NeoForge mods.
</p>

<p align="center">
  <a href="https://github.com/ModularMCLib/ModularMCLib-Utils/releases"><img src="https://img.shields.io/badge/GitHub-Releases-24292F?logo=github&amp;logoColor=white&amp;style=for-the-badge" alt="GitHub Releases"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-AGPL--3.0-blue?style=for-the-badge" alt="License"></a>
  <a href="https://discord.gg/HwnF3RTPtH"><img src="https://img.shields.io/badge/Discord-Join-5865F2?logo=discord&amp;logoColor=white&amp;style=for-the-badge" alt="Discord"></a>
</p>

<p align="center">
  <a href="#简体中文">简体中文</a> · <a href="#english">English</a>
</p>

## 分支与版本 / Branches and Versions

| 分支 / Branch | Minecraft | NeoForge | Java | CI | 最新 Maven / Latest Maven | 下载 / Download |
| --- | --- | --- | --- | --- | --- | --- |
| [`26.4`](https://github.com/ModularMCLib/ModularMCLib-Utils/tree/26.4) | `26.4.1` | `26.4.1.8-beta` | `25` | [![CI (26.4)](https://img.shields.io/github/actions/workflow/status/ModularMCLib/ModularMCLib-Utils/auto-build.yml?branch=26.4&style=flat-square)](https://github.com/ModularMCLib/ModularMCLib-Utils/actions/workflows/auto-build.yml?query=branch%3A26.4) | [![Latest Maven version](https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fnexus.jsdu.cn%2Fsnapshots%2Fcom%2Fmodularmc%2Fmmclutils%2Fmmclutils-26.4.1%2Fmaven-metadata.xml&style=flat-square)](https://nexus.jsdu.cn/snapshots/com/modularmc/mmclutils/mmclutils-26.4.1/maven-metadata.xml) | [开发快照 / Snapshot](https://github.com/ModularMCLib/ModularMCLib-Utils/releases/tag/latest-26.4) |
| [`26.3`](https://github.com/ModularMCLib/ModularMCLib-Utils/tree/26.3) | `26.3` | `26.3.0.119` | `25` | [![CI (26.3)](https://img.shields.io/github/actions/workflow/status/ModularMCLib/ModularMCLib-Utils/auto-build.yml?branch=26.3&style=flat-square)](https://github.com/ModularMCLib/ModularMCLib-Utils/actions/workflows/auto-build.yml?query=branch%3A26.3) | [![Latest Maven version](https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fnexus.jsdu.cn%2Fsnapshots%2Fcom%2Fmodularmc%2Fmmclutils%2Fmmclutils-26.3%2Fmaven-metadata.xml&style=flat-square)](https://nexus.jsdu.cn/snapshots/com/modularmc/mmclutils/mmclutils-26.3/maven-metadata.xml) | [开发快照 / Snapshot](https://github.com/ModularMCLib/ModularMCLib-Utils/releases/tag/latest-26.3) |
| [`26.2`](https://github.com/ModularMCLib/ModularMCLib-Utils/tree/26.2) | `26.2` | `26.2.0.95` | `25` | [![CI (26.2)](https://img.shields.io/github/actions/workflow/status/ModularMCLib/ModularMCLib-Utils/auto-build.yml?branch=26.2&style=flat-square)](https://github.com/ModularMCLib/ModularMCLib-Utils/actions/workflows/auto-build.yml?query=branch%3A26.2) | [![Latest Maven version](https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fnexus.jsdu.cn%2Fsnapshots%2Fcom%2Fmodularmc%2Fmmclutils%2Fmmclutils-26.2%2Fmaven-metadata.xml&style=flat-square)](https://nexus.jsdu.cn/snapshots/com/modularmc/mmclutils/mmclutils-26.2/maven-metadata.xml) | [开发快照 / Snapshot](https://github.com/ModularMCLib/ModularMCLib-Utils/releases/tag/latest-26.2) |
| [`26.1`](https://github.com/ModularMCLib/ModularMCLib-Utils/tree/26.1) | `26.1.2` | `26.1.2.126` | `25` | [![CI (26.1)](https://img.shields.io/github/actions/workflow/status/ModularMCLib/ModularMCLib-Utils/auto-build.yml?branch=26.1&style=flat-square)](https://github.com/ModularMCLib/ModularMCLib-Utils/actions/workflows/auto-build.yml?query=branch%3A26.1) | [![Latest Maven version](https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fnexus.jsdu.cn%2Fsnapshots%2Fcom%2Fmodularmc%2Fmmclutils%2Fmmclutils-26.1.2%2Fmaven-metadata.xml&style=flat-square)](https://nexus.jsdu.cn/snapshots/com/modularmc/mmclutils/mmclutils-26.1.2/maven-metadata.xml) | [开发快照 / Snapshot](https://github.com/ModularMCLib/ModularMCLib-Utils/releases/tag/latest-26.1) |
| [`1.21`](https://github.com/ModularMCLib/ModularMCLib-Utils/tree/1.21) | `1.21.1` | `21.1.265` | `21` | [![CI (1.21)](https://img.shields.io/github/actions/workflow/status/ModularMCLib/ModularMCLib-Utils/auto-build.yml?branch=1.21&style=flat-square)](https://github.com/ModularMCLib/ModularMCLib-Utils/actions/workflows/auto-build.yml?query=branch%3A1.21) | [![Latest Maven version](https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fnexus.jsdu.cn%2Fsnapshots%2Fcom%2Fmodularmc%2Fmmclutils%2Fmmclutils-1.21.1%2Fmaven-metadata.xml&style=flat-square)](https://nexus.jsdu.cn/snapshots/com/modularmc/mmclutils/mmclutils-1.21.1/maven-metadata.xml) | [开发快照 / Snapshot](https://github.com/ModularMCLib/ModularMCLib-Utils/releases/tag/latest-1.21) |

Maven 徽章显示 [JSDU Maven 仓库](https://nexus.jsdu.cn/#/snapshots)中的最新版本。`-SNAPSHOT` 表示开发快照。Gradle 配置见[开发者说明](#developers)。

The badges show the latest version on [JSDU Maven](https://nexus.jsdu.cn/#/snapshots). `-SNAPSHOT` marks a development build.

## Developers

在 `gradle.properties` 中，`mc_version` 填上表 Minecraft 列的完整版本号，`mmclutils_version` 填同一行的 Maven 版本号。以下以 Minecraft 26.2 为例。

In `gradle.properties`, use the full Minecraft version for `mc_version` and the Maven version from the same row for `mmclutils_version`. This example uses Minecraft 26.2.

```properties
mc_version=26.2
mmclutils_version=0.1.0-SNAPSHOT
```

在 `build.gradle` 中添加仓库和依赖。 / Add the repository and dependency to `build.gradle`.

```groovy
repositories {
    mavenCentral()
    maven {
        name = "JSDU"
        url = "https://nexus.jsdu.cn/snapshots/"
    }
}

dependencies {
    implementation "com.modularmc.mmclutils:mmclutils-${mc_version}:${mmclutils_version}"
}
```

## 简体中文

模组标识为 `mmclutils`。

### 安装与构建

从 [GitHub Releases](https://github.com/ModularMCLib/ModularMCLib-Utils/releases) 下载对应版本的完整 JAR，放入客户端或专用服的 `mods` 目录。

在 Minecraft 26.2 使用 Vulkan 时，请先在游戏目录的 `config/fml.toml` 中设置 `earlyWindowControl = false`，避免 FML 提前创建 OpenGL 窗口。开发客户端对应的文件为 `run/client/config/fml.toml`。

从源码构建时，先切换到上表中对应的分支，再在仓库根目录运行 Gradle Wrapper。产物位于 `build/libs/`。

```powershell
.\gradlew.bat build
```

### 许可

本项目采用 GNU AGPL 3.0。 [许可证](src/main/resources/META-INF/licenses/AGPL-3.0.txt)

## English

The mod ID is `mmclutils`.

### Installation and Build

Download the full JAR for your Minecraft version from [GitHub Releases](https://github.com/ModularMCLib/ModularMCLib-Utils/releases) and place it in the `mods` directory of your client or dedicated server.

Before starting Minecraft 26.2 with Vulkan, set `earlyWindowControl = false` in `config/fml.toml` so FML does not open an OpenGL window during startup. The development client uses `run/client/config/fml.toml`.

To build from source, check out the matching branch from the table above and run the Gradle Wrapper from the repository root. Build outputs are in `build/libs/`.

```powershell
.\gradlew.bat build
```

### License

This project is licensed under [GNU AGPL 3.0](src/main/resources/META-INF/licenses/AGPL-3.0.txt).
