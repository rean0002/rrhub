package dk.rrhub.madplan.repository;

import dk.rrhub.madplan.model.RecipeImage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.OffsetDateTime;
import java.util.Optional;

public interface RecipeImageRepository extends JpaRepository<RecipeImage, Integer> {

    /** Billedet til en opskrift i husstanden. Et fremmed id giver tomt svar, ligesom en ret uden billede. */
    @Query("""
            select i from RecipeImage i
            where i.recipeId = :recipeId
              and exists (select 1 from Recipe r where r.id = i.recipeId and r.household.id = :householdId)""")
    Optional<RecipeImage> findForHousehold(Integer recipeId, Integer householdId);

    /**
     * Gemmer eller erstatter billedet i én sætning, uden at hente det gamle billede først. Kaldes kun, efter at
     * opskriften er hentet og låst for husstanden (RecipeRepository.findForUpdate).
     */
    @Modifying
    @Query(value = """
            INSERT INTO recipe_image (recipe_id, data, width, height, uploaded_at, uploaded_by)
            VALUES (:recipeId, :data, :width, :height, :uploadedAt, :uploadedBy)
            ON CONFLICT (recipe_id) DO UPDATE
               SET data = EXCLUDED.data, width = EXCLUDED.width, height = EXCLUDED.height,
                   uploaded_at = EXCLUDED.uploaded_at, uploaded_by = EXCLUDED.uploaded_by""",
            nativeQuery = true)
    void upsert(Integer recipeId, byte[] data, short width, short height, OffsetDateTime uploadedAt,
                Integer uploadedBy);

    /** Sletter billedet. Giver antallet af slettede rækker (0 eller 1). Opskriften skal være tjekket og låst. */
    @Modifying
    @Query("delete from RecipeImage i where i.recipeId = :recipeId")
    int deleteImage(Integer recipeId);
}
