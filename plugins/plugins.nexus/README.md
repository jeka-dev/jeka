<img src="../../docs/images/plugins/nexus.png" alt="Nexus (repo) + JeKa" width="360">

# Nexus Plugin for JeKa

## Initialization

**Optional.** Its own methods work without it. Initialize the plugin to run it as part of the project build. Either:

- add `@nexus=on` to *jeka.properties*, to [initialize it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) on every run of `jeka`;
- or name it on the command line, to initialize it for that run only: `jeka maven: publish nexus:`.

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka maven: publish` | Publishes the artifacts. The staging repositories stay open: close and release them yourself. | Publishes the artifacts, then closes the staging repositories, waits until it is done, and releases them. |
| `jeka nexus: closeAndRelease` | Closes and releases the repositories left open by a previous run. | Same. |

With JeKa 0.12.4 or older, add `maven:` to the command, as `jeka maven: nexus: closeAndRelease`: it does nothing otherwise.

## Configuration

No configuration is required, nevertheless we can filter on specific profiles.

```properties
jeka.classpath=dev.jeka:nexus-plugin
@nexus=on

# Optional properties
@nexus.profileNamesFilter=
@nexus.closeTimeout=600
@nexus.readTimeout=90000
```

## Properties

|Property |Description  |
|-------|-------------|
|profileNamesFilter [String] |Comma separated filters for taking in account only repositories with specified profile names. |
|closeTimeout [int] |Timeout in seconds, before the 'close' operation times out. |
|readTimeout [int] |Read timeout in millis, when querying the Nexus repo via http. 0 means no timeout. |

## Commands

|Command |Description  |
|--------|-------------|
|closeAndRelease |Closes and releases the nexus repositories used by project KBean to publish artifacts. |

## Programmatic Usage

You can use directly `JkNexusRepos` class for lower-level access.

Source Code: [Visit here](src/dev/jeka/plugins/nexus/NexusKBean.java)
