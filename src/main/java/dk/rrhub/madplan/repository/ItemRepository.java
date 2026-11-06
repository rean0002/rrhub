package dk.rrhub.madplan.repository;

import dk.rrhub.madplan.model.Item;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ItemRepository extends JpaRepository<Item, Integer> {

    Optional<Item> findByIdAndHouseholdId(Integer id, Integer householdId);

    /** Varerne blandt {@code ids}, der hører til husstanden. Bruges til at tjekke en opskrifts itemId'er. */
    List<Item> findAllByIdInAndHouseholdId(Collection<Integer> ids, Integer householdId);

    /**
     * Husstandens varer, hvis navn indeholder mønsteret (allerede med små bogstaver, % og escapede tegn).
     * Afdelingen hentes med, så listen kan grupperes uden ekstra forespørgsler.
     */
    @Query("""
            select i from Item i join fetch i.department d
            where i.household.id = :householdId and lower(i.name) like :pattern escape '\\'
            order by d.sortOrder, d.id, lower(i.name)""")
    List<Item> search(Integer householdId, String pattern);

    /** Hele husstandens katalog med aliasser i én forespørgsel. Ingrediensparseren matcher mod det. */
    @Query("""
            select distinct i from Item i left join fetch i.aliases
            where i.household.id = :householdId
            order by i.id""")
    List<Item> findAllWithAliases(Integer householdId);

    @Query("select count(i) > 0 from Item i where i.household.id = :householdId and lower(i.name) = lower(:name)")
    boolean existsByName(Integer householdId, String name);

    @Query("select i from Item i where i.household.id = :householdId and lower(i.name) = lower(:name)")
    Optional<Item> findByName(Integer householdId, String name);

    @Query("""
            select count(i) > 0 from Item i
            where i.household.id = :householdId and lower(i.name) = lower(:name) and i.id <> :exceptId""")
    boolean existsByNameExcept(Integer householdId, String name, Integer exceptId);
}
