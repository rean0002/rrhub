package dk.rrhub.madplan.repository;

import dk.rrhub.madplan.model.ItemAlias;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ItemAliasRepository extends JpaRepository<ItemAlias, Integer> {

    @Query("select count(a) > 0 from ItemAlias a where a.household.id = :householdId and lower(a.alias) = lower(:alias)")
    boolean existsByAlias(Integer householdId, String alias);

    /** Aliasset med dette navn (uanset store og små bogstaver), med varen hentet, så fejlbeskeden kan nævne den. */
    @Query("""
            select a from ItemAlias a join fetch a.item
            where a.household.id = :householdId and lower(a.alias) = lower(:alias)""")
    java.util.Optional<ItemAlias> findByAlias(Integer householdId, String alias);
}
