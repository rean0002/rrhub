package dk.rrhub.madplan.model;

import dk.rrhub.core.model.AppUser;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;

/**
 * Rettens ene billede: en JPEG, som serveren selv har omkodet (se JpegSanitizer). Svarer til tabellen
 * "recipe_image", hvor recipe_id også er primærnøglen.
 *
 * {@link Recipe} har bevidst ingen kobling hertil, så billedets bytes aldrig hentes, når opskrifter listes eller
 * vises. Billedet hentes kun via RecipeImageRepository, og det gemmes med en upsert dér, så et gammelt billede
 * heller ikke hentes, når det erstattes.
 */
@Entity
@Table(name = "recipe_image")
public class RecipeImage {

    @Id
    private Integer recipeId;

    // bytea. Uden @Lob, ellers forventer ddl-auto=validate en oid-kolonne
    private byte[] data;

    private short width;

    private short height;

    private OffsetDateTime uploadedAt;

    // NULL, hvis medlemmet senere er slettet
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploaded_by")
    private AppUser uploadedBy;

    protected RecipeImage() {
    }

    public RecipeImage(Integer recipeId, byte[] data, short width, short height, OffsetDateTime uploadedAt,
                       AppUser uploadedBy) {
        this.recipeId = recipeId;
        this.data = data;
        this.width = width;
        this.height = height;
        this.uploadedAt = uploadedAt;
        this.uploadedBy = uploadedBy;
    }

    public Integer getRecipeId() {
        return recipeId;
    }

    public byte[] getData() {
        return data;
    }

    public short getWidth() {
        return width;
    }

    public short getHeight() {
        return height;
    }

    public OffsetDateTime getUploadedAt() {
        return uploadedAt;
    }

    public AppUser getUploadedBy() {
        return uploadedBy;
    }
}
