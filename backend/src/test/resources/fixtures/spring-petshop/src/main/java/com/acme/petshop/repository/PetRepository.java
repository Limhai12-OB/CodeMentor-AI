package com.acme.petshop.repository;

import com.acme.petshop.model.Pet;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Saves pets to the database and loads them by owner. */
public interface PetRepository extends JpaRepository<Pet, Long> {

  List<Pet> findByOwnerId(Long ownerId);
}
