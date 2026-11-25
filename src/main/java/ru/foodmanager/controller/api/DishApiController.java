package ru.foodmanager.controller.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ru.foodmanager.dto.DishDraftRequest;
import ru.foodmanager.dto.DishVersionView;
import ru.foodmanager.service.DishAdminService;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/dishes")
class DishApiController {
    private final DishAdminService dishes;

    DishApiController(DishAdminService dishes) {
        this.dishes = dishes;
    }

    @PostMapping
    ResponseEntity<DishAdminService.CreatedDraft> create(@Valid @RequestBody CreateDishRequest request) {
        var draft = dishes.create(request.code(), request.recipe());
        return ResponseEntity.created(URI.create("/api/v1/admin/dishes/" + draft.dishId())).body(draft);
    }

    @PostMapping("/{id}/versions")
    ResponseEntity<DishAdminService.CreatedDraft> createVersion(@PathVariable UUID id,
                                                                @Valid @RequestBody DishDraftRequest recipe) {
        var draft = dishes.createVersion(id, recipe);
        return ResponseEntity.created(URI.create("/api/v1/admin/dishes/" + id)).body(draft);
    }

    @PutMapping("/{id}/versions/{versionId}")
    DishVersionView replace(@PathVariable UUID id, @PathVariable UUID versionId,
                                        @RequestParam long lockVersion, @Valid @RequestBody DishDraftRequest recipe) {
        if (lockVersion < 0) throw new IllegalArgumentException();
        return dishes.replace(id, versionId, lockVersion, recipe);
    }

    @GetMapping("/{id}")
    DishAdminService.DishDetails read(@PathVariable UUID id) {
        return dishes.read(id);
    }

    @PostMapping("/{id}/versions/{versionId}/publish")
    DishVersionView publish(@PathVariable UUID id, @PathVariable UUID versionId,
                                        @RequestParam long lockVersion) {
        if (lockVersion < 0) throw new IllegalArgumentException();
        return dishes.publish(id, versionId, lockVersion);
    }

    @PostMapping("/{id}/versions/{versionId}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void archive(@PathVariable UUID id, @PathVariable UUID versionId) {
        dishes.archive(id, versionId);
    }

    @DeleteMapping("/{id}/versions/{versionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteDraft(@PathVariable UUID id, @PathVariable UUID versionId, @RequestParam long lockVersion) {
        if (lockVersion < 0) throw new IllegalArgumentException();
        dishes.deleteDraft(id, versionId, lockVersion);
    }

    record CreateDishRequest(@NotNull @Pattern(regexp = "[a-z0-9_]{1,64}") String code,
                             @NotNull @Valid DishDraftRequest recipe) {}
}
