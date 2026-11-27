import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.sql.SQLException;
import java.util.Arrays;

public class ReservationServer {
    private static void demarrer(DatabaseConnection base) throws IOException {
        try (ServerSocket serveur = new ServerSocket()) {
            serveur.bind(new InetSocketAddress("127.0.0.1", 5000));
            System.out.println("Serveur de réservation en écoute sur le port 5000.");
            while (true) {
                new Thread(new ClientHandler(serveur.accept(), base)).start();
            }
        }
    }

    public static void main(String[] args) {
        var env = System.getenv();
        String utilisateur = env.getOrDefault("RESERVATION_DB_USER", "root");
        String motDePasse = env.get("RESERVATION_DB_PASSWORD");
        var console = System.console();
        if (motDePasse == null && console != null) {
            char[] saisie = console.readPassword("Mot de passe MySQL (%s) : ", utilisateur);
            if (saisie == null) return;
            motDePasse = new String(saisie);
            Arrays.fill(saisie, '\0');
        }
        DatabaseConnection base = new DatabaseConnection(
                env.getOrDefault("RESERVATION_DB_URL", "jdbc:mysql://127.0.0.1:3306/ReservationDB"),
                utilisateur, motDePasse == null ? "" : motDePasse);
        try (var connexion = base.ouvrir()) {
            System.out.println("Connexion MySQL établie.");
        } catch (SQLException e) {
            System.err.println("Connexion MySQL impossible. Vérifiez l’import de ReservationDB et votre compte MySQL.");
            System.err.println(e.getMessage());
            return;
        }
        try {
            demarrer(base);
        } catch (IOException e) {
            System.err.println("Impossible de démarrer le serveur : " + e.getMessage());
        }
    }
}
