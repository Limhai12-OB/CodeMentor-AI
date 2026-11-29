package com.acme.petshop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.acme.petshop.model.Owner;
import com.acme.petshop.model.Pet;
import com.acme.petshop.repository.PetRepository;
import org.junit.jupiter.api.Test;

class PetServiceTest {

  @Test
  void addPetLinksTheOwnerAndSaves() {
    PetRepository repo = mock(PetRepository.class);
    OwnerService owners = mock(OwnerService.class);
    Owner owner = new Owner();
    when(owners.find(1L)).thenReturn(owner);
    Pet pet = new Pet();
    when(repo.save(pet)).thenReturn(pet);
    PetService service = new PetService(repo, owners);
    assertThat(service.addPet(1L, pet).getOwner()).isSameAs(owner);
  }
}
