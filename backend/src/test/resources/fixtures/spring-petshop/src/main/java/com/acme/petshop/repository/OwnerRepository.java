package com.acme.petshop.repository;

import com.acme.petshop.model.Owner;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Database access for owners. */
public interface OwnerRepository extends JpaRepository<Owner, Long> {

  List<Owner> findByLastNameContainingIgnoreCase(String lastName);
}
