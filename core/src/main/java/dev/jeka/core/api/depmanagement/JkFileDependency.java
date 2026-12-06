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

package dev.jeka.core.api.depmanagement;

import java.nio.file.Path;
import java.util.List;

/**
 * A dependency that provides its files directly, without resolution from a repository.
 *
 * @author Jerome Angibaud
 */
public interface JkFileDependency extends JkDependency {

    /**
     * Returns the files provided by this dependency.
     */
    List<Path> getFiles();

}
