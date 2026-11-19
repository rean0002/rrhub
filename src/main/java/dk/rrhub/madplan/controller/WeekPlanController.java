package dk.rrhub.madplan.controller;

import dk.rrhub.madplan.dto.PlanDayDetail;
import dk.rrhub.madplan.dto.PlanDayRequest;
import dk.rrhub.madplan.dto.WeekPath;
import dk.rrhub.madplan.dto.WeekResponse;
import dk.rrhub.madplan.service.WeekPlanService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Ugeplanen (trin 7a). {@code weekStart} er ugens mandag som 2026-11-09, og {@code dayOfWeek} er 1 (mandag) til 7
 * (søndag). GET, PUT og DELETE på ugen og dagen svarer med hele ugen, fordi en ændring af én dag kan tømme restedage
 * senere i ugen. GET på én dag svarer med dagens version af retten.
 */
@RestController
@RequestMapping("/api/weeks/{weekStart}")
public class WeekPlanController {

    private final WeekPlanService service;

    public WeekPlanController(WeekPlanService service) {
        this.service = service;
    }

    /** Ugen med 7 dage. En uge uden planlagte dage giver 7 dage ude, uden at noget oprettes. */
    @GetMapping
    public WeekResponse get(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart) {
        return service.get(WeekPath.weekStart(weekStart));
    }

    /**
     * Én dag med dagens version af retten (trin 7e): linjerne med valg, fjernet, rettet og tilføjet, og de gemte
     * ændringer. 404, hvis dagen ikke er planlagt hjemme.
     */
    @GetMapping("/days/{dayOfWeek}")
    public PlanDayDetail getDay(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
                                @PathVariable int dayOfWeek) {
        return service.getDay(WeekPath.weekStart(weekStart), WeekPath.dayOfWeek(dayOfWeek));
    }

    /**
     * Dagen er hjemme med en ret, rester fra en tidligere dag, eller intet valgt endnu. Med {@code adjustments}
     * erstattes dagens tilpasning (trin 7e); uden feltet er den uændret.
     */
    @PutMapping("/days/{dayOfWeek}")
    public WeekResponse setDay(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
                               @PathVariable int dayOfWeek, @Valid @RequestBody PlanDayRequest request) {
        return service.setDay(WeekPath.weekStart(weekStart), WeekPath.dayOfWeek(dayOfWeek), request);
    }

    /** Dagen er ude. Gør ingenting, hvis den allerede er det. */
    @DeleteMapping("/days/{dayOfWeek}")
    public WeekResponse removeDay(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate weekStart,
                                  @PathVariable int dayOfWeek) {
        return service.removeDay(WeekPath.weekStart(weekStart), WeekPath.dayOfWeek(dayOfWeek));
    }
}
