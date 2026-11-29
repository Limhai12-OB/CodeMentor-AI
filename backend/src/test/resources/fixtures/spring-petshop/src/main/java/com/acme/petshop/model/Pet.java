package com.acme.petshop.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** A pet that belongs to one owner and has a history of visits. */
@Entity
public class Pet extends BaseEntity {

  private String name;
  private LocalDate birthDate;

  @Enumerated(EnumType.STRING)
  private PetType type;

  @ManyToOne private Owner owner;

  @OneToMany(mappedBy = "pet")
  private List<Visit> visits = new ArrayList<>();

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public LocalDate getBirthDate() {
    return birthDate;
  }

  public void setBirthDate(LocalDate birthDate) {
    this.birthDate = birthDate;
  }

  public PetType getType() {
    return type;
  }

  public void setType(PetType type) {
    this.type = type;
  }

  public Owner getOwner() {
    return owner;
  }

  public void setOwner(Owner owner) {
    this.owner = owner;
  }

  public List<Visit> getVisits() {
    return visits;
  }
}
