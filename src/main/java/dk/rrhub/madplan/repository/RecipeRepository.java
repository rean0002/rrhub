package dk.rrhub.madplan.repository;

import dk.rrhub.madplan.model.Recipe;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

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

    /** Antal ukendte ingredienser (uden vare) pr. opskrift i husstanden. Opskrifter uden ukendte er ikke med. */
    @Query("""
            select i.recipe.id, count(i) from RecipeIngredient i
            where i.recipe.household.id = :householdId and i.item is null
            group by i.recipe.id""")
    List<Object[]> countUnknownByRecipe(Integer householdId);
}
