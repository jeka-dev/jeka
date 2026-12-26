<img src="../../docs/images/plugins/nexus.png" alt="Nexus (repo) + JeKa" width="360">

# Nexus (repo) Plugin for JeKa

## Initialization

This plugin registers a post-publication action in *MavenKBean*, if present.
The action sends a *"close"* message to the repositories and waits until it is processed.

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

`@nexus=on` [initializes the
plugin](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) automatically, on every
run of `jeka`: once artifacts are published with the `maven` KBean, the Nexus staging repositories are closed and
released.

## Programmatic Usage

You can use directly `JkNexusRepos` class for lower-level access.

Source Code: [Visit here](src/dev/jeka/plugins/nexus/NexusKBean.java)


_____________________________
**Auto-Generated Documentation**
_____________________________


**This KBean post-initializes the following KBeans:**

|Post-initialised KBean   |Description  |
|-------|-------------|
|MavenKBean |Closes and releases the Nexus staging repositories once the artifacts are published. |


**This KBean exposes the following fields:**

|Field  |Description  |
|-------|-------------|
|profileNamesFilter [String] |Comma separated filters for taking in account only repositories with specified profile names. |
|closeTimeout [int] |Timeout in seconds, before the 'close' operation times out. |
|readTimeout [int] |Read timeout in millis, when querying the Nexus repo via http. 0 means no timeout. |


**This KBean exposes the following methods:**

|Method  |Description  |
|--------|-------------|
|closeAndRelease |Closes and releases the nexus repositories used by project KBean to publish artifacts. |






