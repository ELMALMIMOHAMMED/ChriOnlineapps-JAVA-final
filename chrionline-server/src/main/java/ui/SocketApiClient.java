package ui;

import common.JsonUtil;
import common.Message;
import product.Product;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.ObjectInputStream;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client TCP du protocole socket ChriOnline (lignes JSON {@link Message}).
 * Comportement aligné sur {@link client.TestClient} et {@link server.RequestRouter}.
 */
public final class SocketApiClient {

    private final String host;
    private final int port;

    /** @param host adresse du serveur (LAN, WAN ou loopback si autorisé) */
    public SocketApiClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /** Ouvre une connexion courte, envoie une ligne JSON et lit la réponse. */
    public Message send(Message request) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 10_000);
            socket.setSoTimeout(120_000);
            PrintWriter out = new PrintWriter(socket.getOutputStream(), true);
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            out.println(JsonUtil.toJson(request));
            String line = in.readLine();
            if (line == null) {
                throw new IOException("Server closed connection without response");
            }
            return JsonUtil.fromJson(line);
        }
    }

    /** Décode la charge utile Base64+Java sérialisé de {@code PRODUCT_LIST}. */
    public List<Product> fetchProductList(Message response) throws IOException, ClassNotFoundException {
        if (response == null || !"SUCCESS".equals(response.getStatus())) {
            return Collections.emptyList();
        }
        String b64 = response.getPayload();
        if (b64 == null || b64.isEmpty()) {
            return Collections.emptyList();
        }
        byte[] bytes = Base64.getDecoder().decode(b64);
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            Object o = ois.readObject();
            if (o instanceof List) {
                List<?> raw = (List<?>) o;
                List<Product> out = new ArrayList<>();
                for (Object x : raw) {
                    if (x instanceof Product) {
                        out.add((Product) x);
                    }
                }
                return out;
            }
        }
        return Collections.emptyList();
    }

    /** Décode un seul {@link Product} depuis {@code PRODUCT_DETAILS}. */
    public Product fetchProductDetails(Message response) throws IOException, ClassNotFoundException {
        if (response == null || !"SUCCESS".equals(response.getStatus())) {
            return null;
        }
        String b64 = response.getPayload();
        if (b64 == null || b64.isEmpty()) {
            return null;
        }
        byte[] bytes = Base64.getDecoder().decode(b64);
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            Object o = ois.readObject();
            if (o instanceof Product) {
                return (Product) o;
            }
        }
        return null;
    }

    /** Résumé d’une commande pour listes compactes. */
    public record CommandeSummary(int id, int userId, String status, double total) {
        /** Ligne lisible avec icône de statut et montant en MAD. */
        public String toDisplayLine() {
            String icon =
                    switch (status == null ? "" : status.toUpperCase(Locale.ROOT)) {
                        case "PAYEE", "VALIDEE", "PAID" -> "OK";
                        case "EN_ATTENTE", "PENDING" -> "...";
                        case "ANNULEE", "REFUSEE", "FAILED" -> "X";
                        case "EXPEDIEE", "SHIPPED" -> ">";
                        case "LIVREE", "DELIVERED" -> "+";
                        case "REMBOURSEE", "REFUNDED" -> "<";
                        default -> "*";
                    };
            return icon
                    + " Commande "
                    + id
                    + " — "
                    + status
                    + " — "
                    + String.format(Locale.FRENCH, "%.2f", total)
                    + " MAD";
        }
    }

    /** Extrait des résumés depuis un tableau JSON simplifié (regex). */
    public static List<CommandeSummary> parseCommandeSummaries(String jsonArray) {
        if (jsonArray == null || jsonArray.length() < 5) {
            return List.of();
        }
        List<CommandeSummary> list = new ArrayList<>();
        Pattern p =
                Pattern.compile(
                        "\"id\":(\\d+),\"userId\":(\\d+),\"status\":\"([^\"]+)\",\"total\":([0-9.]+)"
                );
        Matcher m = p.matcher(jsonArray);
        while (m.find()) {
            int id = Integer.parseInt(m.group(1));
            int uid = Integer.parseInt(m.group(2));
            String status = m.group(3);
            double total = Double.parseDouble(m.group(4));
            list.add(new CommandeSummary(id, uid, status, total));
        }
        return list;
    }

    /**
     * Transforme les charges {@link models.Commande#toJson()} renvoyées par {@code GET_COMMANDES} en lignes affichables.
     */
    public static List<String> summarizeCommandesPayload(String jsonArray) {
        List<CommandeSummary> summaries = parseCommandeSummaries(jsonArray);
        List<String> lines = new ArrayList<>();
        for (CommandeSummary s : summaries) {
            lines.add(s.toDisplayLine());
        }
        return lines;
    }

    /** Une ligne du tableau {@code lignes} de {@link models.Commande#toJson()}. */
    public record OrderLineSnapshot(int produitId, String nom, int quantite, double prixUnitaire) {}

    /** Commande complète telle que renvoyée par {@code GET_COMMANDES} (lignes + date optionnelle). */
    public record CommandeFull(
            int id, int userId, String status, double total, long dateCommandeMs, List<OrderLineSnapshot> lignes) {}

    /** Ligne de modèle de paiement issue de {@code LIST_SAVED_PAYMENT_METHODS}. */
    public record SavedPaymentEntry(int id, String type, String label, String createdAt) {}

    /**
     * Parse le tableau JSON de {@code GET_COMMANDES} en objets riches (lignes + date).
     * Gère les charges avec ou sans {@code dateCommande}.
     */
    public static List<CommandeFull> parseCommandesFull(String jsonArray) {
        List<CommandeFull> out = new ArrayList<>();
        if (jsonArray == null || jsonArray.length() < 5) {
            return out;
        }
        Pattern withDate =
                Pattern.compile(
                        "\"id\":(\\d+),\"userId\":(\\d+),\"status\":\"([^\"]+)\",\"total\":([0-9.]+),"
                                + "\"dateCommande\":(\\d+),\"lignes\":\\[(.*?)\\]\\}",
                        Pattern.DOTALL);
        Matcher md = withDate.matcher(jsonArray);
        while (md.find()) {
            out.add(
                    new CommandeFull(
                            Integer.parseInt(md.group(1)),
                            Integer.parseInt(md.group(2)),
                            md.group(3),
                            Double.parseDouble(md.group(4)),
                            Long.parseLong(md.group(5)),
                            parseLignesBlock(md.group(6))));
        }
        if (!out.isEmpty()) {
            return out;
        }
        Pattern withoutDate =
                Pattern.compile(
                        "\"id\":(\\d+),\"userId\":(\\d+),\"status\":\"([^\"]+)\",\"total\":([0-9.]+),"
                                + "\"lignes\":\\[(.*?)\\]\\}",
                        Pattern.DOTALL);
        Matcher mo = withoutDate.matcher(jsonArray);
        while (mo.find()) {
            out.add(
                    new CommandeFull(
                            Integer.parseInt(mo.group(1)),
                            Integer.parseInt(mo.group(2)),
                            mo.group(3),
                            Double.parseDouble(mo.group(4)),
                            0L,
                            parseLignesBlock(mo.group(5))));
        }
        return out;
    }

    private static List<OrderLineSnapshot> parseLignesBlock(String block) {
        List<OrderLineSnapshot> list = new ArrayList<>();
        if (block == null || block.isBlank()) {
            return list;
        }
        Pattern pl =
                Pattern.compile(
                        "\"produitId\":(\\d+),\"nom\":\"([^\"]*)\",\"quantite\":(\\d+),\"prixUnitaire\":([0-9.]+)");
        Matcher m = pl.matcher(block);
        while (m.find()) {
            list.add(
                    new OrderLineSnapshot(
                            Integer.parseInt(m.group(1)),
                            m.group(2).replace("\\\\", "\\").replace("\\\"", "\""),
                            Integer.parseInt(m.group(3)),
                            Double.parseDouble(m.group(4))));
        }
        return list;
    }

    /** Extrait un score anti-fraude depuis du texte ou du JSON de paiement. */
    public static Integer parsePaymentFraudScore(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Pattern[] patterns =
                new Pattern[] {
                    Pattern.compile("\"scoreFraude\"\\s*:\\s*(\\d+)"),
                    Pattern.compile("score\\s*fraude\\s*:?\\s*(\\d+)", Pattern.CASE_INSENSITIVE),
                    Pattern.compile("fraude\\s*:?\\s*(\\d+)", Pattern.CASE_INSENSITIVE)
                };
        for (Pattern pat : patterns) {
            Matcher m = pat.matcher(text);
            if (m.find()) {
                return Integer.parseInt(m.group(1));
            }
        }
        return null;
    }

    /** Premier champ {@code "id"} numérique dans un fragment JSON commande. */
    public static Integer parseCommandeId(String commandeJson) {
        if (commandeJson == null) {
            return null;
        }
        Matcher m = Pattern.compile("\"id\":(\\d+)").matcher(commandeJson);
        if (m.find()) {
            return Integer.parseInt(m.group(1));
        }
        return null;
    }

    /** Identifiant utilisateur depuis une réponse LOGIN / REGISTER / profil. */
    public static Integer parseAuthUserId(String json) {
        if (json == null) {
            return null;
        }
        Matcher m = Pattern.compile("\"userId\"\\s*:\\s*(\\d+)").matcher(json);
        if (m.find()) {
            return Integer.parseInt(m.group(1));
        }
        return null;
    }

    /** Rôle métier ({@code CLIENT}, {@code SELLER}, {@code ADMIN}, …) depuis LOGIN / REGISTER. */
    public static String parseAuthRole(String json) {
        if (json == null) {
            return "CLIENT";
        }
        Matcher m = Pattern.compile("\"role\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        if (m.find()) {
            return m.group(1).replace("\\\\", "\\").replace("\\\"", "\"");
        }
        return "CLIENT";
    }

    /** Jeton de session opaque (réponse LOGIN / REGISTER) pour les requêtes authentifiées côté serveur. */
    public static String parseAuthSessionToken(String json) {
        if (json == null) {
            return "";
        }
        Matcher m = Pattern.compile("\"sessionToken\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        if (m.find()) {
            return m.group(1).replace("\\\\", "\\").replace("\\\"", "\"");
        }
        return "";
    }

    /** Ligne de fiche produit (modération / espace vendeur). */
    public record PendingListingRow(
            int productId,
            String nomProduit,
            String sku,
            int sellerId,
            String listingStatus,
            long submittedAtMs,
            String rejectionReason) {}

    /**
     * Parse le JSON tableau renvoyé par {@code LIST_PENDING_PRODUCTS} / {@code LIST_MY_PRODUCT_LISTINGS}.
     */
    public static List<PendingListingRow> parsePendingListingRows(String jsonArray) {
        List<PendingListingRow> out = new ArrayList<>();
        if (jsonArray == null || jsonArray.isBlank()) {
            return out;
        }
        Matcher m =
                Pattern.compile(
                                "\"productId\":(\\d+),\"nomProduit\":\"([^\"]*)\",\"sku\":\"([^\"]*)\",\"sellerId\":(\\d+),\"listingStatus\":\"([^\"]*)\",\"submittedAtMs\":(\\d+),\"rejectionReason\":\"([^\"]*)\"")
                        .matcher(jsonArray);
        while (m.find()) {
            out.add(
                    new PendingListingRow(
                            Integer.parseInt(m.group(1)),
                            m.group(2).replace("\\\\", "\\").replace("\\\"", "\""),
                            m.group(3),
                            Integer.parseInt(m.group(4)),
                            m.group(5),
                            Long.parseLong(m.group(6)),
                            m.group(7).replace("\\\\", "\\").replace("\\\"", "\"")));
        }
        return out;
    }

    /** Nom d’utilisateur (chaîne échappée JSON). */
    public static String parseAuthUsername(String json) {
        if (json == null) {
            return "";
        }
        Matcher m = Pattern.compile("\"username\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1).replace("\\\\", "\\").replace("\\\"", "\"") : "";
    }

    /** Adresse e-mail. */
    public static String parseAuthEmail(String json) {
        if (json == null) {
            return "";
        }
        Matcher m = Pattern.compile("\"email\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        return m.find() ? m.group(1).replace("\\\\", "\\").replace("\\\"", "\"") : "";
    }

    /** Chiffres du téléphone depuis le JSON login / inscription / profil. */
    public static String parseAuthPhone(String json) {
        if (json == null) {
            return "";
        }
        Matcher m = Pattern.compile("\"phone\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? m.group(1) : "";
    }

    /** Lit {@code emailVerified} ; {@code null} si absent. */
    public static Boolean parseAuthEmailVerified(String json) {
        if (json == null) {
            return null;
        }
        Matcher m = Pattern.compile("\"emailVerified\"\\s*:\\s*(true|false)").matcher(json);
        if (m.find()) {
            return Boolean.parseBoolean(m.group(1));
        }
        return null;
    }

    /** Lit une valeur chaîne dans un petit objet JSON (ex. indices de contact masqués). */
    public static String extractJsonStringValue(String json, String key) {
        if (json == null || key == null) {
            return "";
        }
        Matcher m =
                Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        if (!m.find()) {
            return "";
        }
        return m.group(1).replace("\\\\", "\\").replace("\\\"", "\"");
    }

    /**
     * Résume le JSON de paiement serveur en texte court pour l’utilisateur (sans noms de champs techniques).
     */
    public static String formatPaymentSummaryForUser(String json) {
        if (json == null || json.isBlank()) {
            return "Paiement enregistré.";
        }
        Double amount = null;
        Matcher ma = Pattern.compile("\"montantFinal\"\\s*:\\s*([0-9.+-eE]+)").matcher(json);
        if (ma.find()) {
            try {
                amount = Double.parseDouble(ma.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        String statut = "";
        Matcher ms = Pattern.compile("\"statut\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        if (ms.find()) {
            statut = ms.group(1);
        }
        StringBuilder sb = new StringBuilder();
        if ("ACCEPTE".equals(statut)) {
            sb.append("Paiement accepté.");
        } else if ("REFUSE".equals(statut) || "REMBOURSE".equals(statut)) {
            sb.append("Le paiement n'a pas été finalisé.");
        } else {
            sb.append("Paiement traité.");
        }
        if (amount != null) {
            sb.append("\nMontant : ")
                    .append(String.format(Locale.FRENCH, "%.2f", amount))
                    .append(" USD.");
        }
        String detail = extractJsonString(json, "message");
        if (detail != null && !detail.isBlank() && !detail.contains("PAY-") && !detail.contains("id")) {
            sb.append("\n").append(detail);
        }
        return sb.toString().trim();
    }

    private static String extractJsonString(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        if (!m.find()) {
            return "";
        }
        return m.group(1).replace("\\\\", "\\").replace("\\\"", "\"");
    }

    /** Parse la réponse {@code LIST_SAVED_PAYMENT_METHODS} en objets typés. */
    public static List<SavedPaymentEntry> parseSavedPaymentEntries(String json) {
        List<SavedPaymentEntry> out = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return out;
        }
        Pattern p =
                Pattern.compile(
                        "\\{\"id\":(\\d+),\"type\":\"([^\"]*)\",\"label\":\"([^\"]*)\",\"createdAt\":\"([^\"]*)\"\\}");
        Matcher m = p.matcher(json);
        while (m.find()) {
            out.add(
                    new SavedPaymentEntry(
                            Integer.parseInt(m.group(1)),
                            jsonUnesc(m.group(2)),
                            jsonUnesc(m.group(3)),
                            jsonUnesc(m.group(4))));
        }
        return out;
    }

    private static String jsonUnesc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\\\", "\\").replace("\\\"", "\"");
    }

    /** Parse un tableau JSON de chaînes, ex. {@code ["Tous","A"]} pour les catégories. */
    public static List<String> parseStringArray(String json) {
        if (json == null || json.length() < 2) {
            return List.of();
        }
        String inner = json.trim();
        if (inner.startsWith("[")) {
            inner = inner.substring(1, inner.length() - 1).trim();
        }
        if (inner.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String part : inner.split(",")) {
            String s = part.trim();
            if (s.startsWith("\"")) {
                s = s.substring(1);
            }
            if (s.endsWith("\"")) {
                s = s.substring(0, s.length() - 1);
            }
            out.add(s.replace("\\\"", "\""));
        }
        return out;
    }
}
