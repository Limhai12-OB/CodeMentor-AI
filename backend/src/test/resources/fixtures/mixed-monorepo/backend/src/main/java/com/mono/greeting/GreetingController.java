package com.mono.greeting;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GreetingController {
  private final GreetingService greetings;

  public GreetingController(GreetingService greetings) {
    this.greetings = greetings;
  }

  @GetMapping("/api/greetings")
  public String greet(@RequestParam(required = false) String name) {
    return greetings.greet(name);
  }
}
