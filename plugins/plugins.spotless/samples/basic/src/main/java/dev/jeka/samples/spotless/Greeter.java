/* Copyright (c) the Spotless sample authors. Licensed under the Apache License, Version 2.0. */
package dev.jeka.samples.spotless;

import java.util.List;
import java.util.stream.Collectors;

public class Greeter {

  public static String greet(List<String> names) {
    return names.stream().map(name -> "Hello " + name).collect(Collectors.joining(", "));
  }

  public static void main(String[] args) {
    System.out.println(greet(List.of(args)));
  }
}
