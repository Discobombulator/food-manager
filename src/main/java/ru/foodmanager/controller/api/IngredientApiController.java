package ru.foodmanager.controller.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ru.foodmanager.service.IngredientAdminService;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/ingredients")
class IngredientApiController {
    private final IngredientAdminService ingredients;

    IngredientApiController(IngredientAdminService ingredients) {
        this.ingredients = ingredients;
    }

    @PostMapping
    ResponseEntity<IngredientAdminService.Details> create(@Valid @RequestBody Create request) {
        var result = ingredients.create(request.code(), request.fields());
        return ResponseEntity.created(URI.create("/api/v1/admin/ingredients/" + result.ingredient().id())).body(result);
    }

    @GetMapping("/{id}")
    IngredientAdminService.Details read(@PathVariable UUID id) {
        return ingredients.read(id);
    }

    @PutMapping("/{id}")
    IngredientAdminService.Details update(@PathVariable UUID id, @Valid @RequestBody IngredientAdminService.Fields fields) {
        return ingredients.update(id, fields);
    }

    @PostMapping("/{id}/prices")
    @ResponseStatus(HttpStatus.CREATED)
    void addPrice(@PathVariable UUID id, @Valid @RequestBody IngredientAdminService.NewPrice price) {
        ingredients.addPrice(id, price);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID id) {
        ingredients.remove(id);
    }

    record Create(@NotNull @Pattern(regexp = "[a-z0-9_]{1,64}") String code,
                  @NotNull @Valid IngredientAdminService.Fields fields) {}
}
