package nisseverksted;

import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Måler kvaliteten: kjører verkstedet på pull requestene og sammenligner funnene med
 * data/fasit.json. Hvor mange av målene ble funnet, hvor mange falske alarmer ga det, og
 * ble dommen riktig?
 *
 *   ./gradlew maal                  alle pull requestene
 *   ./gradlew maal --args="212"     bare en
 *   MAAL_GJENTA=2 ./gradlew maal    to kjøringer av hver, for å se om dommen er stabil
 *   ./gradlew maal --args="--omscor" vurderer anmeldelsene fra forrige måling på nytt, uten kall til modellen
 *
 * Funn som verken treffer et mål eller en felle kalles ukjente brudd. De er ikke
 * nødvendigvis falske, men et menneske må se på dem. Resultatet skrives til logg/maal.json.
 */
public final class Maal {
    private Maal() {}

    record Resultat(int nr, String forventetDom, String dom, boolean strukturert, int krav, int kravFunnet, int valgfrie, int valgfrieFunnet,
                    List<String> mangler, int felle, List<String> ukjenteFunn, int brudd, int forslag, double sekunder, long tokens) {
        boolean domRiktig() {
            return forventetDom.equals(dom);
        }
    }

    public static void main(String[] args) throws Exception {
        boolean utenModell = List.of(args).contains("--omscor");
        if (!utenModell && Miljo.hent("ANTHROPIC_API_KEY") == null) {
            System.err.println("Mangler ANTHROPIC_API_KEY.");
            System.exit(1);
        }
        Map<String, Object> fasit = Json.les(Miljo.ROT.resolve("data").resolve("fasit.json"));
        Set<Integer> valgt = new TreeSet<>();
        for (String a : args) if (a.matches("\\d+")) valgt.add(Integer.parseInt(a));
        int gjenta = Integer.parseInt(Miljo.hent("MAAL_GJENTA", "1"));
        boolean omscor = List.of(args).contains("--omscor");

        List<Resultat> alle = new ArrayList<>();
        for (Object o : (List<?>) fasit.get("pr")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> pr = (Map<String, Object>) o;
            int nr = (int) Json.tall(pr.get("nr"));
            if (!valgt.isEmpty() && !valgt.contains(nr)) continue;
            if (omscor) {
                // Ingen kall til modellen: vurder anmeldelsene fra siste måling på nytt.
                for (int i = 1; ; i++) {
                    Path fil = Miljo.ROT.resolve("logg").resolve("maal-pr" + nr + "-" + i + ".md");
                    if (!Files.exists(fil)) break;
                    alle.add(vurder(pr, Files.readString(fil, StandardCharsets.UTF_8), nr, 0, 0));
                }
                continue;
            }
            for (int i = 1; i <= gjenta; i++) {
                System.out.println("Kjører PR #" + nr + (gjenta > 1 ? " (" + i + " av " + gjenta + ")" : "") + " …");
                alle.add(kjør(nr, pr, i));
            }
        }
        skrivRapport(alle);
        Files.createDirectories(Miljo.ROT.resolve("logg"));
        Files.writeString(Miljo.ROT.resolve("logg").resolve("maal.json"), Json.pent(alle.stream().map(Maal::tilJson).toList()), StandardCharsets.UTF_8);
        System.exit(0);
    }

    static Resultat kjør(int nr, Map<String, Object> pr, int runde) throws Exception {
        long innFør = Agent.forbruk.inn.get() + Agent.forbruk.ut.get();
        long start = System.nanoTime();
        PrintStream konsoll = System.out;
        Agent.Svar svar;
        try (PrintStream stille = new PrintStream(OutputStream.nullOutputStream())) {
            System.setOut(stille);
            svar = Agent.kjørAgent(Verksted.verksmester, "PR #" + nr + " har kommet inn. Gå gjennom den og si om den er snill eller slem.");
        } finally {
            System.setOut(konsoll);
        }
        double sekunder = (System.nanoTime() - start) / 1e9;
        long tokens = Agent.forbruk.inn.get() + Agent.forbruk.ut.get() - innFør;
        Files.createDirectories(Miljo.ROT.resolve("logg"));
        Files.writeString(Miljo.ROT.resolve("logg").resolve("maal-pr" + nr + "-" + runde + ".md"), svar.tekst(), StandardCharsets.UTF_8);
        return vurder(pr, svar.tekst(), nr, sekunder, tokens);
    }

    /** Sammenligner en ferdig anmeldelse med fasiten. Brukes både etter en kjøring og ved --omscor. */
    @SuppressWarnings("unchecked")
    static Resultat vurder(Map<String, Object> pr, String tekst, int nr, double sekunder, long tokens) {
        Anmeldelse a = Anmeldelse.fra(tekst);
        List<Map<String, Object>> mal = (List<Map<String, Object>>) pr.get("mal");
        List<Map<String, Object>> feller = (List<Map<String, Object>>) pr.get("feller");
        Set<String> funnet = new TreeSet<>();
        int felle = 0;
        List<String> ukjenteFunn = new ArrayList<>();
        for (Anmeldelse.Funn f : a.funn()) {
            boolean treffMål = false;
            for (Map<String, Object> m : mal) {
                boolean godtarForslag = Boolean.TRUE.equals(m.get("ogsaaForslag"));
                if ((f.erBrudd() || godtarForslag) && treffer(f, m)) {
                    funnet.add((String) m.get("id"));
                    treffMål = true;
                }
            }
            if (treffMål || !f.erBrudd()) continue;
            boolean treffFelle = feller.stream().anyMatch(fe -> treffer(f, fe));
            if (treffFelle) felle++;
            else ukjenteFunn.add(f.fil() + ":" + f.linje() + " " + f.tittel());
        }
        int krav = 0, kravFunnet = 0, valgfrie = 0, valgfrieFunnet = 0;
        List<String> mangler = new ArrayList<>();
        for (Map<String, Object> m : mal) {
            boolean erKrav = Boolean.TRUE.equals(m.get("krav"));
            boolean fantes = funnet.contains((String) m.get("id"));
            if (erKrav) {
                krav++;
                if (fantes) kravFunnet++;
                else mangler.add((String) m.get("id"));
            } else {
                valgfrie++;
                if (fantes) valgfrieFunnet++;
            }
        }
        long brudd = a.funn().stream().filter(Anmeldelse.Funn::erBrudd).count();
        return new Resultat(nr, (String) pr.get("dom"), a.dom(), a.strukturert(), krav, kravFunnet, valgfrie, valgfrieFunnet, mangler, felle, ukjenteFunn,
                (int) brudd, a.funn().size() - (int) brudd, sekunder, tokens);
    }

    private static final int TOLERANSE = 5;

    /** Filen stemmer, et av ordene står i funnet, og linjen er nær et intervall når begge er oppgitt. */
    @SuppressWarnings("unchecked")
    static boolean treffer(Anmeldelse.Funn f, Map<String, Object> mål) {
        List<Object> filer = (List<Object>) mål.get("fil");
        boolean filOk = filer.stream().map(String::valueOf).anyMatch(s -> f.fil().equals(s) || f.fil().endsWith("/" + s) || s.endsWith("/" + f.fil()));
        if (!filOk) return false;
        String tekst = (f.tittel() + " " + f.tekst()).toLowerCase(Locale.ROOT);
        boolean ordOk = ((List<Object>) mål.get("ord")).stream().anyMatch(o -> tekst.contains(String.valueOf(o).toLowerCase(Locale.ROOT)));
        if (!ordOk) return false;
        // Linjen må ligge nær et intervall, hvis målet har et og funnet oppgir en linje.
        if (!(mål.get("linjer") instanceof List<?> intervaller) || f.linje() == 0) return true;
        for (Object i : intervaller) {
            List<?> iv = (List<?>) i;
            if (f.linje() >= Json.tall(iv.get(0)) - TOLERANSE && f.linje() <= Json.tall(iv.get(1)) + TOLERANSE) return true;
        }
        return false;
    }

    private static void skrivRapport(List<Resultat> alle) {
        System.out.println("\n=== Måling ===\n");
        System.out.printf("%-6s %-18s %-18s %-9s %-9s %-7s %-8s %-8s %-5s %s%n", "PR", "Forventet dom", "Faktisk dom", "Krav", "Valgfrie", "Felle", "Ukjente", "Brudd", "Tid", "Tokens");
        for (Resultat r : alle) {
            System.out.printf("#%-5d %-18s %-18s %-9s %-9s %-7d %-8d %-8d %-5s %s%n", r.nr(), r.forventetDom(), (r.dom() == null ? "(ingen)" : r.dom()) + (r.domRiktig() ? " ✓" : " ✗"),
                    r.kravFunnet() + "/" + r.krav(), r.valgfrieFunnet() + "/" + r.valgfrie(), r.felle(), r.ukjenteFunn().size(), r.brudd(), Math.round(r.sekunder()) + "s", Agent.tall(r.tokens()));
            if (!r.mangler().isEmpty()) System.out.println("       mangler: " + String.join(", ", r.mangler()));
            for (String u : r.ukjenteFunn()) System.out.println("       ukjent brudd: " + u);
            if (!r.strukturert()) System.out.println("       ⚠ ingen gyldig funn-json i anmeldelsen, funnene kunne ikke måles");
        }
        int krav = alle.stream().mapToInt(Resultat::krav).sum();
        int funnet = alle.stream().mapToInt(Resultat::kravFunnet).sum();
        int felle = alle.stream().mapToInt(Resultat::felle).sum();
        int ukjente = alle.stream().mapToInt(r -> r.ukjenteFunn().size()).sum();
        long riktig = alle.stream().filter(Resultat::domRiktig).count();
        System.out.println("\nDekning av krav:       " + funnet + " av " + krav + (krav > 0 ? " (" + Math.round(100.0 * funnet / krav) + " %)" : ""));
        System.out.println("Falske alarmer (felle): " + felle);
        System.out.println("Ukjente brudd:          " + ukjente + "  (sjekk loggen: ikke nødvendigvis falske)");
        System.out.println("Riktig dom:             " + riktig + " av " + alle.size());
        System.out.println("\nResultat: logg/maal.json. Anmeldelsene: logg/maal-pr<nr>-<runde>.md");
    }

    private static Map<String, Object> tilJson(Resultat r) {
        return Json.obj("pr", r.nr(), "forventetDom", r.forventetDom(), "dom", r.dom(), "domRiktig", r.domRiktig(), "krav", r.krav(), "kravFunnet", r.kravFunnet(),
                "valgfrie", r.valgfrie(), "valgfrieFunnet", r.valgfrieFunnet(), "mangler", r.mangler(), "felle", r.felle(), "ukjente", r.ukjenteFunn(),
                "brudd", r.brudd(), "forslag", r.forslag(), "sekunder", Math.round(r.sekunder()), "tokens", r.tokens());
    }
}
