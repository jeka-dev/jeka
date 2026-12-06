package dev.jeka.samples.jib;

import com.google.gson.Gson;

/**
 * The JSON answered by the server. Gson is there so that the image has a dependency layer.
 */
public record Greeting(String message, String javaVersion) {

    private static final Gson GSON = new Gson();

    static Greeting of(String greeting) {
        String message = greeting == null || greeting.isBlank() ? "Hello" : greeting;
        return new Greeting(message, Runtime.version().toString());
    }

    String toJson() {
        return GSON.toJson(this);
    }

}
