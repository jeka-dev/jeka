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

package dev.jeka.core.api.crypto.gpg;

import dev.jeka.core.internal.crypto.gpg.GpgDoer;
import dev.jeka.core.api.crypto.JkSigner;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.SystemUtils;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;

/**
 * Provides methods for signing data with GnuPG.
 *
 * @author Jerome Angibaud
 */
public final class JkGpgSigner implements JkSigner {

    private static final String PASSPHRASE_PROP = "jeka.gpg.passphrase";

    private static final String SECRET_KEY_PROP = "jeka.gpg.secret-key";

    private static final Path USER_HOME = Paths.get(System.getProperty("user.home"));

    private static final GpgDoer INTERNAL_GPG_DOER =
            GpgDoer.of(JkProperties.ofStandardProperties());

    private final Path secretRingPath;  // if the key is contained in a file

    private final String keyName; // if the key is contained in a file

    private final String asciiKey; // if key is passed as an asc string

    private final String passphrase;

    private JkGpgSigner(Path secretRingPath, String passphrase, String keyName, String asciiKey) {
        super();
        this.secretRingPath = secretRingPath;
        this.passphrase = passphrase;
        this.keyName = keyName;
        this.asciiKey = asciiKey;
    }

    /**
     * Creates a new instance of {@link JkGpgSigner} with the specified secret ring, passphrase, and key name.
     *
     * @param secRing    the path to the secret ring file
     * @param passphrase the passphrase of the secret key
     * @param keyName    the name of the key to use within the secret ring file.
     *                   Can be empty if secRing contains a single key.
     */
    public static JkGpgSigner ofSecretRing(Path secRing, String passphrase, String keyName) {
        return new JkGpgSigner(secRing, passphrase, keyName, null);
    }

    /**
     * Creates a {@link JkGpgSigner} with the specified secret key ring, assuming the secret ring
     * contains a single key.
     */
    public static JkGpgSigner ofSecretRing(Path secRing, String password) {
        return ofSecretRing(secRing, password, "");
    }

    /**
     * Creates a new instance of {@link JkGpgSigner} with the specified ascii key and passphrase.
     *
     * @param asciiKey The armored secret key to use for signing, generally obtained by exporting a key in asc format.
     * @param passphrase The passphrase protecting the armored key.
     */
    public static JkGpgSigner ofAsciiKey(String asciiKey, String passphrase) {
        return new JkGpgSigner(null, passphrase, null, asciiKey);
    }

    /**
     * Creates a {@link JkGpgSigner} for a standard project.
     * <p>
     * The secret ring is <code>[baseDir]/gpg/secring.gpg</code> if it exists, otherwise the default GnuPG
     * secret ring (see {@link #getDefaultGpgSecretRingPath()}). The passphrase is read from the
     * <code>jeka.gpg.passphrase</code> system property or the <code>JEKA_GPG_PASSPHRASE</code> environment variable,
     * and defaults to empty. The secret ring is expected to contain a single key.
     * </p>
     *
     * @param baseDir the base directory of the project
     */
    public static JkGpgSigner ofStandardProject(Path baseDir) {
        Path localSec = baseDir.resolve("gpg/secring.gpg");
        Path sec = PathUtils.firstExisting(localSec, JkGpgSigner.getDefaultGpgSecretRingPath());
        if (sec == null) {
            sec = JkGpgSigner.getDefaultGpgSecretRingPath();
        }
        String secretKeyPassword = Objects.requireNonNullElse(System.getProperty(PASSPHRASE_PROP),
                Objects.requireNonNullElse(System.getenv("JEKA_GPG_PASSPHRASE"), ""));
        return JkGpgSigner.ofSecretRing(sec, secretKeyPassword, "");
    }

    /**
     * Creates a {@link JkGpgSigner} using an armored key given by system properties or environment variables.<br/>
     * The armored secret key is read from the <code>jeka.gpg.secret-key</code> system property or the
     * <code>JEKA_GPG_SECRET_KEY</code> environment variable.<br/>
     * The passphrase is read from the <code>jeka.gpg.passphrase</code> system property or the
     * <code>JEKA_GPG_PASSPHRASE</code> environment variable.<br/>
     * If no key is found, the signer is created anyway, and fails when signing.
     *
     * @see #ofProperties(JkProperties) to read them from property files too.
     */
    public static JkGpgSigner ofStandardProperties() {
        return ofProperties(JkProperties.ofSysPropsThenEnv());
    }

    /**
     * Creates a {@link JkGpgSigner} using an armored key given by the <code>jeka.gpg.secret-key</code> and
     * <code>jeka.gpg.passphrase</code> properties. With the properties of a runbase, they can be given by
     * system properties, environment variables (<code>JEKA_GPG_SECRET_KEY</code>, <code>JEKA_GPG_PASSPHRASE</code>),
     * or the property files.<br/>
     * If no key is found, the signer is created anyway, and fails when signing.
     */
    public static JkGpgSigner ofProperties(JkProperties properties) {
        String unset = "-- unset --";
        String asciikey = Objects.requireNonNullElse(properties.get(SECRET_KEY_PROP), unset);
        String secretKeyPassword = Objects.requireNonNullElse(properties.get(PASSPHRASE_PROP), unset);
        if (unset.equals(asciikey)) {
            JkLog.verbose("No signing key was found in JEKA_GPG_SECRET_KEY or jeka.gpg.secret-key properties");
            JkLog.verbose("No passphrase was found in JEKA_GPG_PASSPHRASE or jeka.gpg.passphrase properties");
        }
        return JkGpgSigner.ofAsciiKey(asciikey, secretKeyPassword);
    }

    /**
     * Creates a {@link JkGpgSigner} using the secret ring at the default GnuPG location.
     *
     * @param password The passphrase of the secret key.
     * @param keyName Can be empty if the secret ring contains a single key.
     */
    public static JkGpgSigner ofDefaultGnuPg(String password, String keyName) {
        return ofSecretRing(getDefaultGpgSecretRingPath(), password, keyName);
    }

    /**
     * Returns the default path of the GnuPG secret ring file, in the user home.
     */
    public static Path getDefaultGpgSecretRingPath() {
        if (SystemUtils.IS_WINDOWS) {
            return USER_HOME.resolve("AppData/Roaming/gnupg/secring.gpg");
        }
        return USER_HOME.resolve(".gnupg/secring.gpg");
    }

    /**
     * Returns the secret ring of this signer, or <code>null</code> if it signs with an armored key.
     */
    public Path getSecretRingPath() {
        return secretRingPath;
    }

    @Override
    public void sign(InputStream streamToSign, OutputStream signatureStream) {
        if (this.asciiKey != null) {
            INTERNAL_GPG_DOER.sign(streamToSign, signatureStream, asciiKey, passwordAsCharArray());
            return;
        }
        assertSecretRingExist();
        INTERNAL_GPG_DOER.sign(streamToSign, signatureStream, secretRingPath, keyName, passwordAsCharArray());
    }

    private char[] passwordAsCharArray() {
        return passphrase == null ? new char[0] : passphrase.toCharArray();
    }

    private void assertSecretRingExist() {
        AssertUtils.state(secretRingPath != null, "%s", "You must supply a public ring file (as secring.gpg) " +
                "to verify file signatures");
        AssertUtils.state(Files.exists(secretRingPath), "Specified public ring file %s not found.", secretRingPath);
    }

    @Override
    public String toString() {
        if (this.keyName == null) {
            return "GPG Signer";
        }
        return "GPG Signer (keyName=" + keyName + ")";
    }
}
