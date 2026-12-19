package _dev;

import dev.jeka.core.tool.JkLauncher;
import dev.jeka.core.tool.*;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import dev.jeka.core.tool.builtins.tooling.ide.IntellijKBean;

// The nodejs plugin of this repo: build it first. Elsewhere, use @JkDep("dev.jeka:nodejs-plugin").
@JkDep("../../plugins/plugins.nodejs/jeka-output/dev.jeka.nodejs-plugin.jar")
@JkDep("org.junit.jupiter:junit-jupiter:6.1.3")
class Custom extends KBean {

    @JkPropValue("PATH")
    public String path;

    @JkPostInit(required = true)
    private void postInit(JekasrcKBean jekasrcKBean) {
        jekasrcKBean.setModuleId("dev.jeka:samples-baselib");
    }

    @JkPostInit
    private void postInit(IntellijKBean intellijKBean) {
        intellijKBean.replaceLibByModule("dev.jeka.jeka-core.jar", "dev.jeka.core");
    }

    @JkDoc("Used by sample tests o check if this bean is considered as the default kbean")
    public void ok() {
        System.out.println("ok");
    }

    public void hello() {
        System.err.println("hello");
    }

    public void printPath() {
        System.err.println(path);
    }

    public static void main(String[] args) {
        JkLauncher.kbean(Custom.class, args).hello();
    }

}