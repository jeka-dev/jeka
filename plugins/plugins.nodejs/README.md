<img src="../../docs/images/plugins/nodejs.png" alt="Node.js + JeKa" width="360">

# Node.js Plugin for JeKa

Handles building a Node.js project.

This KBean expects the project to include a folder with a Node.js application. Simply specify the Node.js version and the commands to build or test the application. The KBean guides the `project KBean` to build and test it.
Node.js is automatically downloaded and installed on first use, so no manual setup is required.

Resources:

- KBean Source Code: [View here](src/dev/jeka/plugins/nodejs/NodejsKBean.java).
- Example Project: [Spring Boot + Angular](https://github.com/jeka-dev/demo-project-springboot-angular/tree/master)

## Initialization

**Required.** The plugin has no effect on the build until it is initialized. Having it in `jeka.classpath`, or setting its
properties, is not enough. Either:

- add `@nodejs=on` to *jeka.properties*, to [initialize it](https://jeka-dev.github.io/jeka/concepts/kbean-lifecycle/#which-kbeans-are-initialized) on every run of `jeka`;
- or name it on the command line, to initialize it for that run only: `jeka project: pack nodejs:`.

| Command | Without initialization | With initialization |
|---|---|---|
| `jeka project: test` | Runs the Java tests only. | Also runs `testCmd`, if set. |
| `jeka project: pack` | Packs the Java project only. | Runs `buildCmd` first, if set, and embeds its output in the JAR if `targetResourceDir` is set. |
| `jeka project: compile --clean` | Keeps the JS build directory. | Also deletes it. |
| `jeka nodejs: build`, `test`, `pack`, `exec` | Run the JS commands. | Same. |

`@nodejs.configureProject=false` leaves the project unchanged: only `nodejs: exec` works.

With JeKa 0.12.5 or older, `configureProject` is `false` by default: also set `@nodejs.configureProject=true`.

## Configuration

```properties
jeka.classpath=dev.jeka:nodejs-plugin
@nodejs=on

# Required configuration
@nodejs.buildCmd=npm install, npm run build

# Optional configurations
@nodejs.nodeVersion=26.14.0
@nodejs.buildDir=dist
@nodejs.targetResourceDir=static
@nodejs.testCmd=npm install, npm run test-headless
```

`@nodejs=on` is required: see [Initialization](#initialization).

`project: test` runs `testCmd`, and `project: pack` then runs `buildCmd`.
As the tests run first, `testCmd` starts with `npm install`: on a fresh clone, the dependencies are not installed yet.
Each compilation copies the existing JS build output again into the class directory, so `native: compile` and
`docker: buildNative` include it. They don't run `buildCmd`: run `pack` (or `nodejs: build`) first on a fresh clone.

## Properties

|Property |Description  |
|-------|-------------|
|nodeVersion [String] |The version of NodeJs to use. |
|cmdLine [String] |Command-line to run when `exec` is called, e.g., 'npx cowsay'. |
|buildCmd [String] |Comma separated, command-lines to execute for building js application or in conjunction with #exec method. This can be similar to something like 'npx ..., npm ...'. |
|testCmd [String] |Comma separated, command-lines to execute for testing the js application. They run before 'buildCmd', so they must install the dependencies themselves, e.g. 'npm install, npm test'. |
|appDir [String] |Path of js project root. It is expected to be relative to the base directory. |
|buildDir [String] |Path to the built app (usually contains an index.html file). Relative to the JS app directory. |
|targetResourceDir [String] |If set, copies the client build output to this directory, relative to the generated class directory (e.g., 'static'). |
|configureProject [boolean] |If true (default), and if 'buildCmd' or 'testCmd' is set, the JS application is built and tested along with the project. |

## Commands

|Command |Description  |
|--------|-------------|
|build |Builds the JS project by running the specified build commands. This usually generates packaged JS resources in the project's build directory. |
|clean |Deletes the build directory. |
|exec |Executes the Node.js command line mentioned in `cmdLine` field. |
|info |Displays configuration info. |
|pack |Packs the JS project as specified in project configuration. It usually leads to copy the build dir into the static resource dir of the webapp. |
|test |Runs the test commands configured for the JS project. |

## Run a Command

```shell
jeka -v -cp=dev.jeka:nodejs-plugin nodejs: nodeVersion=20.12.2 cmdLine="npx cowsay Hello JeKa" exec
```
The `-v` (verbose) option is needed to see the output of the command.
