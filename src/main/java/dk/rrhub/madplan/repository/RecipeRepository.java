package dk.rrhub.madplan.repository;

import dk.rrhub.madplan.model.Recipe;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RecipeRepository extends JpaRepository<Recipe, Integer> {

    Optional<Recipe> findByIdAndHouseholdId(Integer id, Integer householdId);

    /** Billigt tjek uden at hente opskriften, fx før et billede omkodes. */
    boolean existsByIdAndHouseholdId(Integer id, Integer householdId);

    /**
     * Som {@link #findByIdAndHouseholdId}, men låser rækken (SELECT ... FOR UPDATE) til transaktionen slutter.
     * Bruges ved ret, favorit og slet, så to samtidige ændringer af samme opskrift venter på hinanden, og den
     * sidste vinder i stedet for at fejle.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Recipe r where r.id = :id and r.household.id = :householdId")
    Optional<Recipe> findForUpdate(Integer id, Integer householdId);

    /**
     * Som {@link #findByIdAndHouseholdId}, men med en delt lås (SELECT ... FOR SHARE) til transaktionen slutter. Bruges,
     * når en dag i ugeplanen får retten: en samtidig sletning (som låser med {@link #findForUpdate}) venter, til
     * dagen er gemt, eller også er retten væk, når låsen fås, og svaret er tomt (400 "Retten findes ikke."). Låses
     * før ugen, så både ugeplanen og sletningen låser i rækkefølgen ret, derefter dage.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select r from Recipe r where r.id = :id and r.household.id = :householdId")
    Optional<Recipe> findForShare(Integer id, Integer householdId);

    /** Opskriften med ingredienser og deres varer i én forespørgsel. Trinene hentes bagefter (to lister kan ikke join-fetches). */
    @Query("""
            select distinct r from Recipe r left join fetch r.ingredients i left join fetch i.item
            where r.id = :id and r.household.id = :householdId""")
    Optional<Recipe> findWithIngredients(Integer id, Integer householdId);

    /**
     * Husstandens opskrifter, hvis navn indeholder mønsteret (allerede med små bogstaver, % og escapede tegn).
     * {@code favorite} null giver alle.
     */
    @Query("""
            select r from Recipe r
            where r.household.id = :householdId and lower(r.name) like :pattern escape '\\'
              and (:favorite is null or r.favorite = :favorite)""")
    List<Recipe> search(Integer householdId, String pattern, Boolean favorite);

    /**
     * Antal ukendte ingredienser (uden vare) pr. opskrift i husstanden. Opskrifter uden ukendte er ikke med. En
     * del-opskrift ("1 portion guacamole") har ingen vare, men er ikke ukendt.
     */
    @Query("""
            select i.recipe.id, count(i) from RecipeIngredient i
            where i.recipe.household.id = :householdId and i.item is null and i.componentRecipe is null
            group by i.recipe.id""")
    List<Object[]> countUnknownByRecipe(Integer householdId);

    // ---------- Del-opskrifter (trin 6h) ----------

    /**
     * Husstandens opskrifter blandt {@code ids} med en delt lås (SELECT ... FOR SHARE), sorteret efter id, så to kald
     * altid låser i samme rækkefølge. Bruges, når en ret får del-opskrifter: en samtidig sletning af en del-opskrift
     * eller en ændring, der giver den egne del-opskrifter (begge låser den med {@link #findForUpdate}), venter, til
     * retten er gemt. En opskrift fra en anden husstand (eller en, der lige er slettet) er ikke med i svaret.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select r from Recipe r where r.id in :ids and r.household.id = :householdId order by r.id")
    List<Recipe> findAllForShare(Collection<Integer> ids, Integer householdId);

    /** De af {@code ids}, der selv har mindst én del-opskrift (og derfor ikke kan bruges som del-opskrift). */
    @Query("""
            select distinct i.recipe.id from RecipeIngredient i
            where i.recipe.id in :ids and i.componentRecipe is not null""")
    List<Integer> findIdsWithComponents(Collection<Integer> ids);

    /**
     * Navnene på de retter, der bruger opskriften som del-opskrift. Hver ret højst én gang (UNIQUE (recipe_id,
     * component_recipe_id) i schema.sql). Bruges ved sletning (409) og ved et forsøg på to niveauer.
     */
    @Query("select i.recipe.name from RecipeIngredient i where i.componentRecipe.id = :componentRecipeId")
    List<String> findParentNames(Integer componentRecipeId);

    /**
     * Husstandens opskrifter blandt {@code ids} med ingredienser, varer og varernes afdelinger i én forespørgsel. Til
     * del-opskrifterne i {@code GET /api/recipes/{id}} og i indkøbslisten (ShoppingListCalculator). Trinene hentes med
     * {@link #findAllWithSteps}, fordi to lister ikke kan join-fetches i samme forespørgsel.
     */
    @Query("""
            select distinct r from Recipe r
            left join fetch r.ingredients i left join fetch i.item it left join fetch it.department
            where r.id in :ids and r.household.id = :householdId""")
    List<Recipe> findAllWithIngredients(Collection<Integer> ids, Integer householdId);

    /** Som {@link #findAllWithIngredients}, men med trinene. Fylder trinene på de opskrifter, der allerede er hentet. */
    @Query("""
            select distinct r from Recipe r left join fetch r.steps
            where r.id in :ids and r.household.id = :householdId""")
    List<Recipe> findAllWithSteps(Collection<Integer> ids, Integer householdId);

    /** Id og navn på alle husstandens opskrifter, sorteret efter id. Til "1 portion guacamole" i parseren. */
    @Query("select r.id, r.name from Recipe r where r.household.id = :householdId order by r.id")
    List<Object[]> findIdsAndNames(Integer householdId);
}
