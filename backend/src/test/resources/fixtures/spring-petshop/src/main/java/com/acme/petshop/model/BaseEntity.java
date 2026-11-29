package com.acme.petshop.model;

import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;

/** Common identifier of all persisted entities. */
@MappedSuperclass
public abstract class BaseEntity {

  @Id @GeneratedValue private Long id;

  public Long getId() {
    return id;
  }

  public boolean isNew() {
    return id == null;
  }
}
