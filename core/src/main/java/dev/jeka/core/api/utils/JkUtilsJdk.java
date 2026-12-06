/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core.api.utils;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.http.JkHttpRequest;
import dev.jeka.core.api.http.JkHttpResponse;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.net.URI;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utility methods to deal with the running JDK, and to download JDKs into the JeKa cache.
 */
public final class JkUtilsJdk {

    private static final String DIRECT_URIS_ENDPOINT = "https://api.foojay.io/disco/v3.0/directuris?";

    private static final String PACKAGES_ENDPOINT = "https://api.foojay.io/disco/v3.0/packages?";

    private static final String PACKAGE_INFO_ENDPOINT = "https://api.foojay.io/disco/v3.0/ids/";

    private JkUtilsJdk() {
        // Can not instantiate
    }

    /**
     * Returns the <code>lib/tools.jar</code> file of the running JDK. This file only exists on JDK 8 and older.
     */
    public static Path toolsJar() {
        final String jdkLocation = System.getProperty("java.home");
        final Path javaHome = Paths.get(jdkLocation);
        return javaHome.resolve("../lib/tools.jar").normalize().toAbsolutePath();
    }

    /**
     * Returns the home dir of the running Java, as given by the <code>java.home</code> system property.
     */
    public static Path javaHome() {
        final String jdkLocation = System.getProperty("java.home");
        return Paths.get(jdkLocation);
    }

    /**
     * Returns the major version of the running Java, e.g. 8 for "1.8.0_392" or 21 for "21.0.2".
     */
    public static int runningMajorVersion() {
        String version = System.getProperty("java.version");
        if(version.startsWith("1.")) {
            version = version.substring(2, 3);
        } else {
            int dot = version.indexOf(".");
            if(dot != -1) { version = version.substring(0, dot); }
        }
        return Integer.parseInt(version);
    }

    /**
     * Returns the home dir of the specified JDK in the JeKa cache, downloading it from foojay first if it is not
     * there. The download is verified against the checksum published by foojay, when there is one.
     *
     * @param distrib The JDK distribution, e.g. "temurin", "corretto" or "graalvm".
     * @param majorVersion The major Java version, e.g. "21".
     */
    public static Path getJdk(String distrib, String majorVersion) {
        Path jdkDir = jdkPath(distrib, majorVersion);
        String javaExec = JkUtilsSystem.IS_WINDOWS ? "java.exe" : "java";
        if (Files.exists(jdkDir.resolve("bin/" + javaExec))) {
            return jdkDir;
        }
        JkLog.info("Downloading JDK " + distrib + " " + majorVersion
                + ". It may take a while ...");
        String url = jdkUrl(distrib, majorVersion);

        // The JDK is verified against the checksum foojay publishes for it, if any
        JdkPackage jdkPackage = findPackage(url.replace(DIRECT_URIS_ENDPOINT, PACKAGES_ENDPOINT),
                PACKAGE_INFO_ENDPOINT);
        if (jdkPackage != null) {
            url = jdkPackage.url;
        } else {
            JkLog.info("No checksum available for this JDK: it is downloaded without verification.");
        }
        String ext = JkUtilsSystem.IS_WINDOWS ? ".zip" : ".tar.gz";
        String tempBaseName = "jeka-jdk-download-" + distrib + "-" + majorVersion;
        Path tempArchive = JkUtilsPath.createTempFile(tempBaseName, ext);
        JkUtilsPath.deleteIfExists(tempArchive);
        JkHttpRequest.of(url).downloadFile(tempArchive);
        if (jdkPackage != null) {
            assertChecksum(tempArchive, jdkPackage, url);
        }
        Path expandDir = JkUtilsPath.createTempDirectory(tempBaseName);
        if (JkUtilsSystem.IS_WINDOWS) {
            JkUtilsZip.unzip(tempArchive, expandDir);
        } else {
            JkUtilsZip.expandTarGz(tempArchive, expandDir);
        }
        Path jdkHome = JkPathTree.of(expandDir).streamBreathFirst()
                .filter(path -> "bin".equals(path.getFileName().toString()))
                .findFirst().get().getParent();
        JkUtilsPath.createDirectories(jdkDir);
        JkPathTree.of(jdkDir).deleteRoot();
        JkUtilsPath.moveDir(jdkHome, jdkDir);
        JkUtilsPath.deleteFile(tempArchive);
        JkPathTree.of(expandDir).deleteRoot();
        return jdkDir;
    }

    // Deletes the file and fails if it has not the checksum of the package.
    // Visible for testing
    static void assertChecksum(Path file, JdkPackage jdkPackage, String url) {
        String algorithm = "sha1".equals(jdkPackage.checksumType) ? "SHA-1" : "SHA-256";
        String actual = JkPathFile.of(file).getChecksum(algorithm).toLowerCase(Locale.ROOT);
        if (!actual.equals(jdkPackage.checksum)) {
            JkUtilsPath.deleteIfExists(file);
            throw new IllegalStateException("Checksum mismatch for " + url + ": expected " + algorithm + " "
                    + jdkPackage.checksum + ", actual " + actual + ". The file has been discarded.");
        }
        JkLog.verbose("%s checksum verified for %s", algorithm, url);
    }

    /*
     * Asks foojay for the JDK package matching the query: its download url and the checksum foojay publishes for it.
     * The checksum comes from foojay, when the JDK itself is served by the site of its vendor.
     * Returns null if the package or its checksum is unknown.
     */
    // Keep in sync with 'find_jdk_package' of the jeka bash script
    // Visible for testing
    static JdkPackage findPackage(String packagesUrl, String packageInfoEndpoint) {
        try {
            JkHttpResponse packages = JkHttpRequest.of(packagesUrl)
                    .setConnectionTimeout(30_000).setReadTimeout(30_000).execute();
            if (packages.isError()) {
                return null;
            }
            String id = jsonStringValue(packages.getBody(), "id");
            if (id == null || !id.matches("[0-9a-f]+")) {
                return null;
            }
            JkHttpResponse info = JkHttpRequest.of(packageInfoEndpoint + id)
                    .setConnectionTimeout(30_000).setReadTimeout(30_000).execute();
            return info.isError() ? null : parsePackageInfo(info.getBody(), JkUtilsJdk::readChecksumFile);
        } catch (RuntimeException e) {
            JkLog.verbose("Cannot get the JDK checksum from foojay: %s", e.getMessage());
            return null;
        }
    }

    // Visible for testing
    static JdkPackage parsePackageInfo(String json) {
        return parsePackageInfo(json, checksumUri -> null);
    }

    /*
     * Some vendors (graalvm, oracle) publish the checksum in a file next to the JDK: foojay gives its url only.
     * It is read with the specified reader, and only from the host serving the JDK.
     */
    // Visible for testing
    static JdkPackage parsePackageInfo(String json, UnaryOperator<String> checksumFileReader) {
        String url = jsonStringValue(json, "direct_download_uri");
        String checksum = jsonStringValue(json, "checksum");
        String checksumType = jsonStringValue(json, "checksum_type");
        if (url == null || checksum == null || checksumType == null || !url.matches("https://\\S+")) {
            return null;
        }
        String checksumUri = jsonStringValue(json, "checksum_uri");
        if (checksum.isEmpty() && checksumUri != null && checksumUri.matches("https://\\S+")
                && sameAuthority(url, checksumUri)) {
            String content = checksumFileReader.apply(checksumUri);
            checksum = content == null || content.isBlank() ? "" : content.trim().split("\\s+", 2)[0];
        }
        checksum = checksum.toLowerCase(Locale.ROOT);
        checksumType = checksumType.toLowerCase(Locale.ROOT);
        boolean sha256 = checksumType.equals("sha256") && checksum.matches("[0-9a-f]{64}");
        boolean sha1 = checksumType.equals("sha1") && checksum.matches("[0-9a-f]{40}");
        return sha256 || sha1 ? new JdkPackage(url, checksum, checksumType) : null;
    }

    private static boolean sameAuthority(String url, String otherUrl) {
        try {
            String authority = URI.create(url).getRawAuthority();
            return authority != null && authority.equals(URI.create(otherUrl).getRawAuthority());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    // Returns the content of the checksum file, or null if it can't be read
    private static String readChecksumFile(String url) {
        JkHttpResponse response = JkHttpRequest.of(url)
                .setConnectionTimeout(30_000).setReadTimeout(30_000).execute();
        if (response.isError()) {
            return null;
        }
        String body = response.getBody();
        return body.length() > 1024 ? body.substring(0, 1024) : body;
    }

    // Returns the first value of the specified string field, or null
    private static String jsonStringValue(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return matcher.find() ? matcher.group(1) : null;
    }

    // Visible for testing
    static final class JdkPackage {

        final String url;

        final String checksum;  // lower case hexadecimal

        final String checksumType;  // sha256 or sha1

        JdkPackage(String url, String checksum, String checksumType) {
            this.url = url;
            this.checksum = checksum;
            this.checksumType = checksumType;
        }
    }

    private static Path jdkPath(String distrib, String majorVersion) {
        return JkLocator.getCacheDir().resolve("jdks").resolve(distrib + "-" + majorVersion);
    }

    private static String jdkUrl(String distrib, String majorVersion) {
        if (JkUtilsSystem.IS_WINDOWS) {
            return jdkDownloadUrlWindows(distrib, majorVersion);
        }
        final String libcType;
        if (JkUtilsSystem.IS_MACOS) {
            libcType = "libc";
        } else  {   // linux
            libcType = "glibc";
        }
        return jdkDownloadUrlUnix(distrib, libcType, majorVersion, getOS(), getArch());
    }

    // distrib: corretto, graalvm,... version: 17, 21,...
    private static String jdkDownloadUrlWindows(String distrib, String version) {
        String urlTemplate = "https://api.foojay.io/disco/v3.0/directuris?distro=%s&javafx_bundled=false&libc_type=c_std_lib&archive_type=zip&operating_system=windows&package_type=jdk&version=%s&architecture=x64&latest=available";
        return String.format(urlTemplate, distrib, version);
    }

    // Returns the foojay url giving the download url of the specified JDK.
    // Visible for testing
    static String jdkDownloadUrlUnix(String distrib, String libcType, String version,
                                             String os, String architecture) {
        String urlTemplate =
                "https://api.foojay.io/disco/v3.0/directuris?distro=" + distrib +
                "&javafx_bundled=false&libc_type=" + libcType +
                "&archive_type=tar.gz" +
                "&operating_system=" + os +
                "&package_type=jdk&version=" + version +
                "&architecture=" + architecture +
                "&latest=available";
        return String.format(urlTemplate, distrib, version);
    }

    private static String getOS() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ENGLISH).replaceAll("[^a-z0-9]+", "");
        if (os.startsWith("mac") || os.startsWith("osx")) {
            return "mac";
        } else if (os.startsWith("linux")) {
            if (Files.exists(Paths.get("/etc/alpine-release"))) {
                return "alpine_linux";
            } else {
                return "linux";
            }
        } else if (os.startsWith("aix")) {
            return "aix";
        } else {
            return "unknown";
        }
    }

    /**
     * Returns the architecture of the running system, named as in the foojay API (e.g. "x64", "aarch64"),
     * or "unknown".
     */
    public static String getArch() {
        String arch = System.getProperty("os.arch").toLowerCase(Locale.ENGLISH).replaceAll("[^a-z0-9]+", "");
        if (arch.matches("^(x8664|amd64|ia32e|em64t|x64)$")) {
            return "x64";
        } else if (arch.matches("^(x8632|x86|i[3-6]86|ia32|x32)$")) {
            return "x32";
        } else if (arch.matches("^(aarch64)$")) {
            return "aarch64";
        } else if (arch.matches("^(arm)$")) {
            return "arm";
        } else if (arch.matches("^(ppc64)$")) {
            return "ppc64";
        } else if (arch.matches("^(ppc64le)$")) {
            return "ppc64le";
        } else if (arch.matches("^(s390x)$")) {
            return "s390x";
        } else if (arch.matches("^(arm64)$")) {
            return "arm64";
        } else if (arch.matches("^(riscv64)$")) {
            return "riscv64";
        } else {
            return "unknown";
        }
    }

}
