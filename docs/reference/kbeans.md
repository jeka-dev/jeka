---
description: "Rules for KBean classes, methods and fields, their names, the default KBean, the annotations and the methods KBeans inherit, and the bundled KBeans."
---

# KBeans

The rules that a KBean class follows, and the annotations and methods it can use. For what a KBean is, see
[Core Concepts](../concepts/index.md#kbeans); to write one, see [Write a KBean or a Plugin](../how-to/write-kbean.md).

## KBean Class

A KBean class:

- extends `dev.jeka.core.tool.KBean`;
- has a constructor without arguments, and is instantiated by JeKa only: get other KBeans with `load`, `find` or
  `@JkInject`, never with `new`;
- puts its initialization code in `init()`, not in the constructor, where fields are not set yet;
- lives in `jeka-src` (any package), or in a jar of the classpath that lists it in `META-INF/jeka-kbeans`
  (see [Declare the KBeans of a Plugin](../how-to/write-kbean.md#declare-the-kbeans-of-a-plugin)).

There is one instance per KBean class and runbase.

## Methods

A method is runnable from the command line if it is `public`, not `static`, not `abstract`, takes no argument and
returns `void`. Methods run in the order of the command line.

## Fields

A field is settable from the command line and the properties if it is a `public` instance field, or a non-public field
annotated with `@JkDoc`.

| Topic | Rule |
|---|---|
| Types | Those of [picocli](https://picocli.info/#_built_in_types): `String`, primitives and their wrappers, enums, `Path`, `File`, ... |
| Command line | `<field>=<value>`, after the KBean name: `jeka project: version=1.0`. |
| Property | `@<kbean>.<field>=<value>`: `@project.version=1.0`. See [Properties](properties.md#kbean-field-value-injection). |
| Boolean | Without value, set to `true`: `project: test.skip` is `project: test.skip=true`. |
| Nested objects | A public field of an object type is a group: `pack.jarType` sets the `jarType` field of the `pack` object. |
| From a property | `@JkPropValue("my.prop")` sets the field from the `my.prop` property or environment variable. |

### Multi-Value Fields

A `JkMultiValue` field holds values by key, as a map. Its values are set per key, in properties or on the command line.

```java
class MyBean extends KBean {
 
      public final JkMultiValue<String> phones = JkMultiValue.of(String.class);
      public final JkMultiValue<Address> addresses = JkMultiValue.of(Address.class);
 
      public static class Address {
     
          @JkDoc("The street name and number")
          public String street;
          public int zip;
      }
 }
```
`JkMultiValue` is a map-like structure that allows access to values according to a given `key`.

```java
Address mainAddress = myBean.addresses.get("main");
String gsmNum = myBean.phones.get("gsm");
```

These values can be set using *jeka.properties* files or command-line arguments as:
```properties
@myBean.phones.gsm=0978765432
@myBean.phones.home=0111334455

@myBean.addresses.main.street=Georges street 32
@myBean.addresses.main.zip=50600
```

!!! note
    `JkMultiValue` objects support nesting, allowing you to create hierarchical data structures with multiple levels of key-value pairs.

## Names

A KBean is referred to by any of these names:

| Name | Example for `org.example.MyBuildKBean` |
|---|---|
| Fully qualified class name | `org.example.MyBuildKBean` |
| Simple class name, first letter in lower case | `myBuildKBean` |
| The same, without the `KBean` suffix | `myBuild` |

On the command line, a name ends with `:`: `jeka myBuild: run`.

## Default KBean

Methods and fields given before any KBean name go to the *default KBean*. It is, in this order of priority:

1. the KBean given by the `--kbean=<name>` (`-kb`) option;
2. the KBean given by the `jeka.kbean.default` property;
3. the first KBean found in `jeka-src`: root classes first, then those in packages, in alphabetical order.

A lone `:` goes back to the default KBean after another one: `jeka project: pack : foo` runs `project: pack`, then
`foo` of the default KBean. The default KBean is always initialized.

## Annotations

From the `dev.jeka.core.tool` package:

| Annotation | On | Effect |
|---|---|---|
| `@JkDoc` | Class, method, field | Documents it in `--doc`. The text before the first line break is the summary. |
| `@JkDocUrl` | Class | URL of the online documentation, shown in `--doc`. |
| `@JkDep` | Class of `jeka-src` | Adds a dependency to the classpath of `jeka-src`: coordinate, path, or BOM with `@pom`. |
| `@JkCompileOption` | Class of `jeka-src` | Adds options to the compiler of `jeka-src`. |
| `@JkInject` | Field | Injects another KBean, or with a path (`@JkInject("./core")`), a KBean or the `JkRunbase` of another runbase. |
| `@JkPreInit` | Static method | Pre-initializes the KBean it takes as parameter: sets defaults before properties and command line. |
| `@JkPostInit` | Method | Post-initializes the KBean it takes as parameter, once initialized. `required = true` initializes that KBean. |
| `@JkRequire` | Static method | Returns a KBean class to initialize too; takes the `JkRunbase`. |
| `@JkPropValue` | Field | Sets the field from a property or environment variable. |
| `@JkSuggest` | Field, method, parameter | Values that IDEs suggest for it. |

When each hook runs is explained in [KBean Lifecycle](../concepts/kbean-lifecycle.md).

## Methods of KBean

| Method | Returns |
|---|---|
| `init()` | Override it to initialize the KBean, once its fields are set. |
| `load(Class)` | The KBean of this class in the runbase, initialized first if needed. |
| `find(Class)` | The KBean of this class, as an `Optional`, if already initialized. |
| `getBaseDir()` | The base directory of the runbase. Resolve paths against it, not the working directory. |
| `resolve(String)` | A path relative to the base directory. |
| `getOutputDir()` | The `jeka-output` directory. |
| `getRunbase()` | The `JkRunbase`: properties, other KBeans, child bases. |

## Bundled KBeans

| KBean | Use |
|---|---|
| [`project`](kbeans-project.md) | Build a project with the Maven and Gradle layout. |
| [`jekasrc`](kbeans-jekasrc.md) | Build an application or a library kept in `jeka-src`. |
| [`native`](kbeans-native.md) | Compile to a native executable with GraalVM. |
| [`bundle`](kbeans-bundle.md) | Create self-contained applications and installers. |
| [`docker`](kbeans-docker.md) | Build Docker images. |
| [`git`](kbeans-git.md) | Git commands for releasing. |
| [`maven`](kbeans-maven.md) | Publish to Maven repositories, run Maven, migrate from Maven. |
| [`intellij`](kbeans-intellij.md) | Generate IntelliJ IDEA files. |
| [`eclipse`](kbeans-eclipse.md) | Generate Eclipse files. |
| [`app`](kbeans-app.md) | Install and manage applications built from source. Admin KBean. |
| [`setup`](kbeans-setup.md) | Global JeKa configuration. Admin KBean. |

Admin KBeans run in admin mode: see [Admin KBeans](../concepts/index.md#admin-kbeans). Plugins add more KBeans: see
[Plugins](plugins.md).
