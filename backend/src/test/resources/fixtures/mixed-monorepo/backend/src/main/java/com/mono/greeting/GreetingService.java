package com.mono.greeting;

import org.springframework.stereotype.Service;

/** Builds greetings. */
@Service
public class GreetingService {
  public String greet(String name) {
    return "Hello, " + (name == null || name.isBlank() ? "world" : name) + "!";
  }
}
