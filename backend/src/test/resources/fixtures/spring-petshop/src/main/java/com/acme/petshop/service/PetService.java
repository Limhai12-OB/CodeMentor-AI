package com.acme.petshop.service;

import com.acme.petshop.model.Owner;
import com.acme.petshop.model.Pet;
import com.acme.petshop.repository.PetRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registers pets for owners and saves them to the database. */
@Service
public class PetService {

  private final PetRepository pets;
  private final OwnerService owners;

  public PetService(PetRepository pets, OwnerService owners) {
    this.pets = pets;
    this.owners = owners;
  }

  /** Adds a new pet to an existing owner and persists it. */
  @Transactional
  public Pet addPet(Long ownerId, Pet pet) {
    Owner owner = owners.find(ownerId);
    owner.addPet(pet);
    return pets.save(pet);
  }

  public List<Pet> petsOf(Long ownerId) {
    owners.find(ownerId);
    return pets.findByOwnerId(ownerId);
  }
}
