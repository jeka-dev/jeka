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

/**
 * JeKa utility classes, holding only static helper methods. They exist to avoid depending on Guava or
 * Apache Commons.
 * <p>
 * Internal to JeKa, not part of its public API: it may change in any release, without notice. Builds and plugins
 * must not use it; IntelliJ flags such uses, from {@link ApiStatus.Internal}.
 */
@ApiStatus.Internal
package dev.jeka.core.internal.utils;

import org.jetbrains.annotations.ApiStatus;
