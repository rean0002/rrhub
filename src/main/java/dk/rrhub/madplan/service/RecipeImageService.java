package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.repository.RecipeImageRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;

/**
 * Rettens ene billede: gem eller erstat, hent og slet. Som alt andet filtreres opslag på det indloggede medlems
 * husstand, så et fremmed id giver 404.
 *
 * Gem sker i tre dele: et billigt tjek af, at opskriften findes i husstanden (så et fremmed id ikke koster CPU),
 * omkodning uden for en transaktion, og til sidst en kort transaktion i {@link RecipeImageStore}, der låser
 * opskriften ({@link RecipeRepository#findForUpdate}) og gemmer. To, der skifter billede på samme tid, kommer derfor
 * efter hinanden: den sidste vinder, og {@code recipe.image_updated_at} passer altid til rækken i
 * {@code recipe_image}. Slet låser også opskriften.
 */
@Service
public class RecipeImageService {

    private final RecipeRepository recipes;
    private final RecipeImageRepository images;
    private final RecipeImageStore store;
    private final CurrentHousehold currentHousehold;
    private final JpegSanitizer sanitizer;
    private final RecipeThumbnails thumbnails;
    private final Clock clock;

    @Autowired
    public RecipeImageService(RecipeRepository recipes, RecipeImageRepository images, RecipeImageStore store,
                              CurrentHousehold currentHousehold, JpegSanitizer sanitizer, RecipeThumbnails thumbnails) {
        this(recipes, images, store, currentHousehold, sanitizer, thumbnails, Clock.systemUTC());
    }

    RecipeImageService(RecipeRepository recipes, RecipeImageRepository images, RecipeImageStore store,
                       CurrentHousehold currentHousehold, JpegSanitizer sanitizer, RecipeThumbnails thumbnails,
                       Clock clock) {
        this.recipes = recipes;
        this.images = images;
        this.store = store;
        this.currentHousehold = currentHousehold;
        this.sanitizer = sanitizer;
        this.thumbnails = thumbnails;
        this.clock = clock;
    }

    /**
     * Tjekker og omkoder billedet og gemmer det på retten. Et gammelt billede erstattes. Bevidst uden
     * {@code @Transactional}: omkodningen må ikke holde en databaseforbindelse.
     *
     * @return den nye imageVersion (epoch-millisekunder), altid større end den forrige
     * @throws NotFoundException (404) hvis opskriften ikke findes i husstanden
     * @see JpegSanitizer#sanitize for 400, 413, 415 og 503
     */
    public long replace(Integer recipeId, byte[] upload) {
        AppUser user = currentHousehold.currentUser();
        Integer householdId = user.getHousehold().getId();
        if (!recipes.existsByIdAndHouseholdId(recipeId, householdId)) {
            throw recipeNotFound();
        }
        JpegSanitizer.CleanJpeg jpeg = sanitizer.sanitize(upload);
        // Opskriften kan være slettet imens; så giver save også 404
        OffsetDateTime version = store.save(recipeId, householdId, jpeg, user.getId(), OffsetDateTime.now(clock));
        return version.toInstant().toEpochMilli();
    }

    /**
     * Billedet og dets version.
     *
     * @throws NotFoundException (404) hvis opskriften ikke findes i husstanden, eller den ikke har et billede
     */
    @Transactional(readOnly = true)
    public StoredImage image(Integer recipeId) {
        return images.findForHousehold(recipeId, currentHousehold.householdId())
                .map(image -> new StoredImage(image.getData(), image.getUploadedAt().toInstant().toEpochMilli()))
                .orElseThrow(RecipeImageService::noImage);
    }

    /**
     * Den lille udgave af billedet (se {@link RecipeThumbnails}) og dens version. Er den allerede i hukommelsen,
     * hentes kun opskriften (husstand og version), ikke selve billedet. Bevidst uden {@code @Transactional}: skaleringen
     * må ikke holde en databaseforbindelse.
     *
     * @throws NotFoundException (404) hvis opskriften ikke findes i husstanden, eller den ikke har et billede
     */
    public StoredImage thumbnail(Integer recipeId) {
        Integer householdId = currentHousehold.householdId();
        Recipe recipe = recipes.findByIdAndHouseholdId(recipeId, householdId)
                .filter(Recipe::hasImage)
                .orElseThrow(RecipeImageService::noImage);
        long version = recipe.getImageUpdatedAt().toInstant().toEpochMilli();
        byte[] cached = thumbnails.cached(recipeId, version);
        if (cached != null) {
            return new StoredImage(cached, version);
        }
        StoredImage full = images.findForHousehold(recipeId, householdId)
                .map(image -> new StoredImage(image.getData(), image.getUploadedAt().toInstant().toEpochMilli()))
                .orElseThrow(RecipeImageService::noImage);
        return new StoredImage(thumbnails.thumbnail(recipeId, full.version(), full::data), full.version());
    }

    /**
     * Fjerner billedet fra retten.
     *
     * @throws NotFoundException (404) hvis opskriften ikke findes i husstanden, eller den ikke har et billede
     */
    @Transactional
    public void delete(Integer recipeId) {
        Recipe recipe = recipes.findForUpdate(recipeId, currentHousehold.householdId())
                .orElseThrow(RecipeImageService::recipeNotFound);
        int deleted = images.deleteImage(recipe.getId());
        if (deleted == 0 && !recipe.hasImage()) {
            throw noImage();
        }
        recipe.imageRemoved();
    }

    static NotFoundException recipeNotFound() {
        return new NotFoundException("Opskriften findes ikke.");
    }

    private static NotFoundException noImage() {
        return new NotFoundException("Opskriften har intet billede.");
    }
}
