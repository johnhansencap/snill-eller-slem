package nisseverksted;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Setter anmeldelsen på pull requesten som en ekte GitHub-review: funn som kan festes til
 * en linje i diffen blir kommentarer på linjen, resten havner i teksten til reviewen.
 *
 * Som standard er dette en tørrkjøring: payloaden skrives til logg/ og ingenting sendes.
 * Det postes bare når GITHUB_POST=1, og da kreves GITHUB_TOKEN og GITHUB_REPO (eier/repo).
 * Reviewen sendes som COMMENT, aldri som godkjenning eller krav om endring. Det er
 * menneskets avgjørelse.
 */
final class GitHub {
    private GitHub() {}

    private static final String BUNN = "_Generert av nissene (AI). Et menneske må gå gjennom funnene før noe flettes eller avvises._";

    /** Payloaden til POST /repos/{repo}/pulls/{nr}/reviews. */
    static Map<String, Object> bygg(Anmeldelse a, Map<String, Set<Integer>> diffLinjer) {
        List<Object> kommentarer = new ArrayList<>();
        List<Anmeldelse.Funn> utenLinje = new ArrayList<>();
        for (Anmeldelse.Funn f : a.funn()) {
            String sti = finnFil(diffLinjer, f.fil());
            if (f.erBrudd() && sti != null && diffLinjer.get(sti).contains(f.linje())) {
                kommentarer.add(Json.obj("path", sti, "line", f.linje(), "side", "RIGHT", "body", kommentar(f)));
            } else {
                utenLinje.add(f);
            }
        }
        StringBuilder tekst = new StringBuilder("## Anmeldelse fra nissene\n\n**Dom: " + (a.dom() != null ? a.dom() : "ukjent") + "**\n\n");
        long brudd = a.funn().stream().filter(Anmeldelse.Funn::erBrudd).count();
        tekst.append(brudd).append(" brudd på retningslinjene, ").append(a.funn().size() - brudd).append(" forslag. ")
                .append(kommentarer.size()).append(" er lagt som kommentar på linjen.\n\n");
        if (!utenLinje.isEmpty()) {
            tekst.append("### Funn uten en linje i diffen, og forslag\n\n");
            for (Anmeldelse.Funn f : utenLinje) {
                tekst.append("- **").append(f.erBrudd() ? "Brudd" : "Forslag").append(f.alvor().isEmpty() ? "" : " (" + f.alvor() + ")").append(":** ")
                        .append(f.tittel()).append(" (`").append(f.fil()).append(f.linje() > 0 ? ":" + f.linje() : "").append("`). ")
                        .append(f.tekst()).append(f.retningslinje().isEmpty() ? "" : " _" + f.retningslinje() + "_").append('\n');
            }
            tekst.append('\n');
        }
        tekst.append(BUNN);
        return Json.obj("body", tekst.toString(), "event", "COMMENT", "comments", kommentarer);
    }

    private static String kommentar(Anmeldelse.Funn f) {
        StringBuilder sb = new StringBuilder("**" + (f.alvor().isEmpty() ? "" : f.alvor() + ": ") + f.tittel() + "**\n\n" + f.tekst());
        if (!f.retningslinje().isEmpty() || !f.nisse().isEmpty()) {
            sb.append("\n\n_").append(f.retningslinje());
            if (!f.nisse().isEmpty()) sb.append(f.retningslinje().isEmpty() ? "" : " · ").append("funnet av ").append(f.nisse());
            sb.append('_');
        }
        return sb.toString();
    }

    private static String finnFil(Map<String, Set<Integer>> diffLinjer, String fil) {
        if (fil == null || fil.isEmpty()) return null;
        if (diffLinjer.containsKey(fil)) return fil;
        return diffLinjer.keySet().stream().filter(k -> k.endsWith("/" + fil)).findFirst().orElse(null);
    }

    /** Tørrkjører eller poster, alt etter GITHUB_POST. Returnerer en kort melding til konsollen. */
    static String behandle(Anmeldelse a, String pr) throws Exception {
        if (!a.strukturert()) return "GitHub: ingen funn-json i anmeldelsen, så ingenting å poste.";
        String nr = Miljo.hent("GITHUB_PR", pr);
        Map<String, Object> payload = bygg(a, Verktoyene.diffLinjer(Verktoyene.finnPr(pr)));
        int antall = ((List<?>) payload.get("comments")).size();

        boolean poste = "1".equals(Miljo.hent("GITHUB_POST"));
        String token = Miljo.hent("GITHUB_TOKEN");
        String repo = Miljo.hent("GITHUB_REPO");
        if (poste && (token == null || repo == null)) {
            return "GitHub: GITHUB_POST=1, men GITHUB_TOKEN og GITHUB_REPO (eier/repo) må settes. Ingenting er postet.";
        }
        if (!poste) {
            Path fil = Miljo.ROT.resolve("logg").resolve("github-pr" + nr + ".json");
            Files.createDirectories(fil.getParent());
            Files.writeString(fil, Json.pent(payload), StandardCharsets.UTF_8);
            return "GitHub (tørrkjøring): " + antall + " linjekommentarer og en review på PR #" + nr + ", skrevet til " + Miljo.ROT.relativize(fil)
                    + ". Sett GITHUB_POST=1 for å poste.";
        }
        String grunn = Miljo.hent("GITHUB_API_URL", "https://api.github.com");
        HttpRequest forespørsel = HttpRequest.newBuilder(URI.create(grunn + "/repos/" + repo + "/pulls/" + nr + "/reviews"))
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer " + token)
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.kompakt(payload), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> svar = HttpClient.newHttpClient().send(forespørsel, HttpResponse.BodyHandlers.ofString());
        if (svar.statusCode() / 100 != 2) {
            String kropp = svar.body().length() > 300 ? svar.body().substring(0, 300) + "…" : svar.body();
            return "GitHub: feilet med " + svar.statusCode() + ". " + kropp;
        }
        return "GitHub: postet review med " + antall + " linjekommentarer på " + repo + "#" + nr + ".";
    }
}
