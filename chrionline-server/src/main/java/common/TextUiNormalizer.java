package common;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Normalisation d’affichage pour les libellés français (catégories) : corrige le mojibake et unifie
 * {@code Vêtements & mode} vers une forme ASCII {@code Vetements & mode} pour l’UI.
 */
public final class TextUiNormalizer {

    private TextUiNormalizer() {}

    /**
     * Valeurs à utiliser dans {@code WHERE categorie_metier IN (...)} afin que le filtrage fonctionne que MySQL
     * stocke {@code Vetements & mode} ou {@code Vêtements & mode}.
     *
     * @param category libellé choisi dans le client
     * @return liste de variantes sans doublons (ordre d’insertion conservé)
     */
    public static List<String> categoryMatchVariants(String category) {
        if (category == null || category.isBlank()) {
            return List.of();
        }
        LinkedHashSet<String> set = new LinkedHashSet<>();
        String t = category.trim();
        set.add(t);
        String n = normalizeFrenchUi(t);
        set.add(n);
        if (isVetementsModeLabel(n) || isVetementsModeLabel(t)) {
            set.add("Vetements & mode");
            set.add("Vêtements & mode");
        }
        return new ArrayList<>(set);
    }

    /** Indique si le libellé correspond à la catégorie mode/vêtements (comparaison insensible à la casse après normalisation). */
    private static boolean isVetementsModeLabel(String s) {
        if (s == null) {
            return false;
        }
        return normalizeFrenchUi(s).trim().equalsIgnoreCase("Vetements & mode");
    }

    /**
     * Corrige les chaînes corrompues ou accentuées pour un affichage cohérent (notamment catégories produits).
     */
    public static String normalizeFrenchUi(String s) {
        if (s == null || s.isEmpty()) {
            return s == null ? "" : s;
        }
        String t = s;
        t = t.replace("VÃªtements & mode", "Vetements & mode");
        t = t.replace("VÛtements & mode", "Vetements & mode");
        t = t.replace("V\u00dbtements & mode", "Vetements & mode");
        t = t.replace("Vêtements & mode", "Vetements & mode");
        t = t.replace("VÛtements", "Vetements & mode");
        t = t.replace("V\u00dbtements", "Vetements & mode");
        t = t.replace("VÃªtements", "Vetements & mode");
        t = t.replace("Vêtements", "Vetements");
        if ("Vetements".equals(t.trim())) {
            return "Vetements & mode";
        }
        return t;
    }
}
