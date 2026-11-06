package dk.rrhub.madplan.parse;

import java.util.List;

/**
 * Fremgangsmåden delt op efter regel 8-10 i docs/plan-v1.md ("Parser").
 *
 * @param steps trinenes tekst i rækkefølge, uden nummerering og med °F omregnet; aldrig null
 * @param notes tips og noter (regel 9), ét afsnit pr. linje adskilt af "\n", eller null uden tips
 */
public record ParsedSteps(List<String> steps, String notes) {

    public ParsedSteps {
        steps = List.copyOf(steps);
    }
}
