import { Body, Controller, Get, Param, ParseIntPipe, Post } from "@nestjs/common";
import { CreateProductDto } from "./dto/create-product.dto";
import { Product } from "./product.entity";
import { ProductsService } from "./products.service";

@Controller("products")
export class ProductsController {
  constructor(private readonly products: ProductsService) {}

  @Get()
  findAll(): Product[] {
    return this.products.findAll();
  }

  @Get(":id")
  findOne(@Param("id", ParseIntPipe) id: number): Product {
    return this.products.findOne(id);
  }

  @Post()
  create(@Body() dto: CreateProductDto): Product {
    return this.products.create(dto);
  }
}
