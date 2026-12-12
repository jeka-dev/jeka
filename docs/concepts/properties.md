---
description: "Where JeKa reads properties, in which order, how they are inherited between directories, and how it selects the JDK."
---

# Properties and Their Resolution

The list of standard properties is in the [Properties reference](../reference/properties.md).

_Properties_ are pairs of String _key-values_ that are used across JeKa. They typically carry URLs, local paths,
tool versions, or credentials. 

_Properties_ can be defined at different levels, in order of precedence:

* System properties: Properties can be defined using system properties as `-DpropertyName=value`. System properties can
  be injected from the JeKa command line.
* OS environment variables: Properties can also be defined as OS environment variables.
* Project: Defined in _[Project Root]/jeka.properties_. Typically used to store tool versions (e.g. `jeka.kotlin.version=1.5.21`).
* Global: Defined in the _[User Home]/.jeka/global.properties_ file. Typically used to define URLs, local paths, and credentials.

_Properties_ inherit from project _properties_ defined in project parent folders, up to the first parent folder without a *jeka.properties* file. 
In a hierarchical structure, add a *jeka.properties* file, even empty, in each intermediate folder.

Here, project2 will inherit properties defined in _project1/jeka.properties_:
```
project1
   + jeka.properties
   + project2   (sub-project)
      + jeka.properties
```

!!! info
    _Properties_ support interpolation via `${}` tokens. 
    
    For example, if we define the following properties:
    `foo=fooValue` and `bar=bar ${foo}` then `JkProperties.get("bar")` will return 'bar fooValue'.

A property prefixed with `_` applies only to the directory declaring it, and is not inherited by child projects. 
A property prefixed with `+` is appended to the value inherited from the parent instead of replacing it. 
See [Multi-Modules](../how-to/multi-module.md) for examples.

## How JeKa Reads Properties
JeKa reads properties in this order:

- Command-line arguments (as `-Dmy.prop=xxx`).
- Environment variables (`my.prop` or `MY_PROP`). The bash launcher only recognizes the exact `my.prop` name for the properties it reads itself (`jeka.version`, `jeka.java.version`, `jeka.java.distrib`, `jeka.jdk.X`, ...).
- The `jeka.properties` file in the base directory.
- The `jeka.properties` files in parent directories, up to the first directory without one.
- The `global.properties` file in `[JEKA_USER_HOME]`.

## JDK Selection Rules
1. If `JEKA_JDK_HOME` is set, use this JDK.
2. If `jeka.java.version` is specified:
    - Use JDK from `jeka.jdk.[version]` if available.
    - Otherwise, fetch JDK from local cache or download it.
3. If no version is specified:
    - Use JDK from `JAVA_HOME` if set.
    - Otherwise, fetch JDK 21 from local cache or download it.
