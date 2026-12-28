<img src="../../docs/images/plugins/osgi.png" alt="OSGi + JeKa" width="360">

# OSGi Plugin for JeKa

Makes the jar of a project an OSGi bundle: adds `Bundle-SymbolicName`, `Bundle-Version`, `Export-Package`,
`Import-Package` and the other bundle headers to its manifest. They are computed with [bnd](https://bnd.bndtools.org/),
as Gradle's `biz.aQute.bnd.builder` and Maven's `maven-bundle-plugin` or `bnd-maven-plugin` do, from the same bnd
instructions.

- bndlib is downloaded at first use, and runs isolated from the build classpath.
- The headers are computed right after the jar creation. While the jar is up to date (see `pack.skipJarIfUpToDate`
  of the `project` KBean), it is neither created nor processed again.
- The compile dependencies are given to bnd, which reads their manifests to put version ranges on the imported packages.

## Initialization

**Required.** The plugin has no effect on the build until it is initialized. Having it in `jeka.classpath`, or setting its
properties, is not enough. Either:

- add `@osgi=on` to *jeka.properties*, to [initialize it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) on every run of `jeka`;
- or name it on the command line, to initialize it for that run only: `jeka project: pack osgi:`.

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka project: pack` | Creates a plain jar. | Creates the jar, then adds the OSGi headers to its manifest. |

## Configuration

In `jeka.properties`:

```properties
jeka.classpath=dev.jeka:osgi-plugin
@osgi=on

@project.moduleId=com.acme:acme-lib
@project.version=1.2.0-SNAPSHOT

# bnd instructions: '@osgi.instructions.<header or directive>=<value>'
@osgi.instructions.Export-Package=!com.acme.internal.*,com.acme.*
@osgi.instructions.Import-Package=!org.junit.*,*
@osgi.instructions.Bundle-Name=Acme library
```

`@osgi=on` is required: see [Initialization](#initialization).

Then `jeka project: pack` creates `jeka-output/com.acme.acme-lib.jar` with a manifest holding:

```
Bundle-ManifestVersion: 2
Bundle-Name: Acme library
Bundle-SymbolicName: com.acme.acme-lib
Bundle-Version: 1.2.0.SNAPSHOT
Export-Package: com.acme
Import-Package: org.slf4j;version="[2.0,3)"
Private-Package: com.acme.internal
Require-Capability: osgi.ee;filter:="(&(osgi.ee=JavaSE)(version=21))"
```

The headers set by JeKa, as `Main-Class` or `Implementation-Version`, are kept.

## Properties

| Property | Description | Default |
|---|---|---|
| `instructions.<name>` | A bnd instruction: a manifest header (`Export-Package`, `Import-Package`, `Bundle-Name`, ...) or a bnd directive (`-exportcontents`, `-fixupmessages`, ...). See the [bnd instructions](https://bnd.bndtools.org/chapters/825-instructions-ref.html). | |
| `bndVersion` | Version of `biz.aQute.bnd:biz.aQute.bndlib`. | `7.5.0` |

Unless the instructions set them:

- `Bundle-SymbolicName` is the module id, as `group.name`;
- `Bundle-Version` is the project version converted to an OSGi version: `1.2.0-SNAPSHOT` becomes `1.2.0.SNAPSHOT`;
- `-noextraheaders` is `true`: bnd doesn't add `Bnd-LastModified`, `Tool` and `Created-By`, so that the manifest
  doesn't change on each build.

Run `jeka osgi: --doc` to list them.

## Programmatic Usage

```java
@JkPostInit
private void postInit(ProjectKBean projectKBean) {
    JkProject project = projectKBean.project;
    JkOsgi.of(project.dependencyResolver)
            .setInstruction("Export-Package", "!com.acme.internal.*,com.acme.*")
            .configure(project);
}
```

`JkOsgi.addHeaders(jar, classpath, version)` adds the headers to any jar.
