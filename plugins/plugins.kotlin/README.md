<img src="../../docs/images/plugins/kotlin.png" alt="Kotlin JVM + JeKa" width="360">

# Kotlin Plugin for JeKa

Add Kotlin compilation capability to `project` KBean.

## Resources

- Command-line documentation: `jeka kotlin: --doc`
- Source code: [View Source](src/dev/jeka/plugins/kotlin/KotlinKBean.java).
- Example project: [SpringBoot Kotlin ReactJS Example](https://github.com/jeka-dev/working-examples/tree/master/springboot-kotlin-reactjs).

## Initialization

**Required.** The plugin has no effect on the build until it is initialized. Having it in `jeka.classpath`, or setting its
properties, is not enough. Either:

- add `@kotlin=on` to *jeka.properties*, to [initialize it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) on every run of `jeka`;
- or name it on the command line, to initialize it for that run only: `jeka project: compile kotlin:`.

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka project: compile` | Compiles the Java sources only. The Kotlin sources of *src/main/kotlin* are ignored, with a warning (without any with JeKa 0.12.4 or older). | Compiles the Kotlin sources, then the Java ones. Adds the Kotlin standard library to the dependencies. |
| `jeka project: test` | Ignores the tests written in Kotlin. | Compiles and runs them. |
| `jeka intellij: sync` | Doesn't configure Kotlin. | Also writes *.idea/kotlinc.xml*, with the Kotlin version and compiler options. |

## Configuration

```properties
jeka.classpath=dev.jeka:kotlin-plugin
@kotlin=on

# Optional properties
@kotlin.sourceDir=src
@kotlin.testSourceDir=test
@kotlin.includeStdlib=false

# Add Compiler plugin passing some options
@kotlin.plugins.0=org.jetbrains.kotlin:kotlin-allopen-compiler-plugin
@kotlin.pluginOptions.0.pluginId=org.jetbrains.kotlin.allopen
@kotlin.pluginOptions.0.key=preset
@kotlin.pluginOptions.0.value=spring

# Or add the equivalent shorthand using predefined 'presets'
@kotlin.presets.0=SPRING
```

`@kotlin=on` is required: see [Initialization](#initialization).

### Incremental compilation

From Kotlin 2.4.0, a change in the sources compiles only the files it affects, without any daemon. JeKa compiles everything on the
first build, and also with JVM options, with `--verbose`, or with a compiler plugin that Kotlin doesn't publish itself.

To turn it off:

```properties
jeka.kotlin.compiler.incremental=false
```

### Spring Boot

To configure a Spring-Boot project compiled with Kotlin, You just need to set the `jeka.properties`file as following:

```properties
jeka.java.version=21
jeka.kotlin.version=2.5.0

jeka.classpath=dev.jeka:kotlin-plugin dev.jeka:springboot-plugin

jeka.kbean.default=project

@springboot=on

@kotlin=on
@kotlin.presets.0=SPRING
```

## Properties

|Property |Description  |
|-------|-------------|
|kotlinVersion [String] |Overrides the Kotlin version for compiling and running defined in 'jeka.kotlin.version' property. |
|sourceDir [String] |Location of Kotlin sources. |
|testSourceDir [String] |Location of Kotlin sources for tests. |
|includeStdlib [boolean] |If true, includes standard lib for compiling. |
|kotlinApiVersion [String] |The Kotlin api version. If null, this will be deduced from Kotlin version. |
|configureProject [boolean] |If true, the project KBean will be automatically configured to use Kotlin. |
|presets.[key] [enum:KotlinKBean$Preset] |Suggest preconfigured settings. |
|pluginOptions.[key].pluginId [String] |The compiler plugin id we want to setup. |
|pluginOptions.[key].key [String] |Property key to setup. |
|pluginOptions.[key].value [String] |Property value to setup. |
|plugins.[key] [String] |Compiler plugins. Can be a Maven coordinate or a JAR path. Version is optional if it's a coordinate. |

## Commands

|Command |Description  |
|--------|-------------|
|info |Displays info about Kotlin configuration. |

## Programmatic Usage
Some settings need to be configured programmatically. Below is an example using Kotlin for consistency:

**Configure Kotlin Compiler**

```kotlin
class Build : KBean() {
    override fun init() {
        // Configure Kotlin compiler
        load(KotlinKBean::class.java).getKotlinJvm().getKotlinCompiler()
            .addPlugin("org.jetbrains.kotlin:kotlin-allopen-compiler-plugin")
            .addPluginOption("org.jetbrains.kotlin.allopen", "preset", "spring")
    }
}
```
