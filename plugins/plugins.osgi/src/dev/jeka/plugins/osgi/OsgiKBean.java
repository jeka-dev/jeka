/*
 * Copyright 2014-2026  the original author or authors.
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
package dev.jeka.plugins.osgi;

import dev.jeka.core.api.depmanagement.JkDepSuggest;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.tool.JkMultiValue;
import dev.jeka.core.tool.JkPostInit;
import dev.jeka.core.tool.KBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;

@JkDoc("Adds the OSGi bundle headers to the jar manifest, computed with bnd.\n" +
        "Bnd instructions are read from '@osgi.instructions.<name>' properties, e.g. " +
        "'@osgi.instructions.Export-Package=!com.acme.internal.*,com.acme.*'.\n" +
        "Bundle-SymbolicName defaults to the module id ('group.name'), Bundle-Version to the project version " +
        "('-SNAPSHOT' becomes '.SNAPSHOT').\n" +
        "The headers are computed right after the jar creation, and not again while the jar is up to date.")
@JkDocUrl("https://github.com/jeka-dev/jeka/tree/master/plugins/plugins.osgi")
public class OsgiKBean extends KBean {

    @JkDoc("Bnd instructions, as '@osgi.instructions.Import-Package=!org.junit.*,*'. Keys are manifest headers " +
            "(Export-Package, Import-Package, Bundle-Name, ...) or bnd directives (-exportcontents, ...). " +
            "See https://bnd.bndtools.org/chapters/825-instructions-ref.html")
    public final JkMultiValue<String> instructions = JkMultiValue.of(String.class);

    @JkDoc("Version of bndlib to use.")
    @JkDepSuggest(versionOnly = true, hint = JkOsgi.BNDLIB_MODULE)
    public String bndVersion = JkOsgi.DEFAULT_BND_VERSION;

    @JkDoc("Adds the OSGi headers to the main jar of the project, right after its creation.")
    @JkPostInit
    private void postInit(ProjectKBean projectKBean) {
        JkOsgi osgi = JkOsgi.of(projectKBean.project.dependencyResolver).setBndVersion(bndVersion);
        instructions.getEntries().forEach(entry -> osgi.setInstruction(entry.getKey(), entry.getValue()));
        osgi.configure(projectKBean.project);
    }

}
