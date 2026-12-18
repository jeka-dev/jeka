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
 * Dependencies, repositories, versions and their resolution.
 * <p>
 * Two styles, one per kind of object:
 * <ul>
 *     <li>Objects making up the build structure, as {@link dev.jeka.core.api.depmanagement.JkRepo} or
 *     {@link dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver}, are mutable: they are changed with
 *     <code>set…</code> / <code>add…</code> methods returning <code>this</code>, so that a repository already configured,
 *     from properties or by a project, can be adjusted in place (e.g. to add credentials).</li>
 *     <li>Value objects, as {@link dev.jeka.core.api.depmanagement.JkCoordinate},
 *     {@link dev.jeka.core.api.depmanagement.JkVersion}, {@link dev.jeka.core.api.depmanagement.JkModuleId} or
 *     {@link dev.jeka.core.api.depmanagement.JkDependencySet}, are immutable: <code>with…</code>, <code>and…</code>
 *     and <code>minus…</code> methods return a new instance.</li>
 * </ul>
 * A class follows one style only.
 */
package dev.jeka.core.api.depmanagement;
