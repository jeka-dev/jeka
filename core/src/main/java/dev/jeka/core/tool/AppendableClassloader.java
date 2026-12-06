/*
 * Copyright 2014-2025  the original author or authors.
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

package dev.jeka.core.tool;

import dev.jeka.core.api.file.JkPathSequence;

import java.net.URLClassLoader;
import java.util.Arrays;

/**
 * Class loader to which entries can be added after creation. It is set as the context class loader to run KBeans.
 */
class AppendableClassloader extends URLClassLoader {

    AppendableClassloader(JkPathSequence pathSequence) {
        super(pathSequence.toUrls());
    }

    void addURLs(JkPathSequence pathSequence) {
        Arrays.stream(pathSequence.toUrls()).forEach(this::addURL);
    }

    static void append(JkPathSequence pathSequence) {
        AppendableClassloader appendableClassloader =
                (AppendableClassloader) Thread.currentThread().getContextClassLoader();
        appendableClassloader.addURLs(pathSequence);
    }
}
