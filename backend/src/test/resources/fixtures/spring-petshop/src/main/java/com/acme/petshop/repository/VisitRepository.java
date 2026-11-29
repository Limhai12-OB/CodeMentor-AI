package com.acme.petshop.repository;

import com.acme.petshop.model.Visit;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** Database access for vet visits. */
public interface VisitRepository extends JpaRepository<Visit, Long> {

  List<Visit> findByPetIdOrderByDateDesc(Long petId);
}
