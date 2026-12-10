package nisseverksted;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Startpunktet: ./gradlew run --args="oppgaven din" */
public final class Main {
    private static final Pattern PR = Pattern.compile("PR\\s*#?(\\d+)");

    // Anmeldelsen blir en GitHub-review når oppgaven nevner en PR. Tørrkjøring som standard.
    private static void leggPåGitHub(Agent.Svar svar, String oppgave) {
        Matcher m = PR.matcher(oppgave);
        if (!m.find()) return;
        try {
            System.out.println("\n" + GitHub.behandle(Anmeldelse.fra(svar.tekst()), m.group(1)));
        } catch (Exception e) {
            System.out.println("\nGitHub: " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        if (Miljo.hent("ANTHROPIC_API_KEY") == null) {
            System.err.println("Mangler ANTHROPIC_API_KEY. Kopier .env.example til .env i roten av repoet og lim inn nøkkelen.");
            System.exit(1);
        }
        String oppgave = String.join(" ", args).strip();
        if (oppgave.isEmpty()) oppgave = Verksted.eksempelOppgave;
        System.out.println("\n🎄 " + oppgave + "\n");

        Agent.Svar svar = Agent.kjørAgent(Verksted.verksmester, oppgave);
        leggPåGitHub(svar, oppgave);
        System.exit(0);
    }
}
