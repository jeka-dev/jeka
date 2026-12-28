<img src="../../docs/images/plugins/centralportal.png" alt="Central Portal + JeKa" width="360">

# Central Portal Plugin for JeKa

This plugin allows to publish project artefacts on Maven Central via [Central Portal](https://central.sonatype.com/)

## Usage

Execute:
```shell
jeka -cp=dev.jeka:centralportal-plugin project: build centralportal: publish
```
In a multi-module build, publish all the modules in a single deployment:
```shell
jeka -cp=dev.jeka:centralportal-plugin project: build centralportal: publishAll
```
All the modules are published, or none. It also counts as a single publish operation in the
[monthly limits of Maven Central](https://central.sonatype.org/publish/maven-central-publishing-limits/), while `publish`
makes one per module. The parent base is published too if it has a module ID, e.g. for a BOM. Modules without module ID,
with a `SNAPSHOT` version, or with `@centralportal=off` are left out.

The credentials and signing keys are expected to be found in the following environment variables:

- `JEKA_CENTRAL_PORTAL_USERNAME`: The username to connect to *Central Portal*.
- `JEKA_CENTRAL_PORTAL_PASSWORD`: The password to connect to *Central Portal*.
- `JEKA_CENTRAL_PORTAL_SIGN_KEY`: The armored GPG key to sign published artifacts.
- `JEKA_CENTRAL_PORTAL_SIGN_KEY_PASSPHRASE`: The passphrase for the below armored GPG key

The signing key is a string that can be extracted using following command line:
```shell
gpg --armor --export-secret-keys MY_KEY
```
The string key should contain *-----BEGIN PGP PRIVATE KEY BLOCK-----* header and *-----END PGP PRIVATE KEY BLOCK-----* footer.

## Initialization

**Not needed.** `@centralportal=on` changes nothing in the build. With the plugin in `jeka.classpath`, call its methods: naming it on
the command line [initializes it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized).

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka centralportal: publish` | Publishes to Maven Central. | Same. |
| `jeka maven: publish` | Publishes to the repositories of the `maven` KBean, not through Central Portal. | Same. |

`@centralportal=off` has an effect: in a multi-module build, it leaves the module out of `publish` and `publishAll`.

## Configuration

Only Maven metadata for the published artifacts are required.

Example:
```properties
jeka.classpath=dev.jeka:centralportal-plugin

@maven.pub.metadata.projectName=Vincer-Dom
@maven.pub.metadata.projectDescription=Modern Dom manipulation library for Java
@maven.pub.metadata.projectUrl=https://github.com/djeang/vincer-dom
@maven.pub.metadata.projectScmUrl=https://github.com/djeang/vincer-dom.git
@maven.pub.metadata.licenses=Apache License V2.0=https://www.apache.org/licenses/LICENSE-2.0.html
@maven.pub.metadata.developers=djeang:djeangdev@yahoo.fr
```

Some extra properties can be specified:
```properties
@centralportal.automatic=false
@centralportal.timeout=900
```

## Programmatic Usage

You can use directly `CentralportalKBean`, `JkCentralPortalBundler` and `JkCentralPortalPublisher` classes 
for lower-level access.

Source Code: [Visit here](src/dev/jeka/plugins/centralportal/CentralportalKBean.java)

## Generated Documentation

Plugin for publishing artifacts to Maven Central.

Run `jeka centralportal: publish` to publish artifacts, or `jeka centralportal: publishAll` to publish all the modules of a
multi-module build together.


**This KBean post-initializes the following KBeans:**

|Post-initialised KBean   |Description  |
|-------|-------------|
|MavenKBean | |


**This KBean exposes the following fields:**

|Field  |Description  |
|-------|-------------|
|username [String] |The token user name to connect to Central Portal. |
|password [String] |The token password to connect to Central Portal. |
|signingKey [String] |The armored GPG key to sign published artifacts. |
|signingKeyPassphrase [String] |The passphrase of the armored GPG key. |
|automatic [boolean] |If true, the bundle will be automatically deployed to Maven Central without manual intervention. |
|timeout [int] |Wait time in seconds for successful publication. |


**This KBean exposes the following methods:**

|Method  |Description  |
|--------|-------------|
|publish |Publishes artifacts to Maven Central. |
|publishAll |In a multi-module build, publishes the artifacts of all the modules to Maven Central in a single deployment: all of them are published, or none. |
