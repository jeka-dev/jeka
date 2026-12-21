package dev.jeka.samples.owasp;

import org.apache.commons.text.StringSubstitutor;

import java.util.Map;

public class Templates {

    public static String render(String template, Map<String, String> values) {
        return new StringSubstitutor(values).replace(template);
    }

}
