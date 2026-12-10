package nisseverksted;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Anmeldelsen slik verksmesteren leverer den: tekst til mennesker, og til slutt en
 * blokk med funnene som JSON (```funn-json). Teksten kan ikke festes på en linje i
 * en pull request, men JSON-en kan. GitHub-kommentarene og målingen bruker den.
 */
record Anmeldelse(String dom, List<Funn> funn, boolean strukturert, String tekstUtenJson) {

    /** type er «brudd» (må fikses) eller «forslag». linje er linjen etter endringen, 0 hvis ukjent. */
    record Funn(String fil, int linje, String type, String alvor, String tittel, String tekst, String retningslinje, String nisse) {
        boolean erBrudd() {
            return "brudd".equals(type);
        }
    }

    private static final Pattern BLOKK = Pattern.compile("```funn-json\\s*(\\{.*?\\})\\s*```", Pattern.DOTALL);
    private static final Pattern DOM = Pattern.compile("(?i)dom\\W{0,6}(snill|slem|sjekkes to ganger)");

    static Anmeldelse fra(String tekst) {
        String t = tekst == null ? "" : tekst;
        Matcher m = BLOKK.matcher(t);
        String utenJson = m.find() ? (t.substring(0, m.start()) + t.substring(m.end())).strip() : t.strip();
        m.reset();
        if (m.find()) {
            try {
                Map<String, Object> rot = Json.fraTekst(m.group(1));
                List<Funn> funn = new ArrayList<>();
                if (rot.get("funn") instanceof List<?> liste) {
                    for (Object o : liste) {
                        if (o instanceof Map<?, ?> f) funn.add(lesFunn(f));
                    }
                }
                String dom = normaliser(String.valueOf(rot.get("dom")));
                return new Anmeldelse(dom != null ? dom : domFraTekst(t), funn, true, utenJson);
            } catch (RuntimeException e) {
                // Ugyldig JSON: vi faller tilbake til teksten og sier fra at det ikke er strukturert.
            }
        }
        return new Anmeldelse(domFraTekst(t), List.of(), false, utenJson);
    }

    private static Funn lesFunn(Map<?, ?> f) {
        Object linje = f.get("linje");
        int nr = linje instanceof Number n ? n.intValue() : 0;
        return new Funn(tekst(f, "fil"), nr, tekst(f, "type").toLowerCase(Locale.ROOT), tekst(f, "alvor"), tekst(f, "tittel"),
                tekst(f, "tekst"), tekst(f, "retningslinje"), tekst(f, "nisse"));
    }

    private static String tekst(Map<?, ?> f, String nøkkel) {
        Object v = f.get(nøkkel);
        return v == null ? "" : String.valueOf(v).strip();
    }

    private static String domFraTekst(String t) {
        Matcher m = DOM.matcher(t);
        return m.find() ? normaliser(m.group(1)) : null;
    }

    private static String normaliser(String dom) {
        String d = dom == null ? "" : dom.strip().toLowerCase(Locale.ROOT);
        return switch (d) {
            case "snill", "slem", "sjekkes to ganger" -> d;
            default -> null;
        };
    }
}
