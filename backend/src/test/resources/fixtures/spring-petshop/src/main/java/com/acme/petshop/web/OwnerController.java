package com.acme.petshop.web;

import com.acme.petshop.model.Owner;
import com.acme.petshop.service.OwnerService;
import com.acme.petshop.web.dto.OwnerDto;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for owners. */
@RestController
@RequestMapping("/api/owners")
public class OwnerController {

  private final OwnerService owners;

  public OwnerController(OwnerService owners) {
    this.owners = owners;
  }

  @GetMapping
  public List<OwnerDto> list(@RequestParam(required = false) String lastName) {
    return owners.search(lastName).stream().map(OwnerDto::from).toList();
  }

  @GetMapping("/{id}")
  public OwnerDto get(@PathVariable Long id) {
    return OwnerDto.from(owners.find(id));
  }

  @PostMapping
  public OwnerDto create(@RequestBody Owner owner) {
    return OwnerDto.from(owners.save(owner));
  }
}
