package com.acme.petshop.service;

/** Thrown when an owner or pet doesn't exist. */
public class NotFoundException extends RuntimeException {

  public NotFoundException(String message) {
    super(message);
  }
}
