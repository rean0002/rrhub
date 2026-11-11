package dk.rrhub.madplan.repository;

import dk.rrhub.madplan.model.ShoppingListLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface ShoppingListLineRepository extends JpaRepository<ShoppingListLine, Integer> {

    /** Listens linjer med vare og den, der sidst krydsede af, i én forespørgsel. Til visning og fletning. */
    @Query("""
            select l from ShoppingListLine l left join fetch l.item left join fetch l.updatedBy
            where l.shoppingList.id = :listId order by l.id""")
    List<ShoppingListLine> findByListWithItems(Integer listId);

    /**
     * Id på den liste, linjen står på, hvis linjen hører til husstanden. Hentes uden lås, før listen låses; selve
     * linjen hentes først bagefter ({@link #findInList}), så den aldrig er forældet.
     */
    @Query("""
            select l.shoppingList.id from ShoppingListLine l
            where l.id = :id and l.shoppingList.weekPlan.household.id = :householdId""")
    Optional<Integer> findListId(Integer id, Integer householdId);

    /** Linjen med vare og afkrydser, hvis den (stadig) står på listen. */
    @Query("""
            select l from ShoppingListLine l left join fetch l.item left join fetch l.updatedBy
            where l.id = :id and l.shoppingList.id = :listId""")
    Optional<ShoppingListLine> findInList(Integer id, Integer listId);
}
