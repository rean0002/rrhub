package dk.rrhub.madplan.controller;

import dk.rrhub.madplan.dto.LineStatusRequest;
import dk.rrhub.madplan.dto.ShoppingListLineRequest;
import dk.rrhub.madplan.dto.ShoppingListLineResponse;
import dk.rrhub.madplan.dto.ShoppingListResponse;
import dk.rrhub.madplan.dto.WeekPath;
import dk.rrhub.madplan.service.ShoppingListService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Ugens indkøbsliste (trin 9). {@code weekStart} er ugens mandag som 2026-11-09. Klienten poller
 * {@code GET ...?sinceRevision=n} og får 204, så længe listen er uændret.
 */
@RestController
public class ShoppingListController {

    private final ShoppingListService service;

    public ShoppingListController(ShoppingListService service) {
        this.service = service;
    }

    /** Hele listen grupperet pr. afdeling, eller 204, hvis den stadig har revisionen {@code sinceRevision}. */
    @GetMapping("/api/weeks/{weekStart}/shopping-list")
    public ResponseEntity<ShoppingListResponse> get(
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
            @RequestParam(required = false) Long sinceRevision) {
        return service.get(WeekPath.weekStart(weekStart), sinceRevision)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** "Opdater liste": genberegner listen ud fra planen og de nuværende opskrifter og varer. */
    @PostMapping("/api/weeks/{weekStart}/shopping-list/regenerate")
    public ShoppingListResponse regenerate(
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart) {
        return service.regenerate(WeekPath.weekStart(weekStart));
    }

    /** En linje tilføjet i hånden. 201 med den nye linje. */
    @PostMapping("/api/weeks/{weekStart}/shopping-list/lines")
    @ResponseStatus(HttpStatus.CREATED)
    public ShoppingListLineResponse addLine(
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
            @Valid @RequestBody ShoppingListLineRequest request) {
        return service.addLine(WeekPath.weekStart(weekStart), request);
    }

    /** Afkrydsning: OPEN, HAVE eller BOUGHT. Seneste tryk vinder. */
    @PatchMapping("/api/shopping-list-lines/{id}")
    public ShoppingListLineResponse changeStatus(@PathVariable Integer id,
                                                 @Valid @RequestBody LineStatusRequest request) {
        return service.changeStatus(id, request.status());
    }

    /** Sletter en manuel linje. En genereret linje giver 409. */
    @DeleteMapping("/api/shopping-list-lines/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteLine(@PathVariable Integer id) {
        service.deleteLine(id);
    }
}
