package com.acme.petshop.web;

import com.acme.petshop.model.Pet;
import com.acme.petshop.service.PetService;
import com.acme.petshop.web.dto.PetForm;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for an owner's pets. */
@RestController
@RequestMapping("/api/owners/{ownerId}/pets")
public class PetController {

  private final PetService pets;

  public PetController(PetService pets) {
    this.pets = pets;
  }

  @GetMapping
  public List<Pet> list(@PathVariable Long ownerId) {
    return pets.petsOf(ownerId);
  }

  @PostMapping
  public Pet add(@PathVariable Long ownerId, @Valid @RequestBody PetForm form) {
    return pets.addPet(ownerId, form.toPet());
  }
}
