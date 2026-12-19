---
description: "The Build Library: the Jk* classes behind JeKa, usable in build code and in other programs."
---

# Build Library

JeKa comes with a set of classes designed to help you programmatically accomplish build tasks.  
These classes are used to implement JeKa's engine and its bundled KBeans.  
You may find these classes useful for your own needs, as they cover the following concerns:

- [File manipulation](api-files.md).
- Java specific actions (compilation, classloading, jar creation, ...). Visit [Javadoc](https://jeka-dev.github.io/jeka/javadoc/dev/jeka/core/api/java/package-summary.html).
- Kotlin specific actions (compilation, modules). Visit [source code](https://github.com/jeka-dev/jeka/tree/master/core/src/main/java/dev/jeka/core/api/kotlin).
- Cryptography signing. Visit [source code](https://github.com/jeka-dev/jeka/tree/master/core/src/main/java/dev/jeka/core/api/crypto).
- [Dependency management](api-dependency-management.md).
- [Project Building](api-project.md)
- Testing (run tests on junit-jupiter engine). Visit [Javadoc](https://jeka-dev.github.io/jeka/javadoc/dev/jeka/core/api/testing/package-summary.html).
- Running external commands. Visit [Javadoc](https://jeka-dev.github.io/jeka/javadoc/dev/jeka/core/api/system/JkProcess.html).

## Mutable and immutable classes

The library follows one rule, so that you know how to change an object by its kind:

- **Build-structure objects are mutable.** They make up the build that KBeans and plugins configure in place:
  `JkProject` and its parts, `JkDependencyResolver`, `JkRepo`, processors such as `JkResourceProcessor` or
  `JkJavaProcess`. Their `set…` and `add…` methods change the object and return it, for chaining.
- **Value objects are immutable.** `JkCoordinate`, `JkVersion`, `JkModuleId`, `JkDependencySet`, `JkPathTree`,
  `JkPathSequence`, `JkPathMatcher`… Their `with…`, `and…` and `minus…` methods return a new instance: keep the
  result.

```java
project.setJvmTargetVersion(JkJavaVersion.V21);       // changes the project
project.dependencyResolver.getRepos().getRepos().get(0)
        .setCredentials("user", "secret");               // adjusts a repository in place

JkDependencySet deps = JkDependencySet.of()
        .and("com.google.guava:guava:33.4.0-jre");    // a new set: keep the result
deps.and("org.slf4j:slf4j-api:2.0.16");               // does nothing useful: the result is lost
```

A class follows one style only: you never find `set…` next to `with…` on the same class. The Javadoc of each main
class says which kind it is.

