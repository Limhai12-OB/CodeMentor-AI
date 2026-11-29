package com.acme.petshop.web.dto;

import com.acme.petshop.model.Owner;

/** Owner as returned by the API. */
public record OwnerDto(Long id, String firstName, String lastName, String city) {

  public static OwnerDto from(Owner owner) {
    return new OwnerDto(owner.getId(), owner.getFirstName(), owner.getLastName(), owner.getCity());
  }
}
