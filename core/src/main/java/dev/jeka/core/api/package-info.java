/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/**
 * The build library of JeKa: the <code>Jk…</code> classes, usable in build code, in KBeans and in other programs.
 * <p>
 * <b>Mutable and immutable classes.</b> The API follows one rule, by kind of object:
 * <ul>
 *     <li><b>Build-structure objects are mutable.</b> They make up the object graph that KBeans and plugins
 *     configure in place: {@link dev.jeka.core.api.project.JkProject} and its parts,
 *     {@link dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver},
 *     {@link dev.jeka.core.api.depmanagement.JkRepo}, processors such as
 *     {@link dev.jeka.core.api.file.JkResourceProcessor} or {@link dev.jeka.core.api.java.JkJavaProcess}.
 *     They are changed with <code>set…</code> and <code>add…</code> methods returning <code>this</code>, so that an
 *     object already in the graph can be adjusted without creating a new one (e.g. add credentials to a repository
 *     the project already holds).</li>
 *     <li><b>Value objects are immutable.</b> {@link dev.jeka.core.api.depmanagement.JkCoordinate},
 *     {@link dev.jeka.core.api.depmanagement.JkVersion}, {@link dev.jeka.core.api.depmanagement.JkModuleId},
 *     {@link dev.jeka.core.api.depmanagement.JkDependencySet}, {@link dev.jeka.core.api.file.JkPathTree},
 *     {@link dev.jeka.core.api.file.JkPathSequence}, {@link dev.jeka.core.api.file.JkPathMatcher}… Their
 *     <code>with…</code>, <code>and…</code> and <code>minus…</code> methods return a new instance.</li>
 * </ul>
 * A class follows one style only: no <code>set…</code> next to <code>with…</code> on the same class.
 */
package dev.jeka.core.api;
