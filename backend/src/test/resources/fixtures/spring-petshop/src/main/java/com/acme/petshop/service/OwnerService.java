package com.acme.petshop.service;

import com.acme.petshop.model.Owner;
import com.acme.petshop.repository.OwnerRepository;
import java.util.List;
import org.springframework.stereotype.Service;

/** Business operations on owners. */
@Service
public class OwnerService {

  private final OwnerRepository owners;

  public OwnerService(OwnerRepository owners) {
    this.owners = owners;
  }

  public List<Owner> search(String lastName) {
    if (lastName == null || lastName.isBlank()) {
      return owners.findAll();
    }
    return owners.findByLastNameContainingIgnoreCase(lastName);
  }

  public Owner find(Long id) {
    return owners.findById(id).orElseThrow(() -> new NotFoundException("Owner " + id + " not found"));
  }

  public Owner save(Owner owner) {
    return owners.save(owner);
  }
}
