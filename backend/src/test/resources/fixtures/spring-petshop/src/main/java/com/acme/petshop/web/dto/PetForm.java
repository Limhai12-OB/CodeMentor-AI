package com.acme.petshop.web.dto;

import com.acme.petshop.model.Pet;
import com.acme.petshop.model.PetType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** Data submitted to register a pet. */
public record PetForm(@NotBlank String name, @NotNull PetType type, LocalDate birthDate) {

  public Pet toPet() {
    Pet pet = new Pet();
    pet.setName(name);
    pet.setType(type);
    pet.setBirthDate(birthDate);
    return pet;
  }
}
