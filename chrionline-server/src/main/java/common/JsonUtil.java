package common;

import java.io.*;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Utilitaires JSON minimaux pour le protocole {@link Message}, et sérialisation Java binaire pour le catalogue produits.
 */
public class JsonUtil {

    /** Sérialise un {@link Message} en une seule ligne JSON (champs quotés et échappés). */
    public static String toJson(Message m) {
        StringBuilder sb = new StringBuilder();
        sb.append("{");
        sb.append("\"type\":").append(quote(m.getType())).append(",");
        sb.append("\"requestId\":").append(quote(m.getRequestId())).append(",");
        sb.append("\"status\":").append(quote(m.getStatus())).append(",");
        sb.append("\"payload\":").append(quote(m.getPayload())).append(",");
        sb.append("\"errorCode\":").append(quote(m.getErrorCode()));
        sb.append("}");
        return sb.toString();
    }

    /** Désérialise une ligne JSON vers un {@link Message} (champs manquants → chaînes vides). */
    public static Message fromJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new Message();
        }
        Message m = new Message();
        m.setType(unquote(getField(json, "type")));
        m.setRequestId(unquote(getField(json, "requestId")));
        m.setStatus(unquote(getField(json, "status")));
        m.setPayload(unquote(getField(json, "payload")));
        m.setErrorCode(unquote(getField(json, "errorCode")));
        return m;
    }

    /** Met une chaîne entre guillemets JSON avec échappement des caractères spéciaux. */
    private static String quote(String s) {
        if (s == null) {
            return "null";
        }
        String escaped = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
        return "\"" + escaped + "\"";
    }

    /** Extrait la valeur d’un champ nommé dans un objet JSON (analyse manuelle simplifiée). */
    private static String getField(String json, String field) {
        Pattern p = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*");
        Matcher m = p.matcher(json);
        if (!m.find()) {
            return "";
        }
        int start = m.end();
        if (start < json.length() && json.charAt(start) == '"') {
            StringBuilder sb = new StringBuilder();
            int i = start + 1;
            while (i < json.length()) {
                char c = json.charAt(i);
                if (c == '\\' && i + 1 < json.length()) {
                    char n = json.charAt(i + 1);
                    if (n == '"' || n == '\\' || n == '/') {
                        sb.append(n);
                        i += 2;
                        continue;
                    }
                    if (n == 'n') {
                        sb.append('\n');
                        i += 2;
                        continue;
                    }
                    if (n == 'r') {
                        sb.append('\r');
                        i += 2;
                        continue;
                    }
                }
                if (c == '"') {
                    break;
                }
                sb.append(c);
                i++;
            }
            return sb.toString();
        }
        int end = json.indexOf(',', start);
        int endBrace = json.indexOf('}', start);
        if (end < 0 || (endBrace >= 0 && endBrace < end)) {
            end = endBrace;
        }
        if (end < 0) {
            end = json.length();
        }
        String raw = json.substring(start, end).trim();
        if ("null".equals(raw)) {
            return null;
        }
        return raw;
    }

    /** Normalise les littéraux {@code null} JSON en chaîne vide pour l’UI. */
    private static String unquote(String s) {
        if (s == null || "null".equals(s)) {
            return "";
        }
        return s;
    }

    public static Map<String, String> toMap(String json) {
        Map<String, String> map = new HashMap<>();
        if (json == null || json.trim().isEmpty()) {
            return map;
        }
        String t = json.trim();
        if (t.startsWith("{")) {
            t = t.substring(1, t.length() - 1).trim();
        }
        for (String part : splitTopLevel(t)) {
            int colon = part.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String key = part.substring(0, colon).trim();
            String val = part.substring(colon + 1).trim();
            if (key.startsWith("\"")) {
                key = key.substring(1, key.length() - 1);
            }
            if (val.startsWith("\"") && val.endsWith("\"")) {
                val = val.substring(1, val.length() - 1);
            }
            map.put(key, val);
        }
        return map;
    }

    /** Découpe par virgules au niveau racine sans couper à l’intérieur des accolades imbriquées. */
    private static String[] splitTopLevel(String s) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            } else if (c == ',' && depth == 0) {
                parts.add(s.substring(start, i).trim());
                start = i + 1;
            }
        }
        parts.add(s.substring(start).trim());
        return parts.toArray(new String[0]);
    }

    /** Sérialise un objet Java en octets (liste de produits, détail produit, etc.). */
    @SuppressWarnings("unchecked")
    public static byte[] toBinary(Object obj) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(obj);
        }
        return bos.toByteArray();
    }

    /** Désérialise des octets vers une instance du type demandé. */
    @SuppressWarnings("unchecked")
    public static <T> T fromBinary(byte[] data, Class<T> clazz) throws IOException, ClassNotFoundException {
        ByteArrayInputStream bis = new ByteArrayInputStream(data);
        try (ObjectInputStream ois = new ObjectInputStream(bis)) {
            return clazz.cast(ois.readObject());
        }
    }
}
