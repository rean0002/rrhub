package dk.rrhub.madplan;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;

/** Varekataloget: GET/POST /api/items, GET/PUT/DELETE /api/items/{id} og varens aliasser. */
@RestController
@RequestMapping("/api/items")
public class ItemController {

    /** Opret eller ret en vare. Navn og pakkeord trimmes, før de valideres. Et tomt pakkeord bliver null. */
    public record ItemRequest(
            @NotBlank(message = "Skriv varens navn.")
            @Size(max = 100, message = "Navnet må højst være 100 tegn.")
            String name,
            @NotNull(message = "Vælg en afdeling.")
            Integer departmentId,
            @NotNull(message = "Vælg en enhed.")
            Unit unit,
            @DecimalMin(value = "0", inclusive = false, message = "Pakkestørrelsen skal være større end 0.")
            @Digits(integer = 7, fraction = 3, message = "Pakkestørrelsen må højst have 7 cifre før og 3 efter kommaet.")
            BigDecimal packageSize,
            @Size(max = 20, message = "Pakkeordet må højst være 20 tegn.")
            String packageLabel,
            @JsonProperty("isStaple")
            Boolean isStaple) {

        public ItemRequest {
            name = name == null ? null : name.strip();
            packageLabel = packageLabel == null || packageLabel.isBlank() ? null : packageLabel.strip();
        }

        ItemService.ItemData toData() {
            return new ItemService.ItemData(name, departmentId, unit, packageSize, packageLabel, Boolean.TRUE.equals(isStaple));
        }
    }

    public record AliasRequest(
            @NotBlank(message = "Skriv et andet navn for varen.")
            @Size(max = 100, message = "Navnet må højst være 100 tegn.")
            String alias) {

        public AliasRequest {
            alias = alias == null ? null : alias.strip();
        }
    }

    public record AliasResponse(Integer id, String alias) {
        static AliasResponse of(ItemAlias a) {
            return new AliasResponse(a.getId(), a.getAlias());
        }
    }

    /** En vare i listen (uden aliasser). packageSize er uden overflødige nuller: 500, ikke 500.000. */
    public record ItemSummary(Integer id, String name, Integer departmentId, Unit unit, BigDecimal packageSize,
                              String packageLabel, @JsonProperty("isStaple") boolean isStaple) {
        static ItemSummary of(Item i) {
            return new ItemSummary(i.getId(), i.getName(), i.getDepartment().getId(), i.getUnit(),
                    plain(i.getPackageSize()), i.getPackageLabel(), i.isStaple());
        }
    }

    /** En vare med aliasser (GET /api/items/{id} og svaret på POST/PUT). */
    public record ItemDetail(Integer id, String name, Integer departmentId, String departmentName, Unit unit,
                             BigDecimal packageSize, String packageLabel, @JsonProperty("isStaple") boolean isStaple,
                             List<AliasResponse> aliases) {
        static ItemDetail of(Item i) {
            return new ItemDetail(i.getId(), i.getName(), i.getDepartment().getId(), i.getDepartment().getName(),
                    i.getUnit(), plain(i.getPackageSize()), i.getPackageLabel(), i.isStaple(),
                    i.getAliases().stream().map(AliasResponse::of).toList());
        }
    }

    private final ItemService service;

    public ItemController(ItemService service) {
        this.service = service;
    }

    @GetMapping
    public List<ItemSummary> list(@RequestParam(required = false) String q) {
        if (q != null && q.length() > 100) {
            q = q.substring(0, 100);
        }
        return service.search(q).stream().map(ItemSummary::of).toList();
    }

    @GetMapping("/{id}")
    public ItemDetail get(@PathVariable Integer id) {
        return ItemDetail.of(service.get(id));
    }

    @PostMapping
    public ResponseEntity<ItemDetail> create(@Valid @RequestBody ItemRequest request) {
        Item item = service.create(request.toData());
        return ResponseEntity.created(URI.create("/api/items/" + item.getId())).body(ItemDetail.of(item));
    }

    @PutMapping("/{id}")
    public ItemDetail update(@PathVariable Integer id, @Valid @RequestBody ItemRequest request) {
        return ItemDetail.of(service.update(id, request.toData()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Integer id) {
        service.delete(id);
    }

    @PostMapping("/{id}/aliases")
    @ResponseStatus(HttpStatus.CREATED)
    public AliasResponse addAlias(@PathVariable Integer id, @Valid @RequestBody AliasRequest request) {
        return AliasResponse.of(service.addAlias(id, request.alias()));
    }

    @DeleteMapping("/{id}/aliases/{aliasId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAlias(@PathVariable Integer id, @PathVariable Integer aliasId) {
        service.deleteAlias(id, aliasId);
    }

    private static BigDecimal plain(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
