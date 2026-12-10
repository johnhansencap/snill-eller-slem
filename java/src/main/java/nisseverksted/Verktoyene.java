package nisseverksted;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verktøyene nissene i kodegjennomgangen har. Et verktøy er en definisjon (det
 * modellen ser) og en kjør-funksjon (det som faktisk skjer).
 * kjør = null betyr stub, og da sendes verktøyet ikke til modellen.
 */
final class Verktoyene {
    private Verktoyene() {}

    static final Path DATA = Miljo.ROT.resolve("data");
    // Kodeprosjektet slik det var før pull requesten. les_fil og finn_bruk leser herfra.
    static final Path REPO = DATA.resolve("repo");

    // Hver pull request ligger i data/pr/<nummer>/. Uten nummer gjelder det #212.
    static final String STANDARD_PR = "212";

    static String finnPr(String pr) {
        if (pr == null || pr.isEmpty()) return STANDARD_PR;
        List<String> alle;
        try (var mapper = Files.list(DATA.resolve("pr"))) {
            alle = mapper.map(p -> p.getFileName().toString()).filter(n -> n.matches("\\d+")).sorted(Comparator.comparingInt(Integer::parseInt)).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String s = pr.strip().replaceFirst("^#", "");
        if (alle.contains(s)) return s;
        throw new IllegalArgumentException("Fant ikke PR «" + pr + "». Pull requestene er: " + String.join(", ", alle.stream().map(n -> "#" + n).toList()));
    }

    static String lesTekst(String... deler) {
        try {
            return Files.readString(DATA.resolve(String.join("/", deler)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Én fil i diffen. */
    static final class DiffFil {
        final String fil;
        String status = "endret";
        int lagtTil;
        int fjernet;
        final List<String> linjer = new ArrayList<>();
        boolean iHunk;

        DiffFil(String fil) {
            this.fil = fil;
        }
    }

    private static final Pattern HUNK = Pattern.compile("^@@ -\\d+(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@");

    // Deler diffen opp per fil og setter linjenummeret i filen etter endringen foran
    // hver linje, så nissene kan oppgi funn med fil og linje uten å regne selv.
    //   +  16 | const d = ...     lagt til, linje 16 etter endringen
    //   -     | const x = ...     fjernet, finnes ikke etter endringen
    //      17 | ...               uendret
    static List<DiffFil> lesDiffen(String nr) {
        String tekst = lesTekst("pr", nr, "endring.diff");
        if (tekst.endsWith("\n")) tekst = tekst.substring(0, tekst.length() - 1);
        List<DiffFil> filer = new ArrayList<>();
        DiffFil fil = null;
        int ny = 0;
        for (String linje : tekst.split("\n", -1)) {
            if (linje.startsWith("diff --git ")) {
                fil = new DiffFil(linje.substring(linje.lastIndexOf(" b/") + 3));
                fil.linjer.add(linje);
                filer.add(fil);
                continue;
            }
            if (fil == null) continue;
            Matcher hode = HUNK.matcher(linje);
            if (hode.lookingAt()) {
                ny = Integer.parseInt(hode.group(1));
                fil.iHunk = true;
                fil.linjer.add(linje);
                continue;
            }
            if (!fil.iHunk) {
                if (linje.startsWith("new file mode")) fil.status = "ny";
                if (linje.startsWith("deleted file mode")) fil.status = "slettet";
                fil.linjer.add(linje);
                continue;
            }
            String tegn = linje.isEmpty() ? "" : linje.substring(0, 1);
            String resten = linje.isEmpty() ? "" : linje.substring(1);
            switch (tegn) {
                case "+" -> {
                    fil.lagtTil++;
                    fil.linjer.add(vis("+", String.format("%4d", ny++), resten));
                }
                case "-" -> {
                    fil.fjernet++;
                    fil.linjer.add(vis("-", "    ", resten));
                }
                case " ", "" -> fil.linjer.add(vis(" ", String.format("%4d", ny++), resten));
                default -> fil.linjer.add(linje); // «\ No newline at end of file»
            }
        }
        return filer;
    }

    private static String vis(String merke, String nr, String resten) {
        return merke + nr + " |" + (resten.isEmpty() ? "" : " " + resten);
    }

    private static final Pattern DIFFLINJE = Pattern.compile("^[+ ]\\s*(\\d+) \\|");

    /** Linjene etter endringen som står i diffen, per fil. Bare dem kan få en kommentar på GitHub. */
    static Map<String, Set<Integer>> diffLinjer(String nr) {
        Map<String, Set<Integer>> ut = new LinkedHashMap<>();
        for (DiffFil f : lesDiffen(nr)) {
            Set<Integer> linjer = new TreeSet<>();
            for (String l : f.linjer) {
                Matcher m = DIFFLINJE.matcher(l);
                if (m.find()) linjer.add(Integer.parseInt(m.group(1)));
            }
            ut.put(f.fil, linjer);
        }
        return ut;
    }

    // Godtar hele stien (src/ruter/onsker.js) eller slutten av den (onsker.js).
    static DiffFil finnDiffFil(List<DiffFil> filer, String søk) {
        String s = søk.strip().replaceFirst("^\\./", "");
        List<DiffFil> eksakt = filer.stream().filter(f -> f.fil.equals(s)).toList();
        List<DiffFil> treff = !eksakt.isEmpty() ? eksakt : filer.stream().filter(f -> f.fil.endsWith("/" + s)).toList();
        if (treff.size() == 1) return treff.get(0);
        if (treff.isEmpty()) {
            throw new IllegalArgumentException("Filen «" + søk + "» er ikke endret i pull requesten. Endrede filer: " + filnavn(filer));
        }
        throw new IllegalArgumentException("«" + søk + "» matcher flere filer: " + filnavn(treff) + ". Bruk hele stien.");
    }

    private static String filnavn(List<DiffFil> filer) {
        return String.join(", ", filer.stream().map(f -> f.fil).toList());
    }

    static final Verktoy lesPr = new Verktoy(
            "les_pr",
            "Leser en pull request: tittel, forfatter og beskrivelsen av hva den gjør, pluss listen over endrede filer "
                    + "(status ny eller endret, og antall linjer lagt til og fjernet). Beskrivelsen er det forfatteren sier, ikke nødvendigvis det koden gjør. Uten pr: #212. Et nummer som ikke finnes, gir listen over pull requestene.",
            """
            {
              "type": "object",
              "properties": {
                "pr": { "type": "number", "description": "Nummeret på pull requesten, f.eks. 213. Utelat for #212." }
              }
            }""",
            inn -> {
                String nr = finnPr(inn.tekst("pr"));
                return Json.obj(
                        "beskrivelse", lesTekst("pr", nr, "beskrivelse.md"),
                        "filer", lesDiffen(nr).stream()
                                .map(f -> Json.obj("fil", f.fil, "status", f.status, "lagt_til", f.lagtTil, "fjernet", f.fjernet))
                                .toList());
            });

    static final Verktoy lesDiff = new Verktoy(
            "les_diff",
            "Leser endringene i en pull request som unified diff. Uten fil: hele diffen. Med fil (hele stien eller filnavnet): bare den filen. "
                    + "Foran hver linje står linjenummeret i filen etter endringen, så funn kan oppgis med fil og linje. "
                    + "Linjer med + er lagt til, linjer med - er fjernet og har ikke nummer. Diffen viser bare de endrede linjene og noen linjer rundt. Uten pr: #212.",
            """
            {
              "type": "object",
              "properties": {
                "fil": { "type": "string", "description": "Filen du vil se, f.eks. src/app.js eller app.js. Utelat for hele diffen." },
                "pr": { "type": "number", "description": "Nummeret på pull requesten, f.eks. 213. Utelat for #212." }
              }
            }""",
            inn -> {
                List<DiffFil> filer = lesDiffen(finnPr(inn.tekst("pr")));
                String fil = inn.tekst("fil");
                if (fil != null && !fil.isEmpty()) return String.join("\n", finnDiffFil(filer, fil).linjer);
                return String.join("\n", filer.stream().map(f -> String.join("\n", f.linjer)).toList());
            });

    record Seksjon(String tittel, String tekst) {}

    static List<Seksjon> lesSeksjoner(StringBuilder innledning) {
        String[] deler = lesTekst("retningslinjer.md").split("\n(?=## )");
        innledning.append(deler[0]);
        return Arrays.stream(deler).skip(1).map(d -> new Seksjon(d.split("\n", -1)[0].substring(3), d.stripTrailing())).toList();
    }

    static final Verktoy lesRetningslinjer = new Verktoy(
            "les_retningslinjer",
            "Leser avdelingens retningslinjer for kode. Hver seksjon har en dato for når den sist ble oppdatert. "
                    + "Uten seksjon: hele dokumentet. Med seksjon (nummer eller en del av navnet, f.eks. 1 eller sikkerhet): bare den seksjonen.",
            """
            {
              "type": "object",
              "properties": {
                "seksjon": { "type": "string", "description": "Nummer (1) eller navn (sikkerhet). Utelat for hele dokumentet." }
              }
            }""",
            inn -> {
                StringBuilder innledning = new StringBuilder();
                List<Seksjon> seksjoner = lesSeksjoner(innledning);
                String seksjon = inn.tekst("seksjon");
                if (seksjon == null || seksjon.isEmpty()) {
                    List<String> alt = new ArrayList<>();
                    alt.add(innledning.toString().stripTrailing());
                    seksjoner.forEach(s -> alt.add(s.tekst()));
                    return String.join("\n\n", alt);
                }
                String s = seksjon.strip().toLowerCase(Locale.ROOT);
                List<Seksjon> treff = s.matches("\\d+\\.?")
                        ? seksjoner.stream().filter(x -> x.tittel().startsWith(s.replaceFirst("\\.", "") + ".")).toList()
                        : seksjoner.stream().filter(x -> x.tittel().toLowerCase(Locale.ROOT).contains(s)).toList();
                if (treff.size() == 1) return treff.get(0).tekst();
                if (treff.isEmpty()) {
                    throw new IllegalArgumentException("Fant ingen seksjon som matcher «" + seksjon + "». Seksjonene er: " + titler(seksjoner));
                }
                throw new IllegalArgumentException("«" + seksjon + "» matcher flere seksjoner: " + titler(treff) + ". Bruk nummeret.");
            });

    private static String titler(List<Seksjon> liste) {
        return String.join("; ", liste.stream().map(Seksjon::tittel).toList());
    }

    // Flere treff enn dette gir bare støy i konteksten til nissen.
    private static final int MAKS_TREFF = 50;

    static List<String> listFiler() {
        try (var strøm = Files.walk(REPO)) {
            return strøm.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .map(p -> REPO.relativize(p).toString().replace('\\', '/'))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static final Verktoy lesFil = new Verktoy(
            "les_fil",
            "Leser en hel fil fra kodeprosjektet slik den var før pull requesten, med linjenummer foran hver linje. "
                    + "Bruk den for å se sammenhengen rundt en endring: det som står over og under, og resten av filen. "
                    + "Linjenumrene gjelder filen før endringen og kan avvike fra diffen. Filer som er nye i pull requesten, finnes ikke her.",
            """
            {
              "type": "object",
              "properties": {
                "fil": { "type": "string", "description": "Stien i prosjektet, f.eks. src/app.js." }
              },
              "required": ["fil"]
            }""",
            inn -> {
                String fil = inn.tekst("fil");
                String søk = fil == null ? "" : fil.strip().replace('\\', '/').replaceFirst("^\\./", "");
                List<String> alle = listFiler();
                // Slås opp i listen over faktiske filer, så ../ og absolutte stier aldri treffer noe.
                if (!alle.contains(søk)) {
                    throw new IllegalArgumentException("Fant ikke «" + fil + "». Filene er: " + String.join(", ", alle));
                }
                List<String> linjer = Files.readAllLines(REPO.resolve(søk));
                StringBuilder ut = new StringBuilder();
                for (int i = 0; i < linjer.size(); i++) {
                    ut.append(String.format("%4d | %s\n", i + 1, linjer.get(i)));
                }
                return ut.toString().stripTrailing();
            });

    static final Verktoy finnBruk = new Verktoy(
            "finn_bruk",
            "Søker etter et navn (funksjon, variabel, tabell, rute) i hele kodeprosjektet slik det var før pull requesten. "
                    + "Gir fil, linje og selve linjen for hvert treff. Nyttig for å se hvordan noe brukes andre steder, eller om det brukes i det hele tatt.",
            """
            {
              "type": "object",
              "properties": {
                "navn": { "type": "string", "description": "Teksten det søkes etter, f.eks. validerOnske." }
              },
              "required": ["navn"]
            }""",
            inn -> {
                String navn = inn.tekst("navn");
                if (navn == null || navn.isEmpty()) throw new IllegalArgumentException("Mangler navn å søke etter.");
                List<Object> treff = new ArrayList<>();
                int totalt = 0;
                for (String fil : listFiler()) {
                    List<String> linjer = Files.readAllLines(REPO.resolve(fil));
                    for (int i = 0; i < linjer.size(); i++) {
                        if (linjer.get(i).contains(navn)) {
                            totalt++;
                            if (treff.size() < MAKS_TREFF) {
                                treff.add(Json.obj("fil", fil, "linje", i + 1, "tekst", linjer.get(i).strip()));
                            }
                        }
                    }
                }
                if (totalt > MAKS_TREFF) {
                    treff.add(Json.obj("merknad", "Viser " + MAKS_TREFF + " av " + totalt + " treff. Søk etter noe mer presist."));
                }
                return treff; // tom liste er et svar, ikke en feil
            });
}
