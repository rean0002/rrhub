package dk.rrhub.madplan.parse;

import dk.rrhub.madplan.model.Unit;

import java.math.BigDecimal;

/**
 * Én tolket ingrediens fra forhåndsvisningen (regel 1-7 i docs/plan-v1.md, afsnittet "Parser").
 *
 * @param rawText       kun sin egen del af en "+"-linje, fx "3 skiver ingefær"
 * @param splitFrom     den oprindelige (evt. sammensatte) linje, når den er delt ved "+", ellers null
 * @param group         gruppeoverskriften over linjen ("Pulled and"), eller null
 * @param amountMin     laveste tal i et interval ("3-4" giver 3), ellers null
 * @param amount        mængden (ved interval den høje værdi), eller null uden mængde
 * @param unit          enheden, STK når der er en mængde uden enhed, null uden mængde eller ved et ord som "fed"
 * @param unitLabel     ord som "fed", "skiver", "knivspids", og pakkeord som "dåse" (så med unit PK), ellers null
 * @param name          det tolkede navn som skrevet i linjen (kan være tomt, fx "1 cup")
 * @param note          resten: parentes, tekst efter komma, "eller …" og ord efter varens navn, eller null
 * @param convertedFrom det skrevne ved amerikanske enheder, fx "1 cup", ellers null
 * @param itemId        varen i kataloget, eller null for en ukendt vare
 * @param itemName      katalognavnet ("Sojasauce" når der stod aliasset "soya"), eller null
 * @param isStaple      om varen er en basisvare (fx vand); false for ukendte varer
 * @param matchedAliasId aliasset, varen blev fundet via ("soya" for Sojasauce), eller null ved varens eget navn
 *                       eller en ukendt vare. Formularen bruger det, når en kobling rettes, så aliasset kan fjernes
 * @param matchedAlias   aliassets tekst, som den står i kataloget, eller null
 * @param componentRecipeId   del-opskriften ("1 portion guacamole", trin 6h), eller null. Så er itemId og aliasset
 *                            null, og amount er antal gange
 * @param componentRecipeName del-opskriftens navn, som det står i opskrifterne, eller null
 * @param choosable     linjen står i en "vælg selv"-gruppe: en overskrift for gruppen sluttede på "(vælg)" ("Fyld
 *                      (vælg):"). Gruppens navn er uden "(vælg)". Altid false uden gruppe
 */
public record ParsedIngredient(
        String rawText,
        String splitFrom,
        String group,
        BigDecimal amountMin,
        BigDecimal amount,
        Unit unit,
        String unitLabel,
        String name,
        String note,
        String convertedFrom,
        Integer itemId,
        String itemName,
        boolean isStaple,
        Integer matchedAliasId,
        String matchedAlias,
        Integer componentRecipeId,
        String componentRecipeName,
        boolean choosable) {

    /** Ikke i en "vælg selv"-gruppe. */
    public ParsedIngredient(String rawText, String splitFrom, String group, BigDecimal amountMin, BigDecimal amount,
                            Unit unit, String unitLabel, String name, String note, String convertedFrom,
                            Integer itemId, String itemName, boolean isStaple, Integer matchedAliasId,
                            String matchedAlias, Integer componentRecipeId, String componentRecipeName) {
        this(rawText, splitFrom, group, amountMin, amount, unit, unitLabel, name, note, convertedFrom, itemId,
                itemName, isStaple, matchedAliasId, matchedAlias, componentRecipeId, componentRecipeName, false);
    }

    /** Uden alias: et match på varens eget navn eller en ukendt vare. */
    public ParsedIngredient(String rawText, String splitFrom, String group, BigDecimal amountMin, BigDecimal amount,
                            Unit unit, String unitLabel, String name, String note, String convertedFrom,
                            Integer itemId, String itemName, boolean isStaple) {
        this(rawText, splitFrom, group, amountMin, amount, unit, unitLabel, name, note, convertedFrom, itemId,
                itemName, isStaple, null, null);
    }

    /** Ikke en del-opskrift. */
    public ParsedIngredient(String rawText, String splitFrom, String group, BigDecimal amountMin, BigDecimal amount,
                            Unit unit, String unitLabel, String name, String note, String convertedFrom,
                            Integer itemId, String itemName, boolean isStaple, Integer matchedAliasId,
                            String matchedAlias) {
        this(rawText, splitFrom, group, amountMin, amount, unit, unitLabel, name, note, convertedFrom, itemId,
                itemName, isStaple, matchedAliasId, matchedAlias, null, null);
    }

    /** Samme linje som del-opskrift: opskriften vinder over en vare med samme navn, så vare og alias fjernes. */
    public ParsedIngredient asComponent(Integer recipeId, String recipeName) {
        return new ParsedIngredient(rawText, splitFrom, group, amountMin, amount, unit, unitLabel, name, note,
                convertedFrom, null, null, false, null, null, recipeId, recipeName, choosable);
    }

    /** Som {@link #asComponent(Integer, String)}, men med et andet navn og en anden note (hele linjen var navnet). */
    public ParsedIngredient asComponent(Integer recipeId, String recipeName, String newName, String newNote) {
        return new ParsedIngredient(rawText, splitFrom, group, amountMin, amount, unit, unitLabel, newName, newNote,
                convertedFrom, null, null, false, null, null, recipeId, recipeName, choosable);
    }

    /** Samme linje i eller uden for en "vælg selv"-gruppe. */
    public ParsedIngredient withChoosable(boolean value) {
        return value == choosable ? this : new ParsedIngredient(rawText, splitFrom, group, amountMin, amount, unit,
                unitLabel, name, note, convertedFrom, itemId, itemName, isStaple, matchedAliasId, matchedAlias,
                componentRecipeId, componentRecipeName, value);
    }
}
