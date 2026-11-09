package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.repository.RecipeImageRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

/**
 * Den korte transaktion, der gemmer et billede, som allerede er tjekket og omkodet. Egen klasse, så
 * {@link RecipeImageService#replace} kan omkode uden for transaktionen (ingen databaseforbindelse eller lås holdes,
 * mens CPU'en arbejder), og så {@code @Transactional} virker (Spring-proxyen springes over ved kald i samme klasse).
 */
@Component
public class RecipeImageStore {

    private final RecipeRepository recipes;
    private final RecipeImageRepository images;

    public RecipeImageStore(RecipeRepository recipes, RecipeImageRepository images) {
        this.recipes = recipes;
        this.images = images;
    }

    /**
     * Låser opskriften (så samtidige uploads kommer efter hinanden, og den sidste vinder), gemmer billedet med en
     * upsert og sætter {@code recipe.image_updated_at}. {@code recipe_image.uploaded_at} får samme værdi, så GET kan
     * se billedets version uden at hente opskriften.
     *
     * @return den nye version
     * @throws NotFoundException (404) hvis opskriften er slettet eller ikke hører til husstanden
     */
    @Transactional
    public OffsetDateTime save(Integer recipeId, Integer householdId, JpegSanitizer.CleanJpeg jpeg,
                               Integer uploadedBy, OffsetDateTime now) {
        Recipe recipe = recipes.findForUpdate(recipeId, householdId)
                .orElseThrow(RecipeImageService::recipeNotFound);
        OffsetDateTime version = recipe.imageReplaced(now);
        images.upsert(recipe.getId(), jpeg.data(), (short) jpeg.width(), (short) jpeg.height(), version, uploadedBy);
        return version;
    }
}
