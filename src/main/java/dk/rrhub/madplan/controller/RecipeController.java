package dk.rrhub.madplan.controller;

import dk.rrhub.madplan.dto.FavoriteRequest;
import dk.rrhub.madplan.dto.RecipeDetail;
import dk.rrhub.madplan.dto.RecipeParseRequest;
import dk.rrhub.madplan.dto.RecipeParseResponse;
import dk.rrhub.madplan.dto.RecipeRequest;
import dk.rrhub.madplan.dto.RecipeSplitRequest;
import dk.rrhub.madplan.dto.RecipeSplitResponse;
import dk.rrhub.madplan.dto.RecipeSummary;
import dk.rrhub.madplan.dto.Texts;
import dk.rrhub.madplan.service.RecipeService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/**
 * Opskrifter: forhåndsvisning ({@code POST /api/recipes/parse}), opdeling af en hel tekst
 * ({@code POST /api/recipes/split}), liste, hent, opret, ret, favorit og slet.
 * Et id fra en anden husstand giver 404.
 */
@RestController
@RequestMapping("/api/recipes")
public class RecipeController {

    private final RecipeService service;

    public RecipeController(RecipeService service) {
        this.service = service;
    }

    @PostMapping("/parse")
    public RecipeParseResponse parse(@Valid @RequestBody RecipeParseRequest request) {
        return RecipeParseResponse.of(request.name(), service.parse(request.ingredientsText(), request.stepsText()));
    }

    /** Trin 6g: en hel indsat tekst (fx fra TikTok) delt i navn, portioner og formularens tre felter. */
    @PostMapping("/split")
    public RecipeSplitResponse split(@Valid @RequestBody RecipeSplitRequest request) {
        return RecipeSplitResponse.of(service.split(request.text()));
    }

    @GetMapping
    public List<RecipeSummary> list(@RequestParam(required = false) String q,
                                    @RequestParam(required = false) Boolean favorite) {
        q = Texts.searchQuery(q, 150);
        return service.search(q, favorite);
    }

    @GetMapping("/{id}")
    public RecipeDetail get(@PathVariable Integer id) {
        return service.get(id);
    }

    @PostMapping
    public ResponseEntity<RecipeDetail> create(@Valid @RequestBody RecipeRequest request) {
        RecipeDetail recipe = service.create(request);
        return ResponseEntity.created(URI.create("/api/recipes/" + recipe.id())).body(recipe);
    }

    @PutMapping("/{id}")
    public RecipeDetail update(@PathVariable Integer id, @Valid @RequestBody RecipeRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/{id}/favorite")
    public RecipeSummary favorite(@PathVariable Integer id, @Valid @RequestBody FavoriteRequest request) {
        return service.setFavorite(id, request.favorite());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Integer id) {
        service.delete(id);
    }
}
