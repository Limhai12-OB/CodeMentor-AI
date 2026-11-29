package com.acme.petshop.service;

import com.acme.petshop.model.Pet;
import com.acme.petshop.model.Visit;
import com.acme.petshop.repository.PetRepository;
import com.acme.petshop.repository.VisitRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;

/** Books vet visits for pets. */
@Service
public class VisitService {

  private final VisitRepository visits;
  private final PetRepository pets;
  private final Clock clock;

  public VisitService(VisitRepository visits, PetRepository pets, Clock clock) {
    this.visits = visits;
    this.pets = pets;
    this.clock = clock;
  }

  public Visit book(Long petId, String description) {
    Pet pet = pets.findById(petId).orElseThrow(() -> new NotFoundException("Pet " + petId + " not found"));
    Visit visit = new Visit(pet, LocalDate.now(clock), description);
    return visits.save(visit);
  }

  public List<Visit> history(Long petId) {
    return visits.findByPetIdOrderByDateDesc(petId);
  }
}
