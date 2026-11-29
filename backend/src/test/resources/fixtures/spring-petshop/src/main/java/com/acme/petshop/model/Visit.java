package com.acme.petshop.model;

import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import java.time.LocalDate;

/** A visit of a pet to the vet. */
@Entity
public class Visit extends BaseEntity {

  private LocalDate date;
  private String description;

  @ManyToOne private Pet pet;

  public Visit() {}

  public Visit(Pet pet, LocalDate date, String description) {
    this.pet = pet;
    this.date = date;
    this.description = description;
  }

  public LocalDate getDate() {
    return date;
  }

  public String getDescription() {
    return description;
  }

  public Pet getPet() {
    return pet;
  }
}
