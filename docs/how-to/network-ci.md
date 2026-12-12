---
description: "Run JeKa behind a proxy, without access to Maven Central or to JDK downloads, and cache its downloads in CI."
---

# Corporate Network and CI

JeKa downloads JDKs, JeKa distributions and Maven artifacts on demand, and caches them in `~/.jeka/cache`. These
recipes adapt it to restricted networks and CI runners. Properties are explained in
[Properties and Their Resolution](../concepts/properties.md).

## Use a Corporate Repository instead of Maven Central

You can [configure Maven repositories](../reference/properties.md#repositories) in a central place by editing the `[USER HOME]/.jeka/global.properties` file.

```properties
jeka.repos.download=https://my.company/repo

# You can specify username/password
jeka.repos.download.username=myName
jeka.repos.download.password=myPassw0rd!

# ... or specify Authorization header to avoid password in clear
jeka.repos.download.headers.Authorization=Basic hKXhhtggjREfg4P=
```

To fetch JeKa distributions, specify the `jeka.distrib.location` property, pointing to a folder. 
This property is better placed in the `jeka.properties` file, as it may vary from one project to another.

## Use Local JDKs instead of Downloading Them

You can specify a local location for each JDK version you are using as follows:
```properties
jeka.jdk.11=/my/path/to/jdk11/home
jeka.jdk.17=/my/path/to/jdk17/home
...
```
This information can be stored in the project's `jeka.properties` file, in `[USER HOME]/.jeka/global.properties`, or passed as environment variables.

## Use a Proxy

JeKa just leverages the standard Java mechanism to handle proxies. For example, you can:

- Set the `JAVA_TOOL_OPTIONS` environment variable to `-Dhttps.proxyHost=my.proxy.host -Dhttps.proxyPort=8888`.
- Or specify proxy properties to the JeKa command line, such as: `-Dhttps.proxyHost=my.proxy.host -Dhttps.proxyPort=8888`.

See [here](https://stackoverflow.com/questions/120797/how-do-i-set-the-proxy-to-be-used-by-the-jvm) for more details on arguments.

## Cache Downloads in GitHub Actions

*JeKa* caches downloaded dependencies (JDKs, JeKa distributions, Maven artifacts, Node.js executables, etc.) in a single 
directory at `[USER HOME]/.jeka/cache`.

When running as a *GitHub Action*, this directory is empty at the start of the build. We need to save/restore it in 
order to make it persist from one build to another.

For this, we can use the [cache action](https://github.com/actions/cache) as follows:
```yaml
    - name: Restore JeKa cache
      uses: actions/cache/restore@v4
      with:
        path: ~/.jeka/cache
        key: ${{ runner.os }}

    - name: Run some JeKa commands
      run: "./jeka project: build ..."
      
    - name: Save JeKa cache
      uses: actions/cache/save@v4
      with:
        path: ~/.jeka/cache
        key: ${{ runner.os }}
```
