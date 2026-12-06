package dev.jeka.core.api.kotlin;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkKotlinCompilerOptionsTest {

    @Test
    void getPluginOptions_returnsAddedPluginOptions() {
        JkKotlinCompiler compiler = JkKotlinCompiler.ofCommand("kotlinc")
                .addOption("-verbose")
                .addPluginOption("org.jetbrains.kotlin.allopen", "annotation", "my.Ann");
        assertEquals(List.of("-P", "plugin:org.jetbrains.kotlin.allopen:annotation=my.Ann"),
                compiler.getPluginOptions());
    }
}
