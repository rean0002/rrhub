package dk.rrhub.madplan.model;

import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Department;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * En linje på indkøbslisten (trin 9). Svarer til tabellen "shopping_list_line".
 *
 * <p>En linje er enten en vare ({@code item}) eller fri tekst ({@code text}), og en manuel linje kan have begge (en
 * vare med egen tekst). Genererede linjer uden vare er ukendte ingredienser.
 *
 * <p><b>Fletning</b> ({@link #refresh}): en genereret linje, som varen stadig skal bruges til, får nye mængder og
 * beholder sin status. Stiger behovet på en afkrydset linje, går den tilbage til OPEN og markeres
 * {@code needsRecheck} ("ændret"), så ingen tror, de har nok.
 */
@Entity
@Table(name = "shopping_list_line")
public class ShoppingListLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "shopping_list_id")
    private ShoppingList shoppingList;

    @Enumerated(EnumType.STRING)
    private LineSource source;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "item_id")
    private Item item;

    // Fri tekst: navnet på en ukendt ingrediens eller en manuel linje. Null på genererede linjer med en vare
    private String text;

    // TextKey.of(text) på genererede linjer uden vare (det unikke indeks står på den), ellers null
    private String textKey;

    // Null = Kolonial ved visning
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    // Summen i basisenhed (G, ML, STK) eller antal pakker (PK), når mængden er én størrelse
    private BigDecimal neededAmount;

    @Enumerated(EnumType.STRING)
    private Unit neededUnit;

    // Null, når varen ikke har en pakkestørrelse
    private Integer packages;

    private String amountText;

    // Retterne, linjen kommer fra, adskilt af ", "
    private String recipeNames;

    @Enumerated(EnumType.STRING)
    private LineStatus status = LineStatus.OPEN;

    @Column(name = "needs_recheck")
    private boolean needsRecheck;

    private OffsetDateTime updatedAt;

    // Den, der sidst krydsede af ("Købt af B"); null, når status er sat af genberegningen eller aldrig er ændret
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by")
    private AppUser updatedBy;

    protected ShoppingListLine() {
    }

    private ShoppingListLine(ShoppingList shoppingList, LineSource source, Item item, String text,
                             Department department, OffsetDateTime now) {
        this.shoppingList = shoppingList;
        this.source = source;
        this.item = item;
        this.text = text;
        this.department = department;
        this.updatedAt = now;
        this.textKey = keyFor(source, item, text);
    }

    private static String keyFor(LineSource source, Item item, String text) {
        return source == LineSource.GENERATED && item == null ? TextKey.of(text) : null;
    }

    /** En ny linje fra genberegningen, med status OPEN. Mængderne sættes med {@link #refresh}. */
    public static ShoppingListLine generated(ShoppingList list, Item item, String text, Department department,
                                             OffsetDateTime now) {
        if (item == null && text == null) {
            throw new IllegalArgumentException("En linje skal have en vare eller en tekst");
        }
        return new ShoppingListLine(list, LineSource.GENERATED, item, text, department, now);
    }

    /** En linje tilføjet i hånden, med status OPEN. */
    public static ShoppingListLine manual(ShoppingList list, Item item, String text, Department department,
                                          OffsetDateTime now) {
        if (item == null && text == null) {
            throw new IllegalArgumentException("En linje skal have en vare eller en tekst");
        }
        return new ShoppingListLine(list, LineSource.MANUAL, item, text, department, now);
    }

    /**
     * Opdaterer en genereret linje med ugens nye beregning og beholder status. Stiger behovet på en linje med status
     * HAVE eller BOUGHT ({@link #needsMore}), bliver den OPEN og {@code needsRecheck}.
     *
     * @return true, hvis noget er ændret (så listens revision skal tælles op)
     */
    public boolean refresh(String text, Department department, BigDecimal neededAmount, Unit neededUnit,
                           Integer packages, String amountText, String recipeNames, OffsetDateTime now) {
        boolean same = Objects.equals(this.text, text)
                && Objects.equals(departmentId(this.department), departmentId(department))
                && sameAmount(this.neededAmount, neededAmount)
                && this.neededUnit == neededUnit
                && Objects.equals(this.packages, packages)
                && Objects.equals(this.amountText, amountText)
                && Objects.equals(this.recipeNames, recipeNames);
        if (same) {
            return false;
        }
        if (status != LineStatus.OPEN && needsMore(neededAmount, neededUnit, packages, amountText)) {
            status = LineStatus.OPEN;
            needsRecheck = true;
            updatedBy = null;
            updatedAt = now;
        }
        this.text = text;
        this.textKey = keyFor(source, item, text);
        this.department = department;
        this.neededAmount = neededAmount;
        this.neededUnit = neededUnit;
        this.packages = packages;
        this.amountText = amountText;
        this.recipeNames = recipeNames;
        return true;
    }

    /**
     * Skal der købes mere end før? Antal pakker sammenlignes, når begge er kendt (300 g til 400 g i en pakke på 500 g
     * er stadig 1 pakke). Ellers mængden i samme enhed. Kan ingen af delene sammenlignes ("3 fed" og "500 g + 2 stk"),
     * tæller en ændret tekst som mere, så man hellere tjekker én gang for meget end står uden.
     */
    boolean needsMore(BigDecimal newAmount, Unit newUnit, Integer newPackages, String newAmountText) {
        if (packages != null && newPackages != null) {
            return newPackages > packages;
        }
        if (neededAmount != null && newAmount != null && neededUnit == newUnit) {
            return newAmount.compareTo(neededAmount) > 0;
        }
        return !Objects.equals(amountText, newAmountText);
    }

    /** Afkrydsning: seneste tryk vinder. Fjerner også "ændret", fordi nogen nu har taget stilling til linjen. */
    public void changeStatus(LineStatus status, AppUser by, OffsetDateTime now) {
        this.status = status;
        this.needsRecheck = false;
        this.updatedBy = by;
        this.updatedAt = now;
    }

    public boolean isGenerated() {
        return source == LineSource.GENERATED;
    }

    /** Teksten, ellers varens navn. */
    public String displayName() {
        return text != null ? text : item.getName();
    }

    private static Integer departmentId(Department department) {
        return department == null ? null : department.getId();
    }

    private static boolean sameAmount(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    public Integer getId() {
        return id;
    }

    public ShoppingList getShoppingList() {
        return shoppingList;
    }

    public LineSource getSource() {
        return source;
    }

    public Item getItem() {
        return item;
    }

    public String getText() {
        return text;
    }

    public String getTextKey() {
        return textKey;
    }

    public Department getDepartment() {
        return department;
    }

    public BigDecimal getNeededAmount() {
        return neededAmount;
    }

    public Unit getNeededUnit() {
        return neededUnit;
    }

    public Integer getPackages() {
        return packages;
    }

    public String getAmountText() {
        return amountText;
    }

    public String getRecipeNames() {
        return recipeNames;
    }

    public LineStatus getStatus() {
        return status;
    }

    public boolean isNeedsRecheck() {
        return needsRecheck;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public AppUser getUpdatedBy() {
        return updatedBy;
    }
}
