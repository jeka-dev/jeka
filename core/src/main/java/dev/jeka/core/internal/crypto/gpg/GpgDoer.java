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

package dev.jeka.core.internal.crypto.gpg;

import dev.jeka.core.api.depmanagement.JkCoordinateFileProxy;
import dev.jeka.core.api.file.JkPathSequence;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.internal.java.ChildFirstClassLoader;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.ReflectUtils;

import java.util.Optional;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;

/**
 * Not part of the public API: performs GnuPG operations, using a Bouncy Castle based implementation.
 * Bouncy Castle is downloaded on first use, if not already on the classpath.
 */
public interface GpgDoer {

    /**
     * Returns <code>true</code> if the signature file is a valid signature of the specified file, according to
     * the public keys of the specified public ring.
     */
    boolean verify(Path fileToVerify, Path signatureFile,
                   Path publicRingPath);

    /**
     * Signs the content of the input stream with a key of the specified secret ring, and writes the armored
     * signature to the output stream.
     *
     * @param keyName The name of the key to use. Can be empty if the secret ring contains a single key.
     */
    void sign(InputStream streamToSign, OutputStream signatureStream,
              Path secretRingPath, String keyName, char[] pass);

    /**
     * Signs the content of the input stream with the specified armored secret key, and writes the armored
     * signature to the output stream.
     */
    void sign(InputStream streamToSign, OutputStream signatureStream,
              String asciiKey, char[] keyPassphrase);

    /**
     * Returns the implementation, downloading Bouncy Castle from the repositories defined in the specified
     * properties if needed. The instance is cached.
     */
    static GpgDoer of(JkProperties properties) {
        return Cache.get(properties);
    }

    /**
     * Holds the cached implementation instance.
     */
    class Cache {

        private Cache() {
        }

        private static GpgDoer CACHED_INSTANCE;

        private static GpgDoer get(JkProperties properties) {
            if (CACHED_INSTANCE != null) {
                return CACHED_INSTANCE;
            }
            String implClass = "dev.jeka.core.internal.crypto.gpg.embedded.bc.BcGpgDoer";
            Optional<Class<GpgDoer>> currentClass = JkClassLoader.ofCurrent().findClass(implClass);
            if (currentClass.isPresent()) {
                return ReflectUtils.invokeStaticMethod(currentClass.get(), "of");
            }
            // Same version as the jars of core/libs/compile-only. Downloads are not transitive:
            // list here every dependency of bcpg-jdk18on (bcprov and bcutil).
            String bouncyCastleVersion = "1.87";
            JkCoordinateFileProxy bcProviderJar = JkCoordinateFileProxy.ofStandardRepos(properties,
                    "org.bouncycastle:bcprov-jdk18on:" + bouncyCastleVersion);
            JkCoordinateFileProxy bcUtilJar = JkCoordinateFileProxy.ofStandardRepos(properties,
                    "org.bouncycastle:bcutil-jdk18on:" + bouncyCastleVersion);
            JkCoordinateFileProxy bcOpenPgpApiJar = JkCoordinateFileProxy.ofStandardRepos(properties,
                    "org.bouncycastle:bcpg-jdk18on:" + bouncyCastleVersion);

            JkPathSequence paths = JkPathSequence.of(bcProviderJar.get(), bcUtilJar.get(), bcOpenPgpApiJar.get());

            ClassLoader classLoader = ChildFirstClassLoader.of(paths, GpgDoer.class.getClassLoader());
            Class<GpgDoer> clazz = JkClassLoader.of(classLoader).load(implClass);
            CACHED_INSTANCE = ReflectUtils.invokeStaticMethod(clazz, "of");
            return CACHED_INSTANCE;
        }

    }

}
