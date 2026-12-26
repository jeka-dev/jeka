<img src="../../docs/images/plugins/jacoco.png" alt="Jacoco + JeKa" width="360">

# Jacoco Plugin for JeKa

A plugin to integrate the [Jacoco](https://www.eclemma.org/jacoco) coverage tool with JeKa.

This plugin provides a [KBean](src/dev/jeka/plugins/jacoco/JacocoKBean.java) for automatically configuring the *ProjectKBean*.
It also includes utility classes to programmatically configure projects.

**This KBean post-initializes the following KBeans:**

| Post-initialised KBean     | Description                                          |
|----------------------------|------------------------------------------------------|
| ProjectKBean               | Appends a Jacoco agent to the process running tests. |


**This KBean exposes the following fields:**

| Field                      | Description                                                                                                                                          |
|----------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------|
| configureProject [boolean] | If true, project from ProjectKBean will be configured with Jacoco automatically.                                                                     |
| xmlReport [boolean]        | If true, Jacoco will produce a standard XML report usable by Sonarqube.                                                                              |
| htmlReport [boolean]       | If true, Jacoco will produce a standard HTML report.                                                                                                 |
| agentOptions [String]      | Options string, as '[option1]=[value1],[option2]=[value2]', to pass to agent as described here : https://www.jacoco.org/jacoco/trunk/doc/agent.html. |
| classDirExcludes [String]  | Exclusion patterns separated with ',' to exclude some class files from the XML report input. An example is 'META-INF/**/*.jar'.                      |
| jacocoVersion [String]     | Version of Jacoco to use both for agent and report. The version will be resolved against coordinate 'org.jacoco:org.jacoco.agent'.                   |


Source code: [View the source](src/dev/jeka/plugins/jacoco/JacocoKBean.java)

## Configuration Example

```properties
jeka.classpath=dev.jeka:jacoco-plugin
@jacoco=on

# Optional properties
@jacoco.jacocoVersion=0.8.16
@jacoco.configureProject=true
@jacoco.htmlReport=true
```

`@jacoco=on` [initializes the
plugin](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) automatically, on every
run of `jeka`: the tests of the project run with the JaCoCo agent, which measures their coverage.

The agent is added to the tests of `jeka project: test` and of the full build `jeka project: build`. 
With the SonarQube plugin activated, `project: build` then sends the coverage report to SonarQube.

Refer to `jeka jacoco: --doc` for additional details.

## Programmatic Usage

Use the `JkJacoco` class to configure projects directly, as shown below:

```java
JkProject project = myProject();
JkJacoco.ofVersion("0.8.16")
   .configureAndApplyTo(project);
```

Once configured, the project runs tests with the *Jacoco* agent.  
To run tests programmatically, use: `project.test.run()`.

## Example

[`samples/basic`](samples/basic) is a complete project using this plugin, run by the build of JeKa (`SamplesTest`).
