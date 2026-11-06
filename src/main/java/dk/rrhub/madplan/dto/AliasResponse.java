package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.model.ItemAlias;

public record AliasResponse(Integer id, String alias) {
    public static AliasResponse of(ItemAlias a) {
        return new AliasResponse(a.getId(), a.getAlias());
    }
}
