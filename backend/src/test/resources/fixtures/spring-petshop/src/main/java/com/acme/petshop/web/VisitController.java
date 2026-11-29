package com.acme.petshop.web;

import com.acme.petshop.model.Visit;
import com.acme.petshop.service.VisitService;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for vet visits. */
@RestController
public class VisitController {

  private final VisitService visits;

  public VisitController(VisitService visits) {
    this.visits = visits;
  }

  @GetMapping("/api/pets/{petId}/visits")
  public List<Visit> history(@PathVariable Long petId) {
    return visits.history(petId);
  }

  @PostMapping("/api/pets/{petId}/visits")
  public Visit book(@PathVariable Long petId, @RequestBody String description) {
    return visits.book(petId, description);
  }
}
