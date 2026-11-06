package dk.rrhub.madplan.controller;

import dk.rrhub.madplan.dto.AliasRequest;
import dk.rrhub.madplan.dto.AliasResponse;
import dk.rrhub.madplan.dto.ItemDetail;
import dk.rrhub.madplan.dto.ItemRequest;
import dk.rrhub.madplan.dto.ItemSummary;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.service.ItemService;
import jakarta.validation.Valid;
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

import java.net.URI;
import java.util.List;

/** Varekataloget: GET/POST /api/items, GET/PUT/DELETE /api/items/{id} og varens aliasser. */
@RestController
@RequestMapping("/api/items")
public class ItemController {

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
}
