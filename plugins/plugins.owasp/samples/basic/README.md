# OWASP Dependency-Check plugin sample

A project depending on `commons-text:1.9` on purpose: it has CVE-2022-42889 ("Text4Shell", CVSS 9.8), fixed in
1.10.0.

Build the plugin first, from `plugins/plugins.owasp`: `jeka project: pack`. Then, from this directory, with an
[NVD API key](https://nvd.nist.gov/developers/request-an-api-key) in `NVD_API_KEY`:

```shell
jeka owasp: check                  # lists the vulnerabilities, writes jeka-output/owasp/*.html and *.json
jeka owasp: check failOnCvss=7     # fails: CVE-2022-42889 has a score of 9.8
```

Uncomment the entry of `suppressions.xml` to ignore this vulnerability, or move to `commons-text:1.10.0` in
`jeka.project.deps` to fix it.
