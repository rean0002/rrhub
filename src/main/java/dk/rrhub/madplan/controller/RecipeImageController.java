package dk.rrhub.madplan.controller;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.madplan.dto.ImageVersionResponse;
import dk.rrhub.madplan.service.RecipeImageService;
import dk.rrhub.madplan.service.StoredImage;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/**
 * Rettens billede: gem eller erstat ({@code PUT}, multipart med feltet {@code image}), hent og slet. Filens navn og
 * Content-Type bruges aldrig; servicen ser kun på indholdet, og svaret er altid {@code image/jpeg}.
 *
 * {@code GET} med {@code ?v=} lig billedets nuværende version (opskriftens imageVersion) må caches i et år af
 * browseren (kun privat), fordi adressen får en ny {@code ?v=}, når billedet skiftes. Uden {@code v}, eller med en
 * gammel eller forkert, svarer serveren med det nuværende billede og {@code private, no-cache}, så et forkert
 * billede aldrig bliver låst fast i cachen under en adresse.
 *
 * {@code GET ...?size=thumb} giver en lille udgave (højst {@link dk.rrhub.madplan.service.RecipeThumbnails#MAX_SIDE}
 * px) til opskriftslisten og ugeplanen, med samme adgangskrav og cache-regler. Andre værdier af {@code size} giver 400.
 */
@RestController
@RequestMapping("/api/recipes/{id}/image")
public class RecipeImageController {

    // Præcis som i plan-v1. Spring Securitys "no-store" sættes ikke, når svaret selv har Cache-Control
    static final String CACHE_ONE_YEAR_PRIVATE = "private, max-age=31536000, immutable";
    static final String CACHE_REVALIDATE_PRIVATE = "private, no-cache";

    private final RecipeImageService service;

    public RecipeImageController(RecipeImageService service) {
        this.service = service;
    }

    @PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImageVersionResponse replace(@PathVariable Integer id, @RequestPart("image") MultipartFile image)
            throws IOException {
        return new ImageVersionResponse(service.replace(id, image.getBytes()));
    }

    static final String THUMB = "thumb";

    @GetMapping
    public ResponseEntity<byte[]> get(@PathVariable Integer id, @RequestParam(required = false) Long v,
                                      @RequestParam(required = false) String size) {
        if (size != null && !THUMB.equals(size)) {
            throw new InvalidInputException("size", "Ukendt billedstørrelse.");
        }
        StoredImage image = size == null ? service.image(id) : service.thumbnail(id);
        boolean currentVersion = v != null && v == image.version();
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .header(HttpHeaders.CACHE_CONTROL, currentVersion ? CACHE_ONE_YEAR_PRIVATE : CACHE_REVALIDATE_PRIVATE)
                .header("X-Content-Type-Options", "nosniff")
                // Vises i siden, aldrig som download med et filnavn
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(image.data());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Integer id) {
        service.delete(id);
    }
}
