#!/bin/bash
# Experimental switches for the measurement, read from environment variables
set -e
d="$1"
perl -0pi -e 's/verifyResources\(aapt2, androidJar, aars, compiledResources\);/if (System.getenv("AP_SKIP_VERIFY") == null) verifyResources(aapt2, androidJar, aars, compiledResources);/' "$d/AndroidLibraryBuild.java"
for f in "$d"/*.java; do
  perl -pi -e 's/(try \((?:java\.util\.zip\.)?ZipOutputStream (\w+) = new (?:java\.util\.zip\.)?ZipOutputStream\(.*\)\) \{)/$1 if (System.getenv("AP_FAST_ZIP") != null) $2.setLevel(java.util.zip.Deflater.BEST_SPEED);/' "$f"
done
perl -pi -e 's/(this\.zip = new ZipOutputStream\(counter\);)/$1 if (System.getenv("AP_FAST_ZIP") != null) this.zip.setLevel(java.util.zip.Deflater.BEST_SPEED);/' "$d/ApkZipWriter.java"
grep -c 'AP_FAST_ZIP' "$d"/*.java | grep -v ':0'
grep -c 'AP_SKIP_VERIFY' "$d/AndroidLibraryBuild.java"
