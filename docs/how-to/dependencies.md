---
description: "Import BOMs, add local JARs, declare dependencies in properties, and use other repositories than Maven Central."
---

# Dependencies and Repositories

Recipes for declaring dependencies beyond the basic case. The [Build a Java project](../tutorials/build-projects.md#add-a-dependency)
tutorial shows the `jeka.project.deps` file, and the [Build Library](../reference/api-dependency-management.md) the
Java API.

## Declare jeka-src Dependencies JBang-Style

In `jeka-src`, JeKa also reads the dependency comments of JBang, instead of `@JkDep`:

```java title="jeka-src/Script.java"
//DEPS com.github.lalyos:jfiglet:0.0.9
```

## Use BOM dependencies

For complex dependencies, you can import a Maven BOM:

```java
@JkDep("com.google.cloud:libraries-bom:5.0.0@pom")
@JkDep("com.google.cloud:google-cloud-storage")
@JkDep("com.google.cloud:google-cloud-bigquery")
```

## File system dependencies

You can add local JARs or class folders:

- Place JARs in the `jeka-boot` directory (create it if not present).
- Or use `@JkDep` with relative paths:

```java
@JkDep("../other-project/mylib.jar")
@JkDep("../other-project/my-classes")
```

### File-based Dependencies

You can also include JAR files as dependencies by placing them in the `jeka-boot` directory. They will be automatically added to the production classpath:

```text
├── jeka-boot      <- JARs included in the production classpath.
```

## Local JAR Dependencies

You can also include local JARs by placing them in the `libs` directory:

```text
.
├── libs                  
│   ├── compile          <- JARs for compile, runtime, and test classpaths
│   ├── compile-only     <- JARs for compile and test classpaths only
│   ├── runtime          <- JARs for runtime and test classpaths
│   └── test             <- JARs for test classpath only
```

## Dependencies in properties

Alternatively, define dependencies in `jeka.properties`:
```properties
jeka.classpath=\
  com.google.cloud:libraries-bom:5.0.0@pom \
  com.google.cloud:google-cloud-storage \
  com.google.cloud:google-cloud-bigquery
```

## Use Another Repository than Maven Central

See [Repositories](../reference/properties.md#repositories) for the `jeka.repos.*` properties, and
[Corporate Network and CI](network-ci.md) for a network without access to Maven Central.
